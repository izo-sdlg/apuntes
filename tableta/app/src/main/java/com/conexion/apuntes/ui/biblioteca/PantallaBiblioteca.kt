package com.conexion.apuntes.ui.biblioteca

import android.content.Intent
import android.graphics.BitmapFactory
import android.webkit.MimeTypeMap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.conexion.apuntes.datos.NotaRemotaPc
import com.conexion.apuntes.documento.EstiloFondoSolido
import com.conexion.apuntes.documento.OrientacionPagina
import com.conexion.apuntes.documento.TamanoHojaPreset
import com.conexion.apuntes.documento.UnidadMedida
import com.conexion.apuntes.ui.tema.ColoresPapelCalmo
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private sealed interface ModalBiblioteca {
    data object NuevoCuaderno : ModalBiblioteca
    data class OpcionesCuaderno(val cuaderno: CuadernoUi) : ModalBiblioteca
    data class AccionesRemoto(val cuaderno: CuadernoUi, val nota: NotaRemotaPc) : ModalBiblioteca
}

/**
 * Pantalla 2 — «Biblioteca Apuntes» (1:1 con diseno/maqueta_papel_calmo.html
 * y diseno/ESPECIFICACION_DISENO.md sección 3).
 *
 * - Horizontal (`>= 640dp`): sidebar fija de `208dp` (`sidebar`, borde `1dp`) + área principal `desk` (3 cols).
 * - Vertical (`< 640dp`): cabecera compacta + fila horizontal de chips de materias + grid de 2 cols.
 * - Conectada a SQLite + FTS5 local (`BaseDatosApuntes`) y explorador remoto de PC (`GET /api/buscar`).
 */
@Composable
fun PantallaBiblioteca(
    viewModel: BibliotecaViewModel,
    onAbrirCuaderno: (String) -> Unit,
    onAbrirTransferencia: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    val contexto = LocalContext.current
    val estado by viewModel.ui.collectAsState()
    val lifecycleOwner = LocalLifecycleOwner.current
    val hazeState = rememberHazeState()

    var modalActivo by remember { mutableStateOf<ModalBiblioteca?>(null) }
    var materiaParaImportPdf by remember { mutableStateOf<MateriaUi?>(null) }
    var tituloParaImportPdf by remember { mutableStateOf<String?>(null) }

    val selectorPdf = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            modalActivo = null
            viewModel.importarPdfDesdeUri(
                uri = uri,
                tituloOpcional = tituloParaImportPdf,
                materia = materiaParaImportPdf,
                onImportado = onAbrirCuaderno,
            )
        }
    }

    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.recargar()
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(c.desk),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(hazeState),
        ) {
            val esHorizontal = maxWidth >= maxHeight && maxWidth >= 640.dp

            if (esHorizontal) {
                Row(modifier = Modifier.fillMaxSize()) {
                    SidebarBiblioteca(
                        estado = estado,
                        onSeleccionarMateria = { viewModel.seleccionarMateria(it) },
                        onAbrirTransferencia = onAbrirTransferencia,
                    )
                    AreaPrincipalBiblioteca(
                        estado = estado,
                        columnas = 3,
                        esHorizontal = true,
                        onBusqueda = { viewModel.actualizarBusqueda(it) },
                        onAbrirCuaderno = { cuaderno ->
                            if (cuaderno.esRemoto && cuaderno.notaRemota != null) {
                                modalActivo = ModalBiblioteca.AccionesRemoto(cuaderno, cuaderno.notaRemota)
                            } else {
                                onAbrirCuaderno(cuaderno.id)
                            }
                        },
                        onOpcionesCuaderno = { cuaderno ->
                            if (!cuaderno.esRemoto) {
                                modalActivo = ModalBiblioteca.OpcionesCuaderno(cuaderno)
                            } else if (cuaderno.notaRemota != null) {
                                modalActivo = ModalBiblioteca.AccionesRemoto(cuaderno, cuaderno.notaRemota)
                            }
                        },
                        onNuevoCuaderno = { modalActivo = ModalBiblioteca.NuevoCuaderno },
                        onCerrarMensaje = { viewModel.limpiarMensaje() },
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    CabeceraCompactaVertical(
                        estado = estado,
                        onSeleccionarMateria = { viewModel.seleccionarMateria(it) },
                        onAbrirTransferencia = onAbrirTransferencia,
                    )
                    AreaPrincipalBiblioteca(
                        estado = estado,
                        columnas = 2,
                        esHorizontal = false,
                        onBusqueda = { viewModel.actualizarBusqueda(it) },
                        onAbrirCuaderno = { cuaderno ->
                            if (cuaderno.esRemoto && cuaderno.notaRemota != null) {
                                modalActivo = ModalBiblioteca.AccionesRemoto(cuaderno, cuaderno.notaRemota)
                            } else {
                                onAbrirCuaderno(cuaderno.id)
                            }
                        },
                        onOpcionesCuaderno = { cuaderno ->
                            if (!cuaderno.esRemoto) {
                                modalActivo = ModalBiblioteca.OpcionesCuaderno(cuaderno)
                            } else if (cuaderno.notaRemota != null) {
                                modalActivo = ModalBiblioteca.AccionesRemoto(cuaderno, cuaderno.notaRemota)
                            }
                        },
                        onNuevoCuaderno = { modalActivo = ModalBiblioteca.NuevoCuaderno },
                        onCerrarMensaje = { viewModel.limpiarMensaje() },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                }
            }
        }

        // Capa de modales Apple Glass (26dp blur real, RoundedCornerShape(20.dp))
        AnimatedVisibility(
            visible = modalActivo != null,
            enter = menuIn(),
            exit = menuOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = if (c.esOscuro) 0.48f else 0.24f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { modalActivo = null },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                when (val m = modalActivo) {
                    ModalBiblioteca.NuevoCuaderno -> ModalNuevoCuaderno(
                        hazeState = hazeState,
                        materias = estado.materias.filter { it.id != "Todas" },
                        materiaInicialId = estado.materiaSeleccionada,
                        onCrear = { titulo, materia, dimensiones, estilo ->
                            modalActivo = null
                            viewModel.crearCuaderno(
                                titulo = titulo,
                                materia = materia,
                                dimensiones = dimensiones,
                                estiloPapel = estilo,
                                onCreado = onAbrirCuaderno,
                            )
                        },
                        onImportarPdf = { titulo, materia ->
                            tituloParaImportPdf = titulo.trim().takeIf { it.isNotEmpty() }
                            materiaParaImportPdf = materia
                            selectorPdf.launch(arrayOf("application/pdf"))
                        },
                        onCerrar = { modalActivo = null },
                    )

                    is ModalBiblioteca.OpcionesCuaderno -> ModalOpcionesCuaderno(
                        hazeState = hazeState,
                        cuaderno = m.cuaderno,
                        materias = estado.materias.filter { it.id != "Todas" },
                        onRenombrar = { nuevoTitulo ->
                            viewModel.renombrarCuaderno(m.cuaderno.id, nuevoTitulo)
                            modalActivo = null
                        },
                        onCambiarMateria = { nuevaMat ->
                            viewModel.cambiarMateriaCuaderno(m.cuaderno.id, nuevaMat)
                            modalActivo = null
                        },
                        onSincronizar = {
                            modalActivo = null
                            viewModel.sincronizarCuaderno(m.cuaderno.id)
                        },
                        onEliminar = {
                            viewModel.eliminarCuaderno(m.cuaderno.id)
                            modalActivo = null
                        },
                        onCerrar = { modalActivo = null },
                    )

                    is ModalBiblioteca.AccionesRemoto -> ModalAccionesRemotoPc(
                        hazeState = hazeState,
                        nota = m.nota,
                        onImportarParaAnotar = {
                            modalActivo = null
                            viewModel.importarNotaRemota(m.nota, onImportado = onAbrirCuaderno)
                        },
                        onDescargarYAbrir = {
                            modalActivo = null
                            viewModel.descargarNotaRemotaParaAbrir(m.nota) { archivo ->
                                abrirArchivoExterno(contexto, archivo)
                            }
                        },
                        onCerrar = { modalActivo = null },
                    )

                    null -> Unit
                }
            }
        }
    }
}

