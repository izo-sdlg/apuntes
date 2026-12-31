package com.conexion.apuntes.ui.editor

import android.net.Uri
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.conexion.apuntes.motor.CallbacksGestorEntrada
import com.conexion.apuntes.motor.EstadoHaloPuntaQuieta
import com.conexion.apuntes.motor.FiltroDebounceBotonLapiz
import com.conexion.apuntes.motor.GestorEntradaStylus
import com.conexion.apuntes.motor.PerfilHonorChoicePencil
import com.conexion.apuntes.motor.VistaLienzo
import com.conexion.apuntes.ui.tema.IconoCalmo
import com.conexion.apuntes.ui.tema.IconosPapelCalmo
import com.conexion.apuntes.ui.tema.LocalPapelCalmo
import com.conexion.apuntes.ui.tema.TextoCalmo
import com.conexion.apuntes.ui.tema.TipografiaPapelCalmo
import com.conexion.apuntes.ui.tema.appleGlass
import com.conexion.apuntes.ui.tema.applePressScale
import com.conexion.apuntes.ui.tema.menuIn
import com.conexion.apuntes.ui.tema.menuOut
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import java.io.File

/**
 * Pantalla 1 — Editor «Papel Calmo» 1:1 (`diseno/ESPECIFICACION_DISENO.md` §2.1–§2.4
 * y `diseno/maqueta_papel_calmo.html`):
 * - Lienzo real 120 Hz (`VistaLienzo` + `CacheTeselas` + `IndiceEspacial` + `GestorEntradaStylus`)
 *   como fuente de desenfoque real `26 dp` (`Haze`).
 * - Isla Superior Izquierda (`IslaDocumentosApple`) con multipestañas y miniaturas `36 × 28 dp`.
 * - Cápsula Superior Derecha (`Undo`, `Redo`, `Capas` 192dp, `Sync` 224dp).
 * - Barra flotante (`BarraFlotanteApple`) con micro-píldora sin texto, gesto «Punta quieta» y `📌` Pin.
 * - Halo circular `44 × 44 dp` (`HaloPuntaQuieta`) sobre el punto exacto del lápiz.
 */
