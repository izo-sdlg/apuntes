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
#include <objbase.h>
#include <shobjidl.h>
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
std::atomic<bool> g_cambioPantalla{false};

// Monitor nativo de portapapeles (WM_CLIPBOARDUPDATE en ventana HWND_MESSAGE + lectura CF_DIB / PNG / CF_UNICODETEXT)
SRWLOCK g_clipLifecycleLock = SRWLOCK_INIT;
std::atomic<bool> g_clipRunning{false};
std::atomic<HWND> g_clipHwnd{nullptr};
std::atomic<HANDLE> g_clipUpdateEvent{nullptr};
std::atomic<int32_t> g_clipLastSeq{0};
HANDLE g_clipThread = nullptr;
HANDLE g_clipReadyEvent = nullptr;
std::atomic<bool> g_clipReadyOk{false};
std::atomic<UINT> g_cfPng{0};
std::atomic<UINT> g_cfExcludeMonitor{0};

constexpr wchar_t CLIP_WND_CLASS[] = L"ApuntesWinClipboardMonitorClass";

HANDLE obtenerEventoCambioClipboard() {
    HANDLE ev = g_clipUpdateEvent.load(std::memory_order_acquire);
    if (ev) return ev;
    HANDLE nuevo = CreateEventW(nullptr, TRUE, FALSE, nullptr); // manual-reset
    if (!nuevo) return nullptr;
    HANDLE esperado = nullptr;
    if (g_clipUpdateEvent.compare_exchange_strong(esperado, nuevo, std::memory_order_acq_rel)) {
        return nuevo;
    }
    CloseHandle(nuevo);
    return esperado;
}

UINT obtenerCfPng() {
    UINT v = g_cfPng.load(std::memory_order_acquire);
    if (v != 0) return v;
    v = RegisterClipboardFormatW(L"PNG");
    g_cfPng.store(v, std::memory_order_release);
    return v;
}

UINT obtenerCfExcludeMonitor() {
    UINT v = g_cfExcludeMonitor.load(std::memory_order_acquire);
    if (v != 0) return v;
    v = RegisterClipboardFormatW(L"ExcludeClipboardContentFromMonitorProcessing");
    g_cfExcludeMonitor.store(v, std::memory_order_release);
    return v;
}

bool abrirPortapapelesSeguro() {
    for (int i = 0; i < 12; ++i) {
        if (OpenClipboard(nullptr)) return true;
        Sleep(20);
    }
    return false;
}

bool esContenidoPortapapelesExcluido() {
    const UINT cfExcl = obtenerCfExcludeMonitor();
    return cfExcl != 0 && IsClipboardFormatAvailable(cfExcl) != FALSE;
}

LRESULT CALLBACK clipMonitorWndProc(HWND hwnd, UINT uMsg, WPARAM wParam, LPARAM lParam) {
    if (uMsg == WM_CLIPBOARDUPDATE) {
        g_clipLastSeq.store(static_cast<int32_t>(GetClipboardSequenceNumber()), std::memory_order_release);
        HANDLE ev = g_clipUpdateEvent.load(std::memory_order_acquire);
        if (ev) SetEvent(ev);
        return 0;
    }
    return DefWindowProcW(hwnd, uMsg, wParam, lParam);
}

