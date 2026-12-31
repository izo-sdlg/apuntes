# Plan Maestro: Clon Funcional de Xournal++ + Apuntes Integrados para Honor Pad 9

> **Propósito de este documento:** Ser la fuente única de verdad para el desarrollo del proyecto en esta y futuras sesiones. Define qué existe hoy, qué funcionalidades exactas de Xournal++ vamos a clonar, cómo se integra la app actual de transferencia/apuntes, la arquitectura técnica acordada y el roadmap por fases.

---

## 1. Visión y Estado Actual

### Objetivo
Construir desde cero una aplicación nativa de Android, diseñada a medida para la **Honor Pad 9 + Honor Choice Pencil**, que unifique dos mundos en **una sola app**:
1. **Todas las funcionalidades de Xournal++ (v1.3.8)** para tomar apuntes, resolver ejercicios y anotar PDFs con baja latencia y compatibilidad real de edición bidireccional (`.xopp`) más exportación vectorial (`.pdf`).
2. **La aplicación `Apuntes` integrada** (biblioteca por materias y meses, búsqueda, acceso a apuntes locales y de la PC, cola de envío multi-destino `PC1 / PC2 / Google Drive` con actualización sin duplicados, y portapapeles compartido), de modo que **no haya que abrir otra app** para acceder, organizar ni transferir los apuntes.

### Regla clave sobre el diseño visual
> **IMPORTANTE PARA FUTUROS CHATS:** Solo se clonan las **funcionalidades** de Xournal++, **NO su diseño visual ni sus barras/menús de escritorio**. El diseño visual oficial (**«Papel Calmo»**, minimalista estilo Apple con confort visual) ya está **cerrado y aprobado al 100%** en:
> - **Referencia interactiva 1:1 (offline):** [`diseno/maqueta_papel_calmo.html`](diseno/maqueta_papel_calmo.html)
> - **Especificación pixel a pixel (tokens, medidas, gestos y checklist):** [`diseno/ESPECIFICACION_DISENO.md`](diseno/ESPECIFICACION_DISENO.md)
>
> **FIDELIDAD OBLIGATORIA:** La app final en Android (Jetpack Compose + Canvas) debe replicar **exactamente** ese diseño (NO usar componentes genéricos de Material 3 ni aproximaciones).

### Estado del proyecto
- **Fase actual:** **Fase -1 y Fase 0A (Diseño Visual y UX) COMPLETADAS.**
- **Hardware:** La Honor Pad 9 está disponible; el **Honor Choice Pencil está comprado y en camino**. La calibración real del lápiz (Fase 0B) queda lista para ejecutarse apenas llegue.
- **Siguiente paso sugerido:** Mientras llega el lápiz, podemos instalar/configurar el **Android SDK** en esta PC y preparar la arquitectura base Kotlin/Jetpack Compose (implementando fielmente el tema `Papel Calmo`, las 3 pantallas y el codec `.xopp`), dejando lista la pantalla de diagnóstico de Fase 0B para calibrar el lápiz el mismo día que llegue.

---

## 2. Diagnóstico del Sistema Actual (`conexion`)

El repositorio actual (`c:\Users\USUARio\Documents\conexion`) ya tiene un ecosistema funcional y bien estructurado en dos plataformas:

### Lado Windows (`conexion/`, Python 3.14 + Tkinter + SQLite FTS5)
| Archivo | Rol actual | Evolución prevista |
|---|---|---|
| `conexion/escritorio.py` | Explorador visual de apuntes (mosaico por materias, meses, recientes, búsqueda, panel de detalle y estado del portapapeles). | Mostrar notas `.xopp` + `.pdf` agrupadas como un solo apunte (abrir PDF rápido o abrir `.xopp` en Xournal++). |
| `conexion/servidor.py` | Servidor HTTP `:8787` con autenticación `X-Clave`, `/api/subir`, `/api/materias`, `/api/estado`, `/api/buscar`, `/archivo/<id>`, `/api/portapapeles`. | Añadir soporte de actualización por `X-Doc-Id` + `X-Rol` (`xopp`/`pdf`/`bgpdf`), consulta de metadatos/versiones para sincronización bidireccional y opcionalmente imágenes en `/api/portapapeles`. |
| `conexion/ingesta.py` | Vigila `Entrada/` y `Apuntes-tableta/` (Drive), deduplica por SHA-256 y archiva en `Clases/<Materia>/<YYYY-MM>/`. | Reconocer `.xopp` y `.bg.pdf`, y **reemplazar/actualizar en sitio** cuando llega una versión más reciente del mismo `doc_id` en lugar de crear `Nota-2.pdf`. |
| `conexion/almacen.py` | Índice SQLite + FTS5 local (`indice.sqlite3`). | Añadir `doc_id`, vinculación `.xopp`/`.pdf` y marca de tiempo de modificación para detectar ediciones hechas desde Xournal++ en Windows. |
| `conexion/miniaturas.py` | Genera PNG de vista previa con Windows (`System.Drawing` / `Windows.Data.Pdf`). | Extraer directamente el `<preview>` Base64 de archivos `.xopp` (instantáneo, sin lanzar PowerShell) o usar el PDF hermano. |
| `conexion/portapapeles.py` | Portapapeles compartido en memoria vía `user32`. | Mantener texto y añadir soporte opcional de capturas/imágenes (`CF_DIB` / PNG) para pegar directo en el lienzo de la tableta. |
| `conexion.toml` | Configuración portable (materias, rutas `auto`, puerto, clave). | Fuente maestra de materias que la tableta sigue consumiendo por `/api/materias`. |

