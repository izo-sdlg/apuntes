# Plan Técnico Maestro — Apuntes Windows «Papel Calmo» (PC + Laptop 2-en-1)

> **Estado actual:** `🟡 ACTIVO (Carril independiente de Android)` — Control vivo de tareas, checkboxes y gates en **[`PLAN_EJECUCION_WINDOWS.md`](PLAN_EJECUCION_WINDOWS.md)** (rama Git `windows`).
> **Lectura complementaria:**
> - Plan de ejecución interactivo Windows (`W1`–`W6`): [`PLAN_EJECUCION_WINDOWS.md`](PLAN_EJECUCION_WINDOWS.md)
> - Plan de ejecución independiente de Android (`F1`–`F5`): [`PLAN_EJECUCION.md`](PLAN_EJECUCION.md)
> - Visión funcional y formato `.xopp` v4: [`PLAN_CLON_XOURNAL.md`](PLAN_CLON_XOURNAL.md)
> - Tokens visuales 1:1 «Papel Calmo»: [`diseno/ESPECIFICACION_DISENO.md`](diseno/ESPECIFICACION_DISENO.md)

---

## 1. Visión y Decisiones Arquitectónicas Cerradas

1. **Una sola aplicación nativa para Windows** que cubre **dos factores de forma** sin bifurcación de código:
   - **Modo Escritorio:** PC de escritorio + tableta gráfica USB (Wacom, Huion, XP-Pen o genéricas tipo Temu, con o sin Windows Ink).
   - **Modo Tablet 2-en-1:** Laptops convertibles con pantalla táctil y lápiz activo (equipo de referencia: **Lenovo IdeaPad 5 2-en-1** + lápiz activo recargable USB-C tipo **Lenovo Precision Pen 2 (Laptop)** — 4,096 niveles de presión, inclinación, 2 botones laterales, sin borrador trasero).
2. **Reemplazo completo de [`conexion/escritorio.py`](conexion/escritorio.py) (Opción A):**
   - La app Windows integra en un único ejecutable (`Apuntes.exe` / instalador `.msi`): **Biblioteca «Papel Calmo» + Editor GPU `.xopp` + Sincronización Google Drive + Servidor HTTP local Wi-Fi (puerto `8787`) + Portapapeles compartido (texto e imágenes)**.
   - Elimina por completo la necesidad de abrir Xournal++ para editar en Windows, manteniendo compatibilidad **100% estándar `.xopp` v4** (nunca encierra tus apuntes en un formato propietario).
3. **Misma estética 1:1 «Papel Calmo» en los 3 dispositivos:**
   - **Tablet Android ↔ Lenovo IdeaPad 5 2-en-1 ↔ PC Escritorio**, compartiendo el núcleo Kotlin y los componentes Compose Multiplatform.
4. **Sincronización centralizada en Google Drive para escritorio** (PC + IdeaPad 5) + Wi-Fi/Drive directo con la tablet Android.

---

## 2. Reglas de Higiene Compartida Android ↔ Windows (Cero Retrabajo)

Tanto al avanzar en **Windows (`W1`–`W6`)** como al continuar **Android (`F3`–`F5`)**, todo código compartido en `nucleo/` y los futuros motores debe respetar estas 4 reglas:

1. **Motores 100% Kotlin puro (cero `import android.*`):**
   - `MotorInstrumentos.kt`, `MotorFormas.kt`, `MotorSeleccion.kt`, `MotorEspacioVertical.kt` y la lógica de `SincronizadorBidireccional.kt` deben operar únicamente sobre `ModeloDocumento` (`pt`), tipos geométricos puros (`Float`, `RectanguloPt`) y `HistorialComandos`.
2. **UI Compose sin `android.graphics.*` ni `Context` dentro de composables puros:**
   - Los composables visuales (paneles, diálogos, barras, iconos, tema) deben recibir estado y lambdas (`onAccion`) en vez de `Context`, usando `androidx.compose.ui.graphics.*` y `Haze` (que ya soporta Desktop/Skiko).
