package com.conexion.apuntes.desktop.red

import com.conexion.apuntes.desktop.entrada.PuenteWinInk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image as SkiaImage
import org.jetbrains.skia.ImageInfo
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.io.Closeable
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.abs

/** Estado observable del portapapeles compartido para UI (tarjeta `PC + Drive` y modal Transferencia). */
data class EstadoPortapapelesUi(
    val activo: Boolean = false,
    val pausado: Boolean = false,
    val monitorNativoWmClipboard: Boolean = false,
    val nTexto: Int = 0,
    val resumenTexto: String = "",
    val origenTexto: String = "",
    val nImagen: Int = 0,
    val imagenAnchoPx: Int = 0,
    val imagenAltoPx: Int = 0,
    val imagenKb: Int = 0,
    val origenImagen: String = "",
) {
    /** Indica si hay algún contenido compartido en memoria (texto o captura PNG). */
    val tieneContenido: Boolean
        get() = nTexto > 0 || nImagen > 0
}

/** Abstracción del portapapeles del sistema operativo (implementación real Win32 + dobles en tests JVM). */
interface ProveedorPortapapelesSistema {
    val soportaMonitorNativo: Boolean
    fun iniciarMonitor(): Boolean
    fun detenerMonitor()
    fun obtenerSecuencia(): Int
    fun esperarCambio(secuenciaConocida: Int, timeoutMs: Int): Int
    fun leerTexto(maxCaracteres: Int): String?
    fun escribirTexto(texto: String): Boolean
    fun leerImagenCruda(maxBytesCrudos: Int): ByteArray?
}

/**
 * Proveedor real Windows respaldado por `apuntes_winink.dll` (`WM_CLIPBOARDUPDATE` sobre
 * `HWND_MESSAGE` + lectura directa `CF_UNICODETEXT` / `PNG` / `CF_DIBV5` / `CF_DIB`), con respaldo
 * automático a AWT solo para texto si la DLL nativa no estuviera cargada.
 */
class ProveedorPortapapelesWin32(
    private val puenteWinInk: PuenteWinInk,
) : ProveedorPortapapelesSistema {

    override val soportaMonitorNativo: Boolean
        get() = puenteWinInk.disponible

    override fun iniciarMonitor(): Boolean = puenteWinInk.iniciarMonitorPortapapeles()

    override fun detenerMonitor() = puenteWinInk.detenerMonitorPortapapeles()

    override fun obtenerSecuencia(): Int = puenteWinInk.obtenerSecuenciaPortapapeles()

    override fun esperarCambio(secuenciaConocida: Int, timeoutMs: Int): Int =
        puenteWinInk.esperarCambioPortapapeles(secuenciaConocida, timeoutMs)

    override fun leerTexto(maxCaracteres: Int): String? {
        if (puenteWinInk.disponible) {
            return puenteWinInk.leerTextoPortapapeles(maxCaracteres)
        }
        return try {
            val cb = Toolkit.getDefaultToolkit().systemClipboard
            if (!cb.isDataFlavorAvailable(DataFlavor.stringFlavor)) return null
            (cb.getData(DataFlavor.stringFlavor) as? String)?.take(maxCaracteres)
        } catch (_: Throwable) {
            null
        }
    }

    override fun escribirTexto(texto: String): Boolean {
        if (puenteWinInk.disponible) {
            return puenteWinInk.escribirTextoPortapapeles(texto)
        }
        return try {
            val cb = Toolkit.getDefaultToolkit().systemClipboard
            cb.setContents(StringSelection(texto), null)
            true
        } catch (_: Throwable) {
            false
        }
    }

    override fun leerImagenCruda(maxBytesCrudos: Int): ByteArray? {
        if (!puenteWinInk.disponible) return null
        return puenteWinInk.leerImagenCrudaPortapapeles(maxBytesCrudos)
    }
}

/** Resultado de decodificar una captura cruda (`PNG` o `CF_DIB` / `CF_DIBV5`) a PNG en memoria. */
data class ImagenPngDecodificada(
    val pngBytes: ByteArray,
    val anchoPx: Int,
    val altoPx: Int,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ImagenPngDecodificada) return false
        return anchoPx == other.anchoPx && altoPx == other.altoPx && pngBytes.contentEquals(other.pngBytes)
    }

    override fun hashCode(): Int {
        var r = pngBytes.contentHashCode()
        r = 31 * r + anchoPx
        r = 31 * r + altoPx
        return r
    }
}