### Lado Android actual (`tableta/`, Java + Gradle 9.1 / AGP 9.0.1, `minSdk 24`, `compileSdk 36`)
| Archivo | Rol actual | Cómo se integra en la nueva app |
|---|---|---|
| `Envio.java` | Cola persistente (`files/cola/`) multi-destino (`pc1`, `pc2`, `drive`) con reintento automático. | **Se conserva y evoluciona** como motor de sincronización (añadiendo envío de lote `.xopp` + `.pdf` + `.bg.pdf` con `doc_id` para actualización). |
| `Drive.java` | Subida directa a Drive vía OAuth2 loopback (`127.0.0.1`) con alcance mínimo `drive.file`, sin Play Services. | **Se conserva y amplía** con actualización in-place (`PATCH` por `fileId` guardado) para no duplicar archivos en `Apuntes-tableta/`. |
| `Portapapeles.java`, `ServicioPortapapeles.java`, `EnviarPortapapelesActivity.java` | Portapapeles compartido bidireccional con servicio en primer plano y notificación fija. | **Se conserva intacto** y se conecta al editor para poder pegar texto (y luego imágenes) directamente al lienzo. |
| `CompartirActivity.java` | Recibe PDFs/imágenes compartidos desde otras apps y elige materia. | **Se conserva y amplía**: al recibir un PDF/imagen permite elegir entre *"Importar para anotar en cuaderno"* o *"Archivar directo a PC/Drive"*. |
| `MainActivity.java` | Pantalla actual de ajustes (PC1, PC2, clave, Drive, portapapeles, cola, registro de fallos). | Pasa a ser el módulo de **Ajustes y Conexión** dentro de la nueva app (manteniendo el registro de fallos sin cable). |

### Nota sobre el entorno de compilación en esta PC
- Instalado actualmente: **JDK 21 / JDK 25**, **Gradle 9.1.0**, **`adb`** (platform-tools), **Python 3.14**, **Node.js**, **Xournal++ 1.3.8**.
- Pendiente antes de compilar Android en este equipo: instalar/ubicar el **Android SDK** (actualmente `tableta/local.properties` apunta a `C:/Users/USUARio/AppData/Local/Android/Sdk`, carpeta que aún no existe en esta PC).

---

## 3. Perfil del Hardware y Uso Real Observado

### Hardware objetivo: Honor Pad 9 + Honor Choice Pencil *(calibrado empíricamente el 2026-12-31 en `F3.1`)*
- **Pantalla:** 12.1", IPS 2.5K (**2560 × 1600**, ~249 PPI, `density = 1.80` → `1422 × 889 dp`), modos soportados **60 / 90 / 120 Hz** (presupuesto de renderizado a 120 Hz: **8.3 ms por frame**).
- **SoC / OS:** Qualcomm Snapdragon 6 Gen 1, MagicOS (**Android 14 / API 34**, modelo `HEY2-W09`).
- **Lápiz (Honor Choice Pencil — HPP 3.1 + Bluetooth 5.1) — Hallazgos empíricos reales (`PerfilHonorChoicePencil.kt`):**
  - **Digitalizador:** `honor,ts_pen` (`Sources: KEYBOARD | TOUCHSCREEN | STYLUS | BLUETOOTH_STYLUS`, hardware `0..4096` niveles).
  - **Tasa real de muestreo:** **`217 Hz` sostenidos / `246 Hz` pico** (`historySize` hasta `25` por evento).
  - **Presión real medida (`n = 4,000` muestras):** rango `0.0049 .. 0.9993` (`p10 = 0.0261`, `p25 = 0.0684`, `p50 = 0.1348`, `p75 = 0.4741`, `p90 = 0.9976`). Sensor blando en el tramo inicial; calibrado con **`gamma = 0.58`**, rango `0.005..0.98`, multiplicador `0.54x..1.42x` y suavizado EMA `0.24` (respaldo universal `CURVA_ESTANDAR_UNIVERSAL` para cualquier otro lápiz activo Android 7.0+).
  - **Inclinación y Hover:** `AXIS_TILT` real hasta **`81.5°`** (`0..1.571 rad`), `AXIS_ORIENTATION` completo (`-π..+π rad`), y eventos **Hover activos** (`ACTION_HOVER_ENTER/MOVE/EXIT`, `AXIS_DISTANCE = 0.0`), disparando la barrera anticipada de `FiltroRechazoPalma`.
  - **Doble toque físico (SIN Honor Pen Kit):** el lápiz Bluetooth se registra como `HONOR CHOICE Pencil Keyboard` (`vendor=0x09c6`, `product=0x2504`, `Classes: KEYBOARD | EXTERNAL_STYLUS | EXTERNAL`) y emite un **`KeyEvent` estándar Android** (`KEY_DOWN` + `KEY_UP`, ~45–55 ms, `repeatCount = 0`) con **`keyCode = 755`** (`scanCode = 240`). Mapeado vía APIs 100 % estándar (junto a `KEYCODE_STYLUS_BUTTON_PRIMARY/SECONDARY/TAIL` y `MotionEvent.BUTTON_STYLUS_*`) a acción configurable en el Editor (defecto: **Alternar Borrador ↔ Herramienta anterior**; opciones: *Borrador / Barra / Deshacer / Off*).
  - **Rechazo de palma:** el firmware suprime dedos simultáneos mientras el stylus está activo (`dedos simultáneos = 0`), y la palma suelta alcanza `65.8 px` (`36.6 dp`), coincidiendo con `FiltroRechazoPalma` (`36 dp`). `TOOL_TYPE_STYLUS` escribe/borra; `TOOL_TYPE_FINGER` navega/zoom/gestos (deshacer con 2 dedos, rehacer con 3), con `touchDrawing` desactivado por defecto.

