package com.conexion.apuntes.ui.navegacion

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.viewmodel.compose.viewModel
import com.conexion.apuntes.Envio
import com.conexion.apuntes.datos.RepositorioApuntes
import com.conexion.apuntes.documento.CodecXopp
import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.OperacionJournal
import com.conexion.apuntes.motor.ConfiguracionTrazoActivo
import com.conexion.apuntes.motor.VistaLienzo
import com.conexion.apuntes.ui.biblioteca.BibliotecaViewModel
import com.conexion.apuntes.ui.biblioteca.CuadernoUi
import com.conexion.apuntes.ui.biblioteca.PantallaBiblioteca
import com.conexion.apuntes.ui.diagnostico.PantallaDiagnosticoLapiz
import com.conexion.apuntes.ui.sync.PantallaTransferencia
import com.conexion.apuntes.ui.sync.TransferenciaViewModel
import com.conexion.apuntes.ui.tema.IconoCalmo
import com.conexion.apuntes.ui.tema.IconosPapelCalmo
import com.conexion.apuntes.ui.tema.LocalPapelCalmo
import com.conexion.apuntes.ui.tema.ModoTema
import com.conexion.apuntes.ui.tema.TemaPapelCalmo
import com.conexion.apuntes.ui.tema.TextoCalmo
import com.conexion.apuntes.ui.tema.TipografiaPapelCalmo
import com.conexion.apuntes.ui.tema.appleGlass
import com.conexion.apuntes.ui.tema.applePressScale
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed interface RutaApuntes {
    data object Biblioteca : RutaApuntes
    data class Editor(val docId: String) : RutaApuntes
    data object Transferencia : RutaApuntes
    data object DiagnosticoLapiz : RutaApuntes
}

/**
 * Router principal de «Apuntes» (Papel Calmo 1:1):
 * Biblioteca ↔ Editor(docId) ↔ Transferencia ↔ DiagnosticoLapiz
 */
@Composable
fun AppApuntes(
    docIdSolicitudExterna: String? = null,
    onConsumirSolicitudExterna: () -> Unit = {},
    onActualizarBarrasSistema: (esOscuro: Boolean) -> Unit,
    onPedirPermisoNotificaciones: () -> Unit,
    registrarEscuchaTeclas: (((KeyEvent) -> Unit)?) -> Unit,
) {
    val contexto = LocalContext.current
    val bibliotecaVm: BibliotecaViewModel = viewModel()
    val transferenciaVm: TransferenciaViewModel = viewModel()

    var ruta by remember { mutableStateOf<RutaApuntes>(RutaApuntes.Biblioteca) }
    var docAbiertoId by remember { mutableStateOf("") }

    LaunchedEffect(docIdSolicitudExterna) {
        if (!docIdSolicitudExterna.isNullOrBlank()) {
            bibliotecaVm.recargar()
            docAbiertoId = docIdSolicitudExterna
            ruta = RutaApuntes.Editor(docIdSolicitudExterna)
            onConsumirSolicitudExterna()
        }
    }
    var modoTema by remember {
        mutableStateOf(
            ModoTema.desdeCodigo(
                Envio.prefs(contexto).getString(
                    TransferenciaViewModel.PREF_MODO_TEMA,
                    ModoTema.PAPEL_CALIDO.codigo,
                ),
            ),
        )
    }

    val oscuroSistema = isSystemInDarkTheme()
    val usarOscuro = when (modoTema) {
        ModoTema.PAPEL_CALIDO -> false
        ModoTema.NOCHE_MATE -> true
        ModoTema.SISTEMA -> oscuroSistema
    }

    LaunchedEffect(usarOscuro) {
        onActualizarBarrasSistema(usarOscuro)
    }

    BackHandler(enabled = ruta != RutaApuntes.Biblioteca) {
        ruta = when (ruta) {
            RutaApuntes.DiagnosticoLapiz -> RutaApuntes.Transferencia
            RutaApuntes.Transferencia -> RutaApuntes.Biblioteca
            is RutaApuntes.Editor -> RutaApuntes.Biblioteca
            RutaApuntes.Biblioteca -> RutaApuntes.Biblioteca
        }
    }

    TemaPapelCalmo(oscuro = usarOscuro) {
        when (val actual = ruta) {
            RutaApuntes.Biblioteca -> PantallaBiblioteca(
                viewModel = bibliotecaVm,
                onAbrirCuaderno = { id ->
                    docAbiertoId = id
                    ruta = RutaApuntes.Editor(id)
                },
                onAbrirTransferencia = {
                    ruta = RutaApuntes.Transferencia
                },
            )

            is RutaApuntes.Editor -> VistaEditorLienzoReal(
                cuaderno = bibliotecaVm.cuadernoPorId(actual.docId),
                repositorio = bibliotecaVm.repositorio,
                hayMultiplesDocs = bibliotecaVm.ui.value.cuadernos.count { !it.esRemoto } > 1,
                onVolverBiblioteca = {
                    bibliotecaVm.recargar()
                    ruta = RutaApuntes.Biblioteca
                },
                onAbrirTransferencia = { ruta = RutaApuntes.Transferencia },
                onAlternarDocumento = {
                    val locales = bibliotecaVm.ui.value.cuadernos.filter { !it.esRemoto }
                    if (locales.size > 1) {
                        val idx = locales.indexOfFirst { it.id == actual.docId }.coerceAtLeast(0)
                        val siguiente = locales[(idx + 1) % locales.size].id
                        docAbiertoId = siguiente
                        ruta = RutaApuntes.Editor(siguiente)
                    }
                },
            )

            RutaApuntes.Transferencia -> PantallaTransferencia(
                viewModel = transferenciaVm,
                onVolver = { ruta = RutaApuntes.Biblioteca },
                onAbrirDiagnosticoLapiz = { ruta = RutaApuntes.DiagnosticoLapiz },
                onCambiarTema = { nuevoModo -> modoTema = nuevoModo },
                onPegarEnNotaAbierta = { _ ->
                    if (docAbiertoId.isNotBlank()) {
                        ruta = RutaApuntes.Editor(docAbiertoId)
                    } else {
                        ruta = RutaApuntes.Biblioteca
                    }
                },
                onPedirPermisoNotificaciones = onPedirPermisoNotificaciones,
            )

            RutaApuntes.DiagnosticoLapiz -> PantallaDiagnosticoLapiz(
                onVolver = { ruta = RutaApuntes.Transferencia },
                registrarEscuchaTeclas = registrarEscuchaTeclas,
            )
        }
    }
}

