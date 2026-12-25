package com.conexion.apuntes

import com.conexion.apuntes.documento.CodecXopp
import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.FondoPagina
import com.conexion.apuntes.documento.HerramientaTrazo
import com.conexion.apuntes.documento.OrientacionPagina
import com.conexion.apuntes.documento.Pagina
import com.conexion.apuntes.documento.TamanoHojaPreset
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import javax.imageio.ImageIO

/**
 * Prueba de integración E2E real (F2.7 + Gate G2.1, G2.2, G2.3):
 * Android (`CodecXopp` + `Envio` + manifiestos `Drive`) ↔
 * Backend Windows real (`conexion/servidor.py` + `ingesta.py` + `almacen.py` + `miniaturas.py`) ↔
 * Xournal++ 1.3.8 real (`xournalpp.exe`).
 */
class IntegracionE2eFase2Test {

    @get:Rule
    val carpetaTemp = TemporaryFolder()

    @Test
    fun cicloCompletoTabletaPcDriveManifiestoYXournalppSinDuplicados() {
        val repoRaiz = detectarRaizProyecto() ?: return
        val xournalExe = File("C:\\Program Files\\Xournal++\\bin\\xournalpp.exe")

        val base = carpetaTemp.newFolder("e2e_f27")
        val raizApuntes = File(base, "Apuntes").apply { mkdirs() }
        val buzonDrive = File(base, "Apuntes-tableta").apply { mkdirs() }
        val bdPath = File(base, "indice_e2e.sqlite3")
        val toml = File(base, "conexion.toml")
        toml.writeText(
            """
            [rutas]
            raiz = "${raizApuntes.absolutePath.replace("\\", "/")}"
            buzon_tableta = "${buzonDrive.absolutePath.replace("\\", "/")}"
            entrada = "Entrada"
            apuntes = "Clases"
            duplicados = "_Duplicados"
            [pc]
            archivar = true
            [servidor]
            puerto = 0
            clave = "clave-e2e-f27"
            [portapapeles]
            activo = false
            [ocr]
            motor = "ninguno"
            [materias]
            "calc" = "Cálculo II"
            "discretas" = "Estructuras Discretas"
            """.trimIndent(),
            Charsets.UTF_8,
        )

        // Arrancar servidor.py real de Windows en un subproceso controlado sobre carpeta temporal
        val scriptSrv = File(base, "run_srv.py")
        scriptSrv.writeText(
            """
            import sys, threading, json
            from pathlib import Path
            sys.path.insert(0, r"${repoRaiz.absolutePath}")
            from conexion.config import cargar
            from conexion.almacen import Almacen
            from conexion.servidor import crear_servidor
            from conexion.ingesta import ingerir

            cfg = cargar(Path(r"${toml.absolutePath}"))
            cfg.base_datos = Path(r"${bdPath.absolutePath}")
            cfg.preparar()
            alm = Almacen(cfg.base_datos)
            srv = crear_servidor(cfg, alm, None)
            puerto = srv.server_address[1]
            t = threading.Thread(target=srv.serve_forever, daemon=True)
            t.start()
            print(f"READY:{puerto}", flush=True)
            for linea in sys.stdin:
                cmd = linea.strip()
                if cmd == "INGEST":
                    r = ingerir(cfg, alm, verboso=False, espera_estable=0.0)
                    print("INGEST_OK:" + json.dumps(r), flush=True)
                elif cmd == "QUIT":
                    break
            srv.shutdown()
            srv.server_close()
            alm.cerrar()
            print("BYE", flush=True)
            """.trimIndent(),
            Charsets.UTF_8,
        )

        val proc = ProcessBuilder("python", "-u", scriptSrv.absolutePath)
            .directory(repoRaiz)
            .redirectErrorStream(true)
            .start()

        val reader = proc.inputStream.bufferedReader(Charsets.UTF_8)
        val writer = proc.outputStream.bufferedWriter(Charsets.UTF_8)
        try {
            val readyLine = reader.readLine()
            assertTrue("El servidor Python no arrancó correctamente: $readyLine", readyLine != null && readyLine.startsWith("READY:"))
            val puerto = readyLine!!.substringAfter("READY:").trim().toInt()
            val host = "127.0.0.1:$puerto"

            fun ejecutarIngesta() {
                writer.write("INGEST\n")
                writer.flush()
                val resp = reader.readLine()
                assertTrue("Falló INGEST en backend Windows: $resp", resp != null && resp.startsWith("INGEST_OK:"))
            }

            val docId = "e2e_f27_001"
            val png = pngValido()
            val bgPdfBytes = pdfMinimo2Paginas()
            val dirLocal = File(base, "tableta_local").apply { mkdirs() }
            val localBg = File(dirLocal, "doc.xopp.bg.pdf").apply { writeBytes(bgPdfBytes) }
            val localXopp = File(dirLocal, "doc.xopp")
            val localPdf = File(dirLocal, "doc.pdf")

            // --- Versión 1 (Envío a PC vía HTTP con X-Doc-Id / X-Rol / X-Modificado) ---
            val docV1 = construirDocumentoPdf(docId, "Integrales E2E", png, numTrazosExtra = 1)
            CodecXopp.escribirArchivo(docV1, localXopp)
            localPdf.writeBytes(bgPdfBytes)

            Envio.subirAPcConClave("clave-e2e-f27", host, localBg, "Integrales E2E.xopp.bg.pdf", "calc", docId, Envio.ROL_BGPDF, "2026-12-25T10:00:00Z")
            Envio.subirAPcConClave("clave-e2e-f27", host, localXopp, "Integrales E2E.xopp", "calc", docId, Envio.ROL_XOPP, "2026-12-25T10:00:00Z")
            Envio.subirAPcConClave("clave-e2e-f27", host, localPdf, "Integrales E2E.pdf", "calc", docId, Envio.ROL_PDF, "2026-12-25T10:00:00Z")
            ejecutarIngesta()

            // --- Versión 2 (Misma materia, nuevo título y más trazos, re-envío a PC) ---
            val docV2 = construirDocumentoPdf(docId, "Integrales E2E v2", png, numTrazosExtra = 3)
            CodecXopp.escribirArchivo(docV2, localXopp)
            Envio.subirAPcConClave("clave-e2e-f27", host, localXopp, "Integrales E2E v2.xopp", "calc", docId, Envio.ROL_XOPP, "2026-12-25T11:00:00Z")
            Envio.subirAPcConClave("clave-e2e-f27", host, localPdf, "Integrales E2E v2.pdf", "calc", docId, Envio.ROL_PDF, "2026-12-25T11:00:00Z")
            ejecutarIngesta()

            // --- Versión 3 (Cambio de materia calc -> discretas llegando por buzón Drive con .conexion.json generado por Drive.java) ---
            val docV3 = construirDocumentoPdf(docId, "Grafos E2E Final", png, numTrazosExtra = 5)
            CodecXopp.escribirArchivo(docV3, localXopp)
            val carpetaDriveMat = File(buzonDrive, "discretas").apply { mkdirs() }
            localXopp.copyTo(File(carpetaDriveMat, "Grafos E2E Final.xopp"), overwrite = true)
            File(carpetaDriveMat, "Grafos E2E Final.xopp${Drive.SUFIJO_MANIFIESTO}").writeBytes(
                Drive.construirManifiestoJson(docId, Envio.ROL_XOPP, "Grafos E2E Final", "discretas", "2026-12-25T12:00:00Z", "Grafos E2E Final.xopp")
            )
            localPdf.copyTo(File(carpetaDriveMat, "Grafos E2E Final.pdf"), overwrite = true)
            File(carpetaDriveMat, "Grafos E2E Final.pdf${Drive.SUFIJO_MANIFIESTO}").writeBytes(
                Drive.construirManifiestoJson(docId, Envio.ROL_PDF, "Grafos E2E Final", "discretas", "2026-12-25T12:00:00Z", "Grafos E2E Final.pdf")
            )
            ejecutarIngesta()

            // === G2.2: 0 duplicados en Clases/ y _Duplicados/, 1 sola fila en /api/notas/sync ===
            val clasesDir = File(raizApuntes, "Clases")
            val archivosClases = clasesDir.walkTopDown().filter { it.isFile }.toList()
            val nombresClases = archivosClases.map { it.name }.sorted()
            assertEquals(
                listOf(
                    "2026-12-25_Grafos E2E Final.pdf",
                    "2026-12-25_Grafos E2E Final.xopp",
                    "2026-12-25_Grafos E2E Final.xopp.bg.pdf",
                ),
                nombresClases,
            )
            val duplicados = File(raizApuntes, "_Duplicados").walkTopDown().filter { it.isFile }.toList()
            assertEquals(emptyList<File>(), duplicados)

            val syncJson = pedirGet("http://$host/api/notas/sync", "clave-e2e-f27")
            val syncArr = JSONArray(syncJson)
            assertEquals(1, syncArr.length())
            val itemSync = syncArr.getJSONObject(0)
            assertEquals(docId, itemSync.getString("doc_id"))
            assertEquals("Estructuras Discretas", itemSync.getString("materia"))
            assertEquals("Grafos E2E Final", itemSync.getString("titulo"))

            // === G2.1: Xournal++ 1.3.8 abre el .xopp archivado en Clases/ (con su .xopp.bg.pdf renombrado!) sin errores ===
            val xoppArchivado = File(raizApuntes, itemSync.getString("ruta_xopp"))
            assertTrue(xoppArchivado.isFile)
            val reLeidoAndroid = CodecXopp.leerArchivo(xoppArchivado, docId = docId)
            assertEquals("Grafos E2E Final", reLeidoAndroid.titulo)
            assertEquals(2, reLeidoAndroid.cantidadPaginas)
            assertEquals(5, reLeidoAndroid.totalTrazos())

            if (xournalExe.isFile) {
                val pdfExportado = File(base, "exportado_desde_clases.pdf")
                val xpp = ProcessBuilder(
                    xournalExe.absolutePath,
                    "-p",
                    pdfExportado.absolutePath,
                    xoppArchivado.absolutePath,
                )
                    .directory(xoppArchivado.parentFile)
                    .redirectErrorStream(true)
                    .start()
                val salidaXpp = xpp.inputStream.bufferedReader().readText()
                val codeXpp = xpp.waitFor()
                assertEquals("Xournal++ 1.3.8 falló al abrir el .xopp archivado:\n$salidaXpp", 0, codeXpp)
                assertTrue("Xournal++ no confirmó PDF creado:\n$salidaXpp", salidaXpp.contains("PDF file successfully created"))
                assertTrue("Xournal++ reportó advertencias:\n$salidaXpp", !salidaXpp.contains("WARNING:", ignoreCase = true))
                assertTrue(pdfExportado.isFile && pdfExportado.length() > 500L)
            }

            // === G2.3: miniaturas.py extrae <preview> PNG instantáneamente del .xopp archivado ===
            val scriptThumb = File(base, "check_thumb.py")
            scriptThumb.writeText(
                """
                import sys
                from pathlib import Path
                sys.path.insert(0, r"${repoRaiz.absolutePath}")
                from conexion import miniaturas
                out = Path(r"${File(base, "thumb_e2e.png").absolutePath}")
                ok = miniaturas.generar(Path(r"${xoppArchivado.absolutePath}"), out)
                assert ok and out.is_file() and out.read_bytes().startswith(b"\x89PNG")
                print("MINIATURA_E2E_OK")
                """.trimIndent(),
                Charsets.UTF_8,
            )
            val thumbCheck = ProcessBuilder("python", scriptThumb.absolutePath)
                .redirectErrorStream(true)
                .start()
            val outThumb = thumbCheck.inputStream.bufferedReader().readText()
            assertEquals("Falló miniaturas.py:\n$outThumb", 0, thumbCheck.waitFor())
            assertTrue(outThumb.contains("MINIATURA_E2E_OK"))

            writer.write("QUIT\n")
            writer.flush()
            proc.waitFor()
        } finally {
            proc.destroyForcibly()
        }
    }