### Hallazgos del Xournal++ 1.3.8 local del usuario
Al inspeccionar `C:\Program Files\Xournal++` y `C:\Users\USUARio\AppData\Local\xournalpp\settings.xml` + archivos `.xopp` reales del usuario (`2026-12-09-Nota-17-04.xopp` y `metadata/`):
- **Versión exacta de referencia:** `xournalpp 1.3.8`, formato **`fileversion="4"`**.
- **Densidad real de sus notas:** Un cuaderno real de 8 páginas tiene **6,713 trazos** (más de **2,000 trazos en una sola página**) y **17 imágenes PNG embebidas** (`<image>`).
- **Estilo de escritura habitual:**
  - Zoom muy alto al escribir (**`4.7x` a `6.0x`** registrado en `metadata/`).
  - Trazo fino (`width="0.85"`, tamaño `THIN`) sobre hojas A4 (`595.28 × 841.89 pt`) cuadriculadas (`graph`) o rayadas (`lined`).
  - Borrador configurado en modo **`deleteStroke`** (borrar trazo completo al tocarlo).
  - Paleta habitual: `xournal.gpl` (11 colores clásicos + selector libre).
- **Implicaciones técnicas obligatorias:**
  1. **Renderizado en tiles vectoriales dependientes del nivel de zoom:** Al escribir a `5x`–`6x`, cachear una página entera en un solo bitmap explotaría la memoria o se vería borroso. Hay que renderizar por **teselas (tiles)** visibles a la resolución del zoom actual.
  2. **Índice espacial por página (Grid / R-tree):** Con 2,000+ trazos por página, el borrador `deleteStroke`, el borrador `standard` y el lazo deben consultar solo los trazos cercanos al puntero para mantener 120 fps constantes.
  3. **Imágenes como ciudadano de primera clase:** Pegar, recortar, redimensionar y mover imágenes rápido es clave por el alto uso observado (17 imágenes en un apunte).

---

## 4. Arquitectura y Stack Técnico Acordado

### Decisiones cerradas
1. **Android nativo en Kotlin** evolucionando el proyecto `tableta/` (interoperabilidad 100% directa con el código Java existente de `Envio`, `Drive` y `Portapapeles`).
2. **Librerías Jetpack modernas permitidas** (acordado con el usuario):
   - **Tinta y baja latencia:** `androidx.ink` (`1.0.0+`) y/o `androidx.graphics:graphics-core` (`GLFrontBufferedRenderer`) + `androidx.input:input-motionprediction` (`MotionPredictor`).
   - **UI:** Jetpack Compose (para biblioteca, paneles, ajustes y herramientas) + vista dedicada de lienzo de alto rendimiento (`SurfaceView` / `InProgressStrokesView` / front-buffer) para la zona de dibujo.
   - **Persistencia local:** Room (SQLite + FTS) para biblioteca/catálogo/metadatos + almacenamiento local de cuadernos con autoguardado incremental rápido.
   - **PDF:**
     - Visualización de fondos PDF: `android.graphics.pdf.PdfRenderer` (nativo y rápido) o Pdfium si se requiere extracción/selección de texto de PDF.
     - Exportación PDF vectorial: `android.graphics.pdf.PdfDocument` para cuadernos sin PDF base, y **PDFBox-Android** (o motor equivalente de manipulación vectorial) para **anotar sobre PDFs existentes preservando el texto vectorial original del PDF base** sin rasterizarlo.

