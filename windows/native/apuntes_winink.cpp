// apuntes_winink.cpp — Puente nativo Win32 WM_POINTER / Windows Ink para Apuntes Windows
// Compilado con MSYS2 UCRT64 g++ (x64), enlace estático sin dependencias externas.
//
// Capacidades:
// - Subclasificación segura (SetWindowSubclass) del HWND raíz y sus hijos (SkiaLayer/Canvas).
// - Captura de alta frecuencia con GetPointerPenInfoHistory y GetPointerTouchInfoHistory
//   en orden cronológico real (invirtiendo el orden inverso de Win32).
// - Precisión sub-píxel HIMETRIC (GetPointerDeviceRects + verificación de sanidad).
// - Separación estricta PT_PEN / PT_TOUCH / PT_MOUSE / PT_TOUCHPAD + rcContact (rechazo de palma).
// - Bitmasks crudos (penFlags, penMask, pointerFlags) para calibrar ambos botones laterales.
// - Detección en vivo de bisagra 360° (SM_CONVERTIBLESLATEMODE + WM_SETTINGCHANGE).
// - Obtención de HWND desde cualquier java.awt.Component vía JAWT cargado dinámicamente.

#ifndef UNICODE
#define UNICODE
#endif
#ifndef _UNICODE
#define _UNICODE
#endif
#ifndef WIN32_LEAN_AND_MEAN
#define WIN32_LEAN_AND_MEAN
#endif
#ifndef _WIN32_WINNT
#define _WIN32_WINNT 0x0A00
#endif

#include <windows.h>
#include <jni.h>
#include <jawt.h>
#include <jawt_md.h>

#include <atomic>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <string>
#include <unordered_map>
#include <vector>

namespace {

// Tipos de puntero expuestos hacia Kotlin (EventoPunteroWin.kt)
constexpr int32_t TIPO_DESCONOCIDO = 0;
constexpr int32_t TIPO_PEN          = 1;
constexpr int32_t TIPO_TOUCH        = 2;
constexpr int32_t TIPO_MOUSE        = 3;
constexpr int32_t TIPO_TOUCHPAD     = 4;

// Acciones de puntero expuestas hacia Kotlin
constexpr int32_t ACCION_HOVER_ENTER = 0;
constexpr int32_t ACCION_HOVER_MOVE  = 1;
constexpr int32_t ACCION_DOWN        = 2;
constexpr int32_t ACCION_MOVE        = 3;
constexpr int32_t ACCION_UP          = 4;
constexpr int32_t ACCION_CANCEL      = 5;
constexpr int32_t ACCION_HOVER_LEAVE = 6;

// Campos empaquetados por evento al drenar a JNI (cero asignaciones por evento)
constexpr int32_t INTS_POR_EVENTO   = 8; // pointerId, tipo, accion, flagsBool, penFlags, penMask, pointerFlags, esHistorico
constexpr int32_t FLOATS_POR_EVENTO = 7; // xPx, yPx, presion, tiltX, tiltY, contactoAnchoPx, contactoAltoPx
constexpr int32_t LONGS_POR_EVENTO  = 1; // tiempoMs

constexpr int32_t FLAG_BOTON_BARRIL      = 1 << 0;
constexpr int32_t FLAG_BOTON_SECUNDARIO  = 1 << 1;
constexpr int32_t FLAG_BORRADOR_INV      = 1 << 2;
constexpr int32_t FLAG_EN_CONTACTO       = 1 << 3;
constexpr int32_t FLAG_TIENE_PRESION     = 1 << 4;
constexpr int32_t FLAG_TIENE_TILT        = 1 << 5;
constexpr int32_t FLAG_SUBPIXEL_HIMETRIC = 1 << 6;

constexpr size_t RING_CAPACIDAD = 4096;

struct RawPointerEvent {
    int32_t pointerId;
    int32_t tipo;
    int32_t accion;
    int32_t flagsBool;
    int32_t penFlags;
    int32_t penMask;
    int32_t pointerFlags;
    int32_t esHistorico;

    float xPx;
    float yPx;
    float presion;
    float tiltX;
    float tiltY;
    float contactoAnchoPx;
    float contactoAltoPx;

