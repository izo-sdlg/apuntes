package com.conexion.apuntes.desktop.lienzo

import com.conexion.apuntes.desktop.editor.EditorDesktopViewModel
import com.conexion.apuntes.documento.ElementoPagina
import org.jetbrains.skia.Surface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class MotorInstrumentosDesktopTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun reglaRectaSoportaMoverRotarConSnap15AlargarYCerrarDirecto() {
        val motor = MotorInstrumentosDesktop()
        motor.seleccionarInstrumento(InstrumentoGeometrico.REGLA, 300f, 320f)
        assertEquals(InstrumentoGeometrico.REGLA, motor.instrumentoActivo)

        // 1. Mover cuerpo
        assertEquals(AccionInstrumento.MOVER, motor.hitTest(300f, 320f, 1.5f))
        assertTrue(motor.iniciarInteraccion(300f, 320f, 1.5f))
        assertTrue(motor.moverInteraccion(350f, 360f))
        motor.finalizarInteraccion()
        assertEquals(350f, motor.regla.cxPt, 0.5f)
        assertEquals(360f, motor.regla.cyPt, 0.5f)

        // 2. Rotar con imán de 15° activo (13° -> 15°)
        motor.imanAngulos = true
        assertEquals(15f, motor.snapAngulo(13.2f), 0.01f)
        assertEquals(45f, motor.snapAngulo(43.5f), 0.01f)
        assertEquals(22f, motor.snapAngulo(22.0f), 0.01f)

        val knobRotX = motor.regla.cxPt + motor.regla.largoPt * 0.5f - 34f
        assertEquals(AccionInstrumento.ROTAR, motor.hitTest(knobRotX, motor.regla.cyPt, 1.5f))

        // 3. Alargar extremo derecho
        val bordeDerX = motor.regla.cxPt + motor.regla.largoPt * 0.5f
        assertEquals(AccionInstrumento.ALARGAR_DER, motor.hitTest(bordeDerX, motor.regla.cyPt, 1.5f))
        assertTrue(motor.iniciarInteraccion(bordeDerX, motor.regla.cyPt, 1.5f))
        assertTrue(motor.moverInteraccion(bordeDerX + 60f, motor.regla.cyPt))
        motor.finalizarInteraccion()
        assertTrue("La regla debe haberse alargado", motor.regla.largoPt > 420f)

        // 4. Botón cerrar × integrado quita el instrumento sin barras externas
        val knobCerrarX = motor.regla.cxPt - motor.regla.largoPt * 0.5f + 24f
        assertEquals(AccionInstrumento.CERRAR, motor.hitTest(knobCerrarX, motor.regla.cyPt, 1.5f))
        assertTrue(motor.iniciarInteraccion(knobCerrarX, motor.regla.cyPt, 1.5f))
        assertEquals(InstrumentoGeometrico.NINGUNO, motor.instrumentoActivo)
    }

    @Test
    fun trazadoImantadoEnReglaEscuadraYCompasGeneraGeometriaExactaYRenderizaEnSkia() {
        val dirApp = tempFolder.newFolder("apuntes_reglas_test")
        val vm = EditorDesktopViewModel(directorioDatosApp = dirApp)
        try {
            vm.actualizarViewport(1280f, 820f, 1.0f)
            vm.encajarAnchoActual()
            val p = vm.pestanaActiva
            val marco = p.layout.marcos[0]

            // --- 1. Regla recta: trazar cerca del filo superior genera recta exacta + medida cm ---
            vm.seleccionarInstrumento(InstrumentoGeometrico.REGLA)
            val r = vm.motorInstrumentos.regla
            val yFiloSup = r.cyPt - r.altoPt * 0.5f
            val (sx0, sy0) = p.camara.docPtAPantalla(r.cxPt - 80f, yFiloSup - 5f)
            val (sx1, sy1) = p.camara.docPtAPantalla(r.cxPt + 61.73f, yFiloSup - 9f) // ~5.0 cm exactos

            assertTrue(vm.alIniciarTrazo(sx0, sy0, 0.6f, borradorRapido = false))
            vm.alMoverTrazo(sx1, sy1, 0.6f)
            assertNotNull("Debe mostrar píldora en vivo en cm durante trazado con regla", vm.motorInstrumentos.medidaEnVivo)
            assertTrue(vm.motorInstrumentos.medidaEnVivo!!.texto.endsWith("cm"))
            vm.alFinalizarTrazo()
            assertNull("La medida en vivo debe limpiarse al soltar el lápiz", vm.motorInstrumentos.medidaEnVivo)

            val trazoRegla = p.documento.paginas[0].capas[0].elementos.last() as ElementoPagina.Trazo
            assertEquals("El trazo con regla debe consolidarse como recta de 2 puntos", 2, trazoRegla.numPuntos)
            assertEquals(trazoRegla.y(0), trazoRegla.y(1), 0.1f)
            assertEquals(yFiloSup - marco.topPt, trazoRegla.y(0), 0.2f)

            // --- 2. Escuadra: escalado directo por vértice inferior ↕ y trazo en hipotenusa ---
            vm.seleccionarInstrumento(InstrumentoGeometrico.ESCUADRA)
            val escAntes = vm.motorInstrumentos.escuadra
            val (escVertX, escVertY) = p.camara.docPtAPantalla(escAntes.cxPt, escAntes.cyPt + escAntes.altoPt - 14f)
            assertTrue(vm.alIniciarInteraccionInstrumento(escVertX, escVertY))
            vm.alMoverInteraccionInstrumento(escVertX, escVertY + 50f)
            vm.alFinalizarInteraccionInstrumento()
            assertTrue("La escuadra debe escalar al arrastrar vértice inferior", vm.motorInstrumentos.escuadra.altoPt > escAntes.altoPt + 15f)

            // --- 3. Compás: trazar arco 90° sobre el aro punteado mantiene radio constante ---
            vm.seleccionarInstrumento(InstrumentoGeometrico.COMPAS)
            val c = vm.motorInstrumentos.compas
            val (cx0, cy0) = p.camara.docPtAPantalla(c.cxPt + c.radioPt, c.cyPt)
            val (cxMid, cyMid) = p.camara.docPtAPantalla(
                c.cxPt + cos(Math.toRadians(45.0)).toFloat() * c.radioPt,
                c.cyPt + sin(Math.toRadians(45.0)).toFloat() * c.radioPt,
            )
            val (cxFin, cyFin) = p.camara.docPtAPantalla(c.cxPt, c.cyPt + c.radioPt)

            assertTrue(vm.alIniciarTrazo(cx0, cy0, 0.5f, borradorRapido = false))
            vm.alMoverTrazo(cxMid, cyMid, 0.5f)
            vm.alMoverTrazo(cxFin, cyFin, 0.5f)
            assertNotNull("Debe mostrar píldora en grados durante trazado con compás", vm.motorInstrumentos.medidaEnVivo)
            assertTrue(vm.motorInstrumentos.medidaEnVivo!!.texto.endsWith("°"))
            vm.alFinalizarTrazo()

            val trazoArco = p.documento.paginas[0].capas[0].elementos.last() as ElementoPagina.Trazo
            assertTrue("El arco de 90° debe subdividirse suavemente (>= 20 puntos)", trazoArco.numPuntos >= 20)
            val cxLocal = c.cxPt - marco.leftPt
            val cyLocal = c.cyPt - marco.topPt
            for (i in 0 until trazoArco.numPuntos) {
                val dist = hypot(trazoArco.x(i) - cxLocal, trazoArco.y(i) - cyLocal)
                assertTrue("Punto $i del arco fuera del radio exacto del compás (dist=$dist, r=${c.radioPt})", abs(dist - c.radioPt) < 0.35f)
            }

            // --- 4. Renderizado GPU Skia de los 3 instrumentos en Día y Noche sin excepciones ---
            Surface.makeRasterN32Premul(800, 600).use { surface ->
                for (inst in listOf(InstrumentoGeometrico.REGLA, InstrumentoGeometrico.ESCUADRA, InstrumentoGeometrico.COMPAS)) {
                    vm.motorInstrumentos.seleccionarInstrumento(inst, 300f, 260f)
                    vm.motorInstrumentos.dibujarEnSkia(surface.canvas, p.camara, modoNoche = false)
                    vm.motorInstrumentos.dibujarEnSkia(surface.canvas, p.camara, modoNoche = true)
                }
            }
            assertFalse(vm.motorInstrumentos.estaManipulando)
        } finally {
            vm.guardarEstadoAlCerrar()
        }
    }
}