### Separación de capas (Arquitectura Limpia)
```text
┌────────────────────────────────────────────────────────────────────┐
│  CAPA UI (Jetpack Compose + Vista Lienzo)  ← DISEÑO A DEFINIR      │
│  Biblioteca Apuntes · Editor · Ajustes/Sync · Receptor Compartir   │
├────────────────────────────────────────────────────────────────────┤
│  MOTOR DE LIENZO Y ENTRADA (120 Hz / Baja Latencia)                │
│  · Entrada Stylus (MotionEvent histórico, presión, tilt, botón)    │
│  · Tinta Húmeda (front-buffer + MotionPredictor)                   │
│  · Tinta Seca (caché por tiles vectoriales + índice espacial)      │
│  · Gestor de herramientas (Pen, Eraser, Select, Shapes, Spacer...) │
├────────────────────────────────────────────────────────────────────┤
│  MODELO DE DOCUMENTO (1:1 con Xournal++ fileversion="4")           │
│  Documento → Páginas → Fondo + Capas → Trazos / Imágenes / Texto / │
│  LaTeX / Audio + Historial Undo/Redo por comandos                  │
├────────────────────────────────────────────────────────────────────┤
│  PERSISTENCIA, FORMATOS Y SINCRONIZACIÓN                           │
│  · Codec .xopp (XML + GZIP + <preview> + domain="attach" bg.pdf)   │
│  · Exportador PDF vectorial (hojas limpias y PDF anotado)          │
│  · Journal de autoguardado local + Catálogo Room/SQLite            │
│  · Motor de Transferencia: Envio + Drive + Portapapeles (existente)│
└────────────────────────────────────────────────────────────────────┘
```

> **Por qué un Modelo de Documento propio (desacoplado de Jetpack Ink):**
> Aunque usemos Jetpack Ink / `MotionPredictor` / `GLFrontBufferedRenderer` para lograr la mínima latencia de tinta húmeda en la Honor Pad 9, el modelo persistente y las operaciones de edición (borrador por segmento, espacio vertical, formas geométricas, capas, orden Z, estilos discontinuos y lectura/escritura exacta de `.xopp`) viven sobre nuestro **modelo de documento 1:1 con Xournal++**. Esto garantiza 100% de fidelidad al abrir y editar archivos entre Android y Xournal++ 1.3.8 en Windows.

---

## 5. Especificación Funcional: Clon de Xournal++ 1.3.8

Todas las funcionalidades extraídas de la instalación local de **Xournal++ 1.3.8** (`mainmenubar.xml`, `toolbar.ini`, `pagetemplates.ini`, `settings.xml`, `palettes/`), clasificadas por fase de implementación:

### 5.1 Herramientas de escritura y trazado
| Funcionalidad Xournal++ 1.3.8 | Especificación técnica | Fase |
|---|---|---|
| **Bolígrafo (`pen`)** | 5 grosores estándar en puntos (`0.42`, `0.85`, `1.41`, `2.26`, `5.67 pt`) + grosor personalizado; 4 estilos de línea (`plain`, `dash`, `dashdot`, `dot`); `capStyle="round"`; relleno opcional (`fill`) con opacidad (`fillAlpha`); sensibilidad a presión configurable (activar/desactivar, mínimo, multiplicador). | Fase 1 |
| **Paletas de color** | Paleta clásica `xournal.gpl` (11 colores), paleta `xournalpp.gpl`, selector libre RGB/HEX y favoritos personalizables. | Fase 1 |
| **Resaltador (`highlighter`)** | 5 grosores amplios, mezcla traslúcida que no tapa el texto negro ni el PDF de fondo (multiply/underlay), relleno opcional + opacidad. | Fase 1 |
| **Borrador (`eraser`)** | 5 grosores y los **3 modos completos**: (1) `deleteStroke` (borra trazo entero — predeterminado del usuario), (2) `standard` (parte y borra segmentos del trazo), (3) `whiteout` (cubre con color del fondo). | Fase 1 |
| **Estabilizador de trazo** | Suavizado configurable en tiempo real (promedio / zona muerta / inercia con detección de cúspides) para letra limpia en cristal. | Fase 2 |
| **Herramienta Mano (`hand`) y gestos** | Navegación y zoom fluido; en tableta los dedos actúan como mano/zoom automáticamente sin cambiar de herramienta cuando el lápiz está activo. | Fase 1 |
| **Puntero láser (`laserPointerPen` / `Highlighter`)** | Trazo temporal que se desvanece tras N ms (500 ms por defecto) sin guardarse en el documento. | Fase 3 |

