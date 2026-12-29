package com.conexion.apuntes.desktop.documento

import com.conexion.apuntes.desktop.lienzo.MotorTrazoSkia
import com.conexion.apuntes.desktop.lienzo.RenderizadorFondoSkia
import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.FondoPagina
import com.conexion.apuntes.documento.RectanguloPt
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Genera el `<preview>` PNG de página 1 sobre Skia al guardar `.xopp`,
 * compatible 1:1 con Xournal++ 1.3.8, Android y la Biblioteca Windows.
 */
object RenderizadorPreviewDesktop {

    /** Renderiza la primera página de [documento] a PNG (`anchoMaxPx = 420` por defecto). */
    fun generarPreviewPng(
        documento: Documento,
        anchoMaxPx: Int = 420,
    ): ByteArray? {
        val pagina = documento.paginas.firstOrNull() ?: return null
        if (pagina.width <= 1f || pagina.height <= 1f) return null

        val escala = anchoMaxPx.toFloat() / max(pagina.width, pagina.height)
        val wPx = max(32, (pagina.width * escala).roundToInt())
        val hPx = max(32, (pagina.height * escala).roundToInt())

        val surface = Surface.makeRasterN32Premul(wPx, hPx)
        return try {
            val canvas = surface.canvas
            canvas.save()
            canvas.scale(escala, escala)

            val region = RectanguloPt(0f, 0f, pagina.width, pagina.height)
            val colorPapel = when (val f = pagina.fondo) {
                is FondoPagina.Solido -> RenderizadorFondoSkia.resolverColorPapelVisual(f.colorArgb, modoNoche = false)
                else -> RenderizadorFondoSkia.COLOR_PAPEL_CALIDO_ARGB
            }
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
                else -> {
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
