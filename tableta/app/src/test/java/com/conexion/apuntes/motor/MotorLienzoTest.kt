package com.conexion.apuntes.motor

import com.conexion.apuntes.documento.CodecXopp
import com.conexion.apuntes.documento.ConstantesXopp
import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.EstiloLinea
import com.conexion.apuntes.documento.HerramientaTrazo
import com.conexion.apuntes.documento.OrientacionPagina
import com.conexion.apuntes.documento.Pagina
import com.conexion.apuntes.documento.RectanguloPt
import com.conexion.apuntes.documento.TamanoHojaPreset
import com.conexion.apuntes.documento.UnidadMedida
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

class MotorLienzoTest {

    @Test
    fun indiceEspacialRespetaOrdenZCapasVisiblesYEliminacion() {
        val indice = IndiceEspacialPagina(tamanoCeldaPt = 32f)
        val t1 = ElementoPagina.Trazo(
            puntos = floatArrayOf(10f, 10f, 90f, 90f),
            anchoBase = 1f,
            id = 101L,
        )
        val t2 = ElementoPagina.Trazo(
            puntos = floatArrayOf(20f, 20f, 80f, 80f),
            anchoBase = 1f,
            id = 102L,
        )
        val t3Capa1 = ElementoPagina.Trazo(
            puntos = floatArrayOf(15f, 15f, 75f, 75f),
            anchoBase = 1f,
            id = 103L,
        )
        val lejano = ElementoPagina.Trazo(
            puntos = floatArrayOf(400f, 700f, 450f, 720f),
            anchoBase = 1f,
            id = 104L,
        )

        indice.insertar(0, t1)
        indice.insertar(0, t2)
        indice.insertar(1, t3Capa1)
        indice.insertar(0, lejano)

        val enZona = indice.consultarRect(RectanguloPt(0f, 0f, 100f, 100f))
        assertEquals(listOf(101L, 102L, 103L), enZona.map { it.id })

        // Ocultar capa 1 excluye t3Capa1
        val soloCapa0 = indice.consultarRect(
            RectanguloPt(0f, 0f, 100f, 100f),
            capasVisibles = booleanArrayOf(true, false),
        )
        assertEquals(listOf(101L, 102L), soloCapa0.map { it.id })

        // Hit-test geométrico exacto sobre la diagonal (50, 50)
        val tocados = indice.consultarTrazosTocando(50f, 50f, radioPt = 3f)
        assertEquals(3, tocados.size)
        assertTrue(indice.consultarTrazosTocando(50f, 10f, radioPt = 2f).isEmpty())

        // Eliminar elemento y comprobar limpieza
        assertTrue(indice.eliminar(102L))
        assertFalse(indice.eliminar(102L))
        assertEquals(listOf(101L, 103L), indice.consultarRect(RectanguloPt(0f, 0f, 100f, 100f)).map { it.id })
    }

    @Test
    fun indiceEspacialEscalaEnPaginaDensaDe2500Trazos() {
        val pagina = Pagina.crear(TamanoHojaPreset.A4)
        for (i in 0 until 2500) {
            val col = i % 50
            val fila = i / 50
            val x0 = 20f + col * 11f
            val y0 = 20f + fila * 16f
            pagina.capas[0].elementos.add(
                ElementoPagina.Trazo(
                    puntos = floatArrayOf(x0, y0, x0 + 8f, y0 + 5f),
                    anchoBase = 0.85f,
                )
            )
        }

        val indice = IndiceEspacialPagina()
        val t0 = System.nanoTime()
        indice.reconstruir(pagina)
        val construccionMs = (System.nanoTime() - t0) / 1_000_000.0
        assertEquals(2500, indice.totalElementos)
        assertTrue("Reconstrucción demasiado lenta: $construccionMs ms", construccionMs < 500.0)

        // 500 consultas puntuales (simulando borrador 120 Hz durante 4 segundos)
        val t1 = System.nanoTime()
        var totalHits = 0
        for (k in 0 until 500) {
            val qx = 30f + (k * 17 % 520)
            val qy = 30f + (k * 29 % 760)
            totalHits += indice.consultarTrazosTocando(qx, qy, 4f).size
        }
        val promedioUs = (System.nanoTime() - t1) / 1_000.0 / 500.0
        assertTrue("Debería encontrar trazos en consultas densas", totalHits > 0)
        assertTrue("Hit-test promedio demasiado lento: $promedioUs us", promedioUs < 1000.0)
    }