3. **Abstracción de renderizado de trazos y fondos:**
   - Toda nueva primitiva visual (ej. líneas punteadas de formas, ejes X/Y, nuevas plantillas de fondo, recoloración nocturna) se describe en coordenadas `pt` + atributos del modelo, para que el backend Android (`android.graphics.Canvas`) y el backend Desktop (`org.jetbrains.skia.Canvas`) produzcan resultados idénticos pixel a pixel.
4. **Sin lógica de plataforma en pruebas unitarias:**
   - Los tests de motores, codec y sincronización deben correr en JVM pura (sin Robolectric ni emulador), de modo que validen simultáneamente Android y Windows.

---

## 3. Arquitectura Multiplataforma Segura (Monorepo con Builds Aislados)

### 3.1 Estructura de proyectos Gradle (Cero choques entre AGP 9.0.1 y Compose Desktop)

Para evitar conflictos de plugins entre Android (`AGP 9.0.1`, Kotlin integrado) y Compose Multiplatform Desktop, el monorepo (`izo-sdlg/apuntes`) mantiene **proyectos Gradle independientes** unidos únicamente por `nucleo/` (librería Kotlin JVM pura vía `includeBuild("../nucleo")`):

```text
conexion/ (monorepo GitHub: izo-sdlg/apuntes)
├── nucleo/                      # Proyecto Gradle Kotlin JVM puro — 0 dependencias de android.* ni Swing
│   └── src/main/kotlin/com/conexion/apuntes/
│       ├── documento/           # ModeloDocumento, CodecXopp (kxml2), JournalAutoguardado (File), HistorialComandos
│       ├── motor/               # IndiceEspacial, MotorBorrador, MaquinaPuntaQuieta,
│       │                        # DetectorTapMultidedo, FiltroRechazoPalma, CurvaPresionLapiz,
│       │                        # (y futuros motores de F4: MotorFormas, MotorSeleccion, MotorInstrumentos, MotorEspacioVertical)
│       ├── datos/               # GestorMateriasPuro, ContratoSync, DetectorConflictos
│       └── red/                 # Protocolo HTTP compartido (constantes, cabeceras X-Doc-Id/X-Rol)
│
├── tableta/                     # Proyecto Gradle Android (AGP 9.0.1 intacto) — includeBuild("../nucleo")
│   └── app/                     # VistaLienzo (Android View 120Hz), GestorEntradaStylus,
│                                # MainActivity, CompartirActivity, ServicioPortapapeles,
│                                # ExportadorPdfAndroid (pdfbox-android), BaseDatosAndroid
│
└── windows/                     # Proyecto Gradle Desktop independiente (Compose Desktop + Skia + Haze) — includeBuild("../nucleo")
    ├── native/                  # apuntes_winink.dll (C/C++ mínimo: WM_POINTER + SlateMode + Clipboard DIB)
    └── app/src/main/kotlin/com/conexion/apuntes/desktop/
        ├── MainDesktop.kt       # Ventana Papel Calmo + DPI Windows
        ├── tema/                # PaletaPapelCalmo, IconosPapelCalmo, AppleGlass (Haze Skiko)
        ├── entrada/
        │   ├── PuenteWinInk.kt          # JNI hacia apuntes_winink.dll (WM_POINTER + historial)
        │   ├── GestorEntradaWindows.kt  # Unifica PT_PEN, PT_TOUCH, PT_MOUSE + 2 botones + atajos teclado
        │   ├── DetectorModoDispositivo.kt # SM_CONVERTIBLESLATEMODE + override manual (Auto/Escritorio/2en1)
        │   └── DiagnosticoLapizWindows.kt # Logger crudo en vivo para calibrar Lenovo Pen y tableta Temu
        ├── lienzo/
        │   ├── MotorTrazoSkia.kt        # Catmull-Rom + presión + estilos + resaltador sobre Skia
        │   ├── RenderizadorFondoSkia.kt # Plantillas vectoriales 1:1 + PDFRenderer (PDFBox)
        │   ├── CacheTeselasSkia.kt      # LRU de org.jetbrains.skia.Image por zoom (0.15x–10x)
        │   └── LienzoDesktop.kt         # Composable Skia con capa tinta húmeda + cursor hover tableta
        ├── editor/              # PantallaEditorDesktop, BarraFlotanteDesktop, IslaDocumentosDesktop, HaloPuntaQuieta
        ├── biblioteca/          # PantallaBibliotecaDesktop, BibliotecaDesktopViewModel
        ├── documento/
        │   └── ExportadorPdfDesktop.kt  # Apache PDFBox JVM (misma lógica AppendMode.APPEND que Android)
        ├── datos/
        │   ├── BaseDatosDesktop.kt      # SQLite + FTS5 local vía sqlite-jdbc (en %LOCALAPPDATA%\Apuntes\)
        │   ├── VigilanteDrive.kt        # WatchService + debounce + guardado atómico anti-corrupción Drive
        │   ├── ArchivadorBandejas.kt    # Archivado Entrada/ y Apuntes-tableta/ (archivar = true/false)
        │   └── ConfigToml.kt            # Lector/escritor compatible 100% con conexion.toml existente
        └── red/
            ├── ServidorLocalDesktop.kt  # HTTP puerto 8787 (retrocompatible 100% con app Android)
            └── PortapapelesWindows.kt   # Monitor Win32 WM_CLIPBOARDUPDATE (texto + CF_DIB/PNG)
```