@Composable
fun PantallaEditor(
    docIdInicial: String,
    viewModel: EditorViewModel,
    onVolverBiblioteca: () -> Unit,
    onAbrirTransferencia: () -> Unit,
    onDocumentoRenombrado: () -> Unit = {},
    registrarEscuchaBotonLapiz: (((KeyEvent) -> Boolean)?) -> Unit = {},
) {
    val c = LocalPapelCalmo.current
    val context = LocalContext.current
    val densidad = LocalDensity.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val estado by viewModel.ui.collectAsState()
    val hazeState = rememberHazeState()

    var vistaLienzoRef by remember { mutableStateOf<VistaLienzo?>(null) }
    var gestorEntradaRef by remember { mutableStateOf<GestorEntradaStylus?>(null) }
    var ultimaVersionCargada by remember { mutableLongStateOf(0L) }
    var uriFotoCamaraPendiente by remember { mutableStateOf<Uri?>(null) }

    val selectorImagenGaleria = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            viewModel.insertarImagenDesdeUri(uri)
        }
    }

    val launcherCamara = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture(),
    ) { exito ->
        val uri = uriFotoCamaraPendiente
        uriFotoCamaraPendiente = null
        if (exito && uri != null) {
            viewModel.insertarImagenDesdeUri(uri)
        }
    }

    fun lanzarCamaraImagen() {
        viewModel.cerrarPopovers()
        try {
            val dir = File(context.cacheDir, "camara").apply { mkdirs() }
            val archivo = File(dir, "foto_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.archivos", archivo)
            uriFotoCamaraPendiente = uri
            launcherCamara.launch(uri)
        } catch (_: Throwable) {
            viewModel.notificarAccionInsertar("Cámara no disponible en este dispositivo")
        }
    }

    LaunchedEffect(docIdInicial) {
        if (docIdInicial.isNotBlank()) {
            if (estado.docActivoId != docIdInicial || estado.documento == null) {
                viewModel.abrirDocumento(docIdInicial)
            } else {
                viewModel.refrescarPreferenciasYSync()
            }
        }
    }

    // Autoguardado y compilación en segundo plano de `doc.xopp` + `preview.png` al pausar la Activity (`F3.8`)
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> viewModel.alPausarEditor()
                Lifecycle.Event.ON_RESUME -> viewModel.refrescarPreferenciasYSync()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Márgenes de reposo calibrados Honor Pad 9 (§2.1): 72dp (desplegable) o 136dp (fijada con 📌)
    val margenSuperiorDp = if (estado.barraFijada) 136.dp else 72.dp
    val margenSuperiorPx = with(densidad) { WindowInsets.statusBars.getTop(this) + margenSuperiorDp.toPx() }
    val margenInferiorPx = with(densidad) { WindowInsets.navigationBars.getBottom(this) + 22.dp.toPx() }
    val margenHorizontalPx = with(densidad) { 24.dp.toPx() }

    val configTrazo = remember(
        estado.herramientaActiva,
        estado.grosorBoligrafoPt,
        estado.estiloLineaBoligrafo,
        estado.presionHabilitada,
        estado.curvaPresionActiva,
        estado.rellenoAlpha,
        estado.grosorResaltadorPt,
        estado.opacidadResaltador,
        estado.colorResaltadorRgb,
        estado.rellenoResaltadorAlpha,
        estado.grosorBorradorPt,
        estado.indiceColorRapido,
        estado.colorPersonalizadoArgb,
        estado.capaActivaIndice,
        estado.paginaActual,
        c.esOscuro,
    ) {
        estado.aConfiguracionTrazo(c)
    }

    // Escucha del botón físico / doble toque del lápiz activo (Honor Choice Pencil keyCode=755 y Android 14+ stylus keys)
    DisposableEffect(viewModel, registrarEscuchaBotonLapiz) {
        val debounce = FiltroDebounceBotonLapiz()
        registrarEscuchaBotonLapiz { keyEvent ->
            val esBoton = PerfilHonorChoicePencil.esEventoBotonPrimarioLapiz(
                keyCode = keyEvent.keyCode,
                scanCode = keyEvent.scanCode,
                deviceName = keyEvent.device?.name,
                sources = keyEvent.source or (keyEvent.device?.sources ?: 0),
            )
            if (!esBoton) {
                false
            } else {
                if (keyEvent.action == KeyEvent.ACTION_DOWN && keyEvent.repeatCount == 0) {
                    if (debounce.aceptar(SystemClock.uptimeMillis())) {
                        vistaLienzoRef?.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        viewModel.alPulsarBotonFisicoLapiz()
                    }
                }
                true
            }
        }
        onDispose {
            registrarEscuchaBotonLapiz(null)
        }
    }

    DisposableEffect(viewModel) {
        viewModel.onRefrescarRegionLienzo = { pagIdx, region ->
            vistaLienzoRef?.limpiarPendientesDeTesela(pagIdx)
            vistaLienzoRef?.notificarRegionModificada(pagIdx, region)
        }
        viewModel.onRefrescarPaginaLienzo = { pagIdx ->
            vistaLienzoRef?.limpiarPendientesDeTesela(pagIdx)
            vistaLienzoRef?.cacheTeselas?.invalidarPagina(pagIdx)
            vistaLienzoRef?.invalidate()
        }
        viewModel.onReindexarPaginaLienzo = { pagIdx ->
            val doc = vistaLienzoRef?.documentoActual()
            val pag = doc?.paginas?.getOrNull(pagIdx)
            if (pag != null) {
                vistaLienzoRef?.indiceEspacial?.reconstruirPagina(pagIdx, pag)
            }
        }
        viewModel.onReconstruirLayoutLienzo = { pagModificada, irAPagina ->
            vistaLienzoRef?.limpiarPendientesDeTesela(null)
            vistaLienzoRef?.notificarDocumentoCambiado(pagModificada)
            if (irAPagina != null) {
                vistaLienzoRef?.irAPagina(irAPagina)
            }
        }
        viewModel.onSeleccionarImagenLienzo = { pagIdx, capaIdx, imgId ->
            vistaLienzoRef?.seleccionarImagenPorId(pagIdx, capaIdx, imgId)
        }
        viewModel.onDeseleccionarImagenLienzo = {
            vistaLienzoRef?.deseleccionarImagen(notificar = false)
        }
        onDispose {
            viewModel.onRefrescarRegionLienzo = null
            viewModel.onRefrescarPaginaLienzo = null
            viewModel.onReindexarPaginaLienzo = null
            viewModel.onReconstruirLayoutLienzo = null
            viewModel.onSeleccionarImagenLienzo = null
            viewModel.onDeseleccionarImagenLienzo = null
            gestorEntradaRef?.liberar()
            gestorEntradaRef = null
            vistaLienzoRef?.conectarGestorEntrada(null)
            vistaLienzoRef?.liberarRecursos()
            vistaLienzoRef = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(c.desk),
    ) {
        // 1. Capa fuente del desenfoque real de 26dp: Lienzo 120 Hz de borde a borde
        Box(
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(hazeState),
        ) {
            AndroidView(
                factory = { ctx ->
                    VistaLienzo(ctx).also { lienzo ->
                        vistaLienzoRef = lienzo
                        lienzo.actualizarMargenesReposoPx(
                            superiorPx = margenSuperiorPx,
                            inferiorPx = margenInferiorPx,
                            horizontalPx = margenHorizontalPx,
                        )
                        lienzo.actualizarTema(
                            esOscuro = c.esOscuro,
                            colorDeskArgb = c.desk.toArgb(),
                            colorPapelArgb = c.paper.toArgb(),
                            colorBordeArgb = c.border.toArgb(),
                            colorSombraArgb = c.sombraPapelSpot.toArgb(),
                        )
                        lienzo.configuracionTrazo = configTrazo
                        lienzo.alCambiarCamara = { pag, total, zoom ->
                            viewModel.alCambiarCamara(pag, total, zoom)
                        }
                        lienzo.alConsolidarTrazo = { pagIdx, capaIdx, trazo ->
                            viewModel.alConsolidarTrazo(pagIdx, capaIdx, trazo)
                        }
                        lienzo.alTransformarImagen = { pagIdx, capaIdx, ant, nuevo ->
                            viewModel.alTransformarImagen(pagIdx, capaIdx, ant, nuevo)
                        }
                        lienzo.alCambiarImagenSeleccionada = { imgId ->
                            viewModel.alSeleccionarImagenEnLienzo(imgId)
                        }

                        val gestor = GestorEntradaStylus(
                            vistaLienzo = lienzo,
                            umbralPuntaQuietaMs = estado.umbralPuntaQuietaMs,
                            callbacks = object : CallbacksGestorEntrada {
                                private var lapizManipulandoImagen = false

                                override fun alTocarPapelConLapiz() {
                                    viewModel.alTocarPapelConLapiz()
                                }

                                override fun alTocarPapelConDedo() {
                                    if (viewModel.ui.value.popoverAbierto != PopoverEditor.NINGUNO) {
                                        viewModel.cerrarPopovers()
                                    }
                                }

                                override fun alCambiarHaloPuntaQuieta(halo: EstadoHaloPuntaQuieta) {
                                    viewModel.alCambiarHalo(halo)
                                }

                                override fun alInvocarBarraFlotante(xPx: Float, yPx: Float) {
                                    viewModel.invocarBarraEnPunto(xPx, yPx)
                                }

                                override fun alDeshacerPorGesto() {
                                    viewModel.deshacer()
                                }

                                override fun alRehacerPorGesto() {
                                    viewModel.rehacer()
                                }

                                override fun alPulsarBotonLapiz() {
                                    viewModel.alPulsarBotonFisicoLapiz()
                                }

                                override fun alDetectarDispositivoLapiz(nombreDispositivo: String) {
                                    viewModel.alDetectarDispositivoLapiz(nombreDispositivo)
                                }

                                override fun interceptarEntradaLapiz(
                                    event: MotionEvent,
                                    pointerIndex: Int,
                                    esBorradorHardware: Boolean,
                                ): Boolean {
                                    val st = viewModel.ui.value
                                    val x = event.getX(pointerIndex)
                                    val y = event.getY(pointerIndex)

                                    // 1. Manipulación directa con lápiz de una imagen seleccionada (o tocar imagen en modo Selección/Insertar)
                                    if (lapizManipulandoImagen) {
                                        when (event.actionMasked) {
                                            MotionEvent.ACTION_MOVE -> lienzo.moverInteraccionImagen(x, y)
                                            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                                                lienzo.moverInteraccionImagen(x, y)
                                                lienzo.finalizarInteraccionImagen()
                                                lapizManipulandoImagen = false
                                            }
                                            MotionEvent.ACTION_CANCEL -> {
                                                lienzo.cancelarInteraccionImagen()
                                                lapizManipulandoImagen = false
                                            }
                                        }
                                        return true
                                    }
                                    if (
                                        event.actionMasked == MotionEvent.ACTION_DOWN ||
                                        event.actionMasked == MotionEvent.ACTION_POINTER_DOWN
                                    ) {
                                        if (lienzo.tieneImagenSeleccionada() && lienzo.iniciarInteraccionImagen(x, y)) {
                                            lapizManipulandoImagen = true
                                            return true
                                        }
                                        if (
                                            !esBorradorHardware &&
                                            (st.herramientaActiva == HerramientaEditor.LASSO || st.herramientaActiva == HerramientaEditor.INSERT) &&
                                            lienzo.seleccionarImagenEnPunto(x, y) &&
                                            lienzo.iniciarInteraccionImagen(x, y)
                                        ) {
                                            lapizManipulandoImagen = true
                                            return true
                                        }
                                    }

                                    // 2. Borrador (`deleteStroke` y `standard` splitting; `whiteout` fluye como trazo húmedo)
                                    val esBorrador = esBorradorHardware || st.herramientaActiva == HerramientaEditor.ERASER
                                    // Modo WHITEOUT se traza directamente como <stroke tool="eraser">
                                    if (!esBorrador || st.modoBorrador == ModoBorrador.WHITEOUT) {
                                        return false
                                    }
                                    val radioPt = (st.grosorBorradorPt * 0.5f).coerceAtLeast(1.5f)
                                    val modoSplit = st.modoBorrador == ModoBorrador.STANDARD
                                    when (event.actionMasked) {
                                        MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                                            lienzo.iniciarBorrado(
                                                sx = event.getX(pointerIndex),
                                                sy = event.getY(pointerIndex),
                                                modoStandardSplit = modoSplit,
                                                radioPt = radioPt,
                                            )
                                        }
                                        MotionEvent.ACTION_MOVE -> {
                                            for (h in 0 until event.historySize) {
                                                lienzo.moverBorrado(
                                                    event.getHistoricalX(pointerIndex, h),
                                                    event.getHistoricalY(pointerIndex, h),
                                                )
                                            }
                                            lienzo.moverBorrado(
                                                event.getX(pointerIndex),
                                                event.getY(pointerIndex),
                                            )
                                        }
                                        MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                                            lienzo.moverBorrado(
                                                event.getX(pointerIndex),
                                                event.getY(pointerIndex),
                                            )
                                            val lote = lienzo.finalizarBorrado()
                                            if (lote != null) {
                                                viewModel.alFinalizarBorrado(lote)
                                            }
                                        }
                                        MotionEvent.ACTION_CANCEL -> {
                                            val lote = lienzo.finalizarBorrado()
                                            if (lote != null) {
                                                viewModel.alFinalizarBorrado(lote)
                                            }
                                        }
                                    }
                                    return true
                                }
                            },
                        ).apply {
                            barraFijada = estado.barraFijada
                            touchDrawing = estado.touchDrawing
                        }
                        gestorEntradaRef = gestor
                        lienzo.conectarGestorEntrada(gestor)
                    }
                },
                update = { lienzo ->
                    lienzo.actualizarMargenesReposoPx(
                        superiorPx = margenSuperiorPx,
                        inferiorPx = margenInferiorPx,
                        horizontalPx = margenHorizontalPx,
                    )
                    lienzo.actualizarTema(
                        esOscuro = c.esOscuro,
                        colorDeskArgb = c.desk.toArgb(),
                        colorPapelArgb = c.paper.toArgb(),
                        colorBordeArgb = c.border.toArgb(),
                        colorSombraArgb = c.sombraPapelSpot.toArgb(),
                    )
                    lienzo.configuracionTrazo = configTrazo

                    gestorEntradaRef?.let { g ->
                        g.barraFijada = estado.barraFijada
                        g.umbralPuntaQuietaMs = estado.umbralPuntaQuietaMs
                        g.touchDrawing = estado.touchDrawing
                    }

                    val doc = estado.documento
                    if (doc != null && ultimaVersionCargada != estado.versionDocumentoCargado) {
                        ultimaVersionCargada = estado.versionDocumentoCargado
                        lienzo.cargarDocumento(
                            documento = doc,
                            archivoXopp = estado.archivoXopp,
                            conservarVista = false,
                            paginaInicialCeroBased = (estado.paginaActual - 1).coerceAtLeast(0),
                        )
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }

        // 2. Contador de página minimalista tocable en píldora sutil (abre gestión/plantilla de página)
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(start = 18.dp, bottom = 14.dp)
                .appleGlass(hazeState, CircleShape, elevacion = 6.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { viewModel.abrirHojaPagina() },
                )
                .padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            TextoCalmo(
                texto = "${estado.paginaActual} / ${estado.totalPaginas}",
                estilo = TipografiaPapelCalmo.subtitulo11(c.muted, FontWeight.Medium),
            )
        }

        // 3. Isla Superior Izquierda Apple Glass + menú desplegable 330dp + renombrado inline
        IslaDocumentosApple(
            hazeState = hazeState,
            estado = estado,
            onVolverBiblioteca = onVolverBiblioteca,
            onAlternarMenu = { viewModel.alternarPopover(PopoverEditor.TABS) },
            onAlternarSiguienteDoc = { viewModel.alternarDocumentoSiguiente() },
            onSeleccionarDoc = { docId -> viewModel.abrirDocumento(docId) },
            onCerrarPestana = { docId -> viewModel.cerrarPestana(docId) },
            onRenombrarDocActual = { nuevoTitulo ->
                viewModel.renombrarDocumentoActual(nuevoTitulo, onRenombrado = onDocumentoRenombrado)
            },
            onMostrarAbrirOtro = { viewModel.mostrarAbrirOtroEnMenu(it) },
            modifier = Modifier.align(Alignment.TopStart),
        )

        // 4. Cápsula Superior Derecha Apple Glass + popovers Capas (192dp) y Sync (224dp)
        CapsulaSuperiorDerechaApple(
            hazeState = hazeState,
            estado = estado,
            onDeshacer = { viewModel.deshacer() },
            onRehacer = { viewModel.rehacer() },
            onAlternarCapas = { viewModel.alternarPopover(PopoverEditor.LAYERS) },
            onAlternarSync = { viewModel.alternarPopover(PopoverEditor.SYNC) },
            onNuevaCapa = { viewModel.agregarNuevaCapa() },
            onSeleccionarCapa = { viewModel.seleccionarCapa(it) },
            onAlternarVisibilidadCapa = { viewModel.alternarVisibilidadCapa(it) },
            onAbrirHojaPagina = { viewModel.abrirHojaPagina() },
            onActualizarSync = { viewModel.sincronizarDocumentoActual() },
            onAbrirAjustesSync = {
                viewModel.cerrarPopovers()
                onAbrirTransferencia()
            },
            modifier = Modifier.align(Alignment.TopEnd),
        )

        // 5. Barra flotante / fija + micro-píldora sin texto + 5 popovers 20dp
        BarraFlotanteApple(
            hazeState = hazeState,
            estado = estado,
            onTocarMicroPildora = { viewModel.alternarMicroPildoraInferior() },
            onSeleccionarHerramienta = { viewModel.seleccionarHerramienta(it) },
            onAlternarPopoverReglas = { viewModel.alternarPopover(PopoverEditor.RULES) },
            onSeleccionarColorRapido = { viewModel.seleccionarColorRapido(it) },
            onSeleccionarColorLibre = { viewModel.seleccionarColorLibre(it) },
            onAbrirPaletaCompleta = { viewModel.alternarPopover(PopoverEditor.PEN) },
            onAlternarPin = { viewModel.alternarPinBarra() },
            onSeleccionarGrosorBoligrafo = { viewModel.establecerGrosorBoligrafo(it) },
            onSeleccionarEstiloLinea = { viewModel.establecerEstiloLinea(it) },
            onAlternarPresion = { viewModel.alternarPresion() },
            onAlternarRelleno = { viewModel.alternarRelleno() },
            onSeleccionarRellenoAlpha = { viewModel.establecerRellenoAlpha(it) },
            onSeleccionarPaletaBoligrafo = { viewModel.seleccionarPaletaBoligrafo(it) },
            onSeleccionarGrosorResaltador = { viewModel.establecerGrosorResaltador(it) },
            onSeleccionarOpacidadResaltador = { viewModel.establecerOpacidadResaltador(it) },
            onSeleccionarColorResaltador = { viewModel.seleccionarColorResaltador(it) },
            onAlternarRellenoResaltador = { viewModel.alternarRellenoResaltador() },
            onSeleccionarModoBorrador = { viewModel.seleccionarModoBorrador(it) },
            onSeleccionarGrosorBorrador = { viewModel.establecerGrosorBorrador(it) },
            onSeleccionarModoSeleccion = { viewModel.seleccionarModoSeleccion(it) },
            onSeleccionarInstrumento = { viewModel.seleccionarInstrumento(it) },
            onAlternarImanCuadricula = { viewModel.alternarImanCuadricula() },
            onAlternarImanAngulos = { viewModel.alternarImanAngulos() },
            onSeleccionarForma = { viewModel.seleccionarForma(it) },
            onInsertarImagenGaleria = {
                viewModel.cerrarPopovers()
                selectorImagenGaleria.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                )
            },
            onInsertarImagenCamara = { lanzarCamaraImagen() },
            onAbrirHojaPagina = { viewModel.abrirHojaPagina() },
            onAccionInsertar = { viewModel.notificarAccionInsertar(it) },
        )

        // 6. Halo circular 44×44dp del gesto «Punta quieta»
        HaloPuntaQuieta(estado = estado.haloPuntaQuieta)

        // 6b. Píldora flotante minimalista cuando hay una imagen seleccionada (mover/redimensionar)
        AnimatedVisibility(
            visible = estado.imagenSeleccionadaId != null,
            enter = menuIn(150, TransformOrigin(0.5f, 0f)),
            exit = menuOut(120, TransformOrigin(0.5f, 0f)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = if (estado.barraFijada) 120.dp else 14.dp),
        ) {
            Row(
                modifier = Modifier
                    .height(40.dp)
                    .appleGlass(hazeState, CircleShape)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TextoCalmo("Imagen", TipografiaPapelCalmo.subtitulo11(c.muted, FontWeight.Medium))
                Box(modifier = Modifier.width(1.dp).height(14.dp).background(c.border))
                TextoCalmo(
                    texto = "Eliminar",
                    estilo = TipografiaPapelCalmo.cuerpo12(Color(0xFFD64545), FontWeight.Medium),
                    modifier = Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { viewModel.eliminarImagenSeleccionada() },
                    ),
                )
                Box(modifier = Modifier.width(1.dp).height(14.dp).background(c.border))
                TextoCalmo(
                    texto = "Listo",
                    estilo = TipografiaPapelCalmo.cuerpo12(c.accent, FontWeight.SemiBold),
                    modifier = Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { viewModel.deseleccionarImagen() },
                    ),
                )
            }
        }

        // 7. Aviso discreto transitorio (ej. confirmación de sincronización)
        val aviso = estado.avisoTransitorio
        AnimatedVisibility(
            visible = aviso != null,
            enter = menuIn(150, TransformOrigin(0.5f, 0f)),
            exit = menuOut(120, TransformOrigin(0.5f, 0f)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = if (estado.barraFijada) 120.dp else 62.dp),
        ) {
            if (aviso != null) {
                Box(
                    modifier = Modifier
                        .appleGlass(hazeState, CircleShape)
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                ) {
                    TextoCalmo(aviso, TipografiaPapelCalmo.subtitulo11(c.ink, FontWeight.Medium))
                }
            }
        }

        // 8. Hoja modal «Papel Calmo» de gestión y configuración de páginas (`F3.6`)
        if (estado.mostrarHojaPagina) {
            HojaPaginaPapelCalmo(
                hazeState = hazeState,
                estado = estado,
                onCerrar = { viewModel.cerrarHojaPagina() },
                onAgregarAntes = { viewModel.agregarPaginaAntes() },
                onAgregarDespues = { viewModel.agregarPaginaDespues() },
                onAgregarAlFinal = { viewModel.agregarPaginaAlFinal() },
                onDuplicar = { viewModel.duplicarPaginaActual() },
                onEliminar = { viewModel.eliminarPaginaActual() },
                onAlternarAutoAgregarFinal = { viewModel.alternarAutoAgregarPaginaFinal() },
                onAplicarConfigPagina = { w, h, fondo, todas ->
                    viewModel.actualizarConfiguracionPagina(w, h, fondo, todas)
                },
            )
        }
    }
}