private fun abrirArchivoExterno(contexto: android.content.Context, archivo: File) {
    try {
        val uri = FileProvider.getUriForFile(
            contexto,
            "${contexto.packageName}.archivos",
            archivo,
        )
        val ext = archivo.extension.lowercase(Locale.ROOT)
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: if (ext == "pdf") "application/pdf" else "*/*"
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        contexto.startActivity(Intent.createChooser(intent, archivo.name))
    } catch (_: Exception) {
        // Sin visor externo instalado para ese tipo
    }
}

@Composable
private fun SidebarBiblioteca(
    estado: EstadoBibliotecaUi,
    onSeleccionarMateria: (String) -> Unit,
    onAbrirTransferencia: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    val interaccionSync = remember { MutableInteractionSource() }

    Row(modifier = Modifier.fillMaxHeight()) {
        Column(
            modifier = Modifier
                .width(208.dp)
                .fillMaxHeight()
                .background(c.sidebar)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextoCalmo("Apuntes", TipografiaPapelCalmo.titulo14(c.ink))
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (estado.enLinea) c.verdeOk else c.naranjaCola),
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    TextoCalmo(
                        texto = "MATERIAS",
                        estilo = TipografiaPapelCalmo.etiquetaSeccion10(c.muted),
                        modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 4.dp),
                    )
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(estado.materias, key = { it.id }) { materia ->
                            val activa = estado.materiaSeleccionada == materia.id
                            FilaMateriaSidebar(
                                materia = materia,
                                activa = activa,
                                onClick = { onSeleccionarMateria(materia.id) },
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .applePressScale(interaccionSync)
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.card)
                    .border(1.dp, c.border, RoundedCornerShape(12.dp))
                    .clickable(
                        interactionSource = interaccionSync,
                        indication = null,
                        onClick = onAbrirTransferencia,
                    )
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        IconoCalmo(IconosPapelCalmo.Pc, tint = c.ink, tamano = 15.dp)
                        TextoCalmo(
                            texto = "PC + Drive",
                            estilo = TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.Medium),
                            maxLines = 1,
                        )
                    }
                    TextoCalmo(
                        texto = if (estado.hostPcConectado != null) {
                            "Online"
                        } else if (estado.enLinea) {
                            "Listo"
                        } else {
                            "Local"
                        },
                        estilo = TipografiaPapelCalmo.badge10(
                            if (estado.enLinea) c.verdeOk else c.muted,
                        ),
                    )
                }
                TextoCalmo(
                    texto = when {
                        estado.pendientesCola > 0 -> "${estado.pendientesCola} pendiente(s) en cola"
                        estado.portapapelesActivo -> "Portapapeles activo"
                        else -> "Portapapeles en pausa"
                    },
                    estilo = TipografiaPapelCalmo.subtitulo11(c.muted),
                    maxLines = 1,
                )
            }
        }

        Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(c.border))
    }
}

