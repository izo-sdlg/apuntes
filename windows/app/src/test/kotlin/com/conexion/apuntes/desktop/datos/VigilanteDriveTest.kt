package com.conexion.apuntes.desktop.datos

import com.conexion.apuntes.desktop.editor.EditorDesktopViewModel
import com.conexion.apuntes.documento.CodecXopp
import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.FondoPagina
import com.conexion.apuntes.documento.HerramientaTrazo
import com.conexion.apuntes.documento.Pagina
import com.conexion.apuntes.documento.TamanoHojaPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.AccessDeniedException
import java.time.LocalDateTime
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class VigilanteDriveTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun caso1SinConflictoGuardadoAtomicoStagingFsyncYReintentoAnteAccessDeniedDeDrive() {
        val dirDrive = tempFolder.newFolder("drive_clases")
        val dirLocal = tempFolder.newFolder("appdata_local")
        val dirStaging = VigilanteDrive.directorioStagingPorDefecto(dirLocal)
        val intentos = AtomicInteger(0)

        // Simular que Google Drive bloquea los 2 primeros intentos con AccessDeniedException
        val movedorConLock = MovedorArchivoDrive { origen, destino ->
            val n = intentos.incrementAndGet()
            if (n <= 2) {
                throw AccessDeniedException(destino.toString(), null, "Lock transitorio simulado de Google Drive")
            }
            VigilanteDrive.MOVEDOR_DEFECTO.mover(origen, destino)
        }

        BaseDatosDesktop(BaseDatosDesktop.rutaPorDefecto(dirLocal)).use { bd ->
            val vigilante = VigilanteDrive(
                raizClases = dirDrive,
                directorioStaging = dirStaging,
                baseDatos = bd,
                nombreEquipo = "PC-Principal",
                movedor = movedorConLock,
            )

            val archivoDestino = File(File(dirDrive, "Cálculo II/2026-12"), "integrales.xopp")
            val docV1 = crearDocConTrazos("doc_c1", "Integrales", cantidadTrazos = 2)

            val res1 = vigilante.guardarCuadernoSeguro(
                documento = docV1,
                destinoXopp = archivoDestino,
                sha256Base = null,
                hayCambiosLocales = true,
            )
            assertTrue("Debe completarse tras reintentos ante AccessDeniedException", res1 is ResultadoGuardadoDrive.GuardadoLimpio)
            val limpio1 = res1 as ResultadoGuardadoDrive.GuardadoLimpio
            assertEquals("Debe haber necesitado exactamente 3 intentos", 3, intentos.get())
            assertTrue(archivoDestino.isFile && archivoDestino.length() > 80L)
            assertEquals(limpio1.nuevoSha256, VigilanteDrive.sha256Archivo(archivoDestino))
            assertTrue("No deben quedar temporales colgados en staging", dirStaging.listFiles().orEmpty().isEmpty())

            // Guardar versión 2 sin conflicto (sha256Actual == sha256Base)
            val docV2 = crearDocConTrazos("doc_c1", "Integrales", cantidadTrazos = 4)
            val res2 = vigilante.guardarCuadernoSeguro(
                documento = docV2,
                destinoXopp = archivoDestino,
                sha256Base = limpio1.nuevoSha256,
                hayCambiosLocales = true,
            )
            assertTrue(res2 is ResultadoGuardadoDrive.GuardadoLimpio)
            val limpio2 = res2 as ResultadoGuardadoDrive.GuardadoLimpio
            assertNotEquals(limpio1.nuevoSha256, limpio2.nuevoSha256)
            assertEquals(4, CodecXopp.leerArchivo(archivoDestino).totalTrazos())

            // Indexado automáticamente en SQLite local con materia inferida
            val nota = bd.porRuta(archivoDestino.absolutePath)
            assertNotNull(nota)
            assertEquals("Cálculo II", nota!!.materia)
        }
    }

    @Test
    fun caso2CambioRemotoLimpioSinCambiosLocalesPideRecargaYRecargaEnEditor() {
        val dirDrive = tempFolder.newFolder("drive_caso2")
        val dirApp = tempFolder.newFolder("appdata_caso2")
        val archivoDrive = File(File(dirDrive, "Discretas/2026-12"), "grafos.xopp")

        val vigilante = VigilanteDrive(
            raizClases = dirDrive,
            directorioStaging = VigilanteDrive.directorioStagingPorDefecto(dirApp),
            nombreEquipo = "IdeaPad5",
        )

        // 1. Versión inicial v1 (1 trazo)
        val docV1 = crearDocConTrazos("doc_c2", "Grafos", cantidadTrazos = 1)
        val g1 = vigilante.guardarCuadernoSeguro(docV1, archivoDrive, sha256Base = null, hayCambiosLocales = true)
            as ResultadoGuardadoDrive.GuardadoLimpio

        // 2. Otro equipo (PC Escritorio) actualiza el archivo en Drive a v2 (5 trazos)
        val docRemoto = crearDocConTrazos("doc_c2", "Grafos", cantidadTrazos = 5)
        CodecXopp.escribirArchivo(docRemoto, archivoDrive)
        val shaRemoto = VigilanteDrive.sha256Archivo(archivoDrive)
        assertNotEquals(g1.nuevoSha256, shaRemoto)

        // 3. Sin cambios locales -> guardarCuadernoSeguro NO sobreescribe y pide recarga limpia
        val res = vigilante.guardarCuadernoSeguro(
            documento = docV1,
            destinoXopp = archivoDrive,
            sha256Base = g1.nuevoSha256,
            hayCambiosLocales = false,
        )
        assertTrue("Sin cambios locales debe pedir recarga remota", res is ResultadoGuardadoDrive.RequiereRecargaRemota)
        assertEquals(shaRemoto, (res as ResultadoGuardadoDrive.RequiereRecargaRemota).sha256Remoto)
        assertEquals("El archivo remoto de 5 trazos debe permanecer intacto", 5, CodecXopp.leerArchivo(archivoDrive).totalTrazos())

        // 4. Verificar integración directa con EditorDesktopViewModel: recarga limpia automática
        val vm = EditorDesktopViewModel(directorioDatosApp = dirApp)
        try {
            // Abrir v1
            CodecXopp.escribirArchivo(docV1, archivoDrive)
            vm.abrirArchivoXopp(archivoDrive)
            assertEquals(1, vm.pestanaActiva.documento.totalTrazos())
            assertFalse(vm.pestanaActiva.cambiosSinGuardar)

            // Llega v2 desde otro equipo -> manejarCambioRemotoDrive recarga en vivo
            CodecXopp.escribirArchivo(docRemoto, archivoDrive)
            val recargo = vm.manejarCambioRemotoDrive(archivoDrive, VigilanteDrive.sha256Archivo(archivoDrive))
            assertTrue("Editor sin cambios locales debe recargar automáticamente", recargo)
            assertEquals(5, vm.pestanaActiva.documento.totalTrazos())
            assertEquals("Actualizado desde otro dispositivo", vm.ui.value.mensajeEstado)
        } finally {
            vm.guardarEstadoAlCerrar()
        }
    }

    @Test
    fun caso3ConflictoOfflineSimultaneoNuncaSobreescribeYCreaCopiaConflictoConBgPdf() {
        val dirDrive = tempFolder.newFolder("drive_caso3")
        val dirApp = tempFolder.newFolder("appdata_caso3")
        val carpetaMateria = File(dirDrive, "Cálculo II/2026-12").apply { mkdirs() }
        val archivoDrive = File(carpetaMateria, "Calculo II.xopp")

        // Crear un PDF adjunto simulado junto al cuaderno
        val bgPdfOriginal = File(carpetaMateria, "Calculo II.xopp.bg.pdf").apply {
            writeBytes("%PDF-1.4\n%%EOF\n".toByteArray())
        }

        val vigilante = VigilanteDrive(
            raizClases = dirDrive,
            directorioStaging = VigilanteDrive.directorioStagingPorDefecto(dirApp),
            nombreEquipo = "IdeaPad5",
        )

        // 1. Ambos equipos arrancan desde v1 (1 trazo + fondo PDF)
        val docBase = crearDocPdfConTrazos("doc_c3", "Calculo II", cantidadTrazos = 1)
        val g1 = vigilante.guardarCuadernoSeguro(
            documento = docBase,
            destinoXopp = archivoDrive,
            sha256Base = null,
            hayCambiosLocales = true,
            archivoBgPdfOrigen = bgPdfOriginal,
        ) as ResultadoGuardadoDrive.GuardadoLimpio

        // 2. PC Escritorio sube cambios remotos (2 trazos) mientras IdeaPad 5 está offline
        val docRemoto = crearDocPdfConTrazos("doc_c3", "Calculo II", cantidadTrazos = 2)
        CodecXopp.escribirArchivo(docRemoto, archivoDrive)
        val shaRemoto = VigilanteDrive.sha256Archivo(archivoDrive)

        // 3. IdeaPad 5 edita localmente offline (7 trazos) y guarda -> NUNCA sobreescribe Drive
        val docLocalOffline = crearDocPdfConTrazos("doc_c3", "Calculo II", cantidadTrazos = 7)
        val momento = LocalDateTime.of(2026, 12, 29, 16, 55)
        val resConflicto = vigilante.guardarCuadernoSeguro(
            documento = docLocalOffline,
            destinoXopp = archivoDrive,
            sha256Base = g1.nuevoSha256,
            hayCambiosLocales = true,
            archivoBgPdfOrigen = bgPdfOriginal,
            ahora = momento,
        )
        assertTrue("Debe resolver como GuardadoComoConflicto", resConflicto is ResultadoGuardadoDrive.GuardadoComoConflicto)
        val conf = resConflicto as ResultadoGuardadoDrive.GuardadoComoConflicto

        // Archivo original en Drive 100% intacto
        assertEquals(shaRemoto, VigilanteDrive.sha256Archivo(archivoDrive))
        assertEquals(2, CodecXopp.leerArchivo(archivoDrive).totalTrazos())

        // Copia de conflicto creada con formato exacto `<Título> (conflicto <Equipo> YYYY-MM-DD HH-mm).xopp` + sidecar bg.pdf
        assertEquals("Calculo II (conflicto IdeaPad5 2026-12-29 16-55).xopp", conf.archivoConflictoLocal.name)
        assertTrue(conf.archivoConflictoLocal.isFile)
        assertEquals(7, CodecXopp.leerArchivo(conf.archivoConflictoLocal).totalTrazos())
        assertNotNull("Debe copiar también el sidecar .xopp.bg.pdf para la copia de conflicto", conf.archivoBgPdfConflicto)
        assertTrue(conf.archivoBgPdfConflicto!!.isFile)
        assertEquals("${conf.archivoConflictoLocal.name}.bg.pdf", conf.archivoBgPdfConflicto!!.name)

        // Segundo conflicto en el mismo minuto no sobreescribe el primero (agrega sufijo -2)
        val resConflicto2 = vigilante.guardarCuadernoSeguro(
            documento = docLocalOffline,
            destinoXopp = archivoDrive,
            sha256Base = g1.nuevoSha256,
            hayCambiosLocales = true,
            archivoBgPdfOrigen = bgPdfOriginal,
            ahora = momento,
        ) as ResultadoGuardadoDrive.GuardadoComoConflicto
        assertEquals("Calculo II (conflicto IdeaPad5 2026-12-29 16-55)-2.xopp", resConflicto2.archivoConflictoLocal.name)
        assertTrue(resConflicto2.archivoConflictoLocal.isFile)
    }

    @Test
    fun watchServiceDetectaCambiosConDebounceSuprimeEcosPropiosYActualizaBaseDatos() {
        val dirDrive = tempFolder.newFolder("drive_watch")
        val dirLocal = tempFolder.newFolder("appdata_watch")
        val carpetaCalc = File(dirDrive, "Cálculo II/2026-12").apply { mkdirs() }

        val eventosRecibidos = CopyOnWriteArrayList<EventoDrive>()
        val latchRemoto = CountDownLatch(1)
        val latchEliminado = CountDownLatch(1)

        BaseDatosDesktop(BaseDatosDesktop.rutaPorDefecto(dirLocal)).use { bd ->
            VigilanteDrive(
                raizClases = dirDrive,
                directorioStaging = VigilanteDrive.directorioStagingPorDefecto(dirLocal),
                baseDatos = bd,
                debounceMs = 220L,
                nombreEquipo = "PC-Test",
                onEvento = { ev ->
                    eventosRecibidos.add(ev)
                    if (ev is EventoDrive.ArchivoActualizado && ev.archivo.name == "remoto_drive.xopp") {
                        latchRemoto.countDown()
                    }
                    if (ev is EventoDrive.ArchivoEliminado && ev.archivo.name == "remoto_drive.xopp") {
                        latchEliminado.countDown()
                    }
                },
            ).use { vigilante ->
                vigilante.iniciar(escanearAlInicio = true)
                // Dar breve respiro para que WatchService quede registrado en Windows
                Thread.sleep(180L)

                // 1. Escritura propia vía guardarCuadernoSeguro -> NO debe emitir evento externo para este archivo
                val propio = File(carpetaCalc, "propio_local.xopp")
                vigilante.guardarCuadernoSeguro(
                    documento = crearDocConTrazos("doc_prop", "Propio", 1),
                    destinoXopp = propio,
                    sha256Base = null,
                    hayCambiosLocales = true,
                )

                // 2. Simular ráfaga de 3 escrituras externas (como Drive descargando un archivo) -> 1 solo evento tras debounce
                val remoto = File(carpetaCalc, "remoto_drive.xopp")
                repeat(3) { i ->
                    CodecXopp.escribirArchivo(crearDocConTrazos("doc_rem", "Remoto Drive", cantidadTrazos = i + 1), remoto)
                    Thread.sleep(35L)
                }

                assertTrue("WatchService debe notificar el cambio remoto tras debounce", latchRemoto.await(4, TimeUnit.SECONDS))
                // Esperar otro ciclo de debounce para confirmar que no hubo ecos duplicados ni eco del archivo propio
                Thread.sleep(350L)

                val eventosRemoto = eventosRecibidos.filterIsInstance<EventoDrive.ArchivoActualizado>()
                    .filter { it.archivo.name == "remoto_drive.xopp" }
                assertEquals("La ráfaga de 3 escrituras debe colapsarse por debounce a 1 evento", 1, eventosRemoto.size)

                val ecosPropios = eventosRecibidos.filterIsInstance<EventoDrive.ArchivoActualizado>()
                    .filter { it.archivo.name == "propio_local.xopp" }
                assertEquals("Las escrituras propias no deben generar eco remoto", 0, ecosPropios.size)

                // Verificar que SQLite local indexó el archivo remoto con materia "Cálculo II"
                val enBd = bd.porRuta(remoto.absolutePath)
                assertNotNull("El archivo remoto debe quedar indexado en BaseDatosDesktop", enBd)
                assertEquals("Cálculo II", enBd!!.materia)

                // 3. Borrado remoto -> WatchService elimina del índice local
                assertTrue(remoto.delete())
                assertTrue("WatchService debe notificar borrado remoto", latchEliminado.await(4, TimeUnit.SECONDS))
                assertEquals(null, bd.porRuta(remoto.absolutePath))
            }
        }
    }

    @Test
    fun w6A3LinajeXmlDetectaConflictoOfflineRealTrasReconexionDriveSinFalsosPositivosYAbreEnXournalpp() {
        val dirDrivePc = tempFolder.newFolder("drive_pc_w6a3")
        val dirDriveLaptop = tempFolder.newFolder("drive_lap_w6a3")
        val dirAppPc = tempFolder.newFolder("app_pc_w6a3")
        val dirAppLaptop = tempFolder.newFolder("app_lap_w6a3")

        val archivoPc = File(File(dirDrivePc, "Arquitectura/2026-12"), "prueba sync.xopp")
        val archivoLap = File(File(dirDriveLaptop, "Arquitectura/2026-12"), "prueba sync.xopp")

        BaseDatosDesktop(BaseDatosDesktop.rutaPorDefecto(dirAppPc)).use { bdPc ->
            val vigPc = VigilanteDrive(
                raizClases = dirDrivePc,
                directorioStaging = VigilanteDrive.directorioStagingPorDefecto(dirAppPc),
                baseDatos = bdPc,
                nombreEquipo = "PC-Principal",
            )
            val vigLap = VigilanteDrive(
                raizClases = dirDriveLaptop,
                directorioStaging = VigilanteDrive.directorioStagingPorDefecto(dirAppLaptop),
                nombreEquipo = "IdeaPad5",
            )

            // 1. Estado base v0 (1 trazo) sincronizado en ambos Windows
            val g0 = vigPc.guardarCuadernoSeguro(
                crearDocConTrazos("doc_sync", "prueba sync", 1),
                archivoPc,
                sha256Base = null,
                hayCambiosLocales = true,
            ) as ResultadoGuardadoDrive.GuardadoLimpio
            archivoLap.parentFile.mkdirs()
            archivoPc.copyTo(archivoLap, overwrite = true)
            val shaBaseV0 = g0.nuevoSha256

            // 2. Edición secuencial NORMAL ONLINE: Laptop edita desde shaBaseV0 -> Drive copia a PC -> CERO conflictos falsos
            val gLapOnline = vigLap.guardarCuadernoSeguro(
                crearDocConTrazos("doc_sync", "prueba sync", 2),
                archivoLap,
                sha256Base = shaBaseV0,
                hayCambiosLocales = true,
            ) as ResultadoGuardadoDrive.GuardadoLimpio
            assertEquals(shaBaseV0, VigilanteDrive.leerParentShaDeXopp(archivoLap))
            archivoLap.copyTo(archivoPc, overwrite = true)
            val confFalso = vigPc.verificarYMaterializarConflictoOffline(archivoPc, gLapOnline.nuevoSha256)
            assertEquals("Edición secuencial online NO debe crear conflicto falso", null, confFalso)

            // 3. Conflicto OFFLINE real: ambos parten de gLapOnline; PC guarda 4 trazos online, Laptop guarda 6 trazos OFFLINE
            val shaBaseV1 = gLapOnline.nuevoSha256
            val gPcOnline = vigPc.guardarCuadernoSeguro(
                crearDocConTrazos("doc_sync", "prueba sync", 4),
                archivoPc,
                sha256Base = shaBaseV1,
                hayCambiosLocales = true,
            ) as ResultadoGuardadoDrive.GuardadoLimpio
            assertEquals(shaBaseV1, VigilanteDrive.leerParentShaDeXopp(archivoPc))

            val gLapOffline = vigLap.guardarCuadernoSeguro(
                crearDocConTrazos("doc_sync", "prueba sync", 6),
                archivoLap,
                sha256Base = shaBaseV1, // laptop estaba offline, aún tenía v1
                hayCambiosLocales = true,
            ) as ResultadoGuardadoDrive.GuardadoLimpio
            assertEquals(shaBaseV1, VigilanteDrive.leerParentShaDeXopp(archivoLap))

            // 4. Laptop reconecta -> Google Drive pisa archivoPc con la versión de la laptop (6 trazos)
            archivoLap.copyTo(archivoPc, overwrite = true)
            val archivoConf = vigPc.verificarYMaterializarConflictoOffline(archivoPc, gLapOffline.nuevoSha256)
            assertNotNull("PC debe detectar conflicto offline por linaje y resguardar su versión", archivoConf)
            assertTrue(archivoConf!!.isFile)
            assertTrue(archivoConf.name.contains("conflicto PC-Principal"))
            assertEquals("El archivo principal conserva los 6 trazos de la laptop", 6, CodecXopp.leerArchivo(archivoPc).totalTrazos())
            assertEquals("La copia de conflicto preserva intactos los 4 trazos de la PC", 4, CodecXopp.leerArchivo(archivoConf).totalTrazos())
            assertNotEquals(gPcOnline.nuevoSha256, gLapOffline.nuevoSha256)

            // 5. Validar que el .xopp con comentario XML `<!-- apuntes-parent:... -->` abre limpio en Xournal++ 1.3.8
            val xournalExe = File("C:\\Program Files\\Xournal++\\bin\\xournalpp.exe")
            if (xournalExe.isFile) {
                val outPdf = File(tempFolder.root, "linaje_xournalpp.pdf")
                val proc = ProcessBuilder(xournalExe.absolutePath, "-p", outPdf.absolutePath, archivoPc.absolutePath)
                    .redirectErrorStream(true).start()
                assertTrue(proc.waitFor(25, TimeUnit.SECONDS))
                val out = proc.inputStream.bufferedReader().readText()
                assertEquals("Xournal++ 1.3.8 rechazó .xopp con comentario apuntes-parent: $out", 0, proc.exitValue())
                assertTrue(outPdf.isFile && outPdf.length() > 500L)
            }
        }
    }

    private fun crearDocConTrazos(docId: String, titulo: String, cantidadTrazos: Int): Documento {
        val pag = Pagina.crear(TamanoHojaPreset.A4)
        for (i in 0 until cantidadTrazos) {
            pag.capas[0].elementos.add(
                ElementoPagina.Trazo(
                    tool = HerramientaTrazo.PEN,
                    colorArgb = 0xFF1D1F24.toInt(),
                    anchoBase = 1.41f,
                    puntos = floatArrayOf(40f + i * 20f, 80f, 120f + i * 20f, 100f),
                ),
            )
        }
        return Documento(docId = docId, titulo = titulo, paginas = mutableListOf(pag))
    }

    private fun crearDocPdfConTrazos(docId: String, titulo: String, cantidadTrazos: Int): Documento {
        val pag = Pagina(
            width = 595.28f,
            height = 841.89f,
            fondo = FondoPagina.Pdf(domain = "attach", filename = CodecXopp.FILENAME_PDF_ATTACH, pageNo = 1),
        )
        for (i in 0 until cantidadTrazos) {
            pag.capas[0].elementos.add(
                ElementoPagina.Trazo(
                    tool = HerramientaTrazo.PEN,
                    colorArgb = 0xFF007AFF.toInt(),
                    anchoBase = 1.41f,
                    puntos = floatArrayOf(50f + i * 15f, 120f, 150f + i * 15f, 140f),
                ),
            )
        }
        return Documento(
            docId = docId,
            titulo = titulo,
            paginas = mutableListOf(pag),
            pdfAdjunto = CodecXopp.FILENAME_PDF_ATTACH,
        )
    }
}
