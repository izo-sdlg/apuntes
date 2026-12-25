# Especificación de Diseño UI/UX 1:1 — «Papel Calmo» (Honor Pad 9)

> **DIRECTIVA ESTRICTA DE FIDELIDAD (PARA TODOS LOS FUTUROS CHATS E IMPLEMENTACIONES):**
> Esta especificación define el **diseño visual exacto e innegociable** aprobado por el usuario.
> **NO** implementar «algo parecido» con componentes genéricos de Material 3 (`TopAppBar`, `NavigationRail`, `FloatingActionButton`, tarjetas por defecto ni diálogos estándar).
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

#### 4 Colores rápidos en la cápsula de herramientas
- **Modo Día:** `#1D1F24` (Tinta carbón), `#007AFF` (Azul), `#D9383A` (Rojo), `#2A8C55` (Verde).
- **Modo Noche (visual recolor):** `#EAE8E3`, `#5AA9FF`, `#FF6961`, `#65C486`.
- Al mantener pulsada una bolita (o abrir el selector completo en el popover de Bolígrafo) se accede a toda la paleta clásica `xournal.gpl` y selector libre.

#### Colores de Materias y Badges de Estado
- **Materias por defecto:** Todas `#64748B`, Cálculo II `#007AFF`, Discretas `#7D63D9`, Estadística `#309C74`, Arquitectura `#E07A38`, Modelado `#C8567D`, Organizacionales `#4B8FA3`.
- **Estado Sincronizado / Conectada / Activo:** texto `#2E9E6B` (punto `#30A46C`), fondo `rgba(46, 158, 107, 0.14)`.
- **Estado En cola Drive / En cola:** texto `#D97736`, fondo `rgba(217, 119, 54, 0.14)`.
- **Estado Editado en PC:** texto `accent`, fondo `accentSoft`.
- **Estado Solo en PC / En PC (Wi-Fi):** texto `muted`, fondo `paperAlt`.

### 1.2 Efecto «Apple Glass» en Android (Honor Pad 9 — Android 13/14)
La Honor Pad 9 corre Android 13/14 (`API >= 33`), por lo que soporta blur de fondo en tiempo real sin trucos:
- **Radio de desenfoque:** `26dp` (`Modifier.hazeEffect` / `RenderEffect.createBlurEffect` con `Shader.TileMode.CLAMP` sobre la capa detrás de la cápsula).
- **Capas exactas de una superficie `AppleGlass`:**
  1. Fondo desenfocado (`blur = 26dp`, saturación `1.5–1.6x` si el shader lo soporta).
  2. Tinte translúcido (`glassBg`).
  3. Borde exterior `1dp` (`glassBorder`).
  4. Línea superior interior `1dp` (`glassHighlight`) para efecto de cristal pulido.
  5. Sombra difusa suave (`elevation` custom con `spotColor = Color(0x1F14120F)` en Light y `Color(0x9E000000)` en Dark; **nunca** sombra dura gris de Material).

### 1.3 Geometría, Tipografía, Iconografía y Movimiento
- **Tipografía:** Sans-serif limpia (sistema o Inter), pesos únicamente `Regular (400)`, `Medium (500)` y `SemiBold (600)`. Tracking `-0.01em` en títulos de `14sp`. Etiquetas de sección en mayúsculas: `10sp`, `SemiBold`, letter-spacing `0.06em`, color `muted`.
- **Radios de esquina exactos:**
  - Cápsulas flotantes (Isla izquierda, Cápsula derecha, Barra de herramientas, Micro-píldora, Botón `Sincronizar ahora`): `CircleShape` (`999dp`).
  - Popovers y menús flotantes: `RoundedCornerShape(20.dp)`.
  - Hoja de papel, Tarjetas de Biblioteca y Tarjetas de Sync: `RoundedCornerShape(16.dp)`.
  - Ítems de menú Apple (`doc-row`): `RoundedCornerShape(13.dp)`.
  - Buscador, botón `+ Nuevo`, botones internos y filas de destinos: `RoundedCornerShape(12.dp)`.
  - Miniaturas de documento dentro del menú Apple: `RoundedCornerShape(6.dp)`.
  - Regla recta: `RoundedCornerShape(8.dp)`.
