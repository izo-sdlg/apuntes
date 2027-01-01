package com.conexion.apuntes.motor

import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.HerramientaTrazo
import java.io.Closeable
import java.io.File
import java.util.Locale

/**
 * Reloj puro Kotlin JVM de grabación de audio sincronizada (`F5.3`):
 * calcula la marca de tiempo exacta en ms relativa al inicio de la grabación
 * (descontando pausas) y etiqueta trazos con `audioFn` y `audioTs` 1:1 con `.xopp`.
 */
class RelojAudioSincronizado(
    private val ahoraMs: () -> Long = System::currentTimeMillis,
) {
    var archivoActual: String? = null
        private set
    var grabando: Boolean = false
        private set
    var pausado: Boolean = false
        private set

    private var acumuladoMs: Long = 0L
    private var inicioSegmentoMs: Long = 0L

    fun iniciar(nombreArchivo: String) {
        archivoActual = nombreArchivo
        grabando = true
        pausado = false
        acumuladoMs = 0L
        inicioSegmentoMs = ahoraMs()
    }

    fun pausar() {
        if (!grabando || pausado) return
        acumuladoMs += (ahoraMs() - inicioSegmentoMs).coerceAtLeast(0L)
        pausado = true
    }

    fun reanudar() {
        if (!grabando || !pausado) return
        pausado = false
        inicioSegmentoMs = ahoraMs()
    }

    fun detener(): Long {
        val total = transcurridoMs()
        grabando = false
        pausado = false
        archivoActual = null
        acumuladoMs = 0L
        inicioSegmentoMs = 0L
        return total
    }

    fun transcurridoMs(): Long {
        if (!grabando) return 0L
        return if (pausado) acumuladoMs
        else acumuladoMs + (ahoraMs() - inicioSegmentoMs).coerceAtLeast(0L)
    }

    /** Etiqueta [trazo] con `audioFn` y `audioTs` preservando su `id` si hay grabación activa. */
    fun etiquetarTrazo(trazo: ElementoPagina.Trazo): ElementoPagina.Trazo {
        val fn = archivoActual
        if (!grabando || fn.isNullOrBlank()) return trazo
        return ElementoPagina.Trazo(
            tool = trazo.tool,
            colorArgb = trazo.colorArgb,
            anchoBase = trazo.anchoBase,
            presiones = trazo.presiones?.copyOf(),
            puntos = trazo.puntos.copyOf(),
            estiloLinea = trazo.estiloLinea,
            capStyle = trazo.capStyle,
            rellenoAlpha = trazo.rellenoAlpha,
            audioFn = fn,
            audioTs = transcurridoMs(),
            patronLineaPersonalizado = trazo.patronLineaPersonalizado,
            id = trazo.id,
        )
    }

    companion object {
        const val COLOR_MARCADOR_AUDIO_ARGB: Int = 0xFF007AFF.toInt()

        /**
         * Crea un trazo ancla minimalista 100 % válido en `.xopp` v4 / Xournal++ 1.3.8 que fija
         * un clip de audio en el punto exacto `(xPt, yPt)` elegido sobre la hoja (`F5.A4`).
         */
        fun crearTrazoAnclaAudio(
            xPt: Float,
            yPt: Float,
            nombreArchivo: String,
            tsMs: Long = 0L,
        ): ElementoPagina.Trazo = ElementoPagina.Trazo(
            tool = HerramientaTrazo.PEN,
            colorArgb = COLOR_MARCADOR_AUDIO_ARGB,
            anchoBase = 2.26f,
            presiones = null,
            puntos = floatArrayOf(xPt, yPt, xPt + 0.1f, yPt + 0.1f),
            audioFn = nombreArchivo,
            audioTs = tsMs,
        )

        /** Identifica si [trazo] es un marcador/ancla directa de audio sobre la hoja (`F5.A4`). */
        fun esTrazoAnclaAudio(trazo: ElementoPagina.Trazo): Boolean {
            if (trazo.audioFn.isNullOrBlank()) return false
            val bb = trazo.boundingBox()
            return (trazo.audioTs ?: 0L) == 0L &&
                bb.ancho <= 2.5f &&
                bb.alto <= 2.5f &&
                trazo.puntos.size <= 4
        }

        /** Etiqueta legible corta para un archivo de audio del cuaderno (`Audio 1`, `Audio 2` o nombre limpio). */
        fun etiquetaLegibleArchivo(nombreArchivo: String, indiceBase1: Int): String {
            val base = nombreArchivo.substringBeforeLast('.')
            return if (base.startsWith("audio_", ignoreCase = true) && base.drop(6).all { it.isDigit() }) {
                "Audio $indiceBase1"
            } else {
                base.take(24).ifBlank { "Audio $indiceBase1" }
            }
        }

        /** Lista archivos de audio `.m4a` existentes en [directorioCuaderno] ordenados por fecha ascendente. */
        fun listarArchivosAudioEnDirectorio(directorioCuaderno: File?): List<File> {
            if (directorioCuaderno == null || !directorioCuaderno.isDirectory) return emptyList()
            return directorioCuaderno.listFiles { f ->
                f.isFile && f.length() > 0L && (
                    f.name.endsWith(".m4a", ignoreCase = true) ||
                        f.name.endsWith(".aac", ignoreCase = true) ||
                        f.name.endsWith(".mp3", ignoreCase = true) ||
                        f.name.endsWith(".wav", ignoreCase = true) ||
                        f.name.endsWith(".ogg", ignoreCase = true)
                    )
            }?.sortedBy { it.lastModified() } ?: emptyList()
        }

        /** Extrae todos los marcadores de audio visibles en [documento] (anclas directas y primer trazo por clip). */
        fun extraerMarcadoresDeDocumento(documento: Documento): List<DatosMarcadorAudio> {
            val resultado = ArrayList<DatosMarcadorAudio>()
            val archivosConAncla = HashSet<String>()
            // 1. Anclas explícitas colocadas sobre la hoja
            for (pIdx in documento.paginas.indices) {
                val pag = documento.paginas[pIdx]
                for (cIdx in pag.capas.indices) {
                    val capa = pag.capas[cIdx]
                    if (!capa.visible) continue
                    for (el in capa.elementos) {
                        if (el is ElementoPagina.Trazo && esTrazoAnclaAudio(el)) {
                            val fn = el.audioFn!!
                            archivosConAncla.add(fn)
                            resultado.add(
                                DatosMarcadorAudio(
                                    paginaIndice = pIdx,
                                    capaIndice = cIdx,
                                    elementoId = el.id,
                                    xPt = el.puntos.getOrElse(0) { 64f },
                                    yPt = el.puntos.getOrElse(1) { 96f },
                                    archivo = fn,
                                    tsMs = el.audioTs ?: 0L,
                                ),
                            )
                        }
                    }
                }
            }
            // 2. Respaldo para trazos con audio grabados antes de `F5.A4` sin ancla explícita
            val archivosConRespaldo = HashSet<String>()
            for (pIdx in documento.paginas.indices) {
                val pag = documento.paginas[pIdx]
                for (cIdx in pag.capas.indices) {
                    val capa = pag.capas[cIdx]
                    if (!capa.visible) continue
                    for (el in capa.elementos) {
                        if (el is ElementoPagina.Trazo && !el.audioFn.isNullOrBlank()) {
                            val fn = el.audioFn!!
                            if (fn !in archivosConAncla && archivosConRespaldo.add(fn)) {
                                val bb = el.boundingBox()
                                resultado.add(
                                    DatosMarcadorAudio(
                                        paginaIndice = pIdx,
                                        capaIndice = cIdx,
                                        elementoId = el.id,
                                        xPt = bb.left.coerceAtLeast(16f),
                                        yPt = (bb.top - 14f).coerceAtLeast(16f),
                                        archivo = fn,
                                        tsMs = el.audioTs ?: 0L,
                                    ),
                                )
                            }
                        }
                    }
                }
            }
            return resultado
        }
    }
}

