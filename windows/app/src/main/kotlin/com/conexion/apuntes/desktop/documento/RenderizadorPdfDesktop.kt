package com.conexion.apuntes.desktop.documento

import com.conexion.apuntes.documento.CodecXopp
import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.FondoPagina
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException
import org.apache.pdfbox.rendering.PDFRenderer
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.awt.image.DataBufferInt
import java.io.File
import java.io.IOException
import java.util.LinkedHashMap
import kotlin.math.max
import kotlin.math.roundToInt

/** Dimensiones visuales reales (en `pt`, considerando `CropBox` y `rotation`) de una página PDF. */
data class InfoPaginaPdf(
    val pageNo: Int,
    val widthPt: Float,
    val heightPt: Float,
    val rotacionGrados: Int,
)

/** Resumen estructural de un PDF leído para importación/anotación en Windows. */
data class ResumenPdfImportado(
    val totalPaginas: Int,
    val paginas: List<InfoPaginaPdf>,
)

/**
 * Renderizador nítido por teselas y gestor de sesiones PDF (`W4.1`) sobre **Apache PDFBox JVM**:
 * - Mantiene un pequeño LRU thread-safe de [PDDocument] + [PDFRenderer] abiertos para evitar
 *   reparsear el PDF en cada tesela `512 × 512 px`.
 * - Renderiza únicamente la ventana exacta de cada tesela mediante `renderPageToGraphics` con
 *   traslación sub-píxel y escala exacta (`0.15x–10x`), logrando nitidez vectorial sin consumir
 *   cientos de MB en bitmaps de página completa.
 * - Convierte directamente los píxeles `ARGB_PRE` a `org.jetbrains.skia.Image` (`BGRA_8888`)
 *   sin compresión PNG intermedia.
 * - Mantiene además una caché ligera de miniaturas de página completa para evitar destellos
 *   blancos mientras las teselas de alta resolución se rasterizan en segundo plano.
 */
object RenderizadorPdfDesktop {

    private const val MAX_SESIONES_ABIERTAS = 4
    private const val MAX_PREVIEWS_RAPIDOS = 24
    private const val LADO_PREVIEW_RAPIDO_PX = 640

    private class SesionPdf(
        val rutaCanonica: String,
        val lastModified: Long,
        val length: Long,
        val document: PDDocument,
        val renderer: PDFRenderer,
    ) {
        val lock = Any()
        @Volatile
        var cerrada: Boolean = false

        fun cerrarSeguro() {
            synchronized(lock) {
                if (cerrada) return
                cerrada = true
                try {
                    document.close()
                } catch (_: Throwable) {
                }
            }
        }
    }

    private data class ClavePreviewRapido(
        val rutaCanonica: String,
        val lastModified: Long,
        val pageNo: Int,
        val modoNoche: Boolean,
    )

