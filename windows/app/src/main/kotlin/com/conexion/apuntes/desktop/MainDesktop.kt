package com.conexion.apuntes.desktop

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.conexion.apuntes.desktop.biblioteca.BibliotecaDesktopViewModel
import com.conexion.apuntes.desktop.biblioteca.ControladorScrollTactilBiblioteca
import com.conexion.apuntes.desktop.biblioteca.PantallaBibliotecaDesktop
import com.conexion.apuntes.desktop.datos.PreferenciasDesktop
import com.conexion.apuntes.desktop.editor.EditorDesktopViewModel
import com.conexion.apuntes.desktop.editor.HerramientaEditorDesktop
import com.conexion.apuntes.desktop.editor.PantallaEditorDesktop
import com.conexion.apuntes.desktop.editor.PopoverEditorDesktop
import com.conexion.apuntes.desktop.entrada.AcumuladorDiagnosticoLapiz
import com.conexion.apuntes.desktop.entrada.DetectorModoDispositivo
import com.conexion.apuntes.desktop.entrada.PantallaDiagnosticoLapizWindows
import com.conexion.apuntes.desktop.entrada.PuenteWinInk
import com.conexion.apuntes.desktop.tema.IconoVentanaPapelCalmo
import com.conexion.apuntes.desktop.tema.TemaPapelCalmo
import com.conexion.apuntes.documento.CodecXopp
import com.conexion.apuntes.documento.ConstantesXopp
import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.EstiloFondoSolido
import com.conexion.apuntes.documento.FondoPagina
import com.conexion.apuntes.documento.HerramientaTrazo
import com.conexion.apuntes.documento.OrientacionPagina
import com.conexion.apuntes.documento.Pagina
import com.conexion.apuntes.documento.TamanoHojaPreset
import kotlinx.coroutines.delay
import java.awt.Dimension
import java.awt.FileDialog
import java.awt.Frame
import java.awt.Rectangle
import java.awt.Robot
import java.awt.datatransfer.DataFlavor
import java.awt.dnd.DnDConstants
import java.awt.dnd.DropTarget
import java.awt.dnd.DropTargetAdapter
import java.awt.dnd.DropTargetDropEvent
import java.awt.event.WindowEvent
import java.awt.event.WindowFocusListener
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import javax.imageio.ImageIO
import javax.swing.SwingUtilities
import kotlin.concurrent.thread

/**
 * Crea un [Documento] de verificación en `nucleo/` y ejecuta un round-trip `.xopp` v4 en memoria
 * (validado por `SistemaVisualPapelCalmoTest`).
 */
internal fun crearDocumentoPruebaNucleo(): Pair<Documento, Int> {
    val fondo = FondoPagina.Solido(
        colorArgb = 0xFFFAF8F4.toInt(),
        estilo = EstiloFondoSolido.GRAPH,
        config = ConstantesXopp.CONFIG_CUADRICULA_BORDE_NEGRITA_5,
    )
    val pagina = Pagina.crear(TamanoHojaPreset.A4, OrientacionPagina.VERTICAL, fondo)
    val capa = pagina.capas[0]

    capa.elementos.add(
        ElementoPagina.Trazo(
            tool = HerramientaTrazo.HIGHLIGHTER,
            colorArgb = 0x7FF6D365,
            anchoBase = 16f,
            puntos = floatArrayOf(78f, 118f, 340f, 118f),
        ),
    )
    capa.elementos.add(
        ElementoPagina.Trazo(
            tool = HerramientaTrazo.PEN,
            colorArgb = 0xFF007AFF.toInt(),
            anchoBase = 2.26f,
            puntos = floatArrayOf(
                84f, 190f, 118f, 160f, 152f, 186f, 188f, 152f, 224f, 184f,
                266f, 164f, 304f, 182f, 348f, 158f, 390f, 180f, 440f, 166f,
            ),
        ),
    )
    capa.elementos.add(
        ElementoPagina.Trazo(
            tool = HerramientaTrazo.PEN,
            colorArgb = 0xFF1D1F24.toInt(),
            anchoBase = 1.41f,
            puntos = floatArrayOf(84f, 250f, 140f, 246f, 196f, 252f, 258f, 244f, 320f, 250f, 386f, 248f),
        ),
    )
    capa.elementos.add(
        ElementoPagina.Trazo(
            tool = HerramientaTrazo.PEN,
            colorArgb = 0xFFD9383A.toInt(),
            anchoBase = 1.41f,
            puntos = floatArrayOf(84f, 316f, 130f, 304f, 175f, 324f, 230f, 302f, 280f, 318f),
        ),
    )
    capa.elementos.add(
        ElementoPagina.Trazo(
            tool = HerramientaTrazo.PEN,
            colorArgb = 0xFF2A8C55.toInt(),
            anchoBase = 1.41f,
            puntos = floatArrayOf(310f, 316f, 360f, 302f, 412f, 320f, 468f, 305f, 512f, 316f),
        ),
    )
    capa.elementos.add(
        ElementoPagina.Trazo(
            tool = HerramientaTrazo.PEN,
            colorArgb = 0xFF007AFF.toInt(),
            anchoBase = 2.26f,
            puntos = floatArrayOf(110f, 690f, 175f, 665f, 240f, 705f, 310f, 670f, 385f, 705f, 460f, 675f),
        ),
    )

    val original = Documento(
        docId = "win_w1_demo",
        titulo = "Cálculo II · Integrales",
        materiaCorta = "calc",
        paginas = mutableListOf(pagina),
    )
    val bytes = ByteArrayOutputStream().use { baos ->
        CodecXopp.escribir(original, baos)
        baos.toByteArray()
    }
    val recargado = CodecXopp.leer(
        input = ByteArrayInputStream(bytes),
        docId = original.docId,
        tituloPorDefecto = original.titulo,
        materiaCorta = original.materiaCorta,
    )
    return recargado to bytes.size
}