/**
 * Decodificador puro en memoria de capturas del portapapeles de Windows (`Win+Shift+S`,
 * `PrintScreen`, navegadores, editores):
 * - Si ya viene en formato registrado `"PNG"`, valida cabecera `IHDR` y límite de 8 MB sin recodificar.
 * - Si viene en `CF_DIB` o `CF_DIBV5` (`BITMAPINFOHEADER`, `BITMAPV4HEADER`, `BITMAPV5HEADER`,
 *   1/4/8/16/24/32 bpp, `BI_RGB` y `BI_BITFIELDS`, bottom-up y top-down), decodifica píxeles en
 *   memoria (corrigiendo el canal alfa `0x00` típico de GDI/Windows) y codifica a PNG con Skia.
 * - **NUNCA escribe archivos temporales en disco.**
 */
object DecodificadorImagenPortapapeles {

    const val LIMITE_PNG_DEFECTO_BYTES = 8 * 1024 * 1024
    const val MAX_DIMENSION_PX = 16_384
    private const val MAX_PIXELES_TOTALES = 40_000_000L

    private const val BI_RGB = 0
    private const val BI_BITFIELDS = 3

    private val FIRMA_PNG = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
    )

    fun convertirCrudoAPng(
        datosCrudos: ByteArray,
        maxBytesPng: Int = LIMITE_PNG_DEFECTO_BYTES,
    ): ImagenPngDecodificada? {
        if (datosCrudos.size < 24 || maxBytesPng <= 0) return null

        if (esFirmaPng(datosCrudos)) {
            if (datosCrudos.size > maxBytesPng) return null
            val dims = leerDimensionesPngIhdr(datosCrudos) ?: return null
            return ImagenPngDecodificada(
                pngBytes = datosCrudos.copyOf(),
                anchoPx = dims.first,
                altoPx = dims.second,
            )
        }

        return convertirDibAPng(datosCrudos, maxBytesPng)
    }

    fun convertirDibAPng(
        dib: ByteArray,
        maxBytesPng: Int = LIMITE_PNG_DEFECTO_BYTES,
    ): ImagenPngDecodificada? {
        if (dib.size < 40 || maxBytesPng <= 0) return null

        val biSize = leerIntLE(dib, 0)
        if (biSize < 40 || biSize > dib.size) return null

        val ancho = leerIntLE(dib, 4)
        val altoFirmado = leerIntLE(dib, 8)
        val planes = leerUShortLE(dib, 12)
        val bitCount = leerUShortLE(dib, 14)
        val compresion = leerIntLE(dib, 16)
        val clrUsed = leerIntLE(dib, 32)

        if (planes != 1) return null
        if (ancho <= 0 || ancho > MAX_DIMENSION_PX) return null
        if (altoFirmado == 0 || altoFirmado == Int.MIN_VALUE) return null
        val topDown = altoFirmado < 0
        val alto = abs(altoFirmado)
        if (alto <= 0 || alto > MAX_DIMENSION_PX) return null
        if (ancho.toLong() * alto.toLong() > MAX_PIXELES_TOTALES) return null
        if (compresion != BI_RGB && compresion != BI_BITFIELDS) return null
        if (bitCount !in setOf(1, 4, 8, 16, 24, 32)) return null

        // Calcular máscaras de color (para 16 y 32 bpp) y offset exacto de los píxeles
        var rMask = 0x00FF0000
        var gMask = 0x0000FF00
        var bMask = 0x000000FF
        var aMask = 0
        var extraMasksBytes = 0

        if (bitCount == 16 && compresion == BI_RGB) {
            rMask = 0x7C00
            gMask = 0x03E0
            bMask = 0x001F
            aMask = 0
        } else if (compresion == BI_BITFIELDS) {
            if (biSize == 40) {
                if (dib.size < 52) return null
                rMask = leerIntLE(dib, 40)
                gMask = leerIntLE(dib, 44)
                bMask = leerIntLE(dib, 48)
                aMask = 0
                extraMasksBytes = 12
            } else if (biSize >= 52) {
                rMask = leerIntLE(dib, 40)
                gMask = leerIntLE(dib, 44)
                bMask = leerIntLE(dib, 48)
                aMask = if (biSize >= 56) leerIntLE(dib, 52) else 0
            } else {
                return null
            }
        } else if (bitCount == 32 && biSize >= 56) {
            // BITMAPV4HEADER / BITMAPV5HEADER con BI_RGB puede declarar máscara alfa estándar 0xFF000000
            val candAlpha = leerIntLE(dib, 52)
            if (candAlpha == -0x1000000) aMask = candAlpha
        }

        val numColoresPaleta = when {
            bitCount <= 8 -> if (clrUsed > 0) clrUsed.coerceAtMost(1 shl bitCount) else (1 shl bitCount)
            else -> clrUsed.coerceAtLeast(0).coerceAtMost(256)
        }
        val offsetPaleta = biSize + extraMasksBytes
        val offsetPixeles = offsetPaleta + numColoresPaleta * 4
        val stride = ((ancho.toLong() * bitCount.toLong() + 31L) / 32L * 4L).toInt()
        if (stride <= 0) return null
        val bytesNecesarios = offsetPixeles.toLong() + stride.toLong() * alto.toLong()
        if (offsetPixeles < 0 || bytesNecesarios > dib.size.toLong()) return null

        val bgra = ByteArray(ancho * alto * 4)
        var vioAlphaNoCero = false
        var tieneAlphaReal = false

        when (bitCount) {
            32 -> {
                val rShift = shiftDeMascara(rMask)
                val gShift = shiftDeMascara(gMask)
                val bShift = shiftDeMascara(bMask)
                val aShift = shiftDeMascara(aMask)
                val rMax = maxDeMascara(rMask, rShift)
                val gMax = maxDeMascara(gMask, gShift)
                val bMax = maxDeMascara(bMask, bShift)
                val aMax = maxDeMascara(aMask, aShift)
                val usarMascaraRapidaBgrx =
                    rMask == 0x00FF0000 && gMask == 0x0000FF00 && bMask == 0x000000FF &&
                        (aMask == 0 || aMask == -0x1000000)

                for (y in 0 until alto) {
                    val filaSrc = if (topDown) y else (alto - 1 - y)
                    val baseSrc = offsetPixeles + filaSrc * stride
                    var dst = y * ancho * 4
                    if (usarMascaraRapidaBgrx) {
                        for (x in 0 until ancho) {
                            val s = baseSrc + x * 4
                            bgra[dst] = dib[s]
                            bgra[dst + 1] = dib[s + 1]
                            bgra[dst + 2] = dib[s + 2]
                            val a = if (aMask != 0) (dib[s + 3].toInt() and 0xFF) else 0xFF
                            if (aMask != 0 && a != 0) vioAlphaNoCero = true
                            bgra[dst + 3] = a.toByte()
                            dst += 4
                        }
                    } else {
                        for (x in 0 until ancho) {
                            val px = leerIntLE(dib, baseSrc + x * 4)
                            val r = extraerCanal(px, rMask, rShift, rMax)
                            val g = extraerCanal(px, gMask, gShift, gMax)
                            val b = extraerCanal(px, bMask, bShift, bMax)
                            val a = if (aMask != 0) extraerCanal(px, aMask, aShift, aMax) else 0xFF
                            if (aMask != 0 && a != 0) vioAlphaNoCero = true
                            bgra[dst] = b.toByte()
                            bgra[dst + 1] = g.toByte()
                            bgra[dst + 2] = r.toByte()
                            bgra[dst + 3] = a.toByte()
                            dst += 4
                        }
                    }
                }
                if (aMask != 0) {
                    if (!vioAlphaNoCero) {
                        // Protección GDI/Windows: cuando todos los píxeles tienen alfa 0, la imagen es opaca
                        var i = 3
                        while (i < bgra.size) {
                            bgra[i] = 0xFF.toByte()
                            i += 4
                        }
                    } else {
                        tieneAlphaReal = true
                    }
                }
            }

            24 -> {
                for (y in 0 until alto) {
                    val filaSrc = if (topDown) y else (alto - 1 - y)
                    val baseSrc = offsetPixeles + filaSrc * stride
                    var dst = y * ancho * 4
                    for (x in 0 until ancho) {
                        val s = baseSrc + x * 3
                        bgra[dst] = dib[s]
                        bgra[dst + 1] = dib[s + 1]
                        bgra[dst + 2] = dib[s + 2]
                        bgra[dst + 3] = 0xFF.toByte()
                        dst += 4
                    }
                }
            }

            16 -> {
                val rShift = shiftDeMascara(rMask)
                val gShift = shiftDeMascara(gMask)
                val bShift = shiftDeMascara(bMask)
                val rMax = maxDeMascara(rMask, rShift)
                val gMax = maxDeMascara(gMask, gShift)
                val bMax = maxDeMascara(bMask, bShift)
                for (y in 0 until alto) {
                    val filaSrc = if (topDown) y else (alto - 1 - y)
                    val baseSrc = offsetPixeles + filaSrc * stride
                    var dst = y * ancho * 4
                    for (x in 0 until ancho) {
                        val px = leerUShortLE(dib, baseSrc + x * 2)
                        bgra[dst] = extraerCanal(px, bMask, bShift, bMax).toByte()
                        bgra[dst + 1] = extraerCanal(px, gMask, gShift, gMax).toByte()
                        bgra[dst + 2] = extraerCanal(px, rMask, rShift, rMax).toByte()
                        bgra[dst + 3] = 0xFF.toByte()
                        dst += 4
                    }
                }
            }

            8, 4, 1 -> {
                if (numColoresPaleta <= 0 || offsetPaleta + numColoresPaleta * 4 > dib.size) return null
                for (y in 0 until alto) {
                    val filaSrc = if (topDown) y else (alto - 1 - y)
                    val baseSrc = offsetPixeles + filaSrc * stride
                    var dst = y * ancho * 4
                    for (x in 0 until ancho) {
                        val idx = when (bitCount) {
                            8 -> dib[baseSrc + x].toInt() and 0xFF
                            4 -> {
                                val byteVal = dib[baseSrc + (x ushr 1)].toInt() and 0xFF
                                if ((x and 1) == 0) (byteVal ushr 4) else (byteVal and 0x0F)
                            }
                            else -> {
                                val byteVal = dib[baseSrc + (x ushr 3)].toInt() and 0xFF
                                (byteVal ushr (7 - (x and 7))) and 1
                            }
                        }.coerceIn(0, numColoresPaleta - 1)
                        val p = offsetPaleta + idx * 4
                        bgra[dst] = dib[p]
                        bgra[dst + 1] = dib[p + 1]
                        bgra[dst + 2] = dib[p + 2]
                        bgra[dst + 3] = 0xFF.toByte()
                        dst += 4
                    }
                }
            }
        }

        val info = ImageInfo(
            width = ancho,
            height = alto,
            colorType = ColorType.BGRA_8888,
            alphaType = if (tieneAlphaReal) ColorAlphaType.UNPREMUL else ColorAlphaType.OPAQUE,
        )
        val skImg = SkiaImage.makeRaster(info, bgra, ancho * 4)
        val pngBytes = try {
            skImg.encodeToData(EncodedImageFormat.PNG)?.bytes
        } finally {
            skImg.close()
        }
        if (pngBytes == null || pngBytes.isEmpty() || pngBytes.size > maxBytesPng) {
            return null
        }
        return ImagenPngDecodificada(pngBytes, ancho, alto)
    }

    internal fun esFirmaPng(datos: ByteArray): Boolean {
        if (datos.size < FIRMA_PNG.size) return false
        for (i in FIRMA_PNG.indices) {
            if (datos[i] != FIRMA_PNG[i]) return false
        }
        return true
    }

    private fun leerDimensionesPngIhdr(png: ByteArray): Pair<Int, Int>? {
        if (png.size < 24) return null
        // Chunk IHDR inmediatamente tras los 8 bytes de firma: len(4) + "IHDR"(4) + width(4 BE) + height(4 BE)
        if (png[12] != 'I'.code.toByte() || png[13] != 'H'.code.toByte() ||
            png[14] != 'D'.code.toByte() || png[15] != 'R'.code.toByte()
        ) {
            return null
        }
        val w = leerIntBE(png, 16)
        val h = leerIntBE(png, 20)
        if (w <= 0 || w > MAX_DIMENSION_PX || h <= 0 || h > MAX_DIMENSION_PX) return null
        return w to h
    }

    private fun leerIntLE(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or
            ((b[off + 1].toInt() and 0xFF) shl 8) or
            ((b[off + 2].toInt() and 0xFF) shl 16) or
            ((b[off + 3].toInt() and 0xFF) shl 24)

    private fun leerUShortLE(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)

    private fun leerIntBE(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 24) or
            ((b[off + 1].toInt() and 0xFF) shl 16) or
            ((b[off + 2].toInt() and 0xFF) shl 8) or
            (b[off + 3].toInt() and 0xFF)

    private fun shiftDeMascara(mask: Int): Int =
        if (mask == 0) 0 else Integer.numberOfTrailingZeros(mask)

    private fun maxDeMascara(mask: Int, shift: Int): Int =
        if (mask == 0) 0 else (mask ushr shift)

    private fun extraerCanal(pixel: Int, mask: Int, shift: Int, maxVal: Int): Int {
        if (mask == 0 || maxVal <= 0) return 0
        val raw = (pixel and mask) ushr shift
        return if (maxVal == 255) raw else ((raw * 255 + maxVal / 2) / maxVal).coerceIn(0, 255)
    }
}

