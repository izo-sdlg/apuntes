package com.conexion.apuntes.motor

import com.conexion.apuntes.documento.Capa
import com.conexion.apuntes.documento.CodecXopp
import com.conexion.apuntes.documento.ConstantesXopp
import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.Pagina
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.round
import kotlin.math.sin

class MotorInstrumentosTest {

    @Test
    fun reglaRectaSoportaMoverRotarSnap15AlargarYCerrarDirecto() {
        val motor = MotorInstrumentos()
        val pxPorPt = 4.15f // Honor Pad 9 a zoom 1.20x
        val densidad = 1.80f

        motor.seleccionarInstrumento(InstrumentoGeometrico.REGLA, 300f, 320f, 600f, 380f)
        assertEquals(InstrumentoGeometrico.REGLA, motor.instrumentoActivo)

        // 1. Mover cuerpo
        assertEquals(AccionInstrumento.MOVER, motor.hitTest(300f, 320f, pxPorPt, densidad))
        assertTrue(motor.iniciarInteraccion(300f, 320f, pxPorPt, densidad))
        assertTrue(motor.estaManipulando)
        assertTrue(motor.moverInteraccion(345f, 365f))
        motor.finalizarInteraccion()
        assertFalse(motor.estaManipulando)
        assertEquals(345f, motor.regla.cxPt, 0.5f)
        assertEquals(365f, motor.regla.cyPt, 0.5f)

        // 2. Rotación con imán ±3.8° cada 15° (activo vs desactivado)
        motor.imanAngulos = true
        assertEquals(15f, motor.snapAngulo(11.5f), 0.01f)
        assertEquals(15f, motor.snapAngulo(18.5f), 0.01f)
        assertEquals(45f, motor.snapAngulo(43.2f), 0.01f)
        assertEquals(22f, motor.snapAngulo(22.1f), 0.01f)
        assertEquals(-30f, motor.snapAngulo(-27.0f), 0.01f)

        motor.imanAngulos = false
        assertEquals(13f, motor.snapAngulo(13.2f), 0.01f)
        motor.imanAngulos = true

        // Hit-test manija circular ↻ a 42 dp del borde derecho
        val g = motor.geometriaRegla(motor.regla, pxPorPt, densidad)
        val rotX = motor.regla.cxPt + g.knobRotarXPt
        assertEquals(AccionInstrumento.ROTAR, motor.hitTest(rotX, motor.regla.cyPt, pxPorPt, densidad))
        assertTrue(motor.iniciarInteraccion(rotX, motor.regla.cyPt, pxPorPt, densidad))
        // Girar ~31° -> imanta a 30°
        val rad31 = Math.toRadians(31.0)
        assertTrue(
            motor.moverInteraccion(
                motor.regla.cxPt + cos(rad31).toFloat() * g.knobRotarXPt,
                motor.regla.cyPt + sin(rad31).toFloat() * g.knobRotarXPt,
            ),
        )
        motor.finalizarInteraccion()
        assertEquals(30f, motor.regla.anguloGrados, 0.01f)

        // Volver a 0° para probar alargamiento en extremos | izquierdo y derecho
        motor.seleccionarInstrumento(InstrumentoGeometrico.REGLA, 300f, 320f, alternarSiMismo = false)
        // Resetear ángulo girando de 30° a 0°
        val g2 = motor.geometriaRegla(motor.regla, pxPorPt, densidad)
        val (rxIni, ryIni) = motor.aGlobal(g2.knobRotarXPt, 0f, motor.regla.cxPt, motor.regla.cyPt, motor.regla.anguloGrados)
        assertTrue(motor.iniciarInteraccion(rxIni, ryIni, pxPorPt, densidad))
        assertTrue(motor.moverInteraccion(motor.regla.cxPt + g2.knobRotarXPt, motor.regla.cyPt))
        motor.finalizarInteraccion()
        assertEquals(0f, motor.regla.anguloGrados, 0.01f)

        val largoAntes = motor.regla.largoPt
        val derX = motor.regla.cxPt + largoAntes * 0.5f
        assertEquals(AccionInstrumento.ALARGAR_DER, motor.hitTest(derX, motor.regla.cyPt, pxPorPt, densidad))
        assertTrue(motor.iniciarInteraccion(derX, motor.regla.cyPt, pxPorPt, densidad))
        assertTrue(motor.moverInteraccion(derX + 55f, motor.regla.cyPt))
        motor.finalizarInteraccion()
        assertEquals(largoAntes + 110f, motor.regla.largoPt, 1.0f)

        val izqX = motor.regla.cxPt - motor.regla.largoPt * 0.5f
        assertEquals(AccionInstrumento.ALARGAR_IZQ, motor.hitTest(izqX, motor.regla.cyPt, pxPorPt, densidad))
        assertTrue(motor.iniciarInteraccion(izqX, motor.regla.cyPt, pxPorPt, densidad))
        assertTrue(motor.moverInteraccion(izqX + 40f, motor.regla.cyPt))
        motor.finalizarInteraccion()
        assertTrue("La regla debe haberse acortado desde la izquierda", motor.regla.largoPt < largoAntes + 60f)

        // 4. Botón cerrar × integrado cierra el instrumento sin barras externas
        val gFin = motor.geometriaRegla(motor.regla, pxPorPt, densidad)
        val cerrarX = motor.regla.cxPt + gFin.knobCerrarXPt
        assertEquals(AccionInstrumento.CERRAR, motor.hitTest(cerrarX, motor.regla.cyPt, pxPorPt, densidad))
        assertTrue(motor.iniciarInteraccion(cerrarX, motor.regla.cyPt, pxPorPt, densidad))
        assertEquals(InstrumentoGeometrico.NINGUNO, motor.instrumentoActivo)
    }