### 5.2 Formas geométricas, precisión y reglas interactivas
| Funcionalidad Xournal++ 1.3.8 | Especificación técnica | Fase |
|---|---|---|
| **Recta (`Ruler` / Draw Line)** | Trazo perfectamente recto entre punto inicial y final (se guarda como `<stroke>` estándar). | Fase 1 |
| **Rectángulo, Elipse/Círculo, Flecha simple, Doble flecha** | Dibujo interactivo con vista previa en vivo, soporte de relleno y estilos de línea. | Fase 2 |
| **Sistema de coordenadas (`drawCoordinateSystem`)** | Ejes cartesianos X/Y con flechas (clave para Cálculo, Estadística y Discretas). | Fase 2 |
| **Spline / Curva Bézier (`drawSpline`)** | Curvas suaves editables por nodos y manejadores tangentes. | Fase 2 |
| **Reconocedor de formas (`shapeRecognizer`)** | Convierte trazos a mano alzada en rectas, polígonos, rectángulos, círculos/elipses y flechas. | Fase 2 |
| **Ajuste a cuadrícula (`gridSnapping`) y rotación (`rotationSnapping`)** | Imán a intersecciones de cuadrícula (tamaño y tolerancia configurables) y ángulos notables (15°/45°/90°). | Fase 2 |
| **Regla recta, Escuadra y Compás (`straightRuler`, `setsquare`, `compass`)** | Instrumentos geométricos manipulables sobre el lienzo con 2 dedos/lápiz para trazar arcos, circunferencias y líneas con medida/ángulo. | Fase 2 |

### 5.3 Selección, edición y objetos enriquecidos
| Funcionalidad Xournal++ 1.3.8 | Especificación técnica | Fase |
|---|---|---|
| **Deshacer / Rehacer (`undo` / `redo`)** | Pila profunda de comandos (trazos, borrados, transformaciones, páginas, capas) + gestos rápidos táctiles. | Fase 1 |
| **Imágenes (`<image>`)** | Insertar desde galería, cámara, compartir o portapapeles compartido; mover, escalar, rotar, recortar; embebidas como PNG Base64 en `.xopp`. | Fase 1 (básico) / Fase 2 (recorte/rotación) |
| **Selección rectangular y por lazo (`selectRect`, `selectRegion`)** | Seleccionar trazos/imágenes/texto; mover, escalar, rotar, cambiar color/grosor/estilo, cortar/copiar/pegar, duplicar, borrar. | Fase 2 |
| **Selección multicapa y por objeto (`selectMultiLayer*`, `selectObject`)** | Seleccionar elementos atravesando capas o tocando un objeto individual. | Fase 2 |
| **Orden Z y movimiento entre capas** | Traer al frente, subir, bajar, enviar atrás; mover selección a capa superior o inferior. | Fase 2 |
| **Espacio vertical (`verticalSpace`)** | Arrastrar una línea horizontal para abrir o cerrar espacio vertical desplazando todo lo que está debajo (y opcionalmente empujar a página nueva). | Fase 2 |
| **Cuadros de texto (`<text>`)** | Texto tipográfico editable con fuente, tamaño y color (compatible con `<text font="..." size="..." x="..." y="..." color="...">`). | Fase 2 |
| **Selección de texto en PDF (`selectPdfTextLinear`, `selectPdfTextRect`)** | Seleccionar, copiar y subrayar/resaltar texto nativo de PDFs de fondo. | Fase 2 |
| **Fórmulas LaTeX (`<teximage>`)** | Editor y renderizado offline en la tableta (KaTeX/MathJax/TeX a SVG/PNG) guardando el código fuente en `<teximage text="...">` para que Xournal++ en Windows también lo reconozca y edite. | Fase 3 |
| **Audio sincronizado (`<audio>` / `playObject`)** | Grabar audio durante la clase enlazado por timestamp (`ts`, `fn`) a los trazos y reproducir al tocar un apunte. | Fase 3 |

### 5.4 Páginas, plantillas, PDFs, capas y vista
| Funcionalidad Xournal++ 1.3.8 | Especificación técnica | Fase |
|---|---|---|
| **Plantillas de papel (`pagetemplates.ini`)** | `plain`, `ruled`, `lined` (margen izquierdo y margen derecho `m1=-72`), `graph`, `graph` con borde (`m1=40,rm=1`), `graph` borde + negrita cada 5 (`m1=20,rm=1,bli=5,blw=1`), `dotted`, `isodotted`, `isograph`, `staves` (pentagramas) + color de papel libre y configuración de espaciado. | Fase 1 (esenciales) / Fase 2 (todas + config avanzada) |
| **Tamaño y plantilla por defecto** | A4 (`595.28 × 841.89 pt`), Carta, Legal, personalizado, vertical/horizontal, copiar ajustes de última página y auto-añadir página al final (`emptyLastPageAppend`). | Fase 1 |
| **Anotar PDF (`annotate-pdf`)** | Abrir PDF como fondo multipágina, intercalar páginas nuevas entre páginas del PDF, añadir páginas de otro PDF (`append-new-pdf-pages`), exportar PDF final con anotaciones vectoriales. | Fase 1 |
| **Gestión de páginas** | Nueva antes/después/al final, duplicar, borrar, reordenar, ir a página, saltar a siguiente/anterior página anotada, miniaturas de páginas, índice/marcadores de PDF. | Fase 1 (básico) / Fase 2 (completo) |
| **Capas (`<layer>`)** | Crear capa arriba/abajo, renombrar, ocultar/mostrar (incluido ocultar fondo), borrar, fusionar hacia abajo (`merge-down`), cambiar capa activa. | Fase 2 |
| **Modos de vista y navegación** | Zoom continuo (`0.25x` hasta `8x+`), ajustar a ancho/página/100%, 1 columna, páginas emparejadas (doble hoja), rejilla de columnas/filas, desplazamiento horizontal/vertical, pantalla completa, modo presentación. | Fase 1 (zoom/1 col/fullscreen) / Fase 2 (resto) |
| **Recoloración / Modo oscuro inteligente (`recolor`)** | Adapta visualmente hojas claras y PDFs a tema oscuro para descansar la vista en clase **sin alterar los colores reales guardados/exportados**. | Fase 2 |
| **Autoguardado** | Guardado automático continuo sin perder trazos ante cierres o batería baja. | Fase 1 |