### 3.2 Auditoría exacta de desacoplamiento del código actual

Verificado directamente sobre los archivos existentes en `tableta/app/src/main/java/com/conexion/apuntes/`:

| Archivo actual | Estado hoy | Acción exacta en `W1` (`PLAN_EJECUCION_WINDOWS.md`) |
|---|---|---|
| `documento/ModeloDocumento.kt` | **0 imports `android.*`** | Mover directo a `nucleo/` sin cambios. |
| `documento/HistorialComandos.kt` | **0 imports `android.*`** | Mover directo a `nucleo/` sin cambios. |
| `motor/IndiceEspacial.kt` | **0 imports `android.*`** | Mover directo a `nucleo/` sin cambios. |
| `motor/MotorBorrador.kt` | **0 imports `android.*`** | Mover directo a `nucleo/` sin cambios. |
| `motor/GestorEntradaStylus.kt` *(clases puras)* | `MaquinaPuntaQuieta`, `DetectorTapMultidedo`, `FiltroRechazoPalma` son puras | Extraer esas 3 clases puras a `nucleo/` (ya tienen tests JVM). |
| `documento/CodecXopp.kt` | Solo `import android.util.Xml` | Sustituir `Xml.newPullParser()` / `Xml.newSerializer()` por `XmlPullParserFactory.newInstance()` (`kxml2`) en `nucleo/`. |
| `documento/JournalAutoguardado.kt` | Solo `import android.content.Context` (para `filesDir`) | Recibir `directorioBase: File` en constructor en `nucleo/`; wrapper Android pasa `context.filesDir`. |
| `datos/GestorMaterias.kt` | Lógica `combinar` / `aplicarEdicion` ya es pura; solo persiste en `SharedPreferences` | Extraer `GestorMateriasPuro` a `nucleo/`; persistencia en Android (`SharedPreferences`) y Desktop (`conexion.toml`/JSON). |
| `ui/tema/PaletaPapelCalmo.kt`, `IconosPapelCalmo.kt`, `AppleGlass.kt` | **0 imports `android.*`** | Replicar 1:1 en `windows/app/.../tema/` (sin forzar Compose Multiplatform en `tableta/`). |
| `ui/editor/BarraFlotanteApple.kt`, `HaloPuntaQuieta.kt`, `IslaDocumentosApple.kt` | UI Compose pura (salvo `BitmapFactory` en `IslaDocumentosApple`) | Adaptar 1:1 en `windows/app/.../editor/` con soporte Modo 2-en-1 / Escritorio y atajos Windows. |
| `motor/MotorTrazo.kt` y `RenderizadorFondo.kt` | `android.graphics.Canvas/Paint/Path` | Backend Skia equivalente en `windows/` (`MotorTrazoSkia` / `RenderizadorFondoSkia`) sobre los mismos modelos `pt` de `nucleo/`. |
| `documento/ExportadorPdf.kt` | `com.tom_roush.pdfbox.*` (`pdfbox-android`) | Replicar en `windows/` sobre `org.apache.pdfbox:pdfbox` JVM (mismo API `PDDocument`, `PDPageContentStream(AppendMode.APPEND)`, `PDExtendedGraphicsState`). |