    @Test
    fun benchmarkIndiceEspacialConArchivoRealDelUsuario6713Trazos() {
        val real = File(System.getProperty("user.home"), "Desktop/2026-12-09-Nota-17-04.xopp")
        if (!real.isFile) return

        val doc = CodecXopp.leerArchivo(real, docId = "bench_real_01")
        assertEquals(8, doc.cantidadPaginas)
        assertEquals(6713, doc.totalTrazos())

        val indiceDoc = IndiceEspacialDocumento()
        val t0 = System.nanoTime()
        indiceDoc.reconstruir(doc)
        val buildMs = (System.nanoTime() - t0) / 1_000_000.0
        assertTrue("Reconstrucción de 6,713 trazos debe ser rápida (< 500 ms), fue $buildMs ms", buildMs < 500.0)

        // Consultar tesela típica a zoom 6x (~24 × 24 pt) en cada página: devuelve solo un subconjunto minúsculo
        val t1 = System.nanoTime()
        var consultas = 0
        for (p in 0 until doc.cantidadPaginas) {
            val idxPag = indiceDoc.obtenerPagina(p)!!
            for (gx in 0 until 10) {
                for (gy in 0 until 10) {
                    val left = gx * 55f
                    val top = gy * 80f
                    idxPag.consultarRect(RectanguloPt(left, top, left + 25f, top + 25f))
                    consultas++
                }
            }
        }
        val promUs = (System.nanoTime() - t1) / 1_000.0 / consultas
        assertTrue("Consulta de tesela a 6x debe ser < 500 us, fue $promUs us", promUs < 500.0)
    }

    @Test
    fun motorTrazoCatmullRomYConstructorHumedoPreservanPresionXopp() {
        val curva = CurvaPresion.POR_DEFECTO
        val wLigera = curva.anchoEnPt(0.85f, 0.1f)
        val wFuerte = curva.anchoEnPt(0.85f, 0.95f)
        assertTrue("Mayor presión debe producir mayor ancho ($wLigera < $wFuerte)", wFuerte > wLigera)

        val builder = ConstructorTrazoHumedo(
            paginaIndice = 0,
            capaIndice = 0,
            tool = HerramientaTrazo.PEN,
            colorArgb = 0xFF1D1F24.toInt(),
            anchoBasePt = 0.85f,
            curvaPresion = curva,
        )
        assertTrue(builder.agregarPunto(10f, 20f, 0.15f))
        assertFalse("Micro-jitter < 0.20 pt se filtra", builder.agregarPunto(10.05f, 20.05f, 0.15f))
        assertTrue(builder.agregarPunto(30f, 25f, 0.55f))
        assertTrue(builder.agregarPunto(55f, 40f, 0.90f))
        assertTrue(builder.agregarPunto(80f, 35f, 0.40f))

        val segs = builder.consumirSegmentosNuevos()
        assertEquals(3, segs.size)
        assertTrue(builder.consumirSegmentosNuevos().isEmpty())

        val trazo = builder.consolidar()
        assertNotNull(trazo)
        assertEquals(4, trazo!!.numPuntos)
        assertNotNull(trazo.presiones)
        // Exactamente numPuntos - 1 anchos por segmento (estándar Xournal++ 1.3.8)
        assertEquals(3, trazo.presiones!!.size)
        assertTrue(trazo.presiones!![1] > trazo.presiones!![0])

        // Muestreo Catmull-Rom suaviza manteniendo exactamente inicio y fin
        val muestras = MotorTrazo.muestrearCatmullRom(trazo, subdivisionesPorSegmento = 4, pasoObjetivoPt = 4f)
        assertTrue("Catmull-Rom debe generar muestras intermedias", muestras.cantidad > trazo.numPuntos)
        assertEquals(10f, muestras.x(0), 0.001f)
        assertEquals(20f, muestras.y(0), 0.001f)
        assertEquals(80f, muestras.x(muestras.cantidad - 1), 0.001f)
        assertEquals(35f, muestras.y(muestras.cantidad - 1), 0.001f)
        for (i in 0 until muestras.cantidad) {
            assertTrue(muestras.x(i).isFinite() && muestras.y(i).isFinite() && muestras.ancho(i) > 0f)
        }
    }

