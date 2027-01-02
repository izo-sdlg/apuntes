package com.conexion.apuntes.motor

import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.ElementoPagina
import java.io.File
import java.io.FileInputStream
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.GZIPInputStream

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
    private val REGEX_ATTR_FN = Regex("""\bfn\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)

    /** Duración total del parpadeo/pulso sutil al ubicar un clip desde el Índice de Audios (`F5.A12`). */
    const val DURACION_RESALTE_AUDIO_MS = 2_200L

    /**
     * Intensidad normalizada `[0f..1f]` de 3 pulsos sinusoidales suaves (arranca y termina en `0f`)
     * para resaltar sutilmente una ficha de audio sobre la hoja sin resultar estridente (`F5.A12`).
     */
    fun intensidadPulsoResalte(
        transcurridoMs: Long,
        duracionMs: Long = DURACION_RESALTE_AUDIO_MS,
    ): Float {
        if (duracionMs <= 0L || transcurridoMs < 0L || transcurridoMs >= duracionMs) return 0f
        val t = transcurridoMs.toDouble() / duracionMs.toDouble()
        val onda = 0.5 - 0.5 * kotlin.math.cos(t * 3.0 * 2.0 * kotlin.math.PI)
        val envolvente = if (t < 0.72) 1.0 else ((1.0 - t) / 0.28).coerceIn(0.0, 1.0)
        return (onda * envolvente).toFloat().coerceIn(0f, 1f)
    }

    fun esArchivoAudioSoportado(nombre: String): Boolean {
        val ext = nombre.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext in EXTENSIONES_AUDIO
    }

    /**
     * Identifica un trazo ancla de ficha de audio creado por Apuntes (`F5.A4` / `F5.A11`):
     * acepta tanto el ancla minimalista de Android (`ts == 0`, `<= 2.5 pt`, `<= 4` coords)
     * como el ancla transparente (`colorArgb == 0`, `anchoBase <= 0.25f`).
     */
    fun esTrazoAnclaAudio(trazo: ElementoPagina.Trazo): Boolean {
        if (trazo.audioFn.isNullOrBlank()) return false
        if (trazo.colorArgb == 0x00000000 && trazo.anchoBase <= 0.25f) return true
        val bb = trazo.boundingBox()
        return (trazo.audioTs ?: 0L) == 0L &&
            bb.ancho <= 2.5f &&
            bb.alto <= 2.5f &&
            trazo.puntos.size <= 4
    }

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
                        val limpio = limpiarNombreArchivoAudio(fn) ?: continue
                        vistos.add(limpio)
                    }
                }
            }
        }
        return vistos.toList()
    }

    /**
     * Escaneo rápido GZIP/XML (sin materializar miles de trazos en memoria) de todos los nombres
     * `fn="..."` referenciados en [archivoXopp] (`F5.A11`).
     */
    fun extraerNombresAudioDeXopp(archivoXopp: File?): List<String> {
        if (archivoXopp == null || !archivoXopp.isFile || archivoXopp.length() <= 0L) return emptyList()
        return try {
            val xml = GZIPInputStream(FileInputStream(archivoXopp)).use { gzi ->
                gzi.readBytes().toString(StandardCharsets.UTF_8)
            }
            if (!xml.contains("fn=", ignoreCase = true)) return emptyList()
            val vistos = LinkedHashSet<String>()
            for (m in REGEX_ATTR_FN.findAll(xml)) {
                val limpio = limpiarNombreArchivoAudio(m.groupValues[1]) ?: continue
                if (esArchivoAudioSoportado(limpio)) {
                    vistos.add(limpio)
                }
            }
            vistos.toList()
        } catch (_: Throwable) {
            emptyList()
        }
    }

    /** Comprueba rápidamente si [archivoXopp] referencia [nombreAudio] en algún atributo `fn="..."`. */
    fun xoppReferenciaAudio(archivoXopp: File?, nombreAudio: String): Boolean {
        val objetivo = limpiarNombreArchivoAudio(nombreAudio) ?: return false
        return extraerNombresAudioDeXopp(archivoXopp).any { it.equals(objetivo, ignoreCase = true) }
    }

    fun limpiarNombreArchivoAudio(crudo: String?): String? {
        if (crudo.isNullOrBlank()) return null
        val limpio = crudo.trim().substringAfterLast('/').substringAfterLast('\\').trim()
        if (limpio.isEmpty() || limpio.contains("..")) return null
        return limpio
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
        val limpio = limpiarNombreArchivoAudio(nombreArchivo) ?: return null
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

    /**
     * Búsqueda de respaldo segura dentro de un árbol de carpetas (ej. `Apuntes/Clases/`) por si un
     * archivo `.m4a` quedó en una subcarpeta hermana antes de reubicarse junto a su `.xopp` (`F5.A11`).
     */
    fun buscarArchivoAudioEnArbol(raiz: File?, nombreArchivo: String, profundidadMax: Int = 4): File? {
        if (raiz == null || !raiz.isDirectory) return null
        val limpio = limpiarNombreArchivoAudio(nombreArchivo) ?: return null
        return try {
            raiz.walkTopDown()
                .maxDepth(profundidadMax.coerceIn(1, 6))
                .firstOrNull { it.isFile && it.length() > 0L && it.name.equals(limpio, ignoreCase = true) }
                ?.let { f ->
                    try {
                        f.canonicalFile
                    } catch (_: Throwable) {
                        f
                    }
                }
        } catch (_: Throwable) {
            null
        }
    }
}
