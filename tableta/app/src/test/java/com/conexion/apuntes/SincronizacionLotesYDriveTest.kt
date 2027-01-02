package com.conexion.apuntes

import com.conexion.apuntes.datos.EstadoSync
import com.conexion.apuntes.datos.NotaRemotaPc
import com.conexion.apuntes.datos.OrigenNotaRemota
import com.conexion.apuntes.datos.RegistroCuaderno
import com.conexion.apuntes.datos.RepositorioApuntes
import com.conexion.apuntes.ui.biblioteca.BibliotecaViewModel
import com.conexion.apuntes.ui.biblioteca.TipoEstadoCuaderno
import com.sun.net.httpserver.HttpServer
import org.json.JSONObject
import org.junit.After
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

    @Test
    fun driveListarApuntesClasesYDescargarEmparejaXoppPdfBgSinDuplicados() {
        val contenidoXopp = "binario-xopp-pc-v1".toByteArray(StandardCharsets.UTF_8)
        val contenidoThumb = "png-miniatura-drive".toByteArray(StandardCharsets.UTF_8)
        val srv = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        srv.createContext("/thumbs/") { ex ->
            ex.sendResponseHeaders(200, contenidoThumb.size.toLong())
            ex.responseBody.use { it.write(contenidoThumb) }
        }
        srv.createContext("/drive/v3/files") { ex ->
            val path = ex.requestURI.path
            val query = URLDecoder.decode(ex.requestURI.rawQuery.orEmpty(), "UTF-8")
            val thumbBase = "http://127.0.0.1:${srv.address.port}/thumbs"

            if (path.endsWith("/file_xopp_1") && query.contains("alt=media")) {
                ex.sendResponseHeaders(200, contenidoXopp.size.toLong())
                ex.responseBody.use { it.write(contenidoXopp) }
                return@createContext
            }

            val jsonResp = when {
                query.contains("name='Apuntes'") ->
                    """{"files":[{"id":"dir_apuntes_vacio","name":"Apuntes"},{"id":"dir_apuntes","name":"Apuntes"}]}"""
                query.contains("name='Clases'") && query.contains("'dir_apuntes' in parents") ->
                    """{"files":[{"id":"dir_clases","name":"Clases"}]}"""
                query.contains("'dir_clases' in parents") ->
                    """{"files":[
                        {"id":"dir_calc","name":"Cálculo II","mimeType":"application/vnd.google-apps.folder","parents":["dir_clases"]},
                        {"id":"dir_arqui","name":"Arquitectura de Computadores","mimeType":"application/vnd.google-apps.folder","parents":["dir_clases"]},
                        {"id":"dir_dup","name":"_Duplicados","mimeType":"application/vnd.google-apps.folder","parents":["dir_clases"]}
                    ]}"""
                query.contains("'dir_calc' in parents") ->
                    """{"files":[
                        {"id":"dir_calc_mes","name":"2026-12","mimeType":"application/vnd.google-apps.folder","parents":["dir_calc"]},
                        {"id":"file_pdf_suelto","name":"Guia04.pdf","mimeType":"application/pdf","size":"4096","modifiedTime":"2026-12-28T10:00:00Z","md5Checksum":"md5pdf1","parents":["dir_arqui"],"thumbnailLink":"$thumbBase/guia04=s220"}
                    ]}"""
                query.contains("'dir_calc_mes' in parents") ->
                    """{"files":[
                        {"id":"file_xopp_1","name":"Integrales.xopp","mimeType":"application/x-xopp","size":"8192","modifiedTime":"2026-12-29T12:00:00Z","md5Checksum":"md5xopp1","parents":["dir_calc_mes"],"appProperties":{"doc_id":"doc_pc_01"}},
                        {"id":"file_pdf_1","name":"Integrales.pdf","mimeType":"application/pdf","size":"12000","modifiedTime":"2026-12-29T12:00:05Z","md5Checksum":"md5pdfpair","parents":["dir_calc_mes"],"thumbnailLink":"$thumbBase/integrales=s220"},
                        {"id":"file_bg_1","name":"Integrales.xopp.bg.pdf","mimeType":"application/pdf","size":"24000","modifiedTime":"2026-12-29T12:00:00Z","md5Checksum":"md5bg1","parents":["dir_calc_mes"]},
                        {"id":"file_meta_1","name":"Integrales.xopp.conexion.json","mimeType":"application/json","size":"200","modifiedTime":"2026-12-29T12:00:00Z","parents":["dir_calc_mes"]}
                    ]}"""
                else -> """{"files":[]}"""
            }.toByteArray(StandardCharsets.UTF_8)

            ex.sendResponseHeaders(200, jsonResp.size.toLong())
            ex.responseBody.use { it.write(jsonResp) }
        }
        srv.start()

        try {
            Drive.ARCHIVOS = "http://127.0.0.1:${srv.address.port}/drive/v3/files"
            val listados = Drive.listarApuntesClasesConToken("tok-lectura")

            // Debe devolver 2 apuntes: Integrales (.xopp emparejado con .pdf + .bg.pdf) y Guia04.pdf
            assertEquals(2, listados.size)
            val primero = listados[0]
            assertEquals("Integrales", primero.titulo)
            assertEquals("xopp", primero.tipo)
            assertEquals("Cálculo II", primero.materia)
            assertEquals("file_xopp_1", primero.fileId)
            assertEquals("file_bg_1", primero.bgPdfFileId)
            assertEquals("file_pdf_1", primero.pdfFileId)
            assertEquals("doc_pc_01", primero.docId)
            assertEquals("Clases/Cálculo II/2026-12/Integrales.xopp", primero.rutaRelativa)
            assertTrue(primero.thumbnailLink.endsWith("/integrales=s220"))

            val segundo = listados[1]
            assertEquals("Guia04", segundo.titulo)
            assertEquals("pdf", segundo.tipo)
            assertEquals("Arquitectura de Computadores", segundo.materia)
            assertTrue(segundo.thumbnailLink.endsWith("/guia04=s220"))

            // Probar descarga atómica del .xopp y de miniatura oficial de Drive
            val destino = File(carpetaTemp.root, "Integrales_descargado.xopp")
            Drive.descargarArchivoConToken("tok-lectura", primero.fileId, destino)
            assertTrue(destino.isFile)
            assertEquals("binario-xopp-pc-v1", destino.readText(Charsets.UTF_8))

            val thumbDestino = File(carpetaTemp.root, "guia04_thumb.png")
            assertTrue(Drive.descargarThumbnailConToken("tok-lectura", segundo.thumbnailLink, thumbDestino))
            assertEquals("png-miniatura-drive", thumbDestino.readText(Charsets.UTF_8))
        } finally {
            srv.stop(0)
        }
    }

    @Test
    fun resolverEstadoSyncUiYCombinarRemotasSinDuplicadosNiFalsoEnColaDrive() {
        // 1) Drive aún en cola -> "En cola Drive"
        val estDriveCola = BibliotecaViewModel.resolverEstadoSyncUi(
            estadoSyncBd = EstadoSync.EN_COLA,
            destinosPendientes = setOf(Envio.PC1, Envio.DRIVE),
            tieneIdEnDrive = false,
        )
        assertEquals("En cola Drive" to TipoEstadoCuaderno.QUEUE, estDriveCola)

        // 2) Drive YA entregó, solo falta PC1 (otra red Wi-Fi) -> "Sincronizado" (NO "En cola Drive"!)
        val estSoloPcPendienteConDrive = BibliotecaViewModel.resolverEstadoSyncUi(
            estadoSyncBd = EstadoSync.EN_COLA,
            destinosPendientes = setOf(Envio.PC1),
            tieneIdEnDrive = true,
        )
        assertEquals("Sincronizado" to TipoEstadoCuaderno.OK, estSoloPcPendienteConDrive)

        // 3) Solo falta PC1 y nunca se subió a Drive -> "En cola PC"
        val estSoloPcSinDrive = BibliotecaViewModel.resolverEstadoSyncUi(
            estadoSyncBd = EstadoSync.EN_COLA,
            destinosPendientes = setOf(Envio.PC1),
            tieneIdEnDrive = false,
        )
        assertEquals("En cola PC" to TipoEstadoCuaderno.QUEUE, estSoloPcSinDrive)

        // 4) Cola vacía con registro antiguo EN_COLA que sí tiene ID en Drive -> "Sincronizado"
        val estColaVaciaConDrive = BibliotecaViewModel.resolverEstadoSyncUi(
            estadoSyncBd = EstadoSync.EN_COLA,
            destinosPendientes = emptySet(),
            tieneIdEnDrive = true,
        )
        assertEquals("Sincronizado" to TipoEstadoCuaderno.OK, estColaVaciaConDrive)

        // 5) Deduplicación de notas de Drive + PC contra catálogo local y filtro sin tildes
        val locales = listOf(
            RegistroCuaderno(
                docId = "doc_local_1",
                titulo = "aña",
                materiaCorta = "estad",
                materiaNombre = "Estadística y Probabilidad",
                fechaIso = "2026-12-30",
                driveXoppId = "drv_ana",
            ),
        )
        val remotasDrive = listOf(
            // Ya existe localmente por (materia, titulo) incluso con prefijo YYYY-MM-DD_ de Windows -> 0 duplicados
            NotaRemotaPc(
                idPc = 0,
                hostPc = "Google Drive",
                ruta = "Clases/Estadística y Probabilidad/2026-12/2026-12-30_aña.xopp",
                titulo = "2026-12-30_aña",
                materia = "Estadística y Probabilidad",
                fecha = "2026-12-30T07:00:00Z",
                tipo = "xopp",
                kb = 12,
                huella = "",
                etiquetas = emptyList(),
                extracto = "",
                origen = OrigenNotaRemota.GOOGLE_DRIVE,
                driveFileId = "drv_nuevo_id_tras_archivar",
            ),
            // Solo existe en PC/Drive -> debe aparecer
            NotaRemotaPc(
                idPc = 0,
                hostPc = "Google Drive",
                ruta = "Clases/Cálculo II/2026-12/Series de Taylor.xopp",
                titulo = "Series de Taylor",
                materia = "Cálculo II",
                fecha = "2026-12-29T18:00:00Z",
                tipo = "xopp",
                kb = 45,
                huella = "",
                etiquetas = emptyList(),
                extracto = "",
                origen = OrigenNotaRemota.GOOGLE_DRIVE,
                driveFileId = "drv_taylor",
            ),
        )
        val remotasPc = listOf(
            // Mismo apunte también reportado por PC Wi-Fi -> no debe duplicarse con Drive
            NotaRemotaPc(
                idPc = 7,
                hostPc = "192.168.1.50:8787",
                ruta = "Clases/Cálculo II/2026-12/Series de Taylor.xopp",
                titulo = "Series de Taylor",
                materia = "Cálculo II",
                fecha = "2026-12-29",
                tipo = "xopp",
                kb = 45,
                huella = "hash_taylor",
                etiquetas = emptyList(),
                extracto = "",
                origen = OrigenNotaRemota.PC_WIFI,
            ),
        )

        val todasVisibles = BibliotecaViewModel.combinarYFiltrarRemotas(
            locales = locales,
            remotasDrive = remotasDrive,
            remotasPc = remotasPc,
            consulta = "",
            materiaFiltro = "Todas",
        )
        assertEquals(1, todasVisibles.size)
        assertEquals("Series de Taylor", todasVisibles[0].titulo)
        assertEquals(OrigenNotaRemota.GOOGLE_DRIVE, todasVisibles[0].origen)

        val filtradasCalculo = BibliotecaViewModel.combinarYFiltrarRemotas(
            locales = locales,
            remotasDrive = remotasDrive,
            remotasPc = remotasPc,
            consulta = "taylor",
            materiaFiltro = "Calculo II",
        )
        assertEquals(1, filtradasCalculo.size)

        val filtradasArqui = BibliotecaViewModel.combinarYFiltrarRemotas(
            locales = locales,
            remotasDrive = remotasDrive,
            remotasPc = remotasPc,
            consulta = "",
            materiaFiltro = "Arquitectura de Computadores",
        )
        assertEquals(0, filtradasArqui.size)
        assertEquals("aña", BibliotecaViewModel.limpiarPrefijoFechaArchivo("2026-12-30_aña"))
        assertEquals("calculo 2", BibliotecaViewModel.limpiarPrefijoFechaArchivo("2026-12-30_calculo 2"))
    }

    @Test
    fun sincronizacionBidireccionalDriveATabletDetectaVersionMasRecienteSinPisarCambiosLocales() {
        val tViejo = RepositorioApuntes.parsearIsoUtcMs("2026-12-31T19:50:00Z")
        val tNuevo = RepositorioApuntes.parsearIsoUtcMs("2026-12-31T20:04:15.250Z")
        assertTrue("Timestamp nuevo debe ser mayor que el viejo", tNuevo > tViejo + 60_000L)

        val regLocal = RegistroCuaderno(
            docId = "doc_prueba_sync",
            titulo = "prueba sync",
            materiaCorta = "arq",
            materiaNombre = "Arquitectura",
            fechaIso = "2026-12-31",
            paginas = 1,
            formato = ".xopp + PDF",
            tienePdfFondo = false,
            modificadoMs = tViejo,
            hashLocal = "sha_local_v1",
            estadoSync = EstadoSync.SINCRONIZADO,
            driveXoppId = "id_buzon_viejo",
        )
        val notaDriveNueva = NotaRemotaPc(
            idPc = 0,
            hostPc = "Google Drive",
            ruta = "Apuntes/Clases/Arquitectura/2026-12/2026-12-31_prueba sync.xopp",
            titulo = "2026-12-31_prueba sync",
            materia = "Arquitectura",
            fecha = "2026-12-31T20:04:15.250Z",
            tipo = "xopp",
            kb = 42,
            huella = "md5_pc_v2",
            etiquetas = emptyList(),
            extracto = "",
            origen = OrigenNotaRemota.GOOGLE_DRIVE,
            driveFileId = "id_clases_nuevo",
        )

        val pareja = RepositorioApuntes.buscarParejaDriveParaLocal(regLocal, listOf(notaDriveNueva))
        assertNotNull("Debe emparejar por materia+título ignorando prefijo YYYY-MM-DD_", pareja)
        assertEquals("id_clases_nuevo", pareja!!.driveFileId)

        // Drive más reciente con MD5 distinto y sin cambios pendientes en tablet -> debe actualizar
        assertTrue(
            RepositorioApuntes.debeActualizarLocalDesdeDrive(
                reg = regLocal,
                md5Local = "md5_tablet_v1",
                notaDrive = pareja,
                tienePendienteDrive = false,
                tieneJournalPendiente = false,
            ),
        )
        // Mismo MD5 -> no re-descargar
        assertFalse(
            RepositorioApuntes.debeActualizarLocalDesdeDrive(
                reg = regLocal,
                md5Local = "md5_pc_v2",
                notaDrive = pareja,
                tienePendienteDrive = false,
                tieneJournalPendiente = false,
            ),
        )
        // Si hay cambios locales en cola Drive o journal.bin -> jamás pisar
        assertFalse(
            RepositorioApuntes.debeActualizarLocalDesdeDrive(
                reg = regLocal,
                md5Local = "md5_tablet_v1",
                notaDrive = pareja,
                tienePendienteDrive = true,
                tieneJournalPendiente = false,
            ),
        )
        assertFalse(
            RepositorioApuntes.debeActualizarLocalDesdeDrive(
                reg = regLocal,
                md5Local = "md5_tablet_v1",
                notaDrive = pareja,
                tienePendienteDrive = false,
                tieneJournalPendiente = true,
            ),
        )

        // W6.A3: Emparejar también cuando Drive usa carpeta corta `Arqui` y tablet tiene `Arquitectura de Computadores`
        val notaCarpetaCorta = notaDriveNueva.copy(
            materia = "Arqui",
            ruta = "Apuntes/Clases/Arqui/2026-12/2026-12-31_prueba sync.xopp",
        )
        val regMatLarga = regLocal.copy(
            materiaNombre = "Arquitectura de Computadores",
            materiaCorta = "arquitectura",
            driveXoppId = "",
        )
        val parejaAlias = RepositorioApuntes.buscarParejaDriveParaLocal(regMatLarga, listOf(notaCarpetaCorta))
        assertNotNull("Debe emparejar carpeta corta 'Arqui' con 'Arquitectura de Computadores'", parejaAlias)
    }

    @Test
    fun f5A5DriveFiltrarSiSigueEnBuzonNoArrancaArchivoArchivadoEnClases() {
        val srv = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        srv.createContext("/drive/v3/files/") { ex ->
            val id = ex.requestURI.path.substringAfterLast("/")
            val resp = when (id) {
                "file_en_buzon" -> """{"id":"file_en_buzon","trashed":false,"parents":["dir_buzon_calc"]}"""
                "dir_buzon_calc" -> """{"id":"dir_buzon_calc","trashed":false,"parents":["dir_buzon_raiz"]}"""
                "file_en_clases" -> """{"id":"file_en_clases","trashed":false,"parents":["dir_mes_2027"]}"""
                "dir_mes_2027" -> """{"id":"dir_mes_2027","trashed":false,"parents":["dir_clases_calc"]}"""
                "dir_clases_calc" -> """{"id":"dir_clases_calc","trashed":false,"parents":["dir_clases"]}"""
                "dir_clases" -> """{"id":"dir_clases","trashed":false,"parents":["dir_apuntes"]}"""
                "dir_apuntes" -> """{"id":"dir_apuntes","trashed":false,"parents":["root"]}"""
                else -> """{"id":"$id","trashed":false,"parents":[]}"""
            }.toByteArray(StandardCharsets.UTF_8)
            ex.sendResponseHeaders(200, resp.size.toLong())
            ex.responseBody.use { it.write(resp) }
        }
        srv.start()
        try {
            Drive.ARCHIVOS = "http://127.0.0.1:${srv.address.port}/drive/v3/files"
            // Si aún está en Apuntes-tableta/calc -> conserva su id para PATCH limpio
            assertEquals(
                "file_en_buzon",
                Drive.filtrarSiSigueEnBuzonConToken(null, "tok", "file_en_buzon", "dir_buzon_raiz", "dir_buzon_calc"),
            )
            // Si el archivador PC ya lo movió a Apuntes/Clases/... -> devuelve "" para NO arrancarlo con removeParents
            assertEquals(
                "",
                Drive.filtrarSiSigueEnBuzonConToken(null, "tok", "file_en_clases", "dir_buzon_raiz", "dir_buzon_calc"),
            )
        } finally {
            srv.stop(0)
        }
    }

    @Test
    fun f5A6ResolverMateriaDestinoPuraUsaSinClasificarCuandoTodasEstanOcultas() {
        val (nombre, codigo) = BibliotecaViewModel.resolverMateriaDestinoPura(
            materiaExplicita = null,
            materiaSeleccionadaId = "Todas",
            materiasDisponibles = emptyList(),
        )
        assertEquals("Sin clasificar", nombre)
        assertEquals("", codigo)
    }

    @Test
    fun f5A10DriveAgrupaAudiosM4aEnCarpetaSinCrearTarjetasDuplicadas() {
        val srv = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        srv.createContext("/drive/v3/files") { ex ->
            val query = URLDecoder.decode(ex.requestURI.rawQuery.orEmpty(), "UTF-8")
            val jsonResp = when {
                query.contains("name='Apuntes'") ->
                    """{"files":[{"id":"dir_apuntes","name":"Apuntes"}]}"""
                query.contains("name='Clases'") ->
                    """{"files":[{"id":"dir_clases","name":"Clases"}]}"""
                query.contains("'dir_clases' in parents") ->
                    """{"files":[{"id":"dir_sin","name":"Sin clasificar","mimeType":"application/vnd.google-apps.folder","parents":["dir_clases"]}]}"""
                query.contains("'dir_sin' in parents") ->
                    """{"files":[{"id":"dir_mes","name":"2027-01","mimeType":"application/vnd.google-apps.folder","parents":["dir_sin"]}]}"""
                query.contains("'dir_mes' in parents") ->
                    """{"files":[
                        {"id":"file_xopp_a","name":"2027-01-01_Clase.xopp","mimeType":"application/x-xopp","size":"2048","modifiedTime":"2027-01-01T07:00:00Z","md5Checksum":"md5x","parents":["dir_mes"],"appProperties":{"doc_id":"doc_a1"}},
                        {"id":"file_m4a_1","name":"audio_1767200000000.m4a","mimeType":"audio/mp4","size":"12000","modifiedTime":"2027-01-01T07:00:05Z","md5Checksum":"md5a","parents":["dir_mes"]}
                    ]}"""
                else -> """{"files":[]}"""
            }.toByteArray(StandardCharsets.UTF_8)
            ex.sendResponseHeaders(200, jsonResp.size.toLong())
            ex.responseBody.use { it.write(jsonResp) }
        }
        srv.start()
        try {
            Drive.ARCHIVOS = "http://127.0.0.1:${srv.address.port}/drive/v3/files"
            val archivos = Drive.listarApuntesClasesConToken("tok")
            assertEquals("El .m4a nunca debe crear una tarjeta aparte", 1, archivos.size)
            assertEquals("file_xopp_a", archivos[0].fileId)
            assertEquals("file_m4a_1", archivos[0].audioFileIds["audio_1767200000000.m4a"])
        } finally {
            srv.stop(0)
        }
    }

    @Test
    fun f5A11SubirAPcEnviaCabeceraTituloYRolAudioIntacto() {
        var recibidoNombre = ""
        var recibidoRol = ""
        var recibidoTitulo = ""
        val srv = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        srv.createContext("/api/subir") { ex ->
            recibidoNombre = URLDecoder.decode(ex.requestHeaders.getFirst("X-Nombre").orEmpty(), "UTF-8")
            recibidoRol = URLDecoder.decode(ex.requestHeaders.getFirst("X-Rol").orEmpty(), "UTF-8")
            recibidoTitulo = URLDecoder.decode(ex.requestHeaders.getFirst("X-Titulo").orEmpty(), "UTF-8")
            ex.requestBody.readBytes()
            val resp = """{"ok":true}""".toByteArray(StandardCharsets.UTF_8)
            ex.sendResponseHeaders(200, resp.size.toLong())
            ex.responseBody.use { it.write(resp) }
        }
        srv.start()
        val tmpAudio = java.io.File.createTempFile("audio_1798804121729_", ".m4a").apply {
            writeBytes(byteArrayOf(0, 0, 0, 24, 102, 116, 121, 112))
        }
        try {
            Envio.subirAPcConClave(
                "clave-prueba",
                "127.0.0.1:${srv.address.port}",
                tmpAudio,
                "audio_1798804121729.m4a",
                "",
                "doc_audio_lan",
                "audio:audio_1798804121729.m4a",
                "2027-01-01T07:35:00Z",
                "Apunte 31 dic · 19:01",
            )
            assertEquals("audio_1798804121729.m4a", recibidoNombre)
            assertEquals("audio:audio_1798804121729.m4a", recibidoRol)
            assertEquals("Apunte 31 dic · 19:01", recibidoTitulo)
        } finally {
            tmpAudio.delete()
            srv.stop(0)
        }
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
