package com.conexion.apuntes.motor

import com.conexion.apuntes.datos.AccionSyncBidireccional
import com.conexion.apuntes.datos.MotorDecisionSyncBidireccional
import com.conexion.apuntes.datos.SincronizadorBidireccional
import com.conexion.apuntes.documento.Capa
import com.conexion.apuntes.documento.CodecXopp
import com.conexion.apuntes.documento.ConstantesXopp
import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.EstiloFondoSolido
import com.conexion.apuntes.documento.FondoPagina
import com.conexion.apuntes.documento.HerramientaTrazo
import com.conexion.apuntes.documento.JournalAutoguardado
import com.conexion.apuntes.documento.NodoLatex
import com.conexion.apuntes.documento.OperacionJournal
import com.conexion.apuntes.documento.Pagina
import com.conexion.apuntes.documento.ParserLatexPuro
import com.conexion.apuntes.documento.RectanguloPt
import com.conexion.apuntes.documento.TamanoHojaPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Base64
import kotlin.math.sin
import kotlin.random.Random

/**
 * Validación integral y prueba de estrés de Fase 5 (`F5.1`–`F5.5`):
 * - `F5.1`: `ParserLatexPuro` (ecuaciones, matrices, casos, entrada incompleta) + round-trip `<teximage>`.
 * - `F5.3`: `RelojAudioSincronizado` (pausa/reanudar, `fn`/`ts`) + round-trip `JournalAutoguardado` y `.xopp`.
 * - `F5.4`: `MotorDecisionSyncBidireccional` (4 decisiones anti-conflicto) + `parsearNotasSyncJson`.
 * - `F5.5`: Cuaderno de estrés **12 páginas, 7.500 trazos con presión, 22 imágenes/fórmulas, `<text>` y audio**,
 *   consultas espaciales `IndiceEspacialDocumento` a zoom `6x` (`< 15 ms` promedio), round-trip `.xopp` v4
 *   y exportación real sin errores ni `CRITICAL` con `xournalpp.exe -p`.
 */
