# Apuntes («Papel Calmo»)

Ecosistema nativo de toma de apuntes manuscritos, anotación de PDFs y biblioteca
sincronizada para **Windows** (PC de escritorio + laptops/2-en-1 con lápiz) y
**Android**, 100 % compatible con **Xournal++ 1.3.8 (`.xopp` v4)** y
sincronizado mediante **Google Drive**.

> **Compatibilidad universal (Windows y Android):**
> - **Android:** funciona en cualquier tableta o teléfono con **Android 7.0+** y
>   con **cualquier lápiz activo estándar** (Samsung S Pen, Xiaomi Smart Pen,
>   Lenovo Precision Pen, USI, Huawei M-Pencil, Honor Choice Pencil, etc.),
>   además de escritura táctil opcional. Usa únicamente APIs estándar de
>   Android/Jetpack.
> - **Windows:** funciona en cualquier PC o 2-en-1 con **Windows 10/11 x64**,
>   con lápiz Windows Ink, tableta gráfica USB o mouse/teclado. No requiere
>   instalar Java ni Python.
> - *(Las menciones a Lenovo IdeaPad 5 2-en-1 o Honor Pad 9 en planes internos
>   del repositorio corresponden únicamente a los equipos de referencia usados en
>   pruebas).*

---

## Descargas (`v1.1.3`)