---

## 4. Subsistema Nativo de Entrada Windows (`WM_POINTER` / Windows Ink)

### 4.1 Por qué NO se puede usar `MouseEvent` de Swing/AWT

En Compose Desktop sobre JVM/AWT, los eventos estándar de AWT convierten el lápiz en `MouseEvent` descartando:
- Presión (`pressure`), inclinación (`tiltX`/`tiltY`), rotación y botones del barril (`PEN_FLAG_BARREL`).
- Distinción entre `PT_PEN` y `PT_TOUCH` (imposible hacer rechazo de palma real en la IdeaPad 5 2-en-1).
- Muestras históricas de alta frecuencia (`120–240 Hz`), generando trazos poligonales al escribir rápido.

### 4.2 Puente Nativo Win32 (`apuntes_winink.dll`, C/C++ sin dependencias externas)

Una librería nativa minimalista (~400 líneas de C/C++ compilada con MSVC/MinGW x64, empaquetada dentro del JAR/instalador y cargada vía JNI o Foreign Function & Memory API de JDK 21+):

1. **Subclasificación del `HWND` de la ventana Skiko** (`SetWindowSubclass` en `comctl32.dll`):
   - Habilita `EnableMouseInPointer(FALSE)` (para no mezclar mouse legacy con `PT_PEN`/`PT_TOUCH`, o gestiona explícitamente `PT_MOUSE` en el handler).
   - Intercepta `WM_POINTERENTER`, `WM_POINTERDOWN`, `WM_POINTERUPDATE`, `WM_POINTERUP`, `WM_POINTERLEAVE`, `WM_POINTERCAPTURECHANGED`.
2. **Lectura completa de historial sin pérdida (`GetPointerPenInfoHistory`):**
   - Por cada `WM_POINTERUPDATE` de tipo `PT_PEN`, lee `historyCount` (típico 2–6 puntos por frame a 60/120 Hz) y entrega todos los puntos ordenados cronológicamente (del más antiguo al más reciente, invirtiendo el array que devuelve Win32) a un ring-buffer lock-free hacia Kotlin:
     ```text
     EventoPunteroWin(
       pointerId: Int,
       tipo: TipoPunteroWin,        // PEN | TOUCH | MOUSE
       accion: AccionPunteroWin,    // HOVER_ENTER | HOVER_MOVE | DOWN | MOVE | UP | CANCEL | HOVER_LEAVE
       xPx: Float, yPx: Float,      // Coordenadas cliente físicas (ScreenToClient + alta resolución himetric)
       presion: Float,              // pointerPenInfo.pressure / 1024.0f (0f..1f; si no reporta -> 0.5f)
       tiltX: Float, tiltY: Float,  // grados -90..+90
       botonBarril: Boolean,        // PEN_FLAG_BARREL (botón lateral principal)
       botonSecundario: Boolean,    // POINTER_FLAG_SECONDBUTTON / botón lateral 2
       borradorInvertido: Boolean,  // PEN_FLAG_INVERTED | PEN_FLAG_ERASER
       contactoAnchoPx: Float,      // rcContact en PT_TOUCH (para FiltroRechazoPalma por área)
       tiempoMs: Long,              // PerformanceCount / dwTime
       esHistorico: Boolean
     )
     ```
   - **Precisión sub-píxel (`HIMETRIC`):** usar `GetPointerInfo` / `ptHimetricLocationRaw` escalado al viewport del monitor (vía `GetPointerDeviceRects`) cuando el dispositivo lo expone, logrando trazos ultra suaves incluso en zoom `6x–10x`.