    @Test
    fun constructorHumedoConsolidaPuntoUnicoComoTrazoValidoXopp() {
        val builder = ConstructorTrazoHumedo(paginaIndice = 0, capaIndice = 0)
        builder.agregarPunto(100f, 200f, 0.5f)
        val segs = builder.consumirSegmentosNuevos()
        assertEquals(1, segs.size)
        assertTrue(segs[0].esPrimerPunto)

        val trazo = builder.consolidar()!!
        assertEquals(2, trazo.numPuntos)
        assertEquals(1, trazo.presiones?.size)
        assertEquals(EstiloLinea.PLAIN, trazo.estiloLinea)
    }

    @Test
    fun geometriaTeselasCuantizaZoomYCalculaRangoDirtyExacto() {
        // Cualquier escala en el rango 0.25..45 px/pt elige un nivel con upscale <= 1.09x
        for (escala in listOf(0.3f, 0.8f, 1.7f, 3.46f, 6.0f, 12.5f, 20.7f, 34.6f)) {
            val idx = GeometriaTeselas.indiceNivelZoom(escala)
            val pxNivel = GeometriaTeselas.pxPorPtDeNivel(idx)
            assertTrue(
                "Para escala=$escala el nivel elegido ($pxNivel) no debe reescalar > 1.09x",
                escala / pxNivel <= 1.09f,
            )
        }

        // En A4 a zoom ~6x (22.63 px/pt), un trazo pequeño invalida solo 1-2 teselas de 512 px
        val a4 = TamanoHojaPreset.A4.dimensiones()
        val pxPorPt6x = GeometriaTeselas.pxPorPtDeNivel(GeometriaTeselas.indiceNivelZoom(20.7f))
        val (cols, filas) = GeometriaTeselas.dimensionesGrillaPagina(a4.anchoPt, a4.altoPt, pxPorPt6x)
        assertTrue("A4 a 6x debe dividirse en múltiples teselas ($cols x $filas)", cols >= 20 && filas >= 30)

        val rangoTrazo = GeometriaTeselas.rangoTeselasParaRegionPt(
            anchoPaginaPt = a4.anchoPt,
            altoPaginaPt = a4.altoPt,
            pxPorPt = pxPorPt6x,
            regionPt = RectanguloPt(100f, 200f, 112f, 210f),
        )
        val totalAfectadas = (rangoTrazo.maxTileX - rangoTrazo.minTileX + 1) *
            (rangoTrazo.maxTileY - rangoTrazo.minTileY + 1)
        assertTrue("Un trazo corto a 6x debe invalidar <= 4 teselas (fueron $totalAfectadas)", totalAfectadas <= 4)
    }

