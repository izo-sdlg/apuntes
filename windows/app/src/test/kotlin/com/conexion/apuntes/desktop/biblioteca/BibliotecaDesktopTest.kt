package com.conexion.apuntes.desktop.biblioteca

import com.conexion.apuntes.desktop.datos.CriterioOrdenBiblioteca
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
}