    @Test
    fun reglaImantaTrazosEnFiloSuperiorEInferiorYMideLongitudEnCm() {
        val motor = MotorInstrumentos()
        val pxPorPt = 4.15f
        val densidad = 1.80f
        motor.seleccionarInstrumento(InstrumentoGeometrico.REGLA, 300f, 320f, 600f, 380f)
        val r = motor.regla
        val ySup = r.cyPt - r.altoPt * 0.5f
        val yInf = r.cyPt + r.altoPt * 0.5f

        // Trazar a 5 dp (~2.2 pt) por encima del filo superior (< 18 dp)
        val pIni = motor.iniciarTrazoGuiado(r.cxPt - 60f, ySup - 4f, pxPorPt, densidad)
        assertEquals(ModoImanTrazo.REGLA_SUP, pIni.modo)
        assertEquals(ySup, pIni.docYPt, 0.05f)
        assertTrue(motor.esTrazoLineaRectaGuiada)

        // Avanzar exactamente 5.0 cm (141.732 pt) con temblor vertical
        val largo5CmPt = (5.0 * ConstantesXopp.PT_POR_CM).toFloat()
        val pts = motor.avanzarTrazoGuiado(r.cxPt - 60f + largo5CmPt, ySup - 9f, pxPorPt, densidad)
        assertEquals(1, pts.size)
        assertEquals(ySup, pts[0].second, 0.05f)
        assertNotNull(motor.medidaEnVivo)
        assertEquals("5.0 cm", motor.medidaEnVivo!!.texto)

        // Consolidar vía ConstructorTrazoHumedo -> exactamente 2 puntos rectos sin presión
        val builder = ConstructorTrazoHumedo(paginaIndice = 0, capaIndice = 0, anchoBasePt = 0.85f)
        val (ix, iy) = motor.inicioLineaRectaDocPt()
        builder.fijarLineaRecta(ix, iy, pts[0].first, pts[0].second)
        val trazo = builder.consolidar()!!
        assertEquals(2, trazo.numPuntos)
        assertNull("La recta técnica de regla debe consolidarse con grosor uniforme", trazo.presiones)
        assertEquals(largo5CmPt, hypot(trazo.x(1) - trazo.x(0), trazo.y(1) - trazo.y(0)), 0.1f)

        motor.limpiarTrazoGuiado()
        assertNull(motor.medidaEnVivo)

        // Filo inferior también imanta
        val pInf = motor.iniciarTrazoGuiado(r.cxPt - 20f, yInf + 5f, pxPorPt, densidad)
        assertEquals(ModoImanTrazo.REGLA_INF, pInf.modo)
        assertEquals(yInf, pInf.docYPt, 0.05f)
    }

