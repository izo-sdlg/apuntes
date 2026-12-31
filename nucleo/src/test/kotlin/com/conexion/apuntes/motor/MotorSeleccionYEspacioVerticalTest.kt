package com.conexion.apuntes.motor

import com.conexion.apuntes.documento.Capa
import com.conexion.apuntes.documento.ComandoDocumento
import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.HistorialComandos
import com.conexion.apuntes.documento.JournalAutoguardado
import com.conexion.apuntes.documento.Pagina
import com.conexion.apuntes.documento.RectanguloPt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.math.PI

class MotorSeleccionYEspacioVerticalTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun lazoRectanguloObjetoTransformacionesOrdenZCapasYUndoRedo() {
        val trazoA = ElementoPagina.Trazo(
            colorArgb = 0xFF1D1F24.toInt(),
            anchoBase = 1.41f,
            puntos = floatArrayOf(100f, 100f, 140f, 100f, 140f, 140f),
        )
        val trazoB = ElementoPagina.Trazo(
            colorArgb = 0xFF1D1F24.toInt(),
            anchoBase = 1.41f,
            puntos = floatArrayOf(300f, 300f, 360f, 300f),
        )
        val textoC = ElementoPagina.Texto(x = 110f, y = 115f, size = 12f, contenido = "f(x)")
        val pag = Pagina(capas = mutableListOf(Capa(nombre = "Capa 1", elementos = mutableListOf(trazoA, trazoB)), Capa(nombre = "Capa 2", elementos = mutableListOf(textoC))))
        val doc = Documento(docId = "sel_test", titulo = "Selección", paginas = mutableListOf(pag))
        val idx = IndiceEspacialPagina().apply { reconstruir(pag) }
        val hist = HistorialComandos()

        // 1. Lazo en capa 0 solo captura trazoA
        val poly = floatArrayOf(80f, 80f, 170f, 80f, 170f, 170f, 80f, 170f)
        val selCapa0 = MotorSeleccion.seleccionarPorLazo(pag, 0, idx, poly, capaActiva = 0, multicapa = false)
        assertNotNull(selCapa0)
        assertEquals(1, selCapa0!!.cantidad)
        assertEquals(trazoA.id, selCapa0.items[0].elementoId)

        // 2. Lazo multicapa captura trazoA (capa 0) + textoC (capa 1)
        val selMulti = MotorSeleccion.seleccionarPorLazo(pag, 0, idx, poly, capaActiva = 0, multicapa = true)
        assertNotNull(selMulti)
        assertEquals(2, selMulti!!.cantidad)

        // 3. Trasladar + recolorear multicapa y deshacer atómicamente
        val cmdMover = MotorSeleccion.construirComandoTransformar(pag, selMulti) { el ->
            MotorSeleccion.recolorearElemento(MotorSeleccion.trasladarElemento(el, 50f, 30f), 0xFFD9383A.toInt())
        }
        assertNotNull(cmdMover)
        hist.ejecutar(doc, cmdMover!!)
        val trazoMovido = pag.capas[0].elementos.first { it.id == trazoA.id } as ElementoPagina.Trazo
        val textoMovido = pag.capas[1].elementos.first { it.id == textoC.id } as ElementoPagina.Texto
        assertEquals(150f, trazoMovido.x(0), 0.1f)
        assertEquals(0xFFD9383A.toInt(), trazoMovido.colorArgb)
        assertEquals(160f, textoMovido.x, 0.1f)
        assertEquals(0xFFD9383A.toInt(), textoMovido.colorArgb)

        hist.deshacer(doc)
        val trazoRest = pag.capas[0].elementos.first { it.id == trazoA.id } as ElementoPagina.Trazo
        assertEquals(100f, trazoRest.x(0), 0.1f)
        assertEquals(0xFF1D1F24.toInt(), trazoRest.colorArgb)

        // 4. Escalar y rotar 90°
        val selRect = MotorSeleccion.seleccionarPorRectangulo(pag, 0, idx, RectanguloPt(90f, 90f, 150f, 150f), capaActiva = 0)
        assertNotNull(selRect)
        val rotado = MotorSeleccion.rotarElemento(trazoA, 120f, 120f, PI / 2.0) as ElementoPagina.Trazo
        assertEquals(140f, rotado.x(0), 0.2f)
        assertEquals(100f, rotado.y(0), 0.2f)
        val escalado = MotorSeleccion.escalarElemento(trazoA, 100f, 100f, 2f, 2f) as ElementoPagina.Trazo
        assertEquals(180f, escalado.x(1), 0.2f)

        // 5. Orden Z (Traer al frente) y mover entre capas
        val selObj = MotorSeleccion.seleccionarObjetoEnPunto(pag, 0, 120f, 100f, toleranciaPt = 6f, capaActiva = 0)
        assertNotNull(selObj)
        val cmdZ = MotorSeleccion.construirComandoOrdenZ(pag, selObj!!, AccionOrdenZ.TRAER_AL_FRENTE)
        assertNotNull(cmdZ)
        hist.ejecutar(doc, cmdZ!!)
        assertEquals(trazoA.id, pag.capas[0].elementos.last().id)