private enum class PantallaActivaDesktop {
    BIBLIOTECA,
    EDITOR,
    DIAGNOSTICO,
}

fun main(args: Array<String>) {
    val smokeMs = args.firstOrNull { it.startsWith("--smoke-test-ms=") }
        ?.substringAfter("=")
        ?.toLongOrNull()
    val capturaDir = args.firstOrNull { it.startsWith("--captura-dir=") }
        ?.substringAfter("=")
        ?.takeIf { it.isNotBlank() }
        ?.let { File(it) }
    val archivoInicial = args.firstOrNull {
        !it.startsWith("--") && (it.endsWith(".xopp", ignoreCase = true) || it.endsWith(".pdf", ignoreCase = true))
    }
        ?.let { File(it) }
        ?.takeIf { it.isFile }
    val vistaInicialArg = args.firstOrNull { it.startsWith("--vista=") }
        ?.substringAfter("=")
        ?.lowercase()
    val pantallaInicial = when {
        vistaInicialArg == "diagnostico" -> PantallaActivaDesktop.DIAGNOSTICO
        vistaInicialArg == "editor" || archivoInicial != null -> PantallaActivaDesktop.EDITOR
        else -> PantallaActivaDesktop.BIBLIOTECA
    }

    application {
        val dirDatosApp = remember { EditorDesktopViewModel.directorioDatosPorDefecto() }
        val prefsIniciales = remember {
            if (smokeMs != null) PreferenciasDesktop() else PreferenciasDesktop.cargar(dirDatosApp)
        }
        val windowState = rememberWindowState(
            size = DpSize(1280.dp, 820.dp),
            position = WindowPosition(Alignment.Center),
        )
        var esOscuro by remember { mutableStateOf(prefsIniciales.modoNoche) }
        var pantallaActiva by remember { mutableStateOf(pantallaInicial) }
        var haAbiertoEditor by remember { mutableStateOf(pantallaInicial == PantallaActivaDesktop.EDITOR) }
        var tickAbrirNuevoCuaderno by remember { mutableStateOf(0) }
        val searchFocusRequester = remember { FocusRequester() }
        val controladorScrollBiblioteca = remember { ControladorScrollTactilBiblioteca() }

        val puenteWinInk = remember { PuenteWinInk() }
        val detectorModo = remember {
            DetectorModoDispositivo(
                proveedorSlateMode = { puenteWinInk.obtenerSlateModeRaw() },
                proveedorTactilIntegrada = { puenteWinInk.tienePantallaTactilIntegrada() },
                proveedorDigitizerCaps = { puenteWinInk.obtenerDigitizerCaps() },
                proveedorMaxTouches = { puenteWinInk.obtenerMaxTouches() },
            )
        }
        val estadoModo by detectorModo.estado.collectAsState()
        var hookInstalado by remember { mutableStateOf(false) }
        var dpiVentana by remember { mutableStateOf(96) }
        var tickRender by remember { mutableStateOf(0L) }
        var ventanaAwt by remember { mutableStateOf<Frame?>(null) }
        val dialogoEnCurso = remember { AtomicBoolean(false) }
        var ultimaCarpetaXopp by remember {
            mutableStateOf<File?>(
                archivoInicial?.parentFile
                    ?: prefsIniciales.ultimaCarpetaXopp?.let(::File)?.takeIf { it.isDirectory },
            )
        }
        var ultimaCarpetaImagen by remember {
            mutableStateOf<File?>(prefsIniciales.ultimaCarpetaImagen?.let(::File)?.takeIf { it.isDirectory })
        }
        var ultimaCarpetaPdf by remember {
            mutableStateOf<File?>(
                archivoInicial?.takeIf { it.name.endsWith(".pdf", ignoreCase = true) }?.parentFile
                    ?: prefsIniciales.ultimaCarpetaPdf?.let(::File)?.takeIf { it.isDirectory },
            )
        }

        val editorVm = remember {
            EditorDesktopViewModel(
                directorioDatosApp = dirDatosApp,
                onSolicitarRepintado = { tickRender++ },
                relojMonotonicoMs = { puenteWinInk.obtenerTickMs() },
            ).also { vm ->
                vm.aplicarPreferenciasIniciales(
                    barraFijada = prefsIniciales.barraFijada,
                    umbralPuntaQuietaMs = prefsIniciales.umbralPuntaQuietaMs,
                    recolorearPdfNoche = prefsIniciales.recolorearPdfNoche,
                )
                vm.actualizarModoNoche(prefsIniciales.modoNoche)
                if (archivoInicial != null) {
                    if (archivoInicial.name.endsWith(".pdf", ignoreCase = true)) {
                        vm.importarPdfParaAnotar(archivoInicial)
                    } else {
                        vm.abrirArchivoXopp(archivoInicial)
                    }
                }
            }
        }
        val bibliotecaVm = remember {
            BibliotecaDesktopViewModel(
                directorioDatosApp = dirDatosApp,
                iniciarServiciosRedAlCrear = (smokeMs == null),
                onArchivoRemotoActualizado = { archivo, sha ->
                    SwingUtilities.invokeLater {
                        editorVm.manejarCambioRemotoDrive(archivo, sha)
                    }
                },
                onArchivosEliminados = { archivos, docIds ->
                    SwingUtilities.invokeLater {
                        val quedanAbiertas = editorVm.cerrarPestanasDeArchivosEliminados(archivos, docIds)
                        if (!quedanAbiertas) {
                            haAbiertoEditor = false
                        }
                    }
                },
                onAudiosActualizados = {
                    SwingUtilities.invokeLater {
                        editorVm.refrescarAudiosActivos()
                    }
                },
                onSolicitarCierreParaActualizar = {
                    SwingUtilities.invokeLater {
                        puenteWinInk.desinstalar()
                        editorVm.guardarEstadoAlCerrar()
                        exitApplication()
                    }
                },
            ).also { bvm ->
                editorVm.vincularVigilanteDrive(bvm.vigilanteDrive)
            }
        }
        val uiEditor by editorVm.ui.collectAsState()
        val acumuladorDiagnostico = remember {
            AcumuladorDiagnosticoLapiz(escalaDpiProveedor = { dpiVentana / 96f })
        }

        // Persistir preferencias (Noche Mate, barra fijada, Punta quieta, modo noche PDF, últimas carpetas) al cambiar
        LaunchedEffect(
            esOscuro,
            uiEditor.barraFijada,
            uiEditor.umbralPuntaQuietaMs,
            uiEditor.recolorearPdfNoche,
            ultimaCarpetaXopp,
            ultimaCarpetaImagen,
            ultimaCarpetaPdf,
        ) {
            if (smokeMs == null) {
                PreferenciasDesktop.guardar(
                    dirDatosApp,
                    PreferenciasDesktop(
                        modoNoche = esOscuro,
                        barraFijada = uiEditor.barraFijada,
                        umbralPuntaQuietaMs = uiEditor.umbralPuntaQuietaMs,
                        recolorearPdfNoche = uiEditor.recolorearPdfNoche,
                        ultimaCarpetaXopp = ultimaCarpetaXopp?.absolutePath,
                        ultimaCarpetaImagen = ultimaCarpetaImagen?.absolutePath,
                        ultimaCarpetaPdf = ultimaCarpetaPdf?.absolutePath,
                    ),
                )
            }
        }

        // Sincronizar modo de dispositivo (Auto bisagra 360° / manual) y tema con el Editor + barra de título Win11
        LaunchedEffect(estadoModo.esTablet2en1) {
            editorVm.aplicarModoDispositivo(estadoModo.esTablet2en1)
        }
        LaunchedEffect(esOscuro, hookInstalado) {
            editorVm.actualizarModoNoche(esOscuro)
            if (hookInstalado) {
                puenteWinInk.aplicarTemaVentana(esOscuro)
            }
        }

        fun ejecutarDialogoArchivo(
            padre: Frame,
            esGuardar: Boolean,
            titulo: String,
            nombreSugerido: String?,
            carpetaInicial: File?,
            etiquetaFiltro: String,
            patronFiltro: String,
            extensionDefecto: String?,
            indiceFiltroInicial: Int = 1,
            onElegido: (File) -> Unit,
        ) {
            if (!dialogoEnCurso.compareAndSet(false, true)) return
            if (puenteWinInk.disponible) {
                // Ejecutar COM IFileOpenDialog / IFileSaveDialog en hilo STA dedicado:
                // explorador moderno Windows 11 en modo oscuro sin congelar el repintado de la ventana.
                thread(start = true, isDaemon = true, name = "apuntes-win11-file-dialog") {
                    try {
                        val elegido = puenteWinInk.mostrarDialogoArchivoNativo(
                            esGuardar = esGuardar,
                            titulo = titulo,
                            nombreSugerido = nombreSugerido,
                            carpetaInicial = carpetaInicial,
                            etiquetaFiltro = etiquetaFiltro,
                            patronFiltro = patronFiltro,
                            extensionDefecto = extensionDefecto,
                            indiceFiltroInicial = indiceFiltroInicial,
                            forzarOscuro = esOscuro,
                        )
                        if (elegido != null) {
                            SwingUtilities.invokeLater { onElegido(elegido) }
                        }
                    } finally {
                        dialogoEnCurso.set(false)
                    }
                }
            } else {
                try {
                    val fd = FileDialog(padre, titulo, if (esGuardar) FileDialog.SAVE else FileDialog.LOAD)
                    if (carpetaInicial?.isDirectory == true) fd.directory = carpetaInicial.absolutePath
                    if (!nombreSugerido.isNullOrBlank()) fd.file = nombreSugerido
                    fd.isVisible = true
                    val dir = fd.directory
                    val file = fd.file
                    if (dir != null && file != null) {
                        onElegido(File(dir, file))
                    }
                } finally {
                    dialogoEnCurso.set(false)
                }
            }
        }

        fun abrirDialogoXopp(padre: Frame) {
            val carpeta = ultimaCarpetaXopp
                ?: editorVm.pestanaActiva.archivoDestino?.parentFile
                ?: bibliotecaVm.config.apuntes
            ejecutarDialogoArchivo(
                padre = padre,
                esGuardar = false,
                titulo = "Abrir cuaderno (.xopp) o importar PDF",
                nombreSugerido = null,
                carpetaInicial = carpeta,
                etiquetaFiltro = "Cuadernos y PDFs (*.xopp;*.pdf)|Cuadernos Xournal++ (*.xopp)|Documentos PDF (*.pdf)",
                patronFiltro = "*.xopp;*.pdf|*.xopp|*.pdf",
                extensionDefecto = "xopp|xopp|pdf",
            ) { archivo ->
                if (archivo.name.endsWith(".pdf", ignoreCase = true)) {
                    ultimaCarpetaPdf = archivo.parentFile
                    editorVm.importarPdfParaAnotar(archivo)
                } else {
                    ultimaCarpetaXopp = archivo.parentFile
                    editorVm.abrirArchivoXopp(archivo)
                }
                haAbiertoEditor = true
                pantallaActiva = PantallaActivaDesktop.EDITOR
            }
        }

        fun abrirDialogoImportarPdf(padre: Frame, materiaBiblioteca: String? = null, tituloOpcional: String? = null) {
            val carpeta = ultimaCarpetaPdf ?: ultimaCarpetaXopp ?: bibliotecaVm.config.apuntes
            ejecutarDialogoArchivo(
                padre = padre,
                esGuardar = false,
                titulo = "Importar PDF para anotar",
                nombreSugerido = null,
                carpetaInicial = carpeta,
                etiquetaFiltro = "Documentos PDF (*.pdf)",
                patronFiltro = "*.pdf",
                extensionDefecto = "pdf",
            ) { archivo ->
                ultimaCarpetaPdf = archivo.parentFile
                if (materiaBiblioteca != null) {
                    val creado = bibliotecaVm.importarPdfEnBiblioteca(archivo, materiaBiblioteca, tituloOpcional)
                    if (creado != null) {
                        editorVm.abrirArchivoXopp(creado)
                    } else {
                        editorVm.importarPdfParaAnotar(archivo, materiaCorta = materiaBiblioteca)
                    }
                } else {
                    editorVm.importarPdfParaAnotar(archivo)
                }
                haAbiertoEditor = true
                pantallaActiva = PantallaActivaDesktop.EDITOR
            }
        }

        fun guardarDialogoXopp(padre: Frame, forzarDialogo: Boolean, preferirPdf: Boolean = false) {
            if (!forzarDialogo && !preferirPdf && editorVm.pestanaActiva.archivoDestino != null) {
                editorVm.guardarCuadernoActual()
                bibliotecaVm.refrescar()
                return
            }
            val baseLimpia = editorVm.pestanaActiva.documento.titulo
                .replace(Regex("[<>:\"/\\\\|?*]"), "_")
                .removeSuffix(".xopp.bg.pdf")
                .removeSuffix(".xopp.bg")
                .removeSuffix(".bg.pdf")
                .removeSuffix(".xopp")
                .removeSuffix(".pdf")
                .ifBlank { "apunte" }
            val extInicial = if (preferirPdf) "pdf" else "xopp"
            val nombre = "$baseLimpia.$extInicial"
            val carpeta = editorVm.pestanaActiva.archivoDestino?.parentFile
                ?: editorVm.pestanaActiva.carpetaSugeridaGuardar
                ?: ultimaCarpetaXopp
                ?: bibliotecaVm.config.apuntes
            ejecutarDialogoArchivo(
                padre = padre,
                esGuardar = true,
                titulo = if (preferirPdf) "Exportar cuaderno como PDF" else "Guardar cuaderno (.xopp / .pdf)",
                nombreSugerido = nombre,
                carpetaInicial = carpeta,
                etiquetaFiltro = "Cuadernos Xournal++ (*.xopp)|Documento PDF (*.pdf)",
                patronFiltro = "*.xopp|*.pdf",
                extensionDefecto = "xopp|pdf",
                indiceFiltroInicial = if (preferirPdf) 2 else 1,
            ) { archivo ->
                ultimaCarpetaXopp = archivo.parentFile
                if (archivo.name.endsWith(".pdf", ignoreCase = true)) {
                    editorVm.exportarPdfActual(archivo)
                } else {
                    editorVm.guardarCuadernoActual(archivo)
                }
                bibliotecaVm.refrescar()
            }
        }

        fun abrirDialogoImagen(padre: Frame) {
            val carpeta = ultimaCarpetaImagen ?: ultimaCarpetaXopp
            ejecutarDialogoArchivo(
                padre = padre,
                esGuardar = false,
                titulo = "Insertar imagen (PNG / JPG / WEBP)",
                nombreSugerido = null,
                carpetaInicial = carpeta,
                etiquetaFiltro = "Imágenes (*.png;*.jpg;*.jpeg;*.webp;*.bmp)",
                patronFiltro = "*.png;*.jpg;*.jpeg;*.webp;*.bmp",
                extensionDefecto = null,
            ) { archivo ->
                ultimaCarpetaImagen = archivo.parentFile
                editorVm.insertarImagenDesdeArchivo(archivo)
            }
        }

        val tituloVentana = when (pantallaActiva) {
            PantallaActivaDesktop.DIAGNOSTICO -> "Apuntes — Diagnóstico Windows Ink"
            PantallaActivaDesktop.BIBLIOTECA -> "Apuntes — Biblioteca"
            PantallaActivaDesktop.EDITOR -> {
                val sufijoEditado = if (uiEditor.cambiosSinGuardar) " •" else ""
                "${uiEditor.tituloActivo}$sufijoEditado — Apuntes"
            }
        }

        Window(
            onCloseRequest = {
                puenteWinInk.desinstalar()
                editorVm.guardarEstadoAlCerrar()
                bibliotecaVm.close()
                exitApplication()
            },
            title = tituloVentana,
            icon = IconoVentanaPapelCalmo,
            state = windowState,
            onKeyEvent = { ev ->
                if (pantallaActiva == PantallaActivaDesktop.DIAGNOSTICO) return@Window false
                if (pantallaActiva == PantallaActivaDesktop.BIBLIOTECA) {
                    if (ev.type != KeyEventType.KeyDown) return@Window false
                    return@Window when {
                        ev.isCtrlPressed && ev.key == Key.F -> {
                            try {
                                searchFocusRequester.requestFocus()
                            } catch (_: Throwable) {
                            }
                            true
                        }
                        ev.isCtrlPressed && ev.key == Key.N -> {
                            tickAbrirNuevoCuaderno++
                            true
                        }
                        ev.isCtrlPressed && ev.isShiftPressed && ev.key == Key.O -> {
                            ventanaAwt?.let {
                                abrirDialogoImportarPdf(it, materiaBiblioteca = bibliotecaVm.ui.value.materiaSeleccionada)
                            }
                            true
                        }
                        ev.isCtrlPressed && ev.key == Key.O -> {
                            ventanaAwt?.let { abrirDialogoXopp(it) }
                            true
                        }
                        ev.key == Key.F5 -> {
                            bibliotecaVm.reescanearAhora()
                            true
                        }
                        ev.key == Key.PageDown -> {
                            controladorScrollBiblioteca.desplazarGridTeclado(420f)
                            true
                        }
                        ev.key == Key.PageUp -> {
                            controladorScrollBiblioteca.desplazarGridTeclado(-420f)
                            true
                        }
                        ev.key == Key.DirectionDown -> {
                            controladorScrollBiblioteca.desplazarGridTeclado(110f)
                            true
                        }
                        ev.key == Key.DirectionUp -> {
                            controladorScrollBiblioteca.desplazarGridTeclado(-110f)
                            true
                        }
                        ev.key == Key.F11 -> {
                            windowState.placement = if (windowState.placement == WindowPlacement.Fullscreen) {
                                WindowPlacement.Floating
                            } else {
                                WindowPlacement.Fullscreen
                            }
                            true
                        }
                        else -> false
                    }
                }
                if (uiEditor.edicionTexto != null) {
                    return@Window if (ev.type == KeyEventType.KeyDown && ev.key == Key.Escape) {
                        editorVm.cancelarEdicionTexto()
                        true
                    } else {
                        false
                    }
                }
                val permiteSimple = editorVm.puedeUsarAtajosTeclaSimple()
                if (ev.key == Key.Spacebar && permiteSimple) {
                    editorVm.actualizarEspacioPan(ev.type == KeyEventType.KeyDown)
                    return@Window true
                }
                if (ev.type != KeyEventType.KeyDown) return@Window false

                when {
                    ev.isCtrlPressed && ev.isShiftPressed && ev.key == Key.Z -> {
                        editorVm.alRehacer(); true
                    }
                    ev.isCtrlPressed && ev.key == Key.Z -> {
                        editorVm.alDeshacer(); true
                    }
                    ev.isCtrlPressed && ev.key == Key.Y -> {
                        editorVm.alRehacer(); true
                    }
                    ev.isCtrlPressed && ev.key == Key.S -> {
                        ventanaAwt?.let { guardarDialogoXopp(it, forzarDialogo = ev.isShiftPressed) }; true
                    }
                    ev.isCtrlPressed && ev.isShiftPressed && ev.key == Key.O -> {
                        ventanaAwt?.let { abrirDialogoImportarPdf(it) }; true
                    }
                    ev.isCtrlPressed && ev.key == Key.O -> {
                        ventanaAwt?.let { abrirDialogoXopp(it) }; true
                    }
                    ev.isCtrlPressed && ev.key == Key.N -> {
                        editorVm.crearNuevoCuaderno(); true
                    }
                    permiteSimple && ev.isCtrlPressed && ev.key == Key.C && editorVm.seleccionActiva != null -> {
                        editorVm.copiarSeleccionActiva(); true
                    }
                    permiteSimple && ev.isCtrlPressed && ev.key == Key.X && editorVm.seleccionActiva != null -> {
                        editorVm.cortarSeleccionActiva(); true
                    }
                    permiteSimple && ev.isCtrlPressed && ev.key == Key.D && editorVm.seleccionActiva != null -> {
                        editorVm.duplicarSeleccionActiva(); true
                    }
                    permiteSimple && ev.isCtrlPressed && ev.key == Key.V -> {
                        editorVm.pegarVectorialOImagen(); true
                    }
                    ev.isCtrlPressed && (ev.key == Key.Equals || ev.key == Key.NumPadAdd) -> {
                        editorVm.ajustarZoomRelativo(1.18f); true
                    }
                    ev.isCtrlPressed && (ev.key == Key.Minus || ev.key == Key.NumPadSubtract) -> {
                        editorVm.ajustarZoomRelativo(1f / 1.18f); true
                    }
                    ev.isCtrlPressed && ev.key == Key.Zero -> {
                        editorVm.encajarAnchoActual(); true
                    }
                    ev.isCtrlPressed && ev.key == Key.PageDown -> {
                        editorVm.irAPaginaSiguiente(); true
                    }
                    ev.isCtrlPressed && ev.key == Key.PageUp -> {
                        editorVm.irAPaginaAnterior(); true
                    }
                    permiteSimple && !ev.isCtrlPressed && ev.key == Key.One -> {
                        editorVm.seleccionarHerramienta(HerramientaEditorDesktop.BOLIGRAFO); true
                    }
                    permiteSimple && !ev.isCtrlPressed && ev.key == Key.Two -> {
                        editorVm.seleccionarHerramienta(HerramientaEditorDesktop.RESALTADOR); true
                    }
                    permiteSimple && !ev.isCtrlPressed && (ev.key == Key.Three || ev.key == Key.E) -> {
                        editorVm.seleccionarHerramienta(HerramientaEditorDesktop.BORRADOR); true
                    }
                    permiteSimple && !ev.isCtrlPressed && (ev.key == Key.Four || ev.key == Key.L) -> {
                        editorVm.seleccionarHerramienta(HerramientaEditorDesktop.SELECCION); true
                    }
                    permiteSimple && !ev.isCtrlPressed && (ev.key == Key.Five || ev.key == Key.S) -> {
                        editorVm.seleccionarHerramienta(HerramientaEditorDesktop.FORMAS); true
                    }
                    permiteSimple && !ev.isCtrlPressed && (ev.key == Key.Six || ev.key == Key.V) -> {
                        editorVm.seleccionarHerramienta(HerramientaEditorDesktop.ESPACIO_VERTICAL); true
                    }
                    permiteSimple && !ev.isCtrlPressed && ev.key == Key.T -> {
                        editorVm.seleccionarHerramienta(HerramientaEditorDesktop.TEXTO); true
                    }
                    permiteSimple && !ev.isCtrlPressed && ev.key == Key.H -> {
                        editorVm.seleccionarHerramienta(HerramientaEditorDesktop.MANO); true
                    }
                    permiteSimple && !ev.isCtrlPressed && ev.key == Key.R -> {
                        editorVm.alternarPopover(PopoverEditorDesktop.REGLAS); true
                    }
                    permiteSimple && !ev.isCtrlPressed && ev.key == Key.PageDown -> {
                        editorVm.alPanear(0f, -editorVm.viewportAltoPx * 0.75f); true
                    }
                    permiteSimple && !ev.isCtrlPressed && ev.key == Key.PageUp -> {
                        editorVm.alPanear(0f, editorVm.viewportAltoPx * 0.75f); true
                    }
                    permiteSimple && !ev.isCtrlPressed && ev.key == Key.DirectionDown -> {
                        editorVm.alPanear(0f, -96f); true
                    }
                    permiteSimple && !ev.isCtrlPressed && ev.key == Key.DirectionUp -> {
                        editorVm.alPanear(0f, 96f); true
                    }
                    permiteSimple && !ev.isCtrlPressed && ev.key == Key.DirectionLeft -> {
                        editorVm.alPanear(96f, 0f); true
                    }
                    permiteSimple && !ev.isCtrlPressed && ev.key == Key.DirectionRight -> {
                        editorVm.alPanear(-96f, 0f); true
                    }
                    permiteSimple && ev.key == Key.MoveHome -> {
                        editorVm.irAPagina(0); true
                    }
                    permiteSimple && ev.key == Key.MoveEnd -> {
                        editorVm.irAPagina(editorVm.pestanaActiva.documento.cantidadPaginas - 1); true
                    }
                    permiteSimple && editorVm.seleccionActiva != null &&
                        (ev.key == Key.Delete || ev.key == Key.Backspace) -> {
                        editorVm.eliminarSeleccionActiva(); true
                    }
                    permiteSimple && editorVm.imagenSeleccionada != null &&
                        (ev.key == Key.Delete || ev.key == Key.Backspace) -> {
                        editorVm.eliminarImagenSeleccionada(); true
                    }
                    permiteSimple && uiEditor.nodosSplinePendientes >= 2 &&
                        (ev.key == Key.Enter || ev.key == Key.NumPadEnter) -> {
                        editorVm.confirmarSplineActivo(); true
                    }
                    permiteSimple && (editorVm.imagenSeleccionada != null || editorVm.seleccionActiva != null) &&
                        (ev.key == Key.Enter || ev.key == Key.NumPadEnter) -> {
                        editorVm.deseleccionarTodo(); true
                    }
                    ev.key == Key.Escape -> {
                        when {
                            uiEditor.edicionTexto != null -> editorVm.cancelarEdicionTexto()
                            uiEditor.nodosSplinePendientes > 0 -> editorVm.cancelarSplineActivo()
                            editorVm.seleccionActiva != null || editorVm.imagenSeleccionada != null -> editorVm.deseleccionarTodo()
                            else -> editorVm.cerrarPopovers()
                        }
                        true
                    }
                    ev.key == Key.F11 -> {
                        windowState.placement = if (windowState.placement == WindowPlacement.Fullscreen) {
                            WindowPlacement.Floating
                        } else {
                            WindowPlacement.Fullscreen
                        }
                        true
                    }
                    else -> false
                }
            },
        ) {
            ventanaAwt = window
            window.minimumSize = Dimension(940, 620)

            // Drag & Drop nativo de archivos .xopp e imágenes (.png/.jpg) + limpieza de Espacio al perder foco
            DisposableEffect(window) {
                val focusListener = object : WindowFocusListener {
                    override fun windowGainedFocus(e: WindowEvent?) = Unit
                    override fun windowLostFocus(e: WindowEvent?) {
                        editorVm.actualizarEspacioPan(false)
                    }
                }
                window.addWindowFocusListener(focusListener)
                val drop = DropTarget(
                    window,
                    object : DropTargetAdapter() {
                        override fun drop(dtde: DropTargetDropEvent) {
                            try {
                                dtde.acceptDrop(DnDConstants.ACTION_COPY)
                                val trans = dtde.transferable
                                if (trans.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                                    @Suppress("UNCHECKED_CAST")
                                    val files = trans.getTransferData(DataFlavor.javaFileListFlavor) as List<File>
                                    for (f in files) {
                                        val low = f.name.lowercase()
                                        when {
                                            low.endsWith(".xopp") -> {
                                                editorVm.abrirArchivoXopp(f)
                                                haAbiertoEditor = true
                                                pantallaActiva = PantallaActivaDesktop.EDITOR
                                            }
                                            low.endsWith(".pdf") -> {
                                                ultimaCarpetaPdf = f.parentFile
                                                if (pantallaActiva == PantallaActivaDesktop.BIBLIOTECA) {
                                                    val creado = bibliotecaVm.importarPdfEnBiblioteca(
                                                        f,
                                                        bibliotecaVm.ui.value.materiaSeleccionada,
                                                    )
                                                    if (creado != null) {
                                                        editorVm.abrirArchivoXopp(creado)
                                                    } else {
                                                        editorVm.importarPdfParaAnotar(f)
                                                    }
                                                } else {
                                                    editorVm.importarPdfParaAnotar(f)
                                                }
                                                haAbiertoEditor = true
                                                pantallaActiva = PantallaActivaDesktop.EDITOR
                                            }
                                            low.endsWith(".png") || low.endsWith(".jpg") || low.endsWith(".jpeg") -> {
                                                haAbiertoEditor = true
                                                pantallaActiva = PantallaActivaDesktop.EDITOR
                                                editorVm.insertarImagenDesdeArchivo(f)
                                            }
                                        }
                                    }
                                }
                                dtde.dropComplete(true)
                            } catch (_: Throwable) {
                                dtde.dropComplete(false)
                            }
                        }
                    },
                )
                onDispose {
                    window.removeWindowFocusListener(focusListener)
                    drop.isActive = false
                    puenteWinInk.desinstalar()
                }
            }

            // Hook nativo WM_POINTER + bucle 120Hz de drenado de eventos
            LaunchedEffect(window) {
                for (intento in 0 until 20) {
                    if (!hookInstalado && window.isDisplayable) {
                        val ok = puenteWinInk.instalarEnVentana(window)
                        if (ok) {
                            hookInstalado = true
                            dpiVentana = puenteWinInk.obtenerDpiVentana()
                            controladorScrollBiblioteca.actualizarDensidad(dpiVentana / 96f)
                            puenteWinInk.aplicarTemaVentana(esOscuro)
                            detectorModo.refrescarDesdeSistema()
                            editorVm.aplicarModoDispositivo(detectorModo.estado.value.esTablet2en1)
                            break
                        }
                    }
                    delay(50L)
                }

                var framePrevNs = System.nanoTime()
                var ultimoCheckDesyncMs = 0L
                var ultimoResyncMs = 0L
                var cuentaDesync = 0
                var pantallaPrevia = pantallaActiva
                while (true) {
                    val ahoraNs = withFrameNanos { it }
                    val dtSeg = ((ahoraNs - framePrevNs).coerceAtLeast(1_000_000L) / 1_000_000_000.0).toFloat()
                    framePrevNs = ahoraNs
                    val ahoraTickMs = puenteWinInk.obtenerTickMs()

                    if (pantallaActiva != pantallaPrevia) {
                        controladorScrollBiblioteca.resetear()
                        pantallaPrevia = pantallaActiva
                    }

                    if (puenteWinInk.consumirCambioSlateMode()) {
                        val nuevo = detectorModo.refrescarDesdeSistema()
                        acumuladorDiagnostico.registrarCambioSlateMode(nuevo.slateModeSistema)
                        editorVm.aplicarModoDispositivo(nuevo.esTablet2en1)
                        tickRender++
                    }

                    // Detectar giro de pantalla (WM_DISPLAYCHANGE / WM_DPICHANGED) o desfase Skiko/AWT tras rotar en Editor
                    var necesitaResyncPantalla = puenteWinInk.consumirCambioPantalla()
                    if (!necesitaResyncPantalla &&
                        pantallaActiva == PantallaActivaDesktop.EDITOR &&
                        hookInstalado &&
                        (ahoraTickMs - ultimoCheckDesyncMs) >= 350L
                    ) {
                        ultimoCheckDesyncMs = ahoraTickMs
                        val cliente = puenteWinInk.obtenerTamanoClientePx()
                        if (cliente != null) {
                            val desfaseW = kotlin.math.abs(cliente.first - editorVm.viewportAnchoPx)
                            val desfaseH = kotlin.math.abs(cliente.second - editorVm.viewportAltoPx)
                            if (desfaseW > 28f || desfaseH > 28f) {
                                cuentaDesync++
                                if (cuentaDesync >= 2) necesitaResyncPantalla = true
                            } else {
                                cuentaDesync = 0
                            }
                        }
                    }

                    if (necesitaResyncPantalla && (ahoraTickMs - ultimoResyncMs) >= 1400L) {
                        ultimoResyncMs = ahoraTickMs
                        cuentaDesync = 0
                        dpiVentana = puenteWinInk.obtenerDpiVentana()
                        controladorScrollBiblioteca.actualizarDensidad(dpiVentana / 96f)
                        editorVm.marcarRotacionPendiente()
                        resincronizarSuperficieVentana(window)
                        tickRender++
                    }

                    val lote = puenteWinInk.drenarEventos()
                    when (pantallaActiva) {
                        PantallaActivaDesktop.DIAGNOSTICO -> {
                            if (lote.isNotEmpty()) {
                                acumuladorDiagnostico.procesarLote(lote)
                                tickRender++
                            }
                        }
                        PantallaActivaDesktop.EDITOR -> {
                            // Reloj monotónico unificado con ev.tiempoMs (GetTickCount64) -> «Punta quieta» exacto
                            editorVm.procesarEventosWinInk(lote, ahoraTickMs, dtSeg)
                        }
                        PantallaActivaDesktop.BIBLIOTECA -> {
                            controladorScrollBiblioteca.procesarLoteYAvanzarFrame(lote, dtSeg)
                        }
                    }
                }
            }

            if (smokeMs != null) {
                LaunchedEffect(Unit) {
                    val prefijo = when (pantallaActiva) {
                        PantallaActivaDesktop.BIBLIOTECA -> "w4_biblioteca"
                        PantallaActivaDesktop.EDITOR -> "w4_editor"
                        PantallaActivaDesktop.DIAGNOSTICO -> "w4_diag"
                    }
                    delay((smokeMs / 2L).coerceAtLeast(1000L))
                    if (capturaDir != null) {
                        capturarVentana(window, File(capturaDir, "${prefijo}_dia.png"))
                    }
                    esOscuro = true
                    delay((smokeMs / 2L).coerceAtLeast(1000L))
                    if (capturaDir != null) {
                        capturarVentana(window, File(capturaDir, "${prefijo}_noche.png"))
                    }
                    puenteWinInk.desinstalar()
                    editorVm.guardarEstadoAlCerrar()
                    bibliotecaVm.close()
                    exitApplication()
                }
            }

            TemaPapelCalmo(oscuro = esOscuro) {
                when (pantallaActiva) {
                    PantallaActivaDesktop.DIAGNOSTICO -> {
                        PantallaDiagnosticoLapizWindows(
                            acumulador = acumuladorDiagnostico,
                            tickRender = tickRender,
                            estadoCarga = puenteWinInk.estadoCarga,
                            hookInstalado = hookInstalado,
                            dpiVentana = dpiVentana,
                            estadoModo = estadoModo,
                            esOscuro = esOscuro,
                            onCambiarPreferenciaModo = { detectorModo.cambiarPreferencia(it) },
                            onAlternarTema = { esOscuro = !esOscuro },
                            onCambiarAVistaW1 = { pantallaActiva = PantallaActivaDesktop.EDITOR },
                            onLimpiar = {
                                acumuladorDiagnostico.limpiar()
                                tickRender++
                            },
                        )
                    }

                    PantallaActivaDesktop.BIBLIOTECA -> {
                        PantallaBibliotecaDesktop(
                            vm = bibliotecaVm,
                            esOscuro = esOscuro,
                            tituloCuadernoEnEditor = if (haAbiertoEditor) uiEditor.tituloActivo else null,
                            searchFocusRequester = searchFocusRequester,
                            tickAbrirNuevoCuaderno = tickAbrirNuevoCuaderno,
                            controladorScrollTactil = controladorScrollBiblioteca,
                            onAlternarTema = { esOscuro = !esOscuro },
                            onAbrirCuaderno = { cuaderno ->
                                if (controladorScrollBiblioteca.debeSuprimirClic()) {
                                    return@PantallaBibliotecaDesktop
                                }
                                if (cuaderno.esPdfSolo) {
                                    editorVm.importarPdfParaAnotar(
                                        archivoPdf = cuaderno.archivo,
                                        materiaCorta = cuaderno.materia,
                                        marcarEditado = false,
                                    )
                                } else {
                                    editorVm.abrirArchivoXopp(
                                        archivo = cuaderno.archivo,
                                        materiaDefecto = cuaderno.materia,
                                    )
                                }
                                haAbiertoEditor = true
                                pantallaActiva = PantallaActivaDesktop.EDITOR
                            },
                            onAbrirArchivoCreado = { archivo ->
                                editorVm.abrirArchivoXopp(archivo)
                                haAbiertoEditor = true
                                pantallaActiva = PantallaActivaDesktop.EDITOR
                            },
                            onSolicitarImportarPdf = { materiaDest, tituloOpc ->
                                abrirDialogoImportarPdf(window, materiaBiblioteca = materiaDest, tituloOpcional = tituloOpc)
                            },
                            onVolverAlEditor = {
                                haAbiertoEditor = true
                                pantallaActiva = PantallaActivaDesktop.EDITOR
                            },
                        )
                    }

                    PantallaActivaDesktop.EDITOR -> {
                        PantallaEditorDesktop(
                            vm = editorVm,
                            escalaDpi = (dpiVentana / 96f).coerceIn(0.75f, 4f),
                            estadoModo = estadoModo,
                            esOscuro = esOscuro,
                            onCambiarModo = { detectorModo.cambiarPreferencia(it) },
                            onAlternarTema = { esOscuro = !esOscuro },
                            onVolverBiblioteca = {
                                if (editorVm.pestanaActiva.archivoDestino != null && editorVm.pestanaActiva.cambiosSinGuardar) {
                                    editorVm.guardarCuadernoActual()
                                }
                                bibliotecaVm.refrescar()
                                pantallaActiva = PantallaActivaDesktop.BIBLIOTECA
                            },
                            onAbrirDialogoXopp = { abrirDialogoXopp(window) },
                            onImportarPdfDialogo = { abrirDialogoImportarPdf(window) },
                            onGuardarDialogoXopp = { forzar -> guardarDialogoXopp(window, forzar) },
                            onExportarPdfDialogo = { guardarDialogoXopp(window, forzarDialogo = true, preferirPdf = true) },
                            onInsertarImagenDialogo = { abrirDialogoImagen(window) },
                            onAbrirDiagnostico = { pantallaActiva = PantallaActivaDesktop.DIAGNOSTICO },
                        )
                    }
                }
            }
        }
    }
}

