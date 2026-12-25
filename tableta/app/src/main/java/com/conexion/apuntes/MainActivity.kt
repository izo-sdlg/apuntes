package com.conexion.apuntes

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
 */
class MainActivity : ComponentActivity() {

    private var escuchaTeclasDiagnostico: ((KeyEvent) -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        aplicarBarrasSistema(esOscuro = false)
        anotarCaidas()

        setContent {
            AppApuntes(
                onActualizarBarrasSistema = { oscuro -> aplicarBarrasSistema(oscuro) },
                onPedirPermisoNotificaciones = { pedirNotificaciones() },
                registrarEscuchaTeclas = { escucha -> escuchaTeclasDiagnostico = escucha },
            )
        }
    }

    override fun onResume() {
        super.onResume()
        if (Portapapeles.activo(this) && Portapapeles.hosts(this).isNotEmpty()) {
            ServicioPortapapeles.arrancar(this)
        }
        if (Envio.pendientes(this) > 0 && Envio.destinos(this).isNotEmpty()) {
            Thread {
                Envio.enviarPendientes(this)
            }.start()
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        escuchaTeclasDiagnostico?.invoke(event)
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        escuchaTeclasDiagnostico?.invoke(event)
        return super.onKeyUp(keyCode, event)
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
