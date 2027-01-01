package com.conexion.apuntes.desktop.biblioteca

import androidx.compose.ui.geometry.Rect
import com.conexion.apuntes.desktop.datos.CriterioOrdenBiblioteca
import com.conexion.apuntes.desktop.entrada.AccionPunteroWin
import com.conexion.apuntes.desktop.entrada.EventoPunteroWin
import com.conexion.apuntes.desktop.entrada.TipoPunteroWin
import com.conexion.apuntes.documento.CodecXopp
import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.EstiloFondoSolido
import com.conexion.apuntes.documento.FondoPagina
import com.conexion.apuntes.documento.HerramientaTrazo
import com.conexion.apuntes.documento.OrientacionPagina
import com.conexion.apuntes.documento.Pagina
import com.conexion.apuntes.documento.TamanoHojaPreset
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class BibliotecaDesktopTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun crearPdfDemo(destino: File, paginas: Int = 2, texto: String = "Arquitectura de Computadores") {
        destino.parentFile?.mkdirs()
        PDDocument().use { doc ->
            repeat(paginas) { idx ->
                val page = PDPage(PDRectangle.A4)
                doc.addPage(page)
                PDPageContentStream(doc, page).use { cs ->
                    cs.beginText()
                    cs.setFont(PDType1Font.HELVETICA_BOLD, 16f)
                    cs.newLineAtOffset(72f, 740f)
                    cs.showText("$texto - Pag ${idx + 1}")
                    cs.endText()
                }
            }
            doc.save(destino)
        }
    }

    private fun crearXoppDemo(destino: File, titulo: String, paginas: Int = 1) {
        destino.parentFile?.mkdirs()
        val pags = MutableList(paginas) {
            Pagina.crear(
                TamanoHojaPreset.A4,
                OrientacionPagina.VERTICAL,
                FondoPagina.Solido(0xFFFAF8F4.toInt(), EstiloFondoSolido.GRAPH),
            ).also { pag ->
                pag.capas[0].elementos.add(
                    ElementoPagina.Trazo(
                        tool = HerramientaTrazo.PEN,
                        colorArgb = 0xFF007AFF.toInt(),
                        anchoBase = 2f,
                        puntos = floatArrayOf(80f, 120f, 200f, 140f, 320f, 110f),
                    ),
                )
            }
        }
        val doc = Documento(
            docId = "doc_${titulo.hashCode()}",
            titulo = titulo,
            materiaCorta = "Cálculo II",
            paginas = pags,
        )
        CodecXopp.escribirArchivo(doc, destino)
    }

    private fun prepararEntornoDrive(): Triple<File, File, File> {
        val dirApp = tmp.newFolder("localappdata_apuntes")
        val driveRaiz = tmp.newFolder("drive_apuntes")
        val dirClases = File(driveRaiz, "Clases").apply { mkdirs() }
        val toml = File(dirApp, "conexion.toml")
        toml.writeText(
            """
            # Comentario de usuario preservado
            [rutas]
            raiz = "${driveRaiz.absolutePath.replace("\\", "/")}"
            apuntes = "Clases"

            [pc]
            archivar = true

            [materias]
            "calc" = "Cálculo II"
            "arqui" = "Arquitectura de Computadores"

            [materias_cortas]
            "Arquitectura de Computadores" = "Arquitectura"
            """.trimIndent() + "\n",
        )
        return Triple(dirApp, dirClases, toml)
    }

    @Test
    fun escaneaXoppYPdfConMiniaturasLocalesBusquedaFts5YOrden() {
        val (dirApp, dirClases, toml) = prepararEntornoDrive()
        crearXoppDemo(File(dirClases, "Cálculo II/2026-10/Integración por partes.xopp"), "Integración por partes", paginas = 3)
        crearPdfDemo(File(dirClases, "Arquitectura de Computadores/2026-09/Pipeline RISC.pdf"), paginas = 5)

        BibliotecaDesktopViewModel(
            directorioDatosApp = dirApp,
            archivoConfig = toml,
            unidadesWindows = emptyList(),
            iniciarVigilanteAlCrear = false,
        ).use { vm ->
            val indexados = vm.vigilanteDrive.escanearEIndexarTodo()
            assertEquals(2, indexados)
            vm.refrescar()

            val estado = vm.ui.value
            assertEquals(2, estado.cuadernos.size)
            assertEquals(2, estado.totalNotas)

            // Verificar etiquetas cortas de [materias_cortas] en sidebar
            val matArqui = estado.materias.firstOrNull { it.nombre == "Arquitectura de Computadores" }
            assertNotNull(matArqui)
            assertEquals("Arquitectura", matArqui!!.cortoVisible)
            assertEquals(1, matArqui.conteo)

            // Verificar que tanto el .xopp como el .pdf independiente tienen miniatura PNG real en .miniaturas local
            for (c in estado.cuadernos) {
                assertTrue("Debe existir miniatura local para ${c.titulo}", c.rutaPreview.isNotBlank())
                val fThumb = File(c.rutaPreview)
                assertTrue("Miniatura PNG debe existir en disco", fThumb.isFile && fThumb.length() > 100L)
                assertTrue(
                    "Miniatura debe vivir fuera de Drive (en dirApp)",
                    fThumb.absolutePath.startsWith(dirApp.absolutePath, ignoreCase = true),
                )
            }

            val cardPdf = estado.cuadernos.first { it.esPdfSolo }
            assertEquals("PDF", cardPdf.formato)
            assertEquals(5, cardPdf.paginas)

            // Búsqueda FTS5 tolerante a acentos y tildes
            vm.actualizarBusqueda("integracion calculo")
            assertEquals(1, vm.ui.value.cuadernos.size)
            assertEquals("Integración por partes", vm.ui.value.cuadernos.first().titulo)

            // Limpiar búsqueda y probar orden por páginas y título A–Z
            vm.actualizarBusqueda("")
            vm.cambiarOrden(CriterioOrdenBiblioteca.PAGINAS)
            assertEquals("Pipeline RISC", vm.ui.value.cuadernos.first().titulo)

            vm.cambiarOrden(CriterioOrdenBiblioteca.TITULO_AZ)
            assertEquals("Integración por partes", vm.ui.value.cuadernos.first().titulo)
        }
    }

    @Test
    fun crearCuadernoImportarPdfRenombrarMoverYEliminar() {
        val (dirApp, _, toml) = prepararEntornoDrive()
        val pdfExterno = File(tmp.root, "Guia_Laboratorio.pdf")
        crearPdfDemo(pdfExterno, paginas = 2, texto = "Guia de Laboratorio")

        BibliotecaDesktopViewModel(
            directorioDatosApp = dirApp,
            archivoConfig = toml,
            unidadesWindows = emptyList(),
            iniciarVigilanteAlCrear = false,
        ).use { vm ->
            // 1. Crear cuaderno nuevo en Cálculo II
            val creado = vm.crearCuaderno(
                tituloRaw = "Series de Taylor",
                materiaRaw = "Cálculo II",
                estilo = EstiloFondoSolido.GRAPH,
            )
            assertNotNull(creado)
            assertTrue(creado!!.isFile)
            assertTrue(creado.absolutePath.contains("Cálculo II"))
            assertEquals(1, vm.ui.value.cuadernos.size)

            // 2. Importar PDF para anotar -> debe crear .xopp + .xopp.bg.pdf etiquetado "PDF anotado"
            val importado = vm.importarPdfEnBiblioteca(pdfExterno, "Arquitectura de Computadores", "Lab 01")
            assertNotNull(importado)
            assertTrue(importado!!.isFile)
            val sidecar = File(importado.parentFile, "${importado.name}.bg.pdf")
            assertTrue("Debe crear sidecar .xopp.bg.pdf", sidecar.isFile && sidecar.length() > 100L)
            assertEquals(2, vm.ui.value.cuadernos.size)

            val tarjetaPdfAnotado = vm.ui.value.cuadernos.first { it.titulo == "Lab 01" }
            assertEquals("PDF anotado", tarjetaPdfAnotado.formato)
            assertFalse(tarjetaPdfAnotado.esPdfSolo)
            assertTrue(tarjetaPdfAnotado.tienePdfFondo)

            // 3. Renombrar PDF anotado -> también renombra su sidecar .bg.pdf
            assertNull(vm.renombrarCuaderno(tarjetaPdfAnotado, "Lab 01 Corregido"))
            val renombrada = vm.ui.value.cuadernos.first { it.titulo == "Lab 01 Corregido" }
            val sidecarRenombrado = File(renombrada.archivo.parentFile, "${renombrada.archivo.name}.bg.pdf")
            assertTrue("Sidecar .bg.pdf debe haberse renombrado", sidecarRenombrado.isFile)
            assertFalse("Sidecar anterior no debe quedar huérfano", sidecar.exists())

            // 4. Mover cuaderno a otra materia
            assertNull(vm.moverCuadernoAMateria(renombrada, "Cálculo II"))
            val movida = vm.ui.value.cuadernos.first { it.titulo == "Lab 01 Corregido" }
            assertEquals("Cálculo II", movida.materia)
            assertTrue(movida.archivo.absolutePath.contains("Cálculo II"))
            assertTrue(File(movida.archivo.parentFile, "${movida.archivo.name}.bg.pdf").isFile)

            // 5. Eliminar cuaderno -> elimina .xopp, sidecar .bg.pdf y registro SQLite
            assertTrue(vm.eliminarCuaderno(movida))
            assertFalse(movida.archivo.exists())
            assertFalse(File(movida.archivo.parentFile, "${movida.archivo.name}.bg.pdf").exists())
            assertEquals(1, vm.ui.value.cuadernos.size)
        }
    }

    @Test
    fun gestionMateriasConGestorMateriasPuroPersisteTomlYEliminaSinPerderApuntes() {
        val (dirApp, _, toml) = prepararEntornoDrive()

        BibliotecaDesktopViewModel(
            directorioDatosApp = dirApp,
            archivoConfig = toml,
            unidadesWindows = emptyList(),
            iniciarVigilanteAlCrear = false,
        ).use { vm ->
            // 1. Crear materia personalizada
            assertNull(vm.crearMateria("Física II", 0xFF309C74.toInt()))
            val matFisica = vm.ui.value.materias.firstOrNull { it.nombre == "Física II" }
            assertNotNull(matFisica)

            // Crear un cuaderno dentro de Física II
            val nota = vm.crearCuaderno("Ondas y Óptica", "Física II")
            assertNotNull(nota)

            // 2. Editar nombre y color con GestorMateriasPuro
            val errEdit = vm.editarMateria(matFisica!!, "Física Moderna", 0xFFE07A38.toInt())
            assertNull(errEdit)
            val matEditada = vm.ui.value.materias.firstOrNull { it.nombre == "Física Moderna" }
            assertNotNull(matEditada)
            assertEquals(1, matEditada!!.conteo)
            assertEquals("Física Moderna", vm.ui.value.cuadernos.first().materia)

            // Verificar persistencia en conexion.toml sin perder comentario original ni [materias_cortas]
            val tomlTexto = toml.readText()
            assertTrue(tomlTexto.contains("# Comentario de usuario preservado"))
            assertTrue(tomlTexto.contains("Física Moderna"))
            assertTrue(tomlTexto.contains("#E07A38"))
            assertTrue(tomlTexto.contains("\"Arquitectura de Computadores\" = \"Arquitectura\""))

            // 3. Eliminar materia de forma segura -> la nota NO se borra, pasa a "Sin clasificar"
            assertTrue(vm.eliminarMateria(matEditada))
            assertNull(vm.ui.value.materias.firstOrNull { it.nombre == "Física Moderna" })
            assertEquals("El apunte nunca debe borrarse al eliminar una materia", 1, vm.ui.value.cuadernos.size)
            assertEquals("Sin clasificar", vm.ui.value.cuadernos.first().materia)
            assertTrue(vm.ui.value.cuadernos.first().archivo.isFile)
        }
    }

    @Test
    fun reconciliacionDriveDetectaSubcarpetaRemotaYEliminaDuplicadoPdfCuandoApareceXopp() {
        val (dirApp, dirClases, toml) = prepararEntornoDrive()
        val pdfOriginal = File(dirClases, "Cálculo II/2026-09/2026-09-14_calculo 2.pdf")
        crearPdfDemo(pdfOriginal, paginas = 2, texto = "Calculo 2")

        val eventosRemotos = ArrayList<File>()
        BibliotecaDesktopViewModel(
            directorioDatosApp = dirApp,
            archivoConfig = toml,
            unidadesWindows = emptyList(),
            iniciarVigilanteAlCrear = false,
            onArchivoRemotoActualizado = { archivo, _ -> eventosRemotos.add(archivo) },
        ).use { vm ->
            // 1. Escaneo inicial: solo existe el PDF original (1 tarjeta en Cálculo II)
            vm.vigilanteDrive.escanearEIndexarTodo()
            vm.refrescar()
            assertEquals(1, vm.ui.value.cuadernos.size)
            assertEquals("PDF", vm.ui.value.cuadernos.first().formato)
            assertEquals("calculo 2", vm.ui.value.cuadernos.first().titulo)

            // 2. Simular que la IdeaPad 5 sincroniza en Drive:
            //    (a) un `.xopp` hermano para el PDF existente (debe reemplazar la tarjeta PDF sin duplicar)
            //    (b) una nota nueva en subcarpeta nueva `2026-12/nota_laptop.xopp` (sin WatchService)
            val xoppHermano = File(dirClases, "Cálculo II/2026-09/2026-09-14_calculo 2.xopp")
            crearXoppDemo(xoppHermano, "calculo 2", paginas = 2)
            val notaRemota = File(dirClases, "Cálculo II/2026-12/nota_laptop.xopp")
            crearXoppDemo(notaRemota, "Nota desde IdeaPad 5", paginas = 1)

            val cambios = vm.vigilanteDrive.reconciliarCambiosEnDisco()
            assertEquals(2, cambios)
            assertTrue("Debe emitir evento remoto para la nota de laptop", eventosRemotos.any { it.name == "nota_laptop.xopp" })

            // Biblioteca debe mostrar exactamente 2 tarjetas (NO 3: el PDF hermano se reemplaza limpiamente por su .xopp)
            val tarjetas = vm.ui.value.cuadernos
            assertEquals(2, tarjetas.size)
            assertTrue(tarjetas.any { it.titulo == "Nota desde IdeaPad 5" })
            assertTrue(tarjetas.any { it.archivo.name == "2026-09-14_calculo 2.xopp" })
            assertFalse("No debe quedar tarjeta duplicada .pdf cuando ya existe su .xopp hermano", tarjetas.any { it.esPdfSolo })
        }
    }

    private fun evTouch(id: Int, accion: AccionPunteroWin, x: Float, y: Float, tMs: Long): EventoPunteroWin =
        EventoPunteroWin(
            pointerId = id,
            tipo = TipoPunteroWin.TOUCH,
            accion = accion,
            xPx = x,
            yPx = y,
            presion = 0f,
            tiltX = 0f,
            tiltY = 0f,
            botonBarril = false,
            botonSecundario = false,
            borradorInvertido = false,
            enContacto = accion == AccionPunteroWin.DOWN || accion == AccionPunteroWin.MOVE,
            tienePresion = false,
            tieneTilt = false,
            esSubpixelHimetric = false,
            contactoAnchoPx = 0f,
            contactoAltoPx = 0f,
            penFlagsCrudo = 0,
            penMaskCrudo = 0,
            pointerFlagsCrudo = 0,
            tiempoMs = tMs,
            esHistorico = false,
        )

    @Test
    fun controladorScrollTactilBibliotecaDesplazaGridSuprimeClicsYNoSeTrabaAlCambiarPantalla() {
        var relojMs = 1_000L
        val ctrl = ControladorScrollTactilBiblioteca(densidadInicial = 1.25f, relojWallMs = { relojMs })
        ctrl.actualizarZonaSidebar(Rect(0f, 120f, 320f, 900f))
        ctrl.actualizarZonaGrid(Rect(330f, 180f, 1550f, 980f))
        ctrl.actualizarZonaChipsHorizontal(Rect(0f, 60f, 800f, 115f))
        ctrl.actualizarZonaExcluida("scrollbar_grid", Rect(1555f, 180f, 1590f, 900f))
        ctrl.actualizarZonaExcluida("fab_mas", Rect(1480f, 890f, 1560f, 970f))

        var acumGrid = 0f
        var acumSidebar = 0f
        var acumChips = 0f
        ctrl.onDesplazarGridVertical = { d -> acumGrid += d; d }
        ctrl.onDesplazarSidebarVertical = { d -> acumSidebar += d; d }
        ctrl.onDesplazarChipsHorizontal = { d -> acumChips += d; d }

        // 1. Toque corto (< 8dp = 10px) NO desplaza y NO suprime clics (abrir tarjeta con 1 toque)
        ctrl.procesarLoteYAvanzarFrame(
            listOf(
                evTouch(1, AccionPunteroWin.DOWN, 600f, 500f, 100L),
                evTouch(1, AccionPunteroWin.MOVE, 602f, 495f, 120L),
                evTouch(1, AccionPunteroWin.UP, 602f, 495f, 140L),
            ),
            dtSeg = 0.016f,
        )
        assertEquals(0f, acumGrid, 0.01f)
        assertFalse(ctrl.debeSuprimirClic())

        // 2. Arrastre vertical de 1 dedo sobre tarjetas desplaza el grid, mantiene supresión tras pausa larga y no lanza inercia involuntaria al pausar
        relojMs = 2_000L
        ctrl.procesarLoteYAvanzarFrame(
            listOf(
                evTouch(2, AccionPunteroWin.DOWN, 600f, 600f, 200L),
                evTouch(2, AccionPunteroWin.MOVE, 600f, 560f, 220L),
                evTouch(2, AccionPunteroWin.MOVE, 600f, 500f, 240L),
            ),
            dtSeg = 0.016f,
        )
        assertEquals(100f, acumGrid, 0.5f)
        assertTrue(ctrl.estaArrastrandoNativo())
        assertTrue(ctrl.debeSuprimirClic())

        // Incluso si el usuario pausa 800 ms antes de levantar el dedo, el clic sigue suprimido al soltar
        relojMs = 2_800L
        assertTrue(ctrl.debeSuprimirClic())
        ctrl.procesarLoteYAvanzarFrame(listOf(evTouch(2, AccionPunteroWin.UP, 600f, 500f, 1_000L)), dtSeg = 0.016f)
        assertFalse(ctrl.estaArrastrandoNativo())
        assertTrue("Debe suprimir el clic AWT inmediatamente tras soltar el arrastre", ctrl.debeSuprimirClic())

        // Pasada la ventana de supresión (420 ms), los clics normales vuelven a funcionar
        relojMs = 3_300L
        assertFalse(ctrl.debeSuprimirClic())

        // 2b. Deslizamiento rápido (flick) lanza inercia suave en el siguiente frame
        relojMs = 3_400L
        val antesFlick = acumGrid
        ctrl.procesarLoteYAvanzarFrame(
            listOf(
                evTouch(20, AccionPunteroWin.DOWN, 600f, 600f, 1_100L),
                evTouch(20, AccionPunteroWin.MOVE, 600f, 540f, 1_116L),
                evTouch(20, AccionPunteroWin.MOVE, 600f, 480f, 1_132L),
                evTouch(20, AccionPunteroWin.UP, 600f, 480f, 1_140L),
            ),
            dtSeg = 0.016f,
        )
        assertEquals(120f, acumGrid - antesFlick, 0.5f)
        val antesInercia = acumGrid
        relojMs = 3_416L
        ctrl.procesarLoteYAvanzarFrame(emptyList(), dtSeg = 0.016f)
        assertTrue("Debe aplicar inercia suave tras un deslizamiento rápido", acumGrid > antesInercia)

        // 3. Zona excluida (scrollbar / FAB +) NO debe disparar scroll de tarjetas
        val gridAntesExcluida = acumGrid
        relojMs = 4_000L
        ctrl.procesarLoteYAvanzarFrame(
            listOf(
                evTouch(3, AccionPunteroWin.DOWN, 1570f, 400f, 400L),
                evTouch(3, AccionPunteroWin.MOVE, 1570f, 300f, 420L),
                evTouch(3, AccionPunteroWin.UP, 1570f, 300f, 440L),
            ),
            dtSeg = 0.016f,
        )
        assertEquals(gridAntesExcluida, acumGrid, 0.01f)

        // 4. Cambiar de pantalla (resetear) tras un DOWN sin UP nunca deja el pointerId trabado
        relojMs = 5_000L
        ctrl.procesarLoteYAvanzarFrame(listOf(evTouch(4, AccionPunteroWin.DOWN, 600f, 500f, 500L)), dtSeg = 0.016f)
        ctrl.resetear() // Simula salida a Editor y regreso a Biblioteca sin haber recibido UP de pointerId=4
        val gridTrasReset = acumGrid
        relojMs = 5_100L
        ctrl.procesarLoteYAvanzarFrame(
            listOf(
                evTouch(5, AccionPunteroWin.DOWN, 600f, 500f, 600L),
                evTouch(5, AccionPunteroWin.MOVE, 600f, 420f, 620L),
                evTouch(5, AccionPunteroWin.UP, 600f, 420f, 640L),
            ),
            dtSeg = 0.016f,
        )
        assertTrue("El nuevo dedo debe desplazar normalmente tras resetear", acumGrid - gridTrasReset >= 75f)

        // 5. Sidebar vertical y chips horizontales en sus zonas exactas
        relojMs = 6_000L
        ctrl.procesarLoteYAvanzarFrame(
            listOf(
                evTouch(6, AccionPunteroWin.DOWN, 120f, 400f, 700L),
                evTouch(6, AccionPunteroWin.MOVE, 120f, 340f, 720L),
                evTouch(6, AccionPunteroWin.UP, 120f, 340f, 740L),
            ),
            dtSeg = 0.016f,
        )
        assertEquals(60f, acumSidebar, 0.5f)

        relojMs = 7_000L
        ctrl.procesarLoteYAvanzarFrame(
            listOf(
                evTouch(7, AccionPunteroWin.DOWN, 300f, 90f, 800L),
                evTouch(7, AccionPunteroWin.MOVE, 230f, 90f, 820L),
                evTouch(7, AccionPunteroWin.UP, 230f, 90f, 840L),
            ),
            dtSeg = 0.016f,
        )
        assertEquals(70f, acumChips, 0.5f)

        // 6. Exclusión mutua: si Compose ya inició el arrastre, PT_TOUCH no duplica el delta
        relojMs = 8_000L
        val gridAntesMutua = acumGrid
        ctrl.procesarLoteYAvanzarFrame(listOf(evTouch(8, AccionPunteroWin.DOWN, 600f, 500f, 900L)), dtSeg = 0.016f)
        ctrl.marcarInicioArrastreCompose()
        ctrl.procesarLoteYAvanzarFrame(listOf(evTouch(8, AccionPunteroWin.MOVE, 600f, 420f, 920L)), dtSeg = 0.016f)
        assertEquals("No debe haber doble scroll cuando Compose ya posee el arrastre", gridAntesMutua, acumGrid, 0.01f)
        assertTrue(ctrl.debeSuprimirClic())
        ctrl.marcarFinArrastreCompose()
        ctrl.procesarLoteYAvanzarFrame(listOf(evTouch(8, AccionPunteroWin.UP, 600f, 420f, 940L)), dtSeg = 0.016f)
    }

    @Test
    fun sincronizacionMateriasYEliminacionEnBloquePropagaEntreEquiposSinDuplicados() {
        val driveRaiz = tmp.newFolder("drive_sync_f3a8")
        val clases = File(driveRaiz, "Clases").apply { mkdirs() }
        // Simular carpetas alias duplicadas en Google Drive (`Arqui` + `Arquitectura de Computadores`)
        File(clases, "Arqui").mkdirs()
        File(clases, "Arquitectura de Computadores").mkdirs()
        File(clases, "Cálculo II").mkdirs()

        val appPc = tmp.newFolder("app_pc")
        val tomlPc = File(appPc, "conexion.toml").apply {
            writeText(
                """
                [rutas]
                raiz = "${driveRaiz.absolutePath.replace("\\", "\\\\")}"
                [pc]
                archivar = true
                """.trimIndent(),
            )
        }
        val appLaptop = tmp.newFolder("app_laptop")
        val tomlLaptop = File(appLaptop, "conexion.toml").apply {
            writeText(
                """
                [rutas]
                raiz = "${driveRaiz.absolutePath.replace("\\", "\\\\")}"
                [pc]
                archivar = true
                """.trimIndent(),
            )
        }

        val eliminadosCallback = ArrayList<File>()
        val vmPc = BibliotecaDesktopViewModel(
            directorioDatosApp = appPc,
            archivoConfig = tomlPc,
            unidadesWindows = emptyList(),
            iniciarVigilanteAlCrear = false,
            iniciarServiciosRedAlCrear = false,
            onArchivosEliminados = { archivos, _ -> eliminadosCallback.addAll(archivos) },
        )
        try {
            // 1. Arqui + Arquitectura de Computadores NO deben duplicarse en sidebar
            val matsArqui = vmPc.ui.value.materias.filter { it.cortoVisible.equals("Arquitectura", ignoreCase = true) }
            assertEquals("Arquitectura no puede aparecer duplicada en sidebar", 1, matsArqui.size)

            // 2. Crear dos apuntes y eliminarlos en bloque: debe escribir eliminados.json y notificar cierre de pestaña
            val f1 = vmPc.crearCuaderno("Nota 1", "Cálculo II")
            val f2 = vmPc.crearCuaderno("Nota 2", "Cálculo II")
            assertNotNull(f1)
            assertNotNull(f2)
            val aBorrar = vmPc.ui.value.cuadernos.filter { it.titulo == "Nota 1" || it.titulo == "Nota 2" }
            assertEquals(2, aBorrar.size)
            assertEquals(2, vmPc.eliminarCuadernos(aBorrar))
            assertEquals(0, vmPc.ui.value.cuadernos.size)
            assertEquals(2, eliminadosCallback.size)
            assertTrue("Debe publicar Apuntes/eliminados.json", File(driveRaiz, "eliminados.json").isFile)

            // 3. Eliminar la materia Arquitectura en PC -> publica materias.json ocultando ambos alias
            val matArqui = matsArqui.first()
            assertTrue(vmPc.eliminarMateria(matArqui))
            assertTrue("Debe publicar Apuntes/materias.json", File(driveRaiz, "materias.json").isFile)
        } finally {
            vmPc.close()
        }

        // 4. La Laptop arranca con su propio conexion.toml vacío y hereda automáticamente materias.json + cambia rol a false
        val vmLaptop = BibliotecaDesktopViewModel(
            directorioDatosApp = appLaptop,
            archivoConfig = tomlLaptop,
            unidadesWindows = emptyList(),
            iniciarVigilanteAlCrear = false,
            iniciarServiciosRedAlCrear = false,
        )
        try {
            assertFalse(
                "Laptop NO debe resucitar Arquitectura eliminada en PC",
                vmLaptop.ui.value.materias.any { it.cortoVisible.equals("Arquitectura", ignoreCase = true) },
            )
            vmLaptop.cambiarRolArchivar(false)
            assertFalse(vmLaptop.ui.value.archivar)
            assertTrue(tomlLaptop.readText().contains("archivar = false"))
        } finally {
            vmLaptop.close()
        }
    }

    @Test
    fun limpiaCarpetasVaciasDeMateriasOcultasYDetectaActualizacionEnDrive() {
        val driveRaiz = tmp.newFolder("drive_upd")
        val dirClases = File(driveRaiz, "Clases").apply { mkdirs() }
        val dirOcultaVacia = File(dirClases, "Estructuras Discretas").apply { mkdirs() }
        val dirColisionVaciaConMes = File(dirClases, "Calc (1)/2027-01").apply { mkdirs() }
        val dirOcultaConNota = File(dirClases, "Cálculo II").apply { mkdirs() }
        crearXoppDemo(File(dirOcultaConNota, "2026-12/nota_protegida.xopp"), "Protegida")

        // Publicar manifiesto de materias ocultas + manifiesto de actualización más nueva en Drive
        File(driveRaiz, "materias.json").writeText(
            com.conexion.apuntes.datos.ManifiestoSincronizacionDrive.codificarMateriasJson(
                com.conexion.apuntes.datos.ManifiestoMateriasDrive(
                    actualizadoUtc = System.currentTimeMillis(),
                    materias = emptyList(),
                    ocultas = setOf("estructuras discretas", "calculo ii"),
                ),
            ),
            Charsets.UTF_8,
        )
        val dirAppDrive = File(driveRaiz, "app").apply { mkdirs() }
        val dummyMsi = File(dirAppDrive, "Apuntes-9.9.9.msi").apply { writeBytes(ByteArray(128) { 1 }) }
        File(dirAppDrive, "actualizaciones.json").writeText(
            com.conexion.apuntes.datos.ManifiestoActualizaciones.codificarJson(
                com.conexion.apuntes.datos.ManifiestoActualizaciones(
                    windows = com.conexion.apuntes.datos.PaqueteActualizacion(
                        versionCode = 99,
                        versionName = "9.9.9",
                        archivo = dummyMsi.name,
                        sha256 = "a".repeat(64),
                        bytes = dummyMsi.length(),
                        notas = "Mejoras de prueba",
                    ),
                ),
            ),
            Charsets.UTF_8,
        )

        val appPc = tmp.newFolder("app_pc_upd")
        val tomlPc = File(appPc, "conexion.toml").apply {
            writeText(
                """
                [rutas]
                raiz = "${driveRaiz.absolutePath.replace("\\", "\\\\")}"
                [pc]
                archivar = true
                """.trimIndent(),
            )
        }

        BibliotecaDesktopViewModel(
            directorioDatosApp = appPc,
            archivoConfig = tomlPc,
            unidadesWindows = emptyList(),
            iniciarVigilanteAlCrear = false,
            iniciarServiciosRedAlCrear = false,
        ).use { vm ->
            assertFalse("Carpeta vacía de materia oculta debe eliminarse en PC archivador", dirOcultaVacia.exists())
            assertFalse("Carpeta vacía de colisión Drive Calc (1) debe eliminarse", dirColisionVaciaConMes.parentFile.exists())
            assertTrue("Carpeta con archivos nunca debe borrarse", dirOcultaConNota.exists())

            vm.vigilanteDrive.escanearEIndexarTodo()
            vm.refrescar()
            assertFalse("Calc (1) jamás debe aparecer en sidebar", vm.ui.value.materias.any { it.nombre.contains("Calc", ignoreCase = true) })
            assertEquals("Tarjeta de materia oculta debe mostrarse como Sin clasificar", "Sin clasificar", vm.ui.value.cuadernos.first().materiaCortaVisible)

            val disp = vm.ui.value.actualizacion.disponible
            assertNotNull("Debe detectar actualización disponible en Apuntes/app/actualizaciones.json", disp)
            assertEquals("9.9.9", disp?.versionName)
        }
    }
}
