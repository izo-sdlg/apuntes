package com.conexion.apuntes

import com.sun.net.httpserver.HttpServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList

class SincronizacionLotesYDriveTest {

    @get:Rule
    val carpetaTemp = TemporaryFolder()

    @After
    fun restaurarUrlsDrive() {
        Drive.ARCHIVOS = Drive.ARCHIVOS_DEFECTO
        Drive.SUBIDA = Drive.SUBIDA_DEFECTO
    }

    @Test
    fun envioPcEnviaCabecerasDocIdRolYModificadoExactas() {
        val recibidas = CopyOnWriteArrayList<Map<String, String>>()
        val cuerpoRecibido = CopyOnWriteArrayList<ByteArray>()

        val srv = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        srv.createContext("/api/subir") { ex ->
            val hdrs = HashMap<String, String>()
            for (k in listOf("X-Clave", "X-Nombre", "X-Materia", "X-Doc-Id", "X-Rol", "X-Modificado")) {
                val v = ex.requestHeaders.getFirst(k)
                if (v != null) hdrs[k] = URLDecoder.decode(v, "UTF-8")
            }
            recibidas.add(hdrs)
            cuerpoRecibido.add(ex.requestBody.readBytes())
            val resp = """{"ok":true}""".toByteArray(StandardCharsets.UTF_8)
            ex.sendResponseHeaders(200, resp.size.toLong())
            ex.responseBody.use { it.write(resp) }
        }
        srv.start()
        try {
            val host = "127.0.0.1:${srv.address.port}"
            val archivo = File(carpetaTemp.root, "doc.xopp").apply {
                writeBytes("contenido-xopp-v1".toByteArray())
            }
            Envio.subirAPcConClave(
                "mi-clave",
                host,
                archivo,
                "Integrales impropias.xopp",
                "calc",
                "a1b2c3d4e5f6",
                Envio.ROL_XOPP,
                "2026-12-25T06:20:00Z",
            )

            assertEquals(1, recibidas.size)
            val h = recibidas[0]
            assertEquals("mi-clave", h["X-Clave"])
            assertEquals("Integrales impropias.xopp", h["X-Nombre"])
            assertEquals("calc", h["X-Materia"])
            assertEquals("a1b2c3d4e5f6", h["X-Doc-Id"])
            assertEquals("xopp", h["X-Rol"])
            assertEquals("2026-12-25T06:20:00Z", h["X-Modificado"])
            assertEquals("contenido-xopp-v1", String(cuerpoRecibido[0], StandardCharsets.UTF_8))
        } finally {
            srv.stop(0)
        }
    }