---

## 6. App Todo-en-Uno: Integración de `Apuntes` y Sincronización

### 6.1 Centro de Apuntes integrado en la tableta
La app no abre solo un lienzo vacío; su pantalla de inicio es tu **gestor completo de apuntes**, equivalente móvil de [escritorio.py](file:///C:/Users/USUARio/Documents/conexion/conexion/escritorio.py):
- **Organización por Materias y Meses:** Toma la lista de materias y nombres cortos directamente de la PC (`/api/materias`, con caché offline y respaldo por defecto).
- **Sección de Recientes y Buscador unificado:** Filtra por título, materia, etiquetas, texto y fecha.
- **Acceso unificado sin cambiar de app:**
  - **Cuadernos editables locales (`.xopp`)**: toque directo para abrir en el editor.
  - **PDFs e imágenes locales o compartidos**: abrir en modo lectura rápida o convertir con 1 toque en cuaderno anotable.
  - **Explorador del archivo de la PC (en la misma Wi-Fi):** consultar `/api/buscar` y abrir/descargar cualquier PDF, foto o `.xopp` archivado en tu PC directamente dentro de la app.
- **Etiquetas, renombrado y cambio de materia** sincronizados.
- **Panel de Conexión y Utilidades:** ajustes de `PC1`, `PC2`, `Clave`, `Google Drive`, estado de cola pendiente y control de **Portapapeles compartido** (preservando todo lo que ya funciona en [MainActivity.java](file:///C:/Users/USUARio/Documents/conexion/tableta/app/src/main/java/com/conexion/apuntes/MainActivity.java)).
- **Receptor de Compartir (`CompartirActivity`):** Al compartir un PDF o imagen desde Drive/Classroom/WhatsApp/Cámara, permite:
  1. **Importar para anotar** (abre o crea un cuaderno en la materia elegida), o
  2. **Enviar directo a PC/Drive** (flujo clásico ya existente).

### 6.2 Formato Dual (`.xopp` + `.pdf`) y Actualización Sin Duplicados

#### Compatibilidad exacta con Xournal++ 1.3.8 (`fileversion="4"`)
- **Archivo editable:** `<nombre>.xopp` (XML UTF-8 comprimido en GZIP):
  - Raíz: `<xournal creator="Apuntes-Android (xopp v4)" fileversion="4">`.
  - Incluye `<preview>` (miniatura PNG Base64 de la página 1) para vista previa instantánea tanto en la tableta como en Windows.
  - Trazos con presión variable codificados en el atributo `width="base w1 w2 ... w_{n-1}"` exactamente como espera Xournal++ 1.3.8.
  - **Portabilidad de PDFs de fondo entre Android y Windows:** cuando un cuaderno anota un PDF, se usa **`domain="attach"`** (`<background type="pdf" domain="attach" filename="<nombre>.xopp.bg.pdf" pageno="N"/>`) y se sincroniza el archivo hermano `<nombre>.xopp.bg.pdf` en la misma carpeta. Así, al abrir el `.xopp` en Xournal++ en Windows, encuentra el PDF de fondo automáticamente sin pedir re-vincular rutas rotas.
- **Archivo de lectura universal:** `<nombre>.pdf` (exportado vectorial, con páginas base + trazos/imágenes/texto superpuestos).

#### Protocolo de actualización sin duplicados (Tableta → PC1 / PC2 / Drive)
Cada cuaderno recibe un **`doc_id`** único e inmutable (ej. UUID corto de 12 caracteres) al crearse:

1. **Hacia PC1 y PC2 (`servidor.py` + `ingesta.py` + `almacen.py`):**
   - `Envio.java` envía el paquete del cuaderno (`.xopp`, `.pdf` y, si aplica, `.xopp.bg.pdf`) añadiendo cabeceras:
     - `X-Doc-Id`: UUID estable del cuaderno.
     - `X-Rol`: `xopp` | `pdf` | `bgpdf`.
     - `X-Modificado`: timestamp ISO-8601 UTC de la última edición.
   - `almacen.py` guarda `doc_id` y agrupa el `.xopp` y su `.pdf` como artefactos de la misma nota.
   - Cuando llega una versión nueva del mismo `doc_id`, `ingesta.py` **actualiza/reemplaza en sitio** el `.xopp` y `.pdf` en `Clases/<Materia>/<YYYY-MM>/` (actualizando título/materia si cambiaron) en lugar de crear copias `-2`, `-3`, y regenera la miniatura.
   - *Seguridad:* nunca se borran datos a la ligera; opcionalmente se puede mantener un respaldo rotativo simple o confiar en el historial de versiones de Google Drive.

2. **Hacia Google Drive directo (`Drive.java`):**
   - Para evitar duplicados cuando las PCs están apagadas, `Drive.java` guarda en la base local el `drive_file_id` de cada archivo subido por `doc_id + rol`.
   - En envíos posteriores del mismo cuaderno, en lugar de `POST` (crear archivo nuevo), hace `PATCH` (`https://www.googleapis.com/upload/drive/v3/files/<fileId>?uploadType=multipart`) actualizando el mismo archivo (y si cambió de materia, mueve su `parent`).
   - En los metadatos/propiedades de Drive (`appProperties: { doc_id, rol }`) o en un pequeño manifiesto sidecar viaja el `doc_id` para que la PC, al recogerlo desde `Apuntes-tableta/`, también actualice en sitio sin duplicar.

3. **Edición bidireccional (Xournal++ en Windows → Tableta, Fase 3):**
   - Si abres un `.xopp` en tu PC con Xournal++ 1.3.8 y lo editas, su huella SHA-256 y `mtime` cambian en disco.
   - La app de la tableta consulta `/api/notas` (o `/api/nota/<doc_id>/meta`) al conectarse a la PC: si la versión de la PC es más reciente y la tableta no tiene cambios locales pendientes, descarga el `.xopp` actualizado; si ambos cambiaron sin sincronizar, conserva copia de conflicto para no perder ni un trazo.

### 6.3 Mejora del Portapapeles Compartido
- **Actual (conservado):** texto instantáneo PC → Tableta y 1 toque Tableta → PC.
- **Extensión planificada (Fase 2):** soporte de **imágenes** (capturas de pantalla hechas con `Win+Shift+S` en la PC → botón *Pegar imagen de PC* dentro del editor de la tableta para insertarla directo como `<image>` en la página actual). Esto potencia directamente el flujo real observado (17 imágenes en una nota).

---

## 7. Roadmap de Implementación y Checklist

### Fase -1 — Análisis y Especificación *(Completada)*
- [x] Análisis completo de `conexion` (Windows) y `tableta` (Android).
- [x] Inspección de la instalación local de Xournal++ 1.3.8, configuración y archivos `.xopp` reales.
- [x] Definición de arquitectura, formato dual `.xopp` + `.pdf`, actualización sin duplicados y documento maestro (`PLAN_CLON_XOURNAL.md`).

### Fase 0A — Diseño Visual y UX *(Completada y aprobada 1:1)*
- [x] Identidad visual **«Papel Calmo»** (estética minimalista Apple, Papel Cálido `#FAF8F4` y Noche Mate `#1B1C20`, cristal translúcido con blur real `26dp`).
- [x] Editor aprobado: Isla Compacta Apple con miniaturas y salto rápido `⇄`, cápsula derecha silenciosa, micro-píldora inferior sin texto, **barra desplegable al mantener la punta quieta (`~460 ms`)** con descarte del punto temporal y botón de anclaje `📌`.
- [x] Instrumentos geométricos de Xournal++ 1.3.8 (**Regla recta**, **Escuadra**, **Compás**) con **manipulación 100% directa sobre el instrumento** (manijas `↻`, extremos extensibles `|`, escala `↕`, radio `↔`, trazado directo al borde — sin barritas externas).
- [x] Pantallas completas aprobadas de **Biblioteca Apuntes** y **Transferencia, Destinos y Portapapeles**.
- [x] Maqueta offline fiel guardada en `diseno/maqueta_papel_calmo.html` y especificación exacta 1:1 en `diseno/ESPECIFICACION_DISENO.md`.

### Fase 0B — Entorno de Compilación + Calibración del Honor Choice Pencil *(Completada)*
- [x] Instalar/configurar Android SDK en esta PC y validar compilación de `tableta/` + instalación por `adb` en la Honor Pad 9.
- [x] Construir pantalla de diagnóstico de lápiz e inspeccionar en hardware real (`F3.1`):
  - Rango efectivo (`0.0049..0.9993`, `p50=0.1348`) y curva calibrada (`gamma=0.58`, `0.54x..1.42x`, EMA `0.24`).
  - Valores reales de `AXIS_TILT` (hasta `81.5°`) / `AXIS_ORIENTATION` (`-π..+π`) + Hover activo.
  - Tasa real de muestreo (`217 Hz` sostenidos / `246 Hz` pico, `historySize` hasta `25`) + `MotionPredictor`.
  - Evento exacto del doble toque en MagicOS: `KeyEvent` estándar `keyCode=755` (`scanCode=240`) desde `HONOR CHOICE Pencil Keyboard` (0 dependencias Honor Pen Kit; mapeado junto a `KEYCODE_STYLUS_BUTTON_*` y `MotionEvent.BUTTON_STYLUS_*`).

### Fase 1 — Base Arquitectónica y MVP Usable en Clase
- [ ] Configurar Kotlin, Compose, Room y librerías Jetpack (`androidx.ink` / `graphics-core`, `input-motionprediction`, PDF) en `tableta/` manteniendo el código Java existente integrado.
- [ ] Implementar modelo de documento 1:1 con `.xopp` v4 + codec lectura/escritura `.xopp` (con `<preview>` y `domain="attach"` para PDF) + autoguardado local incremental.
- [ ] Implementar motor de lienzo a 120 Hz: tinta húmeda front-buffer, tinta seca por tiles vectoriales, índice espacial, rechazo de palma estricto, zoom hasta `8x+`.
- [ ] Implementar herramientas MVP: Bolígrafo (grosores, colores, estilos, presión), Resaltador, Borrador (`deleteStroke`, `standard`, `whiteout`), Recta, Deshacer/Rehacer, Imágenes básicas, Plantillas esenciales, Gestión básica de páginas y Anotar PDF.
- [ ] Implementar exportación PDF vectorial (cuaderno limpio y PDF anotado).
- [ ] Implementar Biblioteca de Apuntes todo-en-uno + Ajustes + Portapapeles + `CompartirActivity` ampliada.
- [ ] Actualizar backend Windows (`almacen.py`, `servidor.py`, `ingesta.py`, `miniaturas.py`, `escritorio.py`) y `Envio.java` / `Drive.java` para formato dual (`.xopp` + `.pdf`) y actualización sin duplicados por `doc_id`.

### Fase 2 — Paridad Funcional Completa de Xournal++
- [ ] Selección (rectángulo, lazo, objeto, multicapa) con mover/escalar/rotar/recolorear/copiar/pegar y orden Z.
- [ ] Herramienta de espacio vertical (`verticalSpace`).
- [ ] Formas geométricas completas (rectángulo, elipse, flecha, doble flecha, ejes cartesianos, spline, reconocedor de formas) + Grid/Rotation Snapping.
- [ ] Regla recta, Escuadra y Compás interactivos.
- [ ] Capas por página (crear, ocultar, renombrar, fusionar, mover selección entre capas) y gestión avanzada de páginas (reordenar, emparejadas, columnas/filas, vista miniaturas, índice PDF).
- [ ] Cuadros de texto (`<text>`), selección/subrayado de texto en PDF, estabilizador de trazo y recoloración modo oscuro inteligente.
- [ ] Todas las plantillas de `pagetemplates.ini` (incluidas isométricas, bordes con negrita cada 5 y pentagramas).
- [ ] Extensión de portapapeles compartido para **imágenes** (PC → lienzo).

### Fase 3 — Extras Avanzados y Sincronización Bidireccional
- [ ] Fórmulas LaTeX offline (`<teximage>`) compatibles con Xournal++ en Windows.
- [ ] Puntero láser y modo presentación.
- [ ] Audio sincronizado con trazos (`<audio>` / `playObject`).
- [ ] Sincronización bidireccional completa Tableta ↔ Xournal++ en Windows (descarga de cambios hechos en PC y manejo seguro de conflictos).

---

## 8. Guía Rápida de Continuidad para Futuros Chats

Si retomas este proyecto en una nueva conversación:
1. Lee estos archivos antes de proponer o escribir código:
   - **`PLAN_EJECUCION.md` (PRIORITARIO — contiene el prompt obligatorio de control por fases, checklist vivo y regla estricta del 100% antes de pasar de fase)**
   - `PLAN_CLON_XOURNAL.md` (arquitectura y catálogo de referencia)
   - `diseno/ESPECIFICACION_DISENO.md` (tokens exactos, medidas, gestos y regla de fidelidad 1:1)
   - `diseno/maqueta_papel_calmo.html` (referencia visual interactiva oficial offline)
   - y `README.md` para el funcionamiento actual de `conexion`.
2. **Decisiones ya cerradas (no volver a preguntar):**
   - Plataforma objetivo exclusiva: **Honor Pad 9 + Honor Choice Pencil**.
   - Formato: **`.xopp` editable** (compatible con Xournal++ 1.3.8 en Windows) **+ `.pdf` vectorial**, con **actualización sin duplicados** al reenviar notas editadas.
   - Stack Android: **Kotlin + librerías Jetpack** (baja latencia / Ink / MotionPredictor / Compose / Room) integrado sobre `tableta/`, reutilizando `Envio`, `Drive` y `Portapapeles`.
   - App **todo-en-uno** (editor + biblioteca/gestor de apuntes + transferencia + portapapeles).
   - **Diseño visual CERRADO al 100% («Papel Calmo»):** replicar **exactamente 1:1** `diseno/maqueta_papel_calmo.html` y `diseno/ESPECIFICACION_DISENO.md`. No usar componentes genéricos de Material 3 ni poner barritas externas para girar/trazar las reglas.
3. Revisa el checklist de la **Sección 7** para saber exactamente en qué fase continuar.