- **Iconografía:** Vectores SVG monocromos estilo Lucide/SF Symbols con trazo exacto **`1.75dp`**, `StrokeCap.Round`, `StrokeJoin.Round`, tamaño base `16dp` (`14dp` para `chevDown`, `swap`, `pin`, `plus`; `12dp` para `close`).
- **Curva de animación (Apple Spring):** `CubicBezierEasing(0.22f, 1f, 0.36f, 1f)`:
  - Aparición de barra invocada (`bloomIn`): `200ms`, `alpha 0 → 1`, `scale 0.92 → 1.0`, `offsetY +5dp → 0dp`.
  - Apertura de menús/popovers (`menuIn`): `170ms`, `alpha 0 → 1`, `scale 0.95 → 1.0`, `offsetY -4dp → 0dp`, pivote superior izquierdo/centro.
  - Pulsación de botón (`tool-btn`): escala `0.92f` en `120ms`.

---

## 2. Especificación Pixel a Pixel: Pantalla 1 — Editor (Lienzo)

### 2.1 Lienzo y Hoja de Papel
- Fondo completo de ventana: `desk` (`#EBE8E1` / `#111214`).
- Hoja centrada sobre `desk` con `RoundedCornerShape(16.dp)` y sombra `paperShadow`.
- Márgenes de reposo alrededor de la hoja: `top = 56dp` (o `112dp` cuando la barra está fijada con `📌`), `horizontal = 20dp`, `bottom = 18dp`. Al hacer zoom o scroll multipágina, la hoja puede extenderse libremente debajo de las cápsulas translúcidas (el blur real de las cápsulas difumina las fórmulas/cuadrícula al pasar por debajo).
- **Contador de página:** esquina inferior izquierda interna de la hoja (`bottom = 10dp, start = 14dp`), formato minimalista `3 / 8` (`11sp`, `muted`, `alpha = 0.70`, no interactivo o 1 toque para ir a página).

### 2.2 Isla Superior Izquierda (Multipestañas estilo Apple)
- Posición fija flotante: `top = 14dp, start = 14dp`, altura exacta `40dp`, `CircleShape`, `AppleGlass`, `paddingHorizontal = 6dp`, `gap = 2dp`.
- **Estructura exacta (monocroma — prohibido usar cajas azules o badges numéricos visibles en reposo):**
  1. Botón Volver (`<`): `32×32dp`, circular, color `ink` → navega a Biblioteca.
  2. Divisor vertical: `1dp × 16dp`, color `border`.
  3. Trigger de documento activo: altura `32dp`, `paddingHorizontal = 10dp`, `CircleShape`, fondo transparente en reposo y `rowHover` cuando el menú está desplegado:
     - Punto de materia: `6×6dp` circular con el color de la materia.
     - Título del documento: `12sp`, `FontWeight.Medium`, `ink`, `maxWidth = 165dp`, `TextOverflow.Ellipsis`.
     - Chevron (`⌄`): `14dp`, `muted`, rota `180°` en `160ms` al abrir.
  4. *(Solo si hay `> 1` documento abierto)* Divisor vertical (`1dp × 16dp`) + botón silencioso `⇄` (`32×32dp`, `muted`) → alterna en 1 toque al siguiente documento abierto.
