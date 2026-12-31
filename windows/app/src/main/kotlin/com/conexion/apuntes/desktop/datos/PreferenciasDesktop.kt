package com.conexion.apuntes.desktop.datos

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Properties

/**
 * Preferencias ligeras locales de Apuntes Windows persistidas en `%LOCALAPPDATA%\Apuntes\preferencias.properties`
 * para recordar tema (*Papel Cálido* / *Noche Mate*), barra fijada (`📌`), umbral «Punta quieta» y últimas carpetas.
 */
data class PreferenciasDesktop(
    val modoNoche: Boolean = false,
    val barraFijada: Boolean = false,
    val umbralPuntaQuietaMs: Long = 460L,
    val recolorearPdfNoche: Boolean = true,
    val ultimaCarpetaXopp: String? = null,
    val ultimaCarpetaImagen: String? = null,
    val ultimaCarpetaPdf: String? = null,
) {
    companion object {
        private const val NOMBRE_ARCHIVO = "preferencias.properties"

        fun cargar(directorioDatos: File): PreferenciasDesktop {
            val archivo = File(directorioDatos, NOMBRE_ARCHIVO)
            if (!archivo.isFile) return PreferenciasDesktop()
            return try {
                val props = Properties()
                FileInputStream(archivo).use { props.load(it) }
                PreferenciasDesktop(
                    modoNoche = props.getProperty("modo_noche", "false").toBoolean(),
                    barraFijada = props.getProperty("barra_fijada", "false").toBoolean(),
                    umbralPuntaQuietaMs = props.getProperty("umbral_punta_quieta_ms", "460")
                        .toLongOrNull()?.coerceIn(250L, 1200L) ?: 460L,
                    recolorearPdfNoche = props.getProperty("recolorear_pdf_noche", "true").toBoolean(),
                    ultimaCarpetaXopp = props.getProperty("ultima_carpeta_xopp")?.takeIf { it.isNotBlank() },
                    ultimaCarpetaImagen = props.getProperty("ultima_carpeta_imagen")?.takeIf { it.isNotBlank() },
                    ultimaCarpetaPdf = props.getProperty("ultima_carpeta_pdf")?.takeIf { it.isNotBlank() },
                )
            } catch (_: Throwable) {
                PreferenciasDesktop()
            }
        }

        fun guardar(directorioDatos: File, prefs: PreferenciasDesktop) {
            try {
                directorioDatos.mkdirs()
                val archivo = File(directorioDatos, NOMBRE_ARCHIVO)
                val tmp = File(directorioDatos, "$NOMBRE_ARCHIVO.tmp")
                val props = Properties().apply {
                    setProperty("modo_noche", prefs.modoNoche.toString())
                    setProperty("barra_fijada", prefs.barraFijada.toString())
                    setProperty("umbral_punta_quieta_ms", prefs.umbralPuntaQuietaMs.toString())
                    setProperty("recolorear_pdf_noche", prefs.recolorearPdfNoche.toString())
                    prefs.ultimaCarpetaXopp?.takeIf { it.isNotBlank() }?.let { setProperty("ultima_carpeta_xopp", it) }
                    prefs.ultimaCarpetaImagen?.takeIf { it.isNotBlank() }?.let { setProperty("ultima_carpeta_imagen", it) }
                    prefs.ultimaCarpetaPdf?.takeIf { it.isNotBlank() }?.let { setProperty("ultima_carpeta_pdf", it) }
                }
                FileOutputStream(tmp).use { props.store(it, "Apuntes Windows - Preferencias") }
                if (archivo.exists()) archivo.delete()
                if (!tmp.renameTo(archivo)) {
                    tmp.copyTo(archivo, overwrite = true)
                    tmp.delete()
                }
            } catch (_: Throwable) {
            }
        }
    }
}