    private val sesionesLock = Any()
    private val sesiones: LinkedHashMap<String, SesionPdf> =
        object : LinkedHashMap<String, SesionPdf>(8, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SesionPdf>): Boolean {
                val expulsar = size > MAX_SESIONES_ABIERTAS
                if (expulsar) {
                    eldest.value.cerrarSeguro()
                }
                return expulsar
            }
        }

    private val previewsLock = Any()
    private val previewsRapidos: LinkedHashMap<ClavePreviewRapido, Image> =
        object : LinkedHashMap<ClavePreviewRapido, Image>(32, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<ClavePreviewRapido, Image>): Boolean {
                val expulsar = size > MAX_PREVIEWS_RAPIDOS
                if (expulsar) {
                    try {
                        eldest.value.close()
                    } catch (_: Throwable) {
                    }
                }
                return expulsar
            }
        }

    /**
     * Inspecciona [archivoPdf] y devuelve las dimensiones visuales en puntos PostScript (`pt`)
     * de todas sus páginas respetando `CropBox` y `rotation` (`0°/90°/180°/270°`).
     */
    @Throws(IOException::class)
    fun inspeccionarPdf(archivoPdf: File): ResumenPdfImportado {
        if (!archivoPdf.isFile || archivoPdf.length() == 0L) {
            throw IOException("Archivo PDF vacío o inexistente: ${archivoPdf.absolutePath}")
        }
        try {
            PDDocument.load(archivoPdf).use { doc ->
                val total = doc.numberOfPages
                if (total <= 0) {
                    throw IOException("El archivo PDF no contiene páginas")
                }
                val lista = ArrayList<InfoPaginaPdf>(total)
                for (i in 0 until total) {
                    val page = doc.getPage(i)
                    val box = page.cropBox ?: page.mediaBox
                    val rot = ((page.rotation % 360) + 360) % 360
                    val rotado = rot == 90 || rot == 270
                    val wPt = max(36f, if (rotado) box.height else box.width)
                    val hPt = max(36f, if (rotado) box.width else box.height)
                    lista.add(
                        InfoPaginaPdf(
                            pageNo = i + 1,
                            widthPt = wPt,
                            heightPt = hPt,
                            rotacionGrados = rot,
                        ),
                    )
                }
                return ResumenPdfImportado(totalPaginas = total, paginas = lista)
            }
        } catch (e: InvalidPasswordException) {
            throw IOException("El PDF está protegido con contraseña y no se puede abrir.", e)
        } catch (e: IOException) {
            throw e
        } catch (t: Throwable) {
            throw IOException("No se pudo leer el PDF: ${t.message}", t)
        }
    }

    /**
     * Resuelve el archivo PDF de fondo asociado a un [Documento] siguiendo 1:1 la convención
     * de Xournal++ 1.3.8 (`<doc.xopp>.bg.pdf` cuando `domain="attach"`).
     */
    fun resolverPdfBase(
        documento: Documento,
        archivoBgPdf: File? = null,
        archivoXoppReferencia: File? = null,
    ): File? {
        if (archivoBgPdf != null && archivoBgPdf.isFile && archivoBgPdf.length() > 0L) {
            return archivoBgPdf
        }
        val primerFondoPdf = documento.paginas.firstNotNullOfOrNull { it.fondo as? FondoPagina.Pdf }
            ?: return null
        return resolverPdfParaFondo(primerFondoPdf, archivoBgPdf, archivoXoppReferencia)
    }

    /** Resuelve el archivo PDF en disco correspondiente a una página [FondoPagina.Pdf]. */
    fun resolverPdfParaFondo(
        fondo: FondoPagina.Pdf,
        archivoBgPdf: File? = null,
        archivoXoppReferencia: File? = null,
    ): File? {
        if (archivoBgPdf != null && archivoBgPdf.isFile && archivoBgPdf.length() > 0L) {
            return archivoBgPdf
        }
        if (archivoXoppReferencia != null) {
            CodecXopp.resolverArchivoPdfAdjunto(archivoXoppReferencia, fondo)
                ?.takeIf { it.isFile && it.length() > 0L }
                ?.let { return it }
            File(
                archivoXoppReferencia.parentFile ?: File("."),
                "${archivoXoppReferencia.name}.${CodecXopp.FILENAME_PDF_ATTACH}",
            ).takeIf { it.isFile && it.length() > 0L }
                ?.let { return it }
        }
        val fn = fondo.filename?.takeIf { it.isNotBlank() }
        if (fn != null) {
            val directo = File(fn)
            if (directo.isAbsolute && directo.isFile && directo.length() > 0L) {
                return directo
            }
        }
        return null
    }

    /**
     * Renderiza únicamente la tesela `(leftPt, topPt)` de tamaño `(anchoPx × altoPx)` a escala
     * [pxPorPt] directamente con `PDFRenderer.renderPageToGraphics`, conservando nitidez vectorial
     * incluso a zoom `6x–10x`.
     */
    fun renderizarTeselaPdf(
        archivoPdf: File,
        pageNo: Int,
        anchoPagXoppPt: Float,
        altoPagXoppPt: Float,
        leftPt: Float,
        topPt: Float,
        anchoPx: Int,
        altoPx: Int,
        pxPorPt: Float,
        modoNoche: Boolean = false,
    ): Image? {
        if (!archivoPdf.isFile || anchoPx <= 0 || altoPx <= 0 || pxPorPt <= 0f) return null

        // Reintentar una vez si la sesión fue expulsada del LRU justo antes de adquirir su lock
        repeat(2) {
            val sesion = obtenerOCrearSesion(archivoPdf) ?: return null
            synchronized(sesion.lock) {
                if (sesion.cerrada) return@repeat
                val total = sesion.document.numberOfPages
                if (total <= 0) return null
                val idx = (pageNo - 1).coerceIn(0, total - 1)
                val pdPage = sesion.document.getPage(idx)
                val box = pdPage.cropBox ?: pdPage.mediaBox
                val rot = ((pdPage.rotation % 360) + 360) % 360
                val rotado = rot == 90 || rot == 270
                val anchoVisualPdfPt = max(1f, if (rotado) box.height else box.width)
                val altoVisualPdfPt = max(1f, if (rotado) box.width else box.height)

                val escalaX = (max(1f, anchoPagXoppPt) * pxPorPt) / anchoVisualPdfPt
                val escalaY = (max(1f, altoPagXoppPt) * pxPorPt) / altoVisualPdfPt

                val bgColor = colorFondoPapelPdf(modoNoche)
                val bi = BufferedImage(anchoPx, altoPx, BufferedImage.TYPE_INT_RGB)
                val g2d = bi.createGraphics()
                try {
                    configurarCalidadGraphics(g2d)
                    // CRÍTICO: PDFRenderer.renderPageToGraphics llama a clearRect() usando g2d.background
                    g2d.background = bgColor
                    g2d.color = bgColor
                    g2d.fillRect(0, 0, anchoPx, altoPx)
                    g2d.setClip(0, 0, anchoPx, altoPx)
                    // Traslación exacta en espacio píxel destino antes del escalado de PDFRenderer
                    g2d.translate(-(leftPt.toDouble() * pxPorPt.toDouble()), -(topPt.toDouble() * pxPorPt.toDouble()))
                    sesion.renderer.renderPageToGraphics(idx, g2d, escalaX, escalaY)
                } finally {
                    g2d.dispose()
                }
                return bufferedImageASkiaImage(bi)
            }
        }
        return null
    }

    /**
     * Renderiza una página completa de [archivoPdf] a las dimensiones `(anchoPx × altoPx)`
     * para `<preview>` PNG y miniaturas de Biblioteca/Isla.
     */
    fun renderizarPaginaCompleta(
        archivoPdf: File,
        pageNo: Int,
        anchoPx: Int,
        altoPx: Int,
        modoNoche: Boolean = false,
    ): Image? {
        if (!archivoPdf.isFile || anchoPx <= 0 || altoPx <= 0) return null
        repeat(2) {
            val sesion = obtenerOCrearSesion(archivoPdf) ?: return null
            synchronized(sesion.lock) {
                if (sesion.cerrada) return@repeat
                val total = sesion.document.numberOfPages
                if (total <= 0) return null
                val idx = (pageNo - 1).coerceIn(0, total - 1)
                val pdPage = sesion.document.getPage(idx)
                val box = pdPage.cropBox ?: pdPage.mediaBox
                val rot = ((pdPage.rotation % 360) + 360) % 360
                val rotado = rot == 90 || rot == 270
                val anchoVisualPdfPt = max(1f, if (rotado) box.height else box.width)
                val altoVisualPdfPt = max(1f, if (rotado) box.width else box.height)

                val escalaX = anchoPx.toFloat() / anchoVisualPdfPt
                val escalaY = altoPx.toFloat() / altoVisualPdfPt

                val bgColor = colorFondoPapelPdf(modoNoche)
                val bi = BufferedImage(anchoPx, altoPx, BufferedImage.TYPE_INT_RGB)
                val g2d = bi.createGraphics()
                try {
                    configurarCalidadGraphics(g2d)
                    g2d.background = bgColor
                    g2d.color = bgColor
                    g2d.fillRect(0, 0, anchoPx, altoPx)
                    sesion.renderer.renderPageToGraphics(idx, g2d, escalaX, escalaY)
                } finally {
                    g2d.dispose()
                }
                return bufferedImageASkiaImage(bi)
            }
        }
        return null
    }

    /**
     * Devuelve el preview rápido ya cacheado de una página PDF (sin bloquear el hilo UI).
     * Se usa como respaldo instantáneo en `LienzoDesktop` mientras cargan las teselas `512 × 512 px`.
     */
    fun obtenerPreviewRapidoCacheado(
        archivoPdf: File,
        pageNo: Int,
        modoNoche: Boolean,
    ): Image? {
        if (!archivoPdf.isFile) return null
        val clave = ClavePreviewRapido(rutaClave(archivoPdf), archivoPdf.lastModified(), pageNo, modoNoche)
        synchronized(previewsLock) {
            val img = previewsRapidos[clave]
            return if (img != null && !img.isClosed) img else null
        }
    }

    /**
     * Asegura en segundo plano que exista un preview rápido de página completa (`<= 640 px`)
     * para evitar parpadeo en futuros saltos de zoom.
     */
    fun asegurarPreviewRapido(
        archivoPdf: File,
        pageNo: Int,
        anchoPagPt: Float,
        altoPagPt: Float,
        modoNoche: Boolean,
    ): Image? {
        obtenerPreviewRapidoCacheado(archivoPdf, pageNo, modoNoche)?.let { return it }
        val escala = LADO_PREVIEW_RAPIDO_PX.toFloat() / max(1f, max(anchoPagPt, altoPagPt))
        val wPx = max(48, (anchoPagPt * escala).roundToInt())
        val hPx = max(48, (altoPagPt * escala).roundToInt())
        val img = renderizarPaginaCompleta(archivoPdf, pageNo, wPx, hPx, modoNoche) ?: return null
        val clave = ClavePreviewRapido(rutaClave(archivoPdf), archivoPdf.lastModified(), pageNo, modoNoche)
        synchronized(previewsLock) {
            val previo = previewsRapidos.put(clave, img)
            if (previo != null && previo !== img) {
                try {
                    previo.close()
                } catch (_: Throwable) {
                }
            }
        }
        return img
    }

    /** Cierra la sesión abierta de un PDF concreto (útil antes de reemplazar o borrar el archivo). */
    fun cerrarArchivo(archivoPdf: File) {
        val key = rutaClave(archivoPdf)
        synchronized(sesionesLock) {
            sesiones.remove(key)?.cerrarSeguro()
        }
        synchronized(previewsLock) {
            val it = previewsRapidos.entries.iterator()
            while (it.hasNext()) {
                val (k, img) = it.next()
                if (k.rutaCanonica == key) {
                    try {
                        img.close()
                    } catch (_: Throwable) {
                    }
                    it.remove()
                }
            }
        }
    }

    /** Libera todas las sesiones `PDDocument` abiertas y la caché de previews rápidos. */
    fun liberarTodo() {
        synchronized(sesionesLock) {
            sesiones.values.forEach { it.cerrarSeguro() }
            sesiones.clear()
        }
        synchronized(previewsLock) {
            previewsRapidos.values.forEach {
                try {
                    it.close()
                } catch (_: Throwable) {
                }
            }
            previewsRapidos.clear()
        }
    }

    internal fun bufferedImageASkiaImage(bi: BufferedImage): Image {
        val w = bi.width
        val h = bi.height
        val pixels = (bi.raster.dataBuffer as? DataBufferInt)?.data
            ?: IntArray(w * h).also { bi.getRGB(0, 0, w, h, it, 0, w) }
        val esOpaco = bi.type == BufferedImage.TYPE_INT_RGB
        val bytes = ByteArray(w * h * 4)
        var out = 0
        for (i in 0 until w * h) {
            val argb = pixels[i]
            // Skia ColorType.BGRA_8888 recibe bytes en orden [B, G, R, A]
            bytes[out++] = (argb and 0xFF).toByte()
            bytes[out++] = ((argb ushr 8) and 0xFF).toByte()
            bytes[out++] = ((argb ushr 16) and 0xFF).toByte()
            bytes[out++] = if (esOpaco) 0xFF.toByte() else ((argb ushr 24) and 0xFF).toByte()
        }
        val info = ImageInfo(
            w,
            h,
            ColorType.BGRA_8888,
            if (esOpaco) ColorAlphaType.OPAQUE else ColorAlphaType.PREMUL,
        )
        return Image.makeRaster(info, bytes, w * 4)
    }

    private fun obtenerOCrearSesion(archivoPdf: File): SesionPdf? {
        val key = rutaClave(archivoPdf)
        val mtime = archivoPdf.lastModified()
        val len = archivoPdf.length()
        synchronized(sesionesLock) {
            val existente = sesiones[key]
            if (existente != null && !existente.cerrada && existente.lastModified == mtime && existente.length == len) {
                return existente
            }
            if (existente != null) {
                sesiones.remove(key)
                existente.cerrarSeguro()
            }
            return try {
                val doc = PDDocument.load(archivoPdf)
                val renderer = PDFRenderer(doc).apply {
                    isSubsamplingAllowed = true
                }
                val nueva = SesionPdf(key, mtime, len, doc, renderer)
                sesiones[key] = nueva
                nueva
            } catch (_: Throwable) {
                null
            }
        }
    }

    private fun configurarCalidadGraphics(g2d: java.awt.Graphics2D) {
        g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g2d.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g2d.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        g2d.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON)
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
    }

    private fun colorFondoPapelPdf(modoNoche: Boolean): Color =
        if (modoNoche) Color(0xFA, 0xF8, 0xF4) else Color.WHITE

    private fun rutaClave(archivo: File): String = try {
        archivo.canonicalPath
    } catch (_: Throwable) {
        archivo.absolutePath
    }
}