    @Test
    fun escuadraEscalaTrazaHipotenusaCatetosYLineaRadial90Grados() {
        val motor = MotorInstrumentos()
        val pxPorPt = 4.15f
        val densidad = 1.80f
        motor.seleccionarInstrumento(InstrumentoGeometrico.ESCUADRA, 300f, 320f, 600f, 380f)
        val sAntes = motor.escuadra

        // 1. Escalar desde vértice inferior ↕ mantiene base = 2 * alto
        val g = motor.geometriaEscuadra(sAntes, pxPorPt, densidad)
        val vertY = sAntes.cyPt + g.knobEscalarYPt
        assertEquals(AccionInstrumento.ESCALAR, motor.hitTest(sAntes.cxPt, vertY, pxPorPt, densidad))
        assertTrue(motor.iniciarInteraccion(sAntes.cxPt, vertY, pxPorPt, densidad))
        assertTrue(motor.moverInteraccion(sAntes.cxPt, sAntes.cyPt + sAntes.altoPt + 35f))
        motor.finalizarInteraccion()
        assertTrue(motor.escuadra.altoPt > sAntes.altoPt + 20f)
        assertEquals(motor.escuadra.altoPt * 2f, motor.escuadra.basePt, 0.05f)

        // 2. Trazar en hipotenusa lejos del origen 0
        val s = motor.escuadra
        val pHip = motor.iniciarTrazoGuiado(s.cxPt - 50f, s.cyPt - 3f, pxPorPt, densidad)
        assertEquals(ModoImanTrazo.ESCUADRA_HIPOTENUSA, pHip.modo)
        val finHip = motor.avanzarTrazoGuiado(s.cxPt + 40f, s.cyPt - 8f, pxPorPt, densidad)
        assertEquals(s.cyPt, finHip.last().second, 0.05f)
        motor.limpiarTrazoGuiado()

        // 3. Trazar línea radial 90° (`createRadialStroke`) partiendo del origen `0` hacia perpendicular
        val pRadIni = motor.iniciarTrazoGuiado(s.cxPt + 1f, s.cyPt - 1f, pxPorPt, densidad)
        assertEquals(ModoImanTrazo.ESCUADRA_HIPOTENUSA, pRadIni.modo)
        val largo3Cm = (3.0 * ConstantesXopp.PT_POR_CM).toFloat()
        val pRadFin = motor.avanzarTrazoGuiado(s.cxPt + 2f, s.cyPt - largo3Cm, pxPorPt, densidad)
        assertEquals(ModoImanTrazo.ESCUADRA_RADIAL_90, motor.modoTrazoGuiado)
        assertTrue(motor.esTrazoLineaRectaGuiada)
        assertEquals(s.cxPt, motor.inicioLineaRectaDocPt().first, 0.05f)
        assertEquals(s.cyPt, motor.inicioLineaRectaDocPt().second, 0.05f)
        assertEquals(s.cxPt, pRadFin.last().first, 0.05f)
        assertEquals(s.cyPt - largo3Cm, pRadFin.last().second, 0.05f)
        assertNotNull(motor.medidaEnVivo)
        assertTrue(
            "La píldora radial debe indicar 90°, fue '${motor.medidaEnVivo!!.texto}'",
            motor.medidaEnVivo!!.texto.contains("90°"),
        )
        motor.limpiarTrazoGuiado()

        // 4. Cateto izquierdo y cateto derecho también imantan
        val midIzqX = s.cxPt - s.basePt * 0.25f
        val midIzqY = s.cyPt + s.altoPt * 0.5f
        val pCatIzq = motor.iniciarTrazoGuiado(midIzqX - 3f, midIzqY + 3f, pxPorPt, densidad)
        assertEquals(ModoImanTrazo.ESCUADRA_CATETO_IZQ, pCatIzq.modo)
        motor.limpiarTrazoGuiado()

        val midDerX = s.cxPt + s.basePt * 0.25f
        val midDerY = s.cyPt + s.altoPt * 0.5f
        val pCatDer = motor.iniciarTrazoGuiado(midDerX + 3f, midDerY + 3f, pxPorPt, densidad)
        assertEquals(ModoImanTrazo.ESCUADRA_CATETO_DER, pCatDer.modo)
        motor.limpiarTrazoGuiado()
    }

