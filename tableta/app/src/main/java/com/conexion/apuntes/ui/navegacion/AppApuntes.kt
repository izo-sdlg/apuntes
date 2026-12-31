package com.conexion.apuntes.ui.navegacion

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import com.conexion.apuntes.Envio
import com.conexion.apuntes.ui.biblioteca.BibliotecaViewModel
import com.conexion.apuntes.ui.biblioteca.PantallaBiblioteca
import com.conexion.apuntes.ui.diagnostico.PantallaDiagnosticoLapiz
import com.conexion.apuntes.ui.editor.EditorViewModel
import com.conexion.apuntes.ui.editor.PantallaEditor
import com.conexion.apuntes.ui.sync.PantallaTransferencia
import com.conexion.apuntes.ui.sync.TransferenciaViewModel
import com.conexion.apuntes.ui.tema.ModoTema
import com.conexion.apuntes.ui.tema.TemaPapelCalmo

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
    abrirDiagnosticoExterno: Boolean = false,
    onConsumirAbrirDiagnostico: () -> Unit = {},
    onActualizarBarrasSistema: (esOscuro: Boolean) -> Unit,
    onPedirPermisoNotificaciones: () -> Unit,
    registrarEscuchaTeclas: (((KeyEvent) -> Unit)?) -> Unit,
    registrarEscuchaBotonLapiz: (((KeyEvent) -> Boolean)?) -> Unit = {},
) {
    val contexto = LocalContext.current
    val bibliotecaVm: BibliotecaViewModel = viewModel()
    val editorVm: EditorViewModel = viewModel()
    val transferenciaVm: TransferenciaViewModel = viewModel()

    androidx.compose.runtime.DisposableEffect(bibliotecaVm, editorVm) {
        bibliotecaVm.onCuadernosEliminados = { ids ->
            editorVm.cerrarPestanasSiExisten(ids)
        }
        onDispose {
            bibliotecaVm.onCuadernosEliminados = null
        }
    }

    var ruta by remember { mutableStateOf<RutaApuntes>(RutaApuntes.Biblioteca) }
    var origenTransferencia by remember { mutableStateOf<RutaApuntes>(RutaApuntes.Biblioteca) }
    var docAbiertoId by remember { mutableStateOf("") }

    LaunchedEffect(docIdSolicitudExterna) {
        if (!docIdSolicitudExterna.isNullOrBlank()) {
            bibliotecaVm.recargar()
            docAbiertoId = docIdSolicitudExterna
            ruta = RutaApuntes.Editor(docIdSolicitudExterna)
            onConsumirSolicitudExterna()
        }
    }

    LaunchedEffect(abrirDiagnosticoExterno) {
        if (abrirDiagnosticoExterno) {
            ruta = RutaApuntes.DiagnosticoLapiz
            onConsumirAbrirDiagnostico()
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
            RutaApuntes.Transferencia -> {
                editorVm.refrescarPreferenciasYSync()
                bibliotecaVm.recargar()
                origenTransferencia
            }
            is RutaApuntes.Editor -> {
                editorVm.alPausarEditor(
                    onCompilado = { bibliotecaVm.recargar() },
                )
                bibliotecaVm.recargar()
                RutaApuntes.Biblioteca
            }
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
                    origenTransferencia = RutaApuntes.Biblioteca
                    transferenciaVm.refrescar()
                    ruta = RutaApuntes.Transferencia
                },
            )

            is RutaApuntes.Editor -> PantallaEditor(
                docIdInicial = actual.docId,
                viewModel = editorVm,
                onVolverBiblioteca = {
                    editorVm.alPausarEditor(
                        onCompilado = { bibliotecaVm.recargar() },
                    )
                    bibliotecaVm.recargar()
                    ruta = RutaApuntes.Biblioteca
                },
                onAbrirTransferencia = {
                    editorVm.alPausarEditor(
                        onCompilado = { transferenciaVm.refrescar() },
                    )
                    origenTransferencia = RutaApuntes.Editor(actual.docId)
                    transferenciaVm.refrescar()
                    ruta = RutaApuntes.Transferencia
                },
                onDocumentoRenombrado = { bibliotecaVm.recargar() },
                registrarEscuchaBotonLapiz = registrarEscuchaBotonLapiz,
            )

            RutaApuntes.Transferencia -> PantallaTransferencia(
                viewModel = transferenciaVm,
                onVolver = {
                    editorVm.refrescarPreferenciasYSync()
                    bibliotecaVm.recargar()
                    ruta = origenTransferencia
                },
                onAbrirDiagnosticoLapiz = { ruta = RutaApuntes.DiagnosticoLapiz },
                onCambiarTema = { nuevoModo -> modoTema = nuevoModo },
                onPegarEnNotaAbierta = { _ ->
                    editorVm.refrescarPreferenciasYSync()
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
