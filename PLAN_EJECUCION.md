# Plan de Ejecución Técnico e Interactivo — Clon Xournal++ + Apuntes («Papel Calmo»)

> **Archivo de control vivo e ingeniería del proyecto.**
> Lectura complementaria obligatoria:
> - Visión general y catálogo de referencia: [`PLAN_CLON_XOURNAL.md`](PLAN_CLON_XOURNAL.md)
> - Especificación visual 1:1 (tokens, medidas, gestos): [`diseno/ESPECIFICACION_DISENO.md`](diseno/ESPECIFICACION_DISENO.md)
> - Referencia visual offline 1:1: [`diseno/maqueta_papel_calmo.html`](diseno/maqueta_papel_calmo.html)
> - Plan independiente de Windows (PC + Lenovo IdeaPad 5 2-en-1): [`PLAN_EJECUCION_WINDOWS.md`](PLAN_EJECUCION_WINDOWS.md) *(arquitectura en [`PLAN_WINDOWS.md`](PLAN_WINDOWS.md))*

---

## 🤖 PROMPT INDEXADO OBLIGATORIO PARA EL AGENTE

```text
[INSTRUCCIONES DE EJECUCIÓN ESTRICTA — LEER ANTES DE ACTUAR]

Eres el ingeniero implementador de este proyecto. Este archivo (PLAN_EJECUCION.md) es tu
contrato de ejecución y panel de control. Debes cumplir ESTAS 6 REGLAS SIN EXCEPCIÓN:

R1. AUTO-EDICIÓN OBLIGATORIA DE ESTE ARCHIVO:
    Cada vez que completes y verifiques una tarea (ej. F1.1), DEBES editar
    PLAN_EJECUCION.md en ese mismo turno:
      - Cambia `[ ]` por `[x]` en la tarea completada.
      - Actualiza el conteo y porcentaje en "Índice y Tablero de Progreso".
      - Actualiza "PUNTO DE CONTINUACIÓN ACTUAL" (siguiente ID y archivos modificados).

R2. REGLA DE PUERTA ESTRICTA DEL 100% (PROHIBIDO SALTAR DE FASE):
    NO puedes empezar, diseñar código ni tocar archivos de la Fase N+1 mientras la
    Fase N no esté terminada al 100%. Una fase solo está al 100% cuando:
      (a) TODAS las tareas base `[ ]` de la Fase N estén en `[x]`,
      (b) TODAS las "Modificaciones Adicionales del Usuario" de la Fase N estén en `[x]`,
      (c) TODOS los "Criterios de Verificación (Gate)" estén en `[x]`, y
      (d) El usuario haya dado su APROBACIÓN EXPLÍCITA (`🔒 CIERRE OFICIAL`).

R3. MODIFICACIONES ADICIONALES DURANTE O AL TERMINAR UNA FASE:
    Si el usuario pide cualquier cambio, mejora, ajuste visual o función extra durante la
    programación de la Fase N o al revisarla al final:
      - Agrégalo inmediatamente como un nuevo ítem `[ ] FN.A1`, `[ ] FN.A2`, etc. dentro
        de "Modificaciones Adicionales del Usuario" de la Fase N (con sus archivos y plan).
      - Implementa, verifica y marca `[x]` cada modificación.
      - La Fase N NO se cierra mientras exista un solo `FN.A*` en `[ ]`.

R4. CEREMONIA DE CIERRE DE FASE:
    Cuando todos los checkboxes de la Fase N (excepto `🔒 CIERRE OFICIAL`) estén en `[x]`:
      - Cambia el estado de la fase en el Tablero a `⏳ ESPERANDO APROBACIÓN`.
      - DETENTE y entrega un resumen técnico claro (archivos tocados, pruebas corridas y
        verificación visual contra `diseno/maqueta_papel_calmo.html`).
      - Pregunta explícitamente: "¿Apruebas cerrar la Fase N al 100% para pasar a la
        Fase N+1, o quieres añadir alguna modificación adicional antes de cerrarla?"
      - SOLO tras aprobación explícita marca `[x] 🔒 CIERRE OFICIAL`, cambia la fase
        a `✅ COMPLETADA (100%)` y cambia la Fase N+1 de `🔒 BLOQUEADA` a `🟡 EN PROGRESO`.

R5. FIDELIDAD VISUAL 1:1 OBLIGATORIA:
    Cada pantalla, cápsula, blur (`26dp`), color (`Color(0xFF...)`), radio, gesto y regla
    debe coincidir EXACTAMENTE 1:1 con `diseno/ESPECIFICACION_DISENO.md` y
    `diseno/maqueta_papel_calmo.html`. PROHIBIDO usar widgets genéricos de Material 3 o
    poner barritas externas de ángulos/trazar para las reglas.

R6. REPORTE DE PROGRESO EN CADA TURNO:
    Al finalizar cada turno donde avances tareas, indica explícitamente qué IDs marcaste
    como `[x]` en `PLAN_EJECUCION.md`, qué comandos de verificación pasaron y cuál es
    el siguiente ID pendiente.
```

---

## 💬 Prompts Rápidos para el Usuario (Copiar y Pegar en cualquier chat)

- **Retomar donde quedaste:**
  > `Lee PLAN_EJECUCION.md y sigue sus reglas obligatorias. Dime en qué ID estamos y continuemos con la fase activa.`
- **Añadir una modificación durante o al final de la fase activa:**
  > `Agrega esta modificación adicional a la fase activa en PLAN_EJECUCION.md y ejecútala antes de cerrar la fase: [tu cambio aquí]`
- **Aprobar el cierre y desbloquear la siguiente fase:**
  > `Apruebo cerrar la Fase actual al 100%. Marca el cierre oficial en PLAN_EJECUCION.md y desbloquea la siguiente fase.`

---

## 📍 PUNTO DE CONTINUACIÓN ACTUAL

- **Estado del proyecto:** `✅ PROYECTO COMPLETADO AL 100%` *(Fases Pre + 1–5 y 12/12 modificaciones adicionales `F5.A1`–`F5.A12` cerradas oficialmente con aprobación explícita del usuario)*.
- **Release final de producción:** **`v1.1.3` (`versionCode = 6`)** — `nucleo` (`55/55`), `windows` (`66/66`), `tableta` (`83/83` + `lintVitalRelease`), Python (`3/3`) = **`207/207` tests en verde**, `0` imports `androidx.compose.material3`, 100 % «Papel Calmo» (`appleGlass` `26dp`), API 24+.
- **Distribución:** Instalado en Honor Pad 9 (`AMABUN5123G09352`) y PC local; publicado en Google Drive (`Apuntes/app/actualizaciones.json`), `izo-sdlg/apuntes` (`main`) e `izo-sdlg/descargas-personales` (`v1.1.3`).
- **Estado del hardware:** Honor Pad 9 (`HEY2-W09`, Android 14 / API 34, 2560×1600 @ 288 dpi, serial ADB `AMABUN5123G09352`) + **Honor Choice Pencil físico** emparejado y calibrado.
- **Última actualización:** `2027-01-01` (**`🔒 CIERRE OFICIAL FASE 5 Y PROYECTO (100%)`** — release **`v1.1.3`**).

---

## 📊 Índice y Tablero de Progreso

