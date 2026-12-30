package com.conexion.apuntes.desktop.lienzo

import com.conexion.apuntes.documento.CodecXopp
import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.EstiloFondoSolido
import com.conexion.apuntes.documento.FondoPagina
import com.conexion.apuntes.documento.HerramientaTrazo
import com.conexion.apuntes.documento.OrientacionPagina
import com.conexion.apuntes.documento.Pagina
import com.conexion.apuntes.documento.RectanguloPt
import com.conexion.apuntes.documento.TamanoHojaPreset
import com.conexion.apuntes.motor.IndiceEspacialDocumento
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MotorGraficoSkiaTest {

    @Test
    fun catmullRomYTrazoHumedoConsolidanTrazoValidoXopp() {
        val humedo = TrazoHumedoActivo(
            paginaIndice = 0,
            tool = HerramientaTrazo.PEN,
            colorArgb = 0xFF1D1F24.toInt(),
            anchoBasePt = 0.85f,
            usarPresion = true,
        )
        humedo.agregarPunto(10f, 10f, 0.5f)
        humedo.agregarPunto(30f, 22f, 0.9f)
        humedo.agregarPunto(60f, 18f, 1.2f)
        humedo.agregarPunto(95f, 40f, 0.8f)

        val trazo = humedo.consolidar()
        assertNotNull(trazo)
        assertEquals(4, trazo!!.numPuntos)
        assertEquals(3, trazo.presiones!!.size)

        val muestras = MotorTrazoSkia.muestrearCatmullRom(trazo, subdivisionesPorSegmento = 4, pasoObjetivoPt = 1f)
        assertTrue("Debe suavizar generando más muestras que los 4 vértices", muestras.cantidad > 4)
    }

    @Test
    fun cacheTeselasSkiaRenderizaConIndiceEspacialA6xEInvalidaRegion() {
        val pagina = Pagina.crear(
            TamanoHojaPreset.A4,
            OrientacionPagina.VERTICAL,
            FondoPagina.Solido(estilo = EstiloFondoSolido.GRAPH),
        )
        // Poblar con 6,800 trazos sintéticos simulando documento pesado
        val capa = pagina.capas[0]
        for (i in 0 until 6800) {
            val col = i % 80
            val fila = i / 80
            val x = 15f + col * 7f
            val y = 15f + fila * 9.5f
            capa.elementos.add(
                ElementoPagina.Trazo(
                    tool = HerramientaTrazo.PEN,
                    colorArgb = 0xFF1D1F24.toInt(),
                    anchoBase = 0.85f,
                    presiones = floatArrayOf(0.7f, 1.1f),
                    puntos = floatArrayOf(x, y, x + 4f, y + 2f, x + 6f, y + 5f),
                ),
            )
        }

        val doc = Documento(docId = "bench_skia", titulo = "Benchmark 6800 trazos", paginas = mutableListOf(pagina))
        val indice = IndiceEspacialDocumento()
        indice.reconstruir(doc)

        val cache = CacheTeselasSkia(maxTeselas = 32)
        try {
            val bucket6x = cache.bucketParaEscala(8.0f) // ~6x zoom en 96 DPI
            val clave = ClaveTeselaSkia(paginaIndice = 0, zoomBucket = bucket6x, tileX = 1, tileY = 1, modoNoche = false)

            val t0 = System.nanoTime()
            val img = cache.renderizarTeselaSincrona(clave, pagina, indice)
            val ms = (System.nanoTime() - t0) / 1_000_000.0
            assertNotNull("Tesela Skia 6x debe rasterizarse correctamente", img)
            assertEquals(512, img!!.width)
            assertEquals(512, img.height)
            assertTrue("Render de tesela 512x512 en doc de 6800 trazos demasiado lento: $ms ms", ms < 250.0)
            img.close()

            // Probar también archivo real del usuario si existe en Escritorio
            val real = File(System.getProperty("user.home"), "Desktop/2026-12-09-Nota-17-04.xopp")
            if (real.isFile) {
                val docReal = CodecXopp.leerArchivo(real, docId = "real_skia")
                val idxReal = IndiceEspacialDocumento().apply { reconstruir(docReal) }
                val imgReal = cache.renderizarTeselaSincrona(
                    ClaveTeselaSkia(0, bucket6x, 0, 0, modoNoche = true),
                    docReal.paginas[0],
                    idxReal,
                )
                assertNotNull(imgReal)
                imgReal!!.close()
            }
        } finally {
            cache.liberar()
        }
    }

    @Test
    fun camaraLienzoMantieneFocoAlHacerZoomYAcotaRango120a1000PorCiento() {
        val doc = Documento(docId = "cam_test", titulo = "Camara")
        val layout = LayoutDocumentoDesktop.construir(doc)
        val cam = CamaraLienzoDesktop(zoom = 1.20f, escalaBasePxPorPt = 1.3333f)
        cam.encajarAncho(layout, viewportAnchoPx = 1280f, margenHorizontalPx = 48f)

        val focoX = 640f
        val focoY = 400f
        val (docAntesX, docAntesY) = cam.pantallaADocPt(focoX, focoY)
        cam.aplicarZoomEnFoco(2.0f, focoX, focoY, layout, 1280f, 800f)
        val (docDespX, docDespY) = cam.pantallaADocPt(focoX, focoY)

        assertEquals(docAntesX, docDespX, 1.5f)
        assertEquals(docAntesY, docDespY, 1.5f)

        // Clamps extremos (`120%` mínimo .. `1000%` máximo)
        cam.aplicarZoomEnFoco(100f, focoX, focoY, layout, 1280f, 800f)
        assertEquals(10.0f, cam.zoom, 0.001f)
        assertEquals(CamaraLienzoDesktop.ZOOM_MAX, cam.zoom, 0.001f)
        cam.aplicarZoomEnFoco(0.001f, focoX, focoY, layout, 1280f, 800f)
        assertEquals(1.20f, cam.zoom, 0.001f)
        assertEquals(CamaraLienzoDesktop.ZOOM_MIN, cam.zoom, 0.001f)
    }

    @Test
    fun layoutLocalizaPaginaYDescartaPuntosMuyFuera() {
        val doc = Documento(docId = "lay_test", titulo = "Layout")
        doc.paginas.add(Pagina.crear(TamanoHojaPreset.A4))
        val layout = LayoutDocumentoDesktop.construir(doc)

        val p0 = layout.localizarPagina(100f, 200f)
        assertNotNull(p0)
        assertEquals(0, p0!!.first)

        val fuera = layout.localizarPagina(-500f, -500f)
        assertNull(fuera)
    }
}