    @Test
    fun compasAjustaRadioTrazaArcoYCirculoCompleto360ConRadioExacto() {
        val motor = MotorInstrumentos()
        val pxPorPt = 4.15f
        val densidad = 1.80f
        motor.seleccionarInstrumento(InstrumentoGeometrico.COMPAS, 300f, 340f, 600f, 380f)

        // 1. Mover pin central ⊕
        assertEquals(AccionInstrumento.MOVER, motor.hitTest(300f, 340f, pxPorPt, densidad))
        assertTrue(motor.iniciarInteraccion(300f, 340f, pxPorPt, densidad))
        assertTrue(motor.moverInteraccion(310f, 350f))
        motor.finalizarInteraccion()
        assertEquals(310f, motor.compas.cxPt, 0.2f)
        assertEquals(350f, motor.compas.cyPt, 0.2f)

        // 2. Ajustar radio con manija azul ↔ a exactamente 4.0 cm
        val g = motor.geometriaCompas(motor.compas, pxPorPt, densidad)
        assertEquals(AccionInstrumento.RADIO, motor.hitTest(g.hxPt, g.hyPt, pxPorPt, densidad))
        val radio4Cm = (4.0 * ConstantesXopp.PT_POR_CM).toFloat()
        assertTrue(motor.iniciarInteraccion(g.hxPt, g.hyPt, pxPorPt, densidad))
        assertTrue(motor.moverInteraccion(motor.compas.cxPt + radio4Cm, motor.compas.cyPt))
        motor.finalizarInteraccion()
        assertEquals(radio4Cm, motor.compas.radioPt, 0.2f)

        // 3. Trazar círculo completo (0° -> 360°) pasando por cuadrantes sin sobre-barrido
        val c = motor.compas
        val pIni = motor.iniciarTrazoGuiado(c.cxPt + c.radioPt + 3f, c.cyPt, pxPorPt, densidad)
        assertEquals(ModoImanTrazo.COMPAS_ARO, pIni.modo)
        assertFalse(motor.esTrazoLineaRectaGuiada)

        val builder = ConstructorTrazoHumedo(paginaIndice = 0, capaIndice = 0, anchoBasePt = 0.85f)
        builder.agregarPuntoExacto(pIni.docXPt, pIni.docYPt)

        for (deg in 30..420 step 30) {
            val rad = Math.toRadians(deg.toDouble())
            val pts = motor.avanzarTrazoGuiado(
                c.cxPt + cos(rad).toFloat() * (c.radioPt + 2f),
                c.cyPt + sin(rad).toFloat() * (c.radioPt + 2f),
                pxPorPt,
                densidad,
            )
            for ((x, y) in pts) {
                builder.agregarPuntoExacto(x, y)
            }
        }
        assertEquals("360°", motor.medidaEnVivo?.texto)

        val trazoCirculo = builder.consolidar()!!
        assertTrue("El círculo 360° debe tener >= 100 vértices suaves", trazoCirculo.numPuntos >= 100)
        for (i in 0 until trazoCirculo.numPuntos) {
            val dist = hypot(trazoCirculo.x(i) - c.cxPt, trazoCirculo.y(i) - c.cyPt)
            assertTrue("Punto $i fuera del radio exacto ($dist vs ${c.radioPt})", abs(dist - c.radioPt) < 0.25f)
        }
        // El punto final debe cerrar limpiamente sobre el inicio
        assertTrue(
            hypot(trazoCirculo.x(trazoCirculo.numPuntos - 1) - trazoCirculo.x(0), trazoCirculo.y(trazoCirculo.numPuntos - 1) - trazoCirculo.y(0)) < 0.5f,
        )
    }