3. **Detección en vivo de bisagra 360° (IdeaPad 5 2-en-1):**
   - Consultar `GetSystemMetrics(SM_CONVERTIBLESLATEMODE)` al iniciar y al recibir `WM_SETTINGCHANGE` (`lParam == "ConvertibleSlateMode"`):
     - `0` → **Modo Tablet 2-en-1** (pantalla plegada / teclado desconectado).
     - `1` → **Modo Escritorio / Laptop**.
   - Siempre con selector manual en Ajustes (`Auto` / `Tablet 2-en-1` / `Escritorio`) por si el usuario quiere forzar un modo.

### 4.3 Matriz de Compatibilidad de Hardware de Entrada (3 Niveles)

| Nivel | Hardware objetivo | Vía de entrada | Comportamiento garantizado |
|---|---|---|---|
| **Nivel 1** | **Lenovo IdeaPad 5 2-en-1** + lápiz activo USB-C (Precision Pen 2 / AES 2.0 / MPP 2.0 / WGP) y otras 2-en-1 (Surface, HP Envy/Spectre, Asus Zenbook Flip) | `WM_POINTER` (`PT_PEN`) | 4,096 niveles de presión normalizados, inclinación, rechazo de palma nativo (`PT_PEN` bloquea `PT_TOUCH` + `FiltroRechazoPalma`), **2 botones laterales configurables**. |
| **Nivel 2** | **Tableta gráfica USB con Windows Ink** (Wacom, Huion, XP-Pen, genéricas Temu con Windows Ink activo en su driver) | `WM_POINTER` (`PT_PEN`) | Presión real, botones laterales del lápiz y **cursor de precisión en hover** (anillo del grosor real) porque el usuario mira el monitor y no la mano. |
| **Nivel 3** | **Respaldo Universal** (tableta gráfica genérica de Temu sin driver Windows Ink o emulando mouse / uso con ratón) | `PT_MOUSE` / AWT `PointerEvent` | En Modo Escritorio permite dibujar limpiamente sin bloqueo (presión constante o curva opcional por velocidad + estabilizador Catmull-Rom). |

### 4.4 Mapeo Configurable de los 2 Botones Laterales (Lenovo Pen y Tableta Gráfica)

Dado que el lápiz de la IdeaPad 5 no tiene borrador trasero y cuenta con **2 botones laterales**, el perfil por defecto asignará (100% personalizable en Ajustes):

| Botón | Acción por defecto | Alternativas configurables |
|---|---|---|
| **Botón lateral inferior** *(mantenido al tocar)* | **Borrador rápido (`hold-to-erase`)** — borra mientras lo mantienes pulsado y vuelve instantáneamente al bolígrafo al soltarlo | Alternar Borrador, Lazo, Panear hoja, Deshacer |
| **Botón lateral superior** *(clic o mantenido)* | **Lazo / Selección rápida** *(en Modo Escritorio)* o **Invocar barra flotante en la punta** *(en Modo 2-en-1)* | Borrador rápido, Lazo, Menú contextual, Alternar última herramienta |

> **Verificación empírica obligatoria (`W2.4`):** antes de fijar los flags exactos de los 2 botones del lápiz Lenovo y de la tableta Temu, se validarán en vivo con **`DiagnosticoLapizWindows`** (igual que `PantallaDiagnosticoLapiz` en Android), ya que algunos drivers de Lenovo envían el botón 1 como `PEN_FLAG_BARREL` y el botón 2 como `PEN_FLAG_ERASER` o `POINTER_FLAG_SECONDBUTTON` (o requieren ajustar la acción en *Lenovo Pen Settings*).

### 4.5 Hallazgos Empíricos de Hardware Registrados (`W2.4`)

