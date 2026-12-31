# Plan de Ejecución Técnico e Interactivo — Apuntes Windows «Papel Calmo» (IdeaPad 5 2-en-1 + PC)

> **Archivo de control vivo e ingeniería exclusivo de Windows (carril independiente de Android).**
> Lectura complementaria obligatoria:
> - Especificación técnica y decisiones de arquitectura Windows: [`PLAN_WINDOWS.md`](PLAN_WINDOWS.md)
> - Especificación visual 1:1 (tokens, medidas, gestos): [`diseno/ESPECIFICACION_DISENO.md`](diseno/ESPECIFICACION_DISENO.md)
> - Referencia visual offline 1:1: [`diseno/maqueta_papel_calmo.html`](diseno/maqueta_papel_calmo.html)
> - Plan de ejecución independiente de Android (Fases 1–5): [`PLAN_EJECUCION.md`](PLAN_EJECUCION.md)

---

## 🤖 PROMPT INDEXADO OBLIGATORIO PARA EL AGENTE

```text
[INSTRUCCIONES DE EJECUCIÓN ESTRICTA — LEER ANTES DE ACTUAR]

Eres el ingeniero implementador de Apuntes para Windows (PC escritorio + Lenovo IdeaPad 5 2-en-1).
Este archivo (PLAN_EJECUCION_WINDOWS.md) es tu contrato de ejecución y panel de control.
Debes cumplir ESTAS 7 REGLAS SIN EXCEPCIÓN:

R1. AUTO-EDICIÓN OBLIGATORIA DE ESTE ARCHIVO:
    Cada vez que completes y verifiques una tarea (ej. W1.1), DEBES editar
    PLAN_EJECUCION_WINDOWS.md en ese mismo turno:
      - Cambia `[ ]` por `[x]` en la tarea completada.
      - Actualiza el conteo y porcentaje en "Índice y Tablero de Progreso".
      - Actualiza "PUNTO DE CONTINUACIÓN ACTUAL" (siguiente ID y archivos modificados).

R2. REGLA DE PUERTA ESTRICTA DEL 100% (PROHIBIDO SALTAR DE FASE):
    NO puedes empezar, diseñar código ni tocar archivos de la Fase W(N+1) mientras la
    Fase W(N) no esté terminada al 100%. Una fase solo está al 100% cuando:
      (a) TODAS las tareas base `[ ]` de la Fase W(N) estén en `[x]`,
      (b) TODAS las "Modificaciones Adicionales del Usuario" (`WN.A*`) estén en `[x]`,
      (c) TODOS los "Criterios de Verificación (Gate)" (`GWN.*`) estén en `[x]`, y
      (d) El usuario haya dado su APROBACIÓN EXPLÍCITA (`🔒 CIERRE OFICIAL`).

R3. MODIFICACIONES ADICIONALES DURANTE O AL TERMINAR UNA FASE:
    Si el usuario pide cualquier cambio, mejora, ajuste visual o función extra durante la
    programación de la Fase W(N) o al revisarla al final:
      - Agrégalo inmediatamente como un nuevo ítem `[ ] WN.A1`, `[ ] WN.A2`, etc. dentro
        de "Modificaciones Adicionales del Usuario" de la Fase W(N) (con sus archivos y plan).
      - Implementa, verifica y marca `[x]` cada modificación.
      - La Fase W(N) NO se cierra mientras exista un solo `WN.A*` en `[ ]`.

R4. CEREMONIA DE CIERRE DE FASE Y FLUJO GIT (MONOREPO + RAMA `windows`):
    Cuando todos los checkboxes de la Fase W(N) (excepto `🔒 CIERRE OFICIAL`) estén en `[x]`:
      - Cambia el estado de la fase en el Tablero a `⏳ ESPERANDO APROBACIÓN`.
      - DETENTE y entrega un resumen técnico claro (archivos tocados, pruebas corridas y
        verificación visual contra `diseno/maqueta_papel_calmo.html`).
      - Pregunta explícitamente: "¿Apruebas cerrar la Fase W(N) al 100% para fusionarla a
        `main` y pasar a la Fase W(N+1), o quieres añadir alguna modificación adicional?"
      - SOLO tras aprobación explícita marca `[x] 🔒 CIERRE OFICIAL`, cambia la fase
        a `✅ COMPLETADA (100%)`, cambia W(N+1) de `🔒 BLOQUEADA` a `🟡 EN PROGRESO`
        y (si el usuario lo confirma) haz merge limpio de `windows` → `main`.

R5. AISLAMIENTO ESTRICTO DE ANDROID (CERO REGRESIONES EN `tableta/`):
    - NUNCA modifiques `PLAN_EJECUCION.md` desde tareas de Windows.
    - `tableta/` y `windows/` mantienen proyectos Gradle SEPARADOS (nunca mezclar
      AGP 9.0.1 con Compose Multiplatform Desktop en el mismo `settings.gradle.kts`).
    - Ambos comparten únicamente `nucleo/` (Kotlin JVM puro, 0 imports `android.*`)
      vía Gradle `includeBuild("../nucleo")`.
    - Cualquier cambio en `nucleo/` o `tableta/` obliga a verificar inmediatamente
      `testDebugUnitTest`, `assembleDebug` y `assembleRelease` en `tableta/`.

R6. FIDELIDAD VISUAL 1:1 OBLIGATORIA:
    Cada pantalla, cápsula, blur (`26dp` en Haze Skiko), color (`Color(0xFF...)`), radio,
    gesto y regla debe coincidir EXACTAMENTE 1:1 con `diseno/ESPECIFICACION_DISENO.md` y
    `diseno/maqueta_papel_calmo.html`, adaptando únicamente ergonomía de Windows (DPI,
    atajos de teclado, hover cursor en Modo Escritorio y Modo Tablet 2-en-1).

R7. REPORTE DE PROGRESO EN CADA TURNO:
    Al finalizar cada turno donde avances tareas, indica explícitamente qué IDs marcaste
    como `[x]` en `PLAN_EJECUCION_WINDOWS.md`, qué comandos de verificación pasaron y cuál
    es el siguiente ID pendiente.
```

---

## 💬 Prompts Rápidos para el Usuario (Copiar y Pegar en cualquier chat)

- **Empezar o retomar Windows en un chat nuevo:**
  > `Lee PLAN_EJECUCION_WINDOWS.md y PLAN_WINDOWS.md y sigue sus reglas obligatorias. Verifica que estamos en la rama windows, dime en qué ID estamos y comencemos con la fase activa.`
- **Añadir una modificación durante o al final de la fase activa:**
  > `Agrega esta modificación adicional a la fase activa en PLAN_EJECUCION_WINDOWS.md y ejecútala antes de cerrar la fase: [tu cambio aquí]`
- **Aprobar el cierre y desbloquear la siguiente fase:**
  > `Apruebo cerrar la Fase actual de Windows al 100%. Marca el cierre oficial en PLAN_EJECUCION_WINDOWS.md y desbloquea la siguiente fase.`

---

## 📍 PUNTO DE CONTINUACIÓN ACTUAL

- **Rama Git activa:** `windows` *(monorepo `izo-sdlg/apuntes`; commits con prefijo `nucleo(W*):` / `windows(W*):`; merge a `main` solo al cerrar cada Gate `GW*`)*
- **Fase activa:** `Fase W6 — Empaquetado Release (Apuntes.exe / .msi), Paridad Avanzada y Cierre` (`🟡 EN PROGRESO`)
- **Siguiente tarea pendiente:** `W6.3` (validación física final del usuario en los 3 dispositivos: IdeaPad 5 `archivar = false` ↔ PC Escritorio `archivar = true` ↔ Honor Pad 9) + Gate `GW6.1`–`GW6.5` y `🔒 CIERRE OFICIAL` *(el código de `W6.1`, `W6.2`, retiro limpio de Tkinter en `W6.3` y `W6.4` ya está completado y verificado)*.
- **Último hito completado:** `W6.A3` (blindaje de sincronización 3 dispositivos: Android deja de generar/subir `.pdf` espejo duplicado y verifica Drive al abrir en Editor + emparejamiento alias `Arqui` ↔ `Arquitectura de Computadores`; `ArchivadorBandejas` unifica carpetas alias y resguarda copia PC ante subida divergente de tablet; `BibliotecaDesktopViewModel` oculta cualquier PDF espejo duplicado; `VigilanteDrive` incorpora linaje XML `<!-- apuntes-parent:... -->` 100 % válido en `Xournal++ 1.3.8` + respaldo local para materializar automáticamente conflictos offline reales tras reconexión Drive sin falsos positivos; `52/52` tests `windows/`, `42/42` `nucleo/`, R5 completo `tableta/`, APK instalado en Honor Pad 9 y Release `v1.0.0-w6-rc2` publicado en `izo-sdlg/descargas-personales`).
- **Entorno verificado en la PC de desarrollo (`MS-7E56`, Windows):**
  - JDK 21 (`C:\Program Files\Eclipse Adoptium\jdk-21.0.12.101-hotspot`) y JDK 25 (`C:\Program Files\Eclipse Adoptium\jdk-25.0.5.10002-hotspot`)
  - Gradle 9.1.0 disponible en caché (`%USERPROFILE%\.gradle\wrapper\dists\gradle-9.1.0-bin\...\gradle-9.1.0\bin\gradle.bat`)
  - Compilador nativo C/C++ x64 listo: MSYS2 UCRT64 (`C:\msys64\ucrt64\bin\gcc.exe` 16.2.0 y `g++.exe`)
- **Hardware objetivo de pruebas:**
  - **Lenovo IdeaPad 5 2-en-1** + lápiz activo USB-C (4,096 niveles de presión, inclinación, 2 botones laterales, sin borrador trasero) — *prioridad principal: escritura cómoda con rechazo de palma nativo, desplazamiento/zoom con dedos y escritura exclusiva con lápiz*.
  - **PC Escritorio (`MS-7E56`)** + tableta gráfica USB (con Windows Ink y respaldo mouse).
- **Última actualización:** `2026-12-31` (`W6.A3` completada, instalada en Honor Pad 9 y publicada como `v1.0.0-w6-rc2` en `izo-sdlg/descargas-personales` → pendiente re-verificación rápida del Bloque D por el usuario y aprobación explícita para `🔒 CIERRE OFICIAL FASE W6`).

---

## 📊 Índice y Tablero de Progreso