- **Menú Desplegable de Documentos (`top = 60dp, start = 14dp, width = 285dp, radius = 20dp, padding = 6dp`, `AppleGlass`):**
  - Cabecera (`padding = 6dp 10dp 4dp`): `ABIERTOS` a la izquierda y conteo numérico a la derecha (`10sp`, `SemiBold`, `muted`, `0.06em`). **Sin textos de ayuda ni subtítulos explicativos.**
  - Filas de documentos abiertos (`padding = 6dp 8dp`, `radius = 13dp`, `gap = 10dp`, fondo `rowHover` únicamente en el activo):
    - Miniatura real de página 1: `36×28dp`, `radius = 6dp`, borde `0.5dp` `border`.
    - Columna texto: Título (`12sp`, `Medium`, 1 línea) + fila subtítulo (`punto 6dp` + `Materia corta · pág/total`, `11sp`, `muted`).
    - Derecha: check `✓` (`14dp`, `accent`) en el activo + botón cerrar `×` (`24×24dp`, `muted`, discreto) si hay `> 1` abierto.
  - Divisor horizontal (`1dp`, margen `6dp 8dp`, `border`) + acción `+ Abrir otro documento` (`padding = 8dp 10dp`, `radius = 12dp`, color `accent`, `Medium`), que despliega recientes in-place con sus miniaturas.

### 2.3 Cápsula Superior Derecha (Controles Silenciosos)
- Posición fija flotante: `top = 14dp, end = 14dp`, altura `40dp`, `CircleShape`, `AppleGlass`, `paddingHorizontal = 6dp`, `gap = 2dp`.
- Contenido exacto:
  1. `Undo` (`32×32dp`, `ink`; `alpha 0.4` si no hay historial).
  2. `Redo` (`32×32dp`, `ink`; `alpha 0.4` si no hay historial).
  3. Divisor vertical (`1dp × 16dp`).
  4. `Capas` (`32×32dp`) → abre popover `top = 60dp, end = 14dp, width = 192dp, radius = 20dp` (cabecera `Capas` + `+ Nueva`, lista de capas con `✓` en activa y fila `Fondo`).
  5. Indicador de Sincronización (`32×32dp`, punto circular de `8dp`: `#30A46C` al día, `accent` sincronizando, `#D97736` pendiente en cola) → abre popover `width = 224dp, radius = 20dp` con resumen `PC principal · .xopp + PDF ✓`, `Google Drive · PATCH ✓`, botón `Actualizar` (`accentSoft`/`accent`) y botón `Ajustes` (`rowHover`/`ink`, abre Pantalla 3).

### 2.4 Barra de Herramientas Desplegable (Gesto «Punta Quieta» + Micro-píldora + Pin)

#### Estado A — Colapsado (por defecto, ~98% de lienzo libre)
- Micro-píldora flotante centrada abajo: `bottom = 14dp`, altura `36dp`, `paddingHorizontal = 12dp`, `CircleShape`, `AppleGlass`, `gap = 8dp`.
- Contenido exacto **SIN TEXTO**:
  - Icono de herramienta activa (`16dp`, `ink`).
  - Punto de color activo (`10×10dp` circular).
  - *(Solo si hay una regla activa)* Divisor (`1dp × 14dp`) + icono de regla (`16dp`, `accent`).
- Tocar la micro-píldora abre la barra completa en la parte inferior (`bottom = 16dp`, centrada).

#### Estado B — Gesto «Mantener punta quieta» (Invocación en sitio)
Implementación obligatoria en el gestor de `MotionEvent` del lienzo para `TOOL_TYPE_STYLUS` (cuando `toolbarPinned == false`):
1. Al recibir `ACTION_DOWN`:
   - Si la barra desplegable o algún popover estaban abiertos, se ocultan inmediatamente **sin bloquear el inicio del trazo**.
   - Se inicia trazo tentativo en `(x0, y0)` y un temporizador de quietud.
2. Durante `ACTION_MOVE`:
   - Si la distancia desde `(x0, y0)` alcanza `>= 8dp` antes del umbral (`460ms`), se cancelan los temporizadores y el halo, continuando el trazo con 0 ms de pérdida.
3. A los **`130ms`** de quietud (`dist < 8dp`):
   - Aparece alrededor de la punta el **Halo de progreso circular** (`44×44dp`, circunferencia base `2dp border` + arco progreso `2.4dp accent` animando de `0°` a `360°` desde `130ms` hasta `460ms`).
