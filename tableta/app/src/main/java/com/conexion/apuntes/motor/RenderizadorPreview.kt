package com.conexion.apuntes.motor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.conexion.apuntes.documento.CodecXopp
import com.conexion.apuntes.documento.ConstantesXopp
import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.FondoPagina
import com.conexion.apuntes.documento.Pagina
import com.conexion.apuntes.documento.RectanguloPt
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Renderizador real de miniaturas (`preview.png` y `<preview>` Base64 dentro de `doc.xopp`)
 * a partir de la página 1 del documento (`F3.8`).
 *
 * Dibuja fielmente en colores reales (modo Día / papel cálido para armonizar con Biblioteca,
 * Isla Apple y `escritorio.py` en Windows):
 * - Fondo vectorial (`RenderizadorFondo`), página PDF real (`PdfRenderer`) o imagen de fondo.
 * - Todas las capas visibles en orden Z: trazos vectoriales (`MotorTrazo` con presión variable,
 *   estilos discontinuos y resaltador `Multiply`), imágenes `<image>`, fórmulas `<teximage>` y
 *   cuadros `<text>`.
 */
object RenderizadorPreview {

    const val MAX_LADO_PREVIEW_PX = 480

    /**
     * Renderiza la página 1 de [documento] como PNG proporcional (`<= maxLadoPx` en el lado mayor).
     * Devuelve `null` únicamente si el documento no tiene páginas o si el entorno JVM no dispone
     * de implementación de `android.graphics.Bitmap`.
     */
    fun renderizarDocumentoPng(
        documento: Documento,
        archivoXopp: File? = null,
        archivoBgPdf: File? = null,
        maxLadoPx: Int = MAX_LADO_PREVIEW_PX,
    ): ByteArray? {
        val primera = documento.paginas.firstOrNull() ?: return null
        return renderizarPaginaPng(
            pagina = primera,
            archivoXopp = archivoXopp,
            archivoBgPdf = archivoBgPdf,
            maxLadoPx = maxLadoPx,
        )
    }

    /**
     * Calcula las dimensiones `(anchoPx, altoPx)` y la escala `pxPorPt` conservando la
     * relación de aspecto exacta de la hoja (función pura testeable en JVM).
     */
    fun calcularDimensionesPreview(
        anchoPt: Float,
        altoPt: Float,
        maxLadoPx: Int = MAX_LADO_PREVIEW_PX,
    ): Triple<Int, Int, Float> {
        val wPt = max(36f, anchoPt)
        val hPt = max(36f, altoPt)
        val mayorPt = max(wPt, hPt)
        val pxPorPt = (maxLadoPx.coerceIn(64, 1024).toFloat() / mayorPt).coerceAtLeast(0.05f)
        val anchoPx = max(64, (wPt * pxPorPt).roundToInt())
        val altoPx = max(64, (hPt * pxPorPt).roundToInt())
        return Triple(anchoPx, altoPx, pxPorPt)
    }

