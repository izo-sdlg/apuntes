package com.conexion.apuntes.motor

import com.conexion.apuntes.documento.Capa
import com.conexion.apuntes.documento.CodecXopp
import com.conexion.apuntes.documento.ComandoDocumento
import com.conexion.apuntes.documento.ConstantesXopp
import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.EstiloFondoSolido
import com.conexion.apuntes.documento.FondoPagina
import com.conexion.apuntes.documento.HerramientaTrazo
import com.conexion.apuntes.documento.HistorialComandos
import com.conexion.apuntes.documento.OrientacionPagina
import com.conexion.apuntes.documento.Pagina
import com.conexion.apuntes.documento.RectanguloPt
import com.conexion.apuntes.documento.TamanoHojaPreset
import com.conexion.apuntes.documento.UnidadMedida
import com.conexion.apuntes.ui.editor.EditorViewModel
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO

class PaginasFondoEImagenesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun renderizadorFondoDetectaPresetsYResuelveColoresDiaNochePdf() {
        // Todos los estilos de EstiloFondoSolido tienen al menos un preset en PLANTILLAS_PRESET
        for (estilo in EstiloFondoSolido.entries) {
            assertTrue(
                "Falta preset para $estilo",
                RenderizadorFondo.PLANTILLAS_PRESET.any { it.estilo == estilo },
            )
        }

        // Roundtrip de detección de presets con config especial (m1=-72, rm=1, bli=5)
        for (preset in RenderizadorFondo.PLANTILLAS_PRESET) {
            val fondo = FondoPagina.Solido(estilo = preset.estilo, config = preset.config)
            assertEquals(preset.id, RenderizadorFondo.detectarPreset(fondo).id)
        }

        // Resolución de color de papel Día / Noche / PDF
        assertEquals(
            RenderizadorFondo.COLOR_PAPEL_CALIDO_ARGB,
            RenderizadorFondo.resolverColorPapelVisual(ConstantesXopp.COLOR_PAPEL_BLANCO_ARGB, modoNoche = false),
        )
        assertEquals(
            RenderizadorFondo.COLOR_PAPEL_NOCHE_ARGB,
            RenderizadorFondo.resolverColorPapelVisual(ConstantesXopp.COLOR_PAPEL_BLANCO_ARGB, modoNoche = true),
        )
        assertEquals(
            ConstantesXopp.COLOR_PAPEL_BLANCO_ARGB,
            RenderizadorFondo.resolverColorPapelVisual(
                ConstantesXopp.COLOR_PAPEL_BLANCO_ARGB,
                modoNoche = true,
                paraExportacionPdf = true,
            ),
        )