    int64_t tiempoMs;
};

SRWLOCK g_ringLock = SRWLOCK_INIT;
RawPointerEvent g_ring[RING_CAPACIDAD];
size_t g_ringHead = 0;
size_t g_ringCount = 0;

SRWLOCK g_hookLock = SRWLOCK_INIT;
SRWLOCK g_procMapLock = SRWLOCK_INIT;
HWND g_rootHwnd = nullptr;
HWND g_coordHwnd = nullptr;
std::vector<HWND> g_hookedHwnds;
std::unordered_map<HWND, WNDPROC> g_origProcs;

std::atomic<bool> g_cambioSlateMode{false};
std::atomic<int32_t> g_ultimoSlateMode{-1};

// Carga dinámica de GetDpiForWindow para compatibilidad con todas las builds Win10/Win11
using GetDpiForWindowFn = UINT (WINAPI*)(HWND);
GetDpiForWindowFn g_getDpiForWindow = nullptr;
std::atomic<bool> g_dpiFnResuelto{false};

UINT obtenerDpiSeguro(HWND hwnd) {
    if (!g_dpiFnResuelto.load(std::memory_order_acquire)) {
        HMODULE u32 = GetModuleHandleW(L"user32.dll");
        if (u32) {
            g_getDpiForWindow = reinterpret_cast<GetDpiForWindowFn>(
                reinterpret_cast<void*>(GetProcAddress(u32, "GetDpiForWindow")));
        }
        g_dpiFnResuelto.store(true, std::memory_order_release);
    }
    if (g_getDpiForWindow && hwnd && IsWindow(hwnd)) {
        UINT dpi = g_getDpiForWindow(hwnd);
        if (dpi >= 48 && dpi <= 960) return dpi;
    }
    return 96;
}

void pushEvento(const RawPointerEvent& ev) {
    AcquireSRWLockExclusive(&g_ringLock);
    size_t idx;
    if (g_ringCount < RING_CAPACIDAD) {
        idx = (g_ringHead + g_ringCount) % RING_CAPACIDAD;
        g_ringCount++;
    } else {
        // Sobreescribir el más antiguo si el consumidor se atrasó
        idx = g_ringHead;
        g_ringHead = (g_ringHead + 1) % RING_CAPACIDAD;
    }
    g_ring[idx] = ev;
    ReleaseSRWLockExclusive(&g_ringLock);
}

int32_t mapearTipo(POINTER_INPUT_TYPE pt) {
    switch (pt) {
        case PT_PEN:      return TIPO_PEN;
        case PT_TOUCH:    return TIPO_TOUCH;
        case PT_MOUSE:    return TIPO_MOUSE;
        case PT_TOUCHPAD: return TIPO_TOUCHPAD;
        default:          return TIPO_DESCONOCIDO;
    }
}

int32_t mapearAccion(UINT uMsg, POINTER_FLAGS pFlags) {
    const bool enContacto = (pFlags & POINTER_FLAG_INCONTACT) != 0;
    switch (uMsg) {
        case WM_POINTERENTER:
            return ACCION_HOVER_ENTER;
        case WM_POINTERDOWN:
            return ACCION_DOWN;
        case WM_POINTERUPDATE:
            return enContacto ? ACCION_MOVE : ACCION_HOVER_MOVE;
        case WM_POINTERUP:
            return ACCION_UP;
        case WM_POINTERLEAVE:
            return ACCION_HOVER_LEAVE;
        case WM_POINTERCAPTURECHANGED:
            return ACCION_CANCEL;
        default:
            return enContacto ? ACCION_MOVE : ACCION_HOVER_MOVE;
    }
}

// Calcula coordenadas cliente sub-píxel usando HIMETRIC si el driver entrega rectángulos válidos,
// con verificación de sanidad contra ptPixelLocation para protegerse de drivers defectuosos.
void calcularCoordenadasCliente(
    HWND fallbackHwnd,
    const POINTER_INFO& pi,
    float& outX,
    float& outY,
    bool& outSubpixel
) {
    HWND target = g_coordHwnd;
    if (!target || !IsWindow(target)) {
        target = (g_rootHwnd && IsWindow(g_rootHwnd)) ? g_rootHwnd : fallbackHwnd;
    }

    POINT ptPx = pi.ptPixelLocation;
    ScreenToClient(target, &ptPx);
    outX = static_cast<float>(ptPx.x);
    outY = static_cast<float>(ptPx.y);
    outSubpixel = false;

    if (!pi.sourceDevice) return;

    RECT devRect{};
    RECT dispRect{};
    if (!GetPointerDeviceRects(pi.sourceDevice, &devRect, &dispRect)) {
        return;
    }
    const double devW = static_cast<double>(devRect.right - devRect.left);
    const double devH = static_cast<double>(devRect.bottom - devRect.top);
    const double dispW = static_cast<double>(dispRect.right - dispRect.left);
    const double dispH = static_cast<double>(dispRect.bottom - dispRect.top);
    if (devW <= 0.0 || devH <= 0.0 || dispW <= 0.0 || dispH <= 0.0) {
        return;
    }

    const double screenX = static_cast<double>(dispRect.left) +
        (static_cast<double>(pi.ptHimetricLocationRaw.x - devRect.left) * dispW) / devW;
    const double screenY = static_cast<double>(dispRect.top) +
        (static_cast<double>(pi.ptHimetricLocationRaw.y - devRect.top) * dispH) / devH;

    POINT origin{0, 0};
    ClientToScreen(target, &origin);
    const float candX = static_cast<float>(screenX - static_cast<double>(origin.x));
    const float candY = static_cast<float>(screenY - static_cast<double>(origin.y));

    if (std::isfinite(candX) && std::isfinite(candY) &&
        std::fabs(candX - outX) <= 8.0f &&
        std::fabs(candY - outY) <= 8.0f) {
        outX = candX;
        outY = candY;
        outSubpixel = true;
    }
}

void procesarMensajePen(HWND hwnd, UINT uMsg, UINT32 pointerId) {
    // Para WM_POINTERUPDATE leemos el historial completo (120–240 Hz) sin perder puntos
    if (uMsg == WM_POINTERUPDATE) {
        UINT32 count = 64;
        POINTER_PEN_INFO hist[64];
        if (GetPointerPenInfoHistory(pointerId, &count, hist) && count > 0) {
            if (count > 64) count = 64;
            // Win32 devuelve [0] = más reciente, [count-1] = más antiguo -> invertir
            for (int i = static_cast<int>(count) - 1; i >= 0; --i) {
                const POINTER_PEN_INFO& ppi = hist[i];
                const POINTER_INFO& pi = ppi.pointerInfo;
                RawPointerEvent ev{};
                ev.pointerId = static_cast<int32_t>(pointerId);
                ev.tipo = TIPO_PEN;
                ev.accion = mapearAccion(uMsg, pi.pointerFlags);
                ev.penFlags = static_cast<int32_t>(ppi.penFlags);
                ev.penMask = static_cast<int32_t>(ppi.penMask);
                ev.pointerFlags = static_cast<int32_t>(pi.pointerFlags);
                ev.esHistorico = (i > 0) ? 1 : 0;

                bool subpixel = false;
                calcularCoordenadasCliente(hwnd, pi, ev.xPx, ev.yPx, subpixel);

                int32_t f = 0;
                if (subpixel) f |= FLAG_SUBPIXEL_HIMETRIC;
                if (pi.pointerFlags & POINTER_FLAG_INCONTACT) f |= FLAG_EN_CONTACTO;
                if (ppi.penFlags & PEN_FLAG_BARREL) f |= FLAG_BOTON_BARRIL;
                if (pi.pointerFlags & POINTER_FLAG_SECONDBUTTON) f |= FLAG_BOTON_SECUNDARIO;
                if ((ppi.penFlags & PEN_FLAG_ERASER) || (ppi.penFlags & PEN_FLAG_INVERTED)) {
                    f |= FLAG_BORRADOR_INV;
                }
                if (ppi.penMask & PEN_MASK_PRESSURE) {
                    f |= FLAG_TIENE_PRESION;
                    ev.presion = static_cast<float>(ppi.pressure) / 1024.0f;
                    if (ev.presion < 0.0f) ev.presion = 0.0f;
                    if (ev.presion > 1.0f) ev.presion = 1.0f;
                } else {
                    ev.presion = (pi.pointerFlags & POINTER_FLAG_INCONTACT) ? 0.5f : 0.0f;
                }
                if (ppi.penMask & (PEN_MASK_TILT_X | PEN_MASK_TILT_Y)) {
                    f |= FLAG_TIENE_TILT;
                    ev.tiltX = (ppi.penMask & PEN_MASK_TILT_X) ? static_cast<float>(ppi.tiltX) : 0.0f;
                    ev.tiltY = (ppi.penMask & PEN_MASK_TILT_Y) ? static_cast<float>(ppi.tiltY) : 0.0f;
                }
                ev.flagsBool = f;
                ev.tiempoMs = (pi.dwTime != 0)
                    ? static_cast<int64_t>(pi.dwTime)
                    : static_cast<int64_t>(GetTickCount64());
                pushEvento(ev);
            }
            return;
        }
    }

    POINTER_PEN_INFO ppi{};
    if (!GetPointerPenInfo(pointerId, &ppi)) return;
    const POINTER_INFO& pi = ppi.pointerInfo;

    RawPointerEvent ev{};
    ev.pointerId = static_cast<int32_t>(pointerId);
    ev.tipo = TIPO_PEN;
    ev.accion = mapearAccion(uMsg, pi.pointerFlags);
    ev.penFlags = static_cast<int32_t>(ppi.penFlags);
    ev.penMask = static_cast<int32_t>(ppi.penMask);
    ev.pointerFlags = static_cast<int32_t>(pi.pointerFlags);
    ev.esHistorico = 0;

    bool subpixel = false;
    calcularCoordenadasCliente(hwnd, pi, ev.xPx, ev.yPx, subpixel);

    int32_t f = 0;
    if (subpixel) f |= FLAG_SUBPIXEL_HIMETRIC;
    if (pi.pointerFlags & POINTER_FLAG_INCONTACT) f |= FLAG_EN_CONTACTO;
    if (ppi.penFlags & PEN_FLAG_BARREL) f |= FLAG_BOTON_BARRIL;
    if (pi.pointerFlags & POINTER_FLAG_SECONDBUTTON) f |= FLAG_BOTON_SECUNDARIO;
    if ((ppi.penFlags & PEN_FLAG_ERASER) || (ppi.penFlags & PEN_FLAG_INVERTED)) {
        f |= FLAG_BORRADOR_INV;
    }
    if (ppi.penMask & PEN_MASK_PRESSURE) {
        f |= FLAG_TIENE_PRESION;
        ev.presion = static_cast<float>(ppi.pressure) / 1024.0f;
        if (ev.presion < 0.0f) ev.presion = 0.0f;
        if (ev.presion > 1.0f) ev.presion = 1.0f;
    } else {
        ev.presion = (pi.pointerFlags & POINTER_FLAG_INCONTACT) ? 0.5f : 0.0f;
    }
    if (ppi.penMask & (PEN_MASK_TILT_X | PEN_MASK_TILT_Y)) {
        f |= FLAG_TIENE_TILT;
        ev.tiltX = (ppi.penMask & PEN_MASK_TILT_X) ? static_cast<float>(ppi.tiltX) : 0.0f;
        ev.tiltY = (ppi.penMask & PEN_MASK_TILT_Y) ? static_cast<float>(ppi.tiltY) : 0.0f;
    }
    ev.flagsBool = f;
    ev.tiempoMs = (pi.dwTime != 0)
        ? static_cast<int64_t>(pi.dwTime)
        : static_cast<int64_t>(GetTickCount64());
    pushEvento(ev);
}

void procesarMensajeTouch(HWND hwnd, UINT uMsg, UINT32 pointerId) {
    auto emitir = [&](const POINTER_TOUCH_INFO& pti, int32_t esHist) {
        const POINTER_INFO& pi = pti.pointerInfo;
        RawPointerEvent ev{};
        ev.pointerId = static_cast<int32_t>(pointerId);
        ev.tipo = TIPO_TOUCH;
        ev.accion = mapearAccion(uMsg, pi.pointerFlags);
        ev.penFlags = 0;
        ev.penMask = static_cast<int32_t>(pti.touchMask);
        ev.pointerFlags = static_cast<int32_t>(pi.pointerFlags);
        ev.esHistorico = esHist;

        bool subpixel = false;
        calcularCoordenadasCliente(hwnd, pi, ev.xPx, ev.yPx, subpixel);

        int32_t f = 0;
        if (subpixel) f |= FLAG_SUBPIXEL_HIMETRIC;
        if (pi.pointerFlags & POINTER_FLAG_INCONTACT) f |= FLAG_EN_CONTACTO;
        if (pti.touchMask & TOUCH_MASK_PRESSURE) {
            f |= FLAG_TIENE_PRESION;
            ev.presion = static_cast<float>(pti.pressure) / 1024.0f;
        }
        if (pti.touchMask & TOUCH_MASK_CONTACTAREA) {
            ev.contactoAnchoPx = static_cast<float>(pti.rcContact.right - pti.rcContact.left);
            ev.contactoAltoPx  = static_cast<float>(pti.rcContact.bottom - pti.rcContact.top);
            if (ev.contactoAnchoPx < 0.0f) ev.contactoAnchoPx = -ev.contactoAnchoPx;
            if (ev.contactoAltoPx < 0.0f) ev.contactoAltoPx = -ev.contactoAltoPx;
        }
        ev.flagsBool = f;
        ev.tiempoMs = (pi.dwTime != 0)
            ? static_cast<int64_t>(pi.dwTime)
            : static_cast<int64_t>(GetTickCount64());
        pushEvento(ev);
    };

    if (uMsg == WM_POINTERUPDATE) {
        UINT32 count = 32;
        POINTER_TOUCH_INFO hist[32];
        if (GetPointerTouchInfoHistory(pointerId, &count, hist) && count > 0) {
            if (count > 32) count = 32;
            for (int i = static_cast<int>(count) - 1; i >= 0; --i) {
                emitir(hist[i], (i > 0) ? 1 : 0);
            }
            return;
        }
    }

    POINTER_TOUCH_INFO pti{};
    if (!GetPointerTouchInfo(pointerId, &pti)) return;
    emitir(pti, 0);
}

void procesarMensajeGenerico(HWND hwnd, UINT uMsg, UINT32 pointerId, POINTER_INPUT_TYPE pt) {
    POINTER_INFO pi{};
    if (!GetPointerInfo(pointerId, &pi)) return;

    RawPointerEvent ev{};
    ev.pointerId = static_cast<int32_t>(pointerId);
    ev.tipo = mapearTipo(pt);
    ev.accion = mapearAccion(uMsg, pi.pointerFlags);
    ev.pointerFlags = static_cast<int32_t>(pi.pointerFlags);
    ev.esHistorico = 0;

    bool subpixel = false;
    calcularCoordenadasCliente(hwnd, pi, ev.xPx, ev.yPx, subpixel);

    int32_t f = 0;
    if (subpixel) f |= FLAG_SUBPIXEL_HIMETRIC;
    if (pi.pointerFlags & POINTER_FLAG_INCONTACT) f |= FLAG_EN_CONTACTO;
    if (pi.pointerFlags & POINTER_FLAG_SECONDBUTTON) f |= FLAG_BOTON_SECUNDARIO;
    ev.flagsBool = f;
    ev.tiempoMs = (pi.dwTime != 0)
        ? static_cast<int64_t>(pi.dwTime)
        : static_cast<int64_t>(GetTickCount64());
    pushEvento(ev);
}

void manejarMensajePointer(HWND hwnd, UINT uMsg, WPARAM wParam) {
    const UINT32 pointerId = GET_POINTERID_WPARAM(wParam);
    POINTER_INPUT_TYPE pt = PT_POINTER;
    if (!GetPointerType(pointerId, &pt)) return;

    switch (pt) {
        case PT_PEN:
            procesarMensajePen(hwnd, uMsg, pointerId);
            break;
        case PT_TOUCH:
            procesarMensajeTouch(hwnd, uMsg, pointerId);
            break;
        default:
            procesarMensajeGenerico(hwnd, uMsg, pointerId, pt);
            break;
    }
}

LRESULT CALLBACK hookWndProc(
    HWND hwnd,
    UINT uMsg,
    WPARAM wParam,
    LPARAM lParam
) {
    WNDPROC origProc = nullptr;
    AcquireSRWLockShared(&g_procMapLock);
    auto it = g_origProcs.find(hwnd);
    if (it != g_origProcs.end()) {
        origProc = it->second;
    }
    ReleaseSRWLockShared(&g_procMapLock);

    switch (uMsg) {
        case WM_POINTERENTER:
        case WM_POINTERDOWN:
        case WM_POINTERUPDATE:
        case WM_POINTERUP:
        case WM_POINTERLEAVE:
        case WM_POINTERCAPTURECHANGED:
            manejarMensajePointer(hwnd, uMsg, wParam);
            break;

        case WM_SETTINGCHANGE: {
            if (lParam != 0) {
                const wchar_t* param = reinterpret_cast<const wchar_t*>(lParam);
                if (wcsicmp(param, L"ConvertibleSlateMode") == 0) {
                    g_ultimoSlateMode.store(GetSystemMetrics(SM_CONVERTIBLESLATEMODE), std::memory_order_release);
                    g_cambioSlateMode.store(true, std::memory_order_release);
                }
            }
            break;
        }

        case WM_NCDESTROY: {
            AcquireSRWLockExclusive(&g_procMapLock);
            g_origProcs.erase(hwnd);
            ReleaseSRWLockExclusive(&g_procMapLock);
            if (origProc) {
                SetWindowLongPtrW(hwnd, GWLP_WNDPROC, reinterpret_cast<LONG_PTR>(origProc));
            }
            break;
        }
    }

    if (origProc) {
        return CallWindowProcW(origProc, hwnd, uMsg, wParam, lParam);
    }
    return DefWindowProcW(hwnd, uMsg, wParam, lParam);
}

bool engancharHwnd(HWND hwnd) {
    if (!hwnd || !IsWindow(hwnd)) return false;

    WNDPROC actual = reinterpret_cast<WNDPROC>(GetWindowLongPtrW(hwnd, GWLP_WNDPROC));
    if (!actual) return false;
    if (actual == hookWndProc) return true;

    AcquireSRWLockExclusive(&g_procMapLock);
    g_origProcs[hwnd] = actual;
    ReleaseSRWLockExclusive(&g_procMapLock);

    SetLastError(0);
    LONG_PTR prevLong = SetWindowLongPtrW(hwnd, GWLP_WNDPROC, reinterpret_cast<LONG_PTR>(hookWndProc));
    if (prevLong == 0 && GetLastError() != 0) {
        AcquireSRWLockExclusive(&g_procMapLock);
        g_origProcs.erase(hwnd);
        ReleaseSRWLockExclusive(&g_procMapLock);
        return false;
    }

    WNDPROC prev = reinterpret_cast<WNDPROC>(prevLong);
    if (prev && prev != hookWndProc && prev != actual) {
        AcquireSRWLockExclusive(&g_procMapLock);
        g_origProcs[hwnd] = prev;
        ReleaseSRWLockExclusive(&g_procMapLock);
    }
    g_hookedHwnds.push_back(hwnd);
    return true;
}

BOOL CALLBACK enumChildCallback(HWND child, LPARAM /*lParam*/) {
    if (engancharHwnd(child)) {
        if (!g_coordHwnd) {
            g_coordHwnd = child;
        }
    }
    return TRUE;
}

void desinstalarTodoInterno() {
    for (HWND hwnd : g_hookedHwnds) {
        if (!hwnd || !IsWindow(hwnd)) continue;
        WNDPROC orig = nullptr;
        AcquireSRWLockExclusive(&g_procMapLock);
        auto it = g_origProcs.find(hwnd);
        if (it != g_origProcs.end()) {
            orig = it->second;
            g_origProcs.erase(it);
        }
        ReleaseSRWLockExclusive(&g_procMapLock);

        if (orig) {
            WNDPROC actual = reinterpret_cast<WNDPROC>(GetWindowLongPtrW(hwnd, GWLP_WNDPROC));
            if (actual == hookWndProc) {
                SetWindowLongPtrW(hwnd, GWLP_WNDPROC, reinterpret_cast<LONG_PTR>(orig));
            }
        }
    }
    g_hookedHwnds.clear();
    g_rootHwnd = nullptr;
    g_coordHwnd = nullptr;
}

// Carga dinámica de JAWT_GetAWT para obtener el HWND de ComposeWindow/SkiaLayer sin enlazar jawt.lib
using JawtGetAwtFn = jboolean (JNICALL*)(JNIEnv*, JAWT*);

jlong obtenerHwndConJawt(JNIEnv* env, jobject component) {
    if (!component) return 0;

    HMODULE jawtMod = GetModuleHandleW(L"jawt.dll");
    if (!jawtMod) {
        jawtMod = LoadLibraryW(L"jawt.dll");
    }
    if (!jawtMod) return 0;

    auto getAwt = reinterpret_cast<JawtGetAwtFn>(
        reinterpret_cast<void*>(GetProcAddress(jawtMod, "JAWT_GetAWT")));
    if (!getAwt) return 0;

    JAWT awt{};
    awt.version = JAWT_VERSION_9;
    if (!getAwt(env, &awt)) {
        awt.version = JAWT_VERSION_1_4;
        if (!getAwt(env, &awt)) return 0;
    }

    JAWT_DrawingSurface* ds = awt.GetDrawingSurface(env, component);
    if (!ds) return 0;

    jlong result = 0;
    jint lock = ds->Lock(ds);
    if ((lock & JAWT_LOCK_ERROR) == 0) {
        JAWT_DrawingSurfaceInfo* dsi = ds->GetDrawingSurfaceInfo(ds);
        if (dsi && dsi->platformInfo) {
            auto* winInfo = reinterpret_cast<JAWT_Win32DrawingSurfaceInfo*>(dsi->platformInfo);
            result = reinterpret_cast<jlong>(winInfo->hwnd);
            ds->FreeDrawingSurfaceInfo(dsi);
        }
        ds->Unlock(ds);
    }
    awt.FreeDrawingSurface(ds);
    return result;
}

struct BusquedaVentanaCtx {
    DWORD pid;
    std::wstring tituloBuscado;
    HWND encontradaExacta;
    HWND encontradaVisible;
};

BOOL CALLBACK enumWindowsPidCallback(HWND hwnd, LPARAM lParam) {
    auto* ctx = reinterpret_cast<BusquedaVentanaCtx*>(lParam);
    DWORD winPid = 0;
    GetWindowThreadProcessId(hwnd, &winPid);
    if (winPid != ctx->pid || !IsWindowVisible(hwnd)) return TRUE;

    wchar_t buf[512]{};
    GetWindowTextW(hwnd, buf, 512);
    if (!ctx->tituloBuscado.empty() && ctx->tituloBuscado == buf) {
        ctx->encontradaExacta = hwnd;
        return FALSE;
    }
    if (!ctx->encontradaVisible && GetWindow(hwnd, GW_OWNER) == nullptr) {
        ctx->encontradaVisible = hwnd;
    }
    return TRUE;
}

} // namespace