    private fun construirDocumentoPdf(docId: String, titulo: String, png: ByteArray, numTrazosExtra: Int): Documento {
        val p1 = Pagina.crear(
            preset = TamanoHojaPreset.A4,
            orientacion = OrientacionPagina.VERTICAL,
            fondo = FondoPagina.Pdf(domain = "attach", filename = CodecXopp.FILENAME_PDF_ATTACH, pageNo = 1),
        ).apply {
            for (i in 0 until numTrazosExtra) {
                capas[0].elementos.add(
                    ElementoPagina.Trazo(
                        tool = HerramientaTrazo.PEN,
                        colorArgb = 0xFF007AFF.toInt(),
                        anchoBase = 0.85f,
                        presiones = floatArrayOf(0.6f, 1.1f),
                        puntos = floatArrayOf(70f, 100f + i * 25f, 180f, 115f + i * 25f, 300f, 105f + i * 25f),
                    )
                )
            }
            capas[0].elementos.add(
                ElementoPagina.Imagen(left = 72f, top = 280f, right = 172f, bottom = 360f, pngBytes = png)
            )
            capas[0].elementos.add(
                ElementoPagina.Texto(x = 72f, y = 400f, font = "Sans", size = 14f, colorArgb = 0xFF1D1F24.toInt(), contenido = titulo)
            )
        }
        val p2 = Pagina.crear(
            preset = TamanoHojaPreset.A4,
            orientacion = OrientacionPagina.VERTICAL,
            fondo = FondoPagina.Pdf(domain = "attach", filename = CodecXopp.FILENAME_PDF_ATTACH, pageNo = 2),
        )
        return Documento(
            docId = docId,
            titulo = titulo,
            materiaCorta = "calc",
            paginas = mutableListOf(p1, p2),
            pdfAdjunto = CodecXopp.FILENAME_PDF_ATTACH,
            previewPng = png,
        )
    }

