package com.conexion.apuntes.motor

import com.conexion.apuntes.documento.CodecXopp
import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.EstiloLinea
import com.conexion.apuntes.documento.Pagina
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class MotorFormasTest {

    @Test
    fun generaTodasLasFormasEstandarConSnappingYRoundTripXopp() {
        val color = 0xFF007AFF.toInt()

        // 1. Recta con snap 15° (ángulo ~12° -> 15°)
        val recta = MotorFormas.generarTrazosForma(
            modo = ModoForma.RECTA,
            x0Pt = 100f,
            y0Pt = 100f,
            x1Pt = 200f,
            y1Pt = 121f,
            colorArgb = color,
            anchoBasePt = 1.41f,
            imanAngulos = true,
        )
        assertEquals(1, recta.size)
        assertEquals(2, recta[0].numPuntos)
        val angRecta = Math.toDegrees(
            kotlin.math.atan2((recta[0].y(1) - recta[0].y(0)).toDouble(), (recta[0].x(1) - recta[0].x(0)).toDouble()),
        )
        assertEquals(15.0, angRecta, 0.5)

        // 2. Flecha y doble flecha
        val flecha = MotorFormas.generarTrazosForma(ModoForma.FLECHA, 50f, 50f, 200f, 50f, colorArgb = color)
        assertEquals(2, flecha.size)
        val doble = MotorFormas.generarTrazosForma(ModoForma.DOBLE_FLECHA, 50f, 80f, 200f, 80f, colorArgb = color)
        assertEquals(3, doble.size)

        // 3. Rectángulo con relleno + restricción cuadrado
        val cuadro = MotorFormas.generarTrazosForma(
            modo = ModoForma.RECTANGULO,
            x0Pt = 40f,
            y0Pt = 40f,
            x1Pt = 140f,
            y1Pt = 90f,
            rellenoAlpha = 64,
            restringirProporcion = true,
        )
        assertEquals(1, cuadro.size)
        assertEquals(5, cuadro[0].numPuntos)
        assertEquals(64, cuadro[0].rellenoAlpha)
        assertEquals(100f, cuadro[0].boundingBox().ancho, 1.5f)
        assertEquals(100f, cuadro[0].boundingBox().alto, 1.5f)

        // 4. Elipse cerrada 49 puntos
        val elipse = MotorFormas.generarTrazosForma(ModoForma.ELIPSE, 100f, 100f, 260f, 180f, estiloLinea = EstiloLinea.DASH)
        assertEquals(1, elipse.size)
        assertEquals(49, elipse[0].numPuntos)
        assertEquals(EstiloLinea.DASH, elipse[0].estiloLinea)

        // 5. Ejes cartesianos X/Y (2 ejes rectos perpendiculares independientes + 2 flechas = 4 trazos)
        val ejes = MotorFormas.generarTrazosForma(ModoForma.EJES_XY, 80f, 120f, 280f, 260f)
        assertEquals(4, ejes.size)
        // Eje Y vertical puro (x constante) y Eje X horizontal puro (y constante)
        assertEquals(2, ejes[0].numPuntos)
        assertEquals(ejes[0].x(0), ejes[0].x(1), 0.01f)
        assertEquals(2, ejes[1].numPuntos)
        assertEquals(ejes[1].y(0), ejes[1].y(1), 0.01f)

        // 6. Spline multinodo suave
        val spline = MotorFormas.generarSpline(listOf(20f to 200f, 100f to 120f, 200f to 220f, 300f to 140f))
        assertNotNull(spline)
        assertTrue(spline!!.numPuntos > 30)

        // Round-trip .xopp v4 con todas las formas
        val pag = Pagina()
        val capa = pag.capas[0]
        capa.elementos.addAll(recta + flecha + doble + cuadro + elipse + ejes + listOf(spline))
        val doc = Documento(docId = "formas_test", titulo = "Formas", paginas = mutableListOf(pag))
        val bytes = ByteArrayOutputStream().use { CodecXopp.escribir(doc, it); it.toByteArray() }
        val releido = CodecXopp.leer(ByteArrayInputStream(bytes), docId = "formas_test")
        assertEquals(doc.totalTrazos(), releido.totalTrazos())
    }

    @Test
    fun reconocedorAutoFormasIdentificaRectaCirculoRectanguloTrianguloYRespetaEscritura() {
        // 1. Línea recta con leve temblor manual
        val ptsRecta = FloatArray(20)
        for (i in 0 until 10) {
            ptsRecta[i * 2] = 50f + i * 20f
            ptsRecta[i * 2 + 1] = 100f + (if (i % 2 == 0) 1.5f else -1.5f)
        }
        val rRecta = MotorFormas.reconocerForma(ptsRecta)
        assertEquals(TipoFormaReconocida.RECTA, rRecta.tipo)
        assertEquals(1, rRecta.trazos.size)
        assertEquals(2, rRecta.trazos[0].numPuntos)

        // 2. Círculo a mano alzada
        val nCirc = 36
        val ptsCirc = FloatArray((nCirc + 1) * 2)
        for (i in 0..nCirc) {
            val a = (2.0 * PI * i) / nCirc
            val r = 60f + (if (i % 3 == 0) 2f else -1.5f)
            ptsCirc[i * 2] = 200f + cos(a).toFloat() * r
            ptsCirc[i * 2 + 1] = 200f + sin(a).toFloat() * r
        }
        val rCirc = MotorFormas.reconocerForma(ptsCirc)
        assertEquals(TipoFormaReconocida.ELIPSE, rCirc.tipo)
        assertTrue(rCirc.trazos.first().numPuntos >= 40)

        // 3. Rectángulo cerrado
        val ptsRect = floatArrayOf(
            60f, 60f, 120f, 61f, 180f, 60f,
            181f, 110f, 180f, 160f,
            120f, 161f, 60f, 160f,
            59f, 110f, 61f, 62f,
        )
        val rRect = MotorFormas.reconocerForma(ptsRect)
        assertEquals(TipoFormaReconocida.RECTANGULO, rRect.tipo)
        assertEquals(5, rRect.trazos.first().numPuntos)

        // 4. Triángulo cerrado
        val ptsTri = floatArrayOf(
            150f, 50f, 195f, 115f, 240f, 180f,
            150f, 181f, 60f, 180f,
            105f, 115f, 151f, 52f,
        )
        val rTri = MotorFormas.reconocerForma(ptsTri)
        assertEquals(TipoFormaReconocida.TRIANGULO, rTri.tipo)
        assertEquals(4, rTri.trazos.first().numPuntos)

        // 5. Trazo ondulado tipo firma/letra -> NO debe convertirse en forma
        val ptsLetra = FloatArray(30)
        for (i in 0 until 15) {
            ptsLetra[i * 2] = 40f + i * 10f
            ptsLetra[i * 2 + 1] = 200f + sin(i * 1.4).toFloat() * 35f
        }
        val rLetra = MotorFormas.reconocerForma(ptsLetra)
        assertEquals(TipoFormaReconocida.NINGUNA, rLetra.tipo)

        // Verificar snap a cuadrícula 5mm
        val ajustado = MotorFormas.ajustarACuadricula(29.0f)
        assertTrue(abs(ajustado - 28.346457f) < 0.05f)
        assertTrue(hypot(rRecta.trazos[0].x(1) - rRecta.trazos[0].x(0), rRecta.trazos[0].y(1) - rRecta.trazos[0].y(0)) > 150f)
    }

    @Test
    fun reconocedorAutoFormasManejaCuadradoIniciadoEnMedioDeLadoYTrianguloRapido() {
        // 1. Cuadrado a mano iniciado y cerrado a mitad del lado superior (suele generar 5 vértices RDP sin limpieza colineal)
        val ptsCuadroMedio = floatArrayOf(
            130f, 60f, 170f, 62f, 200f, 63f,
            202f, 110f, 198f, 160f,
            145f, 162f, 98f, 159f,
            96f, 110f, 100f, 61f,
            128f, 60f,
        )
        val rCuadro = MotorFormas.reconocerForma(ptsCuadroMedio)
        assertEquals(TipoFormaReconocida.RECTANGULO, rCuadro.tipo)
        val tCuadro = rCuadro.trazos.first()
        assertEquals(5, tCuadro.numPuntos)
        // Cuadrado perfecto: ancho == alto
        val cajaCuadro = tCuadro.boundingBox()
        assertEquals(cajaCuadro.ancho, cajaCuadro.alto, 1.0f)

        // 2. Triángulo iniciado a mitad de la base y ligeramente inclinado
        val ptsTriMedio = floatArrayOf(
            150f, 180f, 210f, 182f, 240f, 181f,
            195f, 115f, 150f, 55f,
            105f, 118f, 60f, 179f,
            105f, 180f, 148f, 181f,
        )
        val rTri = MotorFormas.reconocerForma(ptsTriMedio)
        assertEquals(TipoFormaReconocida.TRIANGULO, rTri.tipo)
        assertEquals(4, rTri.trazos.first().numPuntos)
    }
}
