package com.conexion.apuntes

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import com.conexion.apuntes.ui.navegacion.AppApuntes
import java.io.PrintWriter
import java.io.StringWriter

/**
 * Actividad principal de Apuntes («Papel Calmo»).
 *
 * Conserva intactos:
 * - El registro persistente de caídas sin cable (`anotarCaidas()`).
 * - El re-arranque automático de `ServicioPortapapeles` y reintento de cola `Envio` en `onResume()`.
 * - El reenvío de `KeyEvent` a `PantallaDiagnosticoLapiz` para calibrar el Honor Choice Pencil.
 * - Apertura directa de un cuaderno recién importado desde `CompartirActivity`.
 */
class MainActivity : ComponentActivity() {

    private var escuchaTeclasDiagnostico: ((KeyEvent) -> Unit)? = null
    private var escuchaBotonLapizEditor: ((KeyEvent) -> Boolean)? = null
    private val solicitudAbrirDocId = mutableStateOf<String?>(null)
    private val solicitudAbrirDiagnostico = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        aplicarBarrasSistema(esOscuro = false)
        solicitarRefrescoAlto()
        anotarCaidas()
        procesarIntentExterno(intent)
        Thread { com.conexion.apuntes.documento.ExportadorPdf.asegurarPdfBoxInicializado(applicationContext) }.start()

        setContent {
            AppApuntes(
                docIdSolicitudExterna = solicitudAbrirDocId.value,
                onConsumirSolicitudExterna = { solicitudAbrirDocId.value = null },
                abrirDiagnosticoExterno = solicitudAbrirDiagnostico.value,
                onConsumirAbrirDiagnostico = { solicitudAbrirDiagnostico.value = false },
                onActualizarBarrasSistema = { oscuro -> aplicarBarrasSistema(oscuro) },
                onPedirPermisoNotificaciones = { pedirNotificaciones() },
                registrarEscuchaTeclas = { escucha -> escuchaTeclasDiagnostico = escucha },
                registrarEscuchaBotonLapiz = { escucha -> escuchaBotonLapizEditor = escucha },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        procesarIntentExterno(intent)
    }

    private fun procesarIntentExterno(intent: Intent?) {
        val docId = intent?.getStringExtra(EXTRA_ABRIR_DOC_ID)?.takeIf { it.isNotBlank() }
        if (docId != null) {
            solicitudAbrirDocId.value = docId
        }
        if (intent?.getBooleanExtra(EXTRA_ABRIR_DIAGNOSTICO, false) == true) {
            solicitudAbrirDiagnostico.value = true
        }
    }

    companion object {
        const val EXTRA_ABRIR_DOC_ID = "com.conexion.apuntes.EXTRA_ABRIR_DOC_ID"
        const val EXTRA_ABRIR_DIAGNOSTICO = "com.conexion.apuntes.EXTRA_ABRIR_DIAGNOSTICO"
    }

    override fun onResume() {
        super.onResume()
        solicitarRefrescoAlto()
        if (Portapapeles.activo(this) && Portapapeles.hosts(this).isNotEmpty()) {
            ServicioPortapapeles.arrancar(this)
        }
        if (Envio.pendientes(this) > 0 && Envio.destinos(this).isNotEmpty()) {
            Thread {
                Envio.enviarPendientes(this)
            }.start()
        }
    }

    /**
     * Solicita el modo de pantalla de mayor tasa de refresco disponible (120 Hz en Honor Pad 9)
     * conservando exactamente la resolución física activa.
     */
    private fun solicitarRefrescoAlto() {
        try {
            val disp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                display
            } else {
                @Suppress("DEPRECATION")
                windowManager.defaultDisplay
            } ?: return
            val modoActual = disp.mode
            val mejorModo = disp.supportedModes
                .filter {
                    it.physicalWidth == modoActual.physicalWidth &&
                        it.physicalHeight == modoActual.physicalHeight
                }
                .maxByOrNull { it.refreshRate }
                ?: return
            if (mejorModo.refreshRate > 61f) {
                val attrs = window.attributes
                if (attrs.preferredDisplayModeId != mejorModo.modeId || attrs.preferredRefreshRate < mejorModo.refreshRate - 1f) {
                    attrs.preferredDisplayModeId = mejorModo.modeId
                    attrs.preferredRefreshRate = mejorModo.refreshRate
                    window.attributes = attrs
                }
            }
        } catch (_: Throwable) {
            // Respetar el modo del sistema si el dispositivo no expone modos múltiples.
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        escuchaTeclasDiagnostico?.invoke(event)
        if (escuchaBotonLapizEditor?.invoke(event) == true) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun aplicarBarrasSistema(esOscuro: Boolean) {
        val estilo = if (esOscuro) {
            SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        } else {
            SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        }
        enableEdgeToEdge(statusBarStyle = estilo, navigationBarStyle = estilo)
    }

    private fun pedirNotificaciones() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7)
        }
    }

    /**
     * Guarda una copia de la caída antes de que Android termine el proceso para
     * mostrarla dentro de Transferencia en el siguiente inicio.
     */
    private fun anotarCaidas() {
        val anterior = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { hilo, error ->
            try {
                val papel = StringWriter()
                error.printStackTrace(PrintWriter(papel))
                Envio.prefs(this).edit()
                    .putString(ServicioPortapapeles.FALLO, papel.toString())
                    .commit()
            } catch (_: Throwable) {
                // Sin margen para registrar más.
            }
            anterior?.uncaughtException(hilo, error)
        }
    }
}
