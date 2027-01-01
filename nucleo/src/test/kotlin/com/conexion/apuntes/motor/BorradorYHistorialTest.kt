package com.conexion.apuntes.motor

import com.conexion.apuntes.documento.Capa
import com.conexion.apuntes.documento.CodecXopp
import com.conexion.apuntes.documento.ComandoDocumento
import com.conexion.apuntes.documento.ConstantesXopp
import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.EstiloExtremo
import com.conexion.apuntes.documento.EstiloLinea
import com.conexion.apuntes.documento.FondoPagina
import com.conexion.apuntes.documento.HerramientaTrazo
import com.conexion.apuntes.documento.HistorialComandos
import com.conexion.apuntes.documento.EstiloFondoSolido
import com.conexion.apuntes.documento.OperacionJournal
import com.conexion.apuntes.documento.Pagina
import com.conexion.apuntes.documento.TamanoHojaPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class BorradorYHistorialTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun dividirTrazoRectoConCirculoProduceDosMitadesExactasYPreservaAtributos() {
        val original = ElementoPagina.Trazo(
            tool = HerramientaTrazo.PEN,
            colorArgb = 0xFF3333CC.toInt(),
            anchoBase = 1.41f,
            presiones = null,
            puntos = floatArrayOf(0f, 100f, 100f, 100f),
            estiloLinea = EstiloLinea.DASH,
            capStyle = EstiloExtremo.SQUARE,
            rellenoAlpha = 128,
            audioFn = "nota.mp3",
            audioTs = 4200L,
        )

        val res = MotorBorrador.dividirTrazoConCirculo(original, cx = 50f, cy = 100f, radioPt = 10f)
        assertTrue(res.modificado)
        assertEquals(2, res.piezasResultantes.size)

        val izq = res.piezasResultantes[0]
        assertEquals(2, izq.numPuntos)
        assertEquals(0f, izq.x(0), 0.01f)
        assertEquals(100f, izq.y(0), 0.01f)
        assertEquals(40f, izq.x(1), 0.01f)
        assertEquals(100f, izq.y(1), 0.01f)

        val der = res.piezasResultantes[1]
        assertEquals(2, der.numPuntos)
        assertEquals(60f, der.x(0), 0.01f)
        assertEquals(100f, der.y(0), 0.01f)
        assertEquals(100f, der.x(1), 0.01f)
        assertEquals(100f, der.y(1), 0.01f)

        for (pieza in res.piezasResultantes) {
            assertEquals(original.tool, pieza.tool)
            assertEquals(original.colorArgb, pieza.colorArgb)
            assertEquals(original.anchoBase, pieza.anchoBase, 0.001f)
            assertEquals(original.estiloLinea, pieza.estiloLinea)
            assertEquals(original.capStyle, pieza.capStyle)
            assertEquals(original.rellenoAlpha, pieza.rellenoAlpha)
            assertEquals(original.audioFn, pieza.audioFn)
            assertEquals(original.audioTs, pieza.audioTs)
        }
    }

    @Test
    fun dividirPolilineaConPresionVariablePreservaInvarianteXoppDePresiones() {
        // 5 puntos -> 4 segmentos -> 4 presiones
        val original = ElementoPagina.Trazo(
            tool = HerramientaTrazo.PEN,
            colorArgb = ConstantesXopp.COLOR_TINTA_NEGRA_ARGB,
            anchoBase = 1.41f,
            presiones = floatArrayOf(0.8f, 1.2f, 1.8f, 0.9f),
            puntos = floatArrayOf(
                0f, 50f,
                25f, 50f,
                50f, 50f,
                75f, 50f,
                100f, 50f,
            ),
        )

        // Borrar exactamente alrededor del vértice central (50, 50) con radio 10pt -> corta segs 1 y 2
        val res = MotorBorrador.dividirTrazoConCirculo(original, cx = 50f, cy = 50f, radioPt = 10f)
        assertTrue(res.modificado)
        assertEquals(2, res.piezasResultantes.size)

        val izq = res.piezasResultantes[0]
        assertEquals(3, izq.numPuntos) // (0,50) -> (25,50) -> (40,50)
        assertNotNull(izq.presiones)
        assertEquals(izq.numPuntos - 1, izq.presiones!!.size)
        assertEquals(0.8f, izq.presiones!![0], 0.001f)
        assertEquals(1.2f, izq.presiones!![1], 0.001f)

        val der = res.piezasResultantes[1]
        assertEquals(3, der.numPuntos) // (60,50) -> (75,50) -> (100,50)
        assertNotNull(der.presiones)
        assertEquals(der.numPuntos - 1, der.presiones!!.size)
        assertEquals(1.8f, der.presiones!![0], 0.001f)
        assertEquals(0.9f, der.presiones!![1], 0.001f)
    }

    @Test
    fun dividirTrazoCasosBordeCompletoFueraYPuntoDegenerado() {
        val corto = ElementoPagina.Trazo(
            tool = HerramientaTrazo.PEN,
            colorArgb = ConstantesXopp.COLOR_TINTA_NEGRA_ARGB,
            anchoBase = 1.41f,
            puntos = floatArrayOf(48f, 50f, 52f, 50f),
        )
        val resBorradoTotal = MotorBorrador.dividirTrazoConCirculo(corto, cx = 50f, cy = 50f, radioPt = 10f)
        assertTrue(resBorradoTotal.modificado)
        assertTrue(resBorradoTotal.piezasResultantes.isEmpty())

        val resFuera = MotorBorrador.dividirTrazoConCirculo(corto, cx = 200f, cy = 200f, radioPt = 10f)
        assertFalse(resFuera.modificado)
        assertEquals(1, resFuera.piezasResultantes.size)

        val punto = ElementoPagina.Trazo(
            tool = HerramientaTrazo.PEN,
            colorArgb = ConstantesXopp.COLOR_TINTA_NEGRA_ARGB,
            anchoBase = 1.41f,
            puntos = floatArrayOf(50f, 50f, 50f, 50f),
        )
        val resPunto = MotorBorrador.dividirTrazoConCirculo(punto, cx = 51f, cy = 50f, radioPt = 3f)
        assertTrue(resPunto.modificado)
        assertTrue(resPunto.piezasResultantes.isEmpty())
    }

    @Test
    fun sesionBorradoDeleteStrokeYStandardPreservanOrdenZExactoEnUndoYRedo() {
        val trazoA = ElementoPagina.Trazo(
            tool = HerramientaTrazo.PEN,
            colorArgb = 0xFFFF0000.toInt(),
            anchoBase = 1.41f,
            puntos = floatArrayOf(10f, 50f, 110f, 50f),
        )
        val trazoB = ElementoPagina.Trazo(
            tool = HerramientaTrazo.PEN,
            colorArgb = 0xFF008000.toInt(),
            anchoBase = 1.41f,
            puntos = floatArrayOf(10f, 80f, 110f, 80f),
        )
        val trazoC = ElementoPagina.Trazo(
            tool = HerramientaTrazo.PEN,
            colorArgb = 0xFF3333CC.toInt(),
            anchoBase = 1.41f,
            puntos = floatArrayOf(10f, 110f, 110f, 110f),
        )
        val doc = Documento(
            docId = "test-z",
            titulo = "Orden Z",
            paginas = mutableListOf(
                Pagina(capas = mutableListOf(Capa(elementos = mutableListOf(trazoA, trazoB, trazoC)))),
            ),
        )
        val indice = IndiceEspacialDocumento().apply { reconstruir(doc) }
        val historial = HistorialComandos()

        // 1. Modo standard: cortar únicamente trazoB (que está entre A y C)
        val sesionSplit = SesionBorrado(
            paginaIndice = 0,
            capaIndice = 0,
            modoStandardSplit = true,
            radioPt = 8f,
            pagina = doc.paginas[0],
            indicePagina = indice.obtenerPagina(0),
        )
        val cambioSplit = sesionSplit.borrarHasta(60f, 80f)
        assertTrue(cambioSplit.huboCambios)
        val loteSplit = sesionSplit.finalizar()
        assertNotNull(loteSplit)
        assertEquals(1, loteSplit!!.eliminados.size)
        assertEquals(2, loteSplit.agregados.size)

        val capa = doc.paginas[0].capas[0]
        // Orden tras split: [A, B1, B2, C]
        assertEquals(4, capa.elementos.size)
        assertEquals(trazoA.id, capa.elementos[0].id)
        assertEquals(trazoC.id, capa.elementos[3].id)
        val b1Id = capa.elementos[1].id
        val b2Id = capa.elementos[2].id

        historial.registrarAplicado(
            ComandoDocumento.ModificarLoteElementos(
                paginaIndice = loteSplit.paginaIndice,
                capaIndice = loteSplit.capaIndice,
                eliminados = loteSplit.eliminados,
                agregados = loteSplit.agregados,
                regionSuciaPt = loteSplit.regionSuciaPt,
            ),
        )

        // 2. Modo deleteStroke: barrer verticalmente en x=20 (borra A, B1 y C, dejando solo B2)
        val sesionDel = SesionBorrado(
            paginaIndice = 0,
            capaIndice = 0,
            modoStandardSplit = false,
            radioPt = 6f,
            pagina = doc.paginas[0],
            indicePagina = indice.obtenerPagina(0),
        )
        sesionDel.borrarHasta(20f, 50f)
        sesionDel.borrarHasta(20f, 110f)
        val loteDel = sesionDel.finalizar()
        assertNotNull(loteDel)
        assertEquals(listOf(b2Id), capa.elementos.map { it.id })
        historial.registrarAplicado(
            ComandoDocumento.ModificarLoteElementos(
                paginaIndice = loteDel!!.paginaIndice,
                capaIndice = loteDel.capaIndice,
                eliminados = loteDel.eliminados,
                agregados = loteDel.agregados,
                regionSuciaPt = loteDel.regionSuciaPt,
            ),
        )

        // Undo paso 2 -> debe restaurar exactamente [A, B1, B2, C]
        assertNotNull(historial.deshacer(doc))
        assertEquals(listOf(trazoA.id, b1Id, b2Id, trazoC.id), capa.elementos.map { it.id })

        // Undo paso 1 -> debe restaurar exactamente [A, B, C]
        assertNotNull(historial.deshacer(doc))
        assertEquals(listOf(trazoA.id, trazoB.id, trazoC.id), capa.elementos.map { it.id })

        // Redo paso 1 -> debe restaurar exactamente [A, B1, B2, C] (mismo orden Z!)
        assertNotNull(historial.rehacer(doc))
        assertEquals(listOf(trazoA.id, b1Id, b2Id, trazoC.id), capa.elementos.map { it.id })

        // Redo paso 2 -> debe volver exactamente a [B2]
        assertNotNull(historial.rehacer(doc))
        assertEquals(listOf(b2Id), capa.elementos.map { it.id })
    }

    @Test
    fun borradorBlancoSeguidoDePrecisoPreservaOrdenZEnIndiceEspacial() {
        // Caso real reportado en W6.A1:
        // 1. Línea continua T0 (x=10..200, y=50)
        // 2. Borrador "Blanco" (whiteout, tool=ERASER) tapando x=80..120
        // 3. Borrador "Preciso" (standard) borrando otra parte de T0 (x=170)
        // -> Las piezas resultantes de T0 DEBEN quedar DEBAJO de W1 en IndiceEspacialPagina
        //    y además Preciso no debe agujerear el trazo whiteout W1.
        val linea = ElementoPagina.Trazo(
            tool = HerramientaTrazo.PEN,
            colorArgb = ConstantesXopp.COLOR_TINTA_NEGRA_ARGB,
            anchoBase = 2.0f,
            puntos = floatArrayOf(10f, 50f, 200f, 50f),
        )
        val whiteout = ElementoPagina.Trazo(
            tool = HerramientaTrazo.ERASER,
            colorArgb = ConstantesXopp.COLOR_PAPEL_BLANCO_ARGB,
            anchoBase = 16.0f,
            puntos = floatArrayOf(80f, 50f, 120f, 50f),
        )
        val doc = Documento(
            docId = "test-whiteout-standard",
            titulo = "Blanco + Preciso",
            paginas = mutableListOf(
                Pagina(capas = mutableListOf(Capa(elementos = mutableListOf(linea, whiteout)))),
            ),
        )
        val indice = IndiceEspacialDocumento().apply { reconstruir(doc) }
        val indicePag = indice.obtenerPagina(0)!!

        // Borrar con Preciso en x=170 (otra zona de la línea continua)
        val sesion1 = SesionBorrado(
            paginaIndice = 0,
            capaIndice = 0,
            modoStandardSplit = true,
            radioPt = 8f,
            pagina = doc.paginas[0],
            indicePagina = indicePag,
        )
        assertTrue(sesion1.borrarHasta(170f, 50f).huboCambios)
        assertNotNull(sesion1.finalizar())

        val ordenRender = indicePag.consultarRect(
            com.conexion.apuntes.documento.RectanguloPt(0f, 0f, 300f, 120f),
        )
        assertEquals(3, ordenRender.size) // [T0a, T0b, whiteout]
        assertEquals(whiteout.id, ordenRender.last().id)
        assertTrue(ordenRender[0].id != whiteout.id && ordenRender[1].id != whiteout.id)

        // Borrar con Preciso justo encima del whiteout: whiteout no se elimina ni se agujerea
        val sesion2 = SesionBorrado(
            paginaIndice = 0,
            capaIndice = 0,
            modoStandardSplit = true,
            radioPt = 8f,
            pagina = doc.paginas[0],
            indicePagina = indicePag,
        )
        sesion2.borrarHasta(100f, 50f)
        sesion2.finalizar()
        val ordenFinal = indicePag.consultarRect(
            com.conexion.apuntes.documento.RectanguloPt(0f, 0f, 300f, 120f),
        )
        assertTrue("El trazo whiteout debe seguir presente al final en Z", ordenFinal.last().id == whiteout.id)
    }

    @Test
    fun historialComandosSoportaMasDe100PasosUndoRedoYRespetaCapacidadMaxima() {
        val doc = Documento(docId = "hist-150", titulo = "Prueba 150 pasos")
        val historial = HistorialComandos(capacidadMaxima = 150)

        // Ejecutar 165 trazos (supera 100+ y prueba tope FIFO de 150)
        for (i in 0 until 165) {
            val trazo = ElementoPagina.Trazo(
                tool = HerramientaTrazo.PEN,
                colorArgb = ConstantesXopp.COLOR_TINTA_NEGRA_ARGB,
                anchoBase = 1.41f,
                puntos = floatArrayOf(i.toFloat(), 10f, i.toFloat() + 5f, 15f),
            )
            val efecto = historial.ejecutar(doc, ComandoDocumento.AgregarElemento(0, 0, trazo))
            assertEquals(0, efecto.paginaAfectada)
            assertEquals(1, efecto.operacionesJournal.size)
            assertTrue(efecto.operacionesJournal.first() is OperacionJournal.AgregarElemento)
        }

        assertEquals(165, doc.paginas[0].capas[0].elementos.size)
        assertEquals(150, historial.cantidadUndo)
        assertEquals(0, historial.cantidadRedo)

        // Deshacer 120 pasos seguidos (> 100 pasos)
        for (k in 0 until 120) {
            assertNotNull(historial.deshacer(doc))
        }
        assertEquals(45, doc.paginas[0].capas[0].elementos.size)
        assertEquals(30, historial.cantidadUndo)
        assertEquals(120, historial.cantidadRedo)

        // Rehacer 120 pasos seguidos
        for (k in 0 until 120) {
            assertNotNull(historial.rehacer(doc))
        }
        assertEquals(165, doc.paginas[0].capas[0].elementos.size)
        assertEquals(150, historial.cantidadUndo)
        assertEquals(0, historial.cantidadRedo)

        // Probar AgregarPagina, ActualizarPagina, AgregarCapa y ReemplazarElemento
        val efectoPag = historial.ejecutar(
            doc,
            ComandoDocumento.AgregarPagina(
                indice = 1,
                pagina = Pagina(
                    width = TamanoHojaPreset.A4.anchoVerticalPt,
                    height = TamanoHojaPreset.A4.altoVerticalPt,
                    fondo = FondoPagina.Solido(estilo = EstiloFondoSolido.RULED),
                ),
            ),
        )
        assertTrue(efectoPag.requiereReconstruirLayout)
        assertEquals(2, doc.cantidadPaginas)

        val efectoCapa = historial.ejecutar(doc, ComandoDocumento.AgregarCapa(0, 1, "Notas", true))
        assertTrue(efectoCapa.requiereReindexarPagina)
        assertEquals(2, doc.paginas[0].capas.size)

        // Revertir capa y página
        assertNotNull(historial.deshacer(doc))
        assertEquals(1, doc.paginas[0].capas.size)
        assertNotNull(historial.deshacer(doc))
        assertEquals(1, doc.cantidadPaginas)
    }

    @Test
    fun trazosHerramientasMvpYDivididosSon100CompatiblesConXournalpp138() {
        // 1. Bolígrafo con los 4 estilos, presión variable y relleno
        val trazoContinuoPresion = ElementoPagina.Trazo(
            tool = HerramientaTrazo.PEN,
            colorArgb = 0xFF002E99.toInt(), // xournalpp.gpl Dark Blue
            anchoBase = 1.41f,
            presiones = floatArrayOf(0.9f, 1.4f, 2.0f, 1.1f),
            puntos = floatArrayOf(40f, 60f, 100f, 65f, 160f, 60f, 220f, 65f, 280f, 60f),
            estiloLinea = EstiloLinea.PLAIN,
        )
        // Dividir ese trazo de presión variable por la mitad con MotorBorrador (modo standard)
        val division = MotorBorrador.dividirTrazoConCirculo(trazoContinuoPresion, cx = 160f, cy = 60f, radioPt = 18f)
        assertTrue(division.modificado)
        assertEquals(2, division.piezasResultantes.size)

        val trazoDash = ElementoPagina.Trazo(
            tool = HerramientaTrazo.PEN,
            colorArgb = 0xFFFF0000.toInt(), // xournal.gpl Red
            anchoBase = 2.26f,
            puntos = floatArrayOf(40f, 120f, 320f, 120f),
            estiloLinea = EstiloLinea.DASH,
        )
        val trazoDashDot = ElementoPagina.Trazo(
            tool = HerramientaTrazo.PEN,
            colorArgb = 0xFF008000.toInt(),
            anchoBase = 1.41f,
            puntos = floatArrayOf(40f, 150f, 320f, 150f),
            estiloLinea = EstiloLinea.DASHDOT,
        )
        val trazoDot = ElementoPagina.Trazo(
            tool = HerramientaTrazo.PEN,
            colorArgb = 0xFF3333CC.toInt(),
            anchoBase = 1.41f,
            puntos = floatArrayOf(40f, 180f, 320f, 180f),
            estiloLinea = EstiloLinea.DOT,
        )
        val trazoConRelleno = ElementoPagina.Trazo(
            tool = HerramientaTrazo.PEN,
            colorArgb = 0xFFED5353.toInt(),
            anchoBase = 1.41f,
            puntos = floatArrayOf(40f, 220f, 140f, 220f, 140f, 290f, 40f, 290f, 40f, 220f),
            rellenoAlpha = 128,
        )
        // 2. Resaltador semitransparente
        val resaltador = ElementoPagina.Trazo(
            tool = HerramientaTrazo.HIGHLIGHTER,
            colorArgb = 0x76FFE16B,
            anchoBase = 19.84f,
            puntos = floatArrayOf(40f, 340f, 360f, 340f),
        )
        // 3. Borrador whiteout (`<stroke tool="eraser">`)
        val whiteout = ElementoPagina.Trazo(
            tool = HerramientaTrazo.ERASER,
            colorArgb = ConstantesXopp.COLOR_PAPEL_BLANCO_ARGB,
            anchoBase = 19.84f,
            puntos = floatArrayOf(180f, 330f, 210f, 350f),
        )

        val capa = Capa(
            elementos = mutableListOf<ElementoPagina>().apply {
                addAll(division.piezasResultantes)
                add(trazoDash)
                add(trazoDashDot)
                add(trazoDot)
                add(trazoConRelleno)
                add(resaltador)
                add(whiteout)
            },
        )
        val doc = Documento(
            docId = "xopp-f35",
            titulo = "Interoperabilidad F3.5",
            paginas = mutableListOf(
                Pagina(
                    width = TamanoHojaPreset.A4.anchoVerticalPt,
                    height = TamanoHojaPreset.A4.altoVerticalPt,
                    fondo = FondoPagina.Solido(estilo = EstiloFondoSolido.GRAPH),
                    capas = mutableListOf(capa),
                ),
            ),
        )

        val archivoXopp = File(tempFolder.root, "f35_herramientas.xopp")
        CodecXopp.escribirArchivo(doc, archivoXopp)
        assertTrue(archivoXopp.length() > 100L)

        // Roundtrip fiel
        val leido = CodecXopp.leerArchivo(archivoXopp, "xopp-f35")
        val trazosLeidos = leido.paginas[0].capas[0].elementos.filterIsInstance<ElementoPagina.Trazo>()
        assertEquals(8, trazosLeidos.size)
        assertTrue(trazosLeidos[0].tienePresion)
        assertEquals(trazosLeidos[0].numPuntos - 1, trazosLeidos[0].presiones!!.size)
        assertEquals(EstiloLinea.DASH, trazosLeidos[2].estiloLinea)
        assertEquals(EstiloLinea.DASHDOT, trazosLeidos[3].estiloLinea)
        assertEquals(EstiloLinea.DOT, trazosLeidos[4].estiloLinea)
        assertEquals(128, trazosLeidos[5].rellenoAlpha)
        assertEquals(HerramientaTrazo.HIGHLIGHTER, trazosLeidos[6].tool)
        assertEquals(HerramientaTrazo.ERASER, trazosLeidos[7].tool)

        // Validación real contra Xournal++ 1.3.8 instalado en la PC
        val xournalExe = File("C:\\Program Files\\Xournal++\\bin\\xournalpp.exe")
        if (xournalExe.isFile) {
            val archivoPdf = File(tempFolder.root, "f35_exportado.pdf")
            val proc = ProcessBuilder(
                xournalExe.absolutePath,
                "-p",
                archivoPdf.absolutePath,
                archivoXopp.absolutePath,
            ).redirectErrorStream(true).start()
            val salida = proc.inputStream.bufferedReader().readText()
            val codigo = proc.waitFor()
            assertEquals("Xournal++ 1.3.8 falló al exportar:\n$salida", 0, codigo)
            assertTrue("Xournal++ no generó el PDF:\n$salida", archivoPdf.isFile && archivoPdf.length() > 1000L)
            assertFalse("Xournal++ reportó CRITICAL:\n$salida", salida.contains("CRITICAL", ignoreCase = true))
        }
    }

    @Test
    fun reordenarPaginaUndoRedoYJournalConservanOrden() {
        val p0 = Pagina(fondo = FondoPagina.Solido(estilo = EstiloFondoSolido.PLAIN))
        val p1 = Pagina(fondo = FondoPagina.Solido(estilo = EstiloFondoSolido.RULED))
        val p2 = Pagina(fondo = FondoPagina.Solido(estilo = EstiloFondoSolido.GRAPH))
        val doc = Documento(
            docId = "reord-test",
            titulo = "Reordenar",
            paginas = mutableListOf(p0, p1, p2),
        )
        val historial = HistorialComandos()

        val cmd = ComandoDocumento.ReordenarPagina(indiceOrigen = 0, indiceDestino = 2)
        val ef = historial.ejecutar(doc, cmd)
        assertTrue(ef.requiereReconstruirLayout)
        assertTrue(ef.requiereInvalidarTodasLasPaginas)
        assertEquals(1, ef.operacionesJournal.size)
        val op = ef.operacionesJournal.first() as OperacionJournal.ReordenarPagina
        assertEquals(0, op.indiceOrigen)
        assertEquals(2, op.indiceDestino)
        assertEquals(
            listOf(EstiloFondoSolido.RULED, EstiloFondoSolido.GRAPH, EstiloFondoSolido.PLAIN),
            doc.paginas.map { (it.fondo as FondoPagina.Solido).estilo },
        )

        val efUndo = historial.deshacer(doc)
        assertNotNull(efUndo)
        assertEquals(
            listOf(EstiloFondoSolido.PLAIN, EstiloFondoSolido.RULED, EstiloFondoSolido.GRAPH),
            doc.paginas.map { (it.fondo as FondoPagina.Solido).estilo },
        )

        val efRedo = historial.rehacer(doc)
        assertNotNull(efRedo)
        assertEquals(
            listOf(EstiloFondoSolido.RULED, EstiloFondoSolido.GRAPH, EstiloFondoSolido.PLAIN),
            doc.paginas.map { (it.fondo as FondoPagina.Solido).estilo },
        )
    }
}