    fun renderizarPaginaPng(
        pagina: Pagina,
        archivoXopp: File? = null,
        archivoBgPdf: File? = null,
        maxLadoPx: Int = MAX_LADO_PREVIEW_PX,
    ): ByteArray? {
        val (anchoPx, altoPx, pxPorPt) = calcularDimensionesPreview(
            anchoPt = pagina.width,
            altoPt = pagina.height,
            maxLadoPx = maxLadoPx,
        )
        val bmp = try {
            Bitmap.createBitmap(anchoPx, altoPx, Bitmap.Config.ARGB_8888)
        } catch (_: Throwable) {
            return null
        } ?: return null

        try {
            val canvas = Canvas(bmp)

            // 1. Fondo real de la página 1 (siempre en colores claros/reales, nunca Noche Mate)
            when (val fondo = pagina.fondo) {
                is FondoPagina.Solido -> {
                    canvas.save()
                    canvas.scale(pxPorPt, pxPorPt)
                    RenderizadorFondo.dibujarFondoSolido(
                        canvas = canvas,
                        pagina = pagina,
                        fondo = fondo,
                        regionPt = RectanguloPt(0f, 0f, pagina.width, pagina.height),
                        pxPorPt = pxPorPt,
                        modoNoche = false,
                        pintarRellenoPapel = true,
                        paraExportacionPdf = false,
                    )
                    canvas.restore()
                }

                is FondoPagina.Pdf -> {
                    canvas.drawColor(RenderizadorFondo.COLOR_PAPEL_CALIDO_ARGB)
                    dibujarFondoPdf(
                        bmp = bmp,
                        fondo = fondo,
                        pagina = pagina,
                        archivoXopp = archivoXopp,
                        archivoBgPdf = archivoBgPdf,
                    )
                }

                is FondoPagina.Imagen -> {
                    canvas.drawColor(RenderizadorFondo.COLOR_PAPEL_CALIDO_ARGB)
                    dibujarFondoImagen(
                        canvas = canvas,
                        fondo = fondo,
                        anchoPx = anchoPx,
                        altoPx = altoPx,
                        archivoXopp = archivoXopp,
                    )
                }
            }

            // 2. Capas visibles en orden Z exacto
            canvas.save()
            canvas.scale(pxPorPt, pxPorPt)

            val paintStroke = Paint(Paint.ANTI_ALIAS_FLAG)
            val paintFill = Paint(Paint.ANTI_ALIAS_FLAG)
            val paintTexto = Paint(Paint.ANTI_ALIAS_FLAG)
            val paintBitmap = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val pathTemporal = Path()
            val rectDestino = RectF()
            val recolorearTintaOscura = RenderizadorFondo.debeRecolorearTintaOscura(
                fondo = pagina.fondo,
                modoNoche = false,
            )

            for (capa in pagina.capas) {
                if (!capa.visible) continue
                for (el in capa.elementos) {
                    when (el) {
                        is ElementoPagina.Trazo -> {
                            MotorTrazo.dibujarTrazo(
                                canvas = canvas,
                                trazo = el,
                                pxPorPt = max(pxPorPt, 1.25f),
                                modoNoche = false,
                                recolorearTintaOscura = recolorearTintaOscura,
                                paintStroke = paintStroke,
                                paintFill = paintFill,
                                pathTemporal = pathTemporal,
                            )
                        }

                        is ElementoPagina.Imagen -> {
                            dibujarBytesSubmuestreados(
                                canvas = canvas,
                                bytes = el.pngBytes,
                                leftPt = el.left,
                                topPt = el.top,
                                rightPt = el.right,
                                bottomPt = el.bottom,
                                pxPorPt = pxPorPt,
                                paintBitmap = paintBitmap,
                                rectDestino = rectDestino,
                            )
                        }

                        is ElementoPagina.TexImage -> {
                            dibujarBytesSubmuestreados(
                                canvas = canvas,
                                bytes = el.previewBytes,
                                leftPt = el.left,
                                topPt = el.top,
                                rightPt = el.right,
                                bottomPt = el.bottom,
                                pxPorPt = pxPorPt,
                                paintBitmap = paintBitmap,
                                rectDestino = rectDestino,
                            )
                        }

                        is ElementoPagina.Texto -> {
                            dibujarTexto(canvas, el, paintTexto, recolorearTintaOscura)
                        }
                    }
                }
            }
            canvas.restore()

            val baos = ByteArrayOutputStream(16 * 1024)
            if (!bmp.compress(Bitmap.CompressFormat.PNG, 90, baos)) {
                return null
            }
            return baos.toByteArray()
        } catch (_: Throwable) {
            return null
        } finally {
            bmp.recycle()
        }
    }

