# Plan de Corrección Forense — Fase 5 (`F5.A1`–`F5.A12`)

> **Archivo vivo de control para continuidad entre chats.**
> Base estable de referencia: commit `d372082` (`izo-sdlg/apuntes`, rama `main`).
> Plan maestro de reglas `R1`–`R6`: [`PLAN_EJECUCION.md`](PLAN_EJECUCION.md).
> Especificación visual 1:1 («Papel Calmo»): [`diseno/ESPECIFICACION_DISENO.md`](diseno/ESPECIFICACION_DISENO.md).

---

## 📍 Punto de Continuación Actual

- **Estado:** `✅ CERRADO OFICIALMENTE (100%)` (`12 / 12` ítems `F5.A1`–`F5.A12` aprobados por el usuario, `207/207` tests en verde, instalados en Honor Pad 9 + PC local y publicados en Google Drive `Apuntes/app/actualizaciones.json`, `izo-sdlg/apuntes` (`main`) e `izo-sdlg/descargas-personales` (`v1.1.3`)).
- **Cierre oficial:** `🔒 CIERRE OFICIAL FASE 5` marcado `[x]` en [`PLAN_EJECUCION.md`](PLAN_EJECUCION.md) el `2027-01-01`.
- **Release final:** **`v1.1.3` (`versionCode = 6`)** con MSI, Portable ZIP y APK Release verificados por SHA-256.

---

## 📋 Tablero de Correcciones (`F5.A1`–`F5.A8`)