| Equipo probado | Fecha | `digitizerCaps` / Modo | Frecuencia y precisión | Presión / Tilt reales | Botones laterales y notas clave |
|---|---|---|---|---|---|
| **PC Escritorio (`Windows 11`) + Tableta Gráfica USB** | `2026-12-29` | `0x88` (`NID_EXTERNAL_PEN \| NID_READY`), `tactilIntegrada=false`, `SlateMode=0` → **`Modo Escritorio`** | **334 Hz pico**, **100% sub-píxel `HIMETRIC`** (`19,172/19,172` eventos `PT_PEN`, `0` pérdidas) | Presión **`0.003 .. 1.000`**; `tiltX -24°..+60°`, `tiltY -29°..+34°` (`penMask=0xd`) | `penFlags=0x0` en `DOWN` (`pointerFlags=0x16016`); `vioBotonBarril/Secundario/Borrador=false` (driver de la tableta mapea botones a atajos de teclado/mouse → soportar ambos en `W3.2`). Perfil `CurvaPresionLapiz.PERFIL_TABLETA_GRAFICA` calibrado en `nucleo/`. |
| **Lenovo IdeaPad 5 2-en-1 (`Windows 11`, 125% DPI) + Lápiz activo USB-C** | `2026-12-29` | `0xcd` (`NID_INTEGRATED_TOUCH \| NID_INTEGRATED_PEN \| NID_MULTI_INPUT \| NID_READY`), `tactilIntegrada=true`, `maxTouches=10`; bisagra **verificada `SlateMode 1 → 0 → 1`** en vivo vía `WM_SETTINGCHANGE` | **459 Hz pico**, **100% sub-píxel `HIMETRIC`** (`17,997/17,997`, `14,523` `PT_PEN`, `3,474` `PT_TOUCH`, `38` históricos) | Presión **`0.001 .. 1.000`**; `tiltX -33°..+62°`, `tiltY -56°..+57°` (`penMask=0xd`) | **Rechazo de palma hardware activo** (`penConTouchSimultaneo=0`); panel táctil reporta `rcContact=0` → en `W3.2` priorizar barrera `PT_PEN` + ventana hover/post-lápiz + escritura exclusiva con lápiz. Botones laterales desactivados en el driver del usuario → mapeo estándar Windows Ink por defecto (`PEN_FLAG_ERASER`/`INVERTED` = borrador rápido `hold-to-erase`; `PEN_FLAG_BARREL`/`POINTER_FLAG_SECONDBUTTON` = configurable en Ajustes: borrador rápido, barra flotante o lazo). Perfil `CurvaPresionLapiz.PERFIL_2EN1` calibrado en `nucleo/`. |

---

## 5. Dos Modos de Ergonomía en la Misma App (Cero Conflictos)

Ambos modos comparten **exactamente el mismo motor, documentos, colores y componentes**; únicamente cambian el perfil de entrada y el layout de controles:

| Aspecto | Modo Tablet 2-en-1 *(IdeaPad 5 plegada)* | Modo Escritorio *(PC + Tableta gráfica / Laptop normal)* |
|---|---|---|
| **Activación** | Automática cuando `SM_CONVERTIBLESLATEMODE == 0` (o manual) | Automática cuando `SM_CONVERTIBLESLATEMODE == 1` (o manual) |
| **Barra de herramientas** | Flotante «Apple Glass» + gesto **Punta quieta** (`460 ms`) o fijada `📌` | Fija superior/lateral compacta siempre accesible (sin necesidad de punta quieta, aunque activable) |
| **Entrada de dibujo** | Solo `PT_PEN` (rechazo de palma estricto; `touchDrawing` desactivado) | `PT_PEN` + respaldo `PT_MOUSE` (para tabletas genéricas sin Windows Ink) |
| **Navegación y Zoom** | 1 dedo paneo, pellizco 2 dedos (`0.15x–10x`), tap 2 dedos `Undo`, tap 3 dedos `Redo` | `Espacio + arrastrar` o botón central para paneo, `Ctrl + rueda` zoom al cursor, `Rueda` scroll vertical, `Shift + rueda` horizontal |
| **Atajos de teclado** | Disponibles si se conecta teclado Bluetooth | Completos: `Ctrl+Z`, `Ctrl+Shift+Z`/`Ctrl+Y`, `Ctrl+S`, `Ctrl+F`, `1–5` herramientas, `E` borrador, `L` lazo, `H` mano, `Ctrl+V` pegar imagen/texto, `F11` pantalla completa |
| **Cursor en Hover** | Punto minimalista discreto (`3 dp`) | **Anillo de precisión** al diámetro real del bolígrafo/borrador en pantalla (esencial al mirar el monitor con tableta gráfica) |
| **Tamaño de controles** | Targets táctiles `>= 44 dp` (mismo espaciado que Android) | Targets compactos `32–36 dp` adaptados a ratón/lápiz y escalado DPI de Windows (`100%–200%`) |
| **Curva de presión** | Perfil independiente `perfil_2en1` (calibrado para Lenovo Pen) | Perfil independiente `perfil_tableta_grafica` (calibrado para tableta Temu) |