/**
 * Monitor en tiempo real del portapapeles de Windows (`W5.2`):
 *
 * - Escucha `WM_CLIPBOARDUPDATE` vía `apuntes_winink.dll` (latencia `< 1 ms`, 0% CPU en reposo)
 *   para detectar texto (`Ctrl+C`) y capturas de pantalla (`Win+Shift+S`, `CF_DIB`/`CF_DIBV5`/`PNG`).
 * - Convierte capturas `CF_DIB` a PNG **exclusivamente en memoria** (límite `8 MB`, **0 archivos en disco**).
 * - Respeta automáticamente gestores de contraseñas (`ExcludeClipboardContentFromMonitorProcessing`)
 *   y ofrece pausa/reanudación inmediata (`alternarPausa` / `establecerPausado`) descartando cualquier
 *   copia hecha durante la pausa.
 * - Implementa [PuentePortapapelesServidor] para enchufarse directo en [ServidorLocalDesktop]
 *   (`/api/portapapeles` y `/api/portapapeles/imagen`) con anti-eco bidireccional hacia Android.
 */
class PortapapelesWindows(
    private val proveedor: ProveedorPortapapelesSistema,
    override val limiteBytesTexto: Int = PortapapelesMemoriaServidor.LIMITE_TEXTO_DEFECTO_BYTES,
    override val limiteBytesImagen: Int = DecodificadorImagenPortapapeles.LIMITE_PNG_DEFECTO_BYTES,
    private val intervaloRespaldoMs: Long = 1_500L,
    private val onCambioEstado: (EstadoPortapapelesUi) -> Unit = {},
) : PuentePortapapelesServidor, Closeable {

    constructor(
        puenteWinInk: PuenteWinInk,
        limiteBytesTexto: Int = PortapapelesMemoriaServidor.LIMITE_TEXTO_DEFECTO_BYTES,
        limiteBytesImagen: Int = DecodificadorImagenPortapapeles.LIMITE_PNG_DEFECTO_BYTES,
        intervaloRespaldoMs: Long = 1_500L,
        onCambioEstado: (EstadoPortapapelesUi) -> Unit = {},
    ) : this(
        proveedor = ProveedorPortapapelesWin32(puenteWinInk),
        limiteBytesTexto = limiteBytesTexto,
        limiteBytesImagen = limiteBytesImagen,
        intervaloRespaldoMs = intervaloRespaldoMs,
        onCambioEstado = onCambioEstado,
    )

    private val memoria = PortapapelesMemoriaServidor(
        limiteBytesTexto = limiteBytesTexto,
        limiteBytesImagen = limiteBytesImagen,
    )
    private val lockEco = ReentrantLock()
    private val ejecutando = AtomicBoolean(false)

    @Volatile
    private var monitorNativoActivo = false

    @Volatile
    private var ultimaSecuencia = 0

    @Volatile
    private var ecoSecuencia = Int.MIN_VALUE

    @Volatile
    private var ecoTexto: String? = null

    private var hiloMonitor: Thread? = null

    private val _estado = MutableStateFlow(EstadoPortapapelesUi())
    val estado: StateFlow<EstadoPortapapelesUi> = _estado.asStateFlow()

    override val pausado: Boolean
        get() = memoria.pausado

    val activo: Boolean
        get() = ejecutando.get()

    /** Arranca el monitor en tiempo real (`WM_CLIPBOARDUPDATE` + hilo daemon). */
    fun iniciar() {
        if (!ejecutando.compareAndSet(false, true)) return

        monitorNativoActivo = try {
            proveedor.iniciarMonitor()
        } catch (_: Throwable) {
            false
        }

        // Invariante de privacidad: no compartir lo que ya estaba copiado antes de abrir Apuntes.
        lockEco.withLock {
            ultimaSecuencia = proveedor.obtenerSecuencia()
            ecoSecuencia = ultimaSecuencia
        }

        val hilo = Thread(::bucleMonitor, "apuntes-portapapeles-win").apply {
            isDaemon = true
            start()
        }
        hiloMonitor = hilo
        emitirEstado()
    }

    /** Detiene limpiamente el monitor y despierta cualquier petición HTTP en espera. */
    fun detener() {
        if (!ejecutando.compareAndSet(true, false)) {
            memoria.close()
            return
        }
        try {
            proveedor.detenerMonitor()
        } catch (_: Throwable) {
        }
        hiloMonitor?.interrupt()
        try {
            hiloMonitor?.join(1_000L)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        hiloMonitor = null
        monitorNativoActivo = false
        memoria.close()
        emitirEstado()
    }

    override fun close() = detener()

    /** Pausa o reanuda el portapapeles compartido (útil antes de copiar contraseñas). */
    fun establecerPausado(pausar: Boolean) {
        lockEco.withLock {
            memoria.establecerPausado(pausar)
            if (!pausar) {
                // Descartar cualquier copia hecha mientras estaba en pausa para que nunca salga por red.
                val seq = proveedor.obtenerSecuencia()
                ultimaSecuencia = seq
                ecoSecuencia = seq
            }
        }
        emitirEstado()
    }

    /** Alterna pausa y devuelve `true` si quedó activo (no pausado). */
    fun alternarPausa(): Boolean {
        val nuevoPausado = !pausado
        establecerPausado(nuevoPausado)
        return !nuevoPausado
    }

    /**
     * Copia un texto en el portapapeles de Windows marcado como eco interno para que NO se difunda
     * por Wi-Fi (ideal para copiar la clave de conexión o IP desde el panel de Transferencia).
     */
    fun copiarTextoLocalSinCompartir(texto: String): Boolean = lockEco.withLock {
        val ok = proveedor.escribirTexto(texto.replace("\n", "\r\n"))
        if (ok) {
            val seq = proveedor.obtenerSecuencia()
            ecoSecuencia = seq
            ultimaSecuencia = seq
            ecoTexto = texto.replace("\r\n", "\n")
        }
        ok
    }

    // --- Implementación de PuentePortapapelesServidor ---

    override fun actualTexto(): InstantaneaTextoPortapapeles = memoria.actualTexto()

    override fun esperarTexto(desde: Int, esperaMs: Long): InstantaneaTextoPortapapeles? =
        memoria.esperarTexto(desde, esperaMs)

    override fun recibirTexto(texto: String, origen: String): Boolean {
        val nuevo = lockEco.withLock {
            if (pausado) return false
            val normalizado = texto.replace("\r\n", "\n")
            val publicado = memoria.publicarTexto(normalizado, origen)
            if (publicado) {
                val escrito = proveedor.escribirTexto(normalizado.replace("\n", "\r\n"))
                if (escrito) {
                    val seq = proveedor.obtenerSecuencia()
                    ecoSecuencia = seq
                    ultimaSecuencia = seq
                    ecoTexto = normalizado
                }
            }
            publicado
        }
        if (nuevo) emitirEstado()
        return nuevo
    }

    override fun actualImagen(): InstantaneaImagenPortapapeles? = memoria.actualImagen()

    override fun esperarImagen(desde: Int, esperaMs: Long): InstantaneaImagenPortapapeles? =
        memoria.esperarImagen(desde, esperaMs)

    override fun despertarEsperas() = memoria.despertarEsperas()

    // --- Bucle de vigilancia y lectura en memoria ---

    private fun bucleMonitor() {
        val esperaMs = intervaloRespaldoMs.coerceIn(100L, 5_000L).toInt()
        while (ejecutando.get()) {
            val seqAntes = ultimaSecuencia
            val nuevaSeq = try {
                proveedor.esperarCambio(seqAntes, esperaMs)
            } catch (_: Throwable) {
                seqAntes
            }
            if (!ejecutando.get()) break
            if (nuevaSeq != seqAntes) {
                procesarCambioSiAplica(nuevaSeq)
            }
        }
    }

    /**
     * Evalúa una actualización del portapapeles de Windows: primero intenta texto (`CF_UNICODETEXT`),
     * y si no hay texto intenta imagen (`PNG` / `CF_DIBV5` / `CF_DIB`) convertida a PNG en memoria.
     */
    internal fun procesarCambioSiAplica(seqDetectada: Int = proveedor.obtenerSecuencia()): Boolean {
        lockEco.withLock {
            if (seqDetectada == ultimaSecuencia) return false
            ultimaSecuencia = seqDetectada
            if (pausado) return false
            if (seqDetectada == ecoSecuencia) return false
        }

        // 1. Texto UTF-16 (`CF_UNICODETEXT`)
        val textoLeido = try {
            proveedor.leerTexto(limiteBytesTexto.coerceAtLeast(1024))
        } catch (_: Throwable) {
            null
        }
        if (!textoLeido.isNullOrBlank()) {
            val normalizado = textoLeido.replace("\r\n", "\n")
            val bytesUtf8 = normalizado.toByteArray(StandardCharsets.UTF_8).size
            if (bytesUtf8 <= limiteBytesTexto) {
                val publicado = lockEco.withLock {
                    if (pausado || normalizado == ecoTexto) {
                        false
                    } else {
                        ecoTexto = normalizado
                        memoria.publicarTexto(normalizado, "pc")
                    }
                }
                if (publicado) emitirEstado()
                return publicado
            }
            return false
        }

        // 2. Imagen (`Win+Shift+S` -> `PNG` / `CF_DIBV5` / `CF_DIB` convertida a PNG en memoria, máx. 8 MB)
        val imagenCruda = try {
            proveedor.leerImagenCruda(MAX_BYTES_DIB_CRUDO)
        } catch (_: Throwable) {
            null
        }
        if (imagenCruda != null && imagenCruda.isNotEmpty()) {
            val decodificada = DecodificadorImagenPortapapeles.convertirCrudoAPng(
                datosCrudos = imagenCruda,
                maxBytesPng = limiteBytesImagen,
            )
            if (decodificada != null) {
                val publicada = lockEco.withLock {
                    if (pausado) {
                        false
                    } else {
                        memoria.publicarImagen(
                            pngBytes = decodificada.pngBytes,
                            anchoPx = decodificada.anchoPx,
                            altoPx = decodificada.altoPx,
                            origen = "pc",
                        )
                    }
                }
                if (publicada) emitirEstado()
                return publicada
            }
        }
        return false
    }

    private fun emitirEstado() {
        val txt = memoria.actualTexto()
        val img = memoria.actualImagen()
        val nuevoEstado = EstadoPortapapelesUi(
            activo = ejecutando.get(),
            pausado = txt.pausado,
            monitorNativoWmClipboard = monitorNativoActivo,
            nTexto = txt.n,
            resumenTexto = resumirUnaLinea(txt.texto),
            origenTexto = txt.origen,
            nImagen = img?.n ?: 0,
            imagenAnchoPx = img?.anchoPx ?: 0,
            imagenAltoPx = img?.altoPx ?: 0,
            imagenKb = if (img != null) ((img.pngBytes.size + 512) / 1024).coerceAtLeast(1) else 0,
            origenImagen = img?.origen.orEmpty(),
        )
        _estado.value = nuevoEstado
        try {
            onCambioEstado(nuevoEstado)
        } catch (_: Throwable) {
        }
    }

    companion object {
        /** Límite para el DIB sin comprimir antes de codificar a PNG (cubre capturas 4K de 32-bit). */
        const val MAX_BYTES_DIB_CRUDO = 64 * 1024 * 1024

        internal fun resumirUnaLinea(texto: String, maxChars: Int = 46): String {
            val limpio = texto.replace(Regex("\\s+"), " ").trim()
            if (limpio.isEmpty()) return ""
            return if (limpio.length <= maxChars) limpio else limpio.substring(0, maxChars - 1) + "…"
        }
    }
}