@Composable
private fun FilaMateriaSidebar(
    materia: MateriaUi,
    activa: Boolean,
    onClick: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (activa) c.accentSoft else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(materia.color),
            )
            TextoCalmo(
                texto = materia.cortoVisible,
                estilo = TipografiaPapelCalmo.cuerpo12(
                    color = if (activa) c.accent else c.ink,
                    peso = if (activa) FontWeight.SemiBold else FontWeight.Normal,
                ),
                maxLines = 1,
            )
        }
        Spacer(Modifier.width(6.dp))
        TextoCalmo(
            texto = materia.conteo.toString(),
            estilo = TipografiaPapelCalmo.subtitulo11(
                color = (if (activa) c.accent else c.ink).copy(alpha = 0.6f),
            ),
        )
    }
}

@Composable
private fun CabeceraCompactaVertical(
    estado: EstadoBibliotecaUi,
    onSeleccionarMateria: (String) -> Unit,
    onAbrirTransferencia: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(c.sidebar)
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextoCalmo("Apuntes", TipografiaPapelCalmo.titulo14(c.ink))
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (estado.enLinea) c.verdeOk else c.naranjaCola),
                )
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.card)
                    .border(1.dp, c.border, RoundedCornerShape(12.dp))
                    .clickable(onClick = onAbrirTransferencia)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                IconoCalmo(IconosPapelCalmo.Pc, tint = c.ink, tamano = 14.dp)
                TextoCalmo(
                    texto = "PC + Drive",
                    estilo = TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.Medium),
                )
                TextoCalmo(
                    texto = if (estado.hostPcConectado != null) "Online" else if (estado.enLinea) "Listo" else "Local",
                    estilo = TipografiaPapelCalmo.badge10(
                        if (estado.enLinea) c.verdeOk else c.muted,
                    ),
                )
            }
        }

        LazyRow(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(estado.materias, key = { it.id }) { materia ->
                val activa = estado.materiaSeleccionada == materia.id
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (activa) c.accentSoft else c.card)
                        .border(
                            1.dp,
                            if (activa) Color.Transparent else c.border,
                            RoundedCornerShape(12.dp),
                        )
                        .clickable { onSeleccionarMateria(materia.id) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(materia.color),
                    )
                    TextoCalmo(
                        texto = materia.cortoVisible,
                        estilo = TipografiaPapelCalmo.cuerpo12(
                            color = if (activa) c.accent else c.ink,
                            peso = if (activa) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        maxLines = 1,
                    )
                }
            }
        }
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(c.border))
    }
}