| Fase | Nombre | Tareas Base | Modif. Usuario | Estado | Enlace |
|---|---|---:|---:|---|---|
| **Pre** | Análisis (`conexion` + Xournal++ 1.3.8) y Diseño 1:1 «Papel Calmo» | 5 / 5 (100%) | 0 / 0 | ✅ COMPLETADA (100%) | [Pre-requisitos](#pre-requisitos-completados) |
| **Fase 1** | Entorno SDK, Base Kotlin/Compose y UI 1:1 (Biblioteca + Transferencia) | 7 / 7 (100%) | 0 / 0 | ✅ COMPLETADA (100%) | [Ir a Fase 1](#fase-1--entorno-sdk-base-kotlincompose-y-ui-papel-calmo-11) |
| **Fase 2** | Modelo `.xopp` v4, Catálogo Local y Sincronización Sin Duplicados (Android + PC) | 7 / 7 (100%) | 0 / 0 | ✅ COMPLETADA (100%) | [Ir a Fase 2](#fase-2--modelo-xopp-v4-catálogo-local-y-sincronización-sin-duplicados) |
| **Fase 3** | Calibración Choice Pencil + Motor 120 Hz + Editor MVP «Papel Calmo» 1:1 | 9 / 9 (100%) | 9 / 9 | ✅ COMPLETADA (100%) | [Ir a Fase 3](#fase-3--calibración-choice-pencil--motor-120-hz--editor-mvp-papel-calmo-11) |
| **Fase 4** | Reglas Directas, Formas, Selección, Espacio Vertical, Capas y Portapapeles Imagen | 8 / 8 (100%) | 0 / 0 | ✅ COMPLETADA (100%) | [Ir a Fase 4](#fase-4--reglas-directas-formas-selección-capas-y-portapapeles-imagen) |
| **Fase 5** | LaTeX Offline, Láser, Audio, Sincronización Bidireccional y Release Final | 6 / 6 (100%) | 12 / 12 | ✅ COMPLETADA (100%) | [Ir a Fase 5](#fase-5--extras-xournal-sincronización-bidireccional-y-release-final) |

> **Nota:** La aplicación nativa de Windows (PC + Lenovo IdeaPad 5 2-en-1) se gestiona en su propio plan independiente [`PLAN_EJECUCION_WINDOWS.md`](PLAN_EJECUCION_WINDOWS.md) para no mezclar fases, reglas ni gates con Android.

> **Estados:** `🔒 BLOQUEADA` → `🟡 EN PROGRESO` → `⏳ ESPERANDO APROBACIÓN` → `✅ COMPLETADA (100%)`

---

## 🗂️ Mapa de Arquitectura y Paquetes Objetivo

### Android (`tableta/app/src/main/java/com/conexion/apuntes/`)
```text
com.conexion.apuntes/
├── [Java existente conservado e integrado]
│   ├── Envio.java                    # Cola multi-destino (evoluciona a lotes doc_id)
│   ├── Drive.java                    # OAuth loopback + Drive API (evoluciona a PATCH)
│   ├── Portapapeles.java             # Cliente HTTP portapapeles (texto + imágenes en F4)
│   ├── ServicioPortapapeles.java     # ForegroundService (se mantiene intacto)
│   ├── EnviarPortapapelesActivity.java
│   └── CompartirActivity.java        # Evoluciona a diálogo Papel Calmo (Anotar vs Enviar)
│
├── ui/
│   ├── tema/
│   │   ├── PaletaPapelCalmo.kt       # Tokens exactos Light/Dark de ESPECIFICACION_DISENO.md
│   │   ├── AppleGlass.kt             # Modifier backdrop blur 26dp (Haze/RenderEffect) + borde hairline
│   │   └── IconosPapelCalmo.kt       # Vectores SVG 1.75dp (strokeCap=Round)
│   ├── navegacion/
│   │   └── AppApuntes.kt             # Router principal: Biblioteca ↔ Editor ↔ Transferencia ↔ Diagnostico
│   ├── biblioteca/
│   │   ├── PantallaBiblioteca.kt     # UI 1:1 Pantalla 2 (sidebar 208dp + grid 3x2 + buscador)
│   │   └── BibliotecaViewModel.kt
│   ├── sync/
│   │   ├── PantallaTransferencia.kt  # UI 1:1 Pantalla 3 (Destinos + Portapapeles + Choice Pencil)
│   │   └── TransferenciaViewModel.kt
│   ├── editor/
│   │   ├── PantallaEditor.kt         # UI 1:1 Pantalla 1 (Isla Apple + Cápsula Der + Micro-píldora + Barra)
│   │   ├── IslaDocumentosApple.kt    # Menú translúcido 285dp con miniaturas 36x28dp + ⇄
│   │   ├── BarraFlotanteApple.kt     # Cápsula 48dp + popovers 20dp + Pin 📌
│   │   ├── HaloPuntaQuieta.kt        # Aro progreso 44dp (130ms → 460ms)
│   │   └── EditorViewModel.kt
│   └── diagnostico/
│       └── PantallaDiagnosticoLapiz.kt # Logger crudo MotionEvent/KeyEvent para Honor Choice Pencil
│
├── documento/
│   ├── ModeloDocumento.kt            # Documento, Pagina, Fondo, Capa, Trazo, Imagen, Texto, Tex, Audio
│   ├── CodecXopp.kt                  # Lector/Escritor GZIP+XML fileversion="4" + <preview> + domain="attach"
│   ├── JournalAutoguardado.kt        # Guardado incremental rápido en files/cuadernos/<doc_id>/
│   ├── ExportadorPdf.kt              # Exportación vectorial (PdfDocument + PDFBox-Android AppendMode)
│   └── HistorialComandos.kt          # Pila Undo/Redo por comandos atómicos
│
├── motor/
│   ├── VistaLienzo.kt                # SurfaceView/View 120Hz (tinta húmeda front-buffer + tiles secos)
│   ├── GestorEntradaStylus.kt        # MotionEvent histórico, rechazo palma, estado punta quieta, gestos
│   ├── CacheTeselas.kt               # LRU bitmap tiles vectoriales dependientes de zoom (hasta 8x)
│   ├── IndiceEspacial.kt             # Grid espacial por página para hit-test O(1) en 2,000+ trazos
│   ├── MotorTrazo.kt                 # Presión 4096, suavizado Catmull-Rom, estabilizador, estilos línea
│   ├── MotorBorrador.kt              # deleteStroke + standard (splitting) + whiteout
│   ├── RenderizadorFondo.kt          # Plantillas vectoriales (graph/lined/ruled/dotted/iso/staves)
│   ├── RenderizadorPreview.kt        # Miniatura real PNG de página 1 (fondo/PDF + capas visibles)
│   ├── MotorSeleccion.kt             # Lazo, rectángulo, objeto, multicapa, transformación, orden Z
│   ├── MotorFormas.kt                # Recta, flechas, rect, elipse, ejes X/Y, spline, reconocedor, snap
│   ├── MotorEspacioVertical.kt       # Desplazamiento vertical de elementos bajo línea de corte
│   └── MotorInstrumentos.kt          # Regla recta, Escuadra, Compás (manijas directas + imán + 2 dedos)
│
└── datos/
    ├── BaseDatosApuntes.kt           # SQLite/Room + tabla FTS5 local (cuadernos, drive_ids, sync_state)
    └── RepositorioApuntes.kt         # Unifica cuadernos locales + índice remoto de PC (`/api/buscar`)
```

### Windows (`conexion/` — modificaciones quirúrgicas sin añadir dependencias pip)
- `conexion/almacen.py` → columna `doc_id`, `rol` (`xopp`/`pdf`/`bgpdf`), `modificado_en`, búsqueda/reemplazo por `doc_id`.
- `conexion/servidor.py` → cabeceras `X-Doc-Id`, `X-Rol`, `X-Modificado` en `/api/subir`, nuevo `GET /api/notas/sync`, extensión imagen en `/api/portapapeles` (Fase 4).
- `conexion/ingesta.py` → `TIPOS["xopp"] = {".xopp"}`, reconocimiento `.xopp.bg.pdf`, actualización en sitio por `doc_id` (cero copias `-2`).
- `conexion/miniaturas.py` → extracción instantánea de `<preview>` Base64 desde `.xopp` con `gzip` + `xml.etree.ElementTree` (0 llamadas PowerShell).
- `conexion/escritorio.py` → agrupar `.xopp` + `.pdf` del mismo `doc_id` en un solo ítem con botones *Abrir PDF* y *Editar en Xournal++*.
- `conexion/portapapeles.py` → añadir lectura `CF_DIB` / PNG en Windows vía `ctypes` + `user32` (Fase 4).

---

## Pre-requisitos Completados

- [x] `P.1` Análisis completo de `conexion` (Windows) y `tableta` (Android).
- [x] `P.2` Auditoría de Xournal++ 1.3.8 local (`settings.xml`, `toolbar.ini`, `pagetemplates.ini`, `.xopp` real y geometría `StraightRulerView`/`SetsquareView`/`CompassView`).
- [x] `P.3` Plan maestro guardado en `PLAN_CLON_XOURNAL.md`.
- [x] `P.4` Maqueta visual 1:1 offline guardada en `diseno/maqueta_papel_calmo.html`.
- [x] `P.5` Especificación pixel a pixel guardada en `diseno/ESPECIFICACION_DISENO.md`.
- [x] 🔒 **CIERRE OFICIAL PRE-REQUISITOS APROBADO POR EL USUARIO** (`2026-12-24`).

---

## Fase 1 — Entorno SDK, Base Kotlin/Compose y UI «Papel Calmo» (1:1)

- **Estado:** `✅ COMPLETADA (100%)`
- **Objetivo:** Dejar el proyecto Android compilando con AGP 9.0.1 + Kotlin integrado + Jetpack Compose + Haze (blur real) manteniendo las clases Java actuales intactas, e implementar el sistema visual **Papel Calmo 1:1** con las pantallas funcionales de **Biblioteca**, **Transferencia/Portapapeles** y **Diagnóstico del Lápiz**.
- **Completable sin el lápiz:** Sí, 100%.

### Tareas Base (Fase 1)

- [x] **F1.1 — Configurar Android SDK y validar compilación + `adb` en Honor Pad 9**
  - **Archivos a modificar:** `tableta/local.properties`
  - **Qué hacer:**
    - Instalar Android SDK Command-Line Tools (en `C:/Users/USUARio/AppData/Local/Android/Sdk`) e instalar `platforms;android-36`, `build-tools;36.0.0` (o compatible con AGP 9.0.1) y aceptar licencias con `sdkmanager --licenses`.
    - Verificar `sdk.dir=C\:/Users/USUARio/AppData/Local/Android/Sdk` en `tableta/local.properties`.
  - **Verificación:** Ejecutar Gradle `assembleDebug` en `tableta/` con exit code `0`, conectar la Honor Pad 9 por USB/Wi-Fi (`adb devices`) e instalar `app-debug.apk` comprobando que la app actual arranca sin crash.

- [x] **F1.2 — Migración Gradle a Kotlin (AGP 9 built-in) + Compose + Haze + Jetpack Ink/Motion**
  - **Archivos a crear/modificar:** `tableta/gradle/libs.versions.toml` (nuevo), `tableta/build.gradle.kts`, `tableta/app/build.gradle.kts`, `tableta/app/src/main/AndroidManifest.xml`, `tableta/app/src/main/java/com/conexion/apuntes/MainActivity.java` (migrar a `MainActivity.kt` o delegar a Compose manteniendo mismo `android:name=".MainActivity"`).
  - **Qué agregar/modificar:**
    - **IMPORTANTE AGP 9.0.1:** AGP 9 trae **Kotlin integrado de fábrica** — **NO** aplicar `org.jetbrains.kotlin.android`; aplicar únicamente `com.android.application` (`9.0.1`) y `org.jetbrains.kotlin.plugin.compose` (`2.2.10+`, alineado al KGP requerido por AGP 9).
    - Habilitar `buildFeatures { compose = true }` en `tableta/app/build.gradle.kts`, `compileOptions` Java 17 y mantener `minSdk = 24`, `targetSdk = 36`, `compileSdk = 36`.
    - Añadir dependencias vía `libs.versions.toml`:
      - Compose BOM (`androidx.compose:compose-bom`), `ui`, `ui-graphics`, `foundation`, `activity-compose`, `lifecycle-viewmodel-compose`, `lifecycle-runtime-compose`.
      - Backdrop blur real Android 13/14: `dev.chrisbanes.haze:haze` + `dev.chrisbanes.haze:haze-blur` (para efecto `AppleGlass` con `26dp` blur real).
      - Entrada y baja latencia (listas para Fase 3): `androidx.input:input-motionprediction`, `androidx.graphics:graphics-core`, `androidx.ink:ink-authoring:1.0.0`, `androidx.ink:ink-brush:1.0.0`, `androidx.ink:ink-strokes:1.0.0`, `androidx.ink:ink-rendering:1.0.0`.
      - Coroutines: `org.jetbrains.kotlinx:kotlinx-coroutines-android`.
    - Configurar tema base sin ActionBar del sistema (`Theme.DeviceDefault.Light.NoActionBar` + `enableEdgeToEdge()` con barras de sistema adaptadas a Papel Cálido / Noche Mate) en `AndroidManifest.xml`.
    - Conservar compilando sin cambios destructivos: `Envio.java`, `Drive.java`, `Portapapeles.java`, `ServicioPortapapeles.java`, `EnviarPortapapelesActivity.java`, `CompartirActivity.java`.
  - **Verificación:** `gradle assembleDebug` compila mezclando `.java` existentes + `.kt` nuevos; las clases `Envio` y `Drive` son invocables desde Kotlin.

- [x] **F1.3 — Sistema de Diseño «Papel Calmo» 1:1 (`tema/`)**
  - **Archivos a crear:**
    - `tableta/app/src/main/java/com/conexion/apuntes/ui/tema/PaletaPapelCalmo.kt`
    - `tableta/app/src/main/java/com/conexion/apuntes/ui/tema/AppleGlass.kt`
    - `tableta/app/src/main/java/com/conexion/apuntes/ui/tema/IconosPapelCalmo.kt`
  - **Qué implementar exactamente (fidelidad 1:1 a `diseno/ESPECIFICACION_DISENO.md`):**
    - `data class ColoresPapelCalmo(...)` con los 18 tokens exactos (`desk`, `paper`, `paperAlt`, `grid`, `margin`, `ink`, `muted`, `sidebar`, `card`, `rowHover`, `border`, `accent`, `accentSoft`, `glassBg`, `glassBorder`, `glassHighlight`, `rulerFill`, `rulerStroke`) + paletas `PapelCalidoLight` y `NocheMateDark` + `CompositionLocalProvider(LocalPapelCalmo)`.
    - `Modifier.appleGlass(hazeState, shape)`: aplica `hazeEffect` (`blurRadius = 26.dp`, tinte `glassBg`), borde `1.dp` (`glassBorder`), línea especular interior superior `1.dp` (`glassHighlight` vía `drawWithContent`) y sombra ambiental difusa (`spotColor` exacto, nunca elevación dura de Material).
    - `IconosPapelCalmo`: todos los vectores `ImageVector` (`back`, `pen`, `highlighter`, `eraser`, `lasso`, `ruler`, `setsquare`, `compass`, `shapes`, `vspace`, `plus`, `undo`, `redo`, `layers`, `pin`, `swap`, `chevDown`, `close`, `check`, `search`, `pc`, `cloud`, `sync`) con `strokeLineWidth = 1.75f`, `StrokeCap.Round`, `StrokeJoin.Round`.
    - Curvas de animación compartidas: `AppleSpringEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)` y wrappers `bloomIn` (`200ms`) / `menuIn` (`170ms`).
  - **Verificación:** Compila y renderiza vista de prueba en la Honor Pad 9 mostrando blur real sobre una cuadrícula en Día y Noche.

- [x] **F1.4 — Pantalla 3: «Transferencia, Destinos y Portapapeles» (UI 1:1 + Lógica real)**
  - **Archivos a crear/modificar:**
    - `tableta/app/src/main/java/com/conexion/apuntes/ui/sync/TransferenciaViewModel.kt`
    - `tableta/app/src/main/java/com/conexion/apuntes/ui/sync/PantallaTransferencia.kt`
    - `tableta/app/src/main/java/com/conexion/apuntes/Envio.java` y `Drive.java` (hacer `public` los métodos estáticos necesarios para acceder desde subpaquete `ui.sync` si hoy son package-private!).
  - **Qué implementar:**
    - Cabecera (`sidebar`, borde inferior `1dp`, botón `<`, título + subtítulo, píldora `Sincronizar ahora` color `accent`).
    - Rejilla responsiva: 2 columnas en `width >= 720dp` (horizontal 12.1"), 1 columna en vertical.
    - Columna izquierda: tarjeta `DESTINOS ACTIVOS (.XOPP + PDF)` (`card`, `16dp` radius) con filas `paperAlt` (`12dp` radius) para `PC principal`, `PC secundaria` y `Google Drive (directo · PATCH)` con sus badges exactos (`Conectada`, `En cola`, `Activo`). Al tocar cada fila se abre una hoja modal estilo Papel Calmo para editar IP/puerto, `Clave de las PC`, probar conexión (`Envio.comprobar`), pegar JSON OAuth (`Drive.guardarCliente`) y `Conectar / Desconectar con Google` (`Drive.Espera`).
    - Columna derecha: tarjeta `PORTAPAPELES COMPARTIDO` (toggle activar/desactivar `ServicioPortapapeles`, permiso `POST_NOTIFICATIONS`, vista del último texto recibido, botones `Pegar en nota abierta` y `Enviar lo copiado`) + tarjeta `Honor Choice Pencil` (acceso a Pantalla de Diagnóstico y selector de tema Papel Cálido / Noche Mate / Sistema) + banner de último fallo registrado (`UncaughtExceptionHandler`) solo si existe un crash guardado.
  - **Verificación:** Probar en la Honor Pad 9: probar conexión a PC principal, comprobar estado de Drive, activar/desactivar portapapeles compartido y verificar el cambio Día/Noche.

- [x] **F1.5 — Pantalla 2: «Biblioteca Apuntes» (UI 1:1)**
  - **Archivos a crear:**
    - `tableta/app/src/main/java/com/conexion/apuntes/ui/biblioteca/BibliotecaViewModel.kt`
    - `tableta/app/src/main/java/com/conexion/apuntes/ui/biblioteca/PantallaBiblioteca.kt`
  - **Qué implementar exactamente según `diseno/ESPECIFICACION_DISENO.md`:**
    - Horizontal: `Row` con sidebar fija `208.dp` (`sidebar`, borde derecho `1dp`) + área principal (`desk`). Vertical: drawer deslizable o fila de chips de materias.
    - Sidebar: cabecera `Apuntes` + punto verde `#2E9E6B`, sección `MATERIAS` cargada de `Envio.materias(context)` con sus colores y contadores (activo en `accentSoft`/`accent`), tarjeta inferior fija `PC + Drive · Online / Portapapeles activo` que abre Pantalla 3.
    - Área principal: cabecera con título de materia activa + buscador redondeado (`12dp`) + botón `+ Nuevo` (`accent`); `LazyVerticalGrid` (`3` columnas en horizontal, `2` en vertical, `14dp` gap) de tarjetas `16dp` radius con cabecera `3:2` para miniatura, píldora de formato en `(top=8dp, start=8dp)`, título, punto de materia + páginas, badge de estado y fecha.
  - **Verificación:** Captura de pantalla de la Honor Pad 9 comparada lado a lado con `diseno/maqueta_papel_calmo.html` (pestaña Biblioteca) en Horizontal, Vertical, Día y Noche.

- [x] **F1.6 — Navegación Unificada + Pantalla de Diagnóstico del Lápiz (lista para Fase 3)**
  - **Archivos a crear/modificar:**
    - `tableta/app/src/main/java/com/conexion/apuntes/ui/navegacion/AppApuntes.kt`
    - `tableta/app/src/main/java/com/conexion/apuntes/ui/diagnostico/PantallaDiagnosticoLapiz.kt`
    - `tableta/app/src/main/java/com/conexion/apuntes/MainActivity.kt` (reemplazando `MainActivity.java`)
  - **Qué implementar:**
    - Router liviano de estado (`Biblioteca` ↔ `Editor(docId)` ↔ `Transferencia` ↔ `DiagnosticoLapiz`) conservando `anotarCaidas()` (`UncaughtExceptionHandler`) y reintento automático de cola en `onResume()`.
    - `PantallaDiagnosticoLapiz`: área táctil Android `View` envuelta en `AndroidView` que registra en vivo y permite copiar al portapapeles: `toolType`, `actionMasked`, `pressure` (actual / min / max), `AXIS_TILT`, `AXIS_ORIENTATION`, `buttonState` (`BUTTON_STYLUS_PRIMARY/SECONDARY`), `historySize` (frecuencia efectiva en Hz) y cualquier `KeyEvent` (`onKeyDown`/`onKeyUp` del Activity) que dispare el botón o doble clic del Honor Choice Pencil.
  - **Verificación:** Navegar entre las 3 pantallas + abrir Diagnóstico y verificar con el dedo que loguea eventos y permite copiar el reporte.

- [x] **F1.7 — Regresión completa de `CompartirActivity` y `ServicioPortapapeles`**
  - **Archivos a revisar:** `tableta/app/src/main/AndroidManifest.xml`, `tableta/app/src/main/java/com/conexion/apuntes/CompartirActivity.java`, `tableta/app/src/main/java/com/conexion/apuntes/ServicioPortapapeles.java`
  - **Qué verificar:**
    - Compartir un PDF desde Google Drive / Notas de Honor hacia `Apuntes` sigue encolando y entregando a PC1 y Drive.
    - Copiar texto en Windows llega a la tableta vía `ServicioPortapapeles`, y tocar `Enviar lo copiado` en la notificación llega a Windows.
    - La app conserva el mismo `applicationId = "com.conexion.apuntes"` para actualizar sobre la instalada sin perder preferencias ni tokens OAuth de Drive.

### Modificaciones Adicionales del Usuario (Fase 1)
> *(Vacío por ahora — el agente registrará aquí cualquier cambio adicional como `[ ] F1.A1`, `[ ] F1.A2`, etc.)*

### Puerta de Salida — Gate Fase 1 (100% Obligatorio)
- [x] `G1.1` `gradle assembleDebug` y `gradle assembleRelease` terminan con código `0`.
- [x] `G1.2` Verificación visual 1:1 en la Honor Pad 9 (Día/Noche, Horizontal/Vertical) contra `diseno/maqueta_papel_calmo.html`.
- [x] `G1.3` Regresión verificada en dispositivo: envío por `CompartirActivity`, subida a PC/Drive y portapapeles bidireccional intactos.
- [x] 🔒 **CIERRE OFICIAL FASE 1 APROBADO POR EL USUARIO** (`2026-12-24`) *(Fase 1 → `✅ COMPLETADA (100%)`, Fase 2 → `🟡 EN PROGRESO`).*

---

## Fase 2 — Modelo `.xopp` v4, Catálogo Local y Sincronización Sin Duplicados

- **Estado:** `✅ COMPLETADA (100%)`
- **Objetivo:** Implementar el modelo de datos 1:1 con Xournal++ 1.3.8, lectura/escritura real de `.xopp`, persistencia local con búsqueda y acceso al archivo de la PC, `CompartirActivity` doble modo, y actualización sin duplicados (`doc_id`) tanto en Windows (`conexion/*.py`) como en Google Drive (`PATCH`).
- **Completable sin el lápiz:** Sí, 100%.

### Tareas Base (Fase 2)

- [x] **F2.1 — Modelo de Documento 1:1 (`fileversion="4"`) y Journal Incremental**
  - **Archivos a crear:**
    - `tableta/app/src/main/java/com/conexion/apuntes/documento/ModeloDocumento.kt`
    - `tableta/app/src/main/java/com/conexion/apuntes/documento/JournalAutoguardado.kt`
  - **Qué implementar:**
    - Estructura exacta en coordenadas PostScript (`pt`, `72 pt = 1 in`, presets ISO `A1`, `A2`, `A3`, `A4` por defecto `595.27559 × 841.88976`, `A5`, `Carta`, `Legal` y tamaño personalizado en `mm`/`cm`/`pt` con orientación Vertical/Horizontal):
      - `Documento(docId: String, titulo: String, materiaCorta: String, paginas: MutableList<Pagina>, pdfAdjunto: String?, modificadoUtc: Long)`
      - `Pagina(width: Float, height: Float, fondo: FondoPagina, capas: MutableList<Capa>)`
      - `FondoPagina`: sealed class `Solido(colorArgb, estilo, config)`, `Pdf(domain="attach", filename, pageNo: Int)`, `Imagen(domain, filename)`
      - `Capa(nombre: String?, visible: Boolean, elementos: MutableList<ElementoPagina>)`
      - `ElementoPagina`: sealed class `Trazo(tool, colorArgb, anchoBase, presiones: FloatArray?, puntos: FloatArray, estiloLinea, capStyle, rellenoAlpha, audioFn, audioTs)`, `Imagen(left, top, right, bottom, pngBytes)`, `Texto(x, y, font, size, colorArgb, contenido)`, `TexImage(left, top, right, bottom, latexText, previewBytes)`.
    - Almacenamiento por cuaderno en `files/cuadernos/<doc_id>/`: `doc.xopp`, `doc.xopp.bg.pdf` (si anota PDF), `preview.png` y `journal.bin` (append-only rápido para guardar cada acción en `< 2ms` sin recomprimir el GZIP en cada trazo).
  - **Verificación:** Tests unitarios JVM creando documentos con múltiples páginas, capas, trazos con presión e imágenes y recuperándolos tras reinicio simulado desde `journal.bin`.

- [x] **F2.2 — Codec `.xopp` v4 (Lectura y Escritura 100% compatible con Xournal++ 1.3.8)**
  - **Archivos a crear:**
    - `tableta/app/src/main/java/com/conexion/apuntes/documento/CodecXopp.kt`
    - `tableta/app/src/test/java/com/conexion/apuntes/documento/CodecXoppTest.kt`
  - **Qué implementar:**
    - Lectura streaming con `GZIPInputStream` + `XmlPullParser` (bajo consumo de memoria incluso en cuadernos de 10,000+ trazos y 20+ imágenes Base64).
    - Escritura con `GZIPOutputStream` + `XmlSerializer`:
      - `<xournal creator="Apuntes-Android (xopp v4)" fileversion="4">`
      - `<title>...</title>` y `<preview>BASE64_PNG</preview>`
      - `<stroke tool="pen|highlighter|eraser" color="#rrggbbaa" width="base w1 w2 ..." capStyle="round" [style="dash|dot|dashdot"] [fill="0..255"]>x1 y1 x2 y2 ...</stroke>` (soportar tanto `width` escalar único como lista de `N` valores donde el primero es ancho base y los `N-1` siguientes son anchos por segmento; preservar colores con nombre histórico tipo `"black"`/`"blue"` al leer).
      - `<background type="pdf" domain="attach" filename="<nombre>.xopp.bg.pdf" pageno="N"/>` (en página 1 lleva `domain` y `filename`; en páginas siguientes puede omitirlos o repetirlos según convención de Xournal++ 1.3.8).
      - `<image left top right bottom>BASE64</image>`, `<text font size x y color>...</text>`, `<teximage text left top right bottom>BASE64</teximage>`.
  - **Verificación:** (1) Test unitario de ida y vuelta (*round-trip*) usando un `.xopp` real del usuario (como `2026-12-09-Nota-17-04.xopp`: 8 páginas, 6,713 trazos, 17 imágenes). (2) Abrir en `C:\Program Files\Xournal++\bin\xournalpp.exe` un `.xopp` generado por `CodecXopp` (con trazos, imagen y PDF `domain="attach"`) y comprobar que abre sin avisos ni enlaces rotos.

- [x] **F2.3 — Catálogo Local SQLite + FTS5 y Explorador Remoto de PC en Biblioteca**
  - **Archivos a crear/modificar:**
    - `tableta/app/src/main/java/com/conexion/apuntes/datos/BaseDatosApuntes.kt`
    - `tableta/app/src/main/java/com/conexion/apuntes/datos/RepositorioApuntes.kt`
    - `tableta/app/src/main/java/com/conexion/apuntes/ui/biblioteca/BibliotecaViewModel.kt`
    - `tableta/app/src/main/java/com/conexion/apuntes/ui/biblioteca/PantallaBiblioteca.kt`
  - **Qué implementar:**
    - `SQLiteOpenHelper` con WAL + tabla `cuadernos (doc_id TEXT PK, titulo, materia_corta, materia_nombre, fecha_iso, paginas, formato, tiene_pdf_fondo, modificado_ms, hash_local, estado_sync, drive_xopp_id, drive_pdf_id, drive_bg_id, etiquetas, ruta_preview)` + tabla virtual `FTS5` (`unicode61 remove_diacritics 2`, idéntica a `almacen.py` de Windows para búsquedas sin acentos ni tildes).
    - Operaciones completas en Biblioteca: crear cuaderno nuevo (elegir materia, título, tamaño de hoja `A1`/`A2`/`A3`/`A4`/`A5`/`Carta`/`Legal`/personalizado + Vertical/Horizontal, plantilla inicial o importar PDF), renombrar, cambiar materia, eliminar, filtrar por materia y buscar en tiempo real.
    - Integración remota por Wi-Fi: consultar `GET /api/buscar` a la PC configurada para mostrar apuntes archivados solo en PC (`Solo en PC` / `En PC (Wi-Fi)`), y al tocarlos descargar vía `GET /archivo/<id>` para leer o importar a cuaderno anotable.
  - **Verificación:** Crear cuadernos, buscarlos por prefijo sin tildes, cambiar materia y listar/descargar un apunte real servido por `conexion/servidor.py`.

- [x] **F2.4 — `CompartirActivity` Doble Flujo (Importar para Anotar vs Enviar Directo)**
  - **Archivos a modificar/crear:**
    - `tableta/app/src/main/java/com/conexion/apuntes/CompartirActivity.java` (migrar a `CompartirActivity.kt` en Compose estilo Papel Calmo, conservando el `<intent-filter>` exacto de `ACTION_SEND` / `ACTION_SEND_MULTIPLE` en `AndroidManifest.xml`).
  - **Qué implementar:**
    - Al recibir PDF(s) o imagen(es) desde Drive/WhatsApp/Classroom/Cámara: mostrar hoja flotante **Papel Calmo** con selector de materia + 2 botones claros:
      1. **«Importar para anotar»**: copia el PDF a `files/cuadernos/<doc_id>/doc.xopp.bg.pdf`, crea el `.xopp` con tantas páginas como tenga el PDF (`PdfRenderer.pageCount`), lo registra en `BaseDatosApuntes` y abre directo el Editor (si es imagen, crea cuaderno con la imagen incrustada).
      2. **«Enviar directo a PC / Drive»**: comportamiento original encolando directo en `Envio`.
  - **Verificación:** Compartir un PDF de prueba desde Drive/archivos en la Honor Pad 9 y verificar ambos flujos.

- [x] **F2.5 — Evolución de `Envio.java` (Lotes por `doc_id`) y `Drive.java` (`PATCH` sin duplicados)**
  - **Archivos a modificar:**
    - `tableta/app/src/main/java/com/conexion/apuntes/Envio.java`
    - `tableta/app/src/main/java/com/conexion/apuntes/Drive.java`
  - **Qué agregar/modificar:**
    - En `Envio.java`: nuevo método `encolarCuaderno(Context, docId, nombreBase, materiaCorta, modificadoIso, archivoXopp, archivoPdf, archivoBgPdf)` que guarda en la ficha JSON `doc_id`, `rol` (`xopp` | `pdf` | `bgpdf`) y `modificado`. En `subirAPc(...)`, enviar cabeceras adicionales `X-Doc-Id`, `X-Rol`, `X-Modificado`.
    - En `Drive.java`:
      - Nuevo método `subirOActualizar(Context, File, nombre, materiaCorta, docId, rol, driveFileIdExistente) -> String (nuevo o mismo fileId)`.
      - Si `driveFileIdExistente` existe y sigue vivo en Drive → usar `PATCH https://www.googleapis.com/upload/drive/v3/files/{fileId}?uploadType=multipart&addParents=...&removeParents=...` (actualiza contenido, nombre y carpeta de materia **sin crear duplicados**!).
      - Si no existe (o devuelve `404`), hacer `POST` incluyendo `appProperties: { "doc_id": docId, "rol": rol }` y guardar el `fileId` devuelto en `BaseDatosApuntes`.
      - Para que Windows también reconozca el `doc_id` al recoger desde la carpeta sincronizada `Apuntes-tableta/` de Drive (donde el sistema de archivos local no ve `appProperties`), usar convención limpia determinista o archivo manifiesto oculto/ligero `.meta.json` junto al lote (o etiqueta `[id]` removida al archivar por `ingesta.py`). *Recomendación técnica:* escribir un micro-manifiesto `<nombre>.conexion.json` (`{"doc_id": "...", "rol": "...", "titulo": "...", "modificado": "..."}`) que `ingesta.py` consume y limpia automáticamente al archivar (así el nombre visible en Drive queda limpio y bonito sin códigos raros!).
  - **Verificación:** Subir el mismo cuaderno 2 veces seguidas a Google Drive y comprobar en Drive que solo existe 1 `.xopp` y 1 `.pdf` con historial de versiones actualizado.

- [x] **F2.6 — Evolución del Backend Windows (`conexion/`) para `.xopp` + Actualización por `doc_id`**
  - **Archivos a modificar:**
    - `conexion/almacen.py`
    - `conexion/servidor.py`
    - `conexion/ingesta.py`
    - `conexion/miniaturas.py`
    - `conexion/escritorio.py`
  - **Qué modificar exactamente:**
    - `conexion/almacen.py`: migración segura `ALTER TABLE notas ADD COLUMN doc_id TEXT DEFAULT ''`, `rol TEXT DEFAULT ''`, `ruta_xopp TEXT DEFAULT ''`, `modificado_en TEXT DEFAULT ''` (sin romper bases `indice.sqlite3` existentes!) + índice `idx_notas_doc_id` + métodos `por_doc_id(doc_id)`.
    - `conexion/servidor.py`: en `_subir()` leer `X-Doc-Id`, `X-Rol`, `X-Modificado` y escribir el micro-manifiesto `.conexion.json` junto al archivo en `Entrada/<materia>/` antes de renombrar `.part` → final; añadir endpoint `GET /api/notas/sync` que devuelve `[{doc_id, ruta, ruta_xopp, huella_xopp, mtime_xopp, titulo, materia}]`.
    - `conexion/ingesta.py`: añadir `"xopp": {".xopp"}` a `TIPOS`, ignorar `.conexion.json` como nota suelta pero leerlo si acompaña a un archivo; si `doc_id` ya existe en `almacen`, **reemplazar el archivo anterior en su carpeta** (moviendo de carpeta de materia si cambió la materia!) en lugar de crear `Nombre-2.pdf` ni mandar a `_Duplicados`; mantener emparejado el `.xopp.bg.pdf` al lado del `.xopp`.
    - `conexion/miniaturas.py`: en `generar()` / `se_puede()`, si `origen.suffix.lower() == ".xopp"`, abrir con `gzip` + `xml.etree.ElementTree`, decodificar `<preview>` Base64 y escribir el PNG directo a caché (y si no tiene `<preview>`, usar el `.pdf` hermano). **Cero dependencias externas, 100% stdlib Python.**
    - `conexion/escritorio.py`: cuando una fila tiene `ruta_xopp`, mostrar un solo apunte en el explorador con miniatura, botón principal *Abrir* (PDF) y botón secundario *Editar en Xournal++* (abre `ruta_xopp` con `os.startfile`).
  - **Verificación:** Ejecutar pruebas Python contra una carpeta temporal verificando ingesta, reemplazo sin duplicados, cambio de materia, extracción de `<preview>` de `.xopp` y arranque de `python -m conexion app`.

- [x] **F2.7 — Prueba de Integración E2E (Tableta ↔ PC ↔ Drive ↔ Xournal++ 1.3.8)**
  - **Qué probar:** Crear cuaderno desde la tableta (con `.xopp` de prueba + `.pdf`), sincronizar a PC y Drive, modificar título/contenido y re-sincronizar 2 veces; verificar 0 duplicados en `Clases/`, 0 duplicados en Drive, miniatura visible en `escritorio.py` y apertura limpia en `xournalpp.exe`.

### Modificaciones Adicionales del Usuario (Fase 2)
> *(Vacío por ahora — el agente registrará aquí cualquier cambio adicional como `[ ] F2.A1`, etc.)*

### Puerta de Salida — Gate Fase 2 (100% Obligatorio)
- [x] `G2.1` Interoperabilidad `.xopp` 100% verificada en ambos sentidos con Xournal++ 1.3.8 de Windows (incluyendo PDF `domain="attach"`).
- [x] `G2.2` Re-enviar el mismo cuaderno 3 veces deja exactamente 1 `.xopp` + 1 `.pdf` actualizados en PC y Drive (0 duplicados).
- [x] `G2.3` `escritorio.py` previsualiza `.xopp` instantáneamente y abre tanto el PDF como Xournal++ sin errores.
- [x] 🔒 **CIERRE OFICIAL FASE 2 APROBADO POR EL USUARIO** (`2026-12-25`) *(Fase 2 → `✅ COMPLETADA (100%)`, Fase 3 → `🟡 EN PROGRESO`).*

---

## Fase 3 — Calibración Choice Pencil + Motor 120 Hz + Editor MVP «Papel Calmo» (1:1)

- **Estado:** `✅ COMPLETADA (100%)` *(Cerrada oficialmente por el usuario el `2026-12-31`: `9/9` tareas base + `9/9` modif. usuario `F3.A1`–`F3.A9` + Gate `G3.1`–`G3.4` aprobados)*
- **Objetivo:** Calibrar el Honor Choice Pencil en hardware real, construir el motor de lienzo de 120 Hz (baja latencia + teselas vectoriales + índice espacial) y entregar un **Editor MVP 100% usable en clase** idéntico 1:1 a `diseno/maqueta_papel_calmo.html`.

### Tareas Base (Fase 3)

- [x] **F3.1 — Calibración Empírica del Honor Choice Pencil en Honor Pad 9**
  - **Archivos a actualizar:** `tableta/app/src/main/java/com/conexion/apuntes/motor/PerfilHonorChoicePencil.kt` (nuevo), `PLAN_CLON_XOURNAL.md` (anotar hallazgos reales).
  - **Qué hacer:**
    - Usar `PantallaDiagnosticoLapiz` en la Honor Pad 9 con el Honor Choice Pencil emparejado por Bluetooth/HPP 3.1.
    - Medir y fijar constantes en `PerfilHonorChoicePencil.kt`: rango real de `getPressure()`, curva de respuesta (gamma/suavizado para que 0.85 pt se sienta natural), valores de `AXIS_TILT` / `AXIS_ORIENTATION`, tasa real de eventos históricos (`Hz`), y evento real emitido por clic/doble clic del botón físico (mapear a alternar Borrador o invocar barra flotante; si MagicOS bloquea el doble clic estándar, documentar/evaluar Honor Pen Kit).
  - **Verificación:** Reporte real de hardware guardado y curva de presión validada al gusto del usuario.

- [x] **F3.2 — Motor de Lienzo 120 Hz (`VistaLienzo`, `CacheTeselas`, `IndiceEspacial`)**
  - **Archivos a crear:**
    - `tableta/app/src/main/java/com/conexion/apuntes/motor/VistaLienzo.kt`
    - `tableta/app/src/main/java/com/conexion/apuntes/motor/CacheTeselas.kt`
    - `tableta/app/src/main/java/com/conexion/apuntes/motor/IndiceEspacial.kt`
    - `tableta/app/src/main/java/com/conexion/apuntes/motor/MotorTrazo.kt`
  - **Cómo implementarlo (ingeniería crítica para 2,000+ trazos/página a zoom 6x y 120 Hz):**
    - **Capa 1 (Fondo + Tinta Seca por Teselas):** `CacheTeselas` divide cada página visible en teselas de `512×512 px` cacheadas en un `LruCache` por `(paginaId, nivelZoomDiscreto, tileX, tileY)`. Cuando se añade o borra un trazo, solo se invalidan las teselas intersectadas por el `boundingBox` del trazo (renderizado en hilo de fondo con `Canvas` de software/hardware). Así a zoom `6x` cada trazo `0.85 pt` se ve vectorialmente perfecto y nunca se agota la RAM.
    - **Capa 2 (Tinta Húmeda de Baja Latencia):** `GLFrontBufferedRenderer` (de `androidx.graphics:graphics-core`) o `InProgressStrokesView` (`androidx.ink`) + `MotionPredictor` (`androidx.input:input-motionprediction`) leyendo TODOS los puntos históricos (`0 until event.historySize`) en `ACTION_MOVE`. Al levantar el lápiz (`ACTION_UP`), se consolida el trazo en `ModeloDocumento`, se registra en `IndiceEspacial` y `JournalAutoguardado`, y se promueve a las teselas secas.
    - **Índice Espacial (`IndiceEspacial`):** Grilla uniforme de celdas de `32×32 pt` por página mapeando celda → lista de IDs de trazos/elementos. Las consultas de borrado y selección solo evalúan trazos en las celdas tocadas (`O(1)` promedio).
    - **Trazo con presión variable:** Polígonos/cápsulas suavizadas (interpolación Catmull-Rom) que reflejan el ancho variable de cada punto, y al guardar escriben los anchos exactos en el atributo `width` de `.xopp`.
  - **Verificación:** Benchmark en la Honor Pad 9 cargando `2026-12-09-Nota-17-04.xopp` (6,713 trazos, 17 imágenes): paneo/zoom a `6x` y escritura fluida manteniendo `>= 100–120 fps`.

- [x] **F3.3 — Gestor de Entrada Stylus, Rechazo de Palma y Gestos Táctiles**
  - **Archivos a crear:** `tableta/app/src/main/java/com/conexion/apuntes/motor/GestorEntradaStylus.kt`
  - **Qué implementar:**
    - Filtrado estricto: `TOOL_TYPE_STYLUS` (y `TOOL_TYPE_ERASER`) ejecutan herramientas de dibujo/edición; `TOOL_TYPE_FINGER` controla exclusivamente paneo, pellizco continuo de zoom con 2 dedos (`0.15x` para hojas grandes `A1`/`A2` hasta `10x`, centrado en el punto medio de los dedos, con inercia física `OverScroller`) y gestos rápidos (`tap` 2 dedos = `Undo`, `tap` 3 dedos = `Redo`). Toggle opcional `touchDrawing` desactivado por defecto.
    - Máquina de estados del gesto **«Punta quieta»** (`IDLE` → `TENTATIVE_STROKE` → a `130ms` con `dist < 8dp`: `HOLD_HALO` → a `460ms` con `dist < 8dp`: `SUMMON_TOOLBAR` descartando el trazo tentativo del front-buffer sin manchar la hoja). Distingue automáticamente toques rápidos `< 250ms` (dejan punto/tilde) y recorrido `>= 30dp` antes de detenerse (reservado para reconocedor de formas en Fase 4).
  - **Verificación:** Probar en la Honor Pad 9 apoyando toda la palma mientras se escribe, poniendo tildes/puntos rápidos e invocando la barra manteniendo la punta quieta.

- [x] **F3.4 — Interfaz del Editor «Papel Calmo» 1:1 (Isla Apple + Cápsula Der + Barra Desplegable)**
  - **Archivos a crear:**
    - `tableta/app/src/main/java/com/conexion/apuntes/ui/editor/PantallaEditor.kt`
    - `tableta/app/src/main/java/com/conexion/apuntes/ui/editor/IslaDocumentosApple.kt`
    - `tableta/app/src/main/java/com/conexion/apuntes/ui/editor/BarraFlotanteApple.kt`
    - `tableta/app/src/main/java/com/conexion/apuntes/ui/editor/HaloPuntaQuieta.kt`
    - `tableta/app/src/main/java/com/conexion/apuntes/ui/editor/EditorViewModel.kt`
  - **Qué implementar (1:1 contra `diseno/ESPECIFICACION_DISENO.md` secciones 2.1–2.4):**
    - `IslaDocumentosApple`: cápsula monocroma `40dp` (`<` | `● Título ⌄` | `⇄`), menú translúcido `285dp` (`radius 20dp`) con miniaturas `36×28dp` reales de los documentos abiertos, `✓` en activo, `×` para cerrar y `+ Abrir otro documento`.
    - Cápsula derecha `40dp` (`Undo`, `Redo`, `Capas`, punto verde `Sync` con popover `224dp`).
    - Micro-píldora inferior `36dp` (`[icono ●]` sin texto) cuando la barra está colapsada.
    - `BarraFlotanteApple`: cápsula `48dp` con los 8 botones + 4 colores rápidos + `📌` Pin (alternando Desplegable en punta ↔ Fija arriba a `top=62dp`), con animación `bloomIn` y popovers `20dp` exactos (`Bolígrafo`, `Borrador`, `Reglas`, `Formas`, `Insertar`).
    - `HaloPuntaQuieta`: Canvas Compose `44×44dp` animado sobre el punto exacto del stylus.
  - **Verificación:** Captura en la Honor Pad 9 comparada pixel a pixel contra `diseno/maqueta_papel_calmo.html`.

- [x] **F3.5 — Herramientas MVP: Bolígrafo, Resaltador, Borrador (3 modos) y Undo/Redo**
  - **Archivos a crear:**
    - `tableta/app/src/main/java/com/conexion/apuntes/motor/MotorBorrador.kt`
    - `tableta/app/src/main/java/com/conexion/apuntes/documento/HistorialComandos.kt`
  - **Qué implementar:**
    - **Bolígrafo:** 5 grosores exactos (`0.42`, `0.85`, `1.41`, `2.26`, `5.67 pt`), 4 estilos (`plain`, `dash`, `dashdot`, `dot` vía `DashPathEffect`), relleno opcional (`fillAlpha`), presión activable y paleta completa `xournal.gpl` + `xournalpp.gpl` + selector libre.
    - **Resaltador:** 5 grosores amplios con `BlendMode.Multiply` (modo Día) / composición traslúcida controlada (modo Noche) para nunca tapar el texto negro ni el PDF.
    - **Borrador (3 modos exactos de Xournal++):**
      1. `deleteStroke`: consulta `IndiceEspacial` y elimina el trazo completo intersectado.
      2. `standard`: divide el polilínea en los segmentos intersectados por el círculo del borrador y conserva las dos mitades restantes como trazos válidos en `.xopp`.
      3. `whiteout`: trazo opaco con `tool="eraser"` del color del papel.
    - `HistorialComandos`: pila `Undo`/`Redo` de 100+ pasos (añadir trazo, borrar/dividir trazo, mover/añadir imagen, añadir/borrar página).
  - **Verificación:** Probar los 3 modos de borrador, deshacer/rehacer y guardar en `.xopp` comprobando que los trazos divididos por `standard` abren limpios en Xournal++ 1.3.8.

- [x] **F3.6 — Plantillas Vectoriales, Páginas e Imágenes Básicas**
  - **Archivos a crear:** `tableta/app/src/main/java/com/conexion/apuntes/motor/RenderizadorFondo.kt`
  - **Qué implementar:**
    - Renderizado vectorial nítido a cualquier zoom de `plain`, `ruled`, `lined` (margen izquierdo y derecho `m1=-72`), `graph`, `dotted`, + selector de color de papel y tamaño por página (`A1`, `A2`, `A3`, `A4`, `A5`, `Carta`, `Legal`, personalizado en `mm`/`cm` + Vertical/Horizontal).
    - Gestión de páginas: nueva antes/después/al final, duplicar, borrar, auto-añadir página al escribir/llegar al final (`emptyLastPageAppend`).
    - Insertar imágenes desde galería/cámara (`PickVisualMedia`), redimensionar y mover sobre la hoja, guardar como `<image>` PNG Base64.
  - **Verificación:** Crear un cuaderno multipágina con diferentes plantillas e imágenes y comprobar su renderizado a zoom `6x`.

- [x] **F3.7 — Anotación de PDFs y Exportador PDF Vectorial (`ExportadorPdf.kt`)**
  - **Archivos a crear/modificar:**
    - `tableta/app/src/main/java/com/conexion/apuntes/documento/ExportadorPdf.kt`
    - `tableta/app/build.gradle.kts` (añadir `com.tom-roush:pdfbox-android:2.0.27.0` e inicializar `PDFBoxResourceLoader.init(context)`).
  - **Cómo implementarlo (conservando vectores reales):**
    - Visualización en el lienzo: `android.graphics.pdf.PdfRenderer` renderizando teselas al zoom actual (nítido al hacer zoom en diapositivas o ecuaciones).
    - Exportación de cuaderno **sin PDF base**: `android.graphics.pdf.PdfDocument` dibujando plantillas de fondo, trazos vectoriales, imágenes y texto directamente en coordenadas `pt`.
    - Exportación de **PDF anotado** (con `doc.xopp.bg.pdf`): cargar el PDF original con `PDDocument.load(...)`, insertar páginas en blanco si el usuario intercaló hojas, y para cada página anotada abrir `PDPageContentStream(doc, page, AppendMode.APPEND, true, true)` dibujando los trazos vectoriales con conversión de eje Y (`yPdf = pageHeight - yXopp`), `PDExtendedGraphicsState` para opacidad del resaltador y `PDImageXObject` para imágenes. **Así el PDF exportado conserva texto buscable/seleccionable 100% vectorial y pesa poco.**
  - **Verificación:** Exportar un cuaderno normal y un PDF anotado; abrir ambos en Chrome/Edge y en `escritorio.py` haciendo zoom al `400%` para confirmar nitidez vectorial y texto seleccionable.

- [x] **F3.8 — Autoguardado Incremental y Sincronización 1-Toque desde el Editor**
  - **Archivos a modificar:** `EditorViewModel.kt`, `JournalAutoguardado.kt`, `Envio.java` *(+ `RenderizadorPreview.kt`, `ModeloDocumento.kt`, `BaseDatosApuntes.kt`, `RepositorioApuntes.kt`, `PantallaEditor.kt`, `IslaDocumentosApple.kt`, `AppApuntes.kt`)*
  - **Qué implementar:** Debounce de escritura del `journal.bin` tras cada trazo (`< 2ms`), compilación en segundo plano de `doc.xopp` + `preview.png` al pausar/salir o pulsar `Actualizar`, y disparo automático del lote dual (`.xopp` + `.pdf` + `.bg.pdf`) hacia PC1, PC2 y Drive.
  - **Verificación:** Escribir, forzar cierre de la app (simular caída) y reabrir comprobando 0 pérdida de trazos; pulsar `Actualizar` y verificar llegada inmediata a Windows y Drive.

- [x] **F3.9 — Prueba Real de Estudio en Honor Pad 9**
  - **Qué probar:** Escribir 15 minutos reales con el Honor Choice Pencil (cuadrícula, zoom `5x`, trazo `0.85 pt`, imágenes, un PDF anotado) y validar apertura y edición posterior en Xournal++ 1.3.8 en Windows.

### Modificaciones Adicionales del Usuario (Fase 3)
- [x] **F3.A1 — Sincronización de Especificación y Maqueta 1:1 para Honor Pad 9 (`1422 × 889 dp`) + Ergonomía Honor Notes**
  - **Archivos a modificar:** `diseno/ESPECIFICACION_DISENO.md`, `diseno/maqueta_papel_calmo.html`, `diseno/maqueta_iconos_papel_calmo.html`
  - **Qué hacer:** Calibrar la escala tipográfica (`11–26 sp`), cápsulas (`46 dp` / `54 dp` / `42 dp`), popovers (`280–330 dp`), sidebar colapsable (`264 dp`), buscador ancho tipo píldora bajo el título, menú `Ordenar`, botón flotante `+` abajo a la derecha con burbuja Apple Glass (`Nuevo cuaderno` / `Importar PDF`), renombrado rápido de títulos en Biblioteca y Editor, atenuado nocturno de miniaturas en *Noche Mate*, centrado `maxWidth = 1160 dp` en Transferencia y documentación del icono oficial **Propuesta A («Papel Calmo · Trazo Vivo»)**.
- [x] **F3.A2 — Nuevo Icono Adaptativo Vectorial de «Apuntes» (Propuesta A — «Papel Calmo · Trazo Vivo»)**
  - **Archivos a crear/modificar:** `tableta/app/src/main/res/drawable/ic_launcher_background.xml`, `ic_launcher_foreground.xml`, `ic_launcher_monochrome.xml`, `mipmap-anydpi-v26/ic_launcher.xml`, `ic_launcher_round.xml`, respaldos `mipmap-*/ic_launcher*.png` (API 24–25) y `tableta/app/src/main/AndroidManifest.xml` (`android:icon` + `android:roundIcon`).
  - **Verificación:** `assembleDebug`, `assembleRelease`, `lintVitalRelease` y verificación visual en el launcher MagicOS de la Honor Pad 9.
- [x] **F3.A3 — Biblioteca y Transferencia calibradas a Honor Pad 9 (`1422 × 889 dp`) + Ergonomía Honor Notes**
  - **Archivos a modificar:** `PaletaPapelCalmo.kt`, `IconosPapelCalmo.kt`, `BibliotecaViewModel.kt`, `PantallaBiblioteca.kt`, `PantallaTransferencia.kt`
  - **Qué hacer:** Aplicar nueva escala tipográfica, sidebar `264 dp` colapsable, cabecera grande (`26 sp` + conteo) con buscador ancho y selector `Ordenar` (*Recientes / Nombre A–Z / Más páginas*), grid adaptativo (`4` cols horizontal / `3` vertical), miniaturas atenuadas en *Noche Mate*, acción rápida de renombrado/opciones en cada tarjeta, botón flotante `+` (`56 dp`) con burbuja Apple Glass (`Nuevo cuaderno` / `Importar PDF`) y contenedor centrado (`1160 dp`) en Transferencia.
- [x] **F3.A4 — Editor calibrado a Honor Pad 9, Renombrado Rápido en Isla y Reajuste al Rotar**
  - **Archivos a modificar:** `PantallaEditor.kt`, `IslaDocumentosApple.kt`, `BarraFlotanteApple.kt`, `EditorViewModel.kt`, `VistaLienzo.kt`, `AppApuntes.kt`
  - **Qué hacer:** Escalar cápsulas (`46 dp`), barra flotante (`54 dp`), micro-píldora (`42 dp`), popovers (`240–330 dp`), paleta espaciada y márgenes de hoja (`72 / 136 dp`); atenuar miniaturas en *Noche Mate*; permitir renombrar el título del cuaderno directamente desde la Isla del Editor (actualizando SQLite, `.xopp` en memoria y Biblioteca); reajustar automáticamente escala/centrado de `VistaLienzo` al rotar Horizontal ↔ Vertical sin desbordar la hoja.
- [x] **F3.A5 — Gestión de Materias en Biblioteca (Añadir con color y Eliminar de forma segura)**
  - **Archivos a crear/modificar:** `diseno/ESPECIFICACION_DISENO.md`, `diseno/maqueta_papel_calmo.html`, `tableta/app/src/main/java/com/conexion/apuntes/datos/GestorMaterias.kt` (nuevo), `Envio.java`, `PaletaPapelCalmo.kt`, `CompartirActivity.kt`, `BibliotecaViewModel.kt`, `PantallaBiblioteca.kt`
  - **Qué hacer:** Permitir añadir nuevas materias con nombre y color elegido (paleta Papel Calmo) desde `+ Nueva materia` en la sidebar (`+ Materia` en vertical) y eliminar materias mediante modo `Editar` en `MATERIAS` o pulsación larga (con confirmación Apple Glass; los cuadernos existentes **nunca se borran**, pasan a `Sin clasificar` y siguen visibles en `Todas`). Persistir materias creadas y eliminadas de forma inmune a reconexiones con PC (`/api/materias`), reflejándolas automáticamente en Biblioteca, Nuevo cuaderno, Mover a materia y `CompartirActivity`.
- [x] **F3.A6 — Editar Materias en Biblioteca (Renombrar + Cambiar color + Eliminar seguro)**
  - **Archivos a modificar:** `diseno/ESPECIFICACION_DISENO.md`, `diseno/maqueta_papel_calmo.html`, `tableta/app/src/main/java/com/conexion/apuntes/datos/GestorMaterias.kt`, `tableta/app/src/main/java/com/conexion/apuntes/ui/tema/PaletaPapelCalmo.kt`, `tableta/app/src/main/java/com/conexion/apuntes/ui/biblioteca/BibliotecaViewModel.kt`, `tableta/app/src/main/java/com/conexion/apuntes/ui/biblioteca/PantallaBiblioteca.kt`, `tableta/app/src/main/java/com/conexion/apuntes/ui/editor/EditorViewModel.kt`, `tableta/app/src/test/java/com/conexion/apuntes/datos/GestorMateriasTest.kt`
  - **Qué hacer:** Permitir **editar** cualquier materia existente (de fábrica o creada por el usuario) para renombrarla y/o cambiar su color de la paleta Papel Calmo:
    - Lógica persistente `GestorMaterias.editarMateria(...)`: validar nombres vacíos/reservados y colisiones; si cambia el nombre ocultar el nombre/código previo en `materias_ocultas` (inmune a `/api/materias` y materias de fábrica), desocultar el nuevo nombre si estuvo oculto y reasignar en SQLite todos los cuadernos locales de esa materia; si solo cambia el color conservar intacto el código corto (`calc`, `arqui`, etc.). Mantener el filtro activo en el nuevo nombre y aplicar el color personalizado también en notas remotas (`notaRemotaAUi`), Editor (Isla de documentos) y `CompartirActivity`.
    - UI Apple Glass (blur real `26dp`): en sidebar `MATERIAS` modo `Editar`, mostrar botones discretos `✎` (editar) y `×` (eliminar rápida) junto a cada materia (excepto `Todas`); pulsación larga en fila de sidebar o chip vertical abre directamente el modal Apple Glass **«Editar materia»** con nombre prellenado, selector de color con el tono actual marcado, `Guardar cambios`, `Cancelar` y opción segura `Eliminar materia` con confirmación explícita (nunca borra cuadernos).
    - Pruebas JVM completas en `GestorMateriasTest.kt`, builds `assembleDebug`/`assembleRelease`/`lintVitalRelease`, tests Python y verificación visual real en Honor Pad 9.
- [x] **F3.A7 — Corregir artefactos en «V» / triángulo en trazos manuscritos (`MotorTrazo.kt`) y limpieza de front-buffer en escritura rápida (`VistaLienzo.kt`)**
  - **Archivos a modificar:** `tableta/app/src/main/java/com/conexion/apuntes/motor/MotorTrazo.kt`, `tableta/app/src/main/java/com/conexion/apuntes/motor/VistaLienzo.kt`, `tableta/app/src/test/java/com/conexion/apuntes/motor/MotorLienzoTest.kt`
  - **Causa raíz y corrección:** Al portar el guard de esquinas agudas (`esquinaInicio`/`esquinaFin`, `cos < 0.55`) en `MotorTrazo.muestrearCatmullRomCrudo`, `t1`/`t3` seguían usando `dt01 = sqrt(1e-5)` mientras `px0`/`px3` se reflejaban a distancia `dist12`, generando tangentes explosivas (`~300×`) que disparaban un pico en «V» / triángulo en vértices agudos de escritura manuscrita. Se alinea `dt01`/`dt23` con los extremos efectivos (`reflejarInicio`/`reflejarFin`), se asegura la limpieza del front-buffer entre trazos consecutivos rápidos en `VistaLienzo.kt` y se añade test de regresión en `MotorLienzoTest.kt`.
- [x] **F3.A8 — Acceso ágil a eliminación de apuntes (1 toque + selección múltiple) y sincronización real de materias (`materias.json`) y bajas (`eliminados.json`) entre PC, Laptop y Tablet**
  - **Archivos a crear/modificar:** `nucleo/` (`ManifiestoSincronizacionDrive.kt`, `GestorMateriasPuro.kt`, `ManifiestoSincronizacionDriveTest.kt`), `windows/` (`BibliotecaDesktopViewModel.kt`, `PantallaBibliotecaDesktop.kt`, `EditorDesktopViewModel.kt`, `MainDesktop.kt`), `tableta/` (`IconosPapelCalmo.kt`, `Drive.java`, `Envio.java`, `GestorMaterias.kt`, `RepositorioApuntes.kt`, `BibliotecaViewModel.kt`, `PantallaBiblioteca.kt`, `EditorViewModel.kt`, `AppApuntes.kt`).
  - **Qué hacer:**
    - **Eliminación sin fricción en los 3 dispositivos (conservando confirmación):** botón directo de papelera (`Trash`) en cada tarjeta (1 toque → confirmación, cero long-press), modo `Seleccionar` en cabecera de Biblioteca con `Seleccionar todo` y `Eliminar (N)` en bloque (1 sola confirmación), y clic derecho en tarjetas Windows.
    - **Sincronización real de materias (`Apuntes/materias.json`) y cero duplicados de alias:** sincronizar altas, renombrados, colores y materias eliminadas vía Google Drive entre PC, Laptop y Tablet; deduplicar carpetas alias (`Arqui` ↔ `Arquitectura de Computadores`) para que nunca aparezcan repetidas ni resuciten materias borradas.
    - **Propagación bidireccional de eliminaciones (`Apuntes/eliminados.json` + papelera de Drive):** eliminar en PC/Laptop purga los cuadernos sincronizados en Tablet (respetando apuntes puramente `Local` o editados después); eliminar en Tablet cancela cola `Envio`, envía a papelera en Drive (`Clases/` + `Apuntes-tableta/`) y propaga a PC/Laptop; al borrar un apunte abierto se cierra automáticamente su pestaña del Editor (cero píldora fantasma `✎ prueba sync`).
    - **Selector rápido de rol en Windows (`PC + Drive`):** interruptor `PC principal (Archivador)` / `Laptop 2-en-1 (Lector/Editor)` dentro del modal para configurar `archivar = false` en 1 clic.
    - **Limpieza automática de carpetas vacías ocultas:** cuando la PC archivadora publica o aplica `materias.json`, elimina carpetas vacías en `Apuntes/Clases/` que pertenezcan a `materias_ocultas` (nunca borra carpetas con apuntes) y Android reajusta el filtro a `Todas` si la materia seleccionada fue ocultada.
- [x] **F3.A9 — Auto-actualizador integrado en Windows (Laptop/PC) y Android (Honor Pad 9) vía Google Drive (`Apuntes/app/actualizaciones.json`)**
  - **Archivos a crear/modificar:** `nucleo/` (`ManifiestoActualizaciones.kt`, `ManifiestoActualizacionesTest.kt`), `windows/` (`build.gradle.kts`, `gradle.properties`, `ActualizadorDesktop.kt`, `BibliotecaDesktopViewModel.kt`, `PantallaBibliotecaDesktop.kt`, `MainDesktop.kt`, `scripts/empaquetar_release.ps1`), `tableta/` (`build.gradle.kts`, `gradle.properties`, `AndroidManifest.xml`, `res/xml/rutas_archivos.xml`, `Drive.java`, `ActualizadorAndroid.kt`, `BibliotecaViewModel.kt`, `PantallaBiblioteca.kt`, `TransferenciaViewModel.kt`, `PantallaTransferencia.kt`).
  - **Qué hacer:**
    - **Manifiesto compartido (`Apuntes/app/actualizaciones.json`):** esquema JSON puro JVM en `nucleo/` con `versionCode`, `versionName`, nombre de archivo, tamaño, notas breves y hash `SHA-256` para Windows (`.msi` + `.zip` portable) y Android (`.apk`).
    - **Windows (PC y Laptop):** detección automática de nuevas versiones en `Apuntes/app/actualizaciones.json`, aviso Papel Calmo `Actualización vX.Y.Z disponible → Actualizar` en Biblioteca y `PC + Drive`, verificación estricta `SHA-256`, ejecución desatendida (`msiexec /passive /norestart` en MSI `perUserInstall` o reemplazo portable) y reinicio automático de `Apuntes.exe`.
    - **Android (Honor Pad 9 y Android 7.0+):** consulta vía API de Google Drive (`Apuntes/app/actualizaciones.json`), aviso Papel Calmo con descarga con progreso, verificación `SHA-256`, permiso estándar `REQUEST_INSTALL_PACKAGES` y lanzamiento del instalador nativo vía `FileProvider` (actualización in-place sin perder apuntes locales).
    - **Publicación automatizada:** `empaquetar_release.ps1 -PublicarDrive` copia los instaladores versionados y escribe `actualizaciones.json` con `SHA-256` en `Apuntes/app/`.

### Puerta de Salida — Gate Fase 3 (100% Obligatorio)
- [x] `G3.1` 120 Hz estables con el Honor Choice Pencil, rechazo de palma perfecto y sin lag perceptible en 2,000+ trazos/página.
- [x] `G3.2` Gesto de punta quieta validado en hardware real (cero manchas en la hoja, cero falsos positivos con tildes/puntos).
- [x] `G3.3` Fidelidad visual 1:1 del Editor completo verificada contra `diseno/maqueta_papel_calmo.html`.
- [x] `G3.4` Cuaderno y PDF anotado se abren/editan sin fallos en Xournal++ 1.3.8 y se ven/previsualizan en `Apuntes` Windows.
- [x] 🔒 **CIERRE OFICIAL FASE 3 APROBADO POR EL USUARIO** (`2026-12-31`) *(Fase 3 → `✅ COMPLETADA (100%)`, Fase 4 → `🟡 EN PROGRESO`).*

---

## Fase 4 — Reglas Directas, Formas, Selección, Capas y Portapapeles Imagen

- **Estado:** `✅ COMPLETADA (100%)` *(Cerrada oficialmente por el usuario el `2027-01-01`)*
- **Objetivo:** Completar la paridad funcional con Xournal++ 1.3.8: las 3 reglas con manijas directas (sin barras externas), las 8 herramientas de formas + snapping, selección completa, espacio vertical, gestión completa de capas, texto, estabilizador, modo noche inteligente y portapapeles compartido de imágenes.

### Tareas Base (Fase 4)

- [x] **F4.1 — Instrumentos Geométricos Directos (`MotorInstrumentos.kt` — Fidelidad Xournal++ 1.3.8)**
  - **Archivos creados/modificados:** `tableta/app/src/main/java/com/conexion/apuntes/motor/MotorInstrumentos.kt`, `MotorTrazo.kt`, `VistaLienzo.kt`, `GestorEntradaStylus.kt`, `EditorViewModel.kt`, `PantallaEditor.kt`, `MotorInstrumentosTest.kt`
  - **Cómo implementarlo (EXACTAMENTE según `diseno/ESPECIFICACION_DISENO.md` sección 2.5 — PROHIBIDO poner barritas externas):**
    - Transformación inversa al sistema local del instrumento `toLocal(pt, cx, cy, angle)` para hit-testing de precisión en 120 Hz.
    - **Regla recta (`StraightRuler`):** cuerpo traslada; manija circular `↻` (`23dp`, a `42dp` del borde derecho) gira alrededor del centro con imán `±3.8°` cada `15°`; manijas verticales `|` izq/der (`resizeFromLeft`/`resizeFromRight`) cambian longitud; círculo `×` interno izquierdo cierra; lápiz a `< 18dp` del filo proyecta trazo recto exacto + píldora azul viva `X.X cm` (`drawLengthDisplay`).
    - **Escuadra (`Setsquare`):** cuerpo traslada; manija circular `↻` rota alrededor del origen `0`; vértice inferior `↕` escala; círculo `×` cierra; hipotenusa imanta rectas + línea radial `90°` (`createRadialStroke`).
    - **Compás (`Compass`):** pin central `⊕` mueve; manija azul `↔` cambia radio en vivo (`r X.X cm`); círculo `×` cierra; lápiz a `< 22dp` de la circunferencia punteada traza arcos o círculos reales siguiendo la mano (`createOutlineStroke`).
    - **Multitáctil 2 dedos:** detector de 2 dedos sobre el cuerpo de cualquiera de los 3 instrumentos para mover, rotar y escalar simultáneamente mientras el lápiz queda libre para dibujar.
  - **Verificación:** Probar las 3 reglas con el Honor Choice Pencil + 2 dedos sobre la Honor Pad 9 y verificar que los trazos generados se guardan como `<stroke>` válidos en `.xopp`.

- [x] **F4.2 — Formas Geométricas (8 modos) y Snapping (`MotorFormas` compartido en `nucleo/`)**
  - **Archivos reutilizados/modificados:** `nucleo/.../MotorFormas.kt` (reutilizado sin duplicar), `EstadoMotoresAvanzados.kt`, `VistaLienzo.kt`, `EditorViewModel.kt`, `BarraFlotanteApple.kt`, `PantallaEditor.kt`, `Fase4ParidadWindowsTest.kt`
  - **Qué implementar:** Vista previa viva en tinta húmeda y generación vectorial de `Recta`, `Flecha`, `Doble flecha`, `Rectángulo`, `Elipse/Círculo`, `Ejes cartesianos X/Y` (con puntas de flecha), `Spline` (Curvas Bézier editables por nodos) y `Reconocedor de formas` (detector de poligonales/círculos al mantener quieto tras un trazo `>= 30dp` y al soltar en modo `AUTO_FORMAS`). Integrado con toggles `Relleno suave`, `Imán a cuadrícula` (`snapGridSize`) e `Imán ángulos (15°)`.
  - **Verificación:** `Fase4ParidadWindowsTest` (`autoFormaReconoceRectanguloYRectaConImanYPermiteRoundTrip` + exportación real Xournal++ 1.3.8).

- [x] **F4.3 — Selección Avanzada (`MotorSeleccion` compartido en `nucleo/`)**
  - **Archivos reutilizados/modificados:** `nucleo/.../MotorSeleccion.kt` (reutilizado sin duplicar), `EstadoMotoresAvanzados.kt`, `VistaLienzo.kt`, `GestorEntradaStylus.kt`, `EditorViewModel.kt`, `BarraFlotanteApple.kt`, `PantallaEditor.kt`
  - **Qué implementar:** `Lazo libre` (point-in-polygon sobre trazos filtrados por `IndiceEspacial`), `Rectángulo`, `Objeto individual` y variante `Todas las capas` (multicapa). Caja de transformación limpia estilo Papel Calmo (4 esquinas + manija superior `↻` manipulables con lápiz y 1 dedo) para mover, escalar, rotar, recolorear, cortar/copiar/pegar centrado en puntero (`W6.A2`), duplicar, borrar, orden Z (`Frente`, `Atrás`) y mover selección a capa superior/inferior.
  - **Verificación:** Compilación Debug/Release + pruebas `nucleo` (`50/50`), `windows` (`54/54`) y `tableta` (`71/71`).

- [x] **F4.4 — Herramienta Espacio Vertical (`MotorEspacioVertical` compartido en `nucleo/`)**
  - **Archivos reutilizados/modificados:** `nucleo/.../MotorEspacioVertical.kt` (reutilizado sin duplicar), `EstadoMotoresAvanzados.kt`, `VistaLienzo.kt`, `EditorViewModel.kt`, `PantallaEditor.kt`, `Fase4ParidadWindowsTest.kt`
  - **Qué implementar:** Al arrastrar verticalmente desde `y0`, proyectar banda y líneas guía punteadas `accent` de lado a lado con píldora viva en `cm` y desplazar todos los elementos cuyo `top >= y0` (en todas las capas o solo la capa activa); si empuja elementos fuera del borde inferior, los mueve automáticamente a la página siguiente. Todo reversible en 1 paso de `Undo`.
  - **Verificación:** `Fase4ParidadWindowsTest.validacionParidadFase4CompletaConXournalpp138`.

- [x] **F4.5 — Gestión Completa de Capas y Páginas Avanzadas**
  - **Archivos creados/modificados:** `nucleo/.../HistorialComandos.kt` (`ComandoDocumento.ReordenarPagina`), `nucleo/.../BorradorYHistorialTest.kt`, `ui/editor/PanelCapas.kt`, `ui/editor/PanelPaginas.kt`, `VistaLienzo.kt`, `EditorViewModel.kt`, `PantallaEditor.kt`
  - **Qué implementar:**
    - Capas: crear encima/debajo (`+ Arriba`/`+ Abajo`), renombrar inline, ocultar/mostrar (incluyendo ocultar fondo), borrar, fusionar hacia abajo (`merge-down`).
    - Páginas: panel deslizable estilo Apple Glass con miniaturas reales en IO, reordenar (`←`/`→` y drag-and-drop), ir a página / siguiente y anterior página anotada, tabla de contenidos (índice/marcadores `PDDocumentOutline`) del PDF, y disposiciones `1 col.`, `Doble`, `Rejilla` y `Horiz.`.
  - **Verificación:** `BorradorYHistorialTest.reordenarPaginaUndoRedoYJournalConservanOrden` y `Fase4ParidadWindowsTest.layoutDisposicionSoportaDobleHojaRejillaYHorizontal`.

- [x] **F4.6 — Cuadros de Texto, Texto PDF, Estabilizador, Plantillas Completas y Recoloración Nocturna**
  - **Archivos creados/modificados:** `documento/ExtractorTextoPdf.kt`, `motor/MotorTrazo.kt` (`NivelEstabilizador`, `FiltroEstabilizadorTrazo`), `motor/RenderizadorFondo.kt` (`MATRIZ_RECOLOR_PDF_NOCHE`, `aplicarMatrizRecolorPdfNocheArgb`), `motor/CacheTeselas.kt`, `ui/tema/IconosPapelCalmo.kt`, `ui/editor/HojaPaginaPapelCalmo.kt` (`r1=` espaciado `4/5/7/10 mm`), `ui/editor/BarraFlotanteApple.kt`, `ui/editor/EditorViewModel.kt`, `ui/editor/PantallaEditor.kt`, `tableta/app/build.gradle.kts` (assets AFM de `pdfbox-android` en unit tests)
  - **Qué implementar:**
    - Cuadros de texto editables (`<text font size x y color>`) con editor inline `imePadding()` y deselección neutra `NINGUNA` (`W6.A1`).
    - Selección, copia y subrayado/resaltado de texto real de PDF (`PDFTextStripper`).
    - Estabilizador de trazo configurable (`Off` / `Suave` / `Medio` / `Firme` con zona muerta + cúspide + EMA).
    - Espaciado configurable (`4`, `5`, `7`, `10 mm` preservando `m1`/`rm`/`bli`/`blw`) junto a las plantillas `isodotted`, `isograph`, `graph_border`, `graph_bold5` y `staves`.
    - **Recoloración Modo Oscuro inteligente (`ColorMatrixColorFilter`):** offsets `0..255` equivalentes 1:1 a Skia Windows, con switch persistido `Modo noche en PDF` sin alterar el PDF original ni la exportación.
  - **Verificación:** `Fase4ParidadWindowsTest` (estabilizador, matriz recolor PDF noche, `ExtractorTextoPdf` con `PDType1Font.HELVETICA`, espaciado `r1=`) + `lintVitalRelease` + Honor Pad 9 (`AMABUN5123G09352`, `PID 11826`, 0 errores).

- [x] **F4.7 — Portapapeles Compartido de Imágenes (Omitida por decisión del usuario — código legacy conservado)**
  - **Resolución (`2027-01-01`):** Por decisión del usuario, alineada con `W5.A1` en Windows, no se implementa portapapeles compartido de imágenes PC → Tableta; se conserva intacto el código legacy (`conexion/portapapeles.py`, `Portapapeles.java`, `ServicioPortapapeles.java`) «por si acaso» y se retiró únicamente el acceso inactivo «Pegar captura de PC» en `BarraFlotanteApple.kt`.

- [x] **F4.8 — Validación Integral de Paridad con Xournal++ 1.3.8**
  - **Archivo creado:** `tableta/app/src/test/java/com/conexion/apuntes/motor/ValidacionIntegralFase4XournalTest.kt`
  - **Verificación:** Cuaderno multipágina real que combina Regla recta, Escuadra `90°`, Compás `360°`, los 8 modos de formas + Spline + Auto-formas, Selección + recoloreado + cambio de capa, Espacio vertical con desborde, Capas múltiples + fusión + reordenamiento de páginas, `<text>`, PDF adjunto anotado con resaltado/subrayado desde `ExtractorTextoPdf`, estabilizador, plantillas avanzadas (`isodotted`, `isograph`, `graph_bold5` con `r1=`, `staves`) e `<image>` PNG. Round-trip `.xopp` v4, `ExportadorPdf` y exportación real vía `xournalpp.exe -p` aprobados con exit code `0`, 0 `CRITICAL` y conteo exacto de páginas (`72/72` tests `tableta/`, `50/50` `nucleo/`, `54/54` `windows/`).

### Modificaciones Adicionales del Usuario (Fase 4)
> *(Vacío por ahora — el agente registrará aquí cualquier cambio adicional como `[ ] F4.A1`, etc.)*

### Puerta de Salida — Gate Fase 4 (100% Obligatorio)
- [x] `G4.1` Regla, Escuadra y Compás operan 100% con manijas directas + 2 dedos y trazado imantado, sin barritas externas.
- [x] `G4.2` Lazo/selección avanzada, espacio vertical, capas/páginas avanzadas y recoloración nocturna verificados *(portapapeles de imágenes PC → lienzo omitido en `F4.7` por decisión del usuario)*.
- [x] `G4.3` Compatibilidad 100% bidireccional confirmada en Xournal++ 1.3.8 (`ValidacionIntegralFase4XournalTest` + `Fase4ParidadWindowsTest` con `xournalpp.exe -p`).
- [x] 🔒 **CIERRE OFICIAL FASE 4 APROBADO POR EL USUARIO** (`2027-01-01`) *(Fase 4 → `✅ COMPLETADA (100%)`, Fase 5 → `🟡 EN PROGRESO`).*

---

## Fase 5 — Extras Xournal++, Sincronización Bidireccional y Release Final

- **Estado:** `✅ COMPLETADA (100%)` *(6/6 tareas base + 12/12 modificaciones adicionales cerradas oficialmente con aprobación del usuario; release final `v1.1.3`)*
- **Objetivo:** Completar las utilidades avanzadas de Xournal++ (LaTeX, puntero láser, audio sincronizado), cerrar la sincronización bidireccional segura (ediciones hechas en Xournal++ de Windows bajando a la tableta) y generar las compilaciones finales de producción.

### Tareas Base (Fase 5)

- [x] **F5.1 — Editor y Renderizador Offline de Fórmulas LaTeX (`<teximage>`)**
  - **Archivos creados/modificados:** `documento/RenderizadorLatex.kt` (`ParserLatexPuro` + motor Android `Canvas` 2D a `4.0x` DPI, 100 % offline sin WebView/red), `motor/CacheTeselas.kt` (clave de caché por contenido + `FILTRO_TEXIMAGE_NOCHE`), `ui/editor/DialogoLatex.kt` (modal Apple Glass con vista previa viva y 23 chips rápidos), `ui/editor/EstadoMotoresAvanzados.kt`, `ui/editor/EditorViewModel.kt`, `ui/editor/BarraFlotanteApple.kt` (`+ Insertar`), `ui/editor/PantallaEditor.kt` (`Editar Σ`).
  - **Verificación:** `Fase5ExtrasYEstresTest.parserLatexToleraFormulasComplejasEIncompletas` + round-trip `<teximage>` en `CodecXopp` y exportación real `xournalpp.exe -p`.

- [x] **F5.2 — Puntero Láser y Modo Presentación / Pantalla Completa**
  - **Archivos modificados:** `ui/tema/IconosPapelCalmo.kt` (`LaserPointer`), `ui/editor/EstadoMotoresAvanzados.kt` (`ModoLaser`, `PuntoLaser`), `motor/VistaLienzo.kt` (`DURACION_LASER_MS = 550L`, `alExpirarPuntosLaser`, renderizado 120 Hz `PLUMA`/`RESALTADOR` sin mutar `Documento`), `ui/editor/EditorViewModel.kt`, `ui/editor/BarraFlotanteApple.kt`, `ui/editor/PantallaEditor.kt` (inmersivo `WindowCompat.getInsetsController`, `BackHandler`, `BarraLaserPapelCalmo` y `BarraPresentacionPapelCalmo`).
  - **Verificación:** Compilación Debug/Release + `lintVitalRelease` + smoke-launch en Honor Pad 9 (`PID 23880`).

- [x] **F5.3 — Grabación y Reproducción de Audio Sincronizado (`<audio>` / `playObject`)**
  - **Archivos creados/modificados:** `motor/GrabadorAudio.kt` (`RelojAudioSincronizado` puro JVM + `ControladorAudioAndroid` `MediaRecorder`/`MediaPlayer` AAC/M4A 44.1 kHz API 24+), `AndroidManifest.xml` (`RECORD_AUDIO` solicitado solo al grabar), `ui/editor/EditorViewModel.kt` (etiquetado automático `audioFn`/`audioTs` preservando `id`), `ui/editor/BarraFlotanteApple.kt`, `ui/editor/PantallaEditor.kt` (`BarraAudioPapelCalmo` + `▶ Audio` en selección).
  - **Verificación:** `Fase5ExtrasYEstresTest.relojAudioSincronizadoDescuentaPausasYPersisteEnJournalYXopp` (descuento de pausas, round-trip `JournalAutoguardado` y `CodecXopp`).

- [x] **F5.4 — Sincronización Bidireccional Completa (Xournal++ Windows ↔ Tableta)**
  - **Archivos creados/modificados:** `datos/SincronizadorBidireccional.kt` (`MotorDecisionSyncBidireccional` de 3 vías + sync LAN `:8787` y Google Drive `Apuntes/Clases/`, guardando conflictos simultáneos offline como `<Título> (conflicto PC)` sin sobrescribir), `ui/biblioteca/BibliotecaViewModel.kt`, `ui/sync/TransferenciaViewModel.kt`.
  - **Verificación:** `Fase5ExtrasYEstresTest.motorDecisionSyncBidireccionalCubreLos4CasosYParserJson` (los 4 casos `AL_DIA`, `DESCARGAR_REMOTO`, `SUBIR_LOCAL`, `RESGUARDAR_CONFLICTO` + `parsearNotasSyncJson`).

- [x] **F5.5 — Auditoría de Rendimiento (Estrés) y Fidelidad Visual 1:1 Final**
  - **Archivo creado:** `tableta/app/src/test/java/com/conexion/apuntes/motor/Fase5ExtrasYEstresTest.kt`.
  - **Verificación:** Cuaderno de estrés **12 páginas, 7,500 trazos con presión variable, 22 objetos incrustados (`11 <image>` + `11 <teximage>`), `<text>` y audio (`fn="clase.m4a" ts="15000"`)**, consultas espaciales `IndiceEspacialDocumento` a zoom `6x` (`< 15 ms` promedio), round-trip `.xopp` v4, exportación real sin errores ni `CRITICAL` con `xournalpp.exe -p`, y auditoría de **`0` imports `androidx.compose.material3`** en `tableta/app/src/main/java`. *(Pruebas manuales rigurosas de usuario en curso tras la entrega).*

- [x] **F5.6 — Empaquetado Release y Documentación Final**
  - **Archivos generados/actualizados:**
    - Versión elevada a **`v1.1.0` (`versionCode=3`)** en `tableta/gradle.properties`, `windows/gradle.properties` y `tableta/app/build.gradle.kts`.
    - `tableta/app/build/outputs/apk/release/app-release.apk` → copiado como `Apuntes.apk` y `Apuntes-1.1.0-Android.apk` en Google Drive (`Apuntes/app/`) e instalado en Honor Pad 9 (`AMABUN5123G09352`, `PID 23880`, 0 errores).
    - `windows/scripts/empaquetar_release.ps1 -OmitirTests -InstalarLocal -PublicarDrive` *(sustituye al flujo legado `construir_exe.py`)* → `Apuntes-1.1.0.msi`, `Apuntes-1.1.0-Windows-Portable.zip` y `actualizaciones.json` publicados en `Apuntes/app/` e instalación local actualizada.
    - `README.md` actualizado para `v1.1.0` (paridad completa Papel Calmo, sin Material 3, LaTeX offline, láser/presentación, audio sincronizado y sync bidireccional anti-conflicto).

### Modificaciones Adicionales del Usuario (Fase 5)
- [x] **F5.A1 — Deselección directa 1:1 con Windows en la barra de herramientas (incluyendo quitar la Regla/Escuadra/Compás activa)**
  - **Archivos:** `tableta/.../ui/editor/EditorViewModel.kt` (`alPulsarBotonReglas`, `resolverSiguienteEstadoReglas`), `tableta/.../ui/editor/BarraFlotanteApple.kt`, `tableta/.../ui/editor/PantallaEditor.kt`, `windows/.../editor/EditorDesktopViewModel.kt` (`alternarPopover(REGLAS)`).
  - **Verificación:** `EditorUiTest.f5A1SegundoToqueReglasQuitaInstrumentoYF5A2EstabilizadorSiempreOff` y `EditorDesktopViewModelTest.f5A1SegundoClicEnReglasQuitaInstrumentoActivo`.
- [x] **F5.A2 — Quitar el control de Estabilizador (`Estab.`) del popover del Bolígrafo**
  - **Archivos:** `tableta/.../ui/editor/BarraFlotanteApple.kt`, `tableta/.../ui/editor/EditorViewModel.kt`, `tableta/.../ui/editor/PantallaEditor.kt`.
  - **Verificación:** Fila `Estab.` retirada de `PopoverBoligrafo` y `NivelEstabilizador.OFF` fijo verificado en `EditorUiTest`.
- [x] **F5.A3 — Selección y arrastre suave 120 Hz con lápiz (sin rotar/escalar por accidente y sin saltos al mover texto o trazos)**
  - **Archivos:** `tableta/.../ui/editor/EstadoMotoresAvanzados.kt` (`ArrastreSeleccionVivo`), `tableta/.../ui/editor/EditorViewModel.kt` (`calcularZonaSeleccion` en `dp` con `densidad`, `iniciar/mover/finalizarArrastreSeleccion`), `tableta/.../motor/CacheTeselas.kt` (ocultación temporal de IDs en arrastre), `tableta/.../motor/VistaLienzo.kt` (overlay vivo 120 Hz de trazos/texto/imágenes/LaTeX), `tableta/.../motor/GestorEntradaStylus.kt` (`estaEnArrastreActivo()`), `tableta/.../ui/editor/PantallaEditor.kt`.
  - **Verificación:** `EditorUiTest.f5A3HitTestSeleccionEnDensidadHonorPad9FacilitaMoverCuerpoSinRotarPorAccidente` (`density = 1.8f`, caja normal y caja compacta de texto) + 0 invalidaciones de teselas por muestra durante `ACTION_MOVE`.
- [x] **F5.A4 — Audio sincronizado directo sobre la hoja (sin exigir «tocar un trazo»)**
  - **Archivos:** `tableta/.../motor/GrabadorAudio.kt` (`crearTrazoAnclaAudio`, `extraerMarcadoresDeDocumento`, `listarArchivosAudioEnDirectorio`, `obtenerDuracionMs`), `tableta/.../ui/editor/EstadoMotoresAvanzados.kt` (`MarcadorAudioEnHoja`, `ClipAudioCuadernoUi`), `tableta/.../ui/editor/EditorViewModel.kt`, `tableta/.../motor/VistaLienzo.kt` (píldoras clicables en hoja + `buscarMarcadorAudioEnPantalla`), `tableta/.../motor/GestorEntradaStylus.kt` (`alTocarConUnDedo`), `tableta/.../ui/editor/PantallaEditor.kt` (`BarraAudioPapelCalmo` con desplegable `Clips (N)`).
  - **Verificación:** `Fase5ExtrasYEstresTest.f5A4MarcadoresAudioEnHojaYListadoClipsRoundTripXopp` (round-trip `.xopp` v4).
- [x] **F5.A5 — Corregir regresión de sincronización Drive (velocidad, estado atascado «En cola · Drive» y bajada PC → Tableta)**
  - **Archivos:** `tableta/.../datos/SincronizadorBidireccional.kt`, `tableta/.../datos/RepositorioApuntes.kt`, `tableta/.../Drive.java` (`filtrarSiSigueEnBuzonConToken` + `.conexion.json` antes del binario), `tableta/.../ui/biblioteca/BibliotecaViewModel.kt`, `tableta/.../ui/sync/TransferenciaViewModel.kt`.
  - **Verificación:** `Fase5ExtrasYEstresTest.motorDecisionSyncBidireccionalCubreLos4CasosYParserJson` y `SincronizacionLotesYDriveTest.f5A5DriveFiltrarSiSigueEnBuzonNoArrancaArchivoArchivadoEnClases`.
- [x] **F5.A6 — Auditoría de regresiones (diff completo vs `d10075a`), blindaje contra doble `Archivador` (`Calc (1)` / conflictos en bucle) y bug del banner «Actualización v1.1.0 disponible»**
  - **Archivos:** `nucleo/.../ManifiestoSincronizacionDrive.kt` (`PropietarioArchivadorDrive`, `esNombreColisionDrive`, `quitarSufijoColisionDrive`), `nucleo/.../GestorMateriasPuro.kt`, `windows/.../ConfigToml.kt`, `windows/.../ArchivadorBandejas.kt`, `windows/.../BibliotecaDesktopViewModel.kt`, `windows/.../PantallaBibliotecaDesktop.kt`, `windows/.../ActualizadorDesktop.kt`, `windows/app/build.gradle.kts`, `tableta/.../BibliotecaViewModel.kt` (`resolverMateriaDestinoPura` → `"Sin clasificar"`).
  - **Verificación:** `ManifiestoSincronizacionDriveTest` (colisión `Calc (1)` + lease anti-doble archivador), `ArchivadorBandejasTest` (pausa segundo equipo + default Lector + ocultas a `Sin clasificar`), `ActualizadorDesktopTest` (`reconciliarVersionConJpackage`, misma versión sin banner, script MSI con `/l*v` y `ExitCode`) y `SincronizacionLotesYDriveTest.f5A6ResolverMateriaDestinoPuraUsaSinClasificarCuandoTodasEstanOcultas`.
- [x] **F5.A8 — Corregir círculo blanco del Borrador atascado al mantener presionado («Punta quieta») para cambiar a Bolígrafo**
  - **Archivos:** `tableta/.../ui/editor/PantallaEditor.kt` (`alInvocarBarraFlotante` + `LaunchedEffect(estado.herramientaActiva)`), `tableta/.../motor/GestorEntradaStylus.kt` (`finalizarLapiz`, `cancelarLapiz`, `InvocarBarra`), `tableta/.../motor/VistaLienzo.kt`.
  - **Verificación:** Limpieza en 3 capas (`alInvocarBarraFlotante`, `GestorEntradaStylus` y cambio de herramienta) + compilación Release + prueba en Honor Pad 9 (`PID 24406`).
- [x] **F5.A7 — Verificación integral, compilación Release e instalación en Honor Pad 9**
  - **Verificación:** `nucleo` (`52/52`), `windows` (`60/60`), `tableta` (`81/81` + `lintVitalRelease` + `assembleDebug`/`assembleRelease`), Python (`3/3`), `0` imports `androidx.compose.material3`, `0` secretos/IPs, e instalación verificada en Honor Pad 9 (`adb -s AMABUN5123G09352`, `PID 32289`, arranque en frío `589 ms`, `0` crashes en `logcat`).
- [x] **F5.A9 — Pistas/fichas de audio más grandes y cómodas en Honor Pad 9 + normalización/migración automática de materias ocultas (`Cálculo II`, `Calc`, `Calc (1)`) a `Sin clasificar` en Tablet y PC**
  - **Archivos:** `tableta/.../motor/VistaLienzo.kt` (cápsulas `42 dp` × min `128 dp` con sombra suave, círculo vectorial `▶`/`❚❚` de `27 dp`, texto `14.5 sp` y hit-test alineado +`10 dp`), `tableta/.../ui/editor/EditorViewModel.kt`, `tableta/.../ui/editor/PantallaEditor.kt` (`BarraAudioPapelCalmo` `46 dp` y lista `Clips (N)` con filas `44 dp`), `tableta/.../datos/RepositorioApuntes.kt` (`migrarCuadernosDeMateriasOcultas` + bloqueo de subida a materias ocultas), `tableta/.../ui/biblioteca/BibliotecaViewModel.kt`, `windows/.../biblioteca/BibliotecaDesktopViewModel.kt` (limpieza de `Calc (1)\YYYY-MM` vacía + tarjetas y filtro `Sin clasificar` sin materias fantasma).
  - **Verificación:** `BibliotecaDesktopTest.limpiaCarpetasVaciasDeMateriasOcultasYDetectaActualizacionEnDrive` ampliado (`Calc (1)\2027-01` borrada + tarjeta de carpeta oculta mostrada como `Sin clasificar`), `windows` (`60/60`), `tableta` (`81/81` + `lintVitalRelease`), APK instalado en Honor Pad 9 (`PID 32289`) y PC local actualizado.
- [x] **F5.A10 — Sincronización de audios `.m4a` entre Tablet y Windows + reproducción y fichas de audio en la app de Windows**
  - **Archivos creados/modificados:** `nucleo/.../motor/UtilAudioXopp.kt` (nuevo) + `UtilAudioXoppTest.kt`, `tableta/.../Envio.java` (`ROL_AUDIO` + `encolarAudiosCuaderno` con caché anti-resubida), `tableta/.../Drive.java` (`audioFileIds` por carpeta + MIME `audio/mp4` sin crear tarjetas), `tableta/.../datos/RepositorioApuntes.kt` (subida y descarga de `.m4a` referenciados), `windows/.../datos/ArchivadorBandejas.kt` (archiva `.m4a` junto al `.xopp` preservando nombre `fn` sin crear fila SQLite y los migra al cambiar materia), `windows/.../biblioteca/BibliotecaDesktopViewModel.kt`, `windows/.../audio/ControladorAudioDesktop.kt` (nuevo, `PresentationCore MediaPlayer` nativo Windows 10/11 en worker STA oculto con rutas Base64 UTF-8), `windows/.../editor/EstadoMotoresAvanzadosDesktop.kt`, `windows/.../editor/EditorDesktopViewModel.kt`, `windows/.../lienzo/LienzoDesktop.kt` (fichas Papel Calmo `42 dp` clicables en 1 clic), `windows/.../editor/PantallaEditorDesktop.kt` (`BarraAudioDesktop` + desplegable `Clips (N)`).
  - **Verificación:** `UtilAudioXoppTest`, `ArchivadorBandejasTest.f5A10ArchivadorGuardaAudioM4aJuntoAlXoppSinCrearFilaNota`, `EditorDesktopViewModelTest.f5A10EditorWindowsExtraeMarcadoresAudioYHitTestEnHoja`, `SincronizacionLotesYDriveTest.f5A10DriveAgrupaAudiosM4aEnCarpetaSinCrearTarjetasDuplicadas`; `200/200` tests en verde (`nucleo` 53, `windows` 62, `tableta` 82, Python 3) y release **`v1.1.1` (`versionCode=4`)** empaquetado y publicado.
- [x] **F5.A11 — Corrección forense integral de sincronización y reproducción de audios `.m4a` (reconciliación Drive en `AL_DIA`, emparejamiento `.m4a` ↔ `.xopp` por referencia XML en `ArchivadorBandejas`, vigilancia en vivo `VigilanteDrive` y worker STA `ReadLineAsync` en `ControladorAudioDesktop`)**
  - **Archivos modificados:** `nucleo/.../motor/UtilAudioXopp.kt`, `tableta/.../Envio.java`, `tableta/.../Drive.java`, `tableta/.../datos/RepositorioApuntes.kt`, `tableta/.../datos/SincronizadorBidireccional.kt`, `tableta/.../ui/editor/EditorViewModel.kt`, `windows/.../red/ServidorLocalDesktop.kt`, `windows/.../datos/ArchivadorBandejas.kt`, `windows/.../datos/VigilanteDrive.kt`, `windows/.../audio/ControladorAudioDesktop.kt`, `windows/.../editor/EditorDesktopViewModel.kt`, `windows/.../editor/PantallaEditorDesktop.kt`, `windows/.../biblioteca/BibliotecaDesktopViewModel.kt`, `windows/.../MainDesktop.kt`, `tableta/gradle.properties`, `tableta/app/build.gradle.kts`, `windows/gradle.properties`, `windows/app/build.gradle.kts` + tests.
  - **Causas raíz resueltas:** (1) `SincronizadorBidireccional.sincronizarConDrive()` en `AL_DIA` ahora reconcilia `.m4a` locales faltantes en `pareja.driveAudioFileIds` (con protección anti-resubida `Envio.yaFueSubidoAudio` / `tieneAudioPendienteEnCola` + `Drive.existeEnBuzon` cada 15 min y escritura en bloques de 32 KB con cierre limpio en `Drive.peticionConToken`); (2) `RepositorioApuntes.sincronizarCuaderno()` lee `docEfectivo` tras `journal.bin`, normaliza títulos con `:` (`19:01` ↔ `19 01`) y `resolverMateriaEnvio()` bloquea fugas a `General`; (3) `ArchivadorBandejas` empareja `.m4a` por referencia `fn="..."` en cualquier `.xopp` de `Clases/` (inmune a `doc_id` distintos y materias ocultas), normaliza `:` ↔ espacio y bloquea crear carpeta fantasma `General`, mientras `ServidorLocalDesktop` envía/preserva `X-Titulo` y `rol = audio:<fn>`; (4) `VigilanteDrive` emite `EventoDrive.AudioActualizado` en vivo para refrescar pestañas abiertas; (5) `ControladorAudioDesktop` reescrito en PowerShell 5.1 STA con `[Console]::OpenStandardInput()` + `ReadLineAsync()` + hashtable `$st` (eliminando el crash de `[Task]::Run` sin `DefaultRunspace` y los closures locales), rebobinando tras `ENDED` y permitiendo 1-toque táctil/lápiz en `EditorDesktopViewModel`; (6) `UtilAudioXopp.esTrazoAnclaAudio` unificado con el ancla real de Android.
  - **Verificación:** `UtilAudioXoppTest.f5A11ReconoceAnclaAndroidYEscaneaNombresEnXoppYArbol`, `SincronizacionLotesYDriveTest.f5A11SubirAPcEnviaCabeceraTituloYRolAudioIntacto`, `ArchivadorBandejasTest.f5A11ArchivadorEmparejaAudioPorReferenciaXmlInclusoConDocIdDistintoYMateriaOculta`, `ArchivadorBandejasTest.f5A11ArchivadorEmparejaTituloConDosPuntosYEvitaResucitarGeneral`, `EditorDesktopViewModelTest.f5A11RefrescaAudioEnVivoAlLlegarADiscoYReproduceConWorkerWindows`; **`205/205` tests en verde** (`nucleo` 54, `windows` 65, `tableta` 83 + `lintVitalRelease`, Python 3, `0` imports `material3`); verificado en vivo en Honor Pad 9 + PC (`audio_1798804121729.m4a` de `182,433 B` subido, archivado en `8 s` en `Clases/Calc/2027-01/` con 0 duplicados y reproducido `14,000 ms` sin errores en `MediaPlayer`); release **`v1.1.2` (`versionCode=5`)** instalado en Honor Pad 9 + PC y publicado en Drive (`actualizaciones.json`).
- [x] **F5.A12 — Quitar píldora flotante fija `Audio 1 | Clips` del lienzo y añadir botón desplegable de Índice de Audios con navegación a la página y parpadeo sutil sobre la ficha en la hoja (Windows + Android)**
  - **Archivos modificados:** `nucleo/.../motor/UtilAudioXopp.kt` (`DURACION_RESALTE_AUDIO_MS`, `intensidadPulsoResalte`), `windows/.../tema/IconosPapelCalmo.kt`, `windows/.../editor/EstadoMotoresAvanzadosDesktop.kt`, `windows/.../editor/EditorDesktopViewModel.kt` (`PopoverEditorDesktop.AUDIOS`, `irAMarcadorAudio`, animación en `avanzarEfectosLaser`), `windows/.../editor/IslaDocumentosDesktop.kt`, `windows/.../editor/PantallaEditorDesktop.kt` (`BarraAudioDesktop` solo durante reproducción activa), `windows/.../lienzo/LienzoDesktop.kt`, `tableta/.../ui/tema/IconosPapelCalmo.kt`, `tableta/.../ui/editor/EstadoMotoresAvanzados.kt`, `tableta/.../ui/editor/EditorViewModel.kt` (`PopoverEditor.AUDIOS`, `irAMarcadorAudio`, `limpiarResalteAudio`), `tableta/.../ui/editor/PantallaEditor.kt`, `tableta/.../motor/VistaLienzo.kt` (`irAPuntoEnPagina` + halo/pulso 120 Hz) + versiones `v1.1.3` (`versionCode = 6`).
  - **Verificación:** `UtilAudioXoppTest.f5A12PulsoResalteAudioArrancaYTerminaEnCeroConTresPulsosSuaves`, `EditorDesktopViewModelTest.f5A12IndiceAudioNavegaYCentraCamaraYActivaResalteSutilSinReproducir`; **`207/207` tests en verde** (`nucleo` 55, `windows` 66, `tableta` 83 + `lintVitalRelease`, Python 3, `0` imports `material3`); release **`v1.1.3` (`versionCode = 6`)** instalado en Honor Pad 9 (`AMABUN5123G09352`) + PC local y publicado en Drive (`actualizaciones.json`).

### Puerta de Salida — Gate Fase 5 (100% Obligatorio)
- [x] `G5.1` Ciclo bidireccional completo verificado sin pérdida ni duplicados (Tableta ↔ PC ↔ Drive ↔ Xournal++ 1.3.8).
- [x] `G5.2` Auditoría de fidelidad visual 1:1 (`diseno/ESPECIFICACION_DISENO.md`) al 100% en Día y Noche (`0` imports Material 3, `appleGlass` `26dp` blur, 8 iconos exactos en cápsula principal).
- [x] `G5.3` `Apuntes.apk` y `Apuntes.exe` (`v1.1.3`, `versionCode = 6`) finales instalados y publicados en Drive (`actualizaciones.json`) y GitHub Releases (`izo-sdlg/descargas-personales`).
- [x] 🔒 **CIERRE OFICIAL FASE 5 Y PROYECTO APROBADO POR EL USUARIO** (`2027-01-01`) *(Fase 5 → `✅ COMPLETADA (100%)`, Proyecto terminado al 100%).*