| ID | Problema / Requisito | Estado | Archivos principales |
|---|---|---|---|
| `F5.A6` | Blindaje materias `Calc (1)` / colisiones Drive, lock anti-doble `Archivador` y fix del actualizador/badge Windows | `[x]` | `ManifiestoSincronizacionDrive.kt`, `GestorMateriasPuro.kt`, `ConfigToml.kt`, `ArchivadorBandejas.kt`, `BibliotecaDesktopViewModel.kt`, `ActualizadorDesktop.kt`, `PantallaBibliotecaDesktop.kt`, `windows/app/build.gradle.kts` |
| `F5.A5` | Regresión sync Drive Android (velocidad, `En cola · Drive` atascado, bajada PC → Tablet, cero duplicados `(conflicto PC)`, fallback `Sin clasificar`, `PATCH` seguro en `Drive.java`) | `[x]` | `SincronizadorBidireccional.kt`, `RepositorioApuntes.kt`, `BibliotecaViewModel.kt`, `TransferenciaViewModel.kt`, `Drive.java` |
| `F5.A1` | Deselección directa 1:1 con Windows (herramientas + **2.º toque en Reglas quita Regla/Escuadra/Compás activa**) | `[x]` | `EditorViewModel.kt`, `BarraFlotanteApple.kt`, `PantallaEditor.kt`, `EditorDesktopViewModel.kt` |
| `F5.A2` | Quitar control `Estab.` del popover del Bolígrafo y fijar `NivelEstabilizador.OFF` | `[x]` | `BarraFlotanteApple.kt`, `EditorViewModel.kt`, `PantallaEditor.kt` |
| `F5.A8` | **Círculo blanco del Borrador atascado** tras mantener presionado («Punta quieta») para cambiar a Bolígrafo | `[x]` | `PantallaEditor.kt`, `GestorEntradaStylus.kt`, `VistaLienzo.kt` |
| `F5.A3` | Hit-test de selección alineado en `dp` (`density`) + arrastre fluido 120 Hz **sin saltos** (trazos y texto) + no cancelar arrastre por «Punta quieta» | `[x]` | `EditorViewModel.kt`, `EstadoMotoresAvanzados.kt`, `VistaLienzo.kt`, `CacheTeselas.kt`, `GestorEntradaStylus.kt`, `PantallaEditor.kt` |
| `F5.A4` | Audio directo sobre la hoja (ficha/marcador visible y clicable 1-toque + lista directa de `.m4a` del cuaderno en la píldora, sin exigir «tocar un trazo», compatible `.xopp` v4) | `[x]` | `GrabadorAudio.kt`, `EditorViewModel.kt`, `VistaLienzo.kt`, `PantallaEditor.kt`, `EstadoMotoresAvanzados.kt` |
| `F5.A7` | Unit tests de cada corrección + 4 suites en verde (`nucleo` 52/52, `windows` 60/60, `tableta` 81/81 + `lintVitalRelease`, Python 3/3) + instalación y verificación en Honor Pad 9 (`AMABUN5123G09352`, `PID 32289`) | `[x]` | Suites de tests + APK Release en Honor Pad 9 |
| `F5.A9` | Fichas de audio más grandes y cómodas (`42 dp`, badge vectorial `▶`/`❚❚`, `BarraAudioPapelCalmo` `46 dp`) + migración/normalización de materias ocultas (`Cálculo II`, `Calc`, `Calc (1)`) a `Sin clasificar` en Tablet y PC | `[x]` | `VistaLienzo.kt`, `EditorViewModel.kt`, `PantallaEditor.kt`, `RepositorioApuntes.kt`, `BibliotecaViewModel.kt`, `BibliotecaDesktopViewModel.kt` |
| `F5.A10` | Sincronización de archivos `.m4a` entre Tablet y Windows + fichas `42 dp` y reproducción nativa de audio en Windows (`PresentationCore MediaPlayer`) | `[x]` | `UtilAudioXopp.kt`, `Envio.java`, `Drive.java`, `RepositorioApuntes.kt`, `ArchivadorBandejas.kt`, `BibliotecaDesktopViewModel.kt`, `ControladorAudioDesktop.kt`, `EditorDesktopViewModel.kt`, `LienzoDesktop.kt`, `PantallaEditorDesktop.kt` |
| `F5.A11` | Corrección forense integral de audio `.m4a`: reconciliación Drive en `AL_DIA` (con anti-resubida), emparejamiento `.m4a` ↔ `.xopp` por `fn` + normalización `:`/`General` en `ArchivadorBandejas`, vigilancia en vivo `VigilanteDrive` y fix del worker PowerShell STA (`ReadLineAsync` + estado en hashtable) en `ControladorAudioDesktop` | `[x]` | `UtilAudioXopp.kt`, `Envio.java`, `Drive.java`, `RepositorioApuntes.kt`, `SincronizadorBidireccional.kt`, `EditorViewModel.kt`, `ServidorLocalDesktop.kt`, `ArchivadorBandejas.kt`, `VigilanteDrive.kt`, `ControladorAudioDesktop.kt`, `EditorDesktopViewModel.kt`, `PantallaEditorDesktop.kt`, `BibliotecaDesktopViewModel.kt`, `MainDesktop.kt` |
| `F5.A12` | Quitar cápsula flotante fija `Audio 1 \| Clips` en reposo + botón desplegable «Índice de Audios» en cápsula superior derecha que navega a la página/posición del clip y lo resalta con parpadeo sutil para reproducirlo desde la hoja (Windows + Android) | `[x]` | `UtilAudioXopp.kt`, `IconosPapelCalmo.kt`, `EstadoMotoresAvanzadosDesktop.kt`, `EditorDesktopViewModel.kt`, `IslaDocumentosDesktop.kt`, `PantallaEditorDesktop.kt`, `LienzoDesktop.kt`, `EstadoMotoresAvanzados.kt`, `EditorViewModel.kt`, `PantallaEditor.kt`, `VistaLienzo.kt` |

---

## 🔍 Causas Raíz Verificadas (Auditoría Forense vs `d10075a`)