    private fun dibujarFondoPdf(
        bmp: Bitmap,
        fondo: FondoPagina.Pdf,
        pagina: Pagina,
        archivoXopp: File?,
        archivoBgPdf: File?,
    ) {
        val pdfFile = archivoBgPdf?.takeIf { it.isFile }
            ?: archivoXopp?.let { CodecXopp.resolverArchivoPdfAdjunto(it, fondo)?.takeIf { f -> f.isFile } }
            ?: archivoXopp?.let {
                File(it.parentFile ?: File("."), "${it.name}.${CodecXopp.FILENAME_PDF_ATTACH}")
                    .takeIf { f -> f.isFile }
            }
            ?: return

        try {
            ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    if (renderer.pageCount <= 0) return
                    val idx = (fondo.pageNo - 1).coerceIn(0, renderer.pageCount - 1)
                    renderer.openPage(idx).use { page ->
                        val escalaX = bmp.width.toFloat() / max(1f, page.width.toFloat())
                        val escalaY = bmp.height.toFloat() / max(1f, page.height.toFloat())
                        val matriz = Matrix().apply { postScale(escalaX, escalaY) }
                        val clip = Rect(0, 0, bmp.width, bmp.height)
                        page.render(bmp, clip, matriz, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    }
                }
            }
        } catch (_: Throwable) {
            // Mantener fondo limpio si el PDF no puede abrirse.
        }
    }

    private fun dibujarFondoImagen(
        canvas: Canvas,
        fondo: FondoPagina.Imagen,
        anchoPx: Int,
        altoPx: Int,
        archivoXopp: File?,
    ) {
        val base = archivoXopp?.parentFile
        val archivo = if (fondo.domain.equals("attach", ignoreCase = true) && archivoXopp != null) {
            File(base ?: File("."), "${archivoXopp.name}.${fondo.filename}")
        } else {
            val f = File(fondo.filename)
            if (f.isAbsolute || base == null) f else File(base, fondo.filename)
        }
        if (!archivo.isFile) return
        val bmp = decodificarArchivoSubmuestreado(archivo, anchoPx, altoPx) ?: return
        try {
            canvas.drawBitmap(
                bmp,
                null,
                RectF(0f, 0f, anchoPx.toFloat(), altoPx.toFloat()),
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG),
            )
        } finally {
            bmp.recycle()
        }
    }

    private fun dibujarBytesSubmuestreados(
        canvas: Canvas,
        bytes: ByteArray,
        leftPt: Float,
        topPt: Float,
        rightPt: Float,
        bottomPt: Float,
        pxPorPt: Float,
        paintBitmap: Paint,
        rectDestino: RectF,
    ) {
        if (bytes.isEmpty()) return
        val reqW = max(16, ((rightPt - leftPt) * pxPorPt).roundToInt())
        val reqH = max(16, ((bottomPt - topPt) * pxPorPt).roundToInt())
        val optsBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, optsBounds)
        val sample = calcularInSampleSize(optsBounds.outWidth, optsBounds.outHeight, reqW, reqH)
        val bmp = BitmapFactory.decodeByteArray(
            bytes,
            0,
            bytes.size,
            BitmapFactory.Options().apply { inSampleSize = sample },
        ) ?: return
        try {
            rectDestino.set(
                min(leftPt, rightPt),
                min(topPt, bottomPt),
                max(leftPt, rightPt),
                max(topPt, bottomPt),
            )
            canvas.drawBitmap(bmp, null, rectDestino, paintBitmap)
        } finally {
            bmp.recycle()
        }
    }

    private fun decodificarArchivoSubmuestreado(archivo: File, reqW: Int, reqH: Int): Bitmap? {
        val optsBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(archivo.absolutePath, optsBounds)
        val sample = calcularInSampleSize(optsBounds.outWidth, optsBounds.outHeight, reqW, reqH)
        return BitmapFactory.decodeFile(
            archivo.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample },
        )
    }

    private fun calcularInSampleSize(outW: Int, outH: Int, reqW: Int, reqH: Int): Int {
        var sample = 1
        if (outW > reqW * 2 || outH > reqH * 2) {
            var halfW = outW / 2
            var halfH = outH / 2
            while (halfW / sample >= reqW && halfH / sample >= reqH) {
                sample *= 2
            }
        }
        return sample.coerceAtLeast(1)
    }

    private fun dibujarTexto(
        canvas: Canvas,
        texto: ElementoPagina.Texto,
        paintTexto: Paint,
        recolorearOscuro: Boolean,
    ) {
        paintTexto.reset()
        paintTexto.isAntiAlias = true
        paintTexto.textSize = texto.size.coerceAtLeast(4f)
        paintTexto.typeface = resolverTypeface(texto.font)
        var color = texto.colorArgb
        if (recolorearOscuro) {
            val r = (color ushr 16) and 0xFF
            val g = (color ushr 8) and 0xFF
            val b = color and 0xFF
            if (0.299f * r + 0.587f * g + 0.114f * b < 48f) {
                val a = (color ushr 24) and 0xFF
                color = (a shl 24) or 0xEAE8E3
            }
        }
        paintTexto.color = color
        val fm = paintTexto.fontMetrics
        var y = texto.y - fm.ascent
        val salto = texto.size * 1.25f
        for (linea in texto.contenido.split('\n')) {
            canvas.drawText(linea, texto.x, y, paintTexto)
            y += salto
        }
    }

    private fun resolverTypeface(fontName: String): Typeface {
        val norm = fontName.lowercase(Locale.ROOT)
        val familia = when {
            norm.contains("mono") || norm.contains("courier") -> Typeface.MONOSPACE
            norm.contains("serif") && !norm.contains("sans") -> Typeface.SERIF
            else -> Typeface.SANS_SERIF
        }
        val estilo = when {
            norm.contains("bold") && (norm.contains("italic") || norm.contains("oblique")) -> Typeface.BOLD_ITALIC
            norm.contains("bold") -> Typeface.BOLD
            norm.contains("italic") || norm.contains("oblique") -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        return Typeface.create(familia, estilo)
    }
}
