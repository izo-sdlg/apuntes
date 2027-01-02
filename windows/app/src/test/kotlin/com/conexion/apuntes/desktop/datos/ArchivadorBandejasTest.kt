package com.conexion.apuntes.desktop.datos

import com.conexion.apuntes.desktop.red.ServidorLocalDesktop
import com.conexion.apuntes.documento.CodecXopp
import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.FondoPagina
import com.conexion.apuntes.documento.HerramientaTrazo
import com.conexion.apuntes.documento.Pagina
import com.conexion.apuntes.documento.TamanoHojaPreset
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
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class ArchivadorBandejasTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun crearConfig(archivar: Boolean): Triple<ConfigConexionDesktop, File, File> {
        val dirApp = tempFolder.newFolder("appdata_${System.nanoTime()}")
        val raiz = tempFolder.newFolder("apuntes_${System.nanoTime()}")
        val buzonDrive = tempFolder.newFolder("buzon_drive_${System.nanoTime()}")
        val cfg = ConfigConexionDesktop(
            raiz = raiz,
            entrada = File(raiz, "Entrada"),
            apuntes = File(raiz, "Clases"),
            duplicados = File(raiz, "_Duplicados"),
            baseDatosLocal = File(dirApp, "indice.sqlite3"),
            buzonTableta = buzonDrive,
            archivar = archivar,
            puerto = 0,
            clave = "clave-w53-test",
            materiasAlias = linkedMapOf(
                "calc" to "Cálculo II",
                "calculo ii" to "Cálculo II",
                "discretas" to "Estructuras Discretas",
                "arqui" to "Arquitectura de Computadores",
            ),
        )
        cfg.prepararDirectorios()
        return Triple(cfg, dirApp, buzonDrive)
    }

    private fun crearXoppValidoBytes(titulo: String, conPdfFondo: Boolean = true): ByteArray {
        val fondo = if (conPdfFondo) {
            FondoPagina.Pdf(domain = "attach", filename = CodecXopp.FILENAME_PDF_ATTACH, pageNo = 1)
        } else {
            FondoPagina.Solido()
        }
        val pag = Pagina.crear(TamanoHojaPreset.A4, fondo = fondo).apply {
            capas[0].elementos.add(
                ElementoPagina.Trazo(
                    tool = HerramientaTrazo.PEN,
                    colorArgb = 0xFF1D1F24.toInt(),
                    anchoBase = 1.41f,
                    puntos = floatArrayOf(20f, 20f, 120f, 90f),
                ),
            )
        }
        val doc = Documento(
            docId = "tmp_id",
            titulo = titulo,
            paginas = mutableListOf(pag),
            pdfAdjunto = if (conPdfFondo) CodecXopp.FILENAME_PDF_ATTACH else null,
        )
        return ByteArrayOutputStream().use { baos ->
            CodecXopp.escribir(doc, baos)
            baos.toByteArray()
        }
    }

    private fun crearPdfMinimoBytes(etiqueta: String): ByteArray =
        "%PDF-1.4\n%$etiqueta\n1 0 obj << /Type /Catalog >> endobj\n%%EOF\n".toByteArray(StandardCharsets.US_ASCII)

    private fun enc(valor: String): String =
        URLEncoder.encode(valor, "UTF-8").replace("+", "%20")

    private fun subirHttp(
        puerto: Int,
        clave: String,
        nombre: String,
        materia: String,
        docId: String,
        rol: String,
        modificado: String,
        datos: ByteArray,
    ): Int {
        val con = (URI("http://127.0.0.1:$puerto/api/subir").toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 4_000
            readTimeout = 8_000
            setFixedLengthStreamingMode(datos.size)
            setRequestProperty("X-Clave", clave)
            setRequestProperty("X-Nombre", enc(nombre))
            setRequestProperty("X-Materia", enc(materia))
            if (docId.isNotEmpty()) setRequestProperty("X-Doc-Id", enc(docId))
            if (rol.isNotEmpty()) setRequestProperty("X-Rol", enc(rol))
            if (modificado.isNotEmpty()) setRequestProperty("X-Modificado", enc(modificado))
            outputStream.use { it.write(datos) }
        }
        return try {
            con.responseCode
        } finally {
            con.disconnect()
        }
    }

    private fun httpGetBytes(puerto: Int, ruta: String, clave: String): Pair<Int, ByteArray> {
        val con = (URI("http://127.0.0.1:$puerto$ruta").toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 4_000
            readTimeout = 8_000
            setRequestProperty("X-Clave", clave)
        }
        return try {
            val code = con.responseCode
            val stream = if (code in 200..399) con.inputStream else con.errorStream
            code to (stream?.use { it.readBytes() } ?: ByteArray(0))
        } finally {
            con.disconnect()
        }
    }

    @Test
    fun reglaArchivarFalseNoTocaNingunArchivoEnEntradaNiEnBuzonDrive() {
        val (cfg, _, buzonDrive) = crearConfig(archivar = false)

        val archEntrada = File(File(cfg.entrada, "calc").apply { mkdirs() }, "Integrales.xopp").apply {
            writeBytes(crearXoppValidoBytes("Integrales", conPdfFondo = false))
        }
        val archManifiesto = File(archEntrada.parentFile, "Integrales.xopp.conexion.json").apply {
            writeText("""{"doc_id":"doc_readonly","rol":"xopp","titulo":"Integrales","materia":"calc"}""")
        }
        val archDrive = File(File(buzonDrive, "arqui").apply { mkdirs() }, "Pipeline.pdf").apply {
            writeBytes(crearPdfMinimoBytes("drive-readonly"))
        }

        BaseDatosDesktop(cfg.baseDatosLocal).use { bd ->
            ArchivadorBandejas(cfg, bd, esperaEstableMs = 0L).use { arch ->
                val res = arch.archivarAhora()
                assertEquals(ResumenArchivado(0, 0, 0), res)
                assertTrue("Con archivar=false Entrada/ no debe tocarse", archEntrada.isFile)
                assertTrue("Con archivar=false los manifiestos no deben borrarse", archManifiesto.isFile)
                assertTrue("Con archivar=false Apuntes-tableta/ no debe tocarse", archDrive.isFile)
                assertTrue("Clases/ debe permanecer vacío", cfg.apuntes.walkTopDown().none { it.isFile })
                assertTrue("BD no debe registrar archivos de bandeja", bd.todas().isEmpty())
            }
        }
    }

    @Test
    fun flujoHttpYDriveActualizaTresVecesConCambioDeMateriaYRenombradoSinDuplicados() {
        val (cfg, dirApp, buzonDrive) = crearConfig(archivar = true)
        val docId = "doc_w53_0001"

        BaseDatosDesktop(cfg.baseDatosLocal).use { bd ->
            val archivador = ArchivadorBandejas(cfg, bd, esperaEstableMs = 0L)
            val vigilante = VigilanteDrive(
                raizClases = cfg.apuntes,
                directorioStaging = VigilanteDrive.directorioStagingPorDefecto(dirApp),
                baseDatos = bd,
            )

            ServidorLocalDesktop(
                config = cfg,
                baseDatos = bd,
                host = "127.0.0.1",
                puertoSolicitado = 0,
            ).use { srv ->
                assertTrue(srv.iniciar())
                val p = srv.puertoActivo

                // --- Envío 1 (Wi-Fi POST /api/subir): bgpdf + xopp + pdf en Cálculo II ---
                assertEquals(200, subirHttp(p, cfg.clave, "Integrales.xopp.bg.pdf", "calc", docId, "bgpdf", "2026-12-25T10:00:00Z", crearPdfMinimoBytes("bg-v1")))
                assertEquals(200, subirHttp(p, cfg.clave, "Integrales.xopp", "calc", docId, "xopp", "2026-12-25T10:00:00Z", crearXoppValidoBytes("Integrales v1")))
                assertEquals(200, subirHttp(p, cfg.clave, "Integrales.pdf", "calc", docId, "pdf", "2026-12-25T10:00:00Z", crearPdfMinimoBytes("export-v1")))

                val res1 = archivador.archivarAhora()
                assertTrue("Debe archivar los artefactos del lote 1", res1.archivadas >= 2)
                assertEquals(0, res1.duplicadas)
                assertEquals(1, bd.todas().size)

                val fila1 = bd.porDocId(docId)
                assertNotNull(fila1)
                assertEquals("Cálculo II", fila1!!.materia)
                assertEquals("pdf", fila1.tipo)
                assertTrue(fila1.ruta.endsWith(".pdf"))
                assertTrue(fila1.rutaXopp.endsWith(".xopp"))
                val pXopp1 = File(fila1.rutaXopp)
                val pBg1 = ArchivadorBandejas.bgPdfDeXopp(pXopp1)
                assertTrue(pXopp1.isFile)
                assertTrue(pBg1.isFile)
                assertTrue("Debe haber generado miniatura local", fila1.rutaPreview.isNotBlank() && File(fila1.rutaPreview).isFile)

                // --- Envío 2 (Wi-Fi): edición de contenido y renombrado en la misma materia ---
                val xoppV2 = crearXoppValidoBytes("Integrales impropias")
                assertEquals(200, subirHttp(p, cfg.clave, "Integrales impropias.xopp", "calc", docId, "xopp", "2026-12-25T11:00:00Z", xoppV2))
                assertEquals(200, subirHttp(p, cfg.clave, "Integrales impropias.pdf", "calc", docId, "pdf", "2026-12-25T11:00:00Z", crearPdfMinimoBytes("export-v2")))
                archivador.archivarAhora()

                assertEquals(1, bd.todas().size)
                assertFalse("El .xopp antiguo debe haberse migrado sin residuos", pXopp1.exists())
                assertFalse("El .bg.pdf antiguo debe haberse migrado sin residuos", pBg1.exists())

                // --- Envío 3 (Buzón Google Drive Apuntes-tableta/): cambio de materia Cálculo II -> Estructuras Discretas ---
                val dirDiscretasDrive = File(buzonDrive, "discretas").apply { mkdirs() }
                val xoppV3 = crearXoppValidoBytes("Grafos y series")
                val pdfV3 = crearPdfMinimoBytes("export-v3")
                File(dirDiscretasDrive, "Grafos y series.xopp").writeBytes(xoppV3)
                File(dirDiscretasDrive, "Grafos y series.xopp.conexion.json").writeText(
                    """{"doc_id":"$docId","rol":"xopp","titulo":"Grafos y series","materia":"discretas","modificado":"2026-12-25T12:00:00Z"}""",
                    StandardCharsets.UTF_8,
                )
                File(dirDiscretasDrive, "Grafos y series.pdf").writeBytes(pdfV3)
                File(dirDiscretasDrive, "Grafos y series.pdf.conexion.json").writeText(
                    """{"doc_id":"$docId","rol":"pdf","titulo":"Grafos y series","materia":"discretas","modificado":"2026-12-25T12:00:00Z"}""",
                    StandardCharsets.UTF_8,
                )

                archivador.archivarAhora()

                assertEquals("Debe seguir existiendo 1 único registro en SQLite", 1, bd.todas().size)
                val fila3 = bd.porDocId(docId)!!
                assertEquals("Estructuras Discretas", fila3.materia)
                assertEquals("Grafos y series", fila3.titulo)

                // Verificar exactamente los 3 archivos finales en Clases/, 0 en _Duplicados/ y 0 .conexion.json
                val archivosClases = cfg.apuntes.walkTopDown().filter { it.isFile }.map { it.name }.sorted().toList()
                assertEquals(
                    listOf(
                        "2026-12-25_Grafos y series.pdf",
                        "2026-12-25_Grafos y series.xopp",
                        "2026-12-25_Grafos y series.xopp.bg.pdf",
                    ),
                    archivosClases,
                )
                assertTrue(cfg.duplicados.walkTopDown().none { it.isFile })
                assertTrue(cfg.entrada.walkTopDown().none { it.isFile })
                assertTrue(buzonDrive.walkTopDown().none { it.isFile })
                assertTrue("El buzón de primer nivel en Drive debe conservarse", dirDiscretasDrive.isDirectory)

                // Verificar compatibilidad directa con GET /api/notas/sync y GET /archivo/xopp/<doc_id>
                val (codSync, bytesSync) = httpGetBytes(p, "/api/notas/sync", cfg.clave)
                assertEquals(200, codSync)
                val jsonSync = String(bytesSync, StandardCharsets.UTF_8)
                val shaV3 = VigilanteDrive.sha256Archivo(File(fila3.rutaXopp))
                assertTrue(jsonSync.contains("\"doc_id\":\"$docId\""))
                assertTrue(jsonSync.contains("\"huella_xopp\":\"$shaV3\""))
                assertTrue(jsonSync.contains("\"materia\":\"Estructuras Discretas\""))

                val (codXopp, bytesDescargados) = httpGetBytes(p, "/archivo/xopp/$docId", cfg.clave)
                assertEquals(200, codXopp)
                assertArrayEquals(xoppV3, bytesDescargados)

                // Reconciliar con VigilanteDrive NO debe duplicar filas ni borrar doc_id
                vigilante.escanearEIndexarTodo()
                assertEquals(1, bd.todas().size)
                assertNotNull("VigilanteDrive debe preservar doc_id en filas unificadas", bd.porDocId(docId))
                assertTrue(bd.porDocId(docId)!!.ruta.endsWith(".pdf"))
                assertTrue(bd.porDocId(docId)!!.rutaXopp.endsWith(".xopp"))
            }
        }
    }

    @Test
    fun archivosClasicosSinDocIdAnalizanNombreDeduplicanSha256YConservanBuzonesPrimerNivel() {
        val (cfg, _, _) = crearConfig(archivar = true)

        // 1. Archivo en raíz de Entrada/ con fecha, ruido, prefijo materia, hora y sufijo "(1)"
        val f1 = File(cfg.entrada, "2026-12-15_Nota_calc - Derivadas parciales_10-30(1).txt").apply {
            writeText("Contenido de derivadas parciales para FTS5", StandardCharsets.UTF_8)
        }
        // 2. Archivo dentro de subcarpeta anidada (profundidad 2): el buzón "arqui" se conserva, "tmp_sub" se borra
        val buzonArqui = File(cfg.entrada, "arqui")
        val subAnidada = File(buzonArqui, "tmp_sub").apply { mkdirs() }
        val f2 = File(subAnidada, "2026-12-18_Pipeline RISC-V.txt").apply {
            writeText("Riesgos RAW y forwarding", StandardCharsets.UTF_8)
        }

        BaseDatosDesktop(cfg.baseDatosLocal).use { bd ->
            ArchivadorBandejas(cfg, bd, esperaEstableMs = 0L).use { arch ->
                val r1 = arch.archivarAhora()
                assertEquals(2, r1.archivadas)
                assertEquals(0, r1.duplicadas)
                assertFalse(f1.exists())
                assertFalse(f2.exists())
                assertTrue("El buzón de primer nivel Entrada/arqui debe seguir existiendo", buzonArqui.isDirectory)
                assertFalse("La subcarpeta anidada vacía debe limpiarse", subAnidada.exists())

                val halladaCalc = bd.buscar("derivadas")
                assertEquals(1, halladaCalc.size)
                assertEquals("Cálculo II", halladaCalc[0].materia)
                assertEquals("Derivadas parciales", halladaCalc[0].titulo)
                assertEquals("2026-12-15", halladaCalc[0].fecha)

                val halladaArqui = bd.buscar("forwarding")
                assertEquals(1, halladaArqui.size)
                assertEquals("Arquitectura de Computadores", halladaArqui[0].materia)

                // 3. Reenviar un archivo byte-a-byte idéntico -> movido a _Duplicados/
                File(cfg.entrada, "copia_repetida.txt").writeText(
                    "Contenido de derivadas parciales para FTS5",
                    StandardCharsets.UTF_8,
                )
                val rDup = arch.archivarAhora()
                assertEquals(0, rDup.archivadas)
                assertEquals(1, rDup.duplicadas)
                assertTrue(File(cfg.duplicados, "copia_repetida.txt").isFile)
                assertEquals(2, bd.todas().size)

                // 4. Archivo distinto con mismo nombre -> crea sufijo -2 sin sobreescribir
                File(cfg.entrada, "2026-12-15_calc - Derivadas parciales.txt").writeText(
                    "Segunda clase distinta sobre derivadas",
                    StandardCharsets.UTF_8,
                )
                val rCol = arch.archivarAhora()
                assertEquals(1, rCol.archivadas)
                assertEquals(3, bd.todas().size)
                assertTrue(
                    File(cfg.apuntes, "Cálculo II/2026-12/2026-12-15_Derivadas parciales-2.txt").isFile,
                )
            }
        }
    }

    @Test
    fun disparoAutomaticoDesdeServidorLocalArchivaEnSegundoPlanoTrasPostSubir() {
        val (cfg, _, _) = crearConfig(archivar = true)
        val archivadoLatch = CountDownLatch(1)

        BaseDatosDesktop(cfg.baseDatosLocal).use { bd ->
            ArchivadorBandejas(
                config = cfg,
                baseDatos = bd,
                esperaEstableMs = 0L,
                intervaloSondeoMs = 30_000L,
                onArchivadoCompletado = { res ->
                    if (res.archivadas > 0) archivadoLatch.countDown()
                },
            ).use { arch ->
                arch.iniciar()
                ServidorLocalDesktop(
                    config = cfg,
                    baseDatos = bd,
                    host = "127.0.0.1",
                    puertoSolicitado = 0,
                    onArchivoSubido = { arch.solicitarArchivadoPronto(retardoMs = 80L) },
                ).use { srv ->
                    assertTrue(srv.iniciar())
                    val code = subirHttp(
                        puerto = srv.puertoActivo,
                        clave = cfg.clave,
                        nombre = "AutoArchivado.xopp",
                        materia = "calc",
                        docId = "doc_auto_99",
                        rol = "xopp",
                        modificado = "2026-12-30T06:00:00Z",
                        datos = crearXoppValidoBytes("AutoArchivado", conPdfFondo = false),
                    )
                    assertEquals(200, code)
                    assertTrue(
                        "El archivador en segundo plano debe recoger la subida automáticamente",
                        archivadoLatch.await(4, TimeUnit.SECONDS),
                    )
                    val nota = bd.porDocId("doc_auto_99")
                    assertNotNull(nota)
                    assertEquals("Cálculo II", nota!!.materia)
                    assertTrue(File(nota.rutaXopp).isFile)
                }
            }
        }
    }

    @Test
    fun w6A3ArchivadorUnificaCarpetasAliasYResguardaCambiosPcAnteSubidaDivergenteDeTablet() {
        val (cfg, _, buzonDrive) = crearConfig(archivar = true)
        BaseDatosDesktop(cfg.baseDatosLocal).use { bd ->
            val archivador = ArchivadorBandejas(cfg, bd, esperaEstableMs = 0L)

            // 1. Existe en Clases/ un cuaderno en carpeta corta `Arqui/2026-12/2026-12-31_prueba sync.xopp`
            val dirArqui = File(cfg.apuntes, "Arqui/2026-12").apply { mkdirs() }
            val xoppExistente = File(dirArqui, "2026-12-31_prueba sync.xopp").apply {
                writeBytes(crearXoppValidoBytes("prueba sync", conPdfFondo = false))
            }
            val shaOriginal = VigilanteDrive.sha256Archivo(xoppExistente)
            bd.upsertNota(
                NotaIndexada(
                    docId = "doc_local_pc",
                    ruta = xoppExistente.absolutePath,
                    rutaXopp = xoppExistente.absolutePath,
                    titulo = "prueba sync",
                    materia = "Arqui",
                    fecha = "2026-12-31",
                    tipo = "xopp",
                    bytes = xoppExistente.length(),
                    huella = shaOriginal,
                    sha256Base = "sha_version_anterior_conocida", // simula que la laptop/PC lo editó después
                ),
            )

            // 2. La tablet sube `prueba sync.xopp` con alias `arqui` y distinto doc_id (contenido diferente)
            val dirBuzon = File(buzonDrive, "arqui").apply { mkdirs() }
            val xoppTablet = File(dirBuzon, "prueba sync.xopp").apply {
                writeBytes(crearXoppValidoBytes("prueba sync tablet", conPdfFondo = false))
            }
            File(dirBuzon, "prueba sync.xopp.conexion.json").writeText(
                """{"doc_id":"doc_tablet_1","rol":"xopp","titulo":"prueba sync","materia":"arqui","modificado":"2026-12-31T20:31:00Z"}""",
                StandardCharsets.UTF_8,
            )

            archivador.archivarAhora()

            // Debe haber quedado en la MISMA carpeta `Arqui/2026-12` (sin crear otra en `Arquitectura de Computadores`)
            val dirArqComp = File(cfg.apuntes, "Arquitectura de Computadores")
            assertFalse("No debe crear carpeta paralela duplicada", dirArqComp.exists())
            val archivosArqui = dirArqui.listFiles().orEmpty().map { it.name }.sorted()
            assertEquals("Debe conservar el archivo principal + copia conflicto de la edición PC/laptop", 2, archivosArqui.size)
            assertTrue(archivosArqui.any { it == "2026-12-31_prueba sync.xopp" })
            assertTrue(archivosArqui.any { it.contains("conflicto") && it.endsWith(".xopp") })
        }
    }

    @Test
    fun f5A6LeaseAntiDobleArchivadorPausaSegundoEquipoYConfigTomlPorDefectoEsLector() {
        val (cfg, dirApp, buzonDrive) = crearConfig(archivar = true)
        var reloj = 1_767_300_000_000L

        // 1. PC-PRINCIPAL registra su propiedad del archivador en Drive
        val archivoLease = File(cfg.raiz, com.conexion.apuntes.datos.ManifiestoSincronizacionDrive.ARCHIVO_ARCHIVADOR_PROPIETARIO)
        archivoLease.writeText(
            com.conexion.apuntes.datos.ManifiestoSincronizacionDrive.codificarPropietarioArchivadorJson(
                com.conexion.apuntes.datos.PropietarioArchivadorDrive(
                    equipo = "PC-PRINCIPAL",
                    activo = true,
                    actualizadoUtc = reloj,
                ),
            ),
            StandardCharsets.UTF_8,
        )

        // 2. Un equipo nuevo sin `[pc] archivar` en conexion.toml debe detectar a PC-PRINCIPAL y arrancar como Lector (archivar=false)
        val tomlNuevo = File(dirApp, "conexion_laptop_nueva.toml")
        tomlNuevo.writeText(
            """
            [rutas]
            raiz = "${cfg.raiz.absolutePath.replace("\\", "/")}"
            apuntes = "Clases"
            """.trimIndent() + "\n",
            StandardCharsets.UTF_8,
        )
        assertTrue(ConfigToml.hayOtroArchivadorRegistradoEnRaiz(cfg.raiz, miEquipo = "LAPTOP-IDEAPAD"))
        assertFalse(ConfigToml.hayOtroArchivadorRegistradoEnRaiz(cfg.raiz, miEquipo = "PC-PRINCIPAL"))
        val cfgLaptop = ConfigToml.cargar(tomlNuevo, dirApp, unidades = emptyList())
        assertFalse("Un equipo adicional debe arrancar en modo Lector cuando ya existe otro archivador", cfgLaptop.archivar)

        // 3. Incluso si la laptop tenía archivar=true, el lease pausa el archivado y avisa el equipo propietario
        val dirSub = File(buzonDrive, "discretas").apply { mkdirs() }
        val xoppBuzon = File(dirSub, "Grafos.xopp").apply {
            writeBytes(crearXoppValidoBytes("Grafos", conPdfFondo = false))
        }
        var conflictoReportado: String? = null
        BaseDatosDesktop(cfg.baseDatosLocal).use { bd ->
            ArchivadorBandejas(
                proveedorConfig = { cfg },
                baseDatos = bd,
                esperaEstableMs = 0L,
                onConflictoArchivador = { conflictoReportado = it },
                relojMs = { reloj },
                nombreEquipo = "LAPTOP-IDEAPAD",
                ttlLeaseArchivadorMs = 60_000L,
            ).use { archLaptop ->
                val resPausado = archLaptop.archivarAhora()
                assertEquals(ResumenArchivado(0, 0, 0), resPausado)
                assertEquals("PC-PRINCIPAL", conflictoReportado)
                assertTrue("No debe mover archivos mientras otro PC es propietario", xoppBuzon.isFile)

                // Al expirar el TTL del otro equipo, puede tomar control si sigue en modo Archivador
                reloj += 120_000L
                val resRetomado = archLaptop.archivarAhora()
                assertEquals(1, resRetomado.archivadas)
                assertEquals(null, conflictoReportado)
                assertFalse(xoppBuzon.exists())
            }
        }
    }

    @Test
    fun f5A6MateriaOcultaYColisionDriveSeEnrutanASinClasificarSinCrearCalcUno() {
        val (cfg, _, buzonDrive) = crearConfig(archivar = true)
        val dirCalcColision = File(buzonDrive, "Calc (1)").apply { mkdirs() }
        File(dirCalcColision, "Nota prueba.xopp").writeBytes(crearXoppValidoBytes("Nota prueba", conPdfFondo = false))
        File(dirCalcColision, "Nota prueba.xopp.conexion.json").writeText(
            """{"doc_id":"doc_calc_oculto","rol":"xopp","titulo":"Nota prueba","materia":"calc","modificado":"2027-01-01T01:00:00Z"}""",
            StandardCharsets.UTF_8,
        )

        BaseDatosDesktop(cfg.baseDatosLocal).use { bd ->
            ArchivadorBandejas(
                proveedorConfig = { cfg },
                baseDatos = bd,
                esperaEstableMs = 0L,
                proveedorMateriasOcultas = { setOf("calc", "calculo ii") },
                nombreEquipo = "PC-UNICO",
            ).use { arch ->
                val res = arch.archivarAhora()
                assertEquals(1, res.archivadas)
                val nota = bd.porDocId("doc_calc_oculto")
                assertNotNull(nota)
                assertEquals("Sin clasificar", nota!!.materia)
                assertFalse("No debe crear carpeta fantasma Calc (1)", File(cfg.apuntes, "Calc (1)").exists())
                assertFalse("No debe recrear carpeta oculta Calc", File(cfg.apuntes, "Calc").exists())
                assertFalse("No debe recrear carpeta oculta Cálculo II", File(cfg.apuntes, "Cálculo II").exists())
                assertTrue("Debe archivar dentro de Sin clasificar", File(nota.rutaXopp).absolutePath.contains("Sin clasificar"))
            }
        }
    }

    @Test
    fun f5A10ArchivadorGuardaAudioM4aJuntoAlXoppSinCrearFilaNota() {
        val (cfg, _, buzonDrive) = crearConfig(archivar = true)
        val dirDiscretas = File(buzonDrive, "discretas").apply { mkdirs() }
        val docId = "doc_audio_f5a10"

        File(dirDiscretas, "Clase Audio.xopp").writeBytes(crearXoppValidoBytes("Clase Audio", conPdfFondo = false))
        File(dirDiscretas, "Clase Audio.xopp.conexion.json").writeText(
            """{"doc_id":"$docId","rol":"xopp","titulo":"Clase Audio","materia":"discretas","modificado":"2027-01-01T07:00:00Z"}""",
            StandardCharsets.UTF_8,
        )
        val bytesAudio = byteArrayOf(0, 0, 0, 24, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte())
        File(dirDiscretas, "audio_1767200000000.m4a").writeBytes(bytesAudio)
        File(dirDiscretas, "audio_1767200000000.m4a.conexion.json").writeText(
            """{"doc_id":"$docId","rol":"audio:audio_1767200000000.m4a","titulo":"Clase Audio","materia":"discretas","modificado":"2027-01-01T07:00:00Z","archivo":"audio_1767200000000.m4a"}""",
            StandardCharsets.UTF_8,
        )

        BaseDatosDesktop(cfg.baseDatosLocal).use { bd ->
            ArchivadorBandejas(
                proveedorConfig = { cfg },
                baseDatos = bd,
                esperaEstableMs = 0L,
                nombreEquipo = "PC-AUDIO",
            ).use { arch ->
                val res = arch.archivarAhora()
                assertEquals(2, res.archivadas)
                assertEquals("El .m4a nunca debe crear una tarjeta/fila extra en SQLite", 1, bd.todas().size)
                val nota = bd.porDocId(docId)
                assertNotNull(nota)
                val carpetaXopp = File(nota!!.rutaXopp).parentFile
                val audioArchivado = File(carpetaXopp, "audio_1767200000000.m4a")
                assertTrue("El .m4a debe quedar junto al .xopp conservando su nombre exacto", audioArchivado.isFile)
                assertArrayEquals(bytesAudio, audioArchivado.readBytes())
                assertTrue("Los manifiestos deben limpiarse del buzón", dirDiscretas.listFiles().orEmpty().isEmpty())
            }
        }
    }

    @Test
    fun f5A11ArchivadorEmparejaAudioPorReferenciaXmlInclusoConDocIdDistintoYMateriaOculta() {
        val (cfg, _, buzonDrive) = crearConfig(archivar = true)

        // Escenario real de v1.1.1: el .xopp ya vive en Clases/Calc/2027-01/ con otro docId
        // (generado al escanear Drive) y referencia `audio_1798804121729.m4a` en su XML.
        val dirCalcMes = File(cfg.apuntes, "Calc/2027-01").apply { mkdirs() }
        val xoppExistente = File(dirCalcMes, "2027-01-01_Apunte 31 dic.xopp")
        val pag = com.conexion.apuntes.documento.Pagina.crear(com.conexion.apuntes.documento.TamanoHojaPreset.A4)
        pag.capas[0].elementos.add(
            com.conexion.apuntes.documento.ElementoPagina.Trazo(
                tool = com.conexion.apuntes.documento.HerramientaTrazo.PEN,
                colorArgb = 0xFF007AFF.toInt(),
                anchoBase = 2.26f,
                puntos = floatArrayOf(327.8f, 191.9f, 327.9f, 192.0f),
                audioFn = "audio_1798804121729.m4a",
                audioTs = 0L,
            ),
        )
        com.conexion.apuntes.documento.CodecXopp.escribirArchivo(
            com.conexion.apuntes.documento.Documento(
                docId = "doc_win_escaneado",
                titulo = "Apunte 31 dic",
                paginas = mutableListOf(pag),
            ),
            xoppExistente,
        )

        // Llega el .m4a a la raíz de Apuntes-tableta con doc_id de la tablet (distinto) y materia "" (Sin clasificar)
        val bytesAudio = byteArrayOf(0, 0, 0, 24, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte())
        File(buzonDrive, "audio_1798804121729.m4a").writeBytes(bytesAudio)
        File(buzonDrive, "audio_1798804121729.m4a.conexion.json").writeText(
            """{"doc_id":"doc_tablet_otro","rol":"audio:audio_1798804121729.m4a","titulo":"Apunte 31 dic","materia":"","modificado":"2027-01-01T07:35:00Z","archivo":"audio_1798804121729.m4a"}""",
            StandardCharsets.UTF_8,
        )

        BaseDatosDesktop(cfg.baseDatosLocal).use { bd ->
            ArchivadorBandejas(
                proveedorConfig = { cfg },
                baseDatos = bd,
                esperaEstableMs = 0L,
                proveedorMateriasOcultas = { setOf("calc", "calculo ii") },
                nombreEquipo = "PC-AUDIO-XML",
            ).use { arch ->
                val res = arch.archivarAhora()
                assertEquals(1, res.archivadas)
                val audioEnCalc = File(dirCalcMes, "audio_1798804121729.m4a")
                assertTrue("Debe archivarse junto al .xopp en Clases/Calc/2027-01/", audioEnCalc.isFile)
                assertArrayEquals(bytesAudio, audioEnCalc.readBytes())
                assertFalse(
                    "No debe extraviarse en Clases/Sin clasificar/",
                    File(cfg.apuntes, "Sin clasificar").walkTopDown().any { it.name == "audio_1798804121729.m4a" },
                )
            }
        }
    }

    @Test
    fun f5A11ArchivadorEmparejaTituloConDosPuntosYEvitaResucitarGeneral() {
        val (cfg, _, buzonDrive) = crearConfig(archivar = true)
        val dirCalcMes = File(cfg.apuntes, "Calc/2027-01").apply { mkdirs() }
        val xoppExistente = File(dirCalcMes, "2027-01-01_Apunte 31 dic · 19 01.xopp").apply {
            writeBytes(crearXoppValidoBytes("Apunte 31 dic · 19:01", conPdfFondo = false))
        }

        BaseDatosDesktop(cfg.baseDatosLocal).use { bd ->
            // Nota existente en SQLite con `:` en el título (como crea Android por defecto)
            bd.upsertNota(
                NotaIndexada(
                    docId = "doc_win_colon",
                    ruta = xoppExistente.absolutePath,
                    rutaXopp = xoppExistente.absolutePath,
                    titulo = "Apunte 31 dic · 19:01",
                    materia = "Calc",
                    fecha = "2027-01-01",
                    tipo = "xopp",
                    bytes = xoppExistente.length(),
                    huella = VigilanteDrive.sha256Archivo(xoppExistente),
                    sha256Base = VigilanteDrive.sha256Archivo(xoppExistente),
                ),
            )

            // Llega desde Apuntes-tableta/General/ con espacio `19 01` y doc_id de la tablet
            val dirGen = File(buzonDrive, "General").apply { mkdirs() }
            File(dirGen, "Apunte 31 dic · 19 01.xopp").writeBytes(
                crearXoppValidoBytes("Apunte 31 dic · 19:01 actualizado", conPdfFondo = false),
            )
            File(dirGen, "Apunte 31 dic · 19 01.xopp.conexion.json").writeText(
                """{"doc_id":"doc_tablet_colon","rol":"xopp","titulo":"Apunte 31 dic · 19 01","materia":"General","modificado":"2027-01-01T13:05:00Z","archivo":"Apunte 31 dic · 19 01.xopp"}""",
                StandardCharsets.UTF_8,
            )

            ArchivadorBandejas(
                proveedorConfig = { cfg },
                baseDatos = bd,
                esperaEstableMs = 0L,
                proveedorMateriasOcultas = { setOf("calc", "calculo ii") },
                nombreEquipo = "PC-COLON",
            ).use { arch ->
                val res = arch.archivarAhora()
                assertEquals(1, res.archivadas)
                assertEquals("Debe actualizar en sitio sin crear nota duplicada", 1, bd.todas().size)
                assertFalse(
                    "No debe crear carpeta fantasma Clases/General/",
                    File(cfg.apuntes, "General").exists(),
                )
                assertTrue(xoppExistente.isFile)
            }
        }
    }
}