Los instaladores oficiales listos para usar están publicados en **[GitHub Releases de este repositorio](https://github.com/izo-sdlg/apuntes/releases/latest)**:

| Plataforma | Archivo | Notas |
|---|---|---|
| **Windows 10/11 (x64) — Instalador** | `Apuntes-1.1.3.msi` | Recomendado. Autocontenido (sin Java ni Python), crea accesos directos y asocia `.xopp`. |
| **Windows 10/11 (x64) — Portable** | `Apuntes-1.1.3-Windows-Portable.zip` | Descomprimir fuera de Google Drive y ejecutar `Apuntes.exe`. |
| **Android 7.0+ (Tablets y teléfonos)** | `Apuntes-1.1.3-Android.apk` | Compatible con cualquier lápiz activo estándar y escritura táctil opcional. |

---

## 1. Arquitectura de los 3 Dispositivos

```text
  ┌─────────────────────────┐      Google Drive (canal principal, cualquier red)
  │    Tableta Android      │───────────────────────────────────────────────┐
  │  Apuntes.apk (.xopp)    │──┐                                            ▼
  └─────────────────────────┘  │ (LAN :8787 opcional)        Apuntes-tableta/ (buzón)
                               ▼                                            │
  ┌───────────────────────────────────────────────┐                         │
  │   PC de Escritorio Windows (archivar = true)  │◄────────────────────────┘
  │  Apuntes.exe • Editor GPU • ArchivadorBandejas│
  └───────────────────────┬───────────────────────┘
                          │ mueve/ordena + guarda directo (SHA-256 anti-conflicto)
                          ▼
             <Drive>\Mi unidad\Apuntes\Clases\<Materia>\<mes>\
                          │                                  │
                          ▼                                  ▼
  ┌────────────────────────────────────────┐   ┌────────────────────────────┐
  │ Laptop / 2-en-1 Windows (archivar=false)│  │ Tableta Android (en Drive) │
  │ Apuntes.exe • Modo Tablet 2-en-1 + Ink │   │ Lectura/descarga + preview │
  └────────────────────────────────────────┘   └────────────────────────────┘
```

| Dispositivo | Aplicación | Rol `archivar` | Características clave |
|---|---|---|---|
| **PC de escritorio** (Windows) | `Apuntes.exe` (MSI o Portable) | `archivar = true` *(única archivadora)* | Editor GPU Skia + tableta gráfica USB/mouse, atajos de teclado, `ArchivadorBandejas` (`Apuntes-tableta/` + `Entrada/` → `Clases/`) y servidor LAN `:8787` opcional. |
| **Laptop / 2-en-1** (Windows) | `Apuntes.exe` (MSI o Portable) | `archivar = false` | Cambio automático **Modo Escritorio ↔ Modo Tablet 2-en-1**, puente nativo `apuntes_winink.dll` (4,096 niveles de presión, inclinación, botones laterales, rechazo de palma hardware y pan/zoom con dedos). |
| **Tableta Android** | `Apuntes.apk` | Sube al buzón `Apuntes-tableta/` | Editor nativo `.xopp`, destino en el menú *Compartir*, cola offline automática y vista/descarga de `Apuntes/Clases/` con miniaturas reales. |

### Estructura del monorepo

| Carpeta | Contenido |
|---|---|
| `nucleo/` | Biblioteca compartida Kotlin JVM pura (0 dependencias `android.*`): modelo `.xopp` v4, serializador/parser, motor de trazos, `MotorFormas`, `MotorSeleccion`, `MotorEspacioVertical`, `MotorReglas` e historial Undo/Redo. |
| `windows/` | App nativa de escritorio (Compose Multiplatform Desktop + Skia + PDFBox + SQLite FTS5), puente nativo C++ JNI (`windows/native/apuntes_winink.cpp` → `apuntes_winink.dll`) y scripts de empaquetado Release (`windows/scripts/`). |
| `tableta/` | App nativa Android (Kotlin + Jetpack Compose, **100 % sistema visual «Papel Calmo» sin Material 3**) compartiendo `nucleo/` mediante `includeBuild("../nucleo")`. Paridad completa `.xopp` v4 (`v1.1.3`). |
| `diseno/` | Especificación visual 1:1 «Papel Calmo» (`ESPECIFICACION_DISENO.md` y maqueta interactiva `maqueta_papel_calmo.html`). |
| `conexion/` | Utilidades Python **CLI headless** (sin interfaz Tkinter, retirada al consolidar `Apuntes.exe`). |

---

## 2. Apuntes en Windows (PC Escritorio y 2-en-1)

### Instalación

Tienes dos distribuciones autocontenidas (incluyen su propio runtime JRE mínimo
`jlink` y `apuntes_winink.dll`; **no requieren Java ni Python**):

1. **Instalador Windows (`Apuntes-1.1.3.msi`) — Recomendado**
   - Instala por usuario (sin requerir privilegios de administrador).
   - Crea accesos directos en Menú Inicio y Escritorio con el icono oficial
     «Papel Calmo».
   - Asocia la extensión `.xopp` para abrir cuadernos directamente con doble clic.
2. **Paquete Portable (`Apuntes-1.1.3-Windows-Portable.zip`)**
   - Descomprime la carpeta en una ruta local **fuera de Google Drive** (por
     ejemplo `%LOCALAPPDATA%\Apuntes\app` o `Documentos\Apuntes`).
   - Copia `conexion.toml.example` como `conexion.toml` si deseas fijar materias
     personalizadas o el rol `archivar`.
   - Ejecuta `Apuntes.exe`.

> **Regla crítica de dos PCs con Drive:** deja **`archivar = true` en una sola
> PC** (normalmente la de escritorio) y **`archivar = false`** en la laptop o
> 2-en-1. Así solo una máquina mueve archivos desde `Apuntes-tableta/` hacia
> `Clases/`, evitando carreras de sincronización.

### Dónde guarda cada cosa

| Tipo de dato | Ubicación | Sincronizado en Drive |
|---|---|---|
| Cuadernos y PDFs ordenados | `<Drive>\Mi unidad\Apuntes\Clases\<Materia>\<mes>\` | Sí |
| Buzón de la tableta (vía Drive) | `<Drive>\Mi unidad\Apuntes-tableta\` | Sí |
| Buzón local LAN (`:8787`) | `<Drive>\Mi unidad\Apuntes\Entrada\` | Sí |
| Duplicados detectados | `<Drive>\Mi unidad\Apuntes\_Duplicados\` | Sí |
| Índice SQLite FTS5, miniaturas y autoguardado | `%LOCALAPPDATA%\Apuntes\` | **No** (local y reconstruible) |

La carpeta de Google Drive se detecta automáticamente en cualquier letra de
unidad (`raiz = "auto"`). Si otro dispositivo modificó el mismo `.xopp` mientras
estabas sin conexión, el guardado atómico verifica el hash **SHA-256** antes de
sobrescribir y resguarda la copia alterna como `*_conflicto_<fecha>.xopp` para
que **nunca se pierdan trazos**.

### Capacidades del Editor «Papel Calmo» (Paridad Xournal++ `.xopp` v4)

- **Herramientas de escritura:** Bolígrafo (presión 4,096 niveles, inclinación,
  estabilizador y estilos continuo/discontinuo/punteado), Resaltador con fusión
  transparente, Borrador (por trazo o estándar), Puntero láser temporal GPU y
  Mano (pan en Modo Escritorio).
- **Reglas directas sobre el lienzo:** Regla recta graduada, Escuadra (90°/45°)
  y Compás, con giro táctil/rueda e imán automático en el borde.
- **Formas geométricas:** Recta, Flecha, Doble flecha, Rectángulo, Elipse, Ejes
  X/Y, Spline multinodo y reconocimiento de Auto-formas, con relleno opcional e
  imán a cuadrícula y ángulos de 15°.
- **Selección y edición avanzada:** Selección por Lazo, Rectángulo, Objeto o
  Multicapa, con manijas de escala y rotación (`↻`), recoloración, cambio de
  grosor/estilo, copiar/cortar/pegar/duplicar, orden Z y movimiento entre capas.
- **Espacio vertical:** arrastra horizontalmente la división para abrir o cerrar
  espacio en la página con desborde controlado hacia la página siguiente en un
  solo paso de Undo.
- **Capas completas y Texto:** renombrado en línea, visibilidad por capa, fusión
  hacia abajo, eliminación segura, alternar fondo y cuadros de texto `<text>`
  editables en línea.
- **Fórmulas LaTeX offline (`<teximage>`):** editor con vista previa viva y
  renderizado local de alta densidad compatible con Xournal++ 1.3.8.
- **Puntero láser y Modo presentación:** trazos efímeros (`550 ms`) en modo
  pluma o resaltador y vista inmersiva sin cromática del editor.
- **Audio sincronizado (`fn`/`ts`):** grabación AAC/M4A asociada al cuaderno
  con marcas de tiempo exactas en cada trazo para reproducir desde el segundo en
  que se escribió.
- **Sincronización bidireccional anti-conflicto y auto-actualizador:** compara
  hashes de 3 vías (`hashLocal`, `hashBase`, `huellaRemota`) contra Google Drive
  y LAN `:8787`; ante ediciones simultáneas offline guarda copia hermana
  `<Título> (conflicto PC)` sin sobrescribir nunca trabajo. Las actualizaciones
  de Windows y Android se detectan y verifican por `SHA-256` vía
  `Apuntes/app/actualizaciones.json`.
- **PDFs vectoriales y Modo Noche:** anotación sobre PDF (referenciado o
  embebido `.xopp.bg.pdf`), exportación vectorial no destructiva
  (`AppendMode.APPEND`) y recoloración inteligente de PDFs en Modo Noche
  (invierte luminosidad preservando colores solo en pantalla, sin alterar el
  archivo guardado ni exportado).
- **Estilos Día y Noche:** cambio 1:1 en Biblioteca y Editor.
- **Atajos de teclado principales:**
  - `Ctrl+Z` / `Ctrl+Y` (Deshacer / Rehacer), `Ctrl+S` (Guardar), `Ctrl+E` (Exportar PDF), `Ctrl+V` (Pegar imagen en lienzo), `Ctrl+F` (Buscar en Biblioteca).
  - `1` Bolígrafo, `2` Resaltador, `3`/`E` Borrador, `4`/`L` Selección, `5`/`S` Formas, `6`/`V` Espacio vertical, `T` Texto, `H` Mano, `R` Reglas, `Espacio` (mantener) Pan temporal, `Ctrl+Rueda` Zoom, `F11` Pantalla completa.

> **Nota sobre el portapapeles compartido:** en Windows el monitor de
> portapapeles compartido fue retirado para priorizar una sincronización limpia
> vía Google Drive + buzón `Apuntes-tableta/` + servidor local `:8787` opcional
> (el pegado local `Ctrl+V` de imágenes dentro del editor sigue activo).

---

## 3. Apuntes en la Tableta Android

### Instalación

1. Instala `Apuntes.apk` en tu tableta Android 7.0+ (copiado en
   `<Drive>\Mi unidad\Apuntes\app\Apuntes.apk` o instalado mediante `adb`).
2. Abre la app y entra a **Sincronización** para conectar **Google Drive**
   (canal principal) y, si deseas, la dirección de tu PC en Wi-Fi (`:8787`).

### Configurar Google Drive (una sola vez)

Google Drive permite sincronizar desde cualquier red incluso con las PCs
apagadas:

1. Crea un proyecto en [console.cloud.google.com](https://console.cloud.google.com/projectcreate).
2. Habilita la [API de Google Drive](https://console.cloud.google.com/apis/library/drive.googleapis.com).
3. En **Pantalla de consentimiento OAuth**: tipo *Externo*, tu correo y añádete
   como usuario de prueba.
4. Crea un cliente OAuth de tipo **Aplicación de escritorio** y descarga el JSON.
5. En **Apuntes (Android)**: **Pegar cliente OAuth** → pega el contenido del
   JSON → **Conectar con Google**.

> **Publicar la app (evita la caducidad cada 7 días):**
> En [console.cloud.google.com/auth/audience](https://console.cloud.google.com/auth/audience),
> cambia el estado de publicación de *Prueba* a **En producción** y vuelve a
> reconectar una vez desde la tableta (*Desconectar Drive* → *Conectar con
> Google*). Al aprobar el aviso de «aplicación no verificada» (*Configuración
> avanzada* → *Ir a Apuntes*), es tu propio cliente OAuth y el permiso dejará de
> caducar semanalmente.

### Flujo diario en Android

- Crea y edita cuadernos `.xopp` directamente en **Apuntes** o comparte PDFs e
  imágenes desde cualquier otra app hacia **Apuntes**.
- Los apuntes suben en segundo plano a `Apuntes-tableta/` (y opcionalmente a la
  PC por `:8787`); la PC con `archivar = true` los clasifica en `Clases/`.
- En la **Biblioteca** de Android puedes consultar, descargar y mantener
  sincronizados bidireccionalmente los apuntes de `Apuntes/Clases/` creados en
  Windows con sus miniaturas reales, aunque estés fuera de tu Wi-Fi local. Si
  ambos dispositivos editaron el mismo cuaderno offline, Android resguarda la
  copia remota como `<Título> (conflicto PC)` sin sobrescribir tus trazos.
- Desde **+ Insertar** en el editor de Android (`v1.1.0`) también cuentas con
  **Fórmula LaTeX (`Σ`) offline**, **Puntero láser** (`Pluma`/`Resaltador`),
  **Modo presentación** inmersivo y **Audio sincronizado** (`.m4a` + `fn`/`ts`).
  Las futuras versiones se notifican y descargan directamente desde
  `Apuntes/app/actualizaciones.json`.

---

## 4. Clasificación Automática y `conexion.toml`

El archivador infiere materia, fecha y título limpiando prefijos de cámara y
marcas de tiempo:

| Archivo entrante | Materia | Fecha | Título |
|---|---|---|---|
| `mat/Integrales impropias.xopp` | Matemáticas | fecha del archivo | Integrales impropias |
| `Matemáticas - Integrales.pdf` | Matemáticas | fecha del archivo | Integrales |
| `Nota 2026-09-01 Derivadas.pdf` | Sin clasificar | 2026-09-01 | Derivadas |
| `IMG_20260902_101500.jpg` | Sin clasificar | 2026-09-02 | Foto 10:15 |

Si el mismo contenido llega por dos vías distintas, el duplicado se mueve a
`_Duplicados` conservando la copia mejor clasificada. **Nunca se borra nada.**

Ejemplo mínimo de `conexion.toml` (ver plantilla completa en
[`conexion.toml.example`](conexion.toml.example)):

```toml
[rutas]
raiz          = "auto"
buzon_tableta = "auto"
entrada       = "Entrada"
apuntes       = "Clases"
duplicados    = "_Duplicados"

[pc]
archivar = true   # true solo en la PC principal; false en la laptop / 2-en-1

[servidor]
puerto = 8787
clave  = ""       # vacía = se genera automáticamente en el primer arranque

[materias]
mat  = "Matemáticas"
fis  = "Física General"
prog = "Programación"
quim = "Química"
hist = "Historia Universal"
ing  = "Inglés"
```

---

## 5. Compilación Reproducible desde el Código Fuente

### Requisitos de compilación

- **JDK 21 LTS** (con `jlink` y `jpackage`, ej. Eclipse Temurin 21).
- **Gradle 9.1.0** (incluido en `windows/` / `tableta/` o vía `gradle.bat`).
- **MSYS2 UCRT64 (`g++` x64)** únicamente si deseas recompilar
  `apuntes_winink.dll` desde C++.
- **Android SDK** únicamente si deseas compilar el APK de `tableta/`.

### 5.1 Compilar el puente nativo Windows Ink (`apuntes_winink.dll`)

```powershell
powershell -ExecutionPolicy Bypass -File windows\native\compilar_dll.ps1
```

Compila `windows/native/apuntes_winink.cpp` enlazando estáticamente `libgcc` y
`libstdc++` (sin dependencias externas, solo DLLs estándar de Windows) y deposita
el binario en `windows/app/src/main/resources/native/win-x64/apuntes_winink.dll`.

### 5.2 Regenerar el icono oficial «Papel Calmo» (`Apuntes.ico`)

```powershell
java windows/scripts/GenerarIconoPapelCalmo.java windows/app/iconos/Apuntes.ico
```

### 5.3 Empaquetar Release de Windows (`Apuntes.msi` + Portable ZIP)

```powershell
powershell -ExecutionPolicy Bypass -File windows\scripts\empaquetar_release.ps1
```

Opciones útiles:
- `-RecompilarDll`: recompila `apuntes_winink.dll` antes de empaquetar.
- `-RegenerarIcono`: vuelve a generar `windows/app/iconos/Apuntes.ico`.
- `-OmitirTests`: omite la ejecución previa de tests JVM.
- `-InstalarLocal`: actualiza además la instalación local en
  `%LOCALAPPDATA%\Apuntes\app\Apuntes.exe`.

Artefactos generados en `windows/app/build/release/` (ignorados por Git):
- `Apuntes-1.1.0.msi` (instalador Windows con JRE `jlink` mínimo y asociación `.xopp`).
- `Apuntes-1.1.0-Windows-Portable.zip` (carpeta portable lista para descomprimir,
  incluyendo `conexion.toml.example` y `LEEME_PORTABLE.txt`, sin secretos ni
  datos personales).
- `SHA256SUMS.txt` (sumas de verificación).

### 5.4 Compilar la app Android (`Apuntes.apk`)

```powershell
gradle -p tableta :app:assembleRelease
```

El APK se genera en `tableta/app/build/outputs/apk/release/app-release.apk`.

### 5.5 Ejecutar todas las pruebas

```powershell
# Núcleo compartido (.xopp, formas, selección, espacio vertical, reglas)
gradle -p nucleo test

# Aplicación Windows (motor Skia, PDF, biblioteca, archivador, servidor, paridad Xournal++)
gradle -p windows :app:test

# Aplicación Android (unit tests + builds debug/release + lint vital)
gradle -p tableta :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintVitalRelease

# Backend CLI Python (headless)
python -m unittest discover -s tests -v
```

---

## 6. Utilidades CLI Python (Headless)

La antigua interfaz Tkinter (`conexion/escritorio.py`) fue retirada y sustituida
por la aplicación nativa `Apuntes.exe`. Las utilidades de línea de comandos del
backend Python siguen disponibles para mantenimiento o automatización:

| Orden (`python -m conexion <orden>` o `conexion.cmd <orden>`) | Función |
|---|---|
| `conexion app` | Abre el ejecutable nativo `Apuntes.exe` instalado en Windows |
| `conexion ingerir` | Procesa las bandejas (`Entrada/` y `Apuntes-tableta/`) una vez y sale |
| `conexion buscar <texto>` | Busca apuntes en el índice SQLite desde terminal |
| `conexion estado` | Muestra el estado de bandejas, archivo y rol de la PC |
| `conexion reconciliar` | Reconstruye el índice SQLite a partir de los archivos en disco |
| `conexion arrancar` | Ejecuta vigilante + visor web headless (`:8787`) sin ventana gráfica |
| `conexion ocr` | Procesa OCR opcional sobre apuntes (desactivado por defecto: `motor = "ninguno"`) |