@Composable
private fun AreaPrincipalBiblioteca(
    estado: EstadoBibliotecaUi,
    columnas: Int,
    esHorizontal: Boolean,
    onBusqueda: (String) -> Unit,
    onAbrirCuaderno: (CuadernoUi) -> Unit,
    onOpcionesCuaderno: (CuadernoUi) -> Unit,
    onNuevoCuaderno: () -> Unit,
    onCerrarMensaje: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = LocalPapelCalmo.current
    val interaccionNuevo = remember { MutableInteractionSource() }

    Column(
        modifier = modifier
            .background(c.desk)
            .then(if (esHorizontal) Modifier.statusBarsPadding() else Modifier)
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                TextoCalmo(
                    texto = if (estado.materiaSeleccionada == "Todas") {
                        "Recientes y Cuadernos"
                    } else {
                        estado.materiaSeleccionada
                    },
                    estilo = TipografiaPapelCalmo.titulo14(c.ink),
                    maxLines = 1,
                )
                TextoCalmo(
                    texto = "Toca para abrir · mantén pulsado para renombrar o mover",
                    estilo = TipografiaPapelCalmo.subtitulo11(c.muted),
                    maxLines = 1,
                )
            }

            Spacer(Modifier.width(12.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.card)
                        .border(1.dp, c.border, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IconoCalmo(IconosPapelCalmo.Search, tint = c.muted, tamano = 15.dp)
                    Box(modifier = Modifier.width(if (esHorizontal) 150.dp else 110.dp)) {
                        if (estado.consultaBusqueda.isEmpty()) {
                            TextoCalmo("Buscar…", TipografiaPapelCalmo.cuerpo12(c.muted))
                        }
                        BasicTextField(
                            value = estado.consultaBusqueda,
                            onValueChange = onBusqueda,
                            singleLine = true,
                            textStyle = TipografiaPapelCalmo.cuerpo12(c.ink),
                            cursorBrush = SolidColor(c.accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (estado.consultaBusqueda.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .clickable { onBusqueda("") },
                            contentAlignment = Alignment.Center,
                        ) {
                            IconoCalmo(IconosPapelCalmo.Close, tint = c.muted, tamano = 11.dp)
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .applePressScale(interaccionNuevo)
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.accent)
                        .clickable(
                            interactionSource = interaccionNuevo,
                            indication = null,
                            onClick = onNuevoCuaderno,
                        )
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    IconoCalmo(IconosPapelCalmo.Plus, tint = Color.White, tamano = 14.dp)
                    TextoCalmo(
                        texto = "Nuevo",
                        estilo = TipografiaPapelCalmo.cuerpo12(Color.White, FontWeight.Medium),
                    )
                }
            }
        }

        val mensaje = estado.mensajeEstado
        if (!mensaje.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, bottom = 12.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.card)
                    .border(1.dp, c.border, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextoCalmo(
                    texto = mensaje,
                    estilo = TipografiaPapelCalmo.cuerpo12(c.ink),
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                )
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onCerrarMensaje),
                    contentAlignment = Alignment.Center,
                ) {
                    IconoCalmo(IconosPapelCalmo.Close, tint = c.muted, tamano = 11.dp)
                }
            }
        }

        if (estado.cuadernos.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    TextoCalmo(
                        texto = if (estado.consultaBusqueda.isNotBlank()) {
                            "Sin apuntes para «${estado.consultaBusqueda.trim()}»."
                        } else {
                            "Todavía no hay cuadernos aquí."
                        },
                        estilo = TipografiaPapelCalmo.cuerpo12(c.muted),
                    )
                    if (estado.consultaBusqueda.isBlank()) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(c.accentSoft)
                                .clickable(onClick = onNuevoCuaderno)
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            IconoCalmo(IconosPapelCalmo.Plus, tint = c.accent, tamano = 14.dp)
                            TextoCalmo(
                                texto = "Crear primer cuaderno",
                                estilo = TipografiaPapelCalmo.cuerpo12(c.accent, FontWeight.Medium),
                            )
                        }
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(columnas),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(estado.cuadernos, key = { it.id }) { cuaderno ->
                    TarjetaCuaderno(
                        cuaderno = cuaderno,
                        onClick = { onAbrirCuaderno(cuaderno) },
                        onLongClick = { onOpcionesCuaderno(cuaderno) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TarjetaCuaderno(
    cuaderno: CuadernoUi,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    val interaccion = remember { MutableInteractionSource() }

    var previewBitmap by remember(cuaderno.rutaPreview, cuaderno.modificadoMs) {
        mutableStateOf<ImageBitmap?>(null)
    }
    LaunchedEffect(cuaderno.rutaPreview, cuaderno.modificadoMs) {
        previewBitmap = if (cuaderno.rutaPreview.isNotBlank()) {
            withContext(Dispatchers.IO) {
                try {
                    val f = File(cuaderno.rutaPreview)
                    if (f.isFile) BitmapFactory.decodeFile(f.absolutePath)?.asImageBitmap() else null
                } catch (_: Exception) {
                    null
                }
            }
        } else {
            null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .applePressScale(interaccion)
            .clip(RoundedCornerShape(16.dp))
            .background(c.card)
            .border(1.dp, c.border, RoundedCornerShape(16.dp))
            .combinedClickable(
                interactionSource = interaccion,
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick,
            ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 2f),
        ) {
            val bmp = previewBitmap
            if (bmp != null) {
                Image(
                    bitmap = bmp,
                    contentDescription = cuaderno.titulo,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().background(c.paper),
                )
            } else {
                MiniaturaVectorial(
                    tipo = cuaderno.miniatura,
                    colores = c,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(top = 8.dp, start = 8.dp)
                    .clip(CircleShape)
                    .background(c.card)
                    .border(1.dp, c.border, CircleShape)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                TextoCalmo(
                    texto = cuaderno.formato,
                    estilo = TipografiaPapelCalmo.badge10(c.ink),
                    maxLines = 1,
                )
            }
        }

        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(c.border))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                TextoCalmo(
                    texto = cuaderno.titulo,
                    estilo = TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.SemiBold),
                    maxLines = 1,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(cuaderno.color),
                    )
                    val sufijoPag = if (cuaderno.esRemoto && cuaderno.notaRemota != null) {
                        "${cuaderno.notaRemota.kb} KB"
                    } else {
                        "${cuaderno.paginas} p."
                    }
                    TextoCalmo(
                        texto = "${cuaderno.materiaCortaVisible} · $sufijoPag",
                        estilo = TipografiaPapelCalmo.subtitulo11(c.muted),
                        maxLines = 1,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BadgeEstadoCuaderno(
                    texto = cuaderno.estadoTexto,
                    tipo = cuaderno.estadoTipo,
                )
                TextoCalmo(
                    texto = cuaderno.actualizado,
                    estilo = TipografiaPapelCalmo.badge10(c.muted, FontWeight.Normal),
                    maxLines = 1,
                )
            }
        }
    }
}

// =============================================================================
// MODALES PAPEL CALMO (Apple Glass 26dp blur · RoundedCornerShape(20.dp))
// =============================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModalNuevoCuaderno(
    hazeState: HazeState,
    materias: List<MateriaUi>,
    materiaInicialId: String,
    onCrear: (String, MateriaUi?, com.conexion.apuntes.documento.DimensionesPagina, EstiloFondoSolido) -> Unit,
    onImportarPdf: (String, MateriaUi?) -> Unit,
    onCerrar: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    var titulo by remember { mutableStateOf("") }
    var materiaSel by remember(materias, materiaInicialId) {
        mutableStateOf(
            materias.firstOrNull { it.id == materiaInicialId } ?: materias.firstOrNull()
        )
    }
    var presetSel by remember { mutableStateOf<TamanoHojaPreset?>(TamanoHojaPreset.A4) }
    var orientacion by remember { mutableStateOf(OrientacionPagina.VERTICAL) }
    var anchoCustom by remember { mutableStateOf("210") }
    var altoCustom by remember { mutableStateOf("297") }
    var unidadCustom by remember { mutableStateOf(UnidadMedida.MM) }
    var estiloPapel by remember { mutableStateOf(EstiloFondoSolido.GRAPH) }
    var errorDim by remember { mutableStateOf<String?>(null) }

    val plantillas = remember {
        listOf(
            EstiloFondoSolido.GRAPH,
            EstiloFondoSolido.LINED,
            EstiloFondoSolido.RULED,
            EstiloFondoSolido.DOTTED,
            EstiloFondoSolido.PLAIN,
            EstiloFondoSolido.ISODOTTED,
            EstiloFondoSolido.ISOGRAPH,
            EstiloFondoSolido.STAVES,
        )
    }

    Column(
        modifier = Modifier
            .padding(20.dp)
            .widthIn(max = 520.dp)
            .fillMaxWidth()
            .appleGlass(hazeState, RoundedCornerShape(20.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .verticalScroll(rememberScrollState())
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextoCalmo("Nuevo cuaderno", TipografiaPapelCalmo.titulo14(c.ink))
            Box(
                modifier = Modifier.size(28.dp).clip(CircleShape).clickable(onClick = onCerrar),
                contentAlignment = Alignment.Center,
            ) {
                IconoCalmo(IconosPapelCalmo.Close, tint = c.muted, tamano = 13.dp)
            }
        }

        // Título
        CampoBibliotecaCalmo(
            etiqueta = "Título",
            valor = titulo,
            placeholder = "Ej. Integrales impropias",
            onCambio = { titulo = it },
        )

        // Materia
        if (materias.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TextoCalmo("MATERIA", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    materias.forEach { mat ->
                        val act = materiaSel?.id == mat.id
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (act) c.accentSoft else c.paperAlt)
                                .border(
                                    1.dp,
                                    if (act) c.accent.copy(alpha = 0.45f) else c.border,
                                    RoundedCornerShape(10.dp),
                                )
                                .clickable { materiaSel = mat }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(mat.color))
                            TextoCalmo(
                                texto = mat.cortoVisible,
                                estilo = TipografiaPapelCalmo.subtitulo11(
                                    color = if (act) c.accent else c.ink,
                                    peso = if (act) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                            )
                        }
                    }
                }
            }
        }

        // Tamaño de hoja (A1..A5, Carta, Legal, Personalizado) + Orientación
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextoCalmo("TAMAÑO DE HOJA", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(c.rowHover)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    OrientacionPagina.entries.forEach { ori ->
                        val act = orientacion == ori
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .background(if (act) c.card else Color.Transparent)
                                .clickable { orientacion = ori }
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            TextoCalmo(
                                texto = ori.etiqueta,
                                estilo = TipografiaPapelCalmo.badge10(
                                    color = if (act) c.ink else c.muted,
                                    peso = if (act) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                            )
                        }
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                TamanoHojaPreset.entries.forEach { preset ->
                    val act = presetSel == preset
                    ChipOpcionCalmo(
                        texto = preset.etiquetaCorta,
                        activo = act,
                        onClick = {
                            presetSel = preset
                            errorDim = null
                        },
                    )
                }
                ChipOpcionCalmo(
                    texto = "Personalizado",
                    activo = presetSel == null,
                    onClick = {
                        presetSel = null
                        errorDim = null
                    },
                )
            }

            if (presetSel == null) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    CampoBibliotecaCalmo(
                        etiqueta = "Ancho (${unidadCustom.etiqueta})",
                        valor = anchoCustom,
                        placeholder = "210",
                        numerico = true,
                        onCambio = {
                            anchoCustom = it
                            errorDim = null
                        },
                        modifier = Modifier.weight(1f),
                    )
                    CampoBibliotecaCalmo(
                        etiqueta = "Alto (${unidadCustom.etiqueta})",
                        valor = altoCustom,
                        placeholder = "297",
                        numerico = true,
                        onCambio = {
                            altoCustom = it
                            errorDim = null
                        },
                        modifier = Modifier.weight(1f),
                    )
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(c.rowHover)
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        UnidadMedida.entries.forEach { u ->
                            val act = unidadCustom == u
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(if (act) c.card else Color.Transparent)
                                    .clickable {
                                        unidadCustom = u
                                        errorDim = null
                                    }
                                    .padding(horizontal = 8.dp, vertical = 7.dp),
                            ) {
                                TextoCalmo(
                                    texto = u.etiqueta,
                                    estilo = TipografiaPapelCalmo.badge10(
                                        color = if (act) c.ink else c.muted,
                                        peso = if (act) FontWeight.SemiBold else FontWeight.Normal,
                                    ),
                                )
                            }
                        }
                    }
                }
            }
            if (!errorDim.isNullOrBlank()) {
                TextoCalmo(errorDim!!, TipografiaPapelCalmo.subtitulo11(c.peligro))
            }
        }

        // Plantilla inicial
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            TextoCalmo("PLANTILLA INICIAL", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                plantillas.forEach { est ->
                    ChipOpcionCalmo(
                        texto = est.nombreUi,
                        activo = estiloPapel == est,
                        onClick = { estiloPapel = est },
                    )
                }
            }
        }

        // Botones de acción
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BotonModalCalmo(
                texto = "Importar PDF",
                fondo = c.paperAlt,
                textoColor = c.ink,
                onClick = { onImportarPdf(titulo, materiaSel) },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BotonModalCalmo(
                    texto = "Cancelar",
                    fondo = c.rowHover,
                    textoColor = c.muted,
                    onClick = onCerrar,
                )
                BotonModalCalmo(
                    texto = "Crear cuaderno",
                    fondo = c.accent,
                    textoColor = Color.White,
                    peso = FontWeight.Medium,
                    onClick = {
                        val dim = if (presetSel != null) {
                            presetSel!!.dimensiones(orientacion)
                        } else {
                            val w = anchoCustom.replace(',', '.').toFloatOrNull()
                            val h = altoCustom.replace(',', '.').toFloatOrNull()
                            if (w == null || h == null || w <= 0f || h <= 0f) {
                                errorDim = "Introduce ancho y alto válidos mayores que 0"
                                return@BotonModalCalmo
                            }
                            try {
                                TamanoHojaPreset.personalizado(w, h, unidadCustom, orientacion)
                            } catch (e: IllegalArgumentException) {
                                errorDim = e.message ?: "Tamaño fuera de rango"
                                return@BotonModalCalmo
                            }
                        }
                        onCrear(titulo, materiaSel, dim, estiloPapel)
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModalOpcionesCuaderno(
    hazeState: HazeState,
    cuaderno: CuadernoUi,
    materias: List<MateriaUi>,
    onRenombrar: (String) -> Unit,
    onCambiarMateria: (MateriaUi) -> Unit,
    onSincronizar: () -> Unit,
    onEliminar: () -> Unit,
    onCerrar: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    var tituloEditado by remember(cuaderno.id) { mutableStateOf(cuaderno.titulo) }
    var confirmarBorrado by remember(cuaderno.id) { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .padding(24.dp)
            .widthIn(max = 440.dp)
            .fillMaxWidth()
            .appleGlass(hazeState, RoundedCornerShape(20.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextoCalmo("Opciones del cuaderno", TipografiaPapelCalmo.titulo14(c.ink))
            Box(
                modifier = Modifier.size(28.dp).clip(CircleShape).clickable(onClick = onCerrar),
                contentAlignment = Alignment.Center,
            ) {
                IconoCalmo(IconosPapelCalmo.Close, tint = c.muted, tamano = 13.dp)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            CampoBibliotecaCalmo(
                etiqueta = "Renombrar",
                valor = tituloEditado,
                placeholder = "Título del cuaderno",
                onCambio = { tituloEditado = it },
                modifier = Modifier.weight(1f),
            )
            BotonModalCalmo(
                texto = "Guardar",
                fondo = c.accentSoft,
                textoColor = c.accent,
                peso = FontWeight.Medium,
                onClick = { onRenombrar(tituloEditado) },
            )
        }

        if (materias.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TextoCalmo("MOVER A MATERIA", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    materias.forEach { mat ->
                        val act = cuaderno.materiaNombre.equals(mat.nombreCompleto, ignoreCase = true) ||
                            cuaderno.materiaCodigo.equals(mat.codigoCorto, ignoreCase = true)
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (act) c.accentSoft else c.paperAlt)
                                .border(
                                    1.dp,
                                    if (act) c.accent.copy(alpha = 0.45f) else c.border,
                                    RoundedCornerShape(10.dp),
                                )
                                .clickable { onCambiarMateria(mat) }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(mat.color))
                            TextoCalmo(
                                texto = mat.cortoVisible,
                                estilo = TipografiaPapelCalmo.subtitulo11(
                                    color = if (act) c.accent else c.ink,
                                    peso = if (act) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                            )
                        }
                    }
                }
            }
        }

        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(c.border))

        BotonModalCalmo(
            texto = "Sincronizar ahora (.xopp + PDF)",
            fondo = c.accent,
            textoColor = Color.White,
            peso = FontWeight.Medium,
            onClick = onSincronizar,
            modifier = Modifier.fillMaxWidth(),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!confirmarBorrado) {
                BotonModalCalmo(
                    texto = "Eliminar cuaderno",
                    fondo = c.peligroSuave,
                    textoColor = c.peligro,
                    peso = FontWeight.Medium,
                    onClick = { confirmarBorrado = true },
                )
            } else {
                BotonModalCalmo(
                    texto = "Confirmar eliminación",
                    fondo = c.peligro,
                    textoColor = Color.White,
                    peso = FontWeight.Medium,
                    onClick = onEliminar,
                )
            }
            BotonModalCalmo(
                texto = "Cerrar",
                fondo = c.rowHover,
                textoColor = c.ink,
                onClick = onCerrar,
            )
        }
    }
}