4. Al soltar (`ACTION_UP`) antes de `460ms`:
   - Se cancela el halo y se conserva el punto trazado (permite poner puntos y tildes normales sin interferencia).
5. Al cumplir **`460ms`** (configurable en Ajustes: `350 / 460 / 700 ms`) con `dist < 8dp`:
   - **Se descarta el trazo tentativo** de la memoria y del front-buffer (jamás mancha la hoja).
   - Se dispara respuesta háptica sutil (si el dispositivo dispone) y aparece la cápsula flotante con animación `bloomIn` centrada en `x0` y ubicada **`22dp` arriba de `y0`** (o `24dp` debajo si `y0 < 136dp`), siempre acotada con un margen de seguridad de `14dp` dentro de la pantalla.
6. **Diferenciación respecto a «mantener al final para enderezar forma»:**
   - Recorrido inicial `< 8dp` + quietud `460ms` → **invoca barra flotante**.
   - Recorrido `>= 30dp` + quietud al final del trazo → **reconoce/endereza forma** (recta/círculo/rectángulo).
7. Al volver a tocar el papel con el lápiz (en modo desplegable), la barra desaparece limpiamente dejando todo el papel despejado.

#### Estado C — Cápsula Completa (Flotante o Anclada arriba con `📌`)
- Dimensiones exactas: altura **`48dp`**, `paddingHorizontal = 8dp`, `CircleShape`, `AppleGlass`, `gap = 2dp`.
- Si `toolbarPinned == true`: fija centrada arriba en `top = 62dp`.
- **Secuencia exacta de controles (izquierda a derecha):**
  1. **Bolígrafo** (`36×36dp`): 2.º toque abre popover `256dp` (`radius = 20dp`) con 5 grosores Xournal++ (`0.42`, `0.85`, `1.41`, `2.26`, `5.67 pt` con bolitas proporcionales), control segmentado `Continua | Guión | Puntos` (`rowHover` exterior + `card` en activo), toggle Presión y Relleno/Opacidad.
  2. **Resaltador** (`36×36dp`): 2.º toque abre grosores y opacidad.
  3. **Borrador** (`36×36dp`): sin etiqueta de texto colgando; muestra únicamente un micro-punto `6dp` `accent` en `(bottom = 4dp, end = 6dp)` cuando está activo `Trazo entero`. 2.º toque abre popover `256dp` con control segmentado Apple: `Trazo | Segmento | Corrector`.
  4. **Selección / Lazo** (`36×36dp`): 2.º toque selecciona `Lazo | Rectángulo | Objeto | Multicapa | Texto PDF`.
  5. **Reglas** (`36×36dp`, resaltado si algún instrumento está activo): abre popover `256dp` con rejilla de 3 tarjetas (`radius = 14dp`): **`Regla`** · **`Escuadra`** · **`Compás`**, acción `Quitar` en `accent` si hay uno activo, divisor hairline y 2 interruptores estilo iOS (`32×18dp`, `CircleShape`): **`Imán a cuadrícula`** e **`Imán ángulos (15°)`**.
  6. **Formas** (`36×36dp`): popover `240dp`, rejilla 2 columnas (`radius = 12dp`): `Recta`, `Flecha`, `Doble flecha`, `Rectángulo`, `Elipse`, `Ejes X/Y`, `Spline`, `Auto-formas`.
  7. **Espacio vertical** (`36×36dp`).
  8. **Insertar (`+`)** (`36×36dp`): popover `210dp` con lista limpia: `Pegar captura de PC` (en `accent`), `Imagen`, `Cuadro de texto`, `Fórmula LaTeX (Σ)`, `Puntero láser / Audio`.
  - Divisor vertical (`1dp × 20dp`, margen horizontal `6dp`).
  - **4 bolitas de color rápidas** (`16×16dp` cada una, `gap = 6dp`; la seleccionada tiene aro `2dp` color `accent` separado `2dp`).
  - Divisor vertical (`1dp × 20dp`, margen horizontal `6dp`).
  - **Pin (`📌`)** (`32×32dp`): alterna entre **Desplegable** (`muted`) y **Fija arriba** (`accentSoft` / `accent`).