        // Recoloreo automático de tinta oscura en papel blanco + modo noche y en papel oscuro en modo día
        assertTrue(RenderizadorFondo.debeRecolorearTintaOscura(FondoPagina.Solido(), modoNoche = true))
        assertFalse(RenderizadorFondo.debeRecolorearTintaOscura(FondoPagina.Solido(), modoNoche = false))
        assertTrue(
            RenderizadorFondo.debeRecolorearTintaOscura(
                FondoPagina.Solido(colorArgb = RenderizadorFondo.COLOR_PAPEL_NOCHE_ARGB),
                modoNoche = false,
            ),
        )
        assertFalse(RenderizadorFondo.debeRecolorearTintaOscura(FondoPagina.Pdf(pageNo = 1), modoNoche = true))
    }

    @Test
    fun transformadorImagenMueveYRedimensionaProporcionalmenteDentroDeLaHoja() {
        val rect = RectanguloPt(100f, 100f, 300f, 200f) // 200 × 100 pt (aspecto 2:1)
        val pagW = TamanoHojaPreset.A4.anchoVerticalPt
        val pagH = TamanoHojaPreset.A4.altoVerticalPt

        // Hit-test de las 4 esquinas, cuerpo y exterior
        assertEquals(TransformadorImagen.ManijaImagen.ESQUINA_TL, TransformadorImagen.hitTestManija(102f, 99f, rect, 12f))
        assertEquals(TransformadorImagen.ManijaImagen.ESQUINA_TR, TransformadorImagen.hitTestManija(298f, 103f, rect, 12f))
        assertEquals(TransformadorImagen.ManijaImagen.ESQUINA_BL, TransformadorImagen.hitTestManija(101f, 202f, rect, 12f))
        assertEquals(TransformadorImagen.ManijaImagen.ESQUINA_BR, TransformadorImagen.hitTestManija(304f, 198f, rect, 12f))
        assertEquals(TransformadorImagen.ManijaImagen.CUERPO, TransformadorImagen.hitTestManija(200f, 150f, rect, 12f))
        assertEquals(TransformadorImagen.ManijaImagen.NINGUNA, TransformadorImagen.hitTestManija(50f, 50f, rect, 12f))

        // Mover cuerpo y acotar a bordes de página
        val movido = TransformadorImagen.aplicarArrastre(
            rect, TransformadorImagen.ManijaImagen.CUERPO, dxPt = 50f, dyPt = 80f, anchoPagPt = pagW, altoPagPt = pagH,
        )
        assertEquals(150f, movido.left, 0.01f)
        assertEquals(180f, movido.top, 0.01f)
        assertEquals(350f, movido.right, 0.01f)
        assertEquals(280f, movido.bottom, 0.01f)

        val acotado = TransformadorImagen.aplicarArrastre(
            rect, TransformadorImagen.ManijaImagen.CUERPO, dxPt = -500f, dyPt = 2000f, anchoPagPt = pagW, altoPagPt = pagH,
        )
        assertEquals(0f, acotado.left, 0.01f)
        assertEquals(pagH - 100f, acotado.top, 0.01f)
        assertEquals(200f, acotado.right - acotado.left, 0.01f)

        // Redimensionar esquina inferior derecha (ancla en TL=(100,100), preserva aspecto 2:1)
        val agrandado = TransformadorImagen.aplicarArrastre(
            rect, TransformadorImagen.ManijaImagen.ESQUINA_BR, dxPt = 100f, dyPt = 20f, anchoPagPt = pagW, altoPagPt = pagH,
        )
        assertEquals(100f, agrandado.left, 0.01f)
        assertEquals(100f, agrandado.top, 0.01f)
        assertEquals(300f, agrandado.right - agrandado.left, 0.1f)
        assertEquals(150f, agrandado.bottom - agrandado.top, 0.1f)

        // Redimensionar esquina superior izquierda (ancla en BR=(300,200))
        val reducido = TransformadorImagen.aplicarArrastre(
            rect, TransformadorImagen.ManijaImagen.ESQUINA_TL, dxPt = 100f, dyPt = 50f, anchoPagPt = pagW, altoPagPt = pagH,
        )
        assertEquals(300f, reducido.right, 0.01f)
        assertEquals(200f, reducido.bottom, 0.01f)
        val wRed = reducido.right - reducido.left
        val hRed = reducido.bottom - reducido.top
        assertEquals(2.0f, wRed / hRed, 0.02f)

        // Rectángulo inicial centrado preserva aspecto
        val rectInit = EditorViewModel.calcularRectImagenInicialPt(pagW, pagH, 1600, 800)
        assertEquals(2.0f, (rectInit.right - rectInit.left) / (rectInit.bottom - rectInit.top), 0.02f)
        assertTrue(rectInit.left > 0f && rectInit.right < pagW)
    }

    @Test
    fun historialComandosGestionaPaginasMultiplesEImagenesConUndoRedo() {
        val doc = Documento(docId = "f36-pags", titulo = "Multipágina")
        val hist = HistorialComandos()

        // Añadir página 2 (A3 horizontal, lined margen derecho)
        val dimA3H = TamanoHojaPreset.A3.dimensiones(OrientacionPagina.HORIZONTAL)
        val pag2 = Pagina(
            width = dimA3H.anchoPt,
            height = dimA3H.altoPt,
            fondo = FondoPagina.Solido(
                colorArgb = 0xFFFFF8D6.toInt(),
                estilo = EstiloFondoSolido.LINED,
                config = ConstantesXopp.CONFIG_MARGEN_DERECHO,
            ),
        )
        val efAdd = hist.ejecutar(doc, ComandoDocumento.AgregarPagina(1, pag2))
        assertTrue(efAdd.requiereReconstruirLayout)
        assertTrue(efAdd.requiereInvalidarTodasLasPaginas)
        assertEquals(2, doc.cantidadPaginas)

        // Aplicar cambio a todas las páginas en un único paso atómico
        val cambios = doc.paginas.mapIndexed { idx, p ->
            ComandoDocumento.ActualizarPagina(
                indice = idx,
                widthAnterior = p.width,
                heightAnterior = p.height,
                fondoAnterior = p.fondo.copiarProfundo(),
                widthNuevo = TamanoHojaPreset.CARTA.anchoVerticalPt,
                heightNuevo = TamanoHojaPreset.CARTA.altoVerticalPt,
                fondoNuevo = FondoPagina.Solido(estilo = EstiloFondoSolido.DOTTED),
            )
        }
        val efBatch = hist.ejecutar(doc, ComandoDocumento.ActualizarMultiplesPaginas(cambios))
        assertTrue(efBatch.requiereInvalidarTodasLasPaginas)
        assertTrue(doc.paginas.all { (it.fondo as FondoPagina.Solido).estilo == EstiloFondoSolido.DOTTED })

        // Undo lote restaura dimensiones y plantillas distintas de cada página
        assertNotNull(hist.deshacer(doc))
        assertEquals(TamanoHojaPreset.A4.anchoVerticalPt, doc.paginas[0].width, 0.1f)
        assertEquals(dimA3H.anchoPt, doc.paginas[1].width, 0.1f)
        assertEquals(ConstantesXopp.CONFIG_MARGEN_DERECHO, (doc.paginas[1].fondo as FondoPagina.Solido).config)

        // Eliminar página 2 y deshacer
        assertNotNull(hist.ejecutar(doc, ComandoDocumento.EliminarPagina(1, doc.paginas[1].copiarProfundo())))
        assertEquals(1, doc.cantidadPaginas)
        assertNotNull(hist.deshacer(doc))
        assertEquals(2, doc.cantidadPaginas)
    }

    @Test
    fun cuadernoMultipaginaConPlantillasTamanosEImagenExportaLimpioEnXournalpp138() {
        val pngPrueba = crearPngPrueba(48, 32)
        val rectInicial = EditorViewModel.calcularRectImagenInicialPt(
            TamanoHojaPreset.A4.anchoVerticalPt,
            TamanoHojaPreset.A4.altoVerticalPt,
            48,
            32,
        )
        val rectMovido = TransformadorImagen.aplicarArrastre(
            rectInicial,
            TransformadorImagen.ManijaImagen.ESQUINA_BR,
            dxPt = -60f,
            dyPt = -40f,
            anchoPagPt = TamanoHojaPreset.A4.anchoVerticalPt,
            altoPagPt = TamanoHojaPreset.A4.altoVerticalPt,
        )
        val img = ElementoPagina.Imagen(
            left = rectMovido.left,
            top = rectMovido.top,
            right = rectMovido.right,
            bottom = rectMovido.bottom,
            pngBytes = pngPrueba,
        )

        val dimA3H = TamanoHojaPreset.A3.dimensiones(OrientacionPagina.HORIZONTAL)
        val dimCustom = TamanoHojaPreset.personalizado(180f, 240f, UnidadMedida.MM)

        val doc = Documento(
            docId = "xopp-f36",
            titulo = "Plantillas, tamaños e imagen F3.6",
            paginas = mutableListOf(
                Pagina(
                    width = TamanoHojaPreset.A4.anchoVerticalPt,
                    height = TamanoHojaPreset.A4.altoVerticalPt,
                    fondo = FondoPagina.Solido(
                        colorArgb = 0xFFFAF8F4.toInt(),
                        estilo = EstiloFondoSolido.GRAPH,
                        config = ConstantesXopp.CONFIG_CUADRICULA_BORDE_NEGRITA_5,
                    ),
                    capas = mutableListOf(
                        Capa(
                            elementos = mutableListOf(
                                img,
                                ElementoPagina.Trazo(
                                    tool = HerramientaTrazo.PEN,
                                    colorArgb = ConstantesXopp.COLOR_TINTA_NEGRA_ARGB,
                                    anchoBase = 0.85f,
                                    puntos = floatArrayOf(60f, 80f, 300f, 80f),
                                ),
                            ),
                        ),
                    ),
                ),
                Pagina(
                    width = dimA3H.anchoPt,
                    height = dimA3H.altoPt,
                    fondo = FondoPagina.Solido(
                        colorArgb = 0xFFFFF8D6.toInt(),
                        estilo = EstiloFondoSolido.LINED,
                        config = ConstantesXopp.CONFIG_MARGEN_DERECHO,
                    ),
                ),
                Pagina(
                    width = TamanoHojaPreset.CARTA.anchoVerticalPt,
                    height = TamanoHojaPreset.CARTA.altoVerticalPt,
                    fondo = FondoPagina.Solido(estilo = EstiloFondoSolido.DOTTED),
                ),
                Pagina(
                    width = dimCustom.anchoPt,
                    height = dimCustom.altoPt,
                    fondo = FondoPagina.Solido(estilo = EstiloFondoSolido.ISOGRAPH),
                ),
            ),
        )

        val archivoXopp = File(tempFolder.root, "f36_multipagina.xopp")
        CodecXopp.escribirArchivo(doc, archivoXopp)

        // Roundtrip fiel
        val leido = CodecXopp.leerArchivo(archivoXopp, "xopp-f36")
        assertEquals(4, leido.cantidadPaginas)
        assertEquals(dimA3H.anchoPt, leido.paginas[1].width, 0.1f)
        assertEquals(dimA3H.altoPt, leido.paginas[1].height, 0.1f)
        assertEquals(ConstantesXopp.CONFIG_MARGEN_DERECHO, (leido.paginas[1].fondo as FondoPagina.Solido).config)
        assertEquals(dimCustom.anchoPt, leido.paginas[3].width, 0.2f)

        val imgLeida = leido.paginas[0].capas[0].elementos.filterIsInstance<ElementoPagina.Imagen>().first()
        assertEquals(rectMovido.left, imgLeida.left, 0.05f)
        assertEquals(rectMovido.right, imgLeida.right, 0.05f)
        assertArrayEquals(pngPrueba, imgLeida.pngBytes)

        // Validación real en Xournal++ 1.3.8 instalado en la PC
        val xournalExe = File("C:\\Program Files\\Xournal++\\bin\\xournalpp.exe")
        if (xournalExe.isFile) {
            val archivoPdf = File(tempFolder.root, "f36_exportado.pdf")
            val proc = ProcessBuilder(
                xournalExe.absolutePath,
                "-p",
                archivoPdf.absolutePath,
                archivoXopp.absolutePath,
            ).redirectErrorStream(true).start()
            val salida = proc.inputStream.bufferedReader().readText()
            val codigo = proc.waitFor()
            assertEquals("Xournal++ 1.3.8 falló al exportar F3.6:\n$salida", 0, codigo)
            assertTrue("Xournal++ no generó el PDF:\n$salida", archivoPdf.isFile && archivoPdf.length() > 1500L)
            assertFalse("Xournal++ reportó CRITICAL:\n$salida", salida.contains("CRITICAL", ignoreCase = true))
        }
    }

    private fun crearPngPrueba(w: Int, h: Int): ByteArray {
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.color = Color(0x00, 0x7A, 0xFF, 0xFF)
        g.fillRect(0, 0, w, h)
        g.color = Color(0xFA, 0xF8, 0xF4, 0xFF)
        g.fillOval(6, 4, w - 12, h - 8)
        g.dispose()
        val out = ByteArrayOutputStream()
        ImageIO.write(img, "png", out)
        return out.toByteArray()
    }
}