    @Test
    fun multitactilDosDedosTrasladaRotaYRedimensionaLosTresInstrumentos() {
        val motor = MotorInstrumentos()
        val pxPorPt = 4.15f
        val densidad = 1.80f

        // 1. Regla: 2 dedos sobre el cuerpo detectados; 2 dedos lejos en papel ignorados
        motor.seleccionarInstrumento(InstrumentoGeometrico.REGLA, 300f, 320f, 600f, 380f)
        assertTrue(motor.dosDedosSobreInstrumento(260f, 320f, 340f, 320f, pxPorPt, densidad))
        assertFalse(motor.dosDedosSobreInstrumento(50f, 50f, 120f, 80f, pxPorPt, densidad))

        val largo0 = motor.regla.largoPt
        assertTrue(motor.iniciarMultitouch(250f, 320f, 350f, 320f))
        // Trasladar +40,+20, girar 45° y estirar distancia de 100 pt a 140 pt
        val cos45 = cos(Math.toRadians(45.0)).toFloat()
        val sin45 = sin(Math.toRadians(45.0)).toFloat()
        val midX = 340f
        val midY = 340f
        val halfDist = 70f
        assertTrue(
            motor.moverMultitouch(
                midX - cos45 * halfDist,
                midY - sin45 * halfDist,
                midX + cos45 * halfDist,
                midY + sin45 * halfDist,
                pxPorPt,
                densidad,
            ),
        )
        motor.finalizarMultitouch()
        assertEquals(340f, motor.regla.cxPt, 1.0f)
        assertEquals(340f, motor.regla.cyPt, 1.0f)
        assertEquals(45f, motor.regla.anguloGrados, 0.5f)
        assertEquals(largo0 * 1.4f, motor.regla.largoPt, 2.0f)

        // 2. Escuadra: 2 dedos escalan proporcionalmente y rotan a 90°
        motor.seleccionarInstrumento(InstrumentoGeometrico.ESCUADRA, 300f, 300f, 600f, 380f)
        val alto0 = motor.escuadra.altoPt
        assertTrue(motor.dosDedosSobreInstrumento(270f, 330f, 330f, 330f, pxPorPt, densidad))
        assertTrue(motor.iniciarMultitouch(260f, 330f, 340f, 330f))
        // Rotar 90° y ampliar distancia de 80 pt a 120 pt (1.5x)
        assertTrue(motor.moverMultitouch(300f, 270f, 300f, 390f, pxPorPt, densidad))
        motor.finalizarMultitouch()
        assertEquals(90f, motor.escuadra.anguloGrados, 0.5f)
        assertEquals(alto0 * 1.5f, motor.escuadra.altoPt, 2.0f)
        assertEquals(motor.escuadra.altoPt * 2f, motor.escuadra.basePt, 0.1f)

        // 3. Compás: 2 dedos mueven centro y cambian radio
        motor.seleccionarInstrumento(InstrumentoGeometrico.COMPAS, 300f, 320f, 600f, 380f)
        val radio0 = motor.compas.radioPt
        assertTrue(motor.dosDedosSobreInstrumento(270f, 320f, 330f, 320f, pxPorPt, densidad))
        assertTrue(motor.iniciarMultitouch(270f, 320f, 330f, 320f))
        // Mover centro +25,+35 y duplicar distancia (60 -> 120 pt)
        assertTrue(motor.moverMultitouch(265f, 355f, 385f, 355f, pxPorPt, densidad))
        motor.finalizarMultitouch()
        assertEquals(325f, motor.compas.cxPt, 1.0f)
        assertEquals(355f, motor.compas.cyPt, 1.0f)
        assertEquals(radio0 * 2f, motor.compas.radioPt, 2.0f)
    }