DWORD WINAPI clipMonitorThreadProc(LPVOID /*param*/) {
    HINSTANCE hInst = GetModuleHandleW(nullptr);
    WNDCLASSEXW wc{};
    wc.cbSize = sizeof(wc);
    if (!GetClassInfoExW(hInst, CLIP_WND_CLASS, &wc)) {
        wc.lpfnWndProc = clipMonitorWndProc;
        wc.hInstance = hInst;
        wc.lpszClassName = CLIP_WND_CLASS;
        RegisterClassExW(&wc);
    }

    HWND hwnd = CreateWindowExW(
        0, CLIP_WND_CLASS, L"", 0,
        0, 0, 0, 0,
        HWND_MESSAGE, nullptr, hInst, nullptr);

    bool ok = false;
    if (hwnd) {
        ok = AddClipboardFormatListener(hwnd) != FALSE;
        if (!ok) {
            DestroyWindow(hwnd);
            hwnd = nullptr;
        }
    }

    g_clipHwnd.store(hwnd, std::memory_order_release);
    g_clipReadyOk.store(ok, std::memory_order_release);
    if (g_clipReadyEvent) SetEvent(g_clipReadyEvent);

    if (!ok) {
        g_clipRunning.store(false, std::memory_order_release);
        return 0;
    }

    MSG msg{};
    while (GetMessageW(&msg, nullptr, 0, 0) > 0) {
        TranslateMessage(&msg);
        DispatchMessageW(&msg);
    }

    RemoveClipboardFormatListener(hwnd);
    DestroyWindow(hwnd);
    g_clipHwnd.store(nullptr, std::memory_order_release);
    g_clipRunning.store(false, std::memory_order_release);
    return 0;
}

bool copiarFormatoPortapapeles(UINT formato, size_t maxBytes, std::vector<uint8_t>& out) {
    HANDLE hData = GetClipboardData(formato);
    if (!hData) return false;
    const SIZE_T sz = GlobalSize(hData);
    if (sz == 0 || sz > maxBytes) return false;
    const void* ptr = GlobalLock(hData);
    if (!ptr) return false;
    out.resize(static_cast<size_t>(sz));
    std::memcpy(out.data(), ptr, static_cast<size_t>(sz));
    GlobalUnlock(hData);
    return true;
}

// Carga dinámica de GetDpiForWindow para compatibilidad con todas las builds Win10/Win11
using GetDpiForWindowFn = UINT (WINAPI*)(HWND);
GetDpiForWindowFn g_getDpiForWindow = nullptr;
std::atomic<bool> g_dpiFnResuelto{false};

// Soporte nativo de tema oscuro Windows 10 1903+ / Windows 11 (uxtheme.dll + dwmapi.dll)
using SetPreferredAppModeFn = int (WINAPI*)(int);
using FlushMenuThemesFn = void (WINAPI*)();
using DwmSetWindowAttributeFn = HRESULT (WINAPI*)(HWND, DWORD, LPCVOID, DWORD);

constexpr DWORD APUNTES_DWMWA_USE_IMMERSIVE_DARK_MODE_BEFORE_20H1 = 19;
constexpr DWORD APUNTES_DWMWA_USE_IMMERSIVE_DARK_MODE = 20;

void aplicarModoOscuroUxtheme(int preferredAppMode) {
    HMODULE hUx = GetModuleHandleW(L"uxtheme.dll");
    if (!hUx) hUx = LoadLibraryW(L"uxtheme.dll");
    if (!hUx) return;

    auto setPreferred = reinterpret_cast<SetPreferredAppModeFn>(
        reinterpret_cast<void*>(GetProcAddress(hUx, MAKEINTRESOURCEA(135))));
    if (setPreferred) {
        setPreferred(preferredAppMode); // 1 = AllowDark, 2 = ForceDark, 3 = ForceLight
    }
    auto flushMenus = reinterpret_cast<FlushMenuThemesFn>(
        reinterpret_cast<void*>(GetProcAddress(hUx, MAKEINTRESOURCEA(136))));
    if (flushMenus) {
        flushMenus();
    }
}

bool aplicarBarraTituloOscura(HWND hwnd, bool oscuro) {
    if (!hwnd || !IsWindow(hwnd)) return false;
    HMODULE hDwm = GetModuleHandleW(L"dwmapi.dll");
    if (!hDwm) hDwm = LoadLibraryW(L"dwmapi.dll");
    if (!hDwm) return false;

    auto setAttr = reinterpret_cast<DwmSetWindowAttributeFn>(
        reinterpret_cast<void*>(GetProcAddress(hDwm, "DwmSetWindowAttribute")));
    if (!setAttr) return false;

    BOOL valor = oscuro ? TRUE : FALSE;
    HRESULT hr = setAttr(hwnd, APUNTES_DWMWA_USE_IMMERSIVE_DARK_MODE, &valor, sizeof(valor));
    if (FAILED(hr)) {
        hr = setAttr(hwnd, APUNTES_DWMWA_USE_IMMERSIVE_DARK_MODE_BEFORE_20H1, &valor, sizeof(valor));
    }
    return SUCCEEDED(hr);
}