    @Test
    fun driveSubirOActualizarUsaPostPrimeroYPatchSinDuplicadosDespuesYRespaldo404() {
        data class ArchivoSim(
            val id: String,
            var nombre: String,
            var padre: String,
            var trashed: Boolean,
            var versiones: Int,
            var cuerpoMultipart: String,
        )

        val archivosDrive = LinkedHashMap<String, ArchivoSim>()
        var seqId = 1
        val metodosRecibidos = CopyOnWriteArrayList<String>()
        val queriesPatch = CopyOnWriteArrayList<String>()

        val srv = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        // GET /drive/v3/files/{id}
        srv.createContext("/drive/v3/files/") { ex ->
            val id = ex.requestURI.path.substringAfterLast("/")
            val sim = archivosDrive[id]
            if (sim == null) {
                val err = """{"error":{"message":"File not found"}}""".toByteArray()
                ex.sendResponseHeaders(404, err.size.toLong())
                ex.responseBody.use { it.write(err) }
            } else {
                val resp = """{"id":"${sim.id}","trashed":${sim.trashed},"parents":["${sim.padre}"]}""".toByteArray()
                ex.sendResponseHeaders(200, resp.size.toLong())
                ex.responseBody.use { it.write(resp) }
            }
        }
        // POST /upload/drive/v3/files y PATCH /upload/drive/v3/files/{id}
        srv.createContext("/upload/drive/v3/files") { ex ->
            val metodoEfectivo = ex.requestHeaders.getFirst("X-HTTP-Method-Override") ?: ex.requestMethod
            metodosRecibidos.add(metodoEfectivo)
            val cuerpo = String(ex.requestBody.readBytes(), StandardCharsets.UTF_8)
            val path = ex.requestURI.path
            val query = ex.requestURI.rawQuery.orEmpty()

            if (metodoEfectivo == "POST") {
                val nuevoId = "drv_${seqId++}"
                val metaJson = extraerJsonMultipart(cuerpo)
                val padre = metaJson.optJSONArray("parents")?.optString(0).orEmpty()
                archivosDrive[nuevoId] = ArchivoSim(
                    id = nuevoId,
                    nombre = metaJson.getString("name"),
                    padre = padre,
                    trashed = false,
                    versiones = 1,
                    cuerpoMultipart = cuerpo,
                )
                val resp = """{"id":"$nuevoId"}""".toByteArray()
                ex.sendResponseHeaders(200, resp.size.toLong())
                ex.responseBody.use { it.write(resp) }
            } else {
                // PATCH
                queriesPatch.add(query)
                val id = path.substringAfterLast("/")
                val sim = archivosDrive[id]
                if (sim == null) {
                    val err = """{"error":{"message":"Not found"}}""".toByteArray()
                    ex.sendResponseHeaders(404, err.size.toLong())
                    ex.responseBody.use { it.write(err) }
                } else {
                    val metaJson = extraerJsonMultipart(cuerpo)
                    sim.nombre = metaJson.getString("name")
                    sim.versiones += 1
                    sim.cuerpoMultipart = cuerpo
                    val addMatch = Regex("addParents=([^&]+)").find(query)
                    if (addMatch != null) {
                        sim.padre = URLDecoder.decode(addMatch.groupValues[1], "UTF-8")
                    }
                    val resp = """{"id":"$id"}""".toByteArray()
                    ex.sendResponseHeaders(200, resp.size.toLong())
                    ex.responseBody.use { it.write(resp) }
                }
            }
        }
        srv.start()

        try {
            val base = "http://127.0.0.1:${srv.address.port}"
            Drive.ARCHIVOS = "$base/drive/v3/files"
            Drive.SUBIDA = "$base/upload/drive/v3/files"

            // 1) Primera subida: crea con POST y appProperties
            val id1 = Drive.subirOActualizarBytesConToken(
                "tok-test",
                "v1-xopp".toByteArray(),
                "Integrales.xopp",
                "carpeta_calc",
                "doc_sync_001",
                Envio.ROL_XOPP,
                "",
                "application/x-xopp",
            )
            assertEquals("drv_1", id1)
            assertEquals(1, archivosDrive.size)
            val meta1 = extraerJsonMultipart(archivosDrive[id1]!!.cuerpoMultipart)
            assertEquals("doc_sync_001", meta1.getJSONObject("appProperties").getString("doc_id"))
            assertEquals("xopp", meta1.getJSONObject("appProperties").getString("rol"))

            // 2) Segunda subida (cambia título, contenido y carpeta de materia): PATCH en sitio (0 duplicados!)
            val id2 = Drive.subirOActualizarBytesConToken(
                "tok-test",
                "v2-xopp-actualizado".toByteArray(),
                "Integrales v2.xopp",
                "carpeta_discretas",
                "doc_sync_001",
                Envio.ROL_XOPP,
                id1,
                "application/x-xopp",
            )
            assertEquals(id1, id2)
            assertEquals(1, archivosDrive.size)
            assertEquals(2, archivosDrive[id1]!!.versiones)
            assertEquals("Integrales v2.xopp", archivosDrive[id1]!!.nombre)
            assertEquals("carpeta_discretas", archivosDrive[id1]!!.padre)
            assertTrue(queriesPatch[0].contains("addParents=carpeta_discretas"))
            assertTrue(queriesPatch[0].contains("removeParents=carpeta_calc"))

            // 3) Si el archivo desaparece en Drive (404): fallback limpio a POST creando nuevo id
            archivosDrive.remove(id1)
            val id3 = Drive.subirOActualizarBytesConToken(
                "tok-test",
                "v3-recuperado".toByteArray(),
                "Integrales v3.xopp",
                "carpeta_discretas",
                "doc_sync_001",
                Envio.ROL_XOPP,
                id1,
                "application/x-xopp",
            )
            assertEquals("drv_2", id3)
            assertEquals(1, archivosDrive.size)
            assertEquals(listOf("POST", "PATCH", "POST"), metodosRecibidos)
        } finally {
            srv.stop(0)
        }
    }

    @Test
    fun manifiestoConexionJsonYLimpiezaNombreBase() {
        val bytes = Drive.construirManifiestoJson(
            "abc123def456",
            Envio.ROL_XOPP,
            "Series de Taylor",
            "calc",
            "2026-12-25T06:25:00Z",
            "Series de Taylor.xopp",
        )
        val obj = JSONObject(String(bytes, StandardCharsets.UTF_8))
        assertEquals("abc123def456", obj.getString("doc_id"))
        assertEquals("xopp", obj.getString("rol"))
        assertEquals("Series de Taylor", obj.getString("titulo"))
        assertEquals("calc", obj.getString("materia"))
        assertEquals("2026-12-25T06:25:00Z", obj.getString("modificado"))
        assertEquals("Series de Taylor.xopp", obj.getString("archivo"))

        assertEquals("Guía 04 RISC-V", Envio.limpiarNombreBase("Guía 04: RISC-V.xopp"))
        assertEquals("Apunte clase", Envio.limpiarNombreBase("Apunte/clase.xopp.bg.pdf"))
        assertTrue(Regex("^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z$").matches(Envio.ahoraIsoUtc()))
    }

    private fun extraerJsonMultipart(cuerpo: String): JSONObject {
        val inicio = cuerpo.indexOf('{')
        var nivel = 0
        var fin = inicio
        for (i in inicio until cuerpo.length) {
            when (cuerpo[i]) {
                '{' -> nivel++
                '}' -> {
                    nivel--
                    if (nivel == 0) {
                        fin = i
                        break
                    }
                }
            }
        }
        return JSONObject(cuerpo.substring(inicio, fin + 1))
    }
}