@Composable
private fun ModalAccionesRemotoPc(
    hazeState: HazeState,
    nota: NotaRemotaPc,
    onImportarParaAnotar: () -> Unit,
    onDescargarYAbrir: () -> Unit,
    onCerrar: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    Column(
        modifier = Modifier
            .padding(24.dp)
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .appleGlass(hazeState, RoundedCornerShape(20.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextoCalmo("Apunte en PC (Wi-Fi)", TipografiaPapelCalmo.titulo14(c.ink))
            Box(
                modifier = Modifier.size(28.dp).clip(CircleShape).clickable(onClick = onCerrar),
                contentAlignment = Alignment.Center,
            ) {
                IconoCalmo(IconosPapelCalmo.Close, tint = c.muted, tamano = 13.dp)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(c.paperAlt)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            TextoCalmo(nota.titulo, TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.SemiBold), maxLines = 2)
            TextoCalmo(
                texto = "${nota.materia} · ${nota.tipo.uppercase(Locale.ROOT)} · ${nota.kb} KB · ${nota.fecha.take(10)}",
                estilo = TipografiaPapelCalmo.subtitulo11(c.muted),
            )
            TextoCalmo(
                texto = "Servidor: ${nota.hostPc}",
                estilo = TipografiaPapelCalmo.badge10(c.muted, FontWeight.Normal),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BotonModalCalmo(
                texto = "Descargar y abrir",
                fondo = c.paperAlt,
                textoColor = c.ink,
                onClick = onDescargarYAbrir,
                modifier = Modifier.weight(1f),
            )
            BotonModalCalmo(
                texto = "Importar para anotar",
                fondo = c.accent,
                textoColor = Color.White,
                peso = FontWeight.Medium,
                onClick = onImportarParaAnotar,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ChipOpcionCalmo(
    texto: String,
    activo: Boolean,
    onClick: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (activo) c.accentSoft else c.paperAlt)
            .border(
                1.dp,
                if (activo) c.accent.copy(alpha = 0.45f) else c.border,
                RoundedCornerShape(10.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        TextoCalmo(
            texto = texto,
            estilo = TipografiaPapelCalmo.subtitulo11(
                color = if (activo) c.accent else c.ink,
                peso = if (activo) FontWeight.SemiBold else FontWeight.Normal,
            ),
        )
    }
}

@Composable
private fun CampoBibliotecaCalmo(
    etiqueta: String,
    valor: String,
    placeholder: String,
    onCambio: (String) -> Unit,
    numerico: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val c = LocalPapelCalmo.current
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        TextoCalmo(etiqueta, TipografiaPapelCalmo.subtitulo11(c.muted, FontWeight.Medium))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(c.paperAlt)
                .border(1.dp, c.border, RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 9.dp),
        ) {
            if (valor.isEmpty()) {
                TextoCalmo(placeholder, TipografiaPapelCalmo.cuerpo12(c.muted))
            }
            BasicTextField(
                value = valor,
                onValueChange = onCambio,
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (numerico) KeyboardType.Decimal else KeyboardType.Text,
                ),
                textStyle = TipografiaPapelCalmo.cuerpo12(c.ink),
                cursorBrush = SolidColor(c.accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun BotonModalCalmo(
    texto: String,
    fondo: Color,
    textoColor: Color,
    peso: FontWeight = FontWeight.Normal,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val inter = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .applePressScale(inter)
            .clip(RoundedCornerShape(12.dp))
            .background(fondo)
            .clickable(interactionSource = inter, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        TextoCalmo(texto, TipografiaPapelCalmo.cuerpo12(textoColor, peso), maxLines = 1)
    }
}

@Composable
private fun BadgeEstadoCuaderno(
    texto: String,
    tipo: TipoEstadoCuaderno,
) {
    val c = LocalPapelCalmo.current
    val (prefijo, bg, fg) = when (tipo) {
        TipoEstadoCuaderno.OK -> Triple("✓", c.verdeFondo, c.verdeOk)
        TipoEstadoCuaderno.QUEUE -> Triple("↻", c.naranjaFondo, c.naranjaCola)
        TipoEstadoCuaderno.PC -> Triple("↓", c.accentSoft, c.accent)
        TipoEstadoCuaderno.REMOTE -> Triple("☁", c.paperAlt, c.muted)
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        TextoCalmo(
            texto = "$prefijo $texto",
            estilo = TipografiaPapelCalmo.badge10(fg),
            maxLines = 1,
        )
    }
}

/**
 * Miniatura vectorial fiel 1:1 a `renderThumbSvg` de diseno/maqueta_papel_calmo.html
 * (viewBox 180×120 escalado exactamente al contenedor 3:2) usada como respaldo.
 */
@Composable
private fun MiniaturaVectorial(
    tipo: TipoMiniatura,
    colores: ColoresPapelCalmo,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val sx = size.width / 180f
        val sy = size.height / 120f
        fun px(x: Float, y: Float) = Offset(x * sx, y * sy)

        drawRect(color = colores.paper)

        when (tipo) {
            TipoMiniatura.PDF -> {
                drawRoundRect(
                    color = colores.ink.copy(alpha = 0.7f),
                    topLeft = px(14f, 14f),
                    size = Size(110f * sx, 7f * sy),
                    cornerRadius = CornerRadius(3f * sx, 3f * sy),
                )
                drawRoundRect(
                    color = colores.muted.copy(alpha = 0.5f),
                    topLeft = px(14f, 27f),
                    size = Size(80f * sx, 4f * sy),
                    cornerRadius = CornerRadius(2f * sx, 2f * sy),
                )
                drawRoundRect(
                    color = Color(0xFFF6D365).copy(alpha = 0.45f),
                    topLeft = px(14f, 42f),
                    size = Size(152f * sx, 10f * sy),
                    cornerRadius = CornerRadius(2f * sx, 2f * sy),
                )
                drawRoundRect(
                    color = colores.ink.copy(alpha = 0.65f),
                    topLeft = px(14f, 45f),
                    size = Size(140f * sx, 4f * sy),
                    cornerRadius = CornerRadius(2f * sx, 2f * sy),
                )
                drawRoundRect(
                    color = colores.paperAlt,
                    topLeft = px(14f, 60f),
                    size = Size(95f * sx, 36f * sy),
                    cornerRadius = CornerRadius(4f * sx, 4f * sy),
                )
                drawRoundRect(
                    color = colores.grid,
                    topLeft = px(14f, 60f),
                    size = Size(95f * sx, 36f * sy),
                    cornerRadius = CornerRadius(4f * sx, 4f * sy),
                    style = Stroke(width = 1f * sx),
                )
                val curva = Path().apply {
                    moveTo(116f * sx, 70f * sy)
                    quadraticTo(138f * sx, 72f * sy, 122f * sx, 86f * sy)
                }
                drawPath(
                    path = curva,
                    color = Color(0xFFC93B3B),
                    style = Stroke(width = 2f * sx, cap = StrokeCap.Round),
                )
                drawRoundRect(
                    color = Color(0xFFC93B3B).copy(alpha = 0.8f),
                    topLeft = px(128f, 84f),
                    size = Size(38f * sx, 4f * sy),
                    cornerRadius = CornerRadius(2f * sx, 2f * sy),
                )
            }

            TipoMiniatura.GRAPH -> {
                drawLine(colores.ink, px(61f, 42f), px(109f, 37f), strokeWidth = 1.6f * sx)
                drawLine(colores.ink, px(58f, 51f), px(88f, 79f), strokeWidth = 1.6f * sx)
                drawLine(
                    color = colores.ink,
                    start = px(113f, 44f),
                    end = px(99f, 78f),
                    strokeWidth = 1.6f * sx,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f * sx, 3f * sx)),
                )
                listOf(px(52f, 44f), px(118f, 36f), px(94f, 86f)).forEach { centro ->
                    drawCircle(
                        color = colores.accent,
                        radius = 9f * sx,
                        center = centro,
                        style = Stroke(width = 2f * sx),
                    )
                }
            }

            TipoMiniatura.CALC -> {
                for (i in 1..5) {
                    val y = 20f * i * sy
                    drawLine(colores.grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 0.8f * sx)
                }
                for (i in 1..7) {
                    val x = 22f * i * sx
                    drawLine(colores.grid, Offset(x, 0f), Offset(x, size.height), strokeWidth = 0.8f * sx)
                }
                drawRoundRect(
                    color = Color(0xFFF6D365).copy(alpha = 0.45f),
                    topLeft = px(14f, 14f),
                    size = Size(76f * sx, 8f * sy),
                    cornerRadius = CornerRadius(3f * sx, 3f * sy),
                )
                val trazo1 = Path().apply {
                    moveTo(16f * sx, 46f * sy)
                    quadraticTo(42f * sx, 38f * sy, 72f * sx, 48f * sy)
                    quadraticTo(102f * sx, 58f * sy, 122f * sx, 44f * sy)
                }
                drawPath(
                    path = trazo1,
                    color = colores.ink,
                    style = Stroke(width = 1.8f * sx, cap = StrokeCap.Round),
                )
                val trazo2 = Path().apply {
                    moveTo(16f * sx, 66f * sy)
                    quadraticTo(50f * sx, 60f * sy, 88f * sx, 68f * sy)
                }
                drawPath(
                    path = trazo2,
                    color = colores.accent,
                    style = Stroke(width = 1.6f * sx, cap = StrokeCap.Round),
                )
                drawRoundRect(
                    color = colores.accentSoft,
                    topLeft = px(108f, 64f),
                    size = Size(56f * sx, 38f * sy),
                    cornerRadius = CornerRadius(4f * sx, 4f * sy),
                )
                drawRoundRect(
                    color = colores.accent,
                    topLeft = px(108f, 64f),
                    size = Size(56f * sx, 38f * sy),
                    cornerRadius = CornerRadius(4f * sx, 4f * sy),
                    style = Stroke(width = 1.2f * sx),
                )
                val curvaCaja = Path().apply {
                    moveTo(116f * sx, 94f * sy)
                    quadraticTo(130f * sx, 68f * sy, 156f * sx, 90f * sy)
                }
                drawPath(
                    path = curvaCaja,
                    color = colores.accent,
                    style = Stroke(width = 1.6f * sx, cap = StrokeCap.Round),
                )
            }
        }
    }
}
