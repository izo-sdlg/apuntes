package com.conexion.apuntes.motor

import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.Pagina
import com.conexion.apuntes.documento.RectanguloPt
import com.conexion.apuntes.documento.TamanoHojaPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IndiceEspacialTest {

    @Test
    fun indiceEspacialRespetaOrdenZCapasVisiblesYEliminacion() {
        val indice = IndiceEspacialPagina(tamanoCeldaPt = 32f)
        val t1 = ElementoPagina.Trazo(puntos = floatArrayOf(10f, 10f, 90f, 90f), anchoBase = 1f, id = 101L)
        val t2 = ElementoPagina.Trazo(puntos = floatArrayOf(20f, 20f, 80f, 80f), anchoBase = 1f, id = 102L)
        val t3Capa1 = ElementoPagina.Trazo(puntos = floatArrayOf(15f, 15f, 75f, 75f), anchoBase = 1f, id = 103L)
        val lejano = ElementoPagina.Trazo(puntos = floatArrayOf(400f, 700f, 450f, 720f), anchoBase = 1f, id = 104L)

        indice.insertar(0, t1)
        indice.insertar(0, t2)
        indice.insertar(1, t3Capa1)
        indice.insertar(0, lejano)

        val enZona = indice.consultarRect(RectanguloPt(0f, 0f, 100f, 100f))
        assertEquals(listOf(101L, 102L, 103L), enZona.map { it.id })

        val soloCapa0 = indice.consultarRect(
            RectanguloPt(0f, 0f, 100f, 100f),
            capasVisibles = booleanArrayOf(true, false),
        )
        assertEquals(listOf(101L, 102L), soloCapa0.map { it.id })

        val tocados = indice.consultarTrazosTocando(50f, 50f, radioPt = 3f)
        assertEquals(3, tocados.size)
        assertTrue(indice.consultarTrazosTocando(50f, 10f, radioPt = 2f).isEmpty())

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
                ),
            )
        }

        val indice = IndiceEspacialPagina()
        val t0 = System.nanoTime()
        indice.reconstruir(pagina)
        val construccionMs = (System.nanoTime() - t0) / 1_000_000.0
        assertEquals(2500, indice.totalElementos)
        assertTrue("Reconstrucción demasiado lenta: $construccionMs ms", construccionMs < 500.0)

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
}
