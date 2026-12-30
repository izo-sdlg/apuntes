package com.conexion.apuntes.desktop.documento

import com.conexion.apuntes.desktop.lienzo.MotorTrazoSkia
import com.conexion.apuntes.desktop.lienzo.RenderizadorFondoSkia
import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.FondoPagina
import com.conexion.apuntes.documento.RectanguloPt
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Surface
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Genera el `<preview>` PNG de página 1 sobre Skia al guardar `.xopp`,
 * compatible 1:1 con Xournal++ 1.3.8, Android y la Biblioteca Windows
 * (incluyendo fondo PDF de página 1 cuando el cuaderno anota un PDF).
 */
object RenderizadorPreviewDesktop {

    /** Renderiza la primera página de [documento] a PNG (`anchoMaxPx = 420` por defecto). */
    fun generarPreviewPng(
        documento: Documento,
        anchoMaxPx: Int = 420,
        archivoBgPdf: File? = null,
        archivoXoppReferencia: File? = null,
    ): ByteArray? {
        val pagina = documento.paginas.firstOrNull() ?: return null
        if (pagina.width <= 1f || pagina.height <= 1f) return null

        val escala = anchoMaxPx.toFloat() / max(pagina.width, pagina.height)
        val wPx = max(32, (pagina.width * escala).roundToInt())
        val hPx = max(32, (pagina.height * escala).roundToInt())

        val surface = Surface.makeRasterN32Premul(wPx, hPx)
        return try {
            val canvas = surface.canvas
            val colorPapel = when (val f = pagina.fondo) {
                is FondoPagina.Solido -> RenderizadorFondoSkia.resolverColorPapelVisual(f.colorArgb, modoNoche = false)
                is FondoPagina.Pdf -> 0xFFFFFFFF.toInt()
                else -> RenderizadorFondoSkia.COLOR_PAPEL_CALIDO_ARGB
            }

            // Si la página 1 es PDF, pintar primero el fondo PDF nítido en espacio píxel exacto
            var pdfPintado = false
            val fondoPdf = pagina.fondo as? FondoPagina.Pdf
            if (fondoPdf != null) {
                val pdfFile = RenderizadorPdfDesktop.resolverPdfParaFondo(
                    fondo = fondoPdf,
                    archivoBgPdf = archivoBgPdf,
                    archivoXoppReferencia = archivoXoppReferencia,
                )
                if (pdfFile != null) {
                    val imgPdf = RenderizadorPdfDesktop.renderizarPaginaCompleta(
                        archivoPdf = pdfFile,
                        pageNo = fondoPdf.pageNo,
                        anchoPx = wPx,
                        altoPx = hPx,
                        modoNoche = false,
                    )
                    if (imgPdf != null) {
                        try {
                            val srcPdf = Rect.makeWH(imgPdf.width.toFloat(), imgPdf.height.toFloat())
                            canvas.drawImageRect(imgPdf, srcPdf, Rect.makeLTRB(0f, 0f, wPx.toFloat(), hPx.toFloat()), SamplingMode.MITCHELL, null, true)
                            pdfPintado = true
                        } finally {
                            imgPdf.close()
                        }
                    }
                }
            }

            canvas.save()
            canvas.scale(escala, escala)

            val region = RectanguloPt(0f, 0f, pagina.width, pagina.height)
            when (val f = pagina.fondo) {
                is FondoPagina.Solido -> RenderizadorFondoSkia.dibujarFondoSolido(
                    canvas = canvas,
                    pagina = pagina,
                    fondo = f,
                    regionPt = region,
                    pxPorPt = escala,
                    modoNoche = false,
                    pintarRellenoPapel = true,
                )
                else -> if (!pdfPintado) {
                    Paint().use { p ->
                        p.color = colorPapel
                        canvas.drawRect(Rect.makeLTRB(0f, 0f, pagina.width, pagina.height), p)
                    }
                }
            }

            for (capa in pagina.capas) {
                if (!capa.visible) continue
                for (el in capa.elementos) {
                    MotorTrazoSkia.dibujarElemento(
                        canvas = canvas,
                        elemento = el,
                        pxPorPt = escala,
                        modoNoche = false,
                        recolorearTintaOscura = false,
                        colorPapelVisualArgb = colorPapel,
                    )
                }
            }

            canvas.restore()
            surface.makeImageSnapshot().use { img ->
                img.encodeToData(EncodedImageFormat.PNG)?.bytes
            }
        } finally {
            surface.close()
        }
    }
}