// Normaliza pi.dwTime (32-bit GetTickCount) al mismo reloj monotónico 64-bit que GetTickCount64()
int64_t normalizarTiempoMs(DWORD dwTime) {
    const uint64_t ahora64 = GetTickCount64();
    if (dwTime == 0) return static_cast<int64_t>(ahora64);
    const uint32_t lowNow = static_cast<uint32_t>(ahora64 & 0xFFFFFFFFULL);
    const int32_t diff = static_cast<int32_t>(dwTime - lowNow);
    return static_cast<int64_t>(ahora64) + static_cast<int64_t>(diff);
}

std::wstring jstringToWstring(JNIEnv* env, jstring jstr) {
    if (!jstr) return {};
    const jchar* chars = env->GetStringChars(jstr, nullptr);
    jsize len = env->GetStringLength(jstr);
    std::wstring out;
    if (chars && len > 0) {
        out.assign(reinterpret_cast<const wchar_t*>(chars), static_cast<size_t>(len));
    }
    if (chars) env->ReleaseStringChars(jstr, chars);
    return out;
}

std::vector<std::wstring> dividirPorPipe(const std::wstring& texto) {
    std::vector<std::wstring> partes;
    if (texto.empty()) return partes;
    size_t ini = 0;
    while (ini <= texto.size()) {
        size_t pos = texto.find(L'|', ini);
        if (pos == std::wstring::npos) {
            partes.push_back(texto.substr(ini));
            break;
        }
        partes.push_back(texto.substr(ini, pos - ini));
        ini = pos + 1;
    }
    return partes;
}

// Listener COM para actualizar automáticamente la extensión (.xopp <-> .pdf) al cambiar "Tipo:" en Guardar
class DialogTypeChangeEvents final : public IFileDialogEvents {
public:
    explicit DialogTypeChangeEvents(std::vector<std::wstring> extensiones)
        : m_extensiones(std::move(extensiones)) {}

    IFACEMETHODIMP QueryInterface(REFIID riid, void** ppv) override {
        if (!ppv) return E_POINTER;
        if (riid == IID_IUnknown || riid == IID_IFileDialogEvents) {
            *ppv = static_cast<IFileDialogEvents*>(this);
            AddRef();
            return S_OK;
        }
        *ppv = nullptr;
        return E_NOINTERFACE;
    }

    IFACEMETHODIMP_(ULONG) AddRef() override {
        return static_cast<ULONG>(InterlockedIncrement(&m_ref));
    }

    IFACEMETHODIMP_(ULONG) Release() override {
        ULONG r = static_cast<ULONG>(InterlockedDecrement(&m_ref));
        if (r == 0) delete this;
        return r;
    }

    IFACEMETHODIMP OnFileOk(IFileDialog*) override { return S_OK; }
    IFACEMETHODIMP OnFolderChanging(IFileDialog*, IShellItem*) override { return S_OK; }
    IFACEMETHODIMP OnFolderChange(IFileDialog*) override { return S_OK; }
    IFACEMETHODIMP OnSelectionChange(IFileDialog*) override { return S_OK; }
    IFACEMETHODIMP OnShareViolation(IFileDialog*, IShellItem*, FDE_SHAREVIOLATION_RESPONSE*) override { return E_NOTIMPL; }