    private fun pedirGet(urlStr: String, clave: String): String {
        val con = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5000
            readTimeout = 5000
            setRequestProperty("X-Clave", clave)
        }
        try {
            assertEquals(200, con.responseCode)
            return con.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            con.disconnect()
        }
    }

    private fun detectarRaizProyecto(): File? {
        var dir = File(System.getProperty("user.dir") ?: ".").canonicalFile
        repeat(4) {
            if (File(dir, "conexion/servidor.py").isFile) return dir
            dir = dir.parentFile ?: return null
        }
        return null
    }

    private fun pngValido(): ByteArray {
        val img = BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.color = Color(0x00, 0x7A, 0xFF, 0xFF)
        g.fillRect(0, 0, 16, 16)
        g.dispose()
        val baos = ByteArrayOutputStream()
        ImageIO.write(img, "png", baos)
        return baos.toByteArray()
    }

    private fun pdfMinimo2Paginas(): ByteArray {
        val out = ByteArrayOutputStream()
        fun w(s: String) = out.write(s.toByteArray(Charsets.US_ASCII))
        w("%PDF-1.4\n")
        val objs = listOf(
            "1 0 obj << /Type /Catalog /Pages 2 0 R >> endobj\n",
            "2 0 obj << /Type /Pages /Kids [3 0 R 4 0 R] /Count 2 >> endobj\n",
            "3 0 obj << /Type /Page /Parent 2 0 R /MediaBox [0 0 595.28 841.89] /Resources << >> >> endobj\n",
            "4 0 obj << /Type /Page /Parent 2 0 R /MediaBox [0 0 595.28 841.89] /Resources << >> >> endobj\n",
        )
        val offs = IntArray(objs.size)
        for (i in objs.indices) {
            offs[i] = out.size()
            w(objs[i])
        }
        val sx = out.size()
        w("xref\n0 ${objs.size + 1}\n0000000000 65535 f \n")
        for (off in offs) w(String.format(java.util.Locale.ROOT, "%010d 00000 n \n", off))
        w("trailer << /Size ${objs.size + 1} /Root 1 0 R >>\nstartxref\n$sx\n%%EOF\n")
        return out.toByteArray()
    }
}