    @Test
    fun layoutMultipaginaYCamaraRespetanTamanosRealesYZoomEnFoco() {
        val doc = Documento(
            docId = "layout_mix_01",
            paginas = mutableListOf(
                Pagina.crear(TamanoHojaPreset.A4, OrientacionPagina.VERTICAL),
                Pagina.crear(TamanoHojaPreset.A1, OrientacionPagina.VERTICAL),
                Pagina.crear(TamanoHojaPreset.A5, OrientacionPagina.HORIZONTAL),
                Pagina.crearPersonalizada(20f, 14f, UnidadMedida.CM),
            ),
        )
        val layout = LayoutDocumento.calcular(doc.paginas)
        assertEquals(4, layout.marcos.size)
        assertEquals(TamanoHojaPreset.A1.anchoVerticalPt, layout.anchoMaximoPt, 0.01f)

        // Página 0 (A4) está centrada horizontalmente respecto a A1
        val m0 = layout.marcos[0]
        val centroEsperado = layout.anchoMaximoPt * 0.5f
        assertEquals(centroEsperado, (m0.leftPt + m0.rightPt) * 0.5f, 0.01f)

        // Página 1 comienza exactamente tras A4 + espaciado
        val m1 = layout.marcos[1]
        assertEquals(m0.bottomPt + LayoutDocumento.ESPACIADO_PAGINAS_PT, m1.topPt, 0.01f)
        assertEquals(0f, m1.leftPt, 0.01f)

        // Página 3 personalizada conserva exactamente 20 × 14 cm en pt
        val m3 = layout.marcos[3]
        assertEquals((20.0 * ConstantesXopp.PT_POR_CM).toFloat(), m3.widthPt, 0.05f)
        assertEquals((14.0 * ConstantesXopp.PT_POR_CM).toFloat(), m3.heightPt, 0.05f)

        // Encuadre inicial en Honor Pad 9 horizontal (2560 × 1600 @ 249 dpi -> 3.46 px/pt)
        // Respeta el límite mínimo de zoom 120% (1.20x) unificado con Windows.
        val layoutA4 = LayoutDocumento.calcular(listOf(Pagina.crear(TamanoHojaPreset.A4)))
        val camInicial = EstadoCamaraLienzo.calcularEncuadreInicial(
            layout = layoutA4,
            viewportAnchoPx = 2560,
            viewportAltoPx = 1600,
            pxPorPtBase = 3.46f,
            margenSuperiorPx = 100f,
            margenInferiorPx = 32f,
            margenHorizontalPx = 36f,
        )
        assertEquals(1.20f, EstadoCamaraLienzo.ZOOM_MIN, 0.0001f)
        assertEquals(EstadoCamaraLienzo.ZOOM_MIN, camInicial.zoom, 0.01f)

        // Encuadre inicial de A1 también respeta el piso mínimo 1.20x unificado con PC
        val layoutA1 = LayoutDocumento.calcular(listOf(Pagina.crear(TamanoHojaPreset.A1)))
        val camA1 = EstadoCamaraLienzo.calcularEncuadreInicial(
            layout = layoutA1,
            viewportAnchoPx = 2560,
            viewportAltoPx = 1600,
            pxPorPtBase = 3.46f,
            margenSuperiorPx = 100f,
            margenInferiorPx = 32f,
            margenHorizontalPx = 36f,
        )
        assertEquals(EstadoCamaraLienzo.ZOOM_MIN, camA1.zoom, 0.01f)

        // Zoom con pellizco anclado al foco mantiene invariante el punto del documento bajo los dedos
        val focoX = 1280f
        val focoY = 800f
        val camZoom2 = EstadoCamaraLienzo.aplicarZoomEnFoco(
            camara = camInicial,
            nuevoZoom = 2.5f,
            focoX = focoX,
            focoY = focoY,
            layout = layoutA4,
            viewportAnchoPx = 2560,
            viewportAltoPx = 1600,
            margenSuperiorPx = 100f,
            margenInferiorPx = 32f,
            margenHorizontalPx = 36f,
        )
        val antes = camZoom2.pantallaADocPt(focoX, focoY)
        val camZoom6 = EstadoCamaraLienzo.aplicarZoomEnFoco(
            camara = camZoom2,
            nuevoZoom = 6.0f,
            focoX = focoX,
            focoY = focoY,
            layout = layoutA4,
            viewportAnchoPx = 2560,
            viewportAltoPx = 1600,
            margenSuperiorPx = 100f,
            margenInferiorPx = 32f,
            margenHorizontalPx = 36f,
        )
        val despues = camZoom6.pantallaADocPt(focoX, focoY)
        assertTrue(abs(antes.first - despues.first) < 0.2f)
        assertTrue(abs(antes.second - despues.second) < 0.2f)

        // Límites 0.15x .. 10.0x respetados estrictamente
        val camMin = EstadoCamaraLienzo.aplicarZoomEnFoco(camZoom6, 0.01f, focoX, focoY, layoutA1, 2560, 1600, 100f, 32f, 36f)
        val camMax = EstadoCamaraLienzo.aplicarZoomEnFoco(camZoom6, 40f, focoX, focoY, layoutA4, 2560, 1600, 100f, 32f, 36f)
        assertEquals(EstadoCamaraLienzo.ZOOM_MIN, camMin.zoom, 0.0001f)
        assertEquals(EstadoCamaraLienzo.ZOOM_MAX, camMax.zoom, 0.0001f)
    }