| Fase | Nombre | Tareas Base | Modif. Usuario | Estado | Enlace |
|---|---|---:|---:|---|---|
| **Fase W1** | Base Modular (`nucleo/` compartido + Esqueleto `windows/` «Papel Calmo») | 5 / 5 (100%) | 0 / 0 | ✅ COMPLETADA (100%) | [Ir a Fase W1](#fase-w1--base-modular-nucleo-compartido--esqueleto-windows-papel-calmo) |
| **Fase W2** | Puente Nativo Windows Ink (`apuntes_winink.dll`) + Diagnóstico en IdeaPad 5 2-en-1 | 4 / 4 (100%) | 0 / 0 | ✅ COMPLETADA (100%) | [Ir a Fase W2](#fase-w2--puente-nativo-windows-ink-apuntes_wininkdll--diagnóstico-en-ideapad-5-2-en-1) |
| **Fase W3** | Lienzo GPU Skia + Rechazo de Palma + Editor MVP Usable en IdeaPad 5 | 6 / 6 (100%) | 5 / 5 | ✅ COMPLETADA (100%) | [Ir a Fase W3](#fase-w3--lienzo-gpu-skia--rechazo-de-palma--editor-mvp-usable-en-ideapad-5) |
| **Fase W4** | PDFs Vectoriales + Biblioteca «Papel Calmo» + Sync Seguro con Drive | 5 / 5 (100%) | 5 / 5 | ✅ COMPLETADA (100%) | [Ir a Fase W4](#fase-w4--pdfs-vectoriales--biblioteca-papel-calmo--sync-seguro-con-drive) |
| **Fase W5** | Servidor Local Wi-Fi (`:8787`) + Sincronización de Bandejas (Reemplazo Python) | 4 / 4 (100%) | 5 / 5 | ✅ COMPLETADA (100%) | [Ir a Fase W5](#fase-w5--servidor-local-wi-fi-8787--portapapeles-compartido-reemplazo-python) |
| **Fase W6** | Empaquetado Release (`Apuntes.exe` / `.msi`), Paridad Avanzada y Cierre | 3 / 4 (75%) | 3 / 3 | 🟡 EN PROGRESO | [Ir a Fase W6](#fase-w6--empaquetado-release-apuntesexe--msi-paridad-avanzada-y-cierre) |

> **Estados:** `🔒 BLOQUEADA` → `🟡 EN PROGRESO` → `⏳ ESPERANDO APROBACIÓN` → `✅ COMPLETADA (100%)`

---

## 🗂️ Mapa de Arquitectura y Aislamiento (Monorepo Seguro)

```text
conexion/ (repo GitHub: izo-sdlg/apuntes)
├── nucleo/                          # Proyecto Gradle independiente (Kotlin JVM puro, 0 android.*)
│   ├── settings.gradle.kts          # rootProject.name = "apuntes-nucleo"
│   ├── build.gradle.kts             # kotlin("jvm"), kxml2, junit
│   └── src/
│       ├── main/kotlin/com/conexion/apuntes/
│       │   ├── documento/           # ModeloDocumento, CodecXopp (kxml2), JournalAutoguardado (File), HistorialComandos
│       │   ├── motor/               # IndiceEspacial, MotorBorrador, MaquinaPuntaQuieta,
│       │   │                        # DetectorTapMultidedo, FiltroRechazoPalma, CurvaPresionLapiz
│       │   └── datos/               # GestorMateriasPuro (sin SharedPreferences/Context)
│       └── test/kotlin/...          # Tests JVM compartidos (validan Android + Windows a la vez)
│
├── tableta/                         # Proyecto Gradle Android (AGP 9.0.1 — SIN Compose Multiplatform)
│   └── settings.gradle.kts          # includeBuild("../nucleo") + include(":app")
│
└── windows/                         # Proyecto Gradle Desktop independiente (Compose Desktop + Skia + Haze)
    ├── settings.gradle.kts          # includeBuild("../nucleo") + include(":app")
    ├── gradle/libs.versions.toml
    ├── native/                      # Código C/C++ Win32 (compilado con MSYS2 UCRT64 gcc/g++)
    │   ├── apuntes_winink.cpp       # WM_POINTER*, GetPointerPenInfoHistory, HIMETRIC, SlateMode, Clipboard DIB
    │   └── compilar_dll.ps1         # Script reproducible -> genera apuntes_winink.dll x64
    └── app/
        └── src/main/kotlin/com/conexion/apuntes/desktop/
            ├── MainDesktop.kt
            ├── tema/                # PaletaPapelCalmo, IconosPapelCalmo, AppleGlass (Haze Skiko)
            ├── entrada/             # PuenteWinInk, GestorEntradaWindows, DetectorModoDispositivo, DiagnosticoLapizWindows
            ├── lienzo/              # MotorTrazoSkia, RenderizadorFondoSkia, CacheTeselasSkia, LienzoDesktop
            ├── editor/              # PantallaEditorDesktop, BarraFlotanteDesktop, IslaDocumentosDesktop, HaloPuntaQuieta
            ├── biblioteca/          # PantallaBibliotecaDesktop, BibliotecaDesktopViewModel
            ├── documento/           # ExportadorPdfDesktop (PDFBox JVM), RenderizadorPdfDesktop, RenderizadorPreviewDesktop
            ├── datos/               # BaseDatosDesktop (sqlite-jdbc + FTS5), ConfigToml, VigilanteDrive
            └── red/                 # ServidorLocalDesktop (:8787), PortapapelesWindows (WM_CLIPBOARDUPDATE)
```

---

## Fase W1 — Base Modular (`nucleo/` compartido + Esqueleto `windows/` «Papel Calmo»)

- **Estado:** `✅ COMPLETADA (100%)`
- **Objetivo:** Crear la librería pura `nucleo/` con las piezas ya probadas de Android, enlazarla en `tableta/` verificando **0 regresiones en Android**, y levantar el proyecto independiente `windows/` con Compose Desktop + Skia + Haze (blur real `26dp`) y la paleta «Papel Calmo» 1:1 en Día y Noche.

### Tareas Base (Fase W1)

- [x] **W1.1 — Actualizar `.gitignore` y crear proyecto Gradle `nucleo/` (Kotlin JVM puro)**
  - **Archivos a modificar/crear:** `.gitignore`, `nucleo/settings.gradle.kts`, `nucleo/build.gradle.kts`, `nucleo/gradle/libs.versions.toml`
  - **Qué hacer:**
    - Añadir a `.gitignore` los directorios de build y binarios generados de `nucleo/` y `windows/` (`nucleo/.gradle/`, `nucleo/build/`, `windows/.gradle/`, `windows/.kotlin/`, `windows/build/`, `windows/app/build/`, `*.dll`, `*.msi`, `*.o`, `*.obj`).
    - Configurar `nucleo/` con `group = "com.conexion.apuntes"`, `kotlin("jvm")`, Java 17 target (compatible tanto con Android `tableta/` como con Desktop `windows/`), `kxml2` (para `CodecXopp`) y `junit`.
  - **Verificación:** `gradle test` en `nucleo/` termina con código `0`.

- [x] **W1.2 — Extraer núcleo puro a `nucleo/` y migrar sus tests JVM**
  - **Archivos a mover/adaptar hacia `nucleo/src/main/kotlin/com/conexion/apuntes/`:**
    - `documento/ModeloDocumento.kt` *(0 imports Android — directo)*
    - `documento/HistorialComandos.kt` *(0 imports Android — directo)*
    - `documento/CodecXopp.kt` *(sustituir `android.util.Xml` por `XmlPullParserFactory.newInstance()` de `kxml2`)*
    - `documento/JournalAutoguardado.kt` *(recibir `directorioBase: File` en constructor; dejar wrapper ligero Android en `tableta/` pasando `context.filesDir`)*
    - `motor/IndiceEspacial.kt` *(0 imports Android — directo)*
    - `motor/MotorBorrador.kt` *(0 imports Android — directo)*
    - `motor/MaquinaPuntaQuieta.kt`, `DetectorTapMultidedo.kt`, `FiltroRechazoPalma.kt` *(extraídos desde `GestorEntradaStylus.kt` manteniendo exactamente los mismos nombres y paquete)*
    - `datos/GestorMateriasPuro.kt` *(lógica pura `normalizarClave`, `combinar`, `aplicarEdicion`, modelos `MateriaGuardada` y `ResultadoEdicionMateria`, conservando `GestorMaterias.kt` en Android como adaptador de `SharedPreferences`)*
    - Mover los tests unitarios JVM correspondientes a `nucleo/src/test/kotlin/`.
  - **Verificación:** Todos los tests JVM de `nucleo/` (codec `.xopp` round-trip, journal, borrador 3 modos, índice espacial, punta quieta, tap multidedo, rechazo palma, gestor de materias) pasan al 100%.

- [x] **W1.3 — Conectar `tableta/` (Android) a `../nucleo` vía `includeBuild` sin regresiones**
  - **Archivos a modificar:** `tableta/settings.gradle.kts`, `tableta/app/build.gradle.kts`, wrappers mínimos en `tableta/app/src/main/java/com/conexion/apuntes/`
  - **Qué hacer:**
    - Añadir `includeBuild("../nucleo")` en `tableta/settings.gradle.kts` y `implementation("com.conexion.apuntes:nucleo")` en `tableta/app/build.gradle.kts`.
    - Eliminar duplicados en `tableta/app/` que ya viven en `nucleo/`.
  - **Verificación obligatoria (Regla R5):** En `tableta/`, ejecutar `testDebugUnitTest`, `assembleDebug`, `assembleRelease` y `lintVitalRelease` — todos en verde con **0 regresiones**.

- [x] **W1.4 — Crear proyecto independiente `windows/` (Compose Desktop + Skia + Haze)**
  - **Archivos a crear:** `windows/settings.gradle.kts`, `windows/build.gradle.kts`, `windows/gradle/libs.versions.toml`, `windows/app/build.gradle.kts`, `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/MainDesktop.kt`
  - **Qué hacer:**
    - Configurar Compose Multiplatform Desktop (`compose.desktop.currentOs`), `includeBuild("../nucleo")`, `dev.chrisbanes.haze:haze` (soporte nativo Skiko Desktop), `kotlinx-coroutines-swing` y `junit`.
    - Configurar ventana nativa Windows con icono «Papel Calmo» y título limpio, arranque rápido y soporte DPI de Windows (`100%–200%`).
  - **Verificación:** `gradle :app:run` en `windows/` abre la ventana nativa sin errores en Skia/Direct3D12.

- [x] **W1.5 — Sistema visual «Papel Calmo» 1:1 en `windows/` (Paleta, Iconos y `AppleGlass` con Haze Skiko)**
  - **Archivos a crear:**
    - `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/tema/PaletaPapelCalmo.kt`
    - `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/tema/IconosPapelCalmo.kt`
    - `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/tema/AppleGlass.kt`
  - **Qué hacer:**
    - Portar fielmente 1:1 todos los tokens Light (*Papel Cálido*) / Dark (*Noche Mate*), vectores `1.75dp` (`StrokeCap.Round`) y el modificador `appleGlass` (`26dp` blur real vía Haze sobre Skiko + borde hairline + brillo especular superior).
    - Mostrar vista de verificación inicial (hoja cuadriculada + cápsula Apple Glass flotante + toggle Día/Noche) confirmando que `nucleo/` carga un `Documento` de prueba.
  - **Verificación:** Comprobar visualmente blur real sobre cuadrícula en Día y Noche en Windows + `gradle test` en `windows/`.

### Modificaciones Adicionales del Usuario (Fase W1)
> *(Vacío por ahora — el agente registrará aquí cualquier cambio adicional como `[ ] W1.A1`, etc.)*

### Puerta de Salida — Gate Fase W1 (100% Obligatorio)
- [x] `GW1.1` `nucleo/` compila y pasa 100% de sus tests JVM con 0 imports `android.*`.
- [x] `GW1.2` `tableta/` (Android) pasa `testDebugUnitTest`, `assembleDebug`, `assembleRelease` y `lintVitalRelease` sin regresiones.
- [x] `GW1.3` `windows/` compila y abre ventana nativa «Papel Calmo» con blur real (`26dp`) en Día y Noche.
- [x] 🔒 **CIERRE OFICIAL FASE W1 APROBADO POR EL USUARIO** *(Cerrada 100%, fusionada a `main`, Fase W2 desbloqueada).*

---

## Fase W2 — Puente Nativo Windows Ink (`apuntes_winink.dll`) + Diagnóstico en IdeaPad 5 2-en-1

- **Estado:** `✅ COMPLETADA (100%)`
- **Objetivo:** Construir el subsistema nativo Win32 `WM_POINTER` que AWT/Swing no ofrece (presión real, inclinación, historial de alta frecuencia `GetPointerPenInfoHistory`, separación estricta `PT_PEN` vs `PT_TOUCH` vs `PT_MOUSE`, 2 botones laterales y detección de bisagra 360°), y calibrarlo empíricamente en la **Lenovo IdeaPad 5 2-en-1** real.

### Tareas Base (Fase W2)

- [x] **W2.1 — Librería Nativa `apuntes_winink.dll` (C/C++ Win32 puro vía MSYS2 UCRT64)**
  - **Archivos a crear:** `windows/native/apuntes_winink.cpp`, `windows/native/compilar_dll.ps1`
  - **Qué implementar:**
    - Subclasificación del `HWND` de Skiko/AWT (`SetWindowSubclass` en `comctl32.dll`, enlace estático `-static-libgcc -static-libstdc++` para 0 dependencias externas en cualquier PC Windows).
    - Interceptar `WM_POINTERENTER`, `WM_POINTERDOWN`, `WM_POINTERUPDATE`, `WM_POINTERUP`, `WM_POINTERLEAVE`, `WM_POINTERCAPTURECHANGED`.
    - Extraer historial completo `GetPointerPenInfoHistory` en orden cronológico + precisión sub-píxel `HIMETRIC` (`ptHimetricLocationRaw` / `GetPointerDeviceRects`) + `pressure` (0..1024 → `0f..1f`), `tiltX`/`tiltY`, `PEN_FLAG_BARREL`, `PEN_FLAG_ERASER`, `PEN_FLAG_INVERTED`, `POINTER_FLAG_SECONDBUTTON` y `rcContact` en `PT_TOUCH` (área de contacto para rechazo de palma).
    - Detectar bisagra 360°: `GetSystemMetrics(SM_CONVERTIBLESLATEMODE)` al iniciar y al recibir `WM_SETTINGCHANGE` (`ConvertibleSlateMode`).
    - Exponer interfaz JNI limpia hacia Kotlin (`instalarHook(hwnd)`, `desinstalarHook(hwnd)`, `drenarEventos(...)`, `obtenerSlateMode()`).
  - **Verificación:** `compilar_dll.ps1` genera `apuntes_winink.dll` x64 sin warnings y carga limpiamente en JVM 21/25.

- [x] **W2.2 — Puente Kotlin (`PuenteWinInk.kt`) + Detector de Modo (`DetectorModoDispositivo.kt`)**
  - **Archivos a crear:**
    - `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/entrada/EventoPunteroWin.kt`
    - `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/entrada/PuenteWinInk.kt`
    - `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/entrada/DetectorModoDispositivo.kt`
  - **Qué implementar:**
    - Carga automática de `apuntes_winink.dll` desde recursos empaquetados (extraída a `%LOCALAPPDATA%\Apuntes\native\`) con degradación segura a respaldo mouse si falla.
    - Obtención del `HWND` nativo de `ComposeWindow` (`JAWT` o `FindWindow` por título único temporal / reflexión segura) y despacho de `EventoPunteroWin` a `StateFlow` / cola lock-free.
    - `DetectorModoDispositivo`: `Auto` (`SM_CONVERTIBLESLATEMODE`: `0` → Tablet 2-en-1, `1` → Escritorio) + override manual (`Tablet 2-en-1` / `Escritorio`).
  - **Verificación:** Tests JVM de lógica de modo/eventos + ejecución en Windows verificando recepción en vivo de eventos y cambio manual de modo.

- [x] **W2.3 — Pantalla `DiagnosticoLapizWindows` + Paquete Portable de Calibración**
  - **Archivos a crear:** `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/entrada/DiagnosticoLapizWindows.kt`
  - **Qué implementar:**
    - Lienzo de diagnóstico en vivo estilo «Papel Calmo» que muestra y permite copiar al portapapeles un reporte JSON/texto con: `tipo` (`PEN`/`TOUCH`/`MOUSE`), `accion`, `x/y` sub-píxel, `pressure` (actual/min/max), `tiltX/Y`, `Hz` reales del historial, flags exactos de los 2 botones laterales (`botonBarril`, `botonSecundario`, `borradorInvertido`), `rcContact` táctil y `SlateMode` en tiempo real al doblar la bisagra 360°.
    - Generar paquete portable (`createDistributable` o script rápido) para copiar y ejecutar sin instalar nada en la **Lenovo IdeaPad 5 2-en-1**.
  - **Verificación:** Arranque del paquete portable en Windows.

- [x] **W2.4 — Calibración Empírica Real en Lenovo IdeaPad 5 2-en-1 (y Tableta Gráfica USB)**
  - **Archivos a crear/actualizar:** `nucleo/src/main/kotlin/com/conexion/apuntes/motor/CurvaPresionLapiz.kt`, `PLAN_WINDOWS.md` (anotar hallazgos reales de hardware)
  - **Qué hacer:**
    - Correr `DiagnosticoLapizWindows` en la **Lenovo IdeaPad 5 2-en-1** probando: trazo suave/fuerte, inclinación, apoyar palma completa mientras escribes, deslizar 1 dedo y pellizcar 2 dedos, pulsar botón lateral inferior y botón lateral superior, y plegar/desplegar bisagra 360°.
    - Registrar constantes exactas en `CurvaPresionLapiz.kt` (`perfil_2en1` y `perfil_tableta_grafica`).
  - **Verificación:** Reporte real verificado y mapeo de ambos botones laterales confirmado.

### Modificaciones Adicionales del Usuario (Fase W2)
> *(Vacío por ahora — el agente registrará aquí cualquier cambio adicional como `[ ] W2.A1`, etc.)*

### Puerta de Salida — Gate Fase W2 (100% Obligatorio)
- [x] `GW2.1` `apuntes_winink.dll` entrega `PT_PEN` con presión, inclinación e historial `GetPointerPenInfoHistory` sin pérdida de puntos.
- [x] `GW2.2` Separación real verificada en IdeaPad 5: `PT_PEN` y `PT_TOUCH` llegan distinguidos con `rcContact` para rechazo de palma.
- [x] `GW2.3` Flags exactos de los 2 botones laterales del lápiz Lenovo y cambio automático de bisagra `SlateMode 0 ↔ 1` validados en hardware real.
- [x] 🔒 **CIERRE OFICIAL FASE W2 APROBADO POR EL USUARIO** *(Cerrada 100%, fusionada a `main`, Fase W3 desbloqueada).*

---

## Fase W3 — Lienzo GPU Skia + Rechazo de Palma + Editor MVP Usable en IdeaPad 5

- **Estado:** `✅ COMPLETADA (100%)`
- **Objetivo:** Entregar un **Editor MVP 100% usable a diario en la Lenovo IdeaPad 5 2-en-1** (y en PC escritorio) con escritura fluida por lápiz, **rechazo de palma nativo impecable**, **desplazamiento/zoom cómodo con los dedos**, 2 botones laterales configurables, estética 1:1 «Papel Calmo» y guardado compatible `.xopp` v4.

### Tareas Base (Fase W3)

- [x] **W3.1 — Motor Gráfico GPU Skia (`MotorTrazoSkia`, `RenderizadorFondoSkia`, `CacheTeselasSkia`)**
  - **Archivos a crear:**
    - `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/lienzo/MotorTrazoSkia.kt`
    - `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/lienzo/RenderizadorFondoSkia.kt`
    - `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/lienzo/CacheTeselasSkia.kt`
    - `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/lienzo/LienzoDesktop.kt`
  - **Qué implementar:**
    - Capa seca en teselas `512 × 512 px` (`org.jetbrains.skia.Image`, LRU por `(paginaId, zoomDiscreto, tileX, tileY)`) consultando `IndiceEspacial` de `nucleo/`.
    - Capa húmeda GPU en vivo con suavizado Catmull-Rom + presión variable (`CurvaPresionLapiz`), 4 estilos de línea (`plain`, `dash`, `dashdot`, `dot`), resaltador `Multiply` / noche, y cursor de precisión en hover (punto `3dp` en 2-en-1; anillo al grosor real en Escritorio).
    - Plantillas vectoriales nítidas a cualquier zoom (`0.15x–10x`): `plain`, `ruled`, `lined`, `graph`, `dotted` + tamaños `A1–A5`, `Carta`, `Legal`, personalizado (Vertical/Horizontal).
  - **Verificación:** Abrir un `.xopp` real con 6,700+ trazos y 17 imágenes comprobando fluidez a zoom `6x`.

- [x] **W3.2 — Gestor de Entrada Dual: Rechazo de Palma + Dedos + Lápiz + Atajos (`GestorEntradaWindows.kt`)**
  - **Archivos a crear:** `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/entrada/GestorEntradaWindows.kt`
  - **Qué implementar:**
    - **Modo Tablet 2-en-1 (`SlateMode == 0` o forzado):**
      - Escritura **exclusiva** con `PT_PEN` (`touchDrawing` desactivado por defecto).
      - **Rechazo de palma nativo en 2 capas:** (1) cualquier proximidad/hover/contacto de `PT_PEN` cancela/bloquea toques de palma (`PT_TOUCH` con ventana de guarda post-levantamiento); (2) `FiltroRechazoPalma` de `nucleo/` rechaza contactos amplios por área `rcContact`.
      - **Navegación con dedos:** **1 dedo** desplaza/panea suavemente la hoja (con inercia), **2 dedos** pellizco continuo de zoom (`0.15x–10x`) centrado en el punto medio, **tap 2 dedos = `Undo`**, **tap 3 dedos = `Redo`** (`DetectorTapMultidedo`).
      - **Gesto «Punta quieta»** (`MaquinaPuntaQuieta`: `130ms` halo → `460ms` invocar barra flotante sin manchar la hoja).
      - **2 botones laterales configurables** (defecto: inferior mantenido = *borrador rápido `hold-to-erase`*, superior = *invocar barra flotante / lazo*).
    - **Modo Escritorio (`SlateMode == 1` o forzado):**
      - `PT_PEN` + respaldo `PT_MOUSE` (para tableta gráfica sin Windows Ink o ratón).
      - Navegación: `Espacio + arrastrar` / botón central, `Ctrl + rueda` zoom al cursor, `Rueda` vertical, `Shift + rueda` horizontal.
      - Atajos: `Ctrl+Z`, `Ctrl+Shift+Z`/`Ctrl+Y`, `Ctrl+S`, `Ctrl+O`, `Ctrl+N`, `1–5` herramientas, `E` borrador, `H` mano, `Ctrl+V` pegar imagen, `F11` pantalla completa.
  - **Verificación:** Tests JVM de máquina de estados de entrada + prueba real con palma apoyada + dedos + lápiz en la IdeaPad 5 2-en-1.

- [x] **W3.3 — Interfaz del Editor MVP «Papel Calmo» 1:1 en Windows**
  - **Archivos a crear:**
    - `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/editor/EditorDesktopViewModel.kt`
    - `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/editor/PantallaEditorDesktop.kt`
    - `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/editor/BarraFlotanteDesktop.kt`
    - `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/editor/IslaDocumentosDesktop.kt`
    - `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/editor/HaloPuntaQuietaDesktop.kt`
  - **Qué implementar (1:1 con `diseno/ESPECIFICACION_DISENO.md`):**
    - `IslaDocumentosDesktop` (`<`, `● Título ⌄` con renombrado rápido, `⇄` pestañas abiertas con miniaturas reales), cápsula derecha (`Undo`, `Redo`, `Capas`, indicador guardado/sync + selector rápido de modo `Auto / 2-en-1 / Escritorio` y tema Día/Noche).
    - `BarraFlotanteDesktop`: en Modo 2-en-1 flotante en punta / micro-píldora inferior o fijada con `📌`; en Modo Escritorio fijada arriba compacta por defecto.
    - Popovers Apple Glass (`26dp` blur): Bolígrafo (5 grosores exactos `0.42–5.67 pt`, 4 estilos, paleta `xournal`/`xournalpp`, presión), Resaltador, Borrador (3 modos: `deleteStroke`, `standard` splitting, `whiteout`), Páginas (añadir antes/después/final, duplicar, borrar, plantilla/tamaño, auto-añadir página al final) e Insertar imagen (archivo o `Ctrl+V`).
  - **Verificación:** Comparación visual lado a lado contra `diseno/maqueta_papel_calmo.html` en Día y Noche.

- [x] **W3.4 — Autoguardado Incremental (`JournalAutoguardado`) + Abrir/Guardar `.xopp` v4 + Miniaturas**
  - **Archivos a crear:** `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/documento/RenderizadorPreviewDesktop.kt`
  - **Qué implementar:**
    - Integrar `JournalAutoguardado` y `CodecXopp` de `nucleo/` con guardado automático seguro (staging temporal + `fsync` + reemplazo atómico).
    - Generar `<preview>` PNG de página 1 en Skia al guardar `.xopp` para que tanto Windows como Android y Xournal++ muestren miniatura instantánea.
    - Permitir abrir cualquier `.xopp` existente desde diálogo nativo o arrastrando el archivo a la ventana.
  - **Verificación:** Escribir, cerrar abruptamente y recuperar sin pérdida; abrir el `.xopp` generado en Xournal++ 1.3.8 y verificar trazos, presión, imágenes y `<preview>`.

- [x] **W3.5 — Paquete Portable MVP para Lenovo IdeaPad 5 2-en-1**
  - **Qué hacer:** Generar paquete portable auto-contenido con `apuntes_winink.dll` para probar el Editor MVP en uso real de clase/estudio en la IdeaPad 5.
  - **Verificación:** Arranque en la IdeaPad 5 sin requerir IDE ni Gradle.

- [x] **W3.6 — Prueba Real de Estudio (15 min) en Lenovo IdeaPad 5 2-en-1**
  - **Qué probar:** Escribir 15 minutos reales con palma apoyada, desplazarse con 1 dedo, hacer zoom con 2 dedos, usar botón lateral como borrador rápido, insertar una imagen, guardar `.xopp` y abrirlo en Xournal++ 1.3.8 en PC.

### Modificaciones Adicionales del Usuario (Fase W3)
- [x] **W3.A1 — Corregir redibujado inmediato Skia (Undo/Redo/Scroll/Zoom/Abrir `.xopp`), navegación completa con mouse/touchpad y auditoría pre-laptop**
  - **Archivos a modificar:** `LienzoDesktop.kt`, `EditorDesktopViewModel.kt`, `PantallaEditorDesktop.kt`, `GestorEntradaWindows.kt`, `MainDesktop.kt`, `EditorDesktopViewModelTest.kt`
  - **Qué corregir:**
    - Leer `State<Long>` (`versionRender` respaldado por `MutableStateFlow` thread-safe) **dentro** de `Canvas { ... }` en `LienzoDesktop` para que Compose Strong Skipping nunca omita redibujar tras `Ctrl+Z`, `Ctrl+Y`, scroll, zoom, teselas listas o abrir `.xopp`.
    - Renderizar elementos visibles al vuelo cuando una tesela aún está recalculándose (cero parpadeo al deshacer/rehacer o hacer zoom).
    - Habilitar navegación completa con mouse/touchpad (`PointerType.Mouse` sin duplicar `PT_PEN`/`PT_TOUCH` de `apuntes_winink.dll`): rueda subir/bajar, `Shift+rueda` horizontal, `Ctrl+rueda` zoom al cursor, botón central/derecho o `Espacio+arrastrar` o Mano para paneo, botón izquierdo para dibujar en Modo Escritorio, y botones rápidos `− / % / +` en la cápsula inferior.
    - Propagar escala DPI real (`125%` en IdeaPad 5) al crear o abrir pestañas `.xopp`, y evitar que atajos de 1 tecla (`1/2/3/E/H/Space`) interfieran al renombrar un apunte.
- [x] **W3.A2 — Renderizado en vivo del trazo húmedo/cursor mientras escribes y centrado automático al maximizar/redimensionar ventana**
  - **Archivos a modificar:** `LienzoDesktop.kt`, `PantallaEditorDesktop.kt`, `EditorDesktopViewModel.kt`, `EditorDesktopViewModelTest.kt`
  - **Qué corregir:**
    - Pasar getters en vivo (`obtenerTrazoHumedo`, `obtenerCursor`) a `LienzoDesktop` para que `Canvas { ... }` lea el `TrazoHumedoActivo` y `EstadoCursorLienzo` actuales en cada frame GPU sin requerir recomposición de `PantallaEditorDesktop` (tinta visible instantáneamente mientras escribes).
    - Auto-centrar horizontalmente la hoja siempre que quepa en el viewport (`docW <= viewportAnchoPx`) y reajustar encuadre/centrado limpiamente al maximizar, restaurar, redimensionar o rotar la ventana conservando la altura vertical de lectura.
- [x] **W3.A3 — Navegación horizontal completa + scrollbars interactivos, gesto «Punta quieta» en PC y 2-en-1, explorador nativo moderno Windows 11 (modo oscuro) y pulido ergonómico**
  - **Archivos a modificar:** `windows/native/apuntes_winink.cpp`, `windows/native/compilar_dll.ps1`, `PuenteWinInk.kt`, `GestorEntradaWindows.kt`, `LienzoDesktop.kt`, `EditorDesktopViewModel.kt`, `PantallaEditorDesktop.kt`, `BarraFlotanteDesktop.kt`, `IslaDocumentosDesktop.kt`, `IconosPapelCalmo.kt`, `MainDesktop.kt`, `EditorDesktopViewModelTest.kt`, `GestorEntradaWindowsTest.kt`
  - **Qué corregir:**
    - **Navegación horizontal/vertical completa:** corregir `Shift+rueda` y desplazamiento horizontal de touchpad/rueda inclinable en Windows (donde AWT entrega el delta en `scrollDelta.x` con `shiftPulsado=true`), añadir flechas `←`/`→` y `Home`/`End`, añadir **barras de desplazamiento interactivas** (vertical + horizontal al hacer zoom > ancho de ventana, arrastrables y clicables sin dibujar debajo), arreglar bloqueo de paneo con ratón mientras el lápiz hace hover, añadir icono real de Mano (`IconosPapelCalmo.Hand`) + cursor `PointerIcon.Hand`, y evitar que `Espacio` quede pegado al perder foco.
    - **Gesto «Punta quieta» (`130ms` halo → `460ms` barra flotante en la punta):** corregir desfase crítico de reloj entre `dwTime`/`GetTickCount64()` (DLL nativa) y `System.currentTimeMillis()` (JVM) usando un único reloj monotónico `obtenerTickMs()`, habilitar «Punta quieta» y auto-colapso en **ambos modos** (tableta gráfica en PC y pantalla táctil en IdeaPad 5) siempre que la barra esté desfijada (`📌` inactivo, estado por defecto «Papel Calmo»), y anclar los popovers de herramientas junto a la barra invocada.
    - **Explorador de archivos nativo moderno Windows 11 (modo oscuro):** sustituir el `java.awt.FileDialog` legado por COM `IFileOpenDialog`/`IFileSaveDialog` en `apuntes_winink.dll` con soporte de tema oscuro nativo (`uxtheme` `SetPreferredAppMode`), barra de título nativa adaptada Día/Noche (`DWMWA_USE_IMMERSIVE_DARK_MODE`), filtros reales (`.xopp` / imágenes), extensión `.xopp` automática y memoria de última carpeta.
    - **Pulido ergonómico adicional:** renombrado con `Enter`/`Escape` y auto-foco en Isla de Documentos, título dinámico de ventana con indicador de cambios, resaltado de plantilla/color de papel activos en popover Páginas, contraste nocturno correcto en paleta de bolígrafo y selección de bolita rápida en resaltador/mano.
- [x] **W3.A4 — Opción de guardar/exportar como PDF vectorial directamente desde el diálogo Guardar de Windows 11**
  - **Archivos a crear/modificar:** `windows/native/apuntes_winink.cpp`, `PuenteWinInk.kt`, `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/documento/ExportadorPdfVectorialDesktop.kt`, `EditorDesktopViewModel.kt`, `MainDesktop.kt`, `IslaDocumentosDesktop.kt`, `BarraFlotanteDesktop.kt`, `EditorDesktopViewModelTest.kt`
  - **Qué implementar:**
    - Extender `mostrarDialogoArchivo` (`IFileSaveDialog`) en `apuntes_winink.dll` para admitir múltiples tipos de archivo (`Cuadernos Xournal++ (*.xopp)` y `Documento PDF (*.pdf)`) con `IFileDialogEvents::OnTypeChange` para actualizar automáticamente la extensión `.xopp ↔ .pdf` al cambiar el desplegable `Tipo:`.
    - Implementar exportador PDF 1.4 100% vectorial puro en `ExportadorPdfVectorialDesktop.kt` (sin añadir PDFBox ni adelantar `W4.1`): plantillas vectoriales, trazos Catmull-Rom con presión variable y estilos, resaltadores con `BlendMode /Multiply`, imágenes PNG con transparencia (`/SMask`) y texto WinAnsi.
    - Conectar `Guardar` / `Guardar como…` (`Ctrl+S` / `Ctrl+Shift+S`) para exportar PDF cuando el usuario selecciona `Documento PDF (*.pdf)` (o extensión `.pdf`) y añadir acceso directo `Exportar PDF…` en los menús Documentos e Insertar.
- [x] **W3.A5 — Correcciones de prueba real en Lenovo IdeaPad 5 2-en-1: rotación H↔V sin recorte Skiko, tap 3 dedos Redo, mover/redimensionar imágenes, persistencia Noche Mate y PDF vectorial sin puntos blancos**
  - **Archivos a crear/modificar:** `windows/native/apuntes_winink.cpp`, `PuenteWinInk.kt`, `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/datos/PreferenciasDesktop.kt`, `ExportadorPdfVectorialDesktop.kt`, `GestorEntradaWindows.kt`, `EditorDesktopViewModel.kt`, `LienzoDesktop.kt`, `PantallaEditorDesktop.kt`, `MainDesktop.kt`, `EditorDesktopViewModelTest.kt`, `GestorEntradaWindowsTest.kt`
  - **Qué corregir:**
    - **Rotación de pantalla `Horizontal ↔ Vertical`:** interceptar `WM_DISPLAYCHANGE`/`WM_DPICHANGED` y tamaño cliente real en `apuntes_winink.dll` para resincronizar el `SkiaLayer`/ventana maximizada (eliminando el recorte al 80%/62.5% tras girar la IdeaPad 5) y reencuadrar/centrar automáticamente la hoja en ambos sentidos conservando la lectura vertical.
    - **Tap rápido 3 dedos (`Redo`):** mejorar detector táctil en `GestorEntradaWindows.kt` contando dedos únicos (tolerando leves desfases al apoyar/levantar), ampliando tolerancia 3 dedos (`450 ms`, `26 dp`) y manejando cancelación estacionaria de DWM en Windows 11 sin dispararse con swipes.
    - **Manipulación directa de imágenes:** seleccionar automáticamente imágenes insertadas/pegadas (y al tocar con Mano) mostrando marco «Papel Calmo», 4 manijas circulares para redimensionar manteniendo proporción, arrastre para mover y barra flotante `Eliminar` / `Listo` (con `Undo`/`Redo` completo).
    - **Persistencia de tema *Noche Mate* y preferencias:** guardar y restaurar `PreferenciasDesktop.kt` (`%LOCALAPPDATA%\Apuntes\preferencias.properties`) para conservar *Noche Mate*, estado de pin `📌`, umbral «Punta quieta» y últimas carpetas al reabrir la app.
    - **PDF vectorial sin puntos blancos:** corregir el sentido de enrollamiento (*winding order*) de los cuadriláteros tangenciales en `ExportadorPdfVectorialDesktop.kt` (de horario `-1` a antihorario `+1`, igual que los círculos Bézier) para eliminar las cancelaciones de la regla *non-zero winding* que dejaban puntos blancos en las uniones de trazos con presión variable.

### Puerta de Salida — Gate Fase W3 (100% Obligatorio)
- [x] `GW3.1` En la **IdeaPad 5 2-en-1**: escritura con lápiz fluida, rechazo de palma sin marcas fantasma y paneo/zoom con dedos completamente cómodos.
- [x] `GW3.2` En **PC + tableta gráfica**: trazado fluido, cursor anillo en hover y atajos de teclado verificados.
- [x] `GW3.3` Interoperabilidad `.xopp` v4 100% bidireccional confirmada con Xournal++ 1.3.8 (y compatible con Android).
- [x] `GW3.4` Fidelidad visual 1:1 del Editor «Papel Calmo» en Día y Noche.
- [x] 🔒 **CIERRE OFICIAL FASE W3 APROBADO POR EL USUARIO** *(Cerrada 100%, fusionada a `main`, Fase W4 desbloqueada).*

---

## Fase W4 — PDFs Vectoriales + Biblioteca «Papel Calmo» + Sync Seguro con Drive

- **Estado:** `✅ COMPLETADA (100%)`
- **Objetivo:** Sumar anotación y exportación PDF vectorial (`AppendMode.APPEND`), construir la Biblioteca «Papel Calmo» en Windows sobre SQLite + FTS5 local y activar la sincronización segura con Google Drive para escritorio entre PC, IdeaPad 5 y Android.

### Tareas Base (Fase W4)

- [x] **W4.1 — Anotación de PDFs de Fondo + Exportador PDF Vectorial (`Apache PDFBox JVM`)**
  - **Archivos a crear:**
    - `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/documento/RenderizadorPdfDesktop.kt`
    - `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/documento/ExportadorPdfDesktop.kt`
  - **Qué implementar:**
    - Renderizado nítido por teselas/zoom de `doc.xopp.bg.pdf` usando `PDFRenderer` cacheado en `CacheTeselasSkia`.
    - Importar PDF para anotar (desde botón `+` o arrastrando un PDF sobre la ventana).
    - Exportación vectorial con `PDDocument` + `PDPageContentStream(AppendMode.APPEND)` (conservando texto seleccionable/buscable, eje Y convertido y opacidad de resaltador).
  - **Verificación:** Anotar un PDF real en Windows, exportarlo, abrir en navegador al 400% (texto seleccionable y trazos vectoriales) y abrir su `.xopp` en Xournal++ 1.3.8.

- [x] **W4.2 — Índice SQLite Local (`sqlite-jdbc` + FTS5) y Lector `ConfigToml.kt`**
  - **Archivos a crear:**
    - `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/datos/BaseDatosDesktop.kt`
    - `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/datos/ConfigToml.kt`
  - **Qué implementar:**
    - `BaseDatosDesktop`: índice SQLite + FTS5 (`unicode61 remove_diacritics 2`) almacenado en `%LOCALAPPDATA%\Apuntes\indice.sqlite3` (NUNCA dentro de Drive) + caché `.miniaturas\` local.
    - `ConfigToml`: lee y guarda `conexion.toml` 100% compatible con la configuración existente (`[pc] archivar`, `[materias]`, `[materias_cortas]`, clave de red, puerto `8787`, auto-detección de carpeta de Google Drive).
  - **Verificación:** Tests JVM de lectura `conexion.toml` y búsqueda FTS5 sin acentos ni tildes.

- [x] **W4.3 — Vigilante de Google Drive Anti-Conflicto (`VigilanteDrive.kt`)**
  - **Archivos a crear:** `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/datos/VigilanteDrive.kt`
  - **Qué implementar:**
    - `WatchService` sobre `<Drive>\Mi unidad\Apuntes\Clases\` con debounce de `1.5 s`.
    - Guardado atómico en `%LOCALAPPDATA%\Apuntes\staging\<doc_id>.tmp` + `fsync` + `Files.move` con reintento corto ante `AccessDeniedException` de Drive.
    - Control optimista de conflictos por SHA-256: si cambió en Drive mientras había cambios locales sin guardar, **NUNCA sobreescribir** — guardar `<Título> (conflicto <Equipo> YYYY-MM-DD HH-mm).xopp` y avisar limpiamente.
  - **Verificación:** Tests JVM simulando los 3 casos (sin conflicto, cambio remoto limpio, conflicto offline simultáneo).

- [x] **W4.4 — Pantalla Biblioteca «Papel Calmo» 1:1 en Windows**
  - **Archivos a crear:**
    - `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/biblioteca/BibliotecaDesktopViewModel.kt`
    - `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/biblioteca/PantallaBibliotecaDesktop.kt`
  - **Qué implementar:**
    - Sidebar colapsable de materias con colores, edición (añadir/renombrar/cambiar color/eliminar seguro usando `GestorMateriasPuro`), buscador instantáneo (`Ctrl+F`), selector `Ordenar`, grid de tarjetas `3:2` con miniaturas reales (atenuadas en *Noche Mate*), botón `+` (`Nuevo cuaderno` / `Importar PDF`), drag & drop de PDFs/imágenes/`.xopp`, y navegación fluida `Biblioteca ↔ Editor`.
  - **Verificación:** Comparación visual 1:1 contra `diseno/maqueta_papel_calmo.html` en Día y Noche.

- [x] **W4.5 — Prueba E2E de Sincronización 2 PCs vía Google Drive (IdeaPad 5 ↔ PC Escritorio)**
  - **Qué probar:** Crear/editar cuaderno en IdeaPad 5 (`archivar = false`) → ver aparición y actualización automática en PC Escritorio (`archivar = true`) → provocar conflicto offline y validar creación segura de copia `(conflicto ...)`.

### Modificaciones Adicionales del Usuario (Fase W4)
- [x] **W4.A1 — Herramientas de Reglas directas (Regla recta, Escuadra, Compás + Imán cuadrícula/ángulos 15°) en la barra desplegable y lienzo GPU Skia**
  - **Archivos a crear/modificar:** `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/lienzo/MotorInstrumentosDesktop.kt`, `BarraFlotanteDesktop.kt`, `EditorDesktopViewModel.kt`, `GestorEntradaWindows.kt`, `LienzoDesktop.kt`, `PantallaEditorDesktop.kt`, `MainDesktop.kt`, `MotorInstrumentosDesktopTest.kt`
  - **Qué implementar (1:1 con `diseno/ESPECIFICACION_DISENO.md` §2.4–§2.5 y `diseno/maqueta_papel_calmo.html`):**
    - Botón `Reglas` (`IconosPapelCalmo.Ruler`) en la barra flotante + indicador en micro-píldora colapsada + popover Apple Glass **`Reglas (Xournal++ 1.3.8)`** (`312dp`, `20dp` radius) con rejilla `Regla · Escuadra · Compás`, acción `Quitar` e interruptores iOS `Imán a cuadrícula` e `Imán ángulos (15°)`.
    - Instrumentos vectoriales en Skia con manipulación directa sobre el lienzo (CERO barras externas): cuerpo arrastrable, manija circular `↻` de rotación (snap 15°), extremos `|` para alargar/acortar la Regla, vértice `↕` para escalar la Escuadra, pin central `⊕` y manija azul `↔` de radio en el Compás, y botón circular `×` para cerrar (manipulables con lápiz, mouse o dedo).
    - Trazado imantado a los bordes de Regla/Escuadra (líneas rectas perfectas con píldora en vivo en `cm`) y al aro del Compás (arcos/círculos suaves con píldora en vivo en grados), además de imán opcional a la cuadrícula `5 mm`.
- [x] **W4.A2 — Correcciones de prueba E2E real (IdeaPad 5 ↔ Drive ↔ PC): scroll vertical táctil y scrollbar en Biblioteca, reconciliación rápida para Google Drive (`G:\`), sin tarjeta duplicada `.pdf`+`.xopp` y guardado seguro al cerrar**
  - **Archivos a modificar:** `VigilanteDrive.kt`, `BaseDatosDesktop.kt`, `BibliotecaDesktopViewModel.kt`, `PantallaBibliotecaDesktop.kt`, `EditorDesktopViewModel.kt`, `MainDesktop.kt`, `VigilanteDriveTest.kt`, `BibliotecaDesktopTest.kt`
  - **Qué corregir:**
    - **Scroll vertical completo en Biblioteca:** añadir `VerticalScrollbar` interactivo estilo Papel Calmo en grid y sidebar, desplazamiento táctil nativo de 1 dedo vía `PuenteWinInk` (`PT_TOUCH`) para pantalla táctil IdeaPad 5, y navegación por teclado (`RePág`/`AvPág`/`↑`/`↓`).
    - **Reconciliación automática rápida en Google Drive (`G:\`):** activar barrido ligero de metadatos cada `3.5 s` en `VigilanteDrive` (complementando `WatchService` en la unidad virtual de Drive), registrando subcarpetas nuevas (`YYYY-MM/`) y emitiendo `ArchivoActualizado` / `ArchivoEliminado` para refrescar Biblioteca y recargar pestañas abiertas al instante.
    - **Cero tarjetas duplicadas `.pdf` + `.xopp`:** al indexar `<nombre>.xopp`, depurar automáticamente la fila redundante `<nombre>.pdf` de SQLite (sin borrar el PDF en disco) y evitar extensiones encadenadas `.xopp.bg.xopp`.
    - **Guardado seguro al cerrar ventana:** al cerrar `Apuntes.exe`, guardar vía `VigilanteDrive` (SHA-256 anti-conflicto) cualquier pestaña vinculada a Drive con cambios pendientes para no dejar trazos sin sincronizar.
- [x] **W4.A3 — Corregir scroll táctil de 1 dedo en Biblioteca (IdeaPad 5) sin abrir tarjetas al deslizar y evitar desync de ventana en Biblioteca**
  - **Archivos a crear/modificar:** `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/biblioteca/ControladorScrollTactilBiblioteca.kt`, `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/biblioteca/PantallaBibliotecaDesktop.kt`, `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/MainDesktop.kt`, `windows/app/src/test/kotlin/com/conexion/apuntes/desktop/biblioteca/BibliotecaDesktopTest.kt`
  - **Qué corregir:**
    - **Controlador dedicado de scroll táctil (`ControladorScrollTactilBiblioteca.kt`):** reemplazar el estado suelto `dedoScrollId` en `MainDesktop.kt` (que quedaba trabado al cambiar `Biblioteca ↔ Editor`) con reseteo automático al cambiar de pantalla, recuperación ante punteros huérfanos, hit-testing exacto contra los rectángulos `boundsInWindow()` reales del grid, sidebar y chips horizontales (excluyendo scrollbar, FAB `+` y overlays/modales), `dispatchRawDelta` síncrono en el mismo frame + inercia suave exponencial al soltar.
    - **Interceptor `PointerEventPass.Initial` en `LazyVerticalGrid`, sidebar `LazyColumn` y chips `LazyRow`:** capturar arrastre > `8 dp` directamente sobre las tarjetas/materias para desplazar limpiamente incluso cuando Windows promueve `PT_TOUCH` a `PointerType.Mouse` (sin doble scroll cuando `PT_TOUCH` nativo ya aplicó el delta), y consumir `Move` + `Release` en `Initial` para cancelar 100% `combinedClickable` (`onClick` y `onLongClick`) y el botón `✎`, evitando que se abran tarjetas al deslizar el dedo.
    - **Añadir `VerticalScrollbar` en sidebar** y limitar el chequeo de desfase de viewport Skiko (`resincronizarSuperficieVentana`) estrictamente a la pantalla `EDITOR` para no disparar revalidaciones de ventana cada `1.4 s` en Biblioteca a `125%` DPI.
- [x] **W4.A4 — Reducir el hueco superior entre las cápsulas del Editor y el borde superior de la hoja (PC e IdeaPad 5)**
  - **Archivos a modificar:** `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/lienzo/LienzoDesktop.kt`, `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/editor/EditorDesktopViewModel.kt`, `windows/app/src/test/kotlin/com/conexion/apuntes/desktop/editor/EditorDesktopViewModelTest.kt`
  - **Qué corregir:**
    - Eliminar el doble margen dependiente de zoom (`MARGEN_SUPERIOR_PT = 64f` escalado por `pxPorPt` + `maxY = 120f` en `CamaraLienzoDesktop`, que abría un hueco de `~180–270 px` en PC e IdeaPad 5).
    - Fijar `MARGEN_SUPERIOR_PT = 0f` en `LayoutDocumentoDesktop` y calibrar `CamaraLienzoDesktop.margenSuperiorReposoPx` en `dp` reales según `diseno/ESPECIFICACION_DISENO.md` §2.1: **`72 dp`** (solo `10 dp` de respiro limpio debajo de las cápsulas de `46 dp` en `top = 16 dp`) cuando la barra está desfijada y **`136 dp`** (`10 dp` debajo de la barra fijada `📌`), constante ante cualquier zoom y DPI (`100%`/`125%`), reajustando suavemente el borde superior al fijar/desfijar `📌`.
- [x] **W4.A5 — Ajustar el zoom mínimo del Editor de `15%` a `120%` (rango `120%–1000%`)**
  - **Archivos a modificar:** `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/lienzo/LienzoDesktop.kt`, `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/editor/EditorDesktopViewModel.kt`, `windows/app/src/test/kotlin/com/conexion/apuntes/desktop/lienzo/MotorGraficoSkiaTest.kt`
  - **Qué corregir:**
    - Cambiar `CamaraLienzoDesktop.ZOOM_MIN` de `0.15f` (`15%`) a `1.20f` (`120%`), manteniendo `ZOOM_MAX = 10.0f` (`1000%`), y redondear `zoomPorcentaje` con `roundToInt()` para mostrar siempre `120%` exacto en el tope inferior (tanto en pellizco táctil, `Ctrl+rueda`, `Ctrl+-` como en el botón `−`).

### Puerta de Salida — Gate Fase W4 (100% Obligatorio)
- [x] `GW4.1` PDFs anotados y exportados conservan texto seleccionable y nitidez vectorial 100%.
- [x] `GW4.2` Biblioteca «Papel Calmo» indexa, busca (sin tildes), crea, importa y gestiona materias 1:1.
- [x] `GW4.3` Sincronización IdeaPad 5 ↔ Google Drive ↔ PC Escritorio verificada sin corrupción, sin duplicados y con protección anti-conflicto probada.
- [x] 🔒 **CIERRE OFICIAL FASE W4 APROBADO POR EL USUARIO** *(Cerrada 100%, fusionada a `main`, Fase W5 desbloqueada).*

---

## Fase W5 — Servidor Local Wi-Fi (`:8787`) + Portapapeles Compartido (Reemplazo Python)

- **Estado:** `✅ COMPLETADA (100%)`
- **Objetivo:** Absorber el 100% de la funcionalidad de `conexion/` (`servidor.py`, `ingesta.py`, `portapapeles.py`, `escritorio.py`) dentro de la app Windows con retrocompatibilidad total hacia la app Android existente.

### Tareas Base (Fase W5)

- [x] **W5.1 — Servidor HTTP Local (`ServidorLocalDesktop.kt`, puerto `8787`)**
  - **Archivos a crear:** `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/red/ServidorLocalDesktop.kt`
  - **Qué implementar:**
    - Autenticación con la clave de `conexion.toml` (401 si no coincide).
    - Endpoints 100% retrocompatibles con Android: `GET /api/materias`, `GET /api/buscar`, `POST /api/subir` (con `X-Doc-Id`, `X-Rol`, `X-Modificado` + micro-manifiesto `.conexion.json`), `GET /api/notas/sync`, `GET /archivo/<id>`, `GET /archivo/xopp/<doc_id>`, `GET/POST /api/portapapeles`, `GET /api/portapapeles/imagen`.
  - **Verificación:** Suite de tests HTTP JVM validando todos los endpoints y autenticación.

- [x] **W5.2 — Portapapeles Compartido Windows (`PortapapelesWindows.kt` — Texto + `Win+Shift+S`)**
  - **Archivos a crear/modificar:** `windows/native/apuntes_winink.cpp` (extensión `WM_CLIPBOARDUPDATE` + lectura `CF_DIB`), `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/red/PortapapelesWindows.kt`
  - **Qué implementar:**
    - Monitor de portapapeles de Windows en tiempo real para texto y capturas de pantalla (`Win+Shift+S`, `CF_DIB` convertida a PNG en memoria, límite `8 MB`, sin escribir en disco) + toggle pausar/reanudar desde la barra inferior/Transferencia.
  - **Verificación:** Copiar texto y captura `Win+Shift+S` en Windows y consultar `/api/portapapeles` y `/api/portapapeles/imagen`.

- [x] **W5.3 — Archivador de Bandejas (`Entrada/` y `Apuntes-tableta/`) con Regla `archivar = true/false`**
  - **Archivos a crear:** `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/datos/ArchivadorBandejas.kt`
  - **Qué implementar:**
    - Solo si `archivar = true` en `conexion.toml`, mover y renombrar lotes de `Entrada/` y `Apuntes-tableta/` hacia `Clases/<Materia>/<mes>/`, reemplazando en sitio por `doc_id` (0 copias `-2`), emparejando `.xopp` + `.pdf` + `.xopp.bg.pdf` y limpiando `.conexion.json`.
  - **Verificación:** Tests JVM de archivado, reemplazo sin duplicados y cambio de materia.

- [x] **W5.4 — Prueba de Regresión Real con la App Android Actual**
  - **Qué probar:** Apuntar la Honor Pad 9 actual al nuevo servidor embebido de la app Windows (sin cambiar nada en Android): subir cuaderno `.xopp + .pdf`, actualizarlo 2 veces sin duplicados, buscar notas desde Android y probar portapapeles bidireccional.

### Modificaciones Adicionales del Usuario (Fase W5)
- [x] **W5.A1 — Retirar el portapapeles compartido de Apuntes Windows y enfocar Fase W5 exclusivamente en sincronización (Google Drive + Archivador `Apuntes-tableta/`/`Entrada/` + `:8787` opcional)**
  - **Archivos a modificar/eliminar:** eliminar `PortapapelesWindows.kt` y `PortapapelesWindowsTest.kt`; limpiar `windows/native/apuntes_winink.cpp` (y recompilar `apuntes_winink.dll`), `PuenteWinInk.kt`, `ServidorLocalDesktop.kt`, `ServidorLocalDesktopTest.kt`, `BibliotecaDesktopViewModel.kt`, `PantallaBibliotecaDesktop.kt`, `MainDesktop.kt`.
  - **Qué hacer:**
    - Retirar el monitor `WM_CLIPBOARDUPDATE`/`CF_DIB` y toda UI de portapapeles compartido (manteniendo el pegado local `Ctrl+V` de imágenes dentro del Editor).
    - Mantener `/api/portapapeles` y `/api/portapapeles/imagen` devolviendo `404` limpio (100% retrocompatible con Android y `visor.html` cuando el portapapeles está desactivado).
    - Dejar la tarjeta y el modal **`PC + Drive`** enfocados en sincronización Google Drive (`Clases/` + buzón `Apuntes-tableta/` con `ArchivadorBandejas`, sin requerir misma red) + servidor local `:8787` opcional cuando compartan red.
- [x] **W5.A2 — Corregir sincronización y Biblioteca en Android (`tableta/`): cero parpadeo por timeout de PC, estado real (`Sincronizado` vs `En cola Drive`/`En cola PC`) y lectura/descarga de apuntes de PC desde Google Drive (`Apuntes/Clases/`)**
  - **Archivos a modificar:** `tableta/app/src/main/java/com/conexion/apuntes/Drive.java`, `tableta/app/src/main/java/com/conexion/apuntes/Envio.java`, `tableta/app/src/main/java/com/conexion/apuntes/datos/RepositorioApuntes.kt`, `tableta/app/src/main/java/com/conexion/apuntes/ui/biblioteca/BibliotecaViewModel.kt`, `tableta/app/src/main/java/com/conexion/apuntes/ui/biblioteca/PantallaBiblioteca.kt`, `tableta/app/src/main/java/com/conexion/apuntes/ui/sync/TransferenciaViewModel.kt`, `tableta/app/src/main/java/com/conexion/apuntes/ui/navegacion/AppApuntes.kt`, y tests JVM en `tableta/app/src/test/java/com/conexion/apuntes/`.
  - **Qué hacer (cumpliendo Regla R5):**
    - **Cero parpadeo en Biblioteca:** pintar resultados locales de SQLite al instante (`< 5 ms`) al cambiar materia/buscar, deduplicar/cancelar el refresco remoto con control de secuencia y aplicar sus resultados siempre contra el filtro actualmente seleccionado.
    - **Estado real de sincronización:** distinguir destino pendiente por `doc_id` (`En cola Drive` solo si falta Drive; `Sincronizado` cuando Drive ya entregó aunque el canal local `:8787` esté fuera de red; `En cola PC` si solo falta PC sin Drive), auto-vaciar la cola al reconectar Drive y notificar a Biblioteca cuando termina el envío en segundo plano.
    - **Ver y descargar apuntes de PC desde Google Drive (`Apuntes/Clases/`):** ampliar permiso OAuth de Drive a `drive` (con aviso de reconexión único), listar `Apuntes/Clases/<Materia>/<mes>/` emparejando `.xopp`+`.pdf`+`.xopp.bg.pdf` sin duplicados ni choques con cuadernos locales, y permitir descargar/importar para anotar (incluyendo `.xopp.bg.pdf`) desde cualquier red.
  - **Verificación obligatoria (Regla R5):** `testDebugUnitTest`, `assembleDebug`, `assembleRelease` y `lintVitalRelease` en `tableta/`, más `test` en `windows/`.
- [x] **W5.A3 — Retirar el micro-círculo superpuesto en el botón de Borrador en la barra de herramientas Android (`BarraFlotanteApple.kt`) e instalar APK actualizado vía ADB en Honor Pad 9**
  - **Archivos a modificar:** `tableta/app/src/main/java/com/conexion/apuntes/ui/editor/BarraFlotanteApple.kt`.
  - **Qué hacer:** Quitar `mostrarMicroPunto` del botón `IconosPapelCalmo.Eraser`, compilar (`testDebugUnitTest`, `assembleDebug`, `assembleRelease`, `lintVitalRelease`) e instalar el APK actualizado directamente en la Honor Pad 9 (`adb install -r`).
- [x] **W5.A4 — Acelerar cola de envío Android (`Envio.java` de 6 min a `< 2 s`), limpiar fichas ya entregadas a Drive, deduplicar prefijo `YYYY-MM-DD_` y añadir refresco manual/automático de `Apuntes/Clases/` en Biblioteca**
  - **Archivos a modificar:** `tableta/app/src/main/java/com/conexion/apuntes/Envio.java`, `tableta/app/src/main/java/com/conexion/apuntes/Drive.java`, `tableta/app/src/main/java/com/conexion/apuntes/datos/RepositorioApuntes.kt`, `tableta/app/src/main/java/com/conexion/apuntes/ui/biblioteca/BibliotecaViewModel.kt`, `tableta/app/src/main/java/com/conexion/apuntes/ui/biblioteca/PantallaBiblioteca.kt`, `tableta/app/src/test/java/com/conexion/apuntes/SincronizacionLotesYDriveTest.kt`.
  - **Qué hacer:**
    - Reducir timeout de conexión PC `:8787` a `1.5 s`, añadir cortocircuito por host inalcanzable dentro de cada barrido de `Envio.enviarPendientes()`, priorizar entrega a `DRIVE` primero y cerrar/limpiar fichas cuya copia ya llegó a Google Drive (`drive_entregado = true`) en vez de acumular reintentos LAN obsoletos.
    - Buscar todas las carpetas `Apuntes` en Drive hasta hallar la que contiene `Clases`, guardar el alcance real concedido por Google en `canjear()` y diagnosticar errores en logcat sin exponer secretos.
    - Ignorar prefijo `YYYY-MM-DD_` en la deduplicación de `BibliotecaViewModel` (`2026-12-30_aña.xopp` ↔ `aña`), añadir botón discreto de refresco en Biblioteca y refresco silencioso cada `20 s`.
- [x] **W5.A5 — Miniaturas reales para todos los apuntes `En Drive` en la tablet + imágenes en alta calidad (Android + Windows Skia)**
  - **Archivos a modificar:** `tableta/app/src/main/java/com/conexion/apuntes/Drive.java`, `tableta/app/src/main/java/com/conexion/apuntes/datos/RepositorioApuntes.kt`, `tableta/app/src/main/java/com/conexion/apuntes/ui/biblioteca/BibliotecaViewModel.kt`, `tableta/app/src/main/java/com/conexion/apuntes/ui/editor/EditorViewModel.kt`, `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/lienzo/MotorTrazoSkia.kt`, `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/lienzo/LienzoDesktop.kt`, `windows/app/src/main/kotlin/com/conexion/apuntes/desktop/documento/RenderizadorPreviewDesktop.kt`, `tableta/app/src/test/java/com/conexion/apuntes/SincronizacionLotesYDriveTest.kt`.
  - **Qué hacer:**
    - **Miniaturas reales `En Drive` en Android:** pedir `thumbnailLink` en `Drive.listarApuntesClases()` (`=s480`) para PDFs/imágenes y extraer `<preview>` PNG de los `.xopp` de Drive, guardándolas en caché local `cache_previews_drive/` por `(fileId, versión)` para mostrar las mismas vistas previas reales que en PC.
    - **Calidad alta de imágenes:** corregir `inSampleSize` prematuro en `EditorViewModel.decodificarUriAPng()` (evitando reducir a la mitad imágenes de 2049–4799 px y subiendo techo a `2400 px`), y sustituir el muestreo *nearest-neighbor* por defecto de Skia (`drawImageRect`) por `SamplingMode.MITCHELL` / `SamplingMode.LINEAR` en Windows (`MotorTrazoSkia`, `LienzoDesktop`, `RenderizadorPreviewDesktop`).

### Puerta de Salida — Gate Fase W5 (100% Obligatorio)
- [x] `GW5.1` App Android actual se conecta/sincroniza (vía Google Drive `Apuntes-tableta/` en cualquier red y/o `:8787` en misma red) sin errores ni duplicados.
- [x] `GW5.2` Portapapeles compartido retirado limpiamente en Windows (`/api/portapapeles*` responde `404`, sin monitor ni UI de portapapeles; actualizado por `W5.A1`).
- [x] `GW5.3` Regla de archivador único (`archivar = true` en PC, `false` en IdeaPad 5) validada.
- [x] 🔒 **CIERRE OFICIAL FASE W5 APROBADO POR EL USUARIO** *(Cerrada 100%, fusionada a `main`, Fase W6 desbloqueada).*

---

## Fase W6 — Empaquetado Release (`Apuntes.exe` / `.msi`), Paridad Avanzada y Cierre

- **Estado:** `🟡 EN PROGRESO` *(Fase W5 cerrada al 100%)*
- **Objetivo:** Empaquetar el instalador y distribución portable final con JRE embebido mínimo, integrar las herramientas avanzadas que se hayan añadido a `nucleo/` y cerrar oficialmente la versión Windows.

### Tareas Base (Fase W6)

- [x] **W6.1 — Integrar Motores Avanzados Compartidos desde `nucleo/` (Paridad Xournal++)**
  - **Archivos creados/modificados:** `nucleo/` (`MotorFormas.kt`, `MotorSeleccion.kt`, `MotorEspacioVertical.kt`, `HistorialComandos.kt`, `MotorFormasTest.kt`, `MotorSeleccionYEspacioVerticalTest.kt`), `windows/` (`EstadoMotoresAvanzadosDesktop.kt`, `EditorDesktopViewModel.kt`, `LienzoDesktop.kt`, `RenderizadorFondoSkia.kt`, `CacheTeselasSkia.kt`, `BarraFlotanteDesktop.kt`, `IslaDocumentosDesktop.kt`, `PantallaEditorDesktop.kt`, `MainDesktop.kt`, `PreferenciasDesktop.kt`, `IconosPapelCalmo.kt`, `MotoresAvanzadosWindowsTest.kt`).
  - **Qué se implementó:** Motores puros compartidos en `nucleo/` (0 imports `android.*`) e integrados 1:1 en `windows/` (junto con Regla/Escuadra/Compás ya presentes desde `W4.A1`): Formas geométricas (8 modos: Recta, Flecha, Doble flecha, Rectángulo, Elipse, Ejes X/Y, Spline multinodo y Auto-formas + relleno + imán cuadrícula/ángulos 15°), Selección avanzada (Lazo/Rectángulo/Objeto/Multicapa con manijas de escala/rotación `↻`, recolor, copiar/cortar/pegar/duplicar, orden Z y mover entre capas), Espacio vertical con desborde a página siguiente, gestión completa de Capas (renombrar, visibilidad, fusionar hacia abajo, eliminar y ocultar fondo), Cuadros de texto `<text>` inline editables, Puntero láser GPU (`550 ms`) y Recoloración Modo Noche inteligente en PDFs (sin alterar el PDF guardado/exportado).
  - **Verificación:** `40/40` tests JVM en `nucleo/`, `49/49` tests JVM en `windows/` (incluyendo validación píxel a píxel de Modo Noche PDF en Skia y apertura/exportación real con `Xournal++ 1.3.8`), smoke test visual Día/Noche en Windows y verificación R5 completa en `tableta/` (`49/49` `testDebugUnitTest`, `assembleDebug`, `assembleRelease`, `lintVitalRelease`).

- [x] **W6.2 — Empaquetado Release (`Apuntes.msi` + Portable ZIP con JRE `jlink` mínimo)**
  - **Archivos creados/modificados:** `windows/app/build.gradle.kts`, `windows/scripts/GenerarIconoPapelCalmo.java`, `windows/app/iconos/Apuntes.ico`, `windows/scripts/empaquetar_release.ps1`.
  - **Qué se implementó:** Icono oficial multi-resolución `.ico` (16–256 px PNG-in-ICO) generado 1:1 desde `ic_launcher_background.xml` + `ic_launcher_foreground.xml`, configuración de `packageMsi` (instalación por usuario, accesos directos Menú Inicio/Escritorio, asociación `.xopp`, `upgradeUuid` estable) + `createDistributable` con JRE `jlink` mínimo (`includeAllModules = false`, 11 módulos efectivos), `apuntes_winink.dll` verificada dentro del JAR empaquetado y script reproducible `empaquetar_release.ps1` (genera `Apuntes-1.0.0.msi`, `Apuntes-1.0.0-Windows-Portable.zip` con `conexion.toml.example` + `LEEME_PORTABLE.txt` y `SHA256SUMS.txt`).
  - **Verificación:** `Apuntes-1.0.0.msi` (`73.25 MB`) y `Apuntes-1.0.0-Windows-Portable.zip` (`71.98 MB`, `217` entradas, `0` archivos sensibles), arranque en frío de `%LOCALAPPDATA%\Apuntes\app\Apuntes.exe` sin `JAVA_HOME` ni Java en `PATH` en **`1.77 s` (`< 2 s`)**, instalación local actualizada.

- [ ] **W6.3 — Validación Final en los 3 Dispositivos y Retiro Limpio de Tkinter**
  - **Retiro de Tkinter completado y verificado:** eliminados `conexion/escritorio.py`, `conexion/iconos.py`, `conexion/tema.py`, `arranque.py` y `construir_exe.py`; `conexion/cli.py::orden_app` redirige a `Apuntes.exe` nativo manteniendo íntegros los comandos CLI headless (`3/3` tests en `python -m unittest discover -s tests -v`).
  - **Pendiente (pruebas del usuario):** ciclo completo de estudio y sincronización entre **Lenovo IdeaPad 5 2-en-1** (`archivar = false`) ↔ **PC Escritorio** (`archivar = true`) ↔ **Tablet Android**.

- [x] **W6.4 — Documentación Unificada (`README.md`)**
  - **Archivos modificados:** `README.md`.
  - **Qué se implementó:** Documentación unificada para los 3 dispositivos (PC Escritorio, Laptop/2-en-1 Windows y Android genérico 7.0+), instalación MSI/Portable/APK, regla de archivador único (`archivar = true/false`), capacidades «Papel Calmo» + Xournal++ `.xopp` v4, configuración OAuth Google Drive, nota del retiro de Tkinter/CLI headless y guía reproducible para compilar `apuntes_winink.dll`, `Apuntes.ico`, Release Windows y APK Android.

### Modificaciones Adicionales del Usuario (Fase W6)
- [x] **W6.A1 — Corregir Z-order de Borrador Blanco+Preciso, geometría recta de Formas/Ejes/Auto-formas, «Punta quieta» en Spline/Mano/Texto y deselección de herramientas activas**
  - **Archivos a modificar:** `nucleo/` (`IndiceEspacial.kt`, `MotorBorrador.kt`, `MotorFormas.kt`, `BorradorYHistorialTest.kt`, `MotorFormasTest.kt`), `windows/` (`MotorTrazoSkia.kt`, `GestorEntradaWindows.kt`, `EditorDesktopViewModel.kt`, `PantallaEditorDesktop.kt`, `BarraFlotanteDesktop.kt`, `MotoresAvanzadosWindowsTest.kt`), `README.md`.
  - **Qué hacer:**
    - Preservar exactamente el `ordenInsercion` Z original al reemplazar/dividir trazos en `IndiceEspacialPagina` (`reemplazarPorMultiples` + `subOrden`) para que un trazo dividido con borrador **Preciso** nunca reaparezca encima de un borrador **Blanco** previo.
    - Detectar vértices agudos (`> ~31°`) en `MotorTrazoSkia.muestrearCatmullRomCrudo` para dibujar aristas poligonales 100 % rectas sin abombamiento en Rectángulo, Triángulo, Ejes X/Y y Flechas; emitir Ejes X/Y como segmentos rectos perpendiculares independientes y mejorar el reconocedor de **Auto-formas** (limpieza de vértices colineales, ortogonalización de rectángulos/cuadrados rotados y triángulos limpios).
    - Habilitar el gesto **Punta quieta** (mantener presionado para invocar la barra flotante) también en **Mano**, **Spline**, **Texto**, **Selección Objeto** y estado neutro (tanto lápiz WinInk como mouse).
    - Añadir estado neutro `HerramientaEditorDesktop.NINGUNA`: salir de **Texto** al pulsar *Cancelar*/*Listo* (`Esc`), deseleccionar herramientas sin popover (`Mano`, `Espacio vertical`, `Texto`, `Láser`) con un segundo clic y permitir deseleccionar herramientas con popover (`Bolígrafo`, `Resaltador`, `Borrador`, `Selección`, `Formas`) al clicar de nuevo con su popover abierto.
    - Recompilar tests (`nucleo/`, `windows/`, verificación R5 completa en `tableta/`) y reempaquetar MSI, Portable ZIP e instalación local (`%LOCALAPPDATA%\Apuntes\app\Apuntes.exe`).
- [x] **W6.A2 — Pegado en posición del puntero (Windows), zoom mínimo 120 % + sync bidireccional Drive → Tablet (Android R5), instalación ADB y Release portable en `descargas-personales`**
  - **Archivos a modificar:** `windows/` (`EditorDesktopViewModel.kt`, `MotoresAvanzadosWindowsTest.kt`), `tableta/` (`VistaLienzo.kt`, `MotorTrazo.kt`, `RepositorioApuntes.kt`, `BibliotecaViewModel.kt`, `MotorLienzoTest.kt`, `SincronizacionLotesYDriveTest.kt`).
  - **Qué hacer:**
    - En Windows: registrar la última posición del puntero sobre el lienzo y centrar en esa posición los elementos pegados (`Ctrl+V` vectorial o imagen), manteniendo el offset fijo solo en *Duplicar* (`Ctrl+D`) o si el puntero no está sobre una página.
    - En Android (`tableta/`, cumpliendo **R5** sin tocar `PLAN_EJECUCION.md`): igualar `EstadoCamaraLienzo.ZOOM_MIN = 1.20f` al límite mínimo `120 %` de Windows, replicar el guard de esquinas agudas (`cos < 0.55f`) en `MotorTrazo.kt` y añadir sincronización automática Drive → Tablet (`RepositorioApuntes.sincronizarActualizacionesDesdeDrive`) para descargar cambios más recientes guardados desde PC sobre cuadernos locales ya existentes (respetando cambios pendientes en cola).
    - Compilar y verificar tests (`nucleo/`, `windows/`, R5 completo en `tableta/`), instalar APK actualizado en Honor Pad 9 vía ADB, reempaquetar Windows + auditoría de seguridad y publicar el Release portable en `izo-sdlg/descargas-personales`.
- [x] **W6.A3 — Blindar sincronización 3 dispositivos (Bloque D): cero duplicados `PDF`/`.xopp` entre carpetas alias, resguardo ante divergencia Tablet↔PC y detección real de conflictos offline tras reconexión de Google Drive**
  - **Archivos a modificar:** `windows/` (`VigilanteDrive.kt`, `ArchivadorBandejas.kt`, `BibliotecaDesktopViewModel.kt`, `VigilanteDriveTest.kt`, `ArchivadorBandejasTest.kt`), `tableta/` (`RepositorioApuntes.kt`, `EditorViewModel.kt`, `SincronizacionLotesYDriveTest.kt`).
  - **Qué hacer:**
    - Unificar en `ArchivadorBandejas` el emparejamiento por `(título limpio, materia/alias)` para no separar `.xopp` y `.pdf` en carpetas distintas (`Arqui/` vs `Arquitectura de Computadores/`), conservar siempre `tipo = "xopp"` cuando existe `.xopp` hermano y deduplicar tarjetas `PDF` espejo en `BibliotecaDesktopViewModel`.
    - En `ArchivadorBandejas`, antes de sobreescribir un `.xopp` en `Clases/` con una subida desde `Apuntes-tableta/`, si el archivo en `Clases/` divergía de la base previa (`shaDisco != previa.sha256Base`), preservar la copia local previa como `<Título> (conflicto PC YYYY-MM-DD HH-mm).xopp` para cero pérdida de trazos.
    - En `VigilanteDrive`, inyectar linaje XML estándar `<!-- apuntes-parent:<sha256> -->` (100 % compatible con Xournal++ 1.3.8) y respaldo local de la última escritura propia por ruta para detectar conflictos offline reales cuando Google Drive pisa el disco al reconectar, generando automáticamente `<Título> (conflicto <Equipo> YYYY-MM-DD HH-mm).xopp` sin falsos positivos en edición secuencial online.
    - En Android (`tableta/`, cumpliendo **R5**): flexibilizar el emparejamiento de alias de materia (`Arqui` ↔ `Arquitectura de Computadores`) en `RepositorioApuntes.buscarParejaDriveParaLocal` y verificar actualización de Drive al abrir un cuaderno sin cambios locales en `EditorViewModel`.

### Puerta de Salida — Gate Fase W6 (100% Obligatorio)
- [ ] `GW6.1` **IdeaPad 5 2-en-1:** cambio automático `Modo Tablet 2-en-1 ↔ Escritorio`, rechazo de palma perfecto, presión/inclinación, navegación táctil con dedos y 2 botones laterales verificados.
- [ ] `GW6.2` **PC + Tableta gráfica:** cursor en hover, atajos de teclado y trazado fluido (Windows Ink + respaldo mouse) verificados.
- [ ] `GW6.3` **Sincronización 3 dispositivos:** Android ↔ IdeaPad 5 ↔ PC Escritorio sin duplicados, sin corrupción de Drive y con conflicto offline manejado con seguridad.
- [ ] `GW6.4` **Empaquetado Release:** `Apuntes.msi` / portable arranca en `< 2 s` sin dependencias externas.
- [ ] `GW6.5` **Fidelidad visual 1:1 «Papel Calmo»** verificada en Día y Noche en ambos factores de forma Windows.
- [ ] 🔒 **CIERRE OFICIAL FASE W6 Y PROYECTO WINDOWS APROBADO POR EL USUARIO.**