### 2.5 Instrumentos Geométricos Directos (Fidelidad Xournal++ 1.3.8)
> **REGLA ESTRICTA:** **PROHIBIDO** renderizar barras o botones externos de `−15° / +15°` o `Trazar`. Toda rotación, escala, radio y cierre se manipula **directamente sobre el instrumento** (manijas integradas con el lápiz + gesto multitáctil con 2 dedos).

1. **Regla Recta (`StraightRuler`):**
   - Barra translúcida (`rulerFill`, borde `1.2dp rulerStroke`, `radius = 8dp`, altura `48dp`), marcas milimétricas/cm en filo superior e inferior (`alpha 0.65` cm, `0.30` mm).
   - **Cuerpo central:** arrastrar mueve la regla.
   - **Badge central de ángulo:** cápsula `48×20dp`, `radius = 10dp`, fondo `card`, borde `border`, texto `0°`–`359°` (`11sp` SemiBold).
   - **Manija circular de rotación (`↻`):** círculo `23dp` diámetro (`card`, borde `1.6dp accent`, icono `↻` en `accent`) a `42dp` del borde derecho; arrastrarla rota la regla alrededor de su centro con snap suave (`±3.8°`) cada `15°` si `Imán ángulos` está activo.
   - **Manijas de extensión izquierda y derecha (`|`):** barras verticales `2.2dp × 20dp` (`accent`, `StrokeCap.Round`) a `5dp` de cada extremo para alargar o acortar la regla (`resizeFromLeft` / `resizeFromRight`).
   - **Botón cierre (`×`):** círculo discreto `19dp` (`paperAlt`, borde `border`, `×` en `muted`) a `28dp` del extremo izquierdo.
   - **Trazo imantado:** al escribir a `< 18dp` del filo superior o inferior, el trazo se proyecta en línea recta exacta y muestra una píldora flotante `accent` (`52×20dp`, texto blanco `X.X cm`) sobre el trazo mientras dibujas.
2. **Escuadra (`Setsquare`):**
   - Triángulo rectángulo isósceles translúcido (`base = 2 × altura`), marcas en cm sobre la hipotenusa (0 centrado), línea perpendicular `90°` punteada (`accent`, `alpha 0.5`), arco transportador interior (`ink`, `alpha 0.24`), badge de ángulo al centro.
   - **Manija circular `↻`** a la derecha del centro (`+22% base, 36% altura`), **cierre `×`** simétrico a la izquierda (`-22% base, 36% altura`), **manija de escala `↕`** (`16dp`, borde `accent`) en el vértice `90°`.
   - Trazo imantado sobre la hipotenusa (y líneas radiales desde el origen).
3. **Compás (`Compass`):**
   - Circunferencia guía punteada (`accent`, `alpha 0.48`, `1.6dp`), brazo del radio (`ink`, `alpha 0.72`) con píldora `r X.X cm` (`56×20dp`, `card`).
   - **Pin central movible:** círculo `17dp` (`card`, borde `2dp accent` + punto central `5dp accent`).
   - **Manija azul de radio (`↔`):** círculo `20dp` (`accent`, borde `2dp #FFFFFF`, símbolo `↔` blanco) en el extremo del brazo; arrastrar ajusta radio y ángulo del brazo en vivo.
   - **Botón cierre `×`** opuesto al brazo a `28dp` del centro.
   - **Trazado directo sobre la circunferencia (`createOutlineStroke`):** al pasar el lápiz a `< 22dp` del aro punteado, los puntos se imantan exactamente a la circunferencia y dibujan el arco o círculo real en vivo.

---

## 3. Especificación Pixel a Pixel: Pantalla 2 — Biblioteca Apuntes