        val parCapa = MotorSeleccion.construirComandoMoverACapa(pag, selObj, capaDestino = 1)
        assertNotNull(parCapa)
        hist.ejecutar(doc, parCapa!!.first)
        assertEquals(1, pag.capas[0].elementos.size)
        assertEquals(2, pag.capas[1].elementos.size)
        hist.deshacer(doc)
        assertEquals(2, pag.capas[0].elementos.size)
        assertEquals(1, pag.capas[1].elementos.size)
    }

    @Test
    fun espacioVerticalAbreCierraDesbordaAPaginaNuevaYEsReversibleEnJournal() {
        val dir = tempFolder.newFolder("journal_vspace")
        val journal = JournalAutoguardado.desdeFilesDir(dir)

        val arriba = ElementoPagina.Trazo(puntos = floatArrayOf(50f, 80f, 200f, 80f))
        val medio = ElementoPagina.Trazo(puntos = floatArrayOf(50f, 300f, 200f, 300f))
        val abajo = ElementoPagina.Trazo(puntos = floatArrayOf(50f, 780f, 200f, 780f))
        val pag = Pagina(width = 595f, height = 842f)
        pag.capas[0].elementos.addAll(listOf(arriba, medio, abajo))
        val doc = Documento(docId = "vspace_test", titulo = "VSpace", paginas = mutableListOf(pag))
        journal.inicializarConSnapshot(doc)
        val hist = HistorialComandos()

        // Abrir +120 pt desde y=250: 'arriba' no se mueve, 'medio' baja a 420, 'abajo' (900 > 842) desborda a página 2
        val res = MotorEspacioVertical.construirComando(doc, 0, yCortePt = 250f, deltaSolicitadoPt = 120f)
        assertNotNull(res)
        assertEquals(2, res!!.cantidadElementosMovidos)
        assertEquals(1, res.cantidadDesbordadosASiguientePagina)
        assertTrue(res.creoPaginaNueva)

        val ef = hist.ejecutar(doc, res.comando)
        for (op in ef.operacionesJournal) journal.registrar(doc.docId, op)

        assertEquals(2, doc.cantidadPaginas)
        assertEquals(2, doc.paginas[0].capas[0].elementos.size)
        assertEquals(1, doc.paginas[1].capas[0].elementos.size)
        val medioDespues = doc.paginas[0].capas[0].elementos.first { it.id == medio.id } as ElementoPagina.Trazo
        assertEquals(420f, medioDespues.y(0), 0.2f)
        val desbordado = doc.paginas[1].capas[0].elementos.first() as ElementoPagina.Trazo
        assertTrue("El elemento desbordado debe quedar arriba en página 2", desbordado.y(0) in 20f..40f)

        // Recuperar desde journal reproduce exactamente las 2 páginas y posiciones
        val recuperado = journal.recuperar(doc.docId).documento
        assertNotNull(recuperado)
        assertEquals(2, recuperado!!.cantidadPaginas)
        assertEquals(1, recuperado.paginas[1].capas[0].elementos.size)

        // 1 solo Undo revierte todo (elimina página 2 y restaura 'abajo' en 780 y 'medio' en 300)
        hist.deshacer(doc)
        assertEquals(1, doc.cantidadPaginas)
        assertEquals(3, doc.paginas[0].capas[0].elementos.size)
        val abajoRest = doc.paginas[0].capas[0].elementos.first { it.id == abajo.id } as ElementoPagina.Trazo
        assertEquals(780f, abajoRest.y(0), 0.2f)
    }

    @Test
    fun comandosAvanzadosDeCapasRenombrarOcultarFusionarYEliminarSonReversibles() {
        val t1 = ElementoPagina.Trazo(puntos = floatArrayOf(10f, 10f, 50f, 50f))
        val t2 = ElementoPagina.Trazo(puntos = floatArrayOf(60f, 60f, 90f, 90f))
        val pag = Pagina(
            capas = mutableListOf(
                Capa(nombre = "Base", elementos = mutableListOf(t1)),
                Capa(nombre = "Notas", elementos = mutableListOf(t2)),
            ),
        )
        val doc = Documento(docId = "capas_test", titulo = "Capas", paginas = mutableListOf(pag))
        val hist = HistorialComandos()

        // Renombrar y ocultar capa 1
        hist.ejecutar(
            doc,
            ComandoDocumento.ActualizarCapa(0, 1, "Notas", true, "Borrador", false),
        )
        assertEquals("Borrador", pag.capas[1].nombre)
        assertFalse(pag.capas[1].visible)
        hist.deshacer(doc)
        assertEquals("Notas", pag.capas[1].nombre)
        assertTrue(pag.capas[1].visible)

        // Fusionar capa 1 hacia abajo (capa 0)
        hist.ejecutar(
            doc,
            ComandoDocumento.FusionarCapaAbajo(0, 1, pag.capas[1].copiarProfundo(), pag.capas[0].elementos.map { it.copiarProfundo() }),
        )
        assertEquals(1, pag.capas.size)
        assertEquals(2, pag.capas[0].elementos.size)
        assertEquals(t2.id, pag.capas[0].elementos[1].id)

        // Deshacer fusión restaura exactamente ambas capas
        hist.deshacer(doc)
        assertEquals(2, pag.capas.size)
        assertEquals(1, pag.capas[0].elementos.size)
        assertEquals(1, pag.capas[1].elementos.size)

        // Eliminar capa 1 y deshacer
        hist.ejecutar(doc, ComandoDocumento.EliminarCapa(0, 1, pag.capas[1].copiarProfundo()))
        assertEquals(1, pag.capas.size)
        hist.deshacer(doc)
        assertEquals(2, pag.capas.size)
        assertEquals(t2.id, pag.capas[1].elementos[0].id)
    }
}