    @Test
    fun reajusteCamaraAlRotarHonorPad9NoDesbordaHojaEnVertical() {
        val layoutA4 = LayoutDocumento.calcular(listOf(Pagina.crear(TamanoHojaPreset.A4)))
        val margenSup = 130f
        val margenInf = 40f
        val margenHor = 43f

        // 1. Inicia en Horizontal (2560 × 1600 @ 3.46 px/pt): hoja A4 cabe al 100% centrada
        val camHoriz = EstadoCamaraLienzo.calcularEncuadreInicial(
            layout = layoutA4,
            viewportAnchoPx = 2560,
            viewportAltoPx = 1600,
            pxPorPtBase = 3.46f,
            margenSuperiorPx = margenSup,
            margenInferiorPx = margenInf,
            margenHorizontalPx = margenHor,
        )

        // 2. Rotar a Vertical (1600 × 2560): respeta el límite mínimo unificado 1.20x y mantiene scroll acotado
        val camVert = EstadoCamaraLienzo.reajustarTrasCambioViewport(
            camaraActual = camHoriz,
            layout = layoutA4,
            anchoAnteriorPx = 2560,
            altoAnteriorPx = 1600,
            anchoNuevoPx = 1600,
            altoNuevoPx = 2560,
            margenSuperiorPx = margenSup,
            margenInferiorPx = margenInf,
            margenHorizontalPx = margenHor,
        )
        assertEquals(EstadoCamaraLienzo.ZOOM_MIN, camVert.zoom, 0.001f)
        assertTrue(camVert.zoom >= 1.20f)

        // 3. Si el usuario tenía zoom profundo manual (3.5x), rotar conserva ese zoom centrado
        val camZoomManual = EstadoCamaraLienzo.aplicarZoomEnFoco(
            camara = camHoriz,
            nuevoZoom = 3.5f,
            focoX = 1280f,
            focoY = 800f,
            layout = layoutA4,
            viewportAnchoPx = 2560,
            viewportAltoPx = 1600,
            margenSuperiorPx = margenSup,
            margenInferiorPx = margenInf,
            margenHorizontalPx = margenHor,
        )
        val camZoomRotada = EstadoCamaraLienzo.reajustarTrasCambioViewport(
            camaraActual = camZoomManual,
            layout = layoutA4,
            anchoAnteriorPx = 2560,
            altoAnteriorPx = 1600,
            anchoNuevoPx = 1600,
            altoNuevoPx = 2560,
            margenSuperiorPx = margenSup,
            margenInferiorPx = margenInf,
            margenHorizontalPx = margenHor,
        )
        assertEquals(3.5f, camZoomRotada.zoom, 0.01f)
    }

    @Test
    fun catmullRomNoDisparaPicosEnVAnteEsquinasAgudasDeEscrituraManuscrita() {
        // Trazo manuscrito con giro agudo > 56° seguido de curva suave (caso esquinaInicio != esquinaFin
        // que antes desalineaba t1/t3 con px0/px3 y disparaba un pico gigante en «V» / triángulo).
        val puntos = floatArrayOf(
            10f, 10f,
            20f, 10f, // esquina aguda (90°) hacia abajo
            20f, 22f, // seguido de segmento suave
            26f, 30f, // curva suave
            34f, 34f, // esquina aguda hacia arriba
            34f, 20f,
        )
        val anchos = FloatArray(puntos.size / 2) { 0.85f }
        val muestras = MotorTrazo.muestrearCatmullRomCrudo(
            puntos = puntos,
            anchosPorPunto = anchos,
            numPuntos = puntos.size / 2,
            subdivisionesMax = 6,
            pasoObjetivoPt = 0.5f,
        )

        assertTrue("Debe generar muestras suavizadas", muestras.cantidad > puntos.size / 2)
        for (i in 0 until muestras.cantidad) {
            val mx = muestras.x(i)
            val my = muestras.y(i)
            assertTrue("Muestra x=$mx fuera de rango [8..36] (pico en V detectado)", mx in 8f..36f)
            assertTrue("Muestra y=$my fuera de rango [8..36] (pico en V detectado)", my in 8f..36f)
        }

        // También preservar aristas 100 % rectas en polígonos (ej. rectángulo cerrado)
        val rect = floatArrayOf(10f, 10f, 60f, 10f, 60f, 40f, 10f, 40f, 10f, 10f)
        val mRect = MotorTrazo.muestrearCatmullRomCrudo(
            puntos = rect,
            anchosPorPunto = FloatArray(5) { 1f },
            numPuntos = 5,
            subdivisionesMax = 6,
            pasoObjetivoPt = 0.5f,
        )
        assertEquals("Aristas de rectángulo deben permanecer rectas sin nodos curvos extra", 5, mRect.cantidad)
    }
}