    IFACEMETHODIMP OnTypeChange(IFileDialog* pfd) override {
        if (!pfd || m_extensiones.empty()) return S_OK;
        UINT idx = 0; // 1-based
        if (SUCCEEDED(pfd->GetFileTypeIndex(&idx)) && idx >= 1 && idx <= m_extensiones.size()) {
            const std::wstring& ext = m_extensiones[idx - 1];
            pfd->SetDefaultExtension(ext.c_str());
            if (!ext.empty()) {
                PWSTR actual = nullptr;
                if (SUCCEEDED(pfd->GetFileName(&actual)) && actual) {
                    std::wstring nombre(actual);
                    CoTaskMemFree(actual);
                    const size_t dot = nombre.find_last_of(L'.');
                    if (dot != std::wstring::npos && dot > 0) {
                        const std::wstring extActual = nombre.substr(dot + 1);
                        bool esConocida = false;
                        for (const auto& cand : m_extensiones) {
                            if (!cand.empty() && wcsicmp(extActual.c_str(), cand.c_str()) == 0) {
                                esConocida = true;
                                break;
                            }
                        }
                        if (esConocida) {
                            std::wstring nuevo = nombre.substr(0, dot + 1) + ext;
                            if (nuevo != nombre) {
                                pfd->SetFileName(nuevo.c_str());
                            }
                        }
                    }
                }
            }
        }
        return S_OK;
    }