Debe coincidir exactamente con la pestaña **Biblioteca Apuntes** de [`diseno/maqueta_papel_calmo.html`](maqueta_papel_calmo.html):

- **Distribución Horizontal (12.1"):** 2 columnas:
  - **Sidebar izquierda (`width = 208dp`, fondo `sidebar`, borde derecho `1dp border`, `padding = 14dp`):**
    - Encabezado: `Apuntes` (`14sp` SemiBold) + punto verde `#2E9E6B` (`8dp`).
    - Etiqueta `MATERIAS` (`10sp` uppercase, `SemiBold`, `0.06em`, `muted`).
    - Lista vertical (`gap = 2dp`): ítems de ancho completo (`padding = 6dp 10dp`, `radius = 12dp`), con punto de color (`8dp`), nombre corto de materia (`12sp`) y contador numérico (`11sp`, `alpha 0.6`). El ítem activo usa fondo `accentSoft` y texto `accent` SemiBold.
    - Tarjeta inferior fija (`card`, borde `1dp border`, `radius = 12dp`, `padding = 10dp`): fila 1 `[icono PC] PC + Drive` + texto derecho `Online` (`10sp`, `#2E9E6B`); fila 2 `Portapapeles activo` (`11sp`, `muted`). Al tocarla abre Pantalla 3.
  - **En orientación Vertical (`< 640dp`):** la sidebar pasa a cajón deslizable (o fila horizontal de chips de materias) manteniendo las tarjetas en 2 columnas.
- **Área Principal (`background = desk`):**
  - **Cabecera (`padding = 14dp 20dp`):**
    - Izquierda: título (`Recientes y Cuadernos` o materia seleccionada, `14sp` SemiBold) + subtítulo `Toca cualquier cuaderno para abrir el editor` (`11sp`, `muted`).
    - Derecha (`gap = 8dp`):
      - Buscador (`card`, borde `1dp border`, `radius = 12dp`, `padding = 6dp 12dp`, icono lupa `16dp muted` + input `12sp`).
      - Botón **`+ Nuevo`** (`accent`, texto blanco, `radius = 12dp`, `padding = 6dp 12dp`, `12sp Medium`).
  - **Cuadrícula de tarjetas (`padding = 0 20dp 20dp`, `gap = 14dp`, `3 columnas` en horizontal / `2 columnas` en vertical):**
    - Tarjeta (`card`, borde `1dp border`, `radius = 16dp`, clip):
      - Zona superior (`aspectRatio = 3:2`, borde inferior `1dp border`): miniatura real de página 1 + píldora flotante en `(top = 8dp, start = 8dp)` (`card`, borde `1dp border`, `CircleShape`, `padding = 2dp 8dp`, `10sp Medium`): `.xopp + PDF` / `PDF anotado` / `Solo en PC`.
      - Zona inferior (`padding = 12dp`):
        - Título del cuaderno (`12sp` SemiBold, 1 línea elipsis).
        - Metadatos (`marginTop = 2dp`, `11sp muted`): punto de color (`8dp`) + materia corta + `· N p.`.
        - Pie (`paddingTop = 4dp`, extremos opuestos): badge de estado (`10sp Medium`, `radius = 6dp`, `padding = 2dp 6dp`: `✓ Sincronizado`, `↻ En cola Drive`, `↓ Editado en PC`, `☁ En PC (Wi-Fi)`) + fecha relativa (`10sp muted`).

---

## 4. Especificación Pixel a Pixel: Pantalla 3 — Transferencia, Destinos y Portapapeles

Debe coincidir exactamente con la pestaña **Sincronización & Portapapeles** de [`diseno/maqueta_papel_calmo.html`](maqueta_papel_calmo.html):

- **Cabecera (`background = sidebar`, borde inferior `1dp border`, `padding = 14dp 20dp`):**
  - Izquierda: botón `<` (`32×32dp`) + título `Transferencia, Destinos y Portapapeles` (`14sp` SemiBold) + subtítulo descriptivo (`11sp` `muted`).
  - Derecha: botón píldora `Sincronizar ahora` (`accent`, `CircleShape`, `padding = 7dp 14dp`, icono sync + `12sp Medium` blanco).
- **Cuerpo (`background = desk`, `padding = 20dp`, rejilla `2 columnas` en horizontal / `1 columna` en vertical, `gap = 16dp`):**
  - **Columna Izquierda — Tarjeta `DESTINOS ACTIVOS (.XOPP + PDF)` (`card`, borde `1dp border`, `radius = 16dp`, `padding = 16dp`, `gap = 12dp`):**
    - Título de sección (`11sp` uppercase SemiBold `muted`, tracking `0.05em`).
    - 3 filas internas (`paperAlt`, `radius = 12dp`, `padding = 12dp`):
      1. `PC principal · <IP:puerto>` + subtítulo `Actualiza por doc_id · N apuntes indexados` + píldora `Conectada`.
      2. `PC secundaria · <IP:puerto>` + subtítulo estado/cola + píldora `En cola` / `Sin usar`.
      3. `Google Drive (directo · PATCH)` + subtítulo `Carpeta Apuntes-tableta · Sin duplicados` + píldora `Activo` / `Sin conectar`.
    - Tocar cualquier fila abre una hoja modal con los campos de configuración ya existentes (dirección, clave, JSON OAuth, probar conexión).
  - **Columna Derecha (`gap = 16dp`):**
    1. **Tarjeta `PORTAPAPELES COMPARTIDO` (`card`, `radius = 16dp`, `padding = 16dp`):**
       - Cabecera + píldora verde `Escuchando PC` (o toggle Activar/Desactivar).
       - Caja interna (`paperAlt`, `radius = 12dp`, `padding = 12dp`): `Último recibido desde PC principal:` + vista previa de texto o captura PNG.
       - Botones (`gap = 8dp`): `Pegar en nota abierta` (`accentSoft`/`accent`, `radius = 12dp`) y `Enviar lo copiado` (`paperAlt`/`ink`, `radius = 12dp`).
    2. **Tarjeta `Honor Choice Pencil` (`card`, `radius = 16dp`, `padding = 16dp`):**
       - Título `Honor Choice Pencil` + estado a la derecha (`Calibrado` / `Listo para Fase 0B`).
       - Descripción de rechazo de palma estricto, sensibilidad a presión, selector de tiempo de «punta quieta» (`350 / 460 / 700 ms`) y acceso al diagnóstico del lápiz.

---

## 5. Checklist de Verificación Visual Antes de Dar por Terminada Cualquier Pantalla

Cuando se implemente en Android (Fases 1–3), verificar punto por punto contra [`diseno/maqueta_papel_calmo.html`](maqueta_papel_calmo.html):
- [ ] ¿Las cápsulas y popovers usan cristal translúcido con blur real (`26dp`) y bordes hairline (`1dp`), sin cajas opacas ni sombras duras de Material?
- [ ] ¿La Isla Superior Izquierda es monocroma en reposo (sin fondos azules ni contadores cuadrados) y despliega miniaturas reales de `36×28dp`?
- [ ] ¿La micro-píldora inferior muestra solo herramienta + punto de color (cero texto) y la barra responde al gesto de punta quieta descartando el punto temporal?
- [ ] ¿Las 3 reglas (`Regla recta`, `Escuadra`, `Compás`) se rotan, escalan y trazan **directamente sobre el instrumento** sin barritas externas de ángulos ni botón «Trazar»?
- [ ] ¿La Biblioteca y la pantalla de Transferencia replican exactamente la distribución, proporciones, badges, radios y paleta de la maqueta?
- [ ] ¿Ambos modos (**Papel Cálido** `#FAF8F4` y **Noche Mate** `#1B1C20`) mantienen contraste suave sin blanco puro `#FFFFFF` ni negro absoluto `#000000`?