class Fase5ExtrasYEstresTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val pngMinimo1x1: ByteArray = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8/5+hHgAHggJ/PchI7wAAAABJRU5ErkJggg==",
    )

    @Test
    fun parserLatexToleraFormulasComplejasEIncompletas() {
        val euler = ParserLatexPuro.parsear("""e^{i\pi} + 1 = 0""")
        assertTrue(euler is NodoLatex.Secuencia)

        val fraccion = ParserLatexPuro.parsear("""\frac{-b \pm \sqrt{b^2 - 4ac}}{2a}""")
        assertTrue(fraccion is NodoLatex.Fraccion)

        val integral = ParserLatexPuro.parsear("""\int_{0}^{\infty} e^{-x^2} dx = \frac{\sqrt{\pi}}{2}""")
        val hijosInt = (integral as NodoLatex.Secuencia).hijos
        assertTrue(hijosInt.any { it is NodoLatex.OperadorGrande && it.inferior != null && it.superior != null })

        val matriz = ParserLatexPuro.parsear("""\begin{pmatrix} a & b \\ c & d \end{pmatrix}""")
        val nodoMat = matriz as NodoLatex.Matriz
        assertEquals("pmatrix", nodoMat.entorno)
        assertEquals(2, nodoMat.filas.size)
        assertEquals(2, nodoMat.filas[0].size)

        val casos = ParserLatexPuro.parsear("""f(x) = \begin{cases} x & x \geq 0 \\ -x & x < 0 \end{cases}""")
        val hijosCasos = (casos as NodoLatex.Secuencia).hijos
        assertTrue(hijosCasos.any { it is NodoLatex.Matriz && it.entorno == "cases" })

        // Tolerancia a entrada incompleta mientras el usuario teclea
        val incompleta1 = ParserLatexPuro.parsear("""\frac{\alpha + \sqrt{""")
        assertNotNull(incompleta1)
        val incompleta2 = ParserLatexPuro.parsear("""\int_0^""")
        assertNotNull(incompleta2)
        val incompleta3 = ParserLatexPuro.parsear("""\vec{x} + \""")
        assertNotNull(incompleta3)
    }

    @Test
    fun relojAudioSincronizadoDescuentaPausasYPersisteEnJournalYXopp() {
        var ahora = 10_000L
        val reloj = RelojAudioSincronizado { ahora }
        assertFalse(reloj.grabando)

        reloj.iniciar("clase_fisica.m4a")
        ahora += 5_000L
        assertEquals(5_000L, reloj.transcurridoMs())

        // Pausa de 8 segundos que NO debe sumarse a los timestamps
        reloj.pausar()
        ahora += 8_000L
        assertEquals(5_000L, reloj.transcurridoMs())

        reloj.reanudar()
        ahora += 10_000L
        assertEquals(15_000L, reloj.transcurridoMs())

        val base = ElementoPagina.Trazo(
            tool = HerramientaTrazo.PEN,
            colorArgb = ConstantesXopp.COLOR_TINTA_NEGRA_ARGB,
            anchoBase = 1.41f,
            presiones = floatArrayOf(0.5f, 0.7f),
            puntos = floatArrayOf(40f, 40f, 120f, 60f),
        )
        val etiquetado = reloj.etiquetarTrazo(base)
        assertEquals(base.id, etiquetado.id)
        assertEquals("clase_fisica.m4a", etiquetado.audioFn)
        assertEquals(15_000L, etiquetado.audioTs)

        val total = reloj.detener()
        assertEquals(15_000L, total)
        assertFalse(reloj.grabando)
        assertNull(reloj.archivoActual)

        // Round-trip por JournalAutoguardado
        val doc = Documento(
            docId = "audio-test",
            titulo = "Clase Audio",
            paginas = mutableListOf(Pagina(capas = mutableListOf(Capa(nombre = "Capa 1")))),
        )
        val journal = JournalAutoguardado(File(tempFolder.root, "journal_root"))
        journal.registrar(
            "audio-test",
            OperacionJournal.AgregarElemento(0, 0, etiquetado),
            forzarDisco = true,
        )
        val docBase = Documento(
            docId = "audio-test",
            titulo = "Clase Audio",
            paginas = mutableListOf(Pagina(capas = mutableListOf(Capa(nombre = "Capa 1")))),
        )
        val recuperado = journal.recuperar("audio-test", docBase, repararEnSitio = false).documento!!
        val trazoRec = recuperado.paginas[0].capas[0].elementos[0] as ElementoPagina.Trazo
        assertEquals("clase_fisica.m4a", trazoRec.audioFn)
        assertEquals(15_000L, trazoRec.audioTs)

        // Round-trip por CodecXopp
        doc.paginas[0].capas[0].elementos.add(etiquetado)
        val xopp = File(tempFolder.root, "audio.xopp")
        CodecXopp.escribirArchivo(doc, xopp)
        val leido = CodecXopp.leerArchivo(xopp, "audio-test", "Clase Audio")
        val trazoXopp = leido.paginas[0].capas[0].elementos[0] as ElementoPagina.Trazo
        assertEquals("clase_fisica.m4a", trazoXopp.audioFn)
        assertEquals(15_000L, trazoXopp.audioTs)
    }

    @Test
    fun motorDecisionSyncBidireccionalCubreLos4CasosYParserJson() {
        // 1. Mismos hashes -> AL_DIA
        assertEquals(
            AccionSyncBidireccional.AL_DIA,
            MotorDecisionSyncBidireccional.decidir("aaa", "aaa", false, "aaa", true),
        )
        // 2. Solo cambió PC -> DESCARGAR_REMOTO
        assertEquals(
            AccionSyncBidireccional.DESCARGAR_REMOTO,
            MotorDecisionSyncBidireccional.decidir("aaa", "aaa", false, "bbb", true),
        )
        // 3. Solo cambió tableta (remoto sigue en base) -> SUBIR_LOCAL
        assertEquals(
            AccionSyncBidireccional.SUBIR_LOCAL,
            MotorDecisionSyncBidireccional.decidir("ccc", "aaa", true, "aaa", true),
        )
        // 3b. Remoto aún no existe y hay cambios locales -> SUBIR_LOCAL
        assertEquals(
            AccionSyncBidireccional.SUBIR_LOCAL,
            MotorDecisionSyncBidireccional.decidir("ccc", "", true, "", false),
        )
        // 4. Ambos cambiaron offline -> RESGUARDAR_CONFLICTO (nunca sobrescribir)
        assertEquals(
            AccionSyncBidireccional.RESGUARDAR_CONFLICTO,
            MotorDecisionSyncBidireccional.decidir("ccc", "aaa", true, "bbb", true),
        )
        // 4b. F5.A5: sin base previa registrada y con cambios locales -> SUBIR_LOCAL (no fabricar falsos "(conflicto PC)")
        assertEquals(
            AccionSyncBidireccional.SUBIR_LOCAL,
            MotorDecisionSyncBidireccional.decidir("ccc", "", true, "bbb", true),
        )
        // 4c. Sin cambios locales y sin base previa -> DESCARGAR_REMOTO si difiere
        assertEquals(
            AccionSyncBidireccional.DESCARGAR_REMOTO,
            MotorDecisionSyncBidireccional.decidir("aaa", "", false, "bbb", true),
        )

        val json = """
            [
              {
                "doc_id": "abc-123",
                "ruta": "Clases/Calculo/clase1.xopp",
                "ruta_xopp": "Clases/Calculo/clase1.xopp",
                "huella_xopp": "DEADBEEF",
                "mtime_xopp": 1700000000000,
                "titulo": "Clase 1",
                "materia": "Calculo"
              },
              {
                "doc_id": "",
                "titulo": "Invalido"
              }
            ]
        """.trimIndent()
        val parsed = SincronizadorBidireccional.parsearNotasSyncJson(json)
        assertEquals(1, parsed.size)
        assertEquals("abc-123", parsed[0].docId)
        assertEquals("DEADBEEF", parsed[0].huellaXopp)
        assertEquals("Clase 1", parsed[0].titulo)
    }

    @Test
    fun f5A4MarcadoresAudioEnHojaYListadoClipsRoundTripXopp() {
        val ancla = RelojAudioSincronizado.crearTrazoAnclaAudio(
            xPt = 84f,
            yPt = 128f,
            nombreArchivo = "audio_1767200000000.m4a",
            tsMs = 0L,
        )
        assertTrue(RelojAudioSincronizado.esTrazoAnclaAudio(ancla))
        assertEquals("audio_1767200000000.m4a", ancla.audioFn)
        assertEquals(0L, ancla.audioTs)

        val doc = Documento(
            docId = "doc_audio_hoja",
            titulo = "Audio directo",
            paginas = mutableListOf(
                Pagina(capas = mutableListOf(Capa(nombre = "Capa 1", elementos = mutableListOf(ancla)))),
            ),
        )
        val marcadores = RelojAudioSincronizado.extraerMarcadoresDeDocumento(doc)
        assertEquals(1, marcadores.size)
        assertEquals("audio_1767200000000.m4a", marcadores[0].archivo)
        assertEquals(84f, marcadores[0].xPt, 0.1f)
        assertEquals(128f, marcadores[0].yPt, 0.1f)

        // Round-trip completo en .xopp v4 conserva el marcador de audio
        val xopp = File(tempFolder.root, "audio_directo.xopp")
        CodecXopp.escribirArchivo(doc, xopp)
        val leido = CodecXopp.leerArchivo(xopp, "doc_audio_hoja", "Audio directo")
        val marcadoresLeidos = RelojAudioSincronizado.extraerMarcadoresDeDocumento(leido)
        assertEquals(1, marcadoresLeidos.size)
        assertEquals("audio_1767200000000.m4a", marcadoresLeidos[0].archivo)

        // Listado de clips .m4a en el directorio del cuaderno
        val dirDoc = tempFolder.newFolder("doc_audio_dir")
        File(dirDoc, "audio_100.m4a").writeBytes(byteArrayOf(1, 2, 3))
        File(dirDoc, "audio_200.m4a").writeBytes(byteArrayOf(4, 5, 6))
        File(dirDoc, "doc.xopp").writeBytes(byteArrayOf(7, 8))
        val clips = RelojAudioSincronizado.listarArchivosAudioEnDirectorio(dirDoc)
        assertEquals(listOf("audio_100.m4a", "audio_200.m4a"), clips.map { it.name })
    }

    @Test
    fun pruebaEstres12Paginas7500Trazos22ImagenesLatexYAudioZoom6x() {
        val rng = Random(42)
        val totalPaginas = 12
        val trazosPorPagina = 625 // 12 * 625 = 7.500 trazos
        val paginas = ArrayList<Pagina>(totalPaginas)

        for (p in 0 until totalPaginas) {
            val capa = Capa(nombre = "Capa 1")
            for (i in 0 until trazosPorPagina) {
                val nPts = 6
                val pts = FloatArray(nPts * 2)
                val pres = FloatArray(nPts)
                val baseX = 30f + (i % 25) * 21f
                val baseY = 30f + (i / 25) * 31f
                for (k in 0 until nPts) {
                    pts[k * 2] = baseX + k * 3.1f
                    pts[k * 2 + 1] = baseY + sin(k * 0.9f + rng.nextFloat()) * 4.5f
                    pres[k] = 0.25f + rng.nextFloat() * 0.65f
                }
                val esTrazoAudio = (p == 0 && i == 0)
                capa.elementos.add(
                    ElementoPagina.Trazo(
                        tool = if (i % 19 == 0) HerramientaTrazo.HIGHLIGHTER else HerramientaTrazo.PEN,
                        colorArgb = when {
                            i % 19 == 0 -> 0x76FFE16B
                            i % 5 == 0 -> 0xFF007AFF.toInt()
                            else -> ConstantesXopp.COLOR_TINTA_NEGRA_ARGB
                        },
                        anchoBase = if (i % 19 == 0) 12.0f else 1.41f,
                        presiones = if (i % 19 == 0) null else pres,
                        puntos = pts,
                        audioFn = if (esTrazoAudio) "clase.m4a" else null,
                        audioTs = if (esTrazoAudio) 15_000L else null,
                    ),
                )
            }

            // 22 objetos incrustados distribuidos (11 <image> + 11 <teximage>) en páginas 0..10
            if (p < 11) {
                capa.elementos.add(
                    ElementoPagina.Imagen(
                        left = 60f,
                        top = 120f,
                        right = 180f,
                        bottom = 220f,
                        pngBytes = pngMinimo1x1,
                    ),
                )
                capa.elementos.add(
                    ElementoPagina.TexImage(
                        left = 240f,
                        top = 120f,
                        right = 420f,
                        bottom = 175f,
                        latexText = """\int_{0}^{\infty} e^{-x^2}\,dx = \frac{\sqrt{\pi}}{2}""",
                        previewBytes = pngMinimo1x1,
                    ),
                )
            }
            if (p == 0) {
                capa.elementos.add(
                    ElementoPagina.Texto(
                        x = 60f,
                        y = 70f,
                        contenido = "Prueba de estrés Fase 5 — 7.500 trazos",
                        size = 14f,
                        colorArgb = ConstantesXopp.COLOR_TINTA_NEGRA_ARGB,
                        font = "Sans",
                    ),
                )
            }

            paginas.add(
                Pagina(
                    width = TamanoHojaPreset.A4.anchoVerticalPt,
                    height = TamanoHojaPreset.A4.altoVerticalPt,
                    fondo = FondoPagina.Solido(
                        colorArgb = ConstantesXopp.COLOR_PAPEL_BLANCO_ARGB,
                        estilo = EstiloFondoSolido.GRAPH,
                    ),
                    capas = mutableListOf(capa),
                ),
            )
        }

        val doc = Documento(
            docId = "estres-f5",
            titulo = "Estrés Fase 5",
            materiaCorta = "MAT",
            paginas = paginas,
        )

        // 1. Verificar construcción y velocidad de consultas espaciales a zoom 6x (tesela pequeña)
        val indice = IndiceEspacialDocumento()
        indice.reconstruir(doc)
        val totalConsultas = 240
        val t0Ns = System.nanoTime()
        var totalHits = 0
        for (c in 0 until totalConsultas) {
            val pagIdx = c % totalPaginas
            val x = (c * 37 % 480).toFloat()
            val y = (c * 53 % 700).toFloat()
            // Ventana equivalente a una tesela 512px a zoom ~6x (~90x90 pt)
            val hits = indice.obtenerPagina(pagIdx)!!.consultarRect(RectanguloPt(x, y, x + 90f, y + 90f))
            totalHits += hits.size
        }
        val promedioMs = ((System.nanoTime() - t0Ns) / 1_000_000.0) / totalConsultas
        assertTrue("Se esperaban hits espaciales en la región 6x", totalHits > 0)
        assertTrue("Consulta espacial 6x promedio (${"%.3f".format(promedioMs)} ms) excedió 15 ms", promedioMs < 15.0)

        // 2. Round-trip .xopp v4 completo
        val archivoXopp = File(tempFolder.root, "estres_f5.xopp")
        CodecXopp.escribirArchivo(doc, archivoXopp)
        assertTrue(archivoXopp.isFile && archivoXopp.length() > 10_000L)

        val leido = CodecXopp.leerArchivo(archivoXopp, "estres-f5", "Estrés Fase 5")
        assertEquals(totalPaginas, leido.cantidadPaginas)
        val cantTrazos = leido.paginas.sumOf { p -> p.capas.sumOf { c -> c.elementos.count { it is ElementoPagina.Trazo } } }
        val cantImgs = leido.paginas.sumOf { p -> p.capas.sumOf { c -> c.elementos.count { it is ElementoPagina.Imagen } } }
        val cantTex = leido.paginas.sumOf { p -> p.capas.sumOf { c -> c.elementos.count { it is ElementoPagina.TexImage } } }
        assertEquals(7_500, cantTrazos)
        assertEquals(11, cantImgs)
        assertEquals(11, cantTex)
        val trazoAudioLeido = leido.paginas[0].capas[0].elementos[0] as ElementoPagina.Trazo
        assertEquals("clase.m4a", trazoAudioLeido.audioFn)
        assertEquals(15_000L, trazoAudioLeido.audioTs)

        // 3. Validación real contra Xournal++ 1.3.8 CLI si está instalado en esta PC
        val xppExe = File("""C:\Program Files\Xournal++\bin\xournalpp.exe""")
        if (xppExe.isFile) {
            val pdfSalida = File(tempFolder.root, "estres_f5_xpp.pdf")
            val proc = ProcessBuilder(xppExe.absolutePath, "-p", pdfSalida.absolutePath, archivoXopp.absolutePath)
                .redirectErrorStream(true)
                .start()
            val salida = proc.inputStream.bufferedReader().use { it.readText() }
            val code = proc.waitFor()
            assertEquals("Xournal++ falló ($code): $salida", 0, code)
            assertFalse("Xournal++ reportó CRITICAL:\n$salida", salida.contains("CRITICAL"))
            assertTrue("El PDF exportado por Xournal++ debe existir y no estar vacío", pdfSalida.isFile && pdfSalida.length() > 5_000L)
        }
    }
}