    IFACEMETHODIMP OnOverwrite(IFileDialog*, IShellItem*, FDE_OVERWRITE_RESPONSE*) override { return E_NOTIMPL; }

private:
    LONG m_ref = 1;
    std::vector<std::wstring> m_extensiones;
};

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
                ev.tiempoMs = normalizarTiempoMs(pi.dwTime);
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
    ev.tiempoMs = normalizarTiempoMs(pi.dwTime);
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
        ev.tiempoMs = normalizarTiempoMs(pi.dwTime);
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
    ev.tiempoMs = normalizarTiempoMs(pi.dwTime);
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

        case WM_DISPLAYCHANGE:
        case WM_DPICHANGED: {
            g_cambioPantalla.store(true, std::memory_order_release);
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
    // Activar AllowDark lo antes posible para que los diálogos COM modernos respeten el tema oscuro de Windows 11
    aplicarModoOscuroUxtheme(1);
    return env->NewStringUTF("apuntes_winink 1.2 (WM_POINTER + HIMETRIC + SlateMode + IFileDialog + Clipboard)");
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

JNIEXPORT jboolean JNICALL
Java_com_conexion_apuntes_desktop_entrada_WinInkNativo_consumirCambioPantalla(
    JNIEnv* /*env*/,
    jobject /*thiz*/
) {
    return g_cambioPantalla.exchange(false, std::memory_order_acq_rel) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jlong JNICALL
Java_com_conexion_apuntes_desktop_entrada_WinInkNativo_obtenerTamanoClienteEmpaquetado(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong hwndLong
) {
    HWND hwnd = reinterpret_cast<HWND>(static_cast<intptr_t>(hwndLong));
    if (!hwnd || !IsWindow(hwnd)) return 0;
    RECT rc{};
    if (!GetClientRect(hwnd, &rc)) return 0;
    const uint64_t w = static_cast<uint64_t>(rc.right > rc.left ? (rc.right - rc.left) : 0);
    const uint64_t h = static_cast<uint64_t>(rc.bottom > rc.top ? (rc.bottom - rc.top) : 0);
    return static_cast<jlong>((w << 32) | (h & 0xFFFFFFFFULL));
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

JNIEXPORT jlong JNICALL
Java_com_conexion_apuntes_desktop_entrada_WinInkNativo_obtenerTickMs(
    JNIEnv* /*env*/,
    jobject /*thiz*/
) {
    return static_cast<jlong>(GetTickCount64());
}

JNIEXPORT jboolean JNICALL
Java_com_conexion_apuntes_desktop_entrada_WinInkNativo_aplicarTemaVentana(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong hwndLong,
    jboolean oscuro
) {
    // AllowDark (1) en modo Día sigue el modo oscuro del sistema para diálogos; ForceDark (2) en modo Noche
    aplicarModoOscuroUxtheme(oscuro ? 2 : 1);
    HWND hwnd = reinterpret_cast<HWND>(static_cast<intptr_t>(hwndLong));
    return aplicarBarraTituloOscura(hwnd, oscuro == JNI_TRUE) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_conexion_apuntes_desktop_entrada_WinInkNativo_mostrarDialogoArchivo(
    JNIEnv* env,
    jobject /*thiz*/,
    jlong hwndOwnerLong,
    jboolean esGuardar,
    jstring tituloJ,
    jstring nombreSugeridoJ,
    jstring carpetaInicialJ,
    jstring etiquetaFiltroJ,
    jstring patronFiltroJ,
    jstring extensionDefectoJ,
    jint indiceFiltroInicial,
    jint modoTemaDialogo
) {
    const std::wstring titulo = jstringToWstring(env, tituloJ);
    const std::wstring nombreSugerido = jstringToWstring(env, nombreSugeridoJ);
    const std::wstring carpetaInicial = jstringToWstring(env, carpetaInicialJ);
    const std::vector<std::wstring> etiquetas = dividirPorPipe(jstringToWstring(env, etiquetaFiltroJ));
    const std::vector<std::wstring> patrones = dividirPorPipe(jstringToWstring(env, patronFiltroJ));
    const std::vector<std::wstring> extensionesIn = dividirPorPipe(jstringToWstring(env, extensionDefectoJ));

    // 1 = AllowDark (sigue Windows 11), 2 = ForceDark, 3 = ForceLight
    const int modoUx = (modoTemaDialogo >= 1 && modoTemaDialogo <= 3) ? static_cast<int>(modoTemaDialogo) : 1;
    aplicarModoOscuroUxtheme(modoUx);

    HRESULT hrInit = CoInitializeEx(nullptr, COINIT_APARTMENTTHREADED | COINIT_DISABLE_OLE1DDE);
    const bool debeDesinicializar = SUCCEEDED(hrInit);
    if (FAILED(hrInit) && hrInit != RPC_E_CHANGED_MODE) {
        return nullptr;
    }

    std::wstring rutaSeleccionada;
    IFileDialog* pDialog = nullptr;
    HRESULT hrCreate = CoCreateInstance(
        esGuardar ? CLSID_FileSaveDialog : CLSID_FileOpenDialog,
        nullptr,
        CLSCTX_INPROC_SERVER,
        esGuardar ? IID_IFileSaveDialog : IID_IFileOpenDialog,
        reinterpret_cast<void**>(&pDialog));

    if (SUCCEEDED(hrCreate) && pDialog) {
        DWORD opts = 0;
        if (SUCCEEDED(pDialog->GetOptions(&opts))) {
            opts |= FOS_FORCEFILESYSTEM | FOS_PATHMUSTEXIST;
            if (esGuardar) {
                opts |= FOS_OVERWRITEPROMPT | FOS_NOREADONLYRETURN;
            } else {
                opts |= FOS_FILEMUSTEXIST;
            }
            pDialog->SetOptions(opts);
        }

        if (!titulo.empty()) {
            pDialog->SetTitle(titulo.c_str());
        }

        std::vector<std::wstring> extPorFiltro;
        const size_t numPares = (etiquetas.size() < patrones.size()) ? etiquetas.size() : patrones.size();
        if (numPares > 0) {
            std::vector<COMDLG_FILTERSPEC> filtros;
            filtros.reserve(numPares + 1);
            extPorFiltro.reserve(numPares + 1);
            for (size_t i = 0; i < numPares; ++i) {
                if (!etiquetas[i].empty() && !patrones[i].empty()) {
                    filtros.push_back({ etiquetas[i].c_str(), patrones[i].c_str() });
                    extPorFiltro.push_back(i < extensionesIn.size() ? extensionesIn[i] : L"");
                }
            }
            filtros.push_back({ L"Todos los archivos (*.*)", L"*.*" });
            extPorFiltro.push_back(L"");

            pDialog->SetFileTypes(static_cast<UINT>(filtros.size()), filtros.data());
            UINT idxIni = (indiceFiltroInicial >= 1 && static_cast<size_t>(indiceFiltroInicial) <= filtros.size())
                ? static_cast<UINT>(indiceFiltroInicial)
                : 1u;
            pDialog->SetFileTypeIndex(idxIni);
            if (idxIni >= 1 && idxIni <= extPorFiltro.size() && !extPorFiltro[idxIni - 1].empty()) {
                pDialog->SetDefaultExtension(extPorFiltro[idxIni - 1].c_str());
            }
        } else if (!extensionesIn.empty() && !extensionesIn[0].empty()) {
            pDialog->SetDefaultExtension(extensionesIn[0].c_str());
        }

        if (!nombreSugerido.empty()) {
            pDialog->SetFileName(nombreSugerido.c_str());
        }

        if (!carpetaInicial.empty()) {
            IShellItem* pFolder = nullptr;
            if (SUCCEEDED(SHCreateItemFromParsingName(
                    carpetaInicial.c_str(), nullptr, IID_IShellItem, reinterpret_cast<void**>(&pFolder))) && pFolder) {
                pDialog->SetFolder(pFolder);
                pFolder->Release();
            }
        }

        DialogTypeChangeEvents* events = nullptr;
        DWORD cookie = 0;
        bool advised = false;
        if (esGuardar && extPorFiltro.size() > 1) {
            events = new DialogTypeChangeEvents(extPorFiltro);
            advised = SUCCEEDED(pDialog->Advise(events, &cookie));
        }

        HWND owner = reinterpret_cast<HWND>(static_cast<intptr_t>(hwndOwnerLong));
        if (owner && !IsWindow(owner)) owner = nullptr;

        HRESULT hrShow = pDialog->Show(owner);
        if (SUCCEEDED(hrShow)) {
            IShellItem* pItem = nullptr;
            if (SUCCEEDED(pDialog->GetResult(&pItem)) && pItem) {
                PWSTR pszPath = nullptr;
                if (SUCCEEDED(pItem->GetDisplayName(SIGDN_FILESYSPATH, &pszPath)) && pszPath) {
                    rutaSeleccionada.assign(pszPath);
                    CoTaskMemFree(pszPath);
                }
                pItem->Release();
            }
        }

        if (advised) {
            pDialog->Unadvise(cookie);
        }
        if (events) {
            events->Release();
        }
        pDialog->Release();
        if (owner && IsWindow(owner)) {
            SetForegroundWindow(owner);
        }
    }

    if (debeDesinicializar) {
        CoUninitialize();
    }

    if (rutaSeleccionada.empty()) {
        return nullptr;
    }
    return env->NewString(
        reinterpret_cast<const jchar*>(rutaSeleccionada.c_str()),
        static_cast<jsize>(rutaSeleccionada.size()));
}

// =========================================================================
// PORTAPAPELES NATIVO WIN32 (WM_CLIPBOARDUPDATE + CF_UNICODETEXT + CF_DIB / PNG)
// =========================================================================

JNIEXPORT jboolean JNICALL
Java_com_conexion_apuntes_desktop_entrada_WinInkNativo_iniciarMonitorPortapapeles(
    JNIEnv* /*env*/,
    jobject /*thiz*/
) {
    AcquireSRWLockExclusive(&g_clipLifecycleLock);
    if (g_clipRunning.load(std::memory_order_acquire) && g_clipHwnd.load(std::memory_order_acquire) != nullptr) {
        ReleaseSRWLockExclusive(&g_clipLifecycleLock);
        return JNI_TRUE;
    }

    obtenerEventoCambioClipboard();
    g_clipLastSeq.store(static_cast<int32_t>(GetClipboardSequenceNumber()), std::memory_order_release);
    g_clipReadyOk.store(false, std::memory_order_release);
    g_clipRunning.store(true, std::memory_order_release);

    if (g_clipReadyEvent) {
        CloseHandle(g_clipReadyEvent);
        g_clipReadyEvent = nullptr;
    }
    g_clipReadyEvent = CreateEventW(nullptr, TRUE, FALSE, nullptr);
    if (!g_clipReadyEvent) {
        g_clipRunning.store(false, std::memory_order_release);
        ReleaseSRWLockExclusive(&g_clipLifecycleLock);
        return JNI_FALSE;
    }

    g_clipThread = CreateThread(nullptr, 0, clipMonitorThreadProc, nullptr, 0, nullptr);
    if (!g_clipThread) {
        CloseHandle(g_clipReadyEvent);
        g_clipReadyEvent = nullptr;
        g_clipRunning.store(false, std::memory_order_release);
        ReleaseSRWLockExclusive(&g_clipLifecycleLock);
        return JNI_FALSE;
    }

    WaitForSingleObject(g_clipReadyEvent, 2000);
    CloseHandle(g_clipReadyEvent);
    g_clipReadyEvent = nullptr;

    const bool ok = g_clipReadyOk.load(std::memory_order_acquire);
    if (!ok) {
        WaitForSingleObject(g_clipThread, 1000);
        CloseHandle(g_clipThread);
        g_clipThread = nullptr;
        g_clipRunning.store(false, std::memory_order_release);
    }
    ReleaseSRWLockExclusive(&g_clipLifecycleLock);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_conexion_apuntes_desktop_entrada_WinInkNativo_detenerMonitorPortapapeles(
    JNIEnv* /*env*/,
    jobject /*thiz*/
) {
    AcquireSRWLockExclusive(&g_clipLifecycleLock);
    g_clipRunning.store(false, std::memory_order_release);
    HWND hwnd = g_clipHwnd.load(std::memory_order_acquire);
    if (hwnd) {
        PostMessageW(hwnd, WM_QUIT, 0, 0);
    }
    HANDLE ev = g_clipUpdateEvent.load(std::memory_order_acquire);
    if (ev) {
        SetEvent(ev);
    }
    if (g_clipThread) {
        WaitForSingleObject(g_clipThread, 2000);
        CloseHandle(g_clipThread);
        g_clipThread = nullptr;
    }
    ReleaseSRWLockExclusive(&g_clipLifecycleLock);
}

JNIEXPORT jint JNICALL
Java_com_conexion_apuntes_desktop_entrada_WinInkNativo_obtenerSecuenciaPortapapeles(
    JNIEnv* /*env*/,
    jobject /*thiz*/
) {
    return static_cast<jint>(GetClipboardSequenceNumber());
}

JNIEXPORT jint JNICALL
Java_com_conexion_apuntes_desktop_entrada_WinInkNativo_esperarCambioPortapapeles(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jint secuenciaConocida,
    jint timeoutMs
) {
    HANDLE ev = obtenerEventoCambioClipboard();
    if (ev) {
        ResetEvent(ev);
    }
    const int32_t actualAntes = static_cast<int32_t>(GetClipboardSequenceNumber());
    if (actualAntes != secuenciaConocida || timeoutMs <= 0 || !g_clipRunning.load(std::memory_order_acquire)) {
        return static_cast<jint>(actualAntes);
    }
    if (ev) {
        WaitForSingleObject(ev, static_cast<DWORD>(timeoutMs));
    } else {
        Sleep(static_cast<DWORD>(timeoutMs > 200 ? 200 : timeoutMs));
    }
    return static_cast<jint>(GetClipboardSequenceNumber());
}

JNIEXPORT jstring JNICALL
Java_com_conexion_apuntes_desktop_entrada_WinInkNativo_leerTextoPortapapeles(
    JNIEnv* env,
    jobject /*thiz*/,
    jint maxCaracteres
) {
    if (!IsClipboardFormatAvailable(CF_UNICODETEXT)) {
        return nullptr;
    }
    if (!abrirPortapapelesSeguro()) {
        return nullptr;
    }

    std::wstring texto;
    const size_t limiteChars = (maxCaracteres > 0) ? static_cast<size_t>(maxCaracteres) : 524288u;
    if (!esContenidoPortapapelesExcluido()) {
        HANDLE hData = GetClipboardData(CF_UNICODETEXT);
        if (hData) {
            const SIZE_T bytes = GlobalSize(hData);
            const wchar_t* ptr = static_cast<const wchar_t*>(GlobalLock(hData));
            if (ptr && bytes >= sizeof(wchar_t)) {
                const size_t maxEnMem = static_cast<size_t>(bytes / sizeof(wchar_t));
                const size_t tope = (maxEnMem < limiteChars) ? maxEnMem : limiteChars;
                size_t len = 0;
                while (len < tope && ptr[len] != L'\0') {
                    ++len;
                }
                texto.assign(ptr, len);
            }
            if (ptr) GlobalUnlock(hData);
        }
    }
    CloseClipboard();

    if (texto.empty()) return nullptr;
    return env->NewString(
        reinterpret_cast<const jchar*>(texto.c_str()),
        static_cast<jsize>(texto.size()));
}

JNIEXPORT jboolean JNICALL
Java_com_conexion_apuntes_desktop_entrada_WinInkNativo_escribirTextoPortapapeles(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring textoJ
) {
    if (!textoJ) return JNI_FALSE;
    const std::wstring texto = jstringToWstring(env, textoJ);
    const size_t bytes = (texto.size() + 1) * sizeof(wchar_t);

    HGLOBAL hMem = GlobalAlloc(GMEM_MOVEABLE, bytes);
    if (!hMem) return JNI_FALSE;
    void* dst = GlobalLock(hMem);
    if (!dst) {
        GlobalFree(hMem);
        return JNI_FALSE;
    }
    if (!texto.empty()) {
        std::memcpy(dst, texto.data(), texto.size() * sizeof(wchar_t));
    }
    static_cast<wchar_t*>(dst)[texto.size()] = L'\0';
    GlobalUnlock(hMem);

    if (!abrirPortapapelesSeguro()) {
        GlobalFree(hMem);
        return JNI_FALSE;
    }

    bool ok = false;
    if (EmptyClipboard()) {
        if (SetClipboardData(CF_UNICODETEXT, hMem) != nullptr) {
            hMem = nullptr; // Ahora Windows es dueño de la memoria
            ok = true;
        }
    }
    CloseClipboard();
    if (hMem) GlobalFree(hMem);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jbyteArray JNICALL
Java_com_conexion_apuntes_desktop_entrada_WinInkNativo_leerImagenCrudaPortapapeles(
    JNIEnv* env,
    jobject /*thiz*/,
    jint maxBytesCrudos
) {
    const UINT cfPng = obtenerCfPng();
    const bool hayPng = (cfPng != 0 && IsClipboardFormatAvailable(cfPng) != FALSE);
    const bool hayDibV5 = (IsClipboardFormatAvailable(CF_DIBV5) != FALSE);
    const bool hayDib = (IsClipboardFormatAvailable(CF_DIB) != FALSE);
    if (!hayPng && !hayDibV5 && !hayDib) {
        return nullptr;
    }
    if (!abrirPortapapelesSeguro()) {
        return nullptr;
    }

    const size_t limite = (maxBytesCrudos > 0) ? static_cast<size_t>(maxBytesCrudos) : (64u * 1024u * 1024u);
    std::vector<uint8_t> datos;
    if (!esContenidoPortapapelesExcluido()) {
        static const uint8_t PNG_SIG[8] = {0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
        if (cfPng != 0 && IsClipboardFormatAvailable(cfPng)) {
            std::vector<uint8_t> cand;
            if (copiarFormatoPortapapeles(cfPng, limite, cand) &&
                cand.size() >= 24 &&
                std::memcmp(cand.data(), PNG_SIG, 8) == 0) {
                datos = std::move(cand);
            }
        }
        if (datos.empty() && IsClipboardFormatAvailable(CF_DIBV5)) {
            std::vector<uint8_t> cand;
            if (copiarFormatoPortapapeles(CF_DIBV5, limite, cand) && cand.size() >= 40) {
                datos = std::move(cand);
            }
        }
        if (datos.empty() && IsClipboardFormatAvailable(CF_DIB)) {
            std::vector<uint8_t> cand;
            if (copiarFormatoPortapapeles(CF_DIB, limite, cand) && cand.size() >= 40) {
                datos = std::move(cand);
            }
        }
    }
    CloseClipboard();

    if (datos.empty()) return nullptr;
    jbyteArray arr = env->NewByteArray(static_cast<jsize>(datos.size()));
    if (!arr) return nullptr;
    env->SetByteArrayRegion(arr, 0, static_cast<jsize>(datos.size()), reinterpret_cast<const jbyte*>(datos.data()));
    return arr;
}

} // extern "C"