/**
 * Cápsula Superior Derecha (`diseno/ESPECIFICACION_DISENO.md` §2.3):
 * `Undo` | `Redo` | divisor | `Capas` (popover 192dp) | punto `Sync` (popover 224dp).
 */
@Composable
private fun CapsulaSuperiorDerechaApple(
    hazeState: HazeState,
    estado: EstadoEditorUi,
    onDeshacer: () -> Unit,
    onRehacer: () -> Unit,
    onAlternarCapas: () -> Unit,
    onAlternarSync: () -> Unit,
    onNuevaCapa: () -> Unit,
    onSeleccionarCapa: (Int) -> Unit,
    onAlternarVisibilidadCapa: (Int) -> Unit,
    onAbrirHojaPagina: () -> Unit,
    onActualizarSync: () -> Unit,
    onAbrirAjustesSync: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = LocalPapelCalmo.current
    val layersAbierto = estado.popoverAbierto == PopoverEditor.LAYERS
    val syncAbierto = estado.popoverAbierto == PopoverEditor.SYNC

    val colorPuntoSync = when (estado.estadoSync) {
        EstadoIndicadorSync.AL_DIA -> c.verdePunto
        EstadoIndicadorSync.SINCRONIZANDO -> c.accent
        EstadoIndicadorSync.PENDIENTE -> c.naranjaCola
    }

    Box(modifier = modifier.statusBarsPadding(), contentAlignment = Alignment.TopEnd) {
        // Cápsula 46dp calibrada Honor Pad 9
        Row(
            modifier = Modifier
                .padding(top = 16.dp, end = 16.dp)
                .height(46.dp)
                .appleGlass(hazeState, CircleShape)
                .padding(horizontal = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            val interUndo = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .applePressScale(interUndo)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = interUndo,
                        indication = null,
                        enabled = estado.puedeDeshacer,
                        onClick = onDeshacer,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                IconoCalmo(
                    icono = IconosPapelCalmo.Undo,
                    tint = if (estado.puedeDeshacer) c.ink else c.ink.copy(alpha = 0.4f),
                    tamano = 18.dp,
                )
            }

            val interRedo = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .applePressScale(interRedo)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = interRedo,
                        indication = null,
                        enabled = estado.puedeRehacer,
                        onClick = onRehacer,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                IconoCalmo(
                    icono = IconosPapelCalmo.Redo,
                    tint = if (estado.puedeRehacer) c.ink else c.ink.copy(alpha = 0.4f),
                    tamano = 18.dp,
                )
            }

            Box(
                modifier = Modifier
                    .padding(horizontal = 2.dp)
                    .width(1.dp)
                    .height(18.dp)
                    .background(c.border),
            )

            val interCapas = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .applePressScale(interCapas)
                    .clip(CircleShape)
                    .background(if (layersAbierto) c.rowHover else Color.Transparent)
                    .clickable(
                        interactionSource = interCapas,
                        indication = null,
                        onClick = onAlternarCapas,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                IconoCalmo(
                    icono = IconosPapelCalmo.Layers,
                    tint = if (layersAbierto) c.accent else c.ink,
                    tamano = 18.dp,
                )
            }

            val interSync = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .applePressScale(interSync)
                    .clip(CircleShape)
                    .background(if (syncAbierto) c.rowHover else Color.Transparent)
                    .clickable(
                        interactionSource = interSync,
                        indication = null,
                        onClick = onAlternarSync,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(colorPuntoSync),
                )
            }
        }

        // Popover Capas: top = 68dp, end = 16dp, width = 236dp, radius = 20dp
        AnimatedVisibility(
            visible = layersAbierto,
            enter = menuIn(170, TransformOrigin(1f, 0f)),
            exit = menuOut(120, TransformOrigin(1f, 0f)),
            modifier = Modifier.padding(top = 68.dp, end = 16.dp),
        ) {
            Column(
                modifier = Modifier
                    .width(236.dp)
                    .appleGlass(hazeState, RoundedCornerShape(20.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 6.dp, end = 6.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextoCalmo("Capas", TipografiaPapelCalmo.subtitulo11(c.muted, FontWeight.Medium))
                    TextoCalmo(
                        texto = "+ Nueva",
                        estilo = TipografiaPapelCalmo.subtitulo11(c.accent, FontWeight.Medium),
                        modifier = Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onNuevaCapa,
                        ),
                    )
                }

                estado.capasPagina.forEach { capa ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (capa.esActiva) c.rowHover else Color.Transparent)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { onSeleccionarCapa(capa.indice) },
                            )
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            // Punto de visibilidad tocable para ocultar/mostrar capa
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (capa.visible) c.accent.copy(alpha = 0.7f) else c.border)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = { onAlternarVisibilidadCapa(capa.indice) },
                                    ),
                            )
                            TextoCalmo(
                                texto = capa.nombre,
                                estilo = TipografiaPapelCalmo.cuerpo12(
                                    color = when {
                                        !capa.visible -> c.muted.copy(alpha = 0.5f)
                                        capa.esActiva -> c.ink
                                        else -> c.muted
                                    },
                                    peso = if (capa.esActiva) FontWeight.Medium else FontWeight.Normal,
                                ),
                                maxLines = 1,
                            )
                        }
                        if (capa.esActiva) {
                            IconoCalmo(IconosPapelCalmo.Check, tint = c.accent, tamano = 14.dp)
                        }
                    }
                }

                // Fila Fondo (plantilla/PDF) — tocable para configurar página y plantilla (`F3.6`)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onAbrirHojaPagina,
                        )
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    TextoCalmo(
                        texto = "Fondo (${estado.descripcionFondoPagina}) · Editar",
                        estilo = TipografiaPapelCalmo.cuerpo12(c.accent, FontWeight.Medium),
                        maxLines = 1,
                    )
                }
            }
        }

        // Popover Sincronización: top = 68dp, end = 16dp, width = 272dp, radius = 20dp
        AnimatedVisibility(
            visible = syncAbierto,
            enter = menuIn(170, TransformOrigin(1f, 0f)),
            exit = menuOut(120, TransformOrigin(1f, 0f)),
            modifier = Modifier.padding(top = 68.dp, end = 16.dp),
        ) {
            val colorEstado = when (estado.estadoSync) {
                EstadoIndicadorSync.AL_DIA -> c.verdePunto
                EstadoIndicadorSync.SINCRONIZANDO -> c.accent
                EstadoIndicadorSync.PENDIENTE -> c.naranjaCola
            }
            val resumenDestinos = buildString {
                append(estado.resumenPcPrincipal)
                if (!estado.resumenPcSecundaria.isNullOrBlank()) {
                    append('\n')
                    append(estado.resumenPcSecundaria)
                }
                append('\n')
                append(estado.resumenDrive)
            }
            Column(
                modifier = Modifier
                    .width(272.dp)
                    .appleGlass(hazeState, RoundedCornerShape(20.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextoCalmo("Sincronización", TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.Medium))
                    TextoCalmo(estado.etiquetaEstadoSync, TipografiaPapelCalmo.subtitulo11(colorEstado))
                }

                TextoCalmo(
                    texto = resumenDestinos,
                    estilo = TipografiaPapelCalmo.subtitulo11(c.muted).copy(lineHeight = 16.sp),
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val interAct = remember { MutableInteractionSource() }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .applePressScale(interAct)
                            .clip(RoundedCornerShape(12.dp))
                            .background(c.accentSoft)
                            .clickable(
                                interactionSource = interAct,
                                indication = null,
                                enabled = estado.estadoSync != EstadoIndicadorSync.SINCRONIZANDO,
                                onClick = onActualizarSync,
                            )
                            .padding(vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        TextoCalmo(
                            texto = if (estado.estadoSync == EstadoIndicadorSync.SINCRONIZANDO) {
                                "Actualizando…"
                            } else {
                                "Actualizar"
                            },
                            estilo = TipografiaPapelCalmo.cuerpo12(c.accent, FontWeight.Medium)
                                .copy(textAlign = TextAlign.Center),
                        )
                    }

                    val interAj = remember { MutableInteractionSource() }
                    Box(
                        modifier = Modifier
                            .applePressScale(interAj)
                            .clip(RoundedCornerShape(12.dp))
                            .background(c.rowHover)
                            .clickable(
                                interactionSource = interAj,
                                indication = null,
                                onClick = onAbrirAjustesSync,
                            )
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        TextoCalmo("Ajustes", TipografiaPapelCalmo.cuerpo12(c.ink))
                    }
                }
            }
        }
    }
}