/**
 * Contenedor del motor de lienzo real 120 Hz (`F3.2`) cargando el `.xopp` desde disco
 * con sus dimensiones exactas en `pt`, teselas `512×512 px`, índice espacial `32×32 pt`,
 * scroll multipágina y zoom continuo `0.15x`–`10x`, bajo las cápsulas «Apple Glass» con
 * blur real de `26dp` (`Haze`).
 *
 * En `F3.4` las cápsulas superiores/inferiores evolucionan a `PantallaEditor.kt`,
 * `IslaDocumentosApple.kt`, `BarraFlotanteApple.kt` y `HaloPuntaQuieta.kt`.
 */
@Composable
private fun VistaEditorLienzoReal(
    cuaderno: CuadernoUi,
    repositorio: RepositorioApuntes,
    hayMultiplesDocs: Boolean,
    onVolverBiblioteca: () -> Unit,
    onAbrirTransferencia: () -> Unit,
    onAlternarDocumento: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val hazeState = rememberHazeState()
    val interBack = remember { MutableInteractionSource() }
    val interSwap = remember { MutableInteractionSource() }
    val interSync = remember { MutableInteractionSource() }

    var documentoCargado by remember(cuaderno.id) { mutableStateOf<Documento?>(null) }
    var archivoXoppCargado by remember(cuaderno.id) { mutableStateOf<File?>(null) }
    var paginaActual by remember(cuaderno.id) { mutableIntStateOf(cuaderno.paginaActual.coerceAtLeast(1)) }
    var totalPaginas by remember(cuaderno.id) { mutableIntStateOf(cuaderno.paginas.coerceAtLeast(1)) }
    var vistaLienzoRef by remember { mutableStateOf<VistaLienzo?>(null) }
    var ultimoDocCargadoId by remember { mutableStateOf<String?>(null) }

    val margenSuperiorPx = with(density) { WindowInsets.statusBars.getTop(this) + 56.dp.toPx() }
    val margenInferiorPx = with(density) { WindowInsets.navigationBars.getBottom(this) + 18.dp.toPx() }
    val margenHorizontalPx = with(density) { 20.dp.toPx() }

    LaunchedEffect(cuaderno.id) {
        val (doc, xopp) = withContext(Dispatchers.IO) {
            val rutas = repositorio.journal.rutas(cuaderno.id)
            val base = if (rutas.archivoXopp.isFile) {
                try {
                    CodecXopp.leerArchivo(
                        archivo = rutas.archivoXopp,
                        docId = cuaderno.id,
                        tituloPorDefecto = cuaderno.titulo,
                        materiaCorta = cuaderno.materiaCodigo.ifBlank { "General" },
                    )
                } catch (_: Exception) {
                    Documento(
                        docId = cuaderno.id,
                        titulo = cuaderno.titulo,
                        materiaCorta = cuaderno.materiaCodigo.ifBlank { "General" },
                    )
                }
            } else {
                Documento(
                    docId = cuaderno.id,
                    titulo = cuaderno.titulo,
                    materiaCorta = cuaderno.materiaCodigo.ifBlank { "General" },
                )
            }
            val rec = repositorio.journal.recuperar(cuaderno.id, base)
            (rec.documento ?: base) to rutas.archivoXopp
        }
        documentoCargado = doc
        archivoXoppCargado = xopp
        totalPaginas = doc.cantidadPaginas.coerceAtLeast(1)
        paginaActual = cuaderno.paginaActual.coerceIn(1, totalPaginas)
    }

    DisposableEffect(Unit) {
        onDispose {
            vistaLienzoRef?.liberarRecursos()
            vistaLienzoRef = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(c.desk),
    ) {
        // Capa fuente del blur real de 26dp: lienzo real 120 Hz de borde a borde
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
                        lienzo.configuracionTrazo = ConfiguracionTrazoActivo(
                            colorArgb = c.coloresRapidos.first().toArgb(),
                        )
                        lienzo.alCambiarCamara = { pag, total, _ ->
                            paginaActual = pag
                            totalPaginas = total
                        }
                        lienzo.alConsolidarTrazo = { pagIdx, capaIdx, trazo ->
                            val idDoc = lienzo.documentoActual()?.docId
                            if (idDoc != null) {
                                scope.launch(Dispatchers.IO) {
                                    try {
                                        repositorio.journal.registrar(
                                            idDoc,
                                            OperacionJournal.AgregarElemento(
                                                paginaIndice = pagIdx,
                                                capaIndice = capaIdx,
                                                elemento = trazo,
                                            ),
                                        )
                                    } catch (_: Exception) {
                                        // Tolerar fallos de escritura momentáneos sin bloquear el lienzo
                                    }
                                }
                            }
                        }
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
                    val doc = documentoCargado
                    if (doc != null && ultimoDocCargadoId != doc.docId) {
                        ultimoDocCargadoId = doc.docId
                        lienzo.cargarDocumento(
                            documento = doc,
                            archivoXopp = archivoXoppCargado,
                            conservarVista = false,
                            paginaInicialCeroBased = (cuaderno.paginaActual - 1).coerceAtLeast(0),
                        )
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }

        // Contador de página minimalista (esquina inferior izquierda, 11sp muted alpha 0.70)
        TextoCalmo(
            texto = "$paginaActual / $totalPaginas",
            estilo = TipografiaPapelCalmo.subtitulo11(c.muted.copy(alpha = 0.7f)),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(start = 18.dp, bottom = 14.dp),
        )

        // Isla Superior Izquierda Apple Glass (40dp, monocroma 1:1)
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(top = 14.dp, start = 14.dp)
                .height(40.dp)
                .appleGlass(hazeState, CircleShape)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .applePressScale(interBack)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = interBack,
                        indication = null,
                        onClick = onVolverBiblioteca,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                IconoCalmo(IconosPapelCalmo.Back, tint = c.ink, tamano = 16.dp)
            }

            Box(modifier = Modifier.width(1.dp).height(16.dp).background(c.border))

            Row(
                modifier = Modifier
                    .height(32.dp)
                    .clip(CircleShape)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(cuaderno.color))
                TextoCalmo(
                    texto = cuaderno.titulo,
                    estilo = TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.Medium),
                    modifier = Modifier.widthIn(max = 165.dp),
                    maxLines = 1,
                )
                IconoCalmo(IconosPapelCalmo.ChevDown, tint = c.muted, tamano = 14.dp)
            }

            if (hayMultiplesDocs) {
                Box(modifier = Modifier.width(1.dp).height(16.dp).background(c.border))

                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .applePressScale(interSwap)
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = interSwap,
                            indication = null,
                            onClick = onAlternarDocumento,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    IconoCalmo(IconosPapelCalmo.Swap, tint = c.muted, tamano = 14.dp)
                }
            }
        }

        // Cápsula Superior Derecha Apple Glass (40dp silenciosa 1:1)
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 14.dp, end = 14.dp)
                .height(40.dp)
                .appleGlass(hazeState, CircleShape)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Box(modifier = Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                IconoCalmo(IconosPapelCalmo.Undo, tint = c.ink.copy(alpha = 0.4f), tamano = 16.dp)
            }
            Box(modifier = Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                IconoCalmo(IconosPapelCalmo.Redo, tint = c.ink.copy(alpha = 0.4f), tamano = 16.dp)
            }
            Box(modifier = Modifier.width(1.dp).height(16.dp).background(c.border))
            Box(modifier = Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                IconoCalmo(IconosPapelCalmo.Layers, tint = c.ink, tamano = 16.dp)
            }
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .applePressScale(interSync)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = interSync,
                        indication = null,
                        onClick = onAbrirTransferencia,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(c.verdePunto))
            }
        }

        // Micro-píldora inferior Apple Glass (36dp, SIN TEXTO, solo icono + punto de color)
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 14.dp)
                .height(36.dp)
                .appleGlass(hazeState, CircleShape)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IconoCalmo(IconosPapelCalmo.Pen, tint = c.ink, tamano = 16.dp)
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(c.coloresRapidos.first()),
            )
        }
    }
}
