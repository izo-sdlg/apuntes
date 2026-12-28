package com.conexion.apuntes.documento

import com.conexion.apuntes.Envio
import com.conexion.apuntes.motor.RenderizadorPreview
import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class AutoguardadoYSyncF38Test {

    @get:Rule
    val carpetaTemp = TemporaryFolder()

    @Test
    fun escritorDebouncedAgrupaRafagasYCumplePresupuestoMenorA2ms() {
        val raiz = carpetaTemp.newFolder("files_debounced")
        val journal = JournalAutoguardado.desdeFilesDir(raiz)
        val docId = "deb_perf_001"
        val docBase = Documento(docId = docId, titulo = "Cálculo II - Ráfaga")
        CodecXopp.escribirArchivo(docBase, journal.rutas(docId).archivoXopp)

        val totalTrazos = 80
        val puntos = FloatArray(32) { it * 2.0f }
        val presiones = FloatArray(15) { 0.85f }

        EscritorJournalDebounced(
            journal = journal,
            debounceMs = 40L,
            maxEsperaMs = 150L,
            umbralLoteInmediato = 12,
        ).use { escritor ->
            val inicioUiNs = System.nanoTime()
            for (i in 0 until totalTrazos) {
                val trazo = ElementoPagina.Trazo(
                    anchoBase = 0.85f,
                    presiones = presiones,
                    puntos = puntos,
                    id = 20_000L + i,
                )
                escritor.encolar(docId, OperacionJournal.AgregarElemento(0, 0, trazo))
            }
            val uiMsPorTrazo = ((System.nanoTime() - inicioUiNs) / 1_000_000.0) / totalTrazos
            assertTrue(
                "Encolado en hilo UI demasiado lento: ${"%.3f".format(uiMsPorTrazo)} ms/trazo",
                uiMsPorTrazo < 1.0,
            )

            escritor.vaciarSincrono(docId, forzarDisco = false)
            val m = escritor.metricas()
            assertEquals(totalTrazos.toLong(), m.totalOperacionesEscritas)
            assertTrue(
                "Debe coalescer operaciones en menos volcados que trazos: volcados=${m.totalVolcadosDisco}",
                m.totalVolcadosDisco < totalTrazos,
            )
            assertTrue(
                "Escritura incremental superó presupuesto de 2 ms/trazo: ${"%.3f".format(m.promedioMsPorOperacion)} ms",
                m.promedioMsPorOperacion < 2.0,
            )
        }

        // Verificar recuperación íntegra sobre doc.xopp base tras cierre abrupto simulado
        val journalReinicio = JournalAutoguardado.desdeFilesDir(raiz)
        assertTrue(journalReinicio.existeJournal(docId))
        val baseLeida = CodecXopp.leerArchivo(journalReinicio.rutas(docId).archivoXopp, docId = docId)
        val rec = journalReinicio.recuperar(docId, baseLeida)
        assertEquals(0, rec.registrosCorruptosOmitidos)
        assertEquals(totalTrazos, rec.registrosAplicados)
        assertEquals(totalTrazos, rec.documento!!.totalTrazos())
    }

    @Test
    fun simulacionCaidaTrasDebounceAutomaticoConservaCeroPerdida() {
        val raiz = carpetaTemp.newFolder("files_crash_debounced")
        val journal = JournalAutoguardado.desdeFilesDir(raiz)
        val docId = "crash_f38_01"
        val docInicial = Documento(docId = docId, titulo = "Apunte antes de force-stop")
        CodecXopp.escribirArchivo(docInicial, journal.rutas(docId).archivoXopp)

        val escritor = EscritorJournalDebounced(
            journal = journal,
            debounceMs = 35L,
            maxEsperaMs = 100L,
            umbralLoteInmediato = 16,
        )
        try {
            val t1 = ElementoPagina.Trazo(puntos = floatArrayOf(10f, 10f, 120f, 80f), id = 301L)
            val t2 = ElementoPagina.Trazo(puntos = floatArrayOf(40f, 120f, 200f, 180f), id = 302L)
            val pag2 = Pagina.crear(TamanoHojaPreset.A4)
            val t3 = ElementoPagina.Trazo(puntos = floatArrayOf(15f, 30f, 95f, 60f), id = 303L)

            escritor.encolar(docId, OperacionJournal.AgregarElemento(0, 0, t1))
            escritor.encolar(docId, OperacionJournal.AgregarElemento(0, 0, t2))
            escritor.encolar(docId, OperacionJournal.AgregarPagina(1, pag2))
            escritor.encolar(docId, OperacionJournal.AgregarElemento(1, 0, t3))

            // Esperar a que el temporizador de debounce vuelque solo (sin llamar vaciarSincrono ni close)
            val deadline = System.currentTimeMillis() + 1_500L
            while (escritor.metricas().totalOperacionesEscritas < 4L && System.currentTimeMillis() < deadline) {
                Thread.sleep(15L)
            }
            assertEquals(4L, escritor.metricas().totalOperacionesEscritas)

            // Simular SIGKILL leyendo desde una instancia nueva sin haber compilado doc.xopp
            val journalTrasCaida = JournalAutoguardado.desdeFilesDir(raiz)
            val base = CodecXopp.leerArchivo(journalTrasCaida.rutas(docId).archivoXopp, docId = docId)
            assertEquals(0, base.totalTrazos()) // doc.xopp aún no se compiló

            val rec = journalTrasCaida.recuperar(docId, base, repararEnSitio = true)
            assertEquals(0, rec.registrosCorruptosOmitidos)
            val docRec = rec.documento!!
            assertEquals(2, docRec.cantidadPaginas)
            assertEquals(3, docRec.totalTrazos())
            assertEquals(listOf(t1, t2), docRec.paginas[0].capas[0].elementos)
            assertEquals(listOf(t3), docRec.paginas[1].capas[0].elementos)
        } finally {
            escritor.close()
        }
    }

    @Test
    fun compactacionWalConEdicionesConcurrentesNoPierdeNiDuplicaTrazos() {
        val raiz = carpetaTemp.newFolder("files_wal")
        val journal = JournalAutoguardado.desdeFilesDir(raiz)
        val docId = "wal_doc_007"
        val doc = Documento(docId = docId, titulo = "Checkpoint WAL")
        CodecXopp.escribirArchivo(doc, journal.rutas(docId).archivoXopp)

        EscritorJournalDebounced(journal = journal, debounceMs = 40L).use { escritor ->
            // 1) Trazos 1..5 antes de la instantánea
            val trazosAntes = (1..5).map { i ->
                ElementoPagina.Trazo(
                    puntos = floatArrayOf(i * 10f, 20f, i * 10f + 30f, 50f),
                    id = 400L + i,
                )
            }
            for (t in trazosAntes) {
                doc.paginas[0].capas[0].elementos.add(t)
                escritor.encolar(docId, OperacionJournal.AgregarElemento(0, 0, t))
            }
            val genSnapshot = escritor.generacionActual(docId)
            val snapshot = doc.copiarSnapshotLigero()

            // 2) Mientras `doc.xopp` se compila en segundo plano, llegan trazos 6..8
            val trazosDurante = (6..8).map { i ->
                ElementoPagina.Trazo(
                    puntos = floatArrayOf(i * 10f, 100f, i * 10f + 30f, 130f),
                    id = 400L + i,
                )
            }
            for (t in trazosDurante) {
                doc.paginas[0].capas[0].elementos.add(t)
                escritor.encolar(docId, OperacionJournal.AgregarElemento(0, 0, t))
            }

            // 3) Termina la compilación de `snapshot` (1..5) y hace checkpoint hasta `genSnapshot`
            CodecXopp.escribirArchivo(snapshot, journal.rutas(docId).archivoXopp)
            escritor.confirmarCompilacionHasta(docId, genSnapshot)

            // Debe conservar journal.bin con ÚNICAMENTE los trazos 6..8
            assertTrue(journal.existeJournal(docId))
            assertTrue(escritor.requiereCompilacion(docId))
            assertEquals(3, escritor.operacionesSinCompilar(docId))

            // Verificar recuperación: doc.xopp (1..5) + journal.bin (6..8) == exactos 8 trazos, 0 duplicados!
            val base1 = CodecXopp.leerArchivo(journal.rutas(docId).archivoXopp, docId = docId)
            assertEquals(5, base1.totalTrazos())
            val rec1 = journal.recuperar(docId, base1)
            assertEquals(0, rec1.registrosCorruptosOmitidos)
            assertEquals(3, rec1.registrosAplicados)
            val docRec1 = rec1.documento!!
            assertEquals(8, docRec1.totalTrazos())
            val elementosRec = docRec1.paginas[0].capas[0].elementos.map { it as ElementoPagina.Trazo }
            assertEquals((1..8).map { it * 10f }, elementosRec.map { it.x(0) })
            assertEquals(listOf(406L, 407L, 408L), elementosRec.takeLast(3).map { it.id })

            // 4) Segunda compilación sin más ediciones -> borra journal.bin completamente
            val genFinal = escritor.generacionActual(docId)
            val snapFinal = doc.copiarSnapshotLigero()
            CodecXopp.escribirArchivo(snapFinal, journal.rutas(docId).archivoXopp)
            escritor.confirmarCompilacionHasta(docId, genFinal)

            assertFalse(journal.existeJournal(docId))
            assertFalse(escritor.requiereCompilacion(docId))
            val baseFinal = CodecXopp.leerArchivo(journal.rutas(docId).archivoXopp, docId = docId)
            assertEquals(8, baseFinal.totalTrazos())
        }
    }

    @Test
    fun escritorDebouncedSoportaEscrituraConcurrenteMultiHiloSinCorrupcion() {
        val raiz = carpetaTemp.newFolder("files_mt")
        val journal = JournalAutoguardado.desdeFilesDir(raiz)
        val docId = "mt_doc_999"
        CodecXopp.escribirArchivo(Documento(docId = docId), journal.rutas(docId).archivoXopp)

        val hilos = 4
        val trazosPorHilo = 25
        val latch = CountDownLatch(hilos)

        EscritorJournalDebounced(journal = journal, debounceMs = 15L, umbralLoteInmediato = 6).use { escritor ->
            for (h in 0 until hilos) {
                thread {
                    try {
                        for (i in 0 until trazosPorHilo) {
                            val id = (h + 1) * 1000L + i
                            val t = ElementoPagina.Trazo(
                                puntos = floatArrayOf(i.toFloat(), h.toFloat(), i + 5f, h + 5f),
                                id = id,
                            )
                            escritor.encolar(docId, OperacionJournal.AgregarElemento(0, 0, t))
                            if (i % 10 == 0) {
                                escritor.vaciarSincrono(docId, forzarDisco = false)
                            }
                        }
                    } finally {
                        latch.countDown()
                    }
                }
            }
            assertTrue(latch.await(5, TimeUnit.SECONDS))
            escritor.vaciarSincrono(docId, forzarDisco = false)
        }

        val base = CodecXopp.leerArchivo(journal.rutas(docId).archivoXopp, docId = docId)
        val rec = journal.recuperar(docId, base)
        assertEquals(0, rec.registrosCorruptosOmitidos)
        assertEquals(hilos * trazosPorHilo, rec.documento!!.totalTrazos())
    }

    @Test
    fun snapshotLigeroEsRapidoYAisladoDeMutacionesPosteriores() {
        val doc = Documento(docId = "snap_fast_01", titulo = "Nota densa")
        val capa = doc.paginas[0].capas[0]
        repeat(2_500) { i ->
            capa.elementos.add(
                ElementoPagina.Trazo(
                    puntos = floatArrayOf(i.toFloat(), 0f, i + 10f, 15f),
                    id = 50_000L + i,
                )
            )
        }

        val t0 = System.nanoTime()
        val snap = doc.copiarSnapshotLigero()
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000.0
        assertTrue("copiarSnapshotLigero demasiado lento: ${"%.2f".format(elapsedMs)} ms", elapsedMs < 25.0)
        assertEquals(2_500, snap.totalTrazos())

        // Mutar original después de tomar snapshot
        doc.titulo = "Título modificado"
        capa.elementos.removeAt(0)
        doc.paginas.add(Pagina.crear(TamanoHojaPreset.A5))

        // Snapshot permanece intacto
        assertEquals("Nota densa", snap.titulo)
        assertEquals(1, snap.cantidadPaginas)
        assertEquals(2_500, snap.totalTrazos())
    }

    @Test
    fun calculoDimensionesPreviewConservaRelacionDeAspecto() {
        val a4V = TamanoHojaPreset.A4.dimensiones(OrientacionPagina.VERTICAL)
        val (wV, hV, _) = RenderizadorPreview.calcularDimensionesPreview(a4V.anchoPt, a4V.altoPt, 480)
        assertEquals(480, hV)
        assertEquals(339, wV)

        val a4H = TamanoHojaPreset.A4.dimensiones(OrientacionPagina.HORIZONTAL)
        val (wH, hH, _) = RenderizadorPreview.calcularDimensionesPreview(a4H.anchoPt, a4H.altoPt, 480)
        assertEquals(480, wH)
        assertEquals(339, hH)
    }

    @Test
    fun flujoCompilacionYEnvioLoteDualIncluyePreviewEnXoppYCabecerasDocId() {
        val raiz = carpetaTemp.newFolder("files_sync_f38")
        val journal = JournalAutoguardado.desdeFilesDir(raiz)
        val docId = "sync_f38_99"
        val pngPreview = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 9, 8, 7, 6)

        val doc = Documento(
            docId = docId,
            titulo = "Tema 07 Integrales",
            materiaCorta = "calc",
            previewPng = pngPreview,
        )
        doc.paginas[0].capas[0].elementos.add(
            ElementoPagina.Trazo(puntos = floatArrayOf(40f, 50f, 240f, 90f), anchoBase = 0.85f)
        )

        val rutas = journal.rutas(docId)
        rutas.asegurarDirectorio()
        CodecXopp.escribirArchivo(doc, rutas.archivoXopp)
        val pdfExport = File(rutas.directorio, "doc.pdf")
        ExportadorPdf.exportarCuadernoConPdfBoxPuro(doc, pdfExport)

        // Validar <preview> embebido extraíble por Windows miniaturas.py / CodecXopp
        val previewExtraido = CodecXopp.extraerPreviewPng(rutas.archivoXopp)
        assertNotNull(previewExtraido)
        assertArrayEquals(pngPreview, previewExtraido)
        assertTrue(pdfExport.isFile && pdfExport.length() > 200L)

        // Verificar envío del lote dual (.xopp + .pdf) con X-Doc-Id y X-Rol a servidor PC simulado
        val recibidos = CopyOnWriteArrayList<Pair<String, String>>()
        val srv = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        srv.createContext("/api/subir") { ex ->
            val docHdr = URLDecoder.decode(ex.requestHeaders.getFirst("X-Doc-Id") ?: "", "UTF-8")
            val rolHdr = URLDecoder.decode(ex.requestHeaders.getFirst("X-Rol") ?: "", "UTF-8")
            ex.requestBody.readBytes()
            recibidos.add(docHdr to rolHdr)
            val ok = """{"ok":true}""".toByteArray(StandardCharsets.UTF_8)
            ex.sendResponseHeaders(200, ok.size.toLong())
            ex.responseBody.use { it.write(ok) }
        }
        srv.start()
        try {
            val host = "127.0.0.1:${srv.address.port}"
            val ts = Envio.ahoraIsoUtc()
            Envio.subirAPcConClave("k", host, rutas.archivoXopp, "Tema 07 Integrales.xopp", "calc", docId, Envio.ROL_XOPP, ts)
            Envio.subirAPcConClave("k", host, pdfExport, "Tema 07 Integrales.pdf", "calc", docId, Envio.ROL_PDF, ts)
            assertEquals(listOf(docId to "xopp", docId to "pdf"), recibidos.toList())
        } finally {
            srv.stop(0)
        }
    }
}