/** Datos puros JVM de un marcador de audio localizado en una página (`F5.A4`). */
data class DatosMarcadorAudio(
    val paginaIndice: Int,
    val capaIndice: Int,
    val elementoId: Long,
    val xPt: Float,
    val yPt: Float,
    val archivo: String,
    val tsMs: Long,
)

/** Estado ligero de reproducción expuesto al Editor. */
data class EstadoReproduccionAudio(
    val reproduciendo: Boolean = false,
    val archivo: String? = null,
    val posicionMs: Long = 0L,
    val duracionMs: Long = 0L,
)

/**
 * Controlador Android (`API 24+`) para grabación AAC/M4A asociada al cuaderno y reproducción
 * sincronizada (`Play Object`) con `MediaRecorder` y `MediaPlayer`.
 */
class ControladorAudioAndroid(
    private val context: android.content.Context,
) : Closeable {

    val reloj = RelojAudioSincronizado()

    private var recorder: MediaRecorder? = null
    private var archivoGrabandoFile: File? = null
    private var player: MediaPlayer? = null
    private var archivoReproduciendoNombre: String? = null
    var alTerminarReproduccion: (() -> Unit)? = null

    fun iniciarGrabacion(directorioCuaderno: File, nombreArchivo: String): Boolean {
        detenerGrabacion()
        detenerReproduccion()
        return try {
            if (!directorioCuaderno.exists()) directorioCuaderno.mkdirs()
            val destino = File(directorioCuaderno, nombreArchivo)
            val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            rec.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioSamplingRate(44100)
                setAudioEncodingBitRate(96000)
                setOutputFile(destino.absolutePath)
                prepare()
                start()
            }
            recorder = rec
            archivoGrabandoFile = destino
            reloj.iniciar(nombreArchivo)
            true
        } catch (_: Throwable) {
            liberarRecorder()
            reloj.detener()
            false
        }
    }

    fun pausarOReanudarGrabacion(): Boolean {
        val rec = recorder ?: return false
        return try {
            if (!reloj.pausado) {
                rec.pause()
                reloj.pausar()
            } else {
                rec.resume()
                reloj.reanudar()
            }
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun detenerGrabacion(): File? {
        val file = archivoGrabandoFile
        reloj.detener()
        val rec = recorder
        recorder = null
        archivoGrabandoFile = null
        if (rec != null) {
            try {
                rec.stop()
            } catch (_: Throwable) {
            }
            try {
                rec.reset()
                rec.release()
            } catch (_: Throwable) {
            }
        }
        return file?.takeIf { it.isFile && it.length() > 0L }
    }

    fun reproducirDesde(
        directorioCuaderno: File?,
        carpetaXoppFallback: File?,
        nombreArchivo: String,
        tsMs: Long,
    ): Boolean {
        val candidatoA = directorioCuaderno?.let { File(it, nombreArchivo) }
        val candidatoB = carpetaXoppFallback?.let { File(it, nombreArchivo) }
        val archivo = when {
            candidatoA != null && candidatoA.isFile -> candidatoA
            candidatoB != null && candidatoB.isFile -> candidatoB
            else -> return false
        }
        detenerGrabacion()
        detenerReproduccion()
        return try {
            val mp = MediaPlayer().apply {
                setDataSource(archivo.absolutePath)
                prepare()
                val seek = tsMs.coerceIn(0L, duration.toLong().coerceAtLeast(0L)).toInt()
                if (seek > 0) seekTo(seek)
                setOnCompletionListener {
                    alTerminarReproduccion?.invoke()
                }
                start()
            }
            player = mp
            archivoReproduciendoNombre = nombreArchivo
            true
        } catch (_: Throwable) {
            detenerReproduccion()
            false
        }
    }

    fun pausarOReanudarReproduccion(): Boolean {
        val mp = player ?: return false
        return try {
            if (mp.isPlaying) mp.pause() else mp.start()
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun detenerReproduccion() {
        val mp = player
        player = null
        archivoReproduciendoNombre = null
        if (mp != null) {
            try {
                if (mp.isPlaying) mp.stop()
            } catch (_: Throwable) {
            }
            try {
                mp.release()
            } catch (_: Throwable) {
            }
        }
    }

    fun estadoReproduccion(): EstadoReproduccionAudio {
        val mp = player ?: return EstadoReproduccionAudio()
        return try {
            EstadoReproduccionAudio(
                reproduciendo = mp.isPlaying,
                archivo = archivoReproduciendoNombre,
                posicionMs = mp.currentPosition.toLong().coerceAtLeast(0L),
                duracionMs = mp.duration.toLong().coerceAtLeast(0L),
            )
        } catch (_: Throwable) {
            EstadoReproduccionAudio()
        }
    }

    private fun liberarRecorder() {
        try {
            recorder?.reset()
            recorder?.release()
        } catch (_: Throwable) {
        }
        recorder = null
        archivoGrabandoFile = null
    }

    fun obtenerDuracionMs(archivo: File): Long {
        if (!archivo.isFile || archivo.length() <= 0L) return 0L
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(archivo.absolutePath)
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Throwable) {
            0L
        } finally {
            try {
                mmr.release()
            } catch (_: Throwable) {
            }
        }
    }

    override fun close() {
        detenerGrabacion()
        detenerReproduccion()
    }
}