private fun capturarVentana(window: java.awt.Window, destino: File) {
    try {
        destino.parentFile?.mkdirs()
        val bounds: Rectangle = window.bounds
        val img = Robot().createScreenCapture(bounds)
        ImageIO.write(img, "png", destino)
    } catch (_: Throwable) {
    }
}

/**
 * Fuerza a AWT y al `SkiaLayer` hijo a recrear su superficie al nuevo tamaño físico del monitor
 * tras rotar la pantalla (Horizontal <-> Vertical en la Lenovo IdeaPad 5 2-en-1 a 125% DPI).
 */
private fun resincronizarSuperficieVentana(window: Frame) {
    SwingUtilities.invokeLater {
        try {
            val estabaMaximizada = (window.extendedState and Frame.MAXIMIZED_BOTH) != 0
            window.maximizedBounds = null
            if (estabaMaximizada) {
                window.extendedState = Frame.NORMAL
                SwingUtilities.invokeLater {
                    try {
                        window.extendedState = Frame.MAXIMIZED_BOTH
                        revalidarRecursivo(window)
                    } catch (_: Throwable) {
                    }
                }
            } else {
                val gcBounds = window.graphicsConfiguration?.bounds
                if (gcBounds != null) {
                    val nw = window.width.coerceAtMost(gcBounds.width)
                    val nh = window.height.coerceAtMost(gcBounds.height)
                    val nx = window.x.coerceIn(gcBounds.x, (gcBounds.x + gcBounds.width - nw).coerceAtLeast(gcBounds.x))
                    val ny = window.y.coerceIn(gcBounds.y, (gcBounds.y + gcBounds.height - nh).coerceAtLeast(gcBounds.y))
                    window.setBounds(nx, ny, nw, nh)
                }
                revalidarRecursivo(window)
            }
        } catch (_: Throwable) {
        }
    }
}

private fun revalidarRecursivo(comp: java.awt.Component) {
    comp.invalidate()
    if (comp is java.awt.Container) {
        for (hijo in comp.components) {
            revalidarRecursivo(hijo)
        }
        comp.validate()
        comp.doLayout()
    }
    comp.repaint()
}