---

## 6. Motor Gráfico GPU (Skia) y PDF en Windows

1. **Renderizado en 2 capas (idéntico al diseño de Android):**
   - **Capa seca (teselas LRU `CacheTeselasSkia`):** teselas `512 × 512 px` (`org.jetbrains.skia.Image`) rasterizadas en segundo plano con `IndiceEspacial` para consultar solo los trazos visibles; soporte de zoom `0.15x` a `10x` sin pixelado ni tirones con 7,000+ trazos.
   - **Capa húmeda (trazo en curso + instrumentos geométricos + cursor hover):** dibujada directamente en cada frame GPU sobre el lienzo Skiko (`Direct3D 12` / `OpenGL` en Windows), consumiendo todo el lote `GetPointerPenInfoHistory` + predicción de 1 frame si se habilita.
   - **Efecto «Apple Glass»:** `dev.chrisbanes.haze` ya soporta Skiko Desktop nativamente usando `SkImageFilter::MakeBlur`, conservando el blur real `26 dp` sobre la cuadrícula en Día y Noche.
2. **PDFs de fondo y exportación:**
   - **Exportación vectorial (`ExportadorPdfDesktop.kt`):** Apache PDFBox JVM en modo `AppendMode.APPEND` sobre el `doc.xopp.bg.pdf` original (texto 100% seleccionable/buscable, peso mínimo, idéntico a `ExportadorPdf.kt` de Android).
   - **Renderizado de fondo PDF en pantalla:** `PDFRenderer` de Apache PDFBox cacheado por página/zoom en `CacheTeselasSkia` (con opción de cambiar el decoder a `PDFium` JNI si se detectan PDFs pesados de >200 páginas con vectores complejos).

---

## 7. Topología de Sincronización de 3 Dispositivos (Anti-Conflicto)

```text
  ┌─────────────────────────┐             ┌─────────────────────────────┐
  │  PC Escritorio (Win)    │             │  Lenovo IdeaPad 5 2-en-1    │
  │  Apuntes (Modo Desk)    │             │  Apuntes (Modo 2-en-1/Desk) │
  │  archivar = true        │             │  archivar = false           │
  │  SQLite local (AppData) │             │  SQLite local (AppData)     │
  └───────────┬─────────────┘             └──────────────┬──────────────┘
              │ lectura/escritura atómica                │ lectura/escritura atómica
              ▼                                          ▼
  ┌─────────────────────────────────────────────────────────────────────┐
  │            Google Drive para Escritorio (sincronización)            │
  │   Mi unidad\Apuntes\Clases\<Materia>\<mes>\<titulo>.xopp (+ .pdf)   │
  │   Mi unidad\Apuntes\Entrada\          (bandeja Wi-Fi)               │
  │   Mi unidad\Apuntes-tableta\          (bandeja directa Android)     │
  │   Mi unidad\Apuntes\_Duplicados\      (respaldo seguro)             │
  └──────────────────────────────────▲──────────────────────────────────┘
                                     │ Drive directo (OAuth drive.file)
                                     │ o Wi-Fi local (:8787) a PC / IdeaPad 5
                          ┌──────────┴──────────┐
                          │   Tablet Android    │
                          │   Apuntes (Mobile)  │
                          └─────────────────────┘
```

### 7.1 Invariantes de seguridad (cero pérdida y cero corrupción)

