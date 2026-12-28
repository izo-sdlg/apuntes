# Especificación de Diseño UI/UX 1:1 — «Papel Calmo» (Honor Pad 9)

> **DIRECTIVA ESTRICTA DE FIDELIDAD (PARA TODOS LOS FUTUROS CHATS E IMPLEMENTACIONES):**
> Esta especificación define el **diseño visual exacto e innegociable** aprobado por el usuario, calibrado específicamente para la pantalla real de la **Honor Pad 9 (12.1", `2560 × 1600 px @ 288 dpi`, `density = 1.8` → `1422 × 889 dp` en Horizontal / `889 × 1422 dp` en Vertical)**.
> **NO** implementar «algo parecido» con componentes genéricos de Material 3 (`TopAppBar`, `NavigationRail`, `FloatingActionButton` opaco de Material, tarjetas por defecto ni diálogos estándar).
> La app final en **Jetpack Compose + Canvas** debe verse y sentirse **idéntica 1:1** a la referencia interactiva guardada en [`diseno/maqueta_papel_calmo.html`](maqueta_papel_calmo.html), en **Modo Papel Cálido (Día)** y **Modo Noche Mate (Oscuro)**, tanto en **Horizontal (`16:10`)** como en **Vertical (`10:16`)**.

---

## 1. Sistema de Tokens Visuales Exactos

### 1.1 Paleta de Colores (Kotlin / Jetpack Compose)

| Token | Papel Cálido (Light) | Kotlin `Color(...)` Light | Noche Mate (Dark) | Kotlin `Color(...)` Dark | Uso exacto |
|---|---|---|---|---|---|
| `desk` | `#EBE8E1` | `Color(0xFFEBE8E1)` | `#111214` | `Color(0xFF111214)` | Fondo exterior del lienzo, fondo principal de Biblioteca y Sync |
| `paper` | `#FAF8F4` | `Color(0xFFFAF8F4)` | `#1B1C20` | `Color(0xFF1B1C20)` | Hoja de papel (recolor inteligente en oscuro sin alterar PDF/xopp) |
| `paperAlt` | `#F3EFE7` | `Color(0xFFF3EFE7)` | `#23252B` | `Color(0xFF23252B)` | Filas internas en Sync, contenedores secundarios |
| `grid` | `#E4E0D8` | `Color(0xFFE4E0D8)` | `#282B32` | `Color(0xFF282B32)` | Cuadrícula (`graph`), renglones (`lined`/`ruled`), puntos (`dotted`) |
| `margin` | `#E5B5B5` | `Color(0xFFE5B5B5)` | `#543539` | `Color(0xFF543539)` | Línea vertical de margen en plantilla `lined` |
| `ink` | `#1D1F24` | `Color(0xFF1D1F24)` | `#EAE8E3` | `Color(0xFFEAE8E3)` | Texto principal, iconos activos/primarios, tinta por defecto |
| `muted` | `#73767C` | `Color(0xFF73767C)` | `#8E929B` | `Color(0xFF8E929B)` | Texto secundario, subtítulos, iconos silenciosos (`⇄`, `📌`, `⌄`) |
| `sidebar` | `#F4F2EC` | `Color(0xFFF4F2EC)` | `#16171B` | `Color(0xFF16171B)` | Sidebar de Biblioteca y cabecera de Transferencia |
| `card` | `#FCFBF8` | `Color(0xFFFCFBF8)` | `#212328` | `Color(0xFF212328)` | Tarjetas de cuadernos, tarjeta PC+Drive, controles segmentados activos |
| `rowHover` | `rgba(29,31,36,0.048)` | `Color(0x0C1D1F24)` | `rgba(255,255,255,0.06)` | `Color(0x0FFFFFFF)` | Fondo suave de fila activa en menú Apple, fondo de segmented controls |
| `border` | `rgba(29,31,36,0.09)` | `Color(0x171D1F24)` | `rgba(255,255,255,0.09)` | `Color(0x17FFFFFF)` | Todos los bordes hairline (`1dp` o `0.5dp`) y divisores verticales |
| `accent` | `#007AFF` | `Color(0xFF007AFF)` | `#5AA9FF` | `Color(0xFF5AA9FF)` | Acento sistema Apple (herramienta activa, botones primarios, manijas) |
| `accentSoft` | `rgba(0,122,255,0.11)` | `Color(0x1C007AFF)` | `rgba(90,169,255,0.16)` | `Color(0x295AA9FF)` | Fondo circular de herramienta activa y materia activa |
| `glassBg` | `rgba(255,254,252,0.80)` | `Color(0xCCFFFEFC)` | `rgba(34,36,41,0.82)` | `Color(0xD1222429)` | Superficie base de cápsulas y popovers Apple Glass |
| `glassBorder` | `rgba(28,30,34,0.085)` | `Color(0x161C1E22)` | `rgba(255,255,255,0.10)` | `Color(0x1AFFFFFF)` | Borde exterior de `1dp` en cápsulas y popovers |
| `glassHighlight` | `rgba(255,255,255,0.75)` | `Color(0xBFFFFFFF)` | `rgba(255,255,255,0.06)` | `Color(0x0FFFFFFF)` | Brillo especular interior superior (`1dp` top inset) |
| `rulerFill` | `rgba(252,250,246,0.78)` | `Color(0xC7FCFAF6)` | `rgba(42,45,52,0.78)` | `Color(0xC72A2D34)` | Relleno translúcido de Regla y Escuadra |
| `rulerStroke` | `rgba(29,31,36,0.26)` | `Color(0x421D1F24)` | `rgba(234,232,227,0.30)` | `Color(0x4DEAE8E3)` | Contorno de Regla y Escuadra |

#### Atenuado Nocturno de Miniaturas (Noche Mate)
- En **Modo Noche Mate (`esOscuro == true`)**, las vistas previas de papel claro (`preview.png` en tarjetas de Biblioteca y en miniaturas `44 × 34 dp` de la Isla del Editor) se atenúan visualmente sobre fondo `paper` (`#1B1C20`) con `alpha = 0.56f` + velo sutil cálido-oscuro (`#1B1C20` al `14%`) sin alterar el archivo `preview.png` guardado en disco ni los colores reales exportados en `.xopp` / `.pdf`. Así se elimina el deslumbramiento nocturno conservando la legibilidad de cuadrícula, trazos e imágenes.

#### 4 Colores rápidos en la cápsula de herramientas
- **Modo Día:** `#1D1F24` (Tinta carbón), `#007AFF` (Azul), `#D9383A` (Rojo), `#2A8C55` (Verde).
- **Modo Noche (visual recolor):** `#EAE8E3`, `#5AA9FF`, `#FF6961`, `#65C486`.
- Al mantener pulsada una bolita (o abrir el selector completo en el popover de Bolígrafo) se accede a toda la paleta clásica `xournal.gpl`, `xournalpp.gpl` y selector libre.

#### Colores de Materias y Badges de Estado
- **Materias por defecto:** Todas `#64748B`, Cálculo II `#007AFF`, Discretas `#7D63D9`, Estadística `#309C74`, Arquitectura `#E07A38`, Modelado `#C8567D`, Organizacionales `#4B8FA3`.
- **Estado Sincronizado / Conectada / Activo:** texto `#2E9E6B` (punto `#30A46C`), fondo `rgba(46, 158, 107, 0.14)`.
- **Estado En cola Drive / En cola:** texto `#D97736`, fondo `rgba(217, 119, 54, 0.14)`.
- **Estado Editado en PC:** texto `accent`, fondo `accentSoft`.
- **Estado Solo en PC / En PC (Wi-Fi):** texto `muted`, fondo `paperAlt`.

### 1.2 Efecto «Apple Glass» en Android (Honor Pad 9 — Android 14)
La Honor Pad 9 corre Android 14 (`API 34`), con blur de fondo real en hardware:
- **Radio de desenfoque:** `26dp` (`Modifier.hazeEffect` / `RenderEffect.createBlurEffect`).
- **Capas exactas de una superficie `AppleGlass`:**
  1. Fondo desenfocado (`blur = 26dp`).
  2. Tinte translúcido (`glassBg`).
  3. Borde exterior `1dp` (`glassBorder`).
  4. Línea superior interior `1dp` (`glassHighlight`) para efecto cristal pulido.
  5. Sombra difusa suave (`spotColor = Color(0x1F14120F)` en Light y `Color(0x9E000000)` en Dark; **nunca** sombra gris dura de Material).

### 1.3 Geometría, Tipografía Calibrada 12.1", Iconografía y Movimiento
- **Tipografía calibrada para Honor Pad 9 (`1422 × 889 dp`, distancia 40–50 cm):** Sans-serif limpia, pesos `Regular (400)`, `Medium (500)` y `SemiBold (600)`:
  - `tituloPantalla26`: `26 sp`, `SemiBold`, tracking `-0.5 sp` (título de materia/sección en Biblioteca).
  - `tituloSeccion18`: `18 sp`, `SemiBold`, tracking `-0.25 sp` (cabecera `Apuntes` en sidebar y cabecera de Transferencia).
  - `titulo16` (`titulo14`): `16 sp`, `SemiBold`, tracking `-0.16 sp` (títulos de modales y tarjetas principales).
  - `cuerpo14` (`cuerpo12`): `14 sp`, `Regular/Medium/SemiBold` (filas de sidebar, títulos de tarjeta, buscador, controles, botones, título en Isla del Editor).
  - `subtitulo12` (`subtitulo11`): `12.5 sp`, `Regular/Medium` (subtítulos, conteos, metadatos, contador de página).
  - `etiquetaSeccion11` (`etiquetaSeccion10`): `11 sp`, `SemiBold`, mayúsculas, letter-spacing `0.7 sp`, color `muted`.
  - `badge11` (`badge10`): `11 sp`, `Medium` (badges de formato y estado).
- **Radios de esquina exactos:**
  - Cápsulas flotantes (Isla izquierda, Cápsula derecha, Barra de herramientas, Micro-píldora, Botón `Sincronizar ahora`, Botón flotante `+`, Buscador píldora): `CircleShape` (`999dp`).
  - Popovers, menús flotantes y burbuja de acción `+`: `RoundedCornerShape(20.dp)`.
  - Hoja de papel, Tarjetas de Biblioteca y Tarjetas de Sync: `RoundedCornerShape(16.dp)`.
  - Ítems de menú Apple (`doc-row`): `RoundedCornerShape(13.dp)`.
  - Botones internos, filas de destinos y chips: `RoundedCornerShape(12.dp)`.
  - Miniaturas de documento dentro del menú Apple: `RoundedCornerShape(7.dp)`.
  - Regla recta: `RoundedCornerShape(8.dp)`.
- **Iconografía:** Vectores SVG monocromos estilo Lucide/SF Symbols con trazo **`1.75dp`**, `StrokeCap.Round`, `StrokeJoin.Round`, tamaño calibrado **`18–19 dp`** en barras y botones principales (`15–16 dp` para `chevDown`, `swap`, `pin`, `edit`; `13 dp` para `close`).
- **Curva de animación (Apple Spring):** `CubicBezierEasing(0.22f, 1f, 0.36f, 1f)`:
  - Aparición de barra invocada (`bloomIn`): `200ms`, `alpha 0 → 1`, `scale 0.92 → 1.0`, `offsetY +5dp → 0dp`.
  - Apertura de menús/popovers (`menuIn`): `170ms`, `alpha 0 → 1`, `scale 0.95 → 1.0`, `offsetY -4dp → 0dp`.
  - Pulsación de botón (`tool-btn`): escala `0.92f` en `120ms`.

### 1.4 Icono Oficial de la App («Papel Calmo · Trazo Vivo» — Propuesta A)
- Referencia interactiva: [`diseno/maqueta_iconos_papel_calmo.html`](maqueta_iconos_papel_calmo.html) (**Propuesta A · variante Papel Cálido**).
- **Adaptive Icon vectorial (`108 × 108 dp`, zona segura circular `66 dp`):**
  - **Capa de fondo (`ic_launcher_background.xml`):** papel cálido degradado vertical (`#FDFBF7` → `#EFEAE0`) con cuadrícula fina `#E3DDD2` (paso `12 dp`) y línea vertical de margen `#E5B4B4` (`x = 33.5`).
  - **Capa principal (`ic_launcher_foreground.xml`):** resalte amarillo cálido suave (`#FFDE5C`, 48%), línea de apunte sutil, trazo caligráfico fluido en **Azul Apple `#007AFF`** (`strokeWidth = 4.4`) y punta de stylus minimalista (`#23262E` con collar `#007AFF`, inclinado `+34°` desde arriba a la derecha descansando en el extremo del trazo).
  - **Capa monocroma Android 14 (`ic_launcher_monochrome.xml`):** silueta nítida del trazo caligráfico + línea guía + stylus para iconos temáticos del sistema.

---

## 2. Especificación Pixel a Pixel: Pantalla 1 — Editor (Lienzo)

### 2.1 Lienzo, Hoja de Papel y Rotación
- Fondo completo de ventana: `desk` (`#EBE8E1` / `#111214`).
- Hoja centrada sobre `desk` con `RoundedCornerShape(16.dp)` y sombra `paperShadow`.
- **Márgenes de reposo calibrados Honor Pad 9** (dando respiro limpio respecto a las cápsulas `46 dp` y la píldora superior de MagicOS):
  - `top = 72dp` (barra desplegable) / `136dp` (barra fijada con `📌`), `horizontal = 24dp`, `bottom = 22dp`.
- **Reajuste inteligente al rotar (`Horizontal ↔ Vertical`):** al cambiar el ancho de viewport en `VistaLienzo.onSizeChanged`, si el usuario estaba en encuadre ajustado (o la hoja desborda el nuevo ancho más estrecho), la cámara reajusta escala y centrado horizontal automáticamente conservando la página y altura vertical de lectura, sin recortar el borde derecho.
- **Contador de página:** esquina inferior izquierda (`bottom = 14dp, start = 18dp`), cápsula discreta `AppleGlass` ligera (`12.5 sp`, `muted`, tocable para abrir gestión de páginas y plantilla).

### 2.2 Isla Superior Izquierda (Multipestañas Apple + Renombrado Rápido)
- Posición fija flotante: `top = 16dp, start = 16dp`, altura exacta **`46dp`**, `CircleShape`, `AppleGlass`, `paddingHorizontal = 7dp`, `gap = 3dp`.
- **Estructura monocroma en reposo:**
  1. Botón Volver (`<`): `36×36dp`, circular, color `ink` → navega a Biblioteca.
  2. Divisor vertical: `1dp × 18dp`, color `border`.
  3. Trigger de documento activo: altura `36dp`, `paddingHorizontal = 12dp`, `CircleShape`, fondo transparente en reposo y `rowHover` cuando el menú está desplegado:
     - Punto de materia: `7×7dp` circular con el color de la materia.
     - Título del documento: `14sp`, `FontWeight.Medium`, `ink`, `maxWidth = 220dp`, `TextOverflow.Ellipsis`.
     - Chevron (`⌄`): `15dp`, `muted`, rota `180°` en `160ms` al abrir.
  4. *(Solo si hay `> 1` documento abierto)* Divisor vertical + botón silencioso `⇄` (`36×36dp`, `muted`).
- **Menú Desplegable de Documentos (`top = 68dp, start = 16dp, width = 330dp, radius = 20dp, padding = 8dp`, `AppleGlass`):**
  - Cabecera (`ABIERTOS` + conteo).
  - Filas de documentos abiertos (`padding = 8dp 10dp`, `radius = 13dp`, `gap = 11dp`):
    - Miniatura real `44×34dp` (`radius = 7dp`, borde `0.5dp`, **atenuada suavemente en Noche Mate**).
    - Título (`14sp` Medium) + subtítulo (`punto 6dp` + `Materia · pág/total`, `12sp muted`).
    - En el documento activo: botón discreto **Renombrar (`✎`)** (`28×28dp`, `muted`) que despliega un campo inline dentro del propio menú (o confirmación rápida `Guardar`) para cambiar el título de la nota sin salir del Editor, además de `✓` (`accent`) y botón cerrar `×` (`26×26dp`) si hay `> 1` abierto.
  - Divisor horizontal + `+ Abrir otro documento`.

### 2.3 Cápsula Superior Derecha (Controles Silenciosos)
- Posición fija flotante: `top = 16dp, end = 16dp`, altura **`46dp`**, `CircleShape`, `AppleGlass`, `paddingHorizontal = 7dp`, `gap = 3dp`.
- Botones `36×36dp` (`Undo`, `Redo`, divisor `1dp × 18dp`, `Capas`, punto `Sync` de `9dp`).
- Popover `Capas`: `top = 68dp, end = 16dp, width = 236dp, radius = 20dp`.
- Popover `Sincronización`: `top = 68dp, end = 16dp, width = 272dp, radius = 20dp`.

### 2.4 Barra de Herramientas Desplegable (Gesto «Punta Quieta» + Micro-píldora + Pin)
- **Estado A — Colapsado:** Micro-píldora inferior `bottom = 16dp`, altura **`42dp`**, `paddingHorizontal = 14dp`, `CircleShape`, `AppleGlass`, **SIN TEXTO** (`icono 18dp` + `punto color 11dp` + regla si activa).
- **Estado B — Gesto «Punta quieta»:** sin cambios funcionales (`130ms` halo `48×48dp` → `460ms` descarta trazo tentativo e invoca barra).
- **Estado C — Cápsula Completa (`54dp` de altura, `paddingHorizontal = 9dp`, `gap = 3dp`):**
  - Si `toolbarPinned == true`: fija centrada arriba en `top = 72dp`.
  - 8 botones de herramientas **`40×40dp`** (iconos `19dp`), divisor `1dp × 22dp`, **4 bolitas de color rápidas** (`20×20dp` dentro de contenedor `28×28dp` con aro `2dp accent` bien separado), divisor, **Pin (`📌`)** (`36×36dp`).
  - **Popovers calibrados (`radius = 20dp`, `AppleGlass`):**
    - `Bolígrafo` / `Resaltador` / `Borrador` / `Reglas`: **`312dp`** de ancho (paleta de 11 colores con círculos `16dp` bien espaciados).
    - `Selección` / `Formas`: **`280dp`**.
    - `Insertar`: **`248dp`**.

### 2.5 Instrumentos Geométricos Directos (Fidelidad Xournal++ 1.3.8)
> **REGLA ESTRICTA:** **PROHIBIDO** renderizar barras o botones externos de `−15° / +15°` o `Trazar`. Toda rotación, escala, radio y cierre se manipula directamente sobre el instrumento (manijas integradas + 2 dedos). *(Geometría sin cambios respecto a Fase 4.)*

---

## 3. Especificación Pixel a Pixel: Pantalla 2 — Biblioteca Apuntes (Calibrada 12.1" + Ergonomía Honor Notes)

Combina la serenidad y materiales de **Papel Calmo** con la claridad espacial y accesos rápidos de **Honor Notes** en 12.1":

- **Distribución Horizontal (`width >= 680dp` y horizontal):**
  - **Sidebar izquierda colapsable (`width = 264dp`, fondo `sidebar`, borde derecho `1dp border`, `padding = 16dp`):**
    - Cabecera: botón discreto **Colapsar sidebar** (`36×36dp`) + marca **`Apuntes`** (`18sp` SemiBold) + punto de estado (`9dp`, `#2E9E6B`).
    - Fila de sección `MATERIAS` (`11sp` uppercase SemiBold `muted`) + enlace discreto **`Editar` / `Listo`** (`12sp Medium`, `accent`) a la derecha para mostrar junto a cada materia (excepto `Todas`) los botones circulares discretos de edición (`✎`, `26dp`, `accentSoft`/`accent`) y borrado rápido (`×`, `26dp`, `peligroSuave`/`peligro`).
    - Lista de materias (`gap = 3dp`, filas `padding = 9dp 12dp`, `radius = 12dp`): punto de color (`9dp`), nombre (`14sp`), conteo (`12.5sp`, `alpha 0.65`). Al tocar `✎` en modo edición o hacer **pulsación larga** sobre cualquier materia (excepto `Todas`), se abre directamente el **modal Apple Glass «Editar materia»** (`blur = 26dp`, `radius = 20dp`, `maxWidth = 430dp`) con:
      - Campo de **nombre** prellenado (validando vacíos, reservados `Todas`/`Sin clasificar` y colisiones con otras materias).
      - Selector de **8 colores Papel Calmo** con el color actual marcado (`2dp accent` ring); si solo cambia el color se conserva intacto el código corto (`calc`, `arqui`, etc.), y si cambia el nombre se reasignan los cuadernos locales en SQLite y se oculta el nombre previo para que la PC no lo resucite.
      - Acciones **`Cancelar`** y **`Guardar cambios`** (`accent`), más opción segura **`Eliminar materia`** con confirmación explícita inline aclarando que los cuadernos nunca se borran (pasan a `Sin clasificar` y siguen visibles en `Todas`). Al tocar `×` en modo edición se abre directamente la confirmación rápida de eliminación.
    - Acción **`+ Nueva materia`** justo al final de la lista (`accent`, `14sp Medium`, abre modal Apple Glass con campo de nombre y selector de 8 colores Papel Calmo; persiste en la tableta de forma inmune a reconexiones con PC y queda disponible también en Nuevo cuaderno, Mover a materia, notas solo-en-PC, Isla del Editor y `CompartirActivity`).
    - Tarjeta inferior fija **`PC + Drive`** (`card`, `radius = 14dp`, `padding = 12dp`): icono PC + `PC + Drive` (`14sp Medium`) + estado (`Online`/`Listo`/`Local`, `11sp`) y subtítulo de portapapeles/cola (`12sp muted`).
    - Cuando la sidebar está colapsada, aparece un botón discreto en la esquina superior izquierda del área principal para reabrirla.
  - **En Vertical (`889 × 1422 dp`):** cabecera compacta `sidebar` con marca `Apuntes`, píldora `PC + Drive` y fila horizontal desplazable de chips de materias (`14sp`, cómodos al toque; **pulsación larga** sobre un chip distinto de `Todas` abre el modal Apple Glass **«Editar materia»**) rematada por el chip **`+ Materia`** (`accentSoft`/`accent`).
- **Área Principal (`background = desk`):**
  - **Cabecera espaciosa (`padding = 18dp 24dp 12dp`):**
    - Fila superior:
      - Izquierda: botón abrir sidebar (solo si colapsada) + **Título grande** (`26sp` SemiBold: `Recientes y Cuadernos` o materia seleccionada) + **conteo debajo** (`N apuntes`, `13sp muted`, estilo Honor Notes).
      - Derecha (`gap = 8dp`): botón **`Ordenar`** (`card`, borde `border`, `CircleShape`, altura `38dp`, muestra criterio activo `Recientes` / `A–Z` / `Páginas` y abre popover `AppleGlass` de ordenación) + acceso silencioso a **`Ajustes`** (en caso de sidebar colapsada).
    - Fila de búsqueda (**buscador ancho tipo píldora**, `marginTop = 12dp`, altura `44dp`, `CircleShape`, fondo `card`, borde `1dp border`, `paddingHorizontal = 16dp`): lupa `17dp`, campo `Buscar apuntes por título o materia…` (`14sp`), botón limpiar `×` si hay texto.
  - **Cuadrícula adaptativa de tarjetas (`padding = 8dp 24dp 92dp`, `gap = 16dp`, `GridCells.Adaptive(minSize = 250.dp)` → 4 columnas en horizontal / 3 en vertical):**
    - Tarjeta (`card`, borde `1dp border`, `radius = 16dp`, clip):
      - Zona superior (`aspectRatio = 3:2`, borde inferior `1dp border`): miniatura real de página 1 (**atenuada en Noche Mate** para evitar deslumbramiento) + píldora de formato en `(top = 10dp, start = 10dp)` (`card`, `CircleShape`, `11sp Medium`) + botón discreto de **acciones / renombrar (`⋮`)** en `(top = 8dp, end = 8dp)` (`30×30dp`, `CircleShape`, `card` translúcido) que abre directo el modal de renombrar / mover / sincronizar / eliminar sin depender solo de mantener pulsado.
      - Zona inferior (`padding = 14dp`):
        - Título del cuaderno (`14sp` SemiBold, 1–2 líneas elipsis).
        - Metadatos (`12.5sp muted`): punto de materia (`8dp`) + materia corta + `· N p.`.
        - Pie (`paddingTop = 4dp`): badge de estado (`11sp Medium`, `radius = 7dp`) + fecha relativa (`11sp muted`).
  - **Botón Flotante Circular `+` (abajo a la derecha, `end = 24dp, bottom = 24dp`, inspirado en Honor Notes en lenguaje Papel Calmo):**
    - Botón circular `56×56dp` (`CircleShape`, `accent`, sombra ambiental difusa, icono `+` `22dp` blanco que rota `45°` → `×` al desplegar).
    - Al tocarlo despliega encima una **burbuja Apple Glass (`radius = 20dp`, `26dp` blur real)** con 2 acciones rápidas lado a lado (con divisoria sutil `border`):
      1. **`Nuevo cuaderno`** (icono bolígrafo en círculo `accentSoft` + texto `13sp Medium` → abre el modal Papel Calmo preseleccionando la materia actual).
      2. **`Importar PDF`** (icono documento en círculo cálido suave + texto `13sp Medium` → abre directamente el selector de PDF para anotar).

---

## 4. Especificación Pixel a Pixel: Pantalla 3 — Transferencia, Destinos y Portapapeles

- **Cabecera (`background = sidebar`, borde inferior `1dp border`, `padding = 16dp 24dp`):**
  - Izquierda: botón `<` (`38×38dp`) + título `Transferencia, Destinos y Portapapeles` (`18sp` SemiBold) + subtítulo (`12.5sp muted`).
  - Derecha: botón píldora `Sincronizar ahora` (`accent`, `CircleShape`, altura `40dp`, `paddingHorizontal = 18dp`, `14sp Medium` blanco).
- **Cuerpo (`background = desk`, contenido centrado con `widthIn(max = 1160.dp)` en horizontal / `760.dp` en vertical, `padding = 24dp`, `gap = 20dp`):**
  - Rejilla 2 columnas en horizontal (`>= 760dp`) / 1 columna en vertical.
  - Tarjetas `card` (`radius = 16dp`, `padding = 20dp`, `gap = 14dp`), filas internas `paperAlt` (`radius = 12dp`, `padding = 14dp`), tipografía `14sp` / `12.5sp`, segmentos `350 ms | 460 ms | 700 ms` y `Papel Cálido | Noche Mate | Sistema` con altura cómoda (`38dp`, `13sp`).

---

## 5. Checklist de Verificación Visual Antes de Dar por Terminada Cualquier Pantalla

- [ ] ¿Las cápsulas, burbuja `+` y popovers usan cristal translúcido con blur real (`26dp`) y bordes hairline (`1dp`), sin widgets genéricos de Material 3?
- [ ] ¿La tipografía (`11–26 sp`), sidebar (`264 dp`), tarjetas (4 cols H / 3 cols V) y Transferencia (`maxWidth = 1160 dp`) se ven equilibradas en la Honor Pad 9 (`1422 × 889 dp`)?
- [ ] ¿Las miniaturas de papel claro se atenúan suavemente en **Noche Mate** sin deslumbrar ni alterar `preview.png`?
- [ ] ¿El botón flotante `+`, el buscador ancho, la ordenación y el renombrado rápido (tanto en Biblioteca como desde la Isla del Editor) funcionan en 1–2 toques?
- [ ] ¿Al rotar el Editor entre Horizontal y Vertical la hoja se reajusta limpiamente sin recortarse por el borde derecho?
- [ ] ¿El nuevo Adaptive Icon **Propuesta A («Papel Calmo · Trazo Vivo»)** se ve nítido en MagicOS squircle y en Android 14 monocromo?
