package com.conexion.apuntes.motor

import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.ElementoPagina
import java.io.File
import java.util.Locale

/**
 * Datos puros JVM de un marcador/ficha de audio sobre la hoja (compartido 1:1 entre
 * Android y Windows para renderizar y reproducir clips `.m4a` compatibles con Xournal++ 1.3.8).
 */
data class MarcadorAudioDocumento(
    val paginaIndice: Int,
    val capaIndice: Int,
    val elementoId: Long,
    val xPt: Float,
    val yPt: Float,
    val archivo: String,
    val tsMs: Long = 0L,
)

/**
 * Utilidades puras JVM para archivos de audio sincronizado (`fn` / `ts` en `<stroke>` de `.xopp` v4).
 */
object UtilAudioXopp {

    private val EXTENSIONES_AUDIO = setOf("m4a", "mp3", "wav", "aac", "ogg", "opus")

    fun esArchivoAudioSoportado(nombre: String): Boolean {
        val ext = nombre.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext in EXTENSIONES_AUDIO
    }

    /**
     * Identifica un trazo ancla de ficha de audio creado por Apuntes (transparente y sin impacto visual
     * en PDF/Xournal++, pero con atributos oficiales `fn` y `ts` de Xournal++ 1.3.8).
     */
    fun esTrazoAnclaAudio(trazo: ElementoPagina.Trazo): Boolean =
        !trazo.audioFn.isNullOrBlank() &&
            trazo.colorArgb == 0x00000000 &&
            trazo.anchoBase <= 0.25f

    /**
     * Extrae todos los marcadores de audio visibles en [documento]:
     * 1. Todos los trazos ancla explícitos colocados sobre la hoja.
     * 2. Como respaldo para grabaciones creadas directamente en Xournal++ 1.3.8 (donde los trazos
     *    normales llevan `fn`/`ts` sin ancla explícita), genera un marcador en el primer trazo de
     *    cada archivo de audio aún no cubierto por un ancla.
     */
    fun extraerMarcadoresDeDocumento(documento: Documento): List<MarcadorAudioDocumento> {
        val anclas = ArrayList<MarcadorAudioDocumento>()
        val archivosConAncla = HashSet<String>()
        val respaldoPorArchivo = LinkedHashMap<String, MarcadorAudioDocumento>()

        for (pIdx in documento.paginas.indices) {
            val pagina = documento.paginas[pIdx]
            for (cIdx in pagina.capas.indices) {
                val capa = pagina.capas[cIdx]
                if (!capa.visible) continue
                for (el in capa.elementos) {
                    if (el !is ElementoPagina.Trazo) continue
                    val fn = el.audioFn?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                    val x = if (el.numPuntos > 0) el.x(0) else 48f
                    val y = if (el.numPuntos > 0) el.y(0) else 48f
                    val m = MarcadorAudioDocumento(
                        paginaIndice = pIdx,
                        capaIndice = cIdx,
                        elementoId = el.id,
                        xPt = x,
                        yPt = y,
                        archivo = fn,
                        tsMs = el.audioTs ?: 0L,
                    )
                    if (esTrazoAnclaAudio(el)) {
                        anclas.add(m)
                        archivosConAncla.add(fn)
                    } else if (fn !in respaldoPorArchivo) {
                        respaldoPorArchivo[fn] = m
                    }
                }
            }
        }

        val resultado = ArrayList<MarcadorAudioDocumento>(anclas.size + respaldoPorArchivo.size)
        resultado.addAll(anclas)
        for ((fn, m) in respaldoPorArchivo) {
            if (fn !in archivosConAncla) resultado.add(m)
        }
        return resultado
    }

    /** Devuelve los nombres únicos de archivos de audio (`fn`) referenciados en cualquier página/capa. */
    fun archivosAudioReferenciados(documento: Documento): List<String> {
        val vistos = LinkedHashSet<String>()
        for (pagina in documento.paginas) {
            for (capa in pagina.capas) {
                for (el in capa.elementos) {
                    if (el is ElementoPagina.Trazo) {
                        val fn = el.audioFn?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                        // Filtrar posibles rutas inseguras y conservar solo el nombre de archivo base
                        val limpio = fn.substringAfterLast('/').substringAfterLast('\\').trim()
                        if (limpio.isNotEmpty() && !limpio.contains("..")) {
                            vistos.add(limpio)
                        }
                    }
                }
            }
        }
        return vistos.toList()
    }

    fun etiquetaLegibleArchivo(nombreArchivo: String, indiceUnoBased: Int): String {
        val base = nombreArchivo.substringBeforeLast('.')
        return if (base.startsWith("audio_") && base.removePrefix("audio_").all { it.isDigit() }) {
            "Audio $indiceUnoBased"
        } else {
            base.ifBlank { "Audio $indiceUnoBased" }
        }
    }

    fun listarArchivosAudioEnDirectorio(directorio: File?): List<File> {
        if (directorio == null || !directorio.isDirectory) return emptyList()
        return directorio.listFiles()
            ?.filter { it.isFile && it.length() > 0L && esArchivoAudioSoportado(it.name) }
            ?.sortedBy { it.name.lowercase(Locale.ROOT) }
            ?: emptyList()
    }

    fun formatearTiempoMs(ms: Long): String {
        val seg = (ms / 1000L).coerceAtLeast(0L)
        return String.format(Locale.US, "%d:%02d", seg / 60L, seg % 60L)
    }

    /** Resuelve de forma segura un nombre de archivo de audio dentro de [carpetaBase] (anti path-traversal). */
    fun resolverArchivoAudioEnCarpeta(carpetaBase: File?, nombreArchivo: String): File? {
        if (carpetaBase == null || !carpetaBase.isDirectory) return null
        val limpio = nombreArchivo.trim().substringAfterLast('/').substringAfterLast('\\')
        if (limpio.isEmpty() || limpio.contains("..")) return null
        val directo = File(carpetaBase, limpio)
        if (directo.isFile && directo.length() > 0L) {
            return try {
                directo.canonicalFile
            } catch (_: Throwable) {
                directo
            }
        }
        // Coincidencia insensible a mayúsculas (útil en Windows/Drive)
        return carpetaBase.listFiles()
            ?.firstOrNull { it.isFile && it.length() > 0L && it.name.equals(limpio, ignoreCase = true) }
    }
}