### 1. `F5.A6` — Materias fantasma `Calc (1)`, doble `Archivador` y badge/actualizador Windows
- **Evidencia real en Drive:** `G:\Mi unidad\Apuntes\materias.json` tiene `materias: []` y `ocultas: ["calc", "calculo ii", ...]`, pero `Clases\` tenía `Calc` y `Calc (1)`.
- **Causa raíz 1 (Android):** `BibliotecaViewModel.resolverMateriaDestino()` caía en el fallback fijo `"Cálculo II" to "calc"` cuando no había ninguna materia visible, enviando notas a `Apuntes-tableta/calc/`.
- **Causa raíz 2 (Windows):** `ConfigToml.cargar()` tenía `archivar = true` por defecto al no encontrar `conexion.toml` en otra carpeta de instalación; PC y Laptop corrieron `ArchivadorBandejas` a la vez sobre Drive con `materiasAlias` vacío → ambos crearon `Clases\Calc` → Drive generó `Clases\Calc (1)` y `(conflicto AÑA ...)`.
- **Causa raíz 3 (`nucleo/`):** `ManifiestoSincronizacionDrive` / `GestorMateriasPuro` no quitaban sufijos de colisión Drive `\s*\(\d+\)$`, por lo que `Calc (1)` evadió `ocultas`.
- **Causa raíz 4 (Actualizador Windows):**
  - En `PantallaBibliotecaDesktop.kt`, el badge de la esquina inferior izquierda (`PC + Drive`) mostraba `dispAct.versionName` (`v1.1.0` disponible) en vez de la versión instalada (`v1.0.2`), dando la impresión de estar ya en `v1.1.0`.
  - En `ActualizadorDesktop.kt`, `preferirPortable` comprobaba `File(...).isFile` sin refrescar Drive Stream, y `escribirScriptMsi` relanzaba `$exe = '$exePs'` (el `.exe` viejo) sin revisar `$p.ExitCode` de `msiexec`.
  - En `windows/app/build.gradle.kts`, los valores fallback aún eran `2` / `"1.0.2"`.

### 2. `F5.A5` — Regresión de sincronización Drive en Android
- **Duplicados `(conflicto PC)` (`✓ Local` junto a `✓ Sincronizado`):** `SincronizadorBidireccional.asegurarSemillaBase()` dejaba `hashBaseDrive == ""` cuando `estadoSync != SINCRONIZADO`; `MotorDecisionSyncBidireccional.decidir()` entraba en `RESGUARDAR_CONFLICTO` sin base previa y creaba copias locales duplicadas.
- **Bloqueo PC → Tableta:** `tieneCambiosLocales` incluía `reg.estadoSync == EstadoSync.LOCAL`, bloqueando `DESCARGAR_REMOTO`.
- **Bucle de reaparición:** `sincronizarConPcLan()` auto-subía toda nota `LOCAL` ausente en la PC (incluyendo copias `(conflicto PC)` o notas recién borradas).
- **Atasco en `En cola · Drive`:** Si PC1 entregaba por LAN mientras Drive fallaba una vez, o si `md5Local == pareja.huella` ya estaba en Drive, `AL_DIA` nunca limpiaba la cola `Envio` ni actualizaba SQLite a `SINCRONIZADO`.
- **Riesgo en `Drive.java`:** `subirOActualizar` hacía `PATCH` con `removeParents=<Clases/...>&addParents=<Apuntes-tableta/...>` sacando archivos ya archivados de `Apuntes/Clases/` cuando `ArchivadorBandejas` los movió conservando el mismo `fileId`.
- **Lentitud:** `TransferenciaViewModel.sincronizarAhora()` probaba `PC1`/`PC2` dos veces y llamaba a `sincronizarConPcLan()` secuencialmente con timeouts LAN.

### 3. `F5.A1` — Reglas sin deselección directa al 2.º toque
- Todas las herramientas con popover (`PEN`, `HIGHLIGHTER`, `ERASER`, `LASSO`, `SHAPES`) ya deseleccionan al 2.º toque con popover abierto, pero el botón **Reglas** solo alternaba `PopoverEditor.RULES` sin quitar `instrumentoActivo` al volver a tocarlo.
- Solución: `alPulsarBotonReglas()` en `EditorViewModel` (y equivalente en `EditorDesktopViewModel`): si hay regla activa y su popover está abierto (2.º toque) → cierra popover y quita el instrumento (`NINGUNO`); si no estaba abierto → abre popover; también se resalta `+` cuando `TEXTO`/`LASER`/`PLAY_AUDIO` están activos.

### 4. `F5.A2` — Estabilizador (`Estab.`)
- Retirar la fila `Estab.` de `PopoverBoligrafo` en `BarraFlotanteApple.kt` y mantener `NivelEstabilizador.OFF` fijo en `EditorViewModel.kt`.

### 5. `F5.A8` — Círculo blanco del Borrador atascado al usar «Punta quieta»
- **Causa raíz exacta:** Al mantener presionado con el Borrador activo, `ACTION_DOWN` entra a `GestorEntradaStylus` (`LAPIZ_INTERCEPTADO`) → `interceptarEntradaLapiz` llama a `lienzo.iniciarBorrado(...)` (`cursorBorradorActivo = true`). A los 460 ms «Punta quieta» dispara `alInvocarBarraFlotante()` y luego `GestorEntradaStylus` omite `ACTION_UP` en `interceptarEntradaLapiz` (`if (!eraInvocacionBarra)`). Como `alInvocarBarraFlotante()` no llamaba a `lienzo.finalizarBorrado()`/`cancelarBorrado()`, `cursorBorradorActivo` quedaba en `true` indefinidamente incluso al cambiar a Bolígrafo.
- **Solución:** Cancelar/finalizar el borrado en `alInvocarBarraFlotante()`, en `GestorEntradaStylus.cancelarLapiz()`, y en `PantallaEditor` al cambiar `herramientaActiva != ERASER`.

### 6. `F5.A3` — Hit-test de selección y arrastre suave 120 Hz
- **Hit-test:** `EditorViewModel.hitTestSeleccionActiva()` no recibía `densidad` (`1.8` en Honor Pad 9), desalineando `ROTAR` (`26f / escala` vs `26f * densidad` en `VistaLienzo`) y haciendo que `tolPt >= 12pt` en las 4 esquinas invadiera el interior de cajas de texto y trazos pequeños.
- **Saltos al arrastrar:** `moverArrastreSeleccion()` mutaba `pagina.capas` y llamaba a `onReindexarPaginaLienzo` + `onRefrescarRegionLienzo` en cada `ACTION_MOVE` (246 Hz). Solución: ocultar temporalmente los IDs seleccionados en `CacheTeselas` (1 sola invalidación al iniciar), dibujar los elementos transformados en vivo en el overlay de `VistaLienzo` a 120 Hz (compartiendo `dibujarTextoElemento`), y consolidar + reindexar + invalidar teselas 1 sola vez en `finalizarArrastreSeleccion()`.
- **Punta quieta durante arrastre:** Evitar que `maquinaPuntaQuieta` cancele un arrastre activo de selección, imagen o instrumento en `GestorEntradaStylus.kt`.

### 7. `F5.A4` — Audio directo sobre la hoja
- Quitar el chip muerto `"Toca un trazo"` y el mensaje `"Este trazo no tiene audio asociado"`.
- Al grabar audio (o tocar la hoja en modo Audio), colocar un **marcador/ficha visible de audio** en la hoja (almacenado como trazo ancla con `audioFn`/`audioTs` 100 % válido en `.xopp` v4 / Xournal++ 1.3.8), dibujado como cápsula Papel Calmo `▶ mm:ss` clicable en 1 toque (dedo o lápiz).
- Añadir en `BarraAudioPapelCalmo` acceso directo a la lista de todos los clips `.m4a` del cuaderno (reproducir/pausar/eliminar) para que ninguna grabación quede oculta.

---

## ⚙️ Entorno y Comandos de Verificación

- **JDK 21:** `C:\Program Files\Eclipse Adoptium\jdk-21.0.12.101-hotspot`
- **Gradle 9.1.0:** `C:\Users\USUARio\.gradle\wrapper\dists\gradle-9.1.0-bin\9agqghryom9wkf8r80qlhnts3\gradle-9.1.0\bin\gradle.bat`
- **Honor Pad 9 ADB serial:** `AMABUN5123G09352` (NO tocar otros dispositivos)
- **4 Suites:**
  1. `gradle.bat -p nucleo test`
  2. `gradle.bat -p windows :app:test`
  3. `gradle.bat -p tableta :app:testDebugUnitTest :app:lintVitalRelease :app:assembleDebug :app:assembleRelease`
  4. `python -m unittest discover -s tests`
- **Reglas inviolables:** `0` imports `androidx.compose.material3`, 100 % Papel Calmo (`appleGlass` `26dp`), API 24+, 0 secretos/IPs/archivos personales en git.