1. **Índice y caché 100% locales fuera de Drive:**
   - `indice.sqlite3` (SQLite + FTS5 vía `sqlite-jdbc`) y `.miniaturas\` viven en `%LOCALAPPDATA%\Apuntes\` (o junto al `.exe` en modo portable fuera de Drive). **Nunca** dentro de `Mi unidad\`, eliminando conflictos de locks de Google Drive.
2. **Escritura atómica compatible con Google Drive for Desktop:**
   - Al guardar un cuaderno `.xopp` (o su `.pdf` exportado), primero se escribe a `%LOCALAPPDATA%\Apuntes\staging\<doc_id>.tmp`, se hace `fsync`, y luego se mueve al destino final en Drive con reintento corto ante `AccessDeniedException` (por si Drive está leyendo el archivo justo en ese milisegundo). Nunca se escribe byte a byte directamente sobre el archivo sincronizado.
3. **Detección de conflictos antes de guardar (Optimistic Concurrency por SHA-256):**
   - Al abrir un cuaderno, se memoriza `sha256Base` del `.xopp` en disco.
   - Antes de volcar cambios al disco/Drive, se vuelve a calcular el `sha256Actual` del archivo en Drive:
     - `sha256Actual == sha256Base` → nadie lo tocó desde otro equipo; se reemplaza limpiamente.
     - `sha256Actual != sha256Base` y sin cambios locales → recarga limpia (con aviso discreto «Actualizado desde otro dispositivo»).
     - `sha256Actual != sha256Base` **y** hay cambios locales (ej. editaste offline en la IdeaPad 5 y también en la PC/Android) → **NUNCA se sobreescribe**; se guarda la versión local como `<Título> (conflicto <NombreEquipo> YYYY-MM-DD HH-mm).xopp` en la misma carpeta y se muestra aviso claro para revisar/fusionar.
4. **Regla de archivador único (`archivar = true/false` en `conexion.toml`):**
   - Solo **un** equipo Windows (por defecto la PC principal) procesa y mueve archivos nuevos desde `Entrada/` y `Apuntes-tableta/` hacia `Clases/<Materia>/<mes>/`.
   - La IdeaPad 5 (`archivar = false`) puede crear, editar, renombrar y sincronizar cuadernos directamente en `Clases/<Materia>/<mes>/`, y leer todo en tiempo real mediante `WatchService` (con debounce de `1.5 s` para no disparar recargas mientras Drive termina de sincronizar).
5. **Retrocompatibilidad 100% con el protocolo Android actual:**
   - `ServidorLocalDesktop.kt` implementa en el puerto `8787` (misma clave de `conexion.toml`) todos los endpoints que ya consume la app Android: `/api/materias`, `/api/buscar`, `/api/subir` (con `X-Doc-Id`, `X-Rol`, `X-Modificado`), `/api/notas/sync`, `/archivo/xopp/<doc_id>`, `/api/portapapeles` y `/api/portapapeles/imagen`.
   - `PortapapelesWindows.kt` monitorea `WM_CLIPBOARDUPDATE` (texto + capturas `Win+Shift+S` en `CF_DIB` convertidas a PNG en memoria, límite `8 MB`, nada en disco).

---

## 8. Control de Ejecución y Flujo Git

Para evitar cualquier cruce con las fases, reglas y gates de Android (`PLAN_EJECUCION.md`), toda la ejecución de Windows (`W1`–`W6`, checkboxes, modificaciones del usuario `W*.A*` y puertas de salida `GW1`–`GW6`) se controla exclusivamente en:

- **[`PLAN_EJECUCION_WINDOWS.md`](PLAN_EJECUCION_WINDOWS.md)**

### Flujo Git del Monorepo (`izo-sdlg/apuntes`)
- **`main`:** rama siempre estable (compilan tanto Android como Windows).
- **`windows`:** rama de trabajo activa para las fases `W1`–`W6`; se fusiona a `main` al cerrar cada Gate (`GW1`–`GW6`) tras aprobación del usuario.
- **Prefijos de commit:** `nucleo(W*):`, `windows(W*):`, `android(F*):`, `docs:`.