    @Test
    fun imanCuadriculaYRoundTripXoppDeTrazosDeReglaEscuadraYCompas() {
        val motor = MotorInstrumentos()
        val paso = RenderizadorFondo.PASO_CUADRICULA_PT
        // Simular página 2 empezando en yTop = 865.89 pt
        val topPag2 = 865.89f
        motor.ajustarACuadriculaDocPt = { dx, dy ->
            val lx = round(dx / paso) * paso
            val ly = round((dy - topPag2) / paso) * paso
            lx to (topPag2 + ly)
        }
        motor.imanCuadricula = true
        motor.seleccionarInstrumento(InstrumentoGeometrico.REGLA, 200f, topPag2 + 100f, 600f, 380f)

        // Mover la regla horizontal con imán a cuadrícula: el filo superior cae exacto sobre la grilla de página 2
        assertTrue(motor.iniciarInteraccion(motor.regla.cxPt, motor.regla.cyPt, 4.15f, 1.8f))
        assertTrue(motor.moverInteraccion(205f, topPag2 + 104f))
        motor.finalizarInteraccion()
        val yFiloSupPag2 = (motor.regla.cyPt - motor.regla.altoPt * 0.5f) - topPag2
        val residuoGrilla = abs(yFiloSupPag2 - round(yFiloSupPag2 / paso) * paso)
        assertTrue("El filo superior debe alinearse a la cuadrícula local de página 2 (residuo=$residuoGrilla)", residuoGrilla < 0.05f)

        // Generar trazos de Regla + Compás y verificar round-trip 100% válido en CodecXopp (.xopp v4)
        val bLinea = ConstructorTrazoHumedo(0, 0, anchoBasePt = 0.85f)
        bLinea.fijarLineaRecta(50f, 100f, 191.73f, 100f)
        val trazoLinea = bLinea.consolidar()!!

        val bArco = ConstructorTrazoHumedo(0, 0, anchoBasePt = 0.85f)
        for (a in 0..90 step 5) {
            val rad = Math.toRadians(a.toDouble())
            bArco.agregarPuntoExacto(200f + cos(rad).toFloat() * 60f, 200f + sin(rad).toFloat() * 60f)
        }
        val trazoArco = bArco.consolidar()!!

        val doc = Documento(
            docId = "f41test12345",
            titulo = "Prueba F4.1",
            paginas = mutableListOf(
                Pagina(capas = mutableListOf(Capa(elementos = mutableListOf(trazoLinea, trazoArco)))),
            ),
        )
        val baos = ByteArrayOutputStream()
        CodecXopp.escribir(doc, baos)
        val leido = CodecXopp.leer(ByteArrayInputStream(baos.toByteArray()), doc.docId, doc.titulo)
        val elems = leido.paginas[0].capas[0].elementos
        assertEquals(2, elems.size)
        val t1 = elems[0] as ElementoPagina.Trazo
        val t2 = elems[1] as ElementoPagina.Trazo
        assertEquals(2, t1.numPuntos)
        assertEquals(50f, t1.x(0), 0.05f)
        assertEquals(191.73f, t1.x(1), 0.05f)
        assertEquals(trazoArco.numPuntos, t2.numPuntos)
    }

    @Test
    fun instrumentosSeDimensionanLimpiosAZoomAlto5x() {
        val motor = MotorInstrumentos()
        // Honor Pad 9 a zoom 5.0x: viewport ~148 x 92 pt
        motor.seleccionarInstrumento(InstrumentoGeometrico.REGLA, 200f, 200f, 148f, 92f)
        assertTrue("La regla a 5x debe caber dentro del ancho visible", motor.regla.largoPt < 90f)
        assertTrue("La regla a 5x debe mantener altura estilizada (~7 pt)", motor.regla.altoPt <= 8f)

        motor.seleccionarInstrumento(InstrumentoGeometrico.ESCUADRA, 200f, 200f, 148f, 92f)
        assertTrue("La escuadra a 5x debe caber en pantalla", motor.escuadra.basePt <= 60f)

        motor.seleccionarInstrumento(InstrumentoGeometrico.COMPAS, 200f, 200f, 148f, 92f)
        assertTrue("El compás a 5x debe caber en pantalla", motor.compas.radioPt in 14f..24f)
    }
}
