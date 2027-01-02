package com.conexion.apuntes.ui.editor

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.motor.AccionOrdenZ
import com.conexion.apuntes.motor.CallbacksGestorEntrada
import com.conexion.apuntes.motor.EstadoCamaraLienzo
import com.conexion.apuntes.motor.EstadoHaloPuntaQuieta
import com.conexion.apuntes.motor.FiltroDebounceBotonLapiz
import com.conexion.apuntes.motor.GestorEntradaStylus
import com.conexion.apuntes.motor.InstrumentoGeometrico
import com.conexion.apuntes.motor.PerfilHonorChoicePencil
import com.conexion.apuntes.motor.VistaLienzo
import kotlin.math.roundToInt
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
    val viewActual = LocalView.current
    val densidad = LocalDensity.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val estado by viewModel.ui.collectAsState()
    val overlays by viewModel.overlays.collectAsState()
    val hazeState = rememberHazeState()

    var vistaLienzoRef by remember { mutableStateOf<VistaLienzo?>(null) }
    var gestorEntradaRef by remember { mutableStateOf<GestorEntradaStylus?>(null) }
    var ultimaVersionCargada by remember { mutableLongStateOf(0L) }
    var uriFotoCamaraPendiente by remember { mutableStateOf<Uri?>(null) }
    var scrollFracY by remember { mutableFloatStateOf(0f) }
    var scrollThumbY by remember { mutableFloatStateOf(1f) }
    var scrollFracX by remember { mutableFloatStateOf(0f) }
    var scrollThumbX by remember { mutableFloatStateOf(1f) }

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

    val launcherPermisoAudio = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { concedido ->
        if (concedido) {
            viewModel.iniciarGrabacionAudio()
        } else {
            viewModel.notificarAccionInsertar("Permiso de micrófono necesario para grabar audio")
        }
    }

    fun iniciarGrabacionConPermiso() {
        val ok = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (ok) {
            viewModel.iniciarGrabacionAudio()
        } else {
            launcherPermisoAudio.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    BackHandler(enabled = estado.modoPresentacion) {
        viewModel.alternarModoPresentacion(false)
    }

    DisposableEffect(estado.modoPresentacion, viewActual) {
        val window = (context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, viewActual) }
        if (estado.modoPresentacion && controller != null) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            if (estado.modoPresentacion && controller != null) {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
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

    // F5.A8: si la herramienta deja de ser Borrador (p. ej. tras «Punta quieta» o botón del lápiz),
    // ocultar de inmediato cualquier círculo de cursor del borrador en el lienzo.
    LaunchedEffect(estado.herramientaActiva) {
        if (estado.herramientaActiva != HerramientaEditor.ERASER) {
            vistaLienzoRef?.cancelarBorrado()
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
        estado.nivelEstabilizador,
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
        viewModel.onOcultarElementosEnTeselas = { pagIdx, ids, region ->
            vistaLienzoRef?.establecerElementosOcultosEnTeselas(pagIdx, ids, region)
        }
        viewModel.onActualizarArrastreSeleccionLienzo = { arr ->
            vistaLienzoRef?.arrastreSeleccionVivo = arr
        }
        viewModel.onConsultarPaginaPtDesdePantalla = { sx, sy ->
            vistaLienzoRef?.pantallaAPaginaPt(sx, sy)
        }
        viewModel.onConsultarEscalaPxPorPt = {
            vistaLienzoRef?.camaraActual()?.pxPorPt ?: 1f
        }
        viewModel.onConsultarIndicePagina = { pagIdx ->
            vistaLienzoRef?.indiceEspacial?.obtenerPagina(pagIdx)
        }
        viewModel.onCambiarDisposicionLienzo = { modo ->
            vistaLienzoRef?.establecerModoDisposicion(modo)
        }
        viewModel.onIrAPaginaLienzo = { pagIdx ->
            vistaLienzoRef?.irAPagina(pagIdx)
        }
        viewModel.onIrAPuntoEnPaginaLienzo = { pagIdx, xPt, yPt ->
            vistaLienzoRef?.irAPuntoEnPagina(pagIdx, xPt, yPt)
        }
        viewModel.onCopiarTextoSistema = { texto ->
            try {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("Texto PDF", texto))
            } catch (_: Throwable) {
            }
        }
        onDispose {
            viewModel.onRefrescarRegionLienzo = null
            viewModel.onRefrescarPaginaLienzo = null
            viewModel.onReindexarPaginaLienzo = null
            viewModel.onReconstruirLayoutLienzo = null
            viewModel.onSeleccionarImagenLienzo = null
            viewModel.onDeseleccionarImagenLienzo = null
            viewModel.onOcultarElementosEnTeselas = null
            viewModel.onActualizarArrastreSeleccionLienzo = null
            viewModel.onConsultarPaginaPtDesdePantalla = null
            viewModel.onConsultarEscalaPxPorPt = null
            viewModel.onConsultarIndicePagina = null
            viewModel.onCambiarDisposicionLienzo = null
            viewModel.onIrAPaginaLienzo = null
            viewModel.onIrAPuntoEnPaginaLienzo = null
            viewModel.onCopiarTextoSistema = null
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
                        lienzo.alCambiarInstrumentoActivo = { inst ->
                            if (inst == InstrumentoGeometrico.NINGUNO) {
                                viewModel.alQuitarInstrumentoDesdeLienzo()
                            }
                        }
                        lienzo.alCambiarScrollEstado = { fy, ty, fx, tx ->
                            scrollFracY = fy
                            scrollThumbY = ty
                            scrollFracX = fx
                            scrollThumbX = tx
                        }
                        lienzo.alHitTestSeleccionActiva = { sx, sy ->
                            val pos = lienzo.pantallaAPaginaPt(sx, sy)
                            if (pos != null) {
                                viewModel.hitTestSeleccionActiva(
                                    pos.paginaIndice,
                                    pos.xPt,
                                    pos.yPt,
                                    lienzo.camaraActual().pxPorPt,
                                    lienzo.densidadPantalla(),
                                )
                            } else {
                                ZonaManijaSeleccion.NINGUNA
                            }
                        }
                        lienzo.alIniciarArrastreSeleccion = { sx, sy, zona ->
                            val pos = lienzo.pantallaAPaginaPt(sx, sy)
                            if (pos != null) viewModel.iniciarArrastreSeleccion(pos.paginaIndice, pos.xPt, pos.yPt, zona)
                            else false
                        }
                        lienzo.alMoverArrastreSeleccion = { sx, sy ->
                            val pos = lienzo.pantallaAPaginaPt(sx, sy)
                            if (pos != null) viewModel.moverArrastreSeleccion(pos.xPt, pos.yPt)
                        }
                        lienzo.alFinalizarArrastreSeleccion = {
                            viewModel.finalizarArrastreSeleccion()
                        }
                        lienzo.alExpirarPuntosLaser = {
                            viewModel.limpiarPuntosLaserExpirados()
                        }
                        lienzo.alExpirarResalteAudio = {
                            viewModel.limpiarResalteAudio()
                        }
                        lienzo.overlaysAvanzados = overlays
                        lienzo.establecerImanesInstrumentos(
                            imanCuadricula = estado.imanCuadricula,
                            imanAngulos = estado.imanAngulos,
                        )
                        lienzo.establecerInstrumento(estado.instrumentoActivo.aInstrumentoGeometrico())

                        val gestor = GestorEntradaStylus(
                            vistaLienzo = lienzo,
                            umbralPuntaQuietaMs = estado.umbralPuntaQuietaMs,
                            callbacks = object : CallbacksGestorEntrada {
                                private var lapizManipulandoImagen = false
                                private var lapizManipulandoSeleccion = false
                                private var lapizConsumioInstrumento = false
                                private var lapizEnModoInterceptado: HerramientaEditor? = null

                                override fun alTocarPapelConLapiz() {
                                    viewModel.alTocarPapelConLapiz()
                                }

                                override fun alTocarPapelConDedo() {
                                    if (viewModel.ui.value.popoverAbierto != PopoverEditor.NINGUNO) {
                                        viewModel.cerrarPopovers()
                                    }
                                    if (viewModel.ui.value.audio.mostrarListaClips) {
                                        viewModel.cerrarListaClipsAudio()
                                    }
                                }

                                override fun alTocarConUnDedo(xPx: Float, yPx: Float): Boolean {
                                    val marcador = lienzo.buscarMarcadorAudioEnPantalla(xPx, yPx) ?: return false
                                    return viewModel.alTocarMarcadorAudio(marcador)
                                }

                                override fun estaEnArrastreActivo(): Boolean =
                                    lapizManipulandoSeleccion || lapizManipulandoImagen || lapizConsumioInstrumento

                                override fun alCambiarHaloPuntaQuieta(halo: EstadoHaloPuntaQuieta) {
                                    viewModel.alCambiarHalo(halo)
                                }

                                override fun alInvocarBarraFlotante(xPx: Float, yPx: Float) {
                                    // F5.A8: cerrar borrador activo y limpiar su círculo antes de mostrar la barra
                                    val loteBorrado = lienzo.finalizarBorrado()
                                    if (loteBorrado != null) {
                                        viewModel.alFinalizarBorrado(loteBorrado)
                                    } else {
                                        lienzo.cancelarBorrado()
                                    }
                                    viewModel.cancelarCapturaOGestoPendiente()
                                    lapizEnModoInterceptado = null
                                    lapizManipulandoSeleccion = false
                                    viewModel.invocarBarraEnPunto(xPx, yPx)
                                }

                                override fun alMantenerParaReconocerForma(xPx: Float, yPx: Float) {
                                    val st = viewModel.ui.value
                                    val esAutoForma = st.herramientaActiva == HerramientaEditor.SHAPES &&
                                        st.formaActiva == com.conexion.apuntes.motor.ModoForma.AUTO_FORMAS
                                    if (st.herramientaActiva != HerramientaEditor.PEN && !esAutoForma) return
                                    val pagIdx = lienzo.paginaIndiceDeTrazoHumedo() ?: return
                                    val capaIdx = lienzo.capaIndiceDeTrazoHumedo() ?: return
                                    val res = lienzo.convertirTrazoHumedoEnAutoForma(
                                        imanCuadricula = st.imanCuadricula,
                                        imanAngulos = st.imanAngulos,
                                        rellenoAlpha = if (esAutoForma && st.rellenoFormaActivo) 64 else null,
                                    ) ?: return
                                    viewModel.aplicarAutoFormaDesdeLienzo(pagIdx, capaIdx, res)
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
                                    val pos = lienzo.pantallaAPaginaPt(x, y)
                                    if (pos != null) {
                                        viewModel.registrarPuntoSobrePapel(pos.paginaIndice, pos.xPt, pos.yPt)
                                    }

                                    // 0. Manipulación directa con lápiz sobre Regla / Escuadra / Compás (`F4.1`)
                                    if (lapizConsumioInstrumento) {
                                        when (event.actionMasked) {
                                            MotionEvent.ACTION_MOVE -> {
                                                if (lienzo.motorInstrumentos.estaManipulando) {
                                                    lienzo.moverInteraccionInstrumento(x, y)
                                                }
                                            }
                                            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                                                if (lienzo.motorInstrumentos.estaManipulando) {
                                                    lienzo.moverInteraccionInstrumento(x, y)
                                                    lienzo.finalizarInteraccionInstrumento()
                                                }
                                                lapizConsumioInstrumento = false
                                            }
                                            MotionEvent.ACTION_CANCEL -> {
                                                lienzo.finalizarInteraccionInstrumento()
                                                lapizConsumioInstrumento = false
                                            }
                                        }
                                        return true
                                    }
                                    if (
                                        (event.actionMasked == MotionEvent.ACTION_DOWN ||
                                            event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) &&
                                        lienzo.tieneInstrumentoActivo() &&
                                        lienzo.iniciarInteraccionInstrumento(x, y)
                                    ) {
                                        lapizConsumioInstrumento = true
                                        return true
                                    }

                                    // 1. Manipulación directa con lápiz de la selección activa (`F4.3`)
                                    if (lapizManipulandoSeleccion) {
                                        when (event.actionMasked) {
                                            MotionEvent.ACTION_MOVE -> {
                                                if (pos != null) viewModel.moverArrastreSeleccion(pos.xPt, pos.yPt)
                                            }
                                            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                                                if (pos != null) viewModel.moverArrastreSeleccion(pos.xPt, pos.yPt)
                                                viewModel.finalizarArrastreSeleccion()
                                                lapizManipulandoSeleccion = false
                                            }
                                            MotionEvent.ACTION_CANCEL -> {
                                                viewModel.finalizarArrastreSeleccion()
                                                lapizManipulandoSeleccion = false
                                            }
                                        }
                                        return true
                                    }
                                    if (
                                        !esBorradorHardware &&
                                        (event.actionMasked == MotionEvent.ACTION_DOWN ||
                                            event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) &&
                                        pos != null &&
                                        viewModel.ui.value.seleccionActiva != null
                                    ) {
                                        val zona = viewModel.hitTestSeleccionActiva(
                                            pos.paginaIndice,
                                            pos.xPt,
                                            pos.yPt,
                                            lienzo.camaraActual().pxPorPt,
                                            lienzo.densidadPantalla(),
                                        )
                                        if (zona != ZonaManijaSeleccion.NINGUNA &&
                                            viewModel.iniciarArrastreSeleccion(pos.paginaIndice, pos.xPt, pos.yPt, zona)
                                        ) {
                                            lapizManipulandoSeleccion = true
                                            return true
                                        } else if (st.herramientaActiva != HerramientaEditor.LASSO) {
                                            viewModel.deseleccionarSeleccionActiva()
                                        }
                                    }

                                    // 2. Manipulación directa con lápiz de una imagen seleccionada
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
                                            st.herramientaActiva == HerramientaEditor.INSERT &&
                                            lienzo.seleccionarImagenEnPunto(x, y) &&
                                            lienzo.iniciarInteraccionImagen(x, y)
                                        ) {
                                            lapizManipulandoImagen = true
                                            return true
                                        }
                                    }

                                    // 3. Herramientas no-trazo interceptadas (`NINGUNA`, `TEXTO`, `VSPACE`, `SHAPES`, `LASSO`)
                                    val modoInt = lapizEnModoInterceptado
                                    if (modoInt != null) {
                                        when (modoInt) {
                                            HerramientaEditor.NINGUNA -> {
                                                if (event.actionMasked == MotionEvent.ACTION_UP ||
                                                    event.actionMasked == MotionEvent.ACTION_POINTER_UP
                                                ) {
                                                    val marcador = lienzo.buscarMarcadorAudioEnPantalla(x, y)
                                                    if (marcador != null) {
                                                        viewModel.alTocarMarcadorAudio(marcador)
                                                    }
                                                    lapizEnModoInterceptado = null
                                                } else if (event.actionMasked == MotionEvent.ACTION_CANCEL) {
                                                    lapizEnModoInterceptado = null
                                                }
                                            }
                                            HerramientaEditor.TEXTO -> {
                                                if (event.actionMasked == MotionEvent.ACTION_UP ||
                                                    event.actionMasked == MotionEvent.ACTION_POINTER_UP
                                                ) {
                                                    if (pos != null) {
                                                        viewModel.abrirOEditarTextoEn(pos.paginaIndice, pos.xPt, pos.yPt, c)
                                                    }
                                                    lapizEnModoInterceptado = null
                                                } else if (event.actionMasked == MotionEvent.ACTION_CANCEL) {
                                                    lapizEnModoInterceptado = null
                                                }
                                            }
                                            HerramientaEditor.VSPACE -> {
                                                when (event.actionMasked) {
                                                    MotionEvent.ACTION_MOVE -> if (pos != null) viewModel.moverEspacioVertical(pos.yPt)
                                                    MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                                                        if (pos != null) viewModel.finalizarEspacioVertical(pos.yPt)
                                                        else viewModel.cancelarCapturaOGestoPendiente()
                                                        lapizEnModoInterceptado = null
                                                    }
                                                    MotionEvent.ACTION_CANCEL -> {
                                                        viewModel.cancelarCapturaOGestoPendiente()
                                                        lapizEnModoInterceptado = null
                                                    }
                                                }
                                            }
                                            HerramientaEditor.SHAPES -> {
                                                when (event.actionMasked) {
                                                    MotionEvent.ACTION_MOVE -> if (pos != null) viewModel.moverGestoForma(pos.xPt, pos.yPt, c)
                                                    MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                                                        if (pos != null) viewModel.finalizarGestoForma(pos.xPt, pos.yPt, c)
                                                        else viewModel.cancelarGestoForma()
                                                        lapizEnModoInterceptado = null
                                                    }
                                                    MotionEvent.ACTION_CANCEL -> {
                                                        viewModel.cancelarGestoForma()
                                                        lapizEnModoInterceptado = null
                                                    }
                                                }
                                            }
                                            HerramientaEditor.LASSO -> {
                                                when (event.actionMasked) {
                                                    MotionEvent.ACTION_MOVE -> if (pos != null) viewModel.moverCapturaSeleccion(pos.xPt, pos.yPt)
                                                    MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                                                        if (pos != null) viewModel.finalizarCapturaSeleccion(pos.xPt, pos.yPt)
                                                        else viewModel.cancelarCapturaOGestoPendiente()
                                                        lapizEnModoInterceptado = null
                                                    }
                                                    MotionEvent.ACTION_CANCEL -> {
                                                        viewModel.cancelarCapturaOGestoPendiente()
                                                        lapizEnModoInterceptado = null
                                                    }
                                                }
                                            }
                                            HerramientaEditor.LASER -> {
                                                when (event.actionMasked) {
                                                    MotionEvent.ACTION_MOVE -> {
                                                        for (h in 0 until event.historySize) {
                                                            val hp = lienzo.pantallaAPaginaPt(
                                                                event.getHistoricalX(pointerIndex, h),
                                                                event.getHistoricalY(pointerIndex, h),
                                                            )
                                                            if (hp != null) viewModel.agregarPuntoLaser(hp.paginaIndice, hp.xPt, hp.yPt)
                                                        }
                                                        if (pos != null) viewModel.agregarPuntoLaser(pos.paginaIndice, pos.xPt, pos.yPt)
                                                    }
                                                    MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                                                        if (pos != null && event.actionMasked != MotionEvent.ACTION_CANCEL) {
                                                            viewModel.agregarPuntoLaser(pos.paginaIndice, pos.xPt, pos.yPt)
                                                        }
                                                        lapizEnModoInterceptado = null
                                                    }
                                                }
                                            }
                                            HerramientaEditor.PLAY_AUDIO -> {
                                                if (event.actionMasked == MotionEvent.ACTION_UP ||
                                                    event.actionMasked == MotionEvent.ACTION_POINTER_UP
                                                ) {
                                                    val marcador = lienzo.buscarMarcadorAudioEnPantalla(x, y)
                                                    if (marcador != null) {
                                                        viewModel.alTocarMarcadorAudio(marcador)
                                                    } else if (pos != null) {
                                                        viewModel.alTocarHojaEnModoAudio(pos.paginaIndice, pos.xPt, pos.yPt)
                                                    }
                                                    lapizEnModoInterceptado = null
                                                } else if (event.actionMasked == MotionEvent.ACTION_CANCEL) {
                                                    lapizEnModoInterceptado = null
                                                }
                                            }
                                            else -> lapizEnModoInterceptado = null
                                        }
                                        return true
                                    }

                                    if (
                                        !esBorradorHardware &&
                                        (event.actionMasked == MotionEvent.ACTION_DOWN ||
                                            event.actionMasked == MotionEvent.ACTION_POINTER_DOWN)
                                    ) {
                                        when (st.herramientaActiva) {
                                            HerramientaEditor.NINGUNA -> {
                                                lapizEnModoInterceptado = HerramientaEditor.NINGUNA
                                                return true
                                            }
                                            HerramientaEditor.TEXTO -> {
                                                lapizEnModoInterceptado = HerramientaEditor.TEXTO
                                                return true
                                            }
                                            HerramientaEditor.VSPACE -> {
                                                if (pos != null) {
                                                    viewModel.iniciarEspacioVertical(pos.paginaIndice, pos.yPt)
                                                    lapizEnModoInterceptado = HerramientaEditor.VSPACE
                                                    return true
                                                }
                                            }
                                            HerramientaEditor.SHAPES -> {
                                                if (st.formaActiva == com.conexion.apuntes.motor.ModoForma.AUTO_FORMAS) {
                                                    // AUTO_FORMAS dibuja como trazo húmedo y reconoce al soltar/mantener
                                                    return false
                                                }
                                                if (pos != null) {
                                                    viewModel.iniciarGestoForma(pos.paginaIndice, pos.xPt, pos.yPt, c)
                                                    lapizEnModoInterceptado = HerramientaEditor.SHAPES
                                                    return true
                                                }
                                            }
                                            HerramientaEditor.LASSO -> {
                                                if (pos != null) {
                                                    viewModel.deseleccionarSeleccionActiva()
                                                    viewModel.iniciarCapturaSeleccion(pos.paginaIndice, pos.xPt, pos.yPt)
                                                    lapizEnModoInterceptado = HerramientaEditor.LASSO
                                                    return true
                                                }
                                            }
                                            HerramientaEditor.LASER -> {
                                                if (pos != null) {
                                                    viewModel.agregarPuntoLaser(pos.paginaIndice, pos.xPt, pos.yPt)
                                                }
                                                lapizEnModoInterceptado = HerramientaEditor.LASER
                                                return true
                                            }
                                            HerramientaEditor.PLAY_AUDIO -> {
                                                lapizEnModoInterceptado = HerramientaEditor.PLAY_AUDIO
                                                return true
                                            }
                                            else -> Unit
                                        }
                                    }

                                    // 4. Borrador (`deleteStroke` y `standard` splitting; `whiteout` fluye como trazo húmedo)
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
                    lienzo.overlaysAvanzados = overlays
                    lienzo.establecerImanesInstrumentos(
                        imanCuadricula = estado.imanCuadricula,
                        imanAngulos = estado.imanAngulos,
                    )
                    lienzo.establecerInstrumento(estado.instrumentoActivo.aInstrumentoGeometrico())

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

        // 2. Cápsula inferior izquierda: [ pág / total ] | [ − ] [ zoom% ] [ + ]
        if (!estado.modoPresentacion) {
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(start = 18.dp, bottom = 14.dp)
                .appleGlass(hazeState, CircleShape, elevacion = 6.dp)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { viewModel.abrirPanelPaginas() },
                    )
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                TextoCalmo(
                    texto = "${estado.paginaActual} / ${estado.totalPaginas}",
                    estilo = TipografiaPapelCalmo.subtitulo11(c.ink, FontWeight.Medium),
                )
            }
            Box(modifier = Modifier.width(1.dp).height(14.dp).background(c.border))
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { vistaLienzoRef?.aplicarZoom(1f / 1.15f) },
                    )
                    .padding(horizontal = 7.dp, vertical = 4.dp),
            ) {
                TextoCalmo("−", TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.Medium))
            }
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { vistaLienzoRef?.encajarAnchoActual() },
                    )
                    .padding(horizontal = 4.dp, vertical = 4.dp),
            ) {
                TextoCalmo(
                    texto = "${(estado.zoomActual * 100f).roundToInt()}%",
                    estilo = TipografiaPapelCalmo.badge10(c.muted, FontWeight.Medium),
                )
            }
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { vistaLienzoRef?.aplicarZoom(1.15f) },
                    )
                    .padding(horizontal = 7.dp, vertical = 4.dp),
            ) {
                TextoCalmo("+", TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.Medium))
            }
        }
        }

        // 2b. Barras de desplazamiento flotantes arrastrables (vertical y horizontal)
        BarrasDesplazamientoPapelCalmo(
            fracY = scrollFracY,
            thumbY = scrollThumbY,
            fracX = scrollFracX,
            thumbX = scrollThumbX,
            onScrollY = { f -> vistaLienzoRef?.irAProgresoScrollVertical(f) },
            onScrollX = { f -> vistaLienzoRef?.irAProgresoScrollHorizontal(f) },
        )

        if (!estado.modoPresentacion) {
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

        // 4. Cápsula Superior Derecha Apple Glass + PanelCapas (276dp) y Sync (272dp)
        CapsulaSuperiorDerechaApple(
            hazeState = hazeState,
            estado = estado,
            onDeshacer = { viewModel.deshacer() },
            onRehacer = { viewModel.rehacer() },
            onAlternarCapas = { viewModel.alternarPopover(PopoverEditor.LAYERS) },
            onAlternarAudios = { viewModel.alternarPopover(PopoverEditor.AUDIOS) },
            onIrAMarcadorAudio = { viewModel.irAMarcadorAudio(it) },
            onAlternarSync = { viewModel.alternarPopover(PopoverEditor.SYNC) },
            onAgregarCapaArriba = { viewModel.agregarCapaEn(arriba = true) },
            onAgregarCapaAbajo = { viewModel.agregarCapaEn(arriba = false) },
            onSeleccionarCapa = { viewModel.seleccionarCapa(it) },
            onRenombrarCapa = { idx, nom -> viewModel.renombrarCapa(idx, nom) },
            onAlternarVisibilidadCapa = { viewModel.alternarVisibilidadCapa(it) },
            onFusionarCapaAbajo = { viewModel.fusionarCapaAbajo(it) },
            onEliminarCapa = { viewModel.eliminarCapa(it) },
            onAlternarOcultarFondo = { viewModel.alternarOcultarFondo() },
            onAlternarRecolorearPdfNoche = { viewModel.alternarRecolorearPdfNoche() },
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
            onAlternarPopoverReglas = { viewModel.alPulsarBotonReglas() },
            onSeleccionarColorRapido = { viewModel.seleccionarColorRapido(it, c) },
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
            onAlternarSeleccionMulticapa = { viewModel.alternarSeleccionMulticapa() },
            onPegarVectorial = { viewModel.pegarPortapapelesVectorial(enPuntero = true) },
            onSeleccionarInstrumento = { viewModel.seleccionarInstrumento(it) },
            onAlternarImanCuadricula = { viewModel.alternarImanCuadricula() },
            onAlternarImanAngulos = { viewModel.alternarImanAngulos() },
            onSeleccionarForma = { viewModel.seleccionarForma(it) },
            onAlternarRellenoForma = { viewModel.alternarRellenoForma() },
            onInsertarImagenGaleria = {
                viewModel.cerrarPopovers()
                selectorImagenGaleria.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                )
            },
            onInsertarImagenCamara = { lanzarCamaraImagen() },
            onInsertarTexto = { viewModel.iniciarCuadroTextoEnPaginaActual(c) },
            onAbrirPanelPaginas = { viewModel.abrirPanelPaginas() },
            onAbrirHojaPagina = { viewModel.abrirHojaPagina() },
            onInsertarLatex = { viewModel.iniciarFormulaLatexEnPaginaActual() },
            onActivarLaser = { viewModel.activarPunteroLaser() },
            onActivarPresentacion = { viewModel.alternarModoPresentacion(true) },
            onAbrirAudio = { viewModel.activarModoPlayAudio() },
            onAccionInsertar = { viewModel.notificarAccionInsertar(it) },
        )
        } else {
            // Modo Presentación inmersivo (`F5.2`): únicamente una píldora discreta superior derecha
            BarraPresentacionPapelCalmo(
                hazeState = hazeState,
                herramienta = estado.herramientaActiva,
                modoLaser = estado.modoLaser,
                onLaser = { viewModel.activarPunteroLaser(it) },
                onBoligrafo = { viewModel.seleccionarHerramienta(HerramientaEditor.PEN) },
                onSalir = { viewModel.alternarModoPresentacion(false) },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 18.dp, end = 18.dp),
            )
        }

        // 6. Halo circular 44×44dp del gesto «Punta quieta»
        HaloPuntaQuieta(estado = estado.haloPuntaQuieta)

        // 6b. Píldora flotante minimalista cuando hay una imagen seleccionada (mover/redimensionar)
        val barraTopPadding = if (estado.barraFijada) 128.dp else 14.dp
        AnimatedVisibility(
            visible = estado.imagenSeleccionadaId != null,
            enter = menuIn(150, TransformOrigin(0.5f, 0f)),
            exit = menuOut(120, TransformOrigin(0.5f, 0f)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = barraTopPadding),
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

        // 6c. Barra contextual de Selección Avanzada (`F4.3` + `F5.1`/`F5.3`, horizontalScroll)
        val selAct = estado.seleccionActiva
        val tipoUnicoSel = remember(selAct, estado.documento) {
            val s = selAct
            val d = estado.documento
            if (s == null || d == null || s.items.size != 1) null
            else {
                val item = s.items[0]
                d.paginas.getOrNull(s.paginaIndice)?.capas?.getOrNull(item.capaIndice)
                    ?.elementos?.firstOrNull { el -> el.id == item.elementoId }
            }
        }
        val hayUnTextoEnSel = tipoUnicoSel is ElementoPagina.Texto
        val hayUnLatexEnSel = tipoUnicoSel is ElementoPagina.TexImage
        val hayAudioEnSel = (tipoUnicoSel as? ElementoPagina.Trazo)?.audioFn?.isNotBlank() == true
        AnimatedVisibility(
            visible = selAct != null && !selAct.estaVacia,
            enter = menuIn(150, TransformOrigin(0.5f, 0f)),
            exit = menuOut(120, TransformOrigin(0.5f, 0f)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = barraTopPadding, start = 16.dp, end = 16.dp),
        ) {
            if (selAct != null) {
                BarraSeleccionActiva(
                    hazeState = hazeState,
                    cantidad = selAct.cantidad,
                    mostrarEditarTexto = hayUnTextoEnSel,
                    mostrarEditarLatex = hayUnLatexEnSel,
                    mostrarReproducirAudio = hayAudioEnSel,
                    onCopiar = { viewModel.copiarSeleccionActiva() },
                    onCortar = { viewModel.cortarSeleccionActiva() },
                    onDuplicar = { viewModel.duplicarSeleccionActiva() },
                    onFrente = { viewModel.ordenZSeleccionActiva(AccionOrdenZ.TRAER_AL_FRENTE) },
                    onAtras = { viewModel.ordenZSeleccionActiva(AccionOrdenZ.ENVIAR_ATRAS) },
                    onCapaArriba = { viewModel.moverSeleccionACapa(+1) },
                    onCapaAbajo = { viewModel.moverSeleccionACapa(-1) },
                    onEditarTexto = { viewModel.editarTextoDeSeleccionActiva() },
                    onEditarLatex = { viewModel.editarLatexDeSeleccionActiva() },
                    onReproducirAudio = { viewModel.reproducirAudioDeSeleccionActiva() },
                    onEliminar = { viewModel.eliminarSeleccionActiva() },
                    onListo = { viewModel.deseleccionarSeleccionActiva() },
                )
            }
        }

        // 6d. Barra contextual de Selección de Texto PDF (`F4.6`)
        val selPdf = estado.seleccionTextoPdf
        AnimatedVisibility(
            visible = selPdf != null,
            enter = menuIn(150, TransformOrigin(0.5f, 0f)),
            exit = menuOut(120, TransformOrigin(0.5f, 0f)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = barraTopPadding),
        ) {
            if (selPdf != null) {
                BarraSeleccionTextoPdf(
                    hazeState = hazeState,
                    onCopiar = { viewModel.copiarTextoPdfSeleccionado() },
                    onResaltar = { viewModel.resaltarTextoPdfSeleccionado() },
                    onSubrayar = { viewModel.subrayarTextoPdfSeleccionado(c) },
                    onCerrar = { viewModel.deseleccionarTextoPdf() },
                )
            }
        }

        // 6e. Barra contextual de Curva Spline en construcción (`F4.2`)
        AnimatedVisibility(
            visible = estado.nodosSplinePendientes > 0,
            enter = menuIn(150, TransformOrigin(0.5f, 0f)),
            exit = menuOut(120, TransformOrigin(0.5f, 0f)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = barraTopPadding),
        ) {
            BarraSplineActiva(
                hazeState = hazeState,
                nodos = estado.nodosSplinePendientes,
                onConfirmar = { viewModel.confirmarSplineActivo(c) },
                onCancelar = { viewModel.cancelarSplineActivo() },
            )
        }

        // 6f. Píldora rápida para modo Espacio Vertical (`Todas las capas` / `Solo activa`)
        AnimatedVisibility(
            visible = estado.herramientaActiva == HerramientaEditor.VSPACE && selAct == null,
            enter = menuIn(150, TransformOrigin(0.5f, 0f)),
            exit = menuOut(120, TransformOrigin(0.5f, 0f)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = barraTopPadding),
        ) {
            Row(
                modifier = Modifier
                    .height(36.dp)
                    .appleGlass(hazeState, CircleShape)
                    .clickable { viewModel.alternarSoloCapaActivaVSpace() }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                TextoCalmo("Espacio vertical:", TipografiaPapelCalmo.badge10(c.muted))
                TextoCalmo(
                    texto = if (estado.soloCapaActivaVSpace) "Solo capa activa" else "Todas las capas",
                    estilo = TipografiaPapelCalmo.subtitulo11(c.accent, FontWeight.SemiBold),
                )
            }
        }

        // 6g. Editor inline de texto `<text>` (`F4.6`) con `imePadding()`
        val edTxt = estado.edicionTexto
        if (edTxt != null) {
            OverlayTextoPapelCalmo(
                hazeState = hazeState,
                edicion = edTxt,
                onCambiar = { fn -> viewModel.actualizarBorradorTexto(fn) },
                onConfirmar = { viewModel.confirmarEdicionTexto() },
                onCancelar = { viewModel.cancelarEdicionTexto() },
            )
        }

        // 6h. Editor modal offline de fórmula LaTeX `<teximage>` (`F5.1`)
        val edTex = estado.edicionLatex
        if (edTex != null) {
            DialogoLatex(
                hazeState = hazeState,
                edicion = edTex,
                onCambiar = { fn -> viewModel.actualizarBorradorLatex(fn) },
                onConfirmar = { viewModel.confirmarEdicionLatex() },
                onCancelar = { viewModel.cancelarEdicionLatex() },
            )
        }

        // 6i. Píldora contextual de Puntero Láser (`F5.2`, fuera de modo presentación)
        AnimatedVisibility(
            visible = !estado.modoPresentacion && estado.herramientaActiva == HerramientaEditor.LASER && selAct == null,
            enter = menuIn(150, TransformOrigin(0.5f, 0f)),
            exit = menuOut(120, TransformOrigin(0.5f, 0f)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = barraTopPadding),
        ) {
            BarraLaserPapelCalmo(
                hazeState = hazeState,
                modoLaser = estado.modoLaser,
                onCambiarModo = { viewModel.cambiarModoLaser(it) },
                onPresentacion = { viewModel.alternarModoPresentacion(true) },
                onSalir = { viewModel.seleccionarHerramienta(HerramientaEditor.PEN) },
            )
        }

        // 6j. Píldora contextual de Audio Sincronizado (`F5.3`)
        val mostrarAudio = !estado.modoPresentacion && (
            estado.audio.grabando ||
                estado.audio.archivoReproduciendo != null ||
                estado.herramientaActiva == HerramientaEditor.PLAY_AUDIO
            )
        AnimatedVisibility(
            visible = mostrarAudio && selAct == null,
            enter = menuIn(150, TransformOrigin(0.5f, 0f)),
            exit = menuOut(120, TransformOrigin(0.5f, 0f)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = barraTopPadding),
        ) {
            BarraAudioPapelCalmo(
                hazeState = hazeState,
                audio = estado.audio,
                onGrabar = { iniciarGrabacionConPermiso() },
                onPausarGrabacion = { viewModel.pausarOReanudarGrabacionAudio() },
                onDetenerGrabacion = { viewModel.detenerGrabacionAudio() },
                onPausarReproduccion = { viewModel.pausarOReanudarReproduccionAudio() },
                onDetenerReproduccion = { viewModel.detenerReproduccionAudio() },
                onAlternarListaClips = { viewModel.alternarListaClipsAudio() },
                onReproducirClip = { archivo -> viewModel.reproducirOPausarAudioArchivo(archivo) },
                onEliminarClip = { archivo -> viewModel.eliminarClipAudio(archivo) },
                onSalirModo = {
                    viewModel.cerrarListaClipsAudio()
                    viewModel.seleccionarHerramienta(HerramientaEditor.PEN)
                },
            )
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

        // 9. Panel de Páginas / Miniaturas / Disposición / Índice PDF (`F4.5`)
        if (estado.mostrarPanelPaginas) {
            PanelPaginas(
                hazeState = hazeState,
                estado = estado,
                archivoPdf = viewModel.archivoPdfActual(),
                onCerrar = { viewModel.cerrarPanelPaginas() },
                onCambiarDisposicion = { viewModel.establecerModoDisposicionPaginas(it) },
                onIrAPagina = { vistaLienzoRef?.irAPagina(it) },
                onIrAPaginaAnotada = { viewModel.irAPaginaAnotada(it) },
                onReordenarPagina = { orig, dest -> viewModel.reordenarPagina(orig, dest) },
                onDuplicarActual = { viewModel.duplicarPaginaActual() },
                onEliminarActual = { viewModel.eliminarPaginaActual() },
                onAbrirConfigPagina = { viewModel.abrirHojaPagina() },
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
    onAlternarAudios: () -> Unit,
    onIrAMarcadorAudio: (String) -> Unit,
    onAlternarSync: () -> Unit,
    onAgregarCapaArriba: () -> Unit,
    onAgregarCapaAbajo: () -> Unit,
    onSeleccionarCapa: (Int) -> Unit,
    onRenombrarCapa: (Int, String) -> Unit,
    onAlternarVisibilidadCapa: (Int) -> Unit,
    onFusionarCapaAbajo: (Int) -> Unit,
    onEliminarCapa: (Int) -> Unit,
    onAlternarOcultarFondo: () -> Unit,
    onAlternarRecolorearPdfNoche: () -> Unit,
    onAbrirHojaPagina: () -> Unit,
    onActualizarSync: () -> Unit,
    onAbrirAjustesSync: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = LocalPapelCalmo.current
    val layersAbierto = estado.popoverAbierto == PopoverEditor.LAYERS
    val audiosAbierto = estado.popoverAbierto == PopoverEditor.AUDIOS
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

            if (estado.audio.clips.isNotEmpty()) {
                val interAudios = remember { MutableInteractionSource() }
                val audioActivo = audiosAbierto || estado.audio.reproduciendo
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .applePressScale(interAudios)
                        .clip(CircleShape)
                        .background(if (audiosAbierto) c.accentSoft else Color.Transparent)
                        .clickable(
                            interactionSource = interAudios,
                            indication = null,
                            onClick = onAlternarAudios,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    IconoCalmo(
                        icono = IconosPapelCalmo.Audio,
                        tint = if (audioActivo) c.accent else c.ink,
                        tamano = 18.dp,
                    )
                }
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

        // Popover Índice de Audios (`F5.A12`, width = 256dp, radius = 20dp, Apple Glass 26dp)
        AnimatedVisibility(
            visible = audiosAbierto && estado.audio.clips.isNotEmpty(),
            enter = menuIn(170, TransformOrigin(1f, 0f)),
            exit = menuOut(120, TransformOrigin(1f, 0f)),
            modifier = Modifier.padding(top = 68.dp, end = 16.dp),
        ) {
            Column(
                modifier = Modifier
                    .width(256.dp)
                    .appleGlass(hazeState, RoundedCornerShape(20.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextoCalmo("AUDIOS", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
                    TextoCalmo("${estado.audio.clips.size}", TipografiaPapelCalmo.badge10(c.muted))
                }
                for (clip in estado.audio.clips) {
                    val esActual = estado.audio.archivoReproduciendo == clip.archivo
                    val icono = if (esActual && estado.audio.reproduciendo) "❚❚" else "▶"
                    val meta = buildString {
                        clip.paginaIndice?.let { append("pág. ${it + 1}") }
                        if (clip.duracionMs > 0L) {
                            if (isNotEmpty()) append(" · ")
                            append(formatearTiempoAudio(clip.duracionMs))
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (esActual) c.accentSoft else c.rowHover)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { onIrAMarcadorAudio(clip.archivo) },
                            )
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(if (esActual) c.accent else c.accentSoft),
                            contentAlignment = Alignment.Center,
                        ) {
                            TextoCalmo(
                                texto = icono,
                                estilo = TipografiaPapelCalmo.badge10(
                                    if (esActual) Color.White else c.accent,
                                    FontWeight.SemiBold,
                                ),
                            )
                        }
                        TextoCalmo(
                            texto = clip.etiqueta,
                            estilo = TipografiaPapelCalmo.subtitulo11(
                                if (esActual) c.accent else c.ink,
                                if (esActual) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                        )
                        if (meta.isNotEmpty()) {
                            TextoCalmo(meta, TipografiaPapelCalmo.badge10(c.muted))
                        }
                    }
                }
            }
        }

        // Panel completo de Capas (`F4.5`, 276dp, Apple Glass)
        AnimatedVisibility(
            visible = layersAbierto,
            enter = menuIn(170, TransformOrigin(1f, 0f)),
            exit = menuOut(120, TransformOrigin(1f, 0f)),
            modifier = Modifier.padding(top = 68.dp, end = 16.dp),
        ) {
            PanelCapas(
                hazeState = hazeState,
                estado = estado,
                onSeleccionarCapa = onSeleccionarCapa,
                onAgregarCapaArriba = onAgregarCapaArriba,
                onAgregarCapaAbajo = onAgregarCapaAbajo,
                onRenombrarCapa = onRenombrarCapa,
                onAlternarVisibilidadCapa = onAlternarVisibilidadCapa,
                onFusionarCapaAbajo = onFusionarCapaAbajo,
                onEliminarCapa = onEliminarCapa,
                onAlternarOcultarFondo = onAlternarOcultarFondo,
                onAlternarRecolorearPdfNoche = onAlternarRecolorearPdfNoche,
                onAbrirHojaPagina = onAbrirHojaPagina,
            )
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

private fun InstrumentoActivo.aInstrumentoGeometrico(): InstrumentoGeometrico = when (this) {
    InstrumentoActivo.NINGUNO -> InstrumentoGeometrico.NINGUNO
    InstrumentoActivo.REGLA -> InstrumentoGeometrico.REGLA
    InstrumentoActivo.ESCUADRA -> InstrumentoGeometrico.ESCUADRA
    InstrumentoActivo.COMPAS -> InstrumentoGeometrico.COMPAS
}

// ============================================================================
// OVERLAYS CONTEXTUALES DE FASE 4 («Papel Calmo»)
// ============================================================================

@Composable
private fun BarraSeleccionActiva(
    hazeState: HazeState,
    cantidad: Int,
    mostrarEditarTexto: Boolean,
    mostrarEditarLatex: Boolean,
    mostrarReproducirAudio: Boolean,
    onCopiar: () -> Unit,
    onCortar: () -> Unit,
    onDuplicar: () -> Unit,
    onFrente: () -> Unit,
    onAtras: () -> Unit,
    onCapaArriba: () -> Unit,
    onCapaAbajo: () -> Unit,
    onEditarTexto: () -> Unit,
    onEditarLatex: () -> Unit,
    onReproducirAudio: () -> Unit,
    onEliminar: () -> Unit,
    onListo: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    Row(
        modifier = Modifier
            .height(40.dp)
            .appleGlass(hazeState, CircleShape)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TextoCalmo("$cantidad sel.", TipografiaPapelCalmo.subtitulo11(c.muted, FontWeight.Medium))
        Box(modifier = Modifier.width(1.dp).height(14.dp).background(c.border))
        AccionChipBarra("Copiar", onClick = onCopiar)
        AccionChipBarra("Cortar", onClick = onCortar)
        AccionChipBarra("Duplicar", onClick = onDuplicar)
        if (mostrarEditarTexto) {
            AccionChipBarra("Editar", color = c.accent, onClick = onEditarTexto)
        }
        if (mostrarEditarLatex) {
            AccionChipBarra("Editar Σ", color = c.accent, onClick = onEditarLatex)
        }
        if (mostrarReproducirAudio) {
            AccionChipBarra("▶ Audio", color = c.accent, onClick = onReproducirAudio)
        }
        Box(modifier = Modifier.width(1.dp).height(14.dp).background(c.border))
        AccionChipBarra("Frente", onClick = onFrente)
        AccionChipBarra("Atrás", onClick = onAtras)
        AccionChipBarra("Capa ↑", onClick = onCapaArriba)
        AccionChipBarra("Capa ↓", onClick = onCapaAbajo)
        Box(modifier = Modifier.width(1.dp).height(14.dp).background(c.border))
        AccionChipBarra("Eliminar", color = Color(0xFFD64545), onClick = onEliminar)
        AccionChipBarra("Listo", color = c.accent, peso = FontWeight.SemiBold, onClick = onListo)
    }
}

@Composable
private fun BarraSeleccionTextoPdf(
    hazeState: HazeState,
    onCopiar: () -> Unit,
    onResaltar: () -> Unit,
    onSubrayar: () -> Unit,
    onCerrar: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    Row(
        modifier = Modifier
            .height(40.dp)
            .appleGlass(hazeState, CircleShape)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TextoCalmo("Texto PDF", TipografiaPapelCalmo.subtitulo11(c.muted, FontWeight.Medium))
        Box(modifier = Modifier.width(1.dp).height(14.dp).background(c.border))
        AccionChipBarra("Copiar", color = c.accent, onClick = onCopiar)
        AccionChipBarra("Resaltar", onClick = onResaltar)
        AccionChipBarra("Subrayar", onClick = onSubrayar)
        AccionChipBarra("Cerrar", onClick = onCerrar)
    }
}

@Composable
private fun BarraSplineActiva(
    hazeState: HazeState,
    nodos: Int,
    onConfirmar: () -> Unit,
    onCancelar: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    Row(
        modifier = Modifier
            .height(40.dp)
            .appleGlass(hazeState, CircleShape)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TextoCalmo("Spline · $nodos nodo(s)", TipografiaPapelCalmo.subtitulo11(c.muted, FontWeight.Medium))
        Box(modifier = Modifier.width(1.dp).height(14.dp).background(c.border))
        AccionChipBarra("Cancelar", color = Color(0xFFD64545), onClick = onCancelar)
        AccionChipBarra("Terminar", color = c.accent, peso = FontWeight.SemiBold, onClick = onConfirmar)
    }
}

@Composable
private fun AccionChipBarra(
    texto: String,
    color: Color? = null,
    peso: FontWeight = FontWeight.Medium,
    onClick: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    TextoCalmo(
        texto = texto,
        estilo = TipografiaPapelCalmo.cuerpo12(color ?: c.ink, peso),
        modifier = Modifier
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(vertical = 4.dp),
    )
}

@Composable
private fun OverlayTextoPapelCalmo(
    hazeState: HazeState,
    edicion: EstadoEdicionTexto,
    onCambiar: ((EstadoEdicionTexto) -> EstadoEdicionTexto) -> Unit,
    onConfirmar: () -> Unit,
    onCancelar: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(edicion.elementoOriginalId, edicion.xPt, edicion.yPt) {
        try {
            focusRequester.requestFocus()
        } catch (_: Throwable) {
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = if (c.esOscuro) 0.35f else 0.16f))
            .imePadding()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onConfirmar,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .padding(20.dp)
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .appleGlass(hazeState, RoundedCornerShape(20.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextoCalmo("Cuadro de texto", TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.SemiBold))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Sans", "Serif", "Mono").forEach { f ->
                        val sel = edicion.fuente.equals(f, ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (sel) c.accentSoft else c.rowHover)
                                .clickable { onCambiar { it.copy(fuente = f) } }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            TextoCalmo(f, TipografiaPapelCalmo.badge10(if (sel) c.accent else c.muted))
                        }
                    }
                }
            }

            // Tamaños rápidos
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(10f, 12f, 14f, 18f, 24f).forEach { sz ->
                    val sel = kotlin.math.abs(edicion.tamanoPt - sz) < 0.5f
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (sel) c.accentSoft else c.rowHover)
                            .clickable { onCambiar { it.copy(tamanoPt = sz) } }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        TextoCalmo("${sz.toInt()}pt", TipografiaPapelCalmo.badge10(if (sel) c.accent else c.muted))
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(110.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.card)
                    .border(1.dp, c.border, RoundedCornerShape(12.dp))
                    .padding(10.dp),
            ) {
                BasicTextField(
                    value = edicion.texto,
                    onValueChange = { nuevo -> onCambiar { it.copy(texto = nuevo) } },
                    textStyle = TipografiaPapelCalmo.cuerpo12(c.ink).copy(fontSize = 14.sp),
                    cursorBrush = SolidColor(c.accent),
                    modifier = Modifier
                        .fillMaxSize()
                        .focusRequester(focusRequester),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextoCalmo(
                    texto = "Cancelar",
                    estilo = TipografiaPapelCalmo.cuerpo12(c.muted),
                    modifier = Modifier
                        .clickable(onClick = onCancelar)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.accent)
                        .clickable(onClick = onConfirmar)
                        .padding(horizontal = 16.dp, vertical = 7.dp),
                ) {
                    TextoCalmo("Listo", TipografiaPapelCalmo.cuerpo12(Color.White, FontWeight.SemiBold))
                }
            }
        }
    }
}

private fun formatearTiempoAudio(ms: Long): String {
    val totalSeg = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSeg / 60L
    val seg = totalSeg % 60L
    return "%02d:%02d".format(min, seg)
}

@Composable
private fun BarraLaserPapelCalmo(
    hazeState: HazeState,
    modoLaser: ModoLaser,
    onCambiarModo: (ModoLaser) -> Unit,
    onPresentacion: () -> Unit,
    onSalir: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    Row(
        modifier = Modifier
            .height(40.dp)
            .appleGlass(hazeState, CircleShape)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        IconoCalmo(IconosPapelCalmo.LaserPointer, tint = Color(0xFFFF3B30), tamano = 16.dp)
        ModoLaser.entries.forEach { m ->
            val activo = m == modoLaser
            AccionChipBarra(
                texto = m.etiqueta,
                color = if (activo) c.accent else c.muted,
                peso = if (activo) FontWeight.SemiBold else FontWeight.Medium,
                onClick = { onCambiarModo(m) },
            )
        }
        Box(modifier = Modifier.width(1.dp).height(14.dp).background(c.border))
        AccionChipBarra("Presentar", color = c.ink, onClick = onPresentacion)
        AccionChipBarra("Listo", color = c.accent, peso = FontWeight.SemiBold, onClick = onSalir)
    }
}

@Composable
private fun BarraPresentacionPapelCalmo(
    hazeState: HazeState,
    herramienta: HerramientaEditor,
    modoLaser: ModoLaser,
    onLaser: (ModoLaser) -> Unit,
    onBoligrafo: () -> Unit,
    onSalir: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = LocalPapelCalmo.current
    Row(
        modifier = modifier
            .height(40.dp)
            .appleGlass(hazeState, CircleShape)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AccionChipBarra(
            texto = "Láser",
            color = if (herramienta == HerramientaEditor.LASER) Color(0xFFFF3B30) else c.muted,
            peso = if (herramienta == HerramientaEditor.LASER) FontWeight.SemiBold else FontWeight.Medium,
            onClick = {
                val sig = if (herramienta == HerramientaEditor.LASER && modoLaser == ModoLaser.PLUMA) {
                    ModoLaser.RESALTADOR
                } else {
                    ModoLaser.PLUMA
                }
                onLaser(sig)
            },
        )
        AccionChipBarra(
            texto = "Bolígrafo",
            color = if (herramienta == HerramientaEditor.PEN) c.accent else c.muted,
            peso = if (herramienta == HerramientaEditor.PEN) FontWeight.SemiBold else FontWeight.Medium,
            onClick = onBoligrafo,
        )
        Box(modifier = Modifier.width(1.dp).height(14.dp).background(c.border))
        AccionChipBarra("Salir", color = c.ink, peso = FontWeight.SemiBold, onClick = onSalir)
    }
}

@Composable
private fun BarraAudioPapelCalmo(
    hazeState: HazeState,
    audio: EstadoAudioEditorUi,
    onGrabar: () -> Unit,
    onPausarGrabacion: () -> Unit,
    onDetenerGrabacion: () -> Unit,
    onPausarReproduccion: () -> Unit,
    onDetenerReproduccion: () -> Unit,
    onAlternarListaClips: () -> Unit,
    onReproducirClip: (String) -> Unit,
    onEliminarClip: (String) -> Unit,
    onSalirModo: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .height(46.dp)
                .appleGlass(hazeState, CircleShape)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when {
                audio.grabando -> {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(if (audio.grabacionPausada) c.naranjaCola else Color(0xFFFF3B30)),
                    )
                    TextoCalmo(
                        texto = formatearTiempoAudio(audio.tiempoGrabacionMs),
                        estilo = TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.SemiBold).copy(fontSize = 13.5.sp),
                    )
                    Box(modifier = Modifier.width(1.dp).height(16.dp).background(c.border))
                    AccionChipBarra(if (audio.grabacionPausada) "Reanudar" else "Pausa", onClick = onPausarGrabacion)
                    AccionChipBarra("Detener", color = Color(0xFFD64545), peso = FontWeight.SemiBold, onClick = onDetenerGrabacion)
                }
                audio.archivoReproduciendo != null -> {
                    TextoCalmo(
                        texto = "${formatearTiempoAudio(audio.posicionReproduccionMs)} / ${formatearTiempoAudio(audio.duracionReproduccionMs)}",
                        estilo = TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.Medium).copy(fontSize = 13.5.sp),
                    )
                    Box(modifier = Modifier.width(1.dp).height(16.dp).background(c.border))
                    AccionChipBarra(if (audio.reproduciendo) "Pausa" else "Reanudar", color = c.accent, peso = FontWeight.SemiBold, onClick = onPausarReproduccion)
                    if (audio.clips.size > 1) {
                        AccionChipBarra(
                            texto = "Clips (${audio.clips.size})",
                            color = if (audio.mostrarListaClips) c.accent else c.ink,
                            onClick = onAlternarListaClips,
                        )
                    }
                    AccionChipBarra("Cerrar", onClick = onDetenerReproduccion)
                }
                else -> {
                    TextoCalmo("Audio", TipografiaPapelCalmo.cuerpo12(c.muted, FontWeight.Medium))
                    Box(modifier = Modifier.width(1.dp).height(16.dp).background(c.border))
                    AccionChipBarra("● Grabar", color = Color(0xFFD64545), peso = FontWeight.SemiBold, onClick = onGrabar)
                    if (audio.clips.isNotEmpty()) {
                        AccionChipBarra(
                            texto = "Clips (${audio.clips.size})",
                            color = if (audio.mostrarListaClips) c.accent else c.ink,
                            peso = FontWeight.Medium,
                            onClick = onAlternarListaClips,
                        )
                    } else {
                        TextoCalmo("Toca la hoja o graba", TipografiaPapelCalmo.subtitulo11(c.muted))
                    }
                    AccionChipBarra("Listo", color = c.accent, peso = FontWeight.SemiBold, onClick = onSalirModo)
                }
            }
        }

        // Lista desplegable directa y cómoda de todos los clips `.m4a` del cuaderno (`F5.A4` / `F5.A9`)
        AnimatedVisibility(
            visible = audio.mostrarListaClips && audio.clips.isNotEmpty() && !audio.grabando,
            enter = menuIn(140, TransformOrigin(0.5f, 0f)),
            exit = menuOut(110, TransformOrigin(0.5f, 0f)),
        ) {
            Column(
                modifier = Modifier
                    .widthIn(min = 272.dp, max = 344.dp)
                    .appleGlass(hazeState, RoundedCornerShape(20.dp), elevacion = 10.dp)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (clip in audio.clips) {
                    val esActual = audio.archivoReproduciendo == clip.archivo
                    val iconoEstado = if (esActual && audio.reproduciendo) "❚❚" else "▶"
                    val sufijoPag = clip.paginaIndice?.let { " · p.${it + 1}" } ?: ""
                    val durTxt = if (clip.duracionMs > 0L) formatearTiempoAudio(clip.duracionMs) else "--:--"
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (esActual) c.accentSoft else Color.Transparent)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { onReproducirClip(clip.archivo) },
                            )
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(if (esActual) c.accent else c.accentSoft),
                            contentAlignment = Alignment.Center,
                        ) {
                            TextoCalmo(
                                texto = iconoEstado,
                                estilo = TipografiaPapelCalmo.subtitulo11(
                                    if (esActual) Color.White else c.accent,
                                    FontWeight.SemiBold,
                                ),
                            )
                        }
                        TextoCalmo(
                            texto = "${clip.etiqueta}$sufijoPag",
                            estilo = TipografiaPapelCalmo.cuerpo12(
                                if (esActual) c.accent else c.ink,
                                if (esActual) FontWeight.SemiBold else FontWeight.Medium,
                            ).copy(fontSize = 13.5.sp),
                            modifier = Modifier.weight(1f),
                        )
                        TextoCalmo(
                            texto = durTxt,
                            estilo = TipografiaPapelCalmo.subtitulo11(c.muted),
                        )
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = { onEliminarClip(clip.archivo) },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            TextoCalmo(
                                texto = "×",
                                estilo = TipografiaPapelCalmo.cuerpo12(c.muted, FontWeight.SemiBold).copy(fontSize = 14.sp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BarrasDesplazamientoPapelCalmo(
    fracY: Float,
    thumbY: Float,
    fracX: Float,
    thumbX: Float,
    onScrollY: (Float) -> Unit,
    onScrollX: (Float) -> Unit,
) {
    val c = LocalPapelCalmo.current
    val colorThumb = c.ink.copy(alpha = 0.24f)

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        // Barra vertical derecha
        if (thumbY < 0.98f) {
            val trackH = (constraints.maxHeight * 0.68f).coerceAtLeast(100f)
            val thumbHPx = (trackH * thumbY).coerceIn(with(density) { 36.dp.toPx() }, trackH)
            val maxOffset = (trackH - thumbHPx).coerceAtLeast(1f)
            val yOff = maxOffset * fracY.coerceIn(0f, 1f)
            val topBasePx = (constraints.maxHeight - trackH) * 0.5f

            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset { IntOffset(-with(density) { 6.dp.roundToPx() }, topBasePx.roundToInt()) }
                    .width(12.dp)
                    .height(with(density) { trackH.toDp() })
                    .pointerInput(trackH, thumbHPx) {
                        detectVerticalDragGestures { change, _ ->
                            change.consume()
                            val f = ((change.position.y - thumbHPx * 0.5f) / maxOffset).coerceIn(0f, 1f)
                            onScrollY(f)
                        }
                    },
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset { IntOffset(0, yOff.roundToInt()) }
                        .width(4.dp)
                        .height(with(density) { thumbHPx.toDp() })
                        .clip(CircleShape)
                        .background(colorThumb),
                )
            }
        }

        // Barra horizontal inferior (útil en zoom alto o vista horizontal)
        if (thumbX < 0.98f) {
            val trackW = (constraints.maxWidth * 0.44f).coerceAtLeast(100f)
            val thumbWPx = (trackW * thumbX).coerceIn(with(density) { 36.dp.toPx() }, trackW)
            val maxOffset = (trackW - thumbWPx).coerceAtLeast(1f)
            val xOff = maxOffset * fracX.coerceIn(0f, 1f)
            val navPx = WindowInsets.navigationBars.getBottom(density)

            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .offset { IntOffset(0, -(navPx + with(density) { 4.dp.roundToPx() })) }
                    .width(with(density) { trackW.toDp() })
                    .height(10.dp)
                    .pointerInput(trackW, thumbWPx) {
                        detectHorizontalDragGestures { change, _ ->
                            change.consume()
                            val f = ((change.position.x - thumbWPx * 0.5f) / maxOffset).coerceIn(0f, 1f)
                            onScrollX(f)
                        }
                    },
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .offset { IntOffset(xOff.roundToInt(), 0) }
                        .width(with(density) { thumbWPx.toDp() })
                        .height(3.5.dp)
                        .clip(CircleShape)
                        .background(colorThumb),
                )
            }
        }
    }
}
