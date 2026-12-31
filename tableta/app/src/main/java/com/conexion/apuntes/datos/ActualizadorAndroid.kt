package com.conexion.apuntes.datos

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.conexion.apuntes.Drive
import java.io.File
import java.io.IOException

/** Versión instalada de la app Android leída vía API estándar [PackageManager]. */
data class VersionAppAndroid(
    val versionCode: Int,
    val versionName: String,
)

/**
 * Auto-actualizador Android (`F3.A9`) 100% compatible con cualquier tableta Android 7.0+ (API 24+):
 * - Lee `Mi unidad/Apuntes/app/actualizaciones.json` vía la sesión de Google Drive ya activa.
 * - Descarga el `.apk` a `cacheDir/actualizaciones/` con progreso y valida `SHA-256` estrictamente.
 * - Lanza el instalador nativo del sistema vía `FileProvider` + `REQUEST_INSTALL_PACKAGES`.
 */
object ActualizadorAndroid {

    private const val CARPETA_CACHE_ACTUALIZACIONES = "actualizaciones"

    @Suppress("DEPRECATION")
    fun versionInstalada(context: Context): VersionAppAndroid {
        return try {
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0L))
            } else {
                pm.getPackageInfo(context.packageName, 0)
            }
            val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode.toInt()
            } else {
                info.versionCode
            }
            val name = info.versionName?.takeIf { it.isNotBlank() } ?: "1.0.2"
            VersionAppAndroid(code, name)
        } catch (_: Throwable) {
            VersionAppAndroid(2, "1.0.2")
        }
    }

    /** Consulta `Apuntes/app/actualizaciones.json` en Google Drive y devuelve el paquete si hay versión nueva. */
    fun buscarActualizacion(context: Context): PaqueteActualizacion? {
        if (!Drive.tieneAccesoLecturaClases(context)) return null
        val json = try {
            Drive.leerTextoEnSubcarpetaApuntes(
                context,
                ManifiestoActualizaciones.CARPETA_APP,
                ManifiestoActualizaciones.ARCHIVO_MANIFIESTO,
            )
        } catch (_: Throwable) {
            null
        } ?: return null

        val manifiesto = ManifiestoActualizaciones.decodificarJson(json) ?: return null
        val pkg = manifiesto.android ?: return null
        val actual = versionInstalada(context)
        return if (ManifiestoActualizaciones.hayActualizacionDisponible(pkg, actual.versionCode, actual.versionName)) {
            pkg
        } else {
            null
        }
    }

    /** Devuelve el APK ya descargado y verificado en caché si coincide con [paquete], o `null`. */
    fun apkVerificadoEnCache(context: Context, paquete: PaqueteActualizacion): File? {
        if (paquete.archivo.isBlank()) return null
        val archivo = archivoDestinoApk(context, paquete.archivo)
        if (!archivo.isFile || archivo.length() <= 0L) return null
        if (paquete.sha256.isNotBlank() && !ManifiestoActualizaciones.verificarSha256(archivo, paquete.sha256)) {
            archivo.delete()
            return null
        }
        return archivo
    }

    /**
     * Descarga el `.apk` desde `Apuntes/app/` en Google Drive y verifica estrictamente `SHA-256`.
     * Si el APK ya estaba verificado en caché, lo reutiliza sin volver a descargar.
     */
    @Throws(IOException::class)
    fun descargarYVerificarApk(
        context: Context,
        paquete: PaqueteActualizacion,
        onProgreso: (Float, String) -> Unit,
    ): File {
        apkVerificadoEnCache(context, paquete)?.let { yaListo ->
            onProgreso(1f, "Paquete listo para instalar")
            return yaListo
        }

        val dir = File(context.cacheDir, CARPETA_CACHE_ACTUALIZACIONES).apply { mkdirs() }
        // Limpiar APKs antiguos de la caché
        dir.listFiles()?.forEach { viejo ->
            if (viejo.isFile && viejo.name != paquete.archivo) {
                viejo.delete()
            }
        }

        val destino = archivoDestinoApk(context, paquete.archivo)
        onProgreso(0f, "Descargando v${paquete.versionName} desde Drive…")

        val ok = Drive.descargarArchivoEnSubcarpetaApuntes(
            context,
            ManifiestoActualizaciones.CARPETA_APP,
            paquete.archivo,
            destino,
            paquete.bytes,
        ) { descargados, total ->
            val pct = if (total > 0L) {
                (descargados.toFloat() / total.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
            val pctInt = (pct * 100f).toInt()
            val texto = if (total > 0L) {
                "Descargando v${paquete.versionName} ($pctInt %)…"
            } else {
                "Descargando v${paquete.versionName} (${ManifiestoActualizaciones.formatearTamanoMb(descargados)})…"
            }
            onProgreso(pct, texto)
        }

        if (!ok || !destino.isFile || destino.length() <= 0L) {
            destino.delete()
            throw IOException("No se encontró ${paquete.archivo} en Apuntes/app de Drive.")
        }

        if (paquete.sha256.isNotBlank()) {
            onProgreso(1f, "Verificando integridad SHA-256…")
            if (!ManifiestoActualizaciones.verificarSha256(destino, paquete.sha256)) {
                destino.delete()
                throw IOException("La descarga no pasó la verificación SHA-256. Reintenta.")
            }
        }

        return destino
    }

    /** Indica si Android 8+ aún requiere conceder permiso de «Instalar apps desconocidas» para Apuntes. */
    fun necesitaPermisoFuentesDesconocidas(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            !context.packageManager.canRequestPackageInstalls()
        } else {
            false
        }
    }

    /** Abre el ajuste exacto de Android para habilitar la instalación de actualizaciones desde Apuntes. */
    fun crearIntentPermisoFuentesDesconocidas(context: Context): Intent {
        return Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /** Construye el Intent nativo del instalador Android sobre el APK verificado vía [FileProvider]. */
    fun crearIntentInstalarApk(context: Context, archivoApk: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.archivos",
            archivoApk,
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private fun archivoDestinoApk(context: Context, nombreArchivo: String): File {
        val limpio = nombreArchivo.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .ifBlank { "apuntes_update.apk" }
        return File(File(context.cacheDir, CARPETA_CACHE_ACTUALIZACIONES), limpio)
    }
}