extern "C" {

JNIEXPORT jstring JNICALL
Java_com_conexion_apuntes_desktop_entrada_WinInkNativo_obtenerVersionNativa(
    JNIEnv* env,
    jobject /*thiz*/
) {
    return env->NewStringUTF("apuntes_winink 1.0 (WM_POINTER + HIMETRIC + SlateMode)");
}

JNIEXPORT jlong JNICALL
Java_com_conexion_apuntes_desktop_entrada_WinInkNativo_obtenerHwndComponente(
    JNIEnv* env,
    jobject /*thiz*/,
    jobject component
) {
    return obtenerHwndConJawt(env, component);
}

JNIEXPORT jboolean JNICALL
Java_com_conexion_apuntes_desktop_entrada_WinInkNativo_instalarHook(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong hwndRootLong,
    jlong hwndCoordLong
) {
    HWND root = reinterpret_cast<HWND>(static_cast<intptr_t>(hwndRootLong));
    if (!root || !IsWindow(root)) return JNI_FALSE;

    AcquireSRWLockExclusive(&g_hookLock);
    desinstalarTodoInterno();

    g_rootHwnd = root;
    HWND coord = reinterpret_cast<HWND>(static_cast<intptr_t>(hwndCoordLong));
    g_coordHwnd = (coord && IsWindow(coord)) ? coord : nullptr;

    const bool okRoot = engancharHwnd(root);
    EnumChildWindows(root, enumChildCallback, 0);
    if (!g_coordHwnd) {
        g_coordHwnd = root;
    }
    g_ultimoSlateMode.store(GetSystemMetrics(SM_CONVERTIBLESLATEMODE), std::memory_order_release);
    ReleaseSRWLockExclusive(&g_hookLock);

    return okRoot ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_conexion_apuntes_desktop_entrada_WinInkNativo_desinstalarHook(
    JNIEnv* /*env*/,
    jobject /*thiz*/
) {
    AcquireSRWLockExclusive(&g_hookLock);
    desinstalarTodoInterno();
    ReleaseSRWLockExclusive(&g_hookLock);
}

JNIEXPORT jint JNICALL
Java_com_conexion_apuntes_desktop_entrada_WinInkNativo_drenarEventos(
    JNIEnv* env,
    jobject /*thiz*/,
    jintArray intsOut,
    jfloatArray floatsOut,
    jlongArray longsOut,
    jint maxEventos
) {
    if (!intsOut || !floatsOut || !longsOut || maxEventos <= 0) return 0;

    const jsize capI = env->GetArrayLength(intsOut) / INTS_POR_EVENTO;
    const jsize capF = env->GetArrayLength(floatsOut) / FLOATS_POR_EVENTO;
    const jsize capL = env->GetArrayLength(longsOut) / LONGS_POR_EVENTO;
    jsize limite = maxEventos;
    if (capI < limite) limite = capI;
    if (capF < limite) limite = capF;
    if (capL < limite) limite = capL;
    if (limite <= 0) return 0;

    std::vector<RawPointerEvent> lote;
    AcquireSRWLockExclusive(&g_ringLock);
    size_t n = g_ringCount;
    if (n > static_cast<size_t>(limite)) n = static_cast<size_t>(limite);
    lote.resize(n);
    for (size_t i = 0; i < n; ++i) {
        lote[i] = g_ring[(g_ringHead + i) % RING_CAPACIDAD];
    }
    g_ringHead = (g_ringHead + n) % RING_CAPACIDAD;
    g_ringCount -= n;
    ReleaseSRWLockExclusive(&g_ringLock);

    if (n == 0) return 0;

    std::vector<jint> bufI(n * INTS_POR_EVENTO);
    std::vector<jfloat> bufF(n * FLOATS_POR_EVENTO);
    std::vector<jlong> bufL(n * LONGS_POR_EVENTO);

    for (size_t i = 0; i < n; ++i) {
        const RawPointerEvent& e = lote[i];
        const size_t oi = i * INTS_POR_EVENTO;
        bufI[oi + 0] = e.pointerId;
        bufI[oi + 1] = e.tipo;
        bufI[oi + 2] = e.accion;
        bufI[oi + 3] = e.flagsBool;
        bufI[oi + 4] = e.penFlags;
        bufI[oi + 5] = e.penMask;
        bufI[oi + 6] = e.pointerFlags;
        bufI[oi + 7] = e.esHistorico;

        const size_t of = i * FLOATS_POR_EVENTO;
        bufF[of + 0] = e.xPx;
        bufF[of + 1] = e.yPx;
        bufF[of + 2] = e.presion;
        bufF[of + 3] = e.tiltX;
        bufF[of + 4] = e.tiltY;
        bufF[of + 5] = e.contactoAnchoPx;
        bufF[of + 6] = e.contactoAltoPx;

        bufL[i] = e.tiempoMs;
    }

    env->SetIntArrayRegion(intsOut, 0, static_cast<jsize>(bufI.size()), bufI.data());
    env->SetFloatArrayRegion(floatsOut, 0, static_cast<jsize>(bufF.size()), bufF.data());
    env->SetLongArrayRegion(longsOut, 0, static_cast<jsize>(bufL.size()), bufL.data());

    return static_cast<jint>(n);
}

JNIEXPORT jint JNICALL
Java_com_conexion_apuntes_desktop_entrada_WinInkNativo_obtenerSlateMode(
    JNIEnv* /*env*/,
    jobject /*thiz*/
) {
    int32_t modo = GetSystemMetrics(SM_CONVERTIBLESLATEMODE);
    g_ultimoSlateMode.store(modo, std::memory_order_release);
    return static_cast<jint>(modo);
}

JNIEXPORT jboolean JNICALL
Java_com_conexion_apuntes_desktop_entrada_WinInkNativo_consumirCambioSlateMode(
    JNIEnv* /*env*/,
    jobject /*thiz*/
) {
    return g_cambioSlateMode.exchange(false, std::memory_order_acq_rel) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jlong JNICALL
Java_com_conexion_apuntes_desktop_entrada_WinInkNativo_buscarHwndProcesoActual(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring tituloJ
) {
    BusquedaVentanaCtx ctx{};
    ctx.pid = GetCurrentProcessId();
    if (tituloJ) {
        const jchar* chars = env->GetStringChars(tituloJ, nullptr);
        jsize len = env->GetStringLength(tituloJ);
        if (chars && len > 0) {
            ctx.tituloBuscado.assign(reinterpret_cast<const wchar_t*>(chars), static_cast<size_t>(len));
        }
        if (chars) env->ReleaseStringChars(tituloJ, chars);
    }
    EnumWindows(enumWindowsPidCallback, reinterpret_cast<LPARAM>(&ctx));
    HWND res = ctx.encontradaExacta ? ctx.encontradaExacta : ctx.encontradaVisible;
    return reinterpret_cast<jlong>(res);
}

JNIEXPORT jint JNICALL
Java_com_conexion_apuntes_desktop_entrada_WinInkNativo_obtenerDigitizerCaps(
    JNIEnv* /*env*/,
    jobject /*thiz*/
) {
    return static_cast<jint>(GetSystemMetrics(SM_DIGITIZER));
}

JNIEXPORT jint JNICALL
Java_com_conexion_apuntes_desktop_entrada_WinInkNativo_obtenerMaxTouches(
    JNIEnv* /*env*/,
    jobject /*thiz*/
) {
    return static_cast<jint>(GetSystemMetrics(SM_MAXIMUMTOUCHES));
}

JNIEXPORT jint JNICALL
Java_com_conexion_apuntes_desktop_entrada_WinInkNativo_obtenerDpiVentana(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong hwndLong
) {
    HWND hwnd = reinterpret_cast<HWND>(static_cast<intptr_t>(hwndLong));
    return static_cast<jint>(obtenerDpiSeguro(hwnd));
}

} // extern "C"
