package com.conexion.apuntes.desktop.red

import com.conexion.apuntes.desktop.datos.BaseDatosDesktop
import com.conexion.apuntes.desktop.datos.ConfigConexionDesktop
import com.conexion.apuntes.desktop.datos.NotaIndexada
import com.conexion.apuntes.desktop.datos.VigilanteDrive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.Socket
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class ServidorLocalDesktopTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private data class RespuestaHttp(
        val codigo: Int,
        val cuerpo: ByteArray,
        val cabeceras: Map<String, List<String>>,
    ) {
        val texto: String get() = String(cuerpo, StandardCharsets.UTF_8)
        fun cabecera(nombre: String): String? =
            cabeceras.entries.firstOrNull { it.key?.equals(nombre, ignoreCase = true) == true }
                ?.value
                ?.firstOrNull()
    }

    private fun crearEntorno(clave: String = "abcde-23456"): Triple<ConfigConexionDesktop, BaseDatosDesktop, File> {
        val dirApp = tempFolder.newFolder("appdata_${System.nanoTime()}")
        val raiz = tempFolder.newFolder("apuntes_${System.nanoTime()}")
        val cfg = ConfigConexionDesktop(
            raiz = raiz,
            entrada = File(raiz, "Entrada"),
            apuntes = File(raiz, "Clases"),
            duplicados = File(raiz, "_Duplicados"),
            baseDatosLocal = File(dirApp, "indice.sqlite3"),
            puerto = 0,
            clave = clave,
            materiasAlias = linkedMapOf(
                "calc" to "Cálculo II",
                "calculo ii" to "Cálculo II",
                "arqui" to "Arquitectura de Computadores",
                "discretas" to "Estructuras Discretas",
                "hist" to "Historia Oculta",
            ),
            materiasOcultas = setOf("historia oculta"),
        )
        cfg.prepararDirectorios()
        val bd = BaseDatosDesktop(cfg.baseDatosLocal)
        return Triple(cfg, bd, dirApp)
    }

    private fun http(
        puerto: Int,
        ruta: String,
        metodo: String = "GET",
        cabeceras: Map<String, String> = emptyMap(),
        cuerpo: ByteArray? = null,
        readTimeoutMs: Int = 10_000,
    ): RespuestaHttp {
        val con = (URI("http://127.0.0.1:$puerto$ruta").toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = metodo
            connectTimeout = 4_000
            readTimeout = readTimeoutMs
            instanceFollowRedirects = false
            for ((k, v) in cabeceras) {
                setRequestProperty(k, v)
            }
            if (cuerpo != null) {
                doOutput = true
                setFixedLengthStreamingMode(cuerpo.size)
                outputStream.use { it.write(cuerpo) }
            }
        }
        return try {
            val code = con.responseCode
            val stream = if (code in 200..399) con.inputStream else con.errorStream
            val bytes = if (stream != null) {
                stream.use { entrada ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    var n: Int
                    while (entrada.read(buf).also { n = it } > 0) {
                        out.write(buf, 0, n)
                    }
                    out.toByteArray()
                }
            } else {
                ByteArray(0)
            }
            RespuestaHttp(code, bytes, con.headerFields)
        } finally {
            con.disconnect()
        }
    }

    private fun codificarCabeceraAndroid(valor: String): String =
        URLEncoder.encode(valor, "UTF-8").replace("+", "%20")

    @Test
    fun autenticacionClaveValidaXClaveQueryCookieYRechaza401() {
        val (cfg, bd, _) = crearEntorno(clave = "k7m9p-3x5q8")
        val webDir = tempFolder.newFolder("web_test")
        File(webDir, "visor.html").writeText("<html><body>Visor OK</body></html>", StandardCharsets.UTF_8)
        File(webDir, "visor.css").writeText("body { margin: 0; }", StandardCharsets.UTF_8)

        bd.use {
            PortapapelesMemoriaServidor().use { papel ->
                ServidorLocalDesktop(
                    config = cfg,
                    baseDatos = bd,
                    portapapeles = papel,
                    host = "127.0.0.1",
                    puertoSolicitado = 0,
                    directorioWeb = webDir,
                ).use { srv ->
                    assertTrue(srv.iniciar())
                    val p = srv.puertoActivo
                    assertTrue(p > 0)

                    // Sin clave -> 401 en todos los endpoints
                    assertEquals(401, http(p, "/api/estado").codigo)
                    assertEquals(401, http(p, "/api/materias").codigo)
                    assertEquals(401, http(p, "/api/buscar").codigo)
                    assertEquals(401, http(p, "/api/notas/sync").codigo)
                    assertEquals(401, http(p, "/api/portapapeles").codigo)
                    assertEquals(401, http(p, "/api/portapapeles/imagen").codigo)
                    assertEquals(401, http(p, "/archivo/1").codigo)
                    assertEquals(401, http(p, "/archivo/xopp/doc_1").codigo)
                    assertEquals(401, http(p, "/api/subir", metodo = "POST", cuerpo = "abc".toByteArray()).codigo)

                    // Clave incorrecta -> 401
                    assertEquals(401, http(p, "/api/estado", cabeceras = mapOf("X-Clave" to "mala")).codigo)
                    assertEquals(401, http(p, "/api/estado?k=mala").codigo)
                    assertEquals(401, http(p, "/api/estado", cabeceras = mapOf("Cookie" to "conexion_k=k7m9p-3x5q8extra")).codigo)

                    // 1. Cabecera X-Clave (Android) -> 200
                    val rHeader = http(p, "/api/estado", cabeceras = mapOf("X-Clave" to "k7m9p-3x5q8"))
                    assertEquals(200, rHeader.codigo)
                    assertTrue(rHeader.texto.contains("\"total\":0"))

                    // 2. Query ?k= -> 200 + Set-Cookie en /
                    val rRoot = http(p, "/?k=k7m9p-3x5q8")
                    assertEquals(200, rRoot.codigo)
                    assertTrue(rRoot.texto.contains("Visor OK"))
                    assertTrue(rRoot.cabecera("Set-Cookie").orEmpty().contains("conexion_k=k7m9p-3x5q8"))

                    // 3. Cookie exacta -> 200
                    val rCookie = http(
                        p,
                        "/visor.css",
                        cabeceras = mapOf("Cookie" to "otro=1; conexion_k=k7m9p-3x5q8"),
                    )
                    assertEquals(200, rCookie.codigo)
                    assertTrue(rCookie.texto.contains("margin"))
                }
            }
        }
    }

    @Test
    fun endpointsEstadoMateriasBuscarNotasSyncYActualizarMetadatosSonRetrocompatibles() {
        val (cfg, bd, _) = crearEntorno(clave = "clave-sync-1")
        val dirCalc = File(cfg.apuntes, "Cálculo II/2026-12").apply { mkdirs() }
        val archXopp = File(dirCalc, "2026-12-29_Integrales.xopp").apply {
            writeBytes("xopp-binario-integrales-v4".toByteArray())
        }
        val archPdf = File(dirCalc, "2026-12-29_Integrales.pdf").apply {
            writeBytes("%PDF-1.4\n%contenido\n%%EOF\n".toByteArray())
        }
        val dirFis = File(cfg.apuntes, "Física II/2026-12").apply { mkdirs() }
        val archFis = File(dirFis, "2026-12-28_Ondas.xopp").apply {
            writeBytes("xopp-ondas".toByteArray())
        }

        bd.use {
            val id1 = bd.upsertNota(
                NotaIndexada(
                    docId = "doc_calc_99",
                    ruta = archPdf.absolutePath,
                    rutaXopp = archXopp.absolutePath,
                    titulo = "Integración por partes",
                    materia = "Cálculo II",
                    fecha = "2026-12-29",
                    tipo = "pdf",
                    bytes = 12_288L,
                    huella = "sha_pdf_99",
                    etiquetas = "examen, parcial",
                    texto = "Teorema fundamental y sustitución trigonométrica",
                    ocrEstado = "pendiente",
                    modificadoEn = "2026-12-29T18:00:00Z",
                    modificadoMs = 2000L,
                ),
            )
            bd.upsertNota(
                NotaIndexada(
                    docId = "doc_fis_02",
                    ruta = archFis.absolutePath,
                    rutaXopp = archFis.absolutePath,
                    titulo = "Ondas estacionarias",
                    materia = "Física II",
                    fecha = "2026-12-28",
                    tipo = "xopp",
                    bytes = 4_096L,
                    huella = "sha_fis_02",
                    ocrEstado = "hecho",
                    modificadoMs = 1000L,
                ),
            )

            ServidorLocalDesktop(
                config = cfg,
                baseDatos = bd,
                host = "127.0.0.1",
                puertoSolicitado = 0,
            ).use { srv ->
                assertTrue(srv.iniciar())
                val p = srv.puertoActivo
                val auth = mapOf("X-Clave" to cfg.clave)

                // 1. GET /api/estado
                val rEstado = http(p, "/api/estado", cabeceras = auth)
                assertEquals(200, rEstado.codigo)
                assertTrue(rEstado.texto.contains("\"total\":2"))
                assertTrue(rEstado.texto.contains("\"pendientes_ocr\":1"))

                // 2. GET /api/materias (configuradas con alias corto + usadas en BD, sin ocultas)
                val rMat = http(p, "/api/materias", cabeceras = auth)
                assertEquals(200, rMat.codigo)
                assertTrue(rMat.texto.contains("{\"nombre\":\"Cálculo II\",\"corto\":\"calc\"}"))
                assertTrue(rMat.texto.contains("{\"nombre\":\"Arquitectura de Computadores\",\"corto\":\"arqui\"}"))
                assertTrue(rMat.texto.contains("{\"nombre\":\"Física II\",\"corto\":\"Física II\"}"))
                assertFalse("No debe exponer materias ocultas", rMat.texto.contains("Historia Oculta"))

                // 3. GET /api/buscar (FTS5 sin tildes + filtro de materia + ruta POSIX relativa)
                val rBuscar = http(
                    p,
                    "/api/buscar?q=calculo+integracion&materia=${codificarCabeceraAndroid("Cálculo II")}",
                    cabeceras = auth,
                )
                assertEquals(200, rBuscar.codigo)
                assertTrue(rBuscar.texto.contains("\"id\":$id1"))
                assertTrue(rBuscar.texto.contains("\"kb\":12"))
                assertTrue(rBuscar.texto.contains("\"etiquetas\":[\"examen\",\"parcial\"]"))
                assertTrue(
                    "Debe devolver ruta relativa POSIX sin exponer ruta Windows absoluta",
                    rBuscar.texto.contains("\"ruta\":\"Clases/Cálculo II/2026-12/2026-12-29_Integrales.pdf\""),
                )
                assertFalse(rBuscar.texto.contains("doc_fis_02"))

                // 4. GET /api/notas/sync (SHA-256 real y mtime_xopp > 0)
                val shaEsperado = VigilanteDrive.sha256Archivo(archXopp)
                val rSync = http(p, "/api/notas/sync", cabeceras = auth)
                assertEquals(200, rSync.codigo)
                assertTrue(rSync.texto.contains("\"doc_id\":\"doc_calc_99\""))
                assertTrue(rSync.texto.contains("\"huella_xopp\":\"$shaEsperado\""))
                assertTrue(rSync.texto.contains("\"ruta_xopp\":\"Clases/Cálculo II/2026-12/2026-12-29_Integrales.xopp\""))
                assertFalse(rSync.texto.contains("\"mtime_xopp\":0"))

                // 5. POST /api/nota/<id> actualiza etiquetas (incluido borrado con string vacío "")
                val rUpd = http(
                    p,
                    "/api/nota/$id1",
                    metodo = "POST",
                    cabeceras = auth + ("Content-Type" to "application/json"),
                    cuerpo = """{"etiquetas":"final, importante"}""".toByteArray(),
                )
                assertEquals(200, rUpd.codigo)
                assertTrue(rUpd.texto.contains("\"ok\":true"))
                assertEquals(1, bd.buscar("importante").size)

                val rClear = http(
                    p,
                    "/api/nota/$id1",
                    metodo = "POST",
                    cabeceras = auth + ("Content-Type" to "application/json"),
                    cuerpo = """{"etiquetas":""}""".toByteArray(),
                )
                assertEquals(200, rClear.codigo)
                assertEquals("", bd.obtenerPorId(id1)!!.etiquetas)
            }
        }
    }

    @Test
    fun postSubirSoportaProtocoloAndroidDocIdManifiestoColisionesYDefensaTraversal() {
        val (cfg, bd, _) = crearEntorno(clave = "clave-subir")
        val subidos = CopyOnWriteArrayList<File>()

        bd.use {
            ServidorLocalDesktop(
                config = cfg,
                baseDatos = bd,
                host = "127.0.0.1",
                puertoSolicitado = 0,
                onArchivoSubido = { subidos.add(it) },
            ).use { srv ->
                assertTrue(srv.iniciar())
                val p = srv.puertoActivo
                val auth = mapOf("X-Clave" to cfg.clave)

                // 1. Subida con doc_id + rol + nombre con '+' y tildes -> escribe archivo y .conexion.json
                val payloadXopp = "contenido-xopp-v1".toByteArray()
                val r1 = http(
                    p,
                    "/api/subir",
                    metodo = "POST",
                    cabeceras = auth + mapOf(
                        "X-Nombre" to codificarCabeceraAndroid("Cálculo C++ 1.xopp"),
                        "X-Materia" to codificarCabeceraAndroid("calc"),
                        "X-Doc-Id" to codificarCabeceraAndroid("doc_android_42"),
                        "X-Rol" to codificarCabeceraAndroid("xopp"),
                        "X-Modificado" to codificarCabeceraAndroid("2026-12-29T19:30:00Z"),
                    ),
                    cuerpo = payloadXopp,
                )
                assertEquals(200, r1.codigo)
                assertTrue(r1.texto.contains("\"ok\":true"))
                assertTrue(r1.texto.contains("\"archivo\":\"Cálculo C++ 1.xopp\""))
                assertTrue(r1.texto.contains("\"doc_id\":\"doc_android_42\""))

                val archivoDest = File(File(cfg.entrada, "calc"), "Cálculo C++ 1.xopp")
                val manifiesto = File(File(cfg.entrada, "calc"), "Cálculo C++ 1.xopp.conexion.json")
                assertTrue(archivoDest.isFile)
                assertArrayEquals(payloadXopp, archivoDest.readBytes())
                assertTrue(manifiesto.isFile)
                val metaTxt = manifiesto.readText(StandardCharsets.UTF_8)
                assertTrue(metaTxt.contains("\"doc_id\":\"doc_android_42\""))
                assertTrue(metaTxt.contains("\"rol\":\"xopp\""))
                assertTrue(metaTxt.contains("\"titulo\":\"Cálculo C++ 1\""))
                assertTrue(metaTxt.contains("\"modificado\":\"2026-12-29T19:30:00Z\""))
                assertEquals(1, subidos.size)

                // No deben quedar archivos .part residuales
                val parts = cfg.entrada.walkTopDown().filter { it.name.endsWith(".part") }.toList()
                assertTrue("No deben quedar .part: $parts", parts.isEmpty())

                // 2. Reenvío con mismo doc_id reemplaza en sitio (sin crear -2)
                val payloadV2 = "contenido-xopp-v2-editado".toByteArray()
                val r2 = http(
                    p,
                    "/api/subir",
                    metodo = "POST",
                    cabeceras = auth + mapOf(
                        "X-Nombre" to codificarCabeceraAndroid("Cálculo C++ 1.xopp"),
                        "X-Materia" to codificarCabeceraAndroid("calc"),
                        "X-Doc-Id" to codificarCabeceraAndroid("doc_android_42"),
                        "X-Rol" to codificarCabeceraAndroid("xopp"),
                    ),
                    cuerpo = payloadV2,
                )
                assertEquals(200, r2.codigo)
                assertArrayEquals(payloadV2, archivoDest.readBytes())
                assertFalse(File(File(cfg.entrada, "calc"), "Cálculo C++ 1-2.xopp").exists())

                // 3. Subida clásica SIN doc_id evita colisión añadiendo -2 y sin manifiesto
                val rSuelto1 = http(
                    p,
                    "/api/subir",
                    metodo = "POST",
                    cabeceras = auth + mapOf("X-Nombre" to "foto.png"),
                    cuerpo = byteArrayOf(1, 2, 3),
                )
                val rSuelto2 = http(
                    p,
                    "/api/subir",
                    metodo = "POST",
                    cabeceras = auth + mapOf("X-Nombre" to "foto.png"),
                    cuerpo = byteArrayOf(4, 5, 6),
                )
                assertEquals(200, rSuelto1.codigo)
                assertEquals(200, rSuelto2.codigo)
                assertTrue(File(cfg.entrada, "foto.png").isFile)
                assertTrue(File(cfg.entrada, "foto-2.png").isFile)
                assertFalse(File(cfg.entrada, "foto.png.conexion.json").exists())

                // 4. Intento de path traversal -> atrapado estrictamente dentro de Entrada/
                val rTrav = http(
                    p,
                    "/api/subir",
                    metodo = "POST",
                    cabeceras = auth + mapOf(
                        "X-Nombre" to codificarCabeceraAndroid("../../escape.pdf"),
                        "X-Materia" to codificarCabeceraAndroid("..\\..\\sub"),
                    ),
                    cuerpo = "seguro".toByteArray(),
                )
                assertEquals(200, rTrav.codigo)
                assertFalse(File(cfg.raiz, "escape.pdf").exists())
                assertTrue(File(File(cfg.entrada, "sub"), "escape.pdf").isFile)

                // 5. Errores 400 (sin nombre / cuerpo vacío) y 413 (> 512 MB)
                assertEquals(400, http(p, "/api/subir", metodo = "POST", cabeceras = auth, cuerpo = ByteArray(0)).codigo)

                Socket("127.0.0.1", p).use { sock ->
                    sock.soTimeout = 4_000
                    val reqRaw = buildString {
                        append("POST /api/subir HTTP/1.1\r\n")
                        append("Host: 127.0.0.1:$p\r\n")
                        append("X-Clave: ${cfg.clave}\r\n")
                        append("X-Nombre: enorme.pdf\r\n")
                        append("Content-Length: 600000000\r\n")
                        append("Connection: close\r\n\r\n")
                    }
                    sock.getOutputStream().write(reqRaw.toByteArray(StandardCharsets.US_ASCII))
                    sock.getOutputStream().flush()
                    val primeraLinea = sock.getInputStream().bufferedReader(StandardCharsets.US_ASCII).readLine().orEmpty()
                    assertTrue("Debe rechazar > 512 MB con 413, recibió: $primeraLinea", primeraLinea.contains("413"))
                }
            }
        }
    }

    @Test
    fun descargasArchivoPorIdYPorDocIdSoportanRangosYBloqueanRutasFueraDeRaiz() {
        val (cfg, bd, _) = crearEntorno(clave = "clave-descarga")
        val dirMat = File(cfg.apuntes, "Discretas/2026-12").apply { mkdirs() }
        val datosPdf = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ".toByteArray(StandardCharsets.US_ASCII)
        val archPdf = File(dirMat, "grafos.pdf").apply { writeBytes(datosPdf) }
        val datosXopp = "XOPP-RAW-CONTENIDO-COMPRIMIDO-0123456789".toByteArray(StandardCharsets.US_ASCII)
        val archXopp = File(dirMat, "grafos.xopp").apply { writeBytes(datosXopp) }
        val archivoExterno = File(tempFolder.root, "secreto_externo.txt").apply { writeText("TOP SECRET") }

        bd.use {
            val idNota = bd.upsertNota(
                NotaIndexada(
                    docId = "doc_grafos_7",
                    ruta = archPdf.absolutePath,
                    rutaXopp = archXopp.absolutePath,
                    titulo = "Grafos",
                    materia = "Estructuras Discretas",
                    fecha = "2026-12-29",
                    tipo = "pdf",
                    bytes = datosPdf.size.toLong(),
                    huella = "h1",
                ),
            )
            val idExterno = bd.upsertNota(
                NotaIndexada(
                    docId = "doc_externo",
                    ruta = archivoExterno.absolutePath,
                    titulo = "Externo",
                    materia = "Sin clasificar",
                    tipo = "texto",
                    bytes = 10L,
                    huella = "h2",
                ),
            )

            ServidorLocalDesktop(
                config = cfg,
                baseDatos = bd,
                host = "127.0.0.1",
                puertoSolicitado = 0,
            ).use { srv ->
                assertTrue(srv.iniciar())
                val p = srv.puertoActivo
                val auth = mapOf("X-Clave" to cfg.clave)

                // 1. Descarga completa /archivo/<id> + ?descargar=1
                val rFull = http(p, "/archivo/$idNota?descargar=1", cabeceras = auth)
                assertEquals(200, rFull.codigo)
                assertArrayEquals(datosPdf, rFull.cuerpo)
                assertEquals("application/pdf", rFull.cabecera("Content-Type"))
                assertTrue(rFull.cabecera("Content-Disposition").orEmpty().startsWith("attachment"))

                // 2. Rango parcial bytes=10-15 -> 206 Partial Content
                val rRange = http(p, "/archivo/$idNota", cabeceras = auth + ("Range" to "bytes=10-15"))
                assertEquals(206, rRange.codigo)
                assertEquals("ABCDEF", rRange.texto)
                assertEquals("bytes 10-15/${datosPdf.size}", rRange.cabecera("Content-Range"))

                // 3. Rango sufijo bytes=-4 -> últimos 4 bytes
                val rSuf = http(p, "/archivo/$idNota", cabeceras = auth + ("Range" to "bytes=-4"))
                assertEquals(206, rSuf.codigo)
                assertEquals("WXYZ", rSuf.texto)

                // 4. Rango fuera de límites -> 416
                assertEquals(416, http(p, "/archivo/$idNota", cabeceras = auth + ("Range" to "bytes=999-1000")).codigo)

                // 5. GET /archivo/xopp/<doc_id> devuelve .xopp real + cabecera X-Sha256 + soporte Range
                val rXopp = http(p, "/archivo/xopp/doc_grafos_7", cabeceras = auth)
                assertEquals(200, rXopp.codigo)
                assertArrayEquals(datosXopp, rXopp.cuerpo)
                assertEquals(VigilanteDrive.sha256Archivo(archXopp), rXopp.cabecera("X-Sha256"))

                val rXoppRange = http(p, "/archivo/xopp/doc_grafos_7", cabeceras = auth + ("Range" to "bytes=0-7"))
                assertEquals(206, rXoppRange.codigo)
                assertEquals("XOPP-RAW", rXoppRange.texto)

                assertEquals(404, http(p, "/archivo/xopp/no_existe", cabeceras = auth).codigo)
                assertEquals(400, http(p, "/archivo/no_es_numero", cabeceras = auth).codigo)

                // 6. Archivo fuera de cfg.raiz bloqueado con 404
                assertEquals(404, http(p, "/archivo/$idExterno", cabeceras = auth).codigo)
            }
        }
    }

    @Test
    fun portapapelesBidireccionalLongPollingEImagenPngEnMemoria() {
        val (cfg, bd, _) = crearEntorno(clave = "clave-papel")
        val recibidoEnPc = AtomicReference<String>()

        bd.use {
            PortapapelesMemoriaServidor(
                limiteBytesTexto = 1024,
                limiteBytesImagen = 8 * 1024 * 1024,
                onTextoRecibidoRemoto = { recibidoEnPc.set(it) },
            ).use { papel ->
                ServidorLocalDesktop(
                    config = cfg,
                    baseDatos = bd,
                    portapapeles = papel,
                    host = "127.0.0.1",
                    puertoSolicitado = 0,
                ).use { srv ->
                    assertTrue(srv.iniciar())
                    val p = srv.puertoActivo
                    val auth = mapOf("X-Clave" to cfg.clave)

                    // 1. Vacío sin espera y timeout corto -> 204 No Content (texto e imagen)
                    assertEquals(204, http(p, "/api/portapapeles?desde=0", cabeceras = auth).codigo)
                    assertEquals(204, http(p, "/api/portapapeles?desde=0&espera=0.15", cabeceras = auth).codigo)
                    assertEquals(204, http(p, "/api/portapapeles/imagen", cabeceras = auth).codigo)

                    // 2. Long-polling concurrente: se despierta al instante cuando PC publica texto
                    val respLongPoll = AtomicReference<RespuestaHttp>()
                    val listo = CountDownLatch(1)
                    val hiloPoll = Thread {
                        respLongPoll.set(http(p, "/api/portapapeles?desde=0&espera=5", cabeceras = auth))
                        listo.countDown()
                    }.apply { start() }

                    Thread.sleep(120L)
                    assertTrue(papel.publicarTexto("Integral ∫ x² dx\r\n= x³/3", origen = "pc"))
                    assertTrue("El long-poll debe responder de inmediato", listo.await(3, TimeUnit.SECONDS))
                    hiloPoll.join(1000)

                    val rPoll = respLongPoll.get()
                    assertNotNull(rPoll)
                    assertEquals(200, rPoll.codigo)
                    assertTrue(rPoll.texto.contains("\"n\":1"))
                    assertTrue(rPoll.texto.contains("\"origen\":\"pc\""))
                    assertTrue(rPoll.texto.contains("Integral ∫ x² dx\\n= x³/3"))

                    // 3. POST /api/portapapeles desde Android -> actualiza estado e invoca callback
                    val rPost = http(
                        p,
                        "/api/portapapeles",
                        metodo = "POST",
                        cabeceras = auth + ("Content-Type" to "text/plain; charset=utf-8"),
                        cuerpo = "Texto enviado desde Honor Pad 9".toByteArray(StandardCharsets.UTF_8),
                    )
                    assertEquals(200, rPost.codigo)
                    assertTrue(rPost.texto.contains("\"ok\":true"))
                    assertTrue(rPost.texto.contains("\"nuevo\":true"))
                    assertTrue(rPost.texto.contains("\"n\":2"))
                    assertEquals("Texto enviado desde Honor Pad 9", recibidoEnPc.get())

                    // Reenviar exactamente el mismo texto -> nuevo=false
                    val rDup = http(
                        p,
                        "/api/portapapeles",
                        metodo = "POST",
                        cabeceras = auth,
                        cuerpo = "Texto enviado desde Honor Pad 9".toByteArray(StandardCharsets.UTF_8),
                    )
                    assertEquals(200, rDup.codigo)
                    assertTrue(rDup.texto.contains("\"nuevo\":false"))

                    // Texto vacío -> 400; texto > límite -> 413
                    assertEquals(400, http(p, "/api/portapapeles", metodo = "POST", cabeceras = auth, cuerpo = "   ".toByteArray()).codigo)
                    assertEquals(413, http(p, "/api/portapapeles", metodo = "POST", cabeceras = auth, cuerpo = ByteArray(2048) { 'A'.code.toByte() }).codigo)

                    // 4. Imagen PNG (`Win+Shift+S`) servida desde memoria en /api/portapapeles/imagen
                    val pngFake = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3, 4)
                    assertTrue(papel.publicarImagen(pngFake, anchoPx = 640, altoPx = 480, origen = "pc"))

                    val rImg = http(p, "/api/portapapeles/imagen", cabeceras = auth)
                    assertEquals(200, rImg.codigo)
                    assertEquals("image/png", rImg.cabecera("Content-Type"))
                    assertEquals("no-store", rImg.cabecera("Cache-Control"))
                    assertEquals("1", rImg.cabecera("X-Portapapeles-N"))
                    assertEquals("640", rImg.cabecera("X-Imagen-Ancho"))
                    assertEquals("480", rImg.cabecera("X-Imagen-Alto"))
                    assertArrayEquals(pngFake, rImg.cuerpo)

                    // Long-poll de imagen con ?desde=1&espera=5
                    val respImgPoll = AtomicReference<RespuestaHttp>()
                    val listoImg = CountDownLatch(1)
                    val hiloImg = Thread {
                        respImgPoll.set(http(p, "/api/portapapeles/imagen?desde=1&espera=5", cabeceras = auth))
                        listoImg.countDown()
                    }.apply { start() }
                    Thread.sleep(100L)
                    val png2 = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 9, 8, 7)
                    assertTrue(papel.publicarImagen(png2, anchoPx = 320, altoPx = 200, origen = "pc"))
                    assertTrue(listoImg.await(3, TimeUnit.SECONDS))
                    hiloImg.join(1000)
                    assertEquals(200, respImgPoll.get().codigo)
                    assertEquals("2", respImgPoll.get().cabecera("X-Portapapeles-N"))
                    assertArrayEquals(png2, respImgPoll.get().cuerpo)

                    // 5. Pausa (ej. para contraseñas): bloquea recepción POST e imagen GET
                    papel.establecerPausado(true)
                    val rPausaPost = http(p, "/api/portapapeles", metodo = "POST", cabeceras = auth, cuerpo = "secreto".toByteArray())
                    assertEquals(200, rPausaPost.codigo)
                    assertTrue(rPausaPost.texto.contains("\"ok\":false"))
                    assertTrue(rPausaPost.texto.contains("\"pausado\":true"))
                    assertEquals(204, http(p, "/api/portapapeles/imagen", cabeceras = auth).codigo)
                }
            }
        }
    }

    @Test
    fun puertoExclusivoEnWindowsFallaLimpiamenteSiYaEstaOcupadoYPortapapelesNuloResponde404() {
        val (cfg, bd, _) = crearEntorno(clave = "")

        bd.use {
            ServidorLocalDesktop(
                config = cfg,
                baseDatos = bd,
                portapapeles = null,
                host = "127.0.0.1",
                puertoSolicitado = 0,
            ).use { srv1 ->
                assertTrue(srv1.iniciar())
                val puerto = srv1.puertoActivo

                // Sin clave configurada -> acceso local abierto; sin portapapeles -> 404
                assertEquals(200, http(puerto, "/api/estado").codigo)
                assertEquals(404, http(puerto, "/api/portapapeles").codigo)
                assertEquals(404, http(puerto, "/api/portapapeles/imagen").codigo)
                assertEquals(404, http(puerto, "/api/portapapeles", metodo = "POST", cuerpo = "hola".toByteArray()).codigo)

                // Segundo servidor sobre el mismo puerto debe devolver false limpiamente (sin robar puerto)
                ServidorLocalDesktop(
                    config = cfg,
                    baseDatos = bd,
                    host = "127.0.0.1",
                    puertoSolicitado = puerto,
                ).use { srv2 ->
                    assertFalse("Un segundo servidor en el mismo puerto debe fallar limpiamente", srv2.iniciar())
                    assertFalse(srv2.activo)
                    assertNotNull(srv2.ultimoErrorInicio)
                }

                // El primer servidor sigue respondiendo normalmente
                assertEquals(200, http(puerto, "/api/estado").codigo)
            }
        }
    }
}
