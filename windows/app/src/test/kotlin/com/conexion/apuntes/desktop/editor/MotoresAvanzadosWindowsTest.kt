package com.conexion.apuntes.desktop.editor

import com.conexion.apuntes.desktop.datos.PreferenciasDesktop
import com.conexion.apuntes.desktop.documento.ExportadorPdfDesktop
import com.conexion.apuntes.desktop.documento.RenderizadorPdfDesktop
import com.conexion.apuntes.desktop.lienzo.CacheTeselasSkia
import com.conexion.apuntes.desktop.lienzo.ClaveTeselaSkia
import com.conexion.apuntes.desktop.lienzo.MotorTrazoSkia
import com.conexion.apuntes.documento.CodecXopp
import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.FondoPagina
import com.conexion.apuntes.documento.Pagina
import com.conexion.apuntes.motor.AccionOrdenZ
import com.conexion.apuntes.motor.IndiceEspacialDocumento
import com.conexion.apuntes.motor.ModoForma
import com.conexion.apuntes.motor.ModoSeleccion
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.text.PDFTextStripper
import org.jetbrains.skia.Bitmap
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.Color
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Suite de verificación integral de `W6.1` (Paridad Xournal++ 1.3.8 en Windows):
 * Formas + snapping + Spline + Auto-formas, Lazo/Selección + mover/escalar/rotar/recolorear/copiar/pegar/Z/capas,
 * Espacio vertical + desborde, Capas completas, Cuadros de texto `<text>`, Puntero láser,
 * Recoloración Modo Noche en PDFs y apertura real en Xournal++ 1.3.8.
 */
class MotoresAvanzadosWindowsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @After
    fun limpiarPdf() {
        RenderizadorPdfDesktop.liberarTodo()
    }

    @Test
    fun formasGeometricasSplineAutoFormasYTextoFuncionanConUndoRedo() {
        val dirApp = tempFolder.newFolder("w61_formas_texto")
        val vm = EditorDesktopViewModel(directorioDatosApp = dirApp)
        try {
            vm.actualizarViewport(1280f, 820f, 1.0f)
            vm.encajarAnchoActual()
            val p = vm.pestanaActiva
            val marco = p.layout.marcos[0]

            fun ptAPx(xPt: Float, yPt: Float) = p.camara.docPtAPantalla(marco.leftPt + xPt, marco.topPt + yPt)

            // 1. Rectángulo con relleno
            vm.seleccionarModoForma(ModoForma.RECTANGULO)
            vm.alternarRellenoForma()
            val (r0x, r0y) = ptAPx(60f, 60f)
            val (r1x, r1y) = ptAPx(180f, 140f)
            assertTrue(vm.alIniciarTrazo(r0x, r0y, 0.5f, borradorRapido = false))
            vm.alMoverTrazo(r1x, r1y, 0.5f)
            assertNotNull("Debe existir vista previa viva de la forma", vm.vistaPreviaForma)
            vm.alFinalizarTrazo()
            assertNull(vm.vistaPreviaForma)
            assertEquals(1, p.documento.totalTrazos())
            assertEquals(64, (p.documento.paginas[0].capas[0].elementos.last() as ElementoPagina.Trazo).rellenoAlpha)

            // 2. Ejes X/Y (4 trazos rectos independientes en 1 paso atómico Undo)
            vm.seleccionarModoForma(ModoForma.EJES_XY)
            val (e0x, e0y) = ptAPx(220f, 60f)
            val (e1x, e1y) = ptAPx(380f, 180f)
            assertTrue(vm.alIniciarTrazo(e0x, e0y, 0.5f, false))
            vm.alMoverTrazo(e1x, e1y, 0.5f)
            vm.alFinalizarTrazo()
            assertEquals(5, p.documento.totalTrazos())
            vm.alDeshacer()
            assertEquals("1 solo Undo debe revertir todos los trazos de Ejes X/Y", 1, p.documento.totalTrazos())
            vm.alRehacer()
            assertEquals(5, p.documento.totalTrazos())

            // 3. Spline multinodo (3 toques completos -> Enter/confirmar)
            vm.seleccionarModoForma(ModoForma.SPLINE)
            val n1 = ptAPx(60f, 240f)
            val n2 = ptAPx(150f, 190f)
            val n3 = ptAPx(260f, 250f)
            assertTrue(vm.alIniciarTrazo(n1.first, n1.second, 0.5f, false)); vm.alFinalizarTrazo()
            assertTrue(vm.alIniciarTrazo(n2.first, n2.second, 0.5f, false)); vm.alFinalizarTrazo()
            assertTrue(vm.alIniciarTrazo(n3.first, n3.second, 0.5f, false)); vm.alFinalizarTrazo()
            assertEquals(3, vm.ui.value.nodosSplinePendientes)
            vm.confirmarSplineActivo()
            assertEquals(0, vm.ui.value.nodosSplinePendientes)
            assertEquals(6, p.documento.totalTrazos())

            // 4. Auto-formas: círculo a mano alzada convertido en elipse perfecta
            vm.seleccionarModoForma(ModoForma.AUTO_FORMAS)
            val nPts = 28
            for (i in 0..nPts) {
                val a = (2.0 * PI * i) / nPts
                val (sx, sy) = ptAPx(420f + cos(a).toFloat() * 45f, 260f + sin(a).toFloat() * 45f)
                if (i == 0) assertTrue(vm.alIniciarTrazo(sx, sy, 0.5f, false)) else vm.alMoverTrazo(sx, sy, 0.5f)
            }
            vm.alFinalizarTrazo()
            assertEquals(7, p.documento.totalTrazos())
            val elipseReconocida = p.documento.paginas[0].capas[0].elementos.last() as ElementoPagina.Trazo
            assertEquals("Auto-formas debe sustituir por elipse limpia de 49 puntos", 49, elipseReconocida.numPuntos)

            // 5. Cuadro de texto <text>: crear, re-editar en sitio y Undo
            vm.seleccionarHerramienta(HerramientaEditorDesktop.TEXTO)
            val (tx, ty) = ptAPx(80f, 340f)
            assertTrue(vm.alIniciarTrazo(tx, ty, 0.5f, false))
            vm.alFinalizarTrazo()
            assertNotNull("Herramienta Texto debe abrir editor inline", vm.ui.value.edicionTexto)
            vm.actualizarEdicionTexto(nuevoTexto = "Teorema fundamental", nuevoTamanoPt = 18f, nuevoColorArgb = 0xFF007AFF.toInt())
            vm.confirmarEdicionTexto()
            assertNull(vm.ui.value.edicionTexto)
            assertEquals("Al confirmar Texto se deselecciona la herramienta", HerramientaEditorDesktop.NINGUNA, vm.ui.value.herramienta)
            val txtCreado = p.documento.paginas[0].capas[0].elementos.filterIsInstance<ElementoPagina.Texto>().single()
            assertEquals("Teorema fundamental", txtCreado.contenido)
            assertEquals(18f, txtCreado.size, 0.1f)

            // Reactivar Texto y tocar sobre el texto existente lo abre para editar en sitio
            vm.seleccionarHerramienta(HerramientaEditorDesktop.TEXTO)
            assertTrue(vm.alIniciarTrazo(tx + 12f, ty + 8f, 0.5f, false))
            vm.alFinalizarTrazo()
            assertEquals(txtCreado.id, vm.ui.value.edicionTexto?.elementoOriginalId)
            vm.actualizarEdicionTexto(nuevoTexto = "Teorema de Stokes")
            vm.confirmarEdicionTexto()
            assertEquals("Teorema de Stokes", p.documento.paginas[0].capas[0].elementos.filterIsInstance<ElementoPagina.Texto>().single().contenido)
            vm.alDeshacer()
            assertEquals("Teorema fundamental", p.documento.paginas[0].capas[0].elementos.filterIsInstance<ElementoPagina.Texto>().single().contenido)
        } finally {
            vm.guardarEstadoAlCerrar()
        }
    }

    @Test
    fun w6A1PoligonosRectosSinAbombamientoPuntaQuietaEnManoSplineTextoYDeseleccionHerramientas() {
        val dirApp = tempFolder.newFolder("w6a1_regresion")
        val reloj = longArrayOf(5000L)
        val vm = EditorDesktopViewModel(directorioDatosApp = dirApp, relojMonotonicoMs = { reloj[0] })
        try {
            vm.actualizarViewport(1280f, 820f, 1.0f)
            vm.encajarAnchoActual()
            val p = vm.pestanaActiva
            val marco = p.layout.marcos[0]
            fun ptAPx(xPt: Float, yPt: Float) = p.camara.docPtAPantalla(marco.leftPt + xPt, marco.topPt + yPt)

            // 1. MotorTrazoSkia NO debe abombar rectángulos ni triángulos con Catmull-Rom
            val trazoRect = com.conexion.apuntes.motor.MotorFormas.generarTrazosForma(
                ModoForma.RECTANGULO, 40f, 40f, 180f, 140f,
            ).single()
            val muestrasRect = MotorTrazoSkia.muestrearCatmullRom(trazoRect, subdivisionesPorSegmento = 6, pasoObjetivoPt = 0.5f)
            assertEquals("Rectángulo debe conservar exactamente sus 5 vértices rectos", 5, muestrasRect.cantidad)

            val trazoTri = ElementoPagina.Trazo(
                tool = com.conexion.apuntes.documento.HerramientaTrazo.PEN,
                colorArgb = 0xFF1D1F24.toInt(),
                anchoBase = 1.41f,
                puntos = floatArrayOf(100f, 40f, 180f, 160f, 20f, 160f, 100f, 40f),
            )
            val muestrasTri = MotorTrazoSkia.muestrearCatmullRom(trazoTri, subdivisionesPorSegmento = 6, pasoObjetivoPt = 0.5f)
            assertEquals("Triángulo debe conservar exactamente sus 4 vértices rectos", 4, muestrasTri.cantidad)

            // 2. Punta quieta funciona en Mano, Spline y Texto con barra desfijada
            assertFalse(vm.ui.value.barraFijada)
            val punto = ptAPx(200f, 220f)

            // 2a. En herramienta MANO
            vm.seleccionarHerramienta(HerramientaEditorDesktop.MANO)
            assertTrue(vm.gestorEntrada.iniciarMouseCompose(punto.first, punto.second, reloj[0]))
            assertFalse("Al tocar papel se oculta la barra flotante", vm.ui.value.barraVisible)
            reloj[0] += 520L
            vm.gestorEntrada.avanzarFrame(reloj[0], 0.016f)
            assertTrue("Punta quieta en Mano debe invocar la barra flotante", vm.ui.value.barraVisible)
            vm.gestorEntrada.finalizarMouseCompose()

            // 2b. En herramienta SPLINE (mantener presionado invoca barra SIN añadir nodo basura)
            vm.seleccionarModoForma(ModoForma.SPLINE)
            reloj[0] += 100L
            assertTrue(vm.gestorEntrada.iniciarMouseCompose(punto.first, punto.second, reloj[0]))
            reloj[0] += 520L
            vm.gestorEntrada.avanzarFrame(reloj[0], 0.016f)
            assertTrue("Punta quieta en Spline debe invocar la barra flotante", vm.ui.value.barraVisible)
            vm.gestorEntrada.finalizarMouseCompose()
            assertEquals("Punta quieta en Spline NO debe dejar nodos basura", 0, vm.ui.value.nodosSplinePendientes)

            // 2c. En herramienta TEXTO (mantener presionado invoca barra SIN abrir cuadro de texto)
            vm.seleccionarHerramienta(HerramientaEditorDesktop.TEXTO)
            reloj[0] += 100L
            assertTrue(vm.gestorEntrada.iniciarMouseCompose(punto.first, punto.second, reloj[0]))
            reloj[0] += 520L
            vm.gestorEntrada.avanzarFrame(reloj[0], 0.016f)
            assertTrue("Punta quieta en Texto debe invocar la barra flotante", vm.ui.value.barraVisible)
            vm.gestorEntrada.finalizarMouseCompose()
            assertNull("Punta quieta en Texto NO debe abrir cuadro inline", vm.ui.value.edicionTexto)

            // 3. Cancelar cuadro de texto deselecciona la herramienta Texto
            vm.abrirEditorTextoEnCentro()
            assertNotNull(vm.ui.value.edicionTexto)
            vm.cancelarEdicionTexto()
            assertNull(vm.ui.value.edicionTexto)
            assertEquals(HerramientaEditorDesktop.NINGUNA, vm.ui.value.herramienta)

            // 4. Clic sobre herramienta ya seleccionada la deselecciona
            vm.seleccionarHerramienta(HerramientaEditorDesktop.MANO)
            assertEquals(HerramientaEditorDesktop.MANO, vm.ui.value.herramienta)
            vm.seleccionarHerramienta(HerramientaEditorDesktop.MANO)
            assertEquals(HerramientaEditorDesktop.NINGUNA, vm.ui.value.herramienta)

            vm.seleccionarHerramienta(HerramientaEditorDesktop.ESPACIO_VERTICAL)
            assertEquals(HerramientaEditorDesktop.ESPACIO_VERTICAL, vm.ui.value.herramienta)
            vm.seleccionarHerramienta(HerramientaEditorDesktop.ESPACIO_VERTICAL)
            assertEquals(HerramientaEditorDesktop.NINGUNA, vm.ui.value.herramienta)

            // Herramienta con popover (Bolígrafo): 1.º clic activa -> 2.º clic abre popover -> 3.º clic deselecciona
            vm.seleccionarHerramienta(HerramientaEditorDesktop.BOLIGRAFO)
            assertEquals(HerramientaEditorDesktop.BOLIGRAFO, vm.ui.value.herramienta)
            vm.seleccionarHerramienta(HerramientaEditorDesktop.BOLIGRAFO)
            assertEquals(PopoverEditorDesktop.BOLIGRAFO, vm.ui.value.popoverAbierto)
            vm.seleccionarHerramienta(HerramientaEditorDesktop.BOLIGRAFO)
            assertEquals(HerramientaEditorDesktop.NINGUNA, vm.ui.value.herramienta)
            assertEquals(PopoverEditorDesktop.NINGUNO, vm.ui.value.popoverAbierto)

            // Formas abre su popover al entrar -> 2.º clic con popover abierto deselecciona
            vm.seleccionarHerramienta(HerramientaEditorDesktop.FORMAS)
            assertEquals(PopoverEditorDesktop.FORMAS, vm.ui.value.popoverAbierto)
            vm.seleccionarHerramienta(HerramientaEditorDesktop.FORMAS)
            assertEquals(HerramientaEditorDesktop.NINGUNA, vm.ui.value.herramienta)

            // 5. W6.A2: Copiar y pegar (Ctrl+V) centra el elemento pegado en la posición actual del puntero
            vm.seleccionarModoForma(ModoForma.RECTANGULO)
            val r0 = ptAPx(60f, 60f); val r1 = ptAPx(140f, 120f) // centro original (100, 90)
            assertTrue(vm.alIniciarTrazo(r0.first, r0.second, 0.5f, false))
            vm.alMoverTrazo(r1.first, r1.second, 0.5f)
            vm.alFinalizarTrazo()
            vm.seleccionarModoSeleccion(ModoSeleccion.OBJETO)
            val selPt = ptAPx(60f, 90f)
            assertTrue(vm.alIniciarTrazo(selPt.first, selPt.second, 0.5f, false))
            vm.alFinalizarTrazo()
            assertNotNull(vm.seleccionActiva)
            assertTrue(vm.copiarSeleccionActiva())

            // Mover puntero a (350, 420) pt en la hoja y pegar -> debe centrarse exactamente ahí
            val destinoPx = ptAPx(350f, 420f)
            vm.alActualizarHover(visible = true, xPx = destinoPx.first, yPx = destinoPx.second, borradorRapido = false)
            assertTrue(vm.pegarPortapapelesVectorial(enPuntero = true))
            val pegado = p.documento.paginas[0].capas[0].elementos.last() as ElementoPagina.Trazo
            val cajaPeg = pegado.boundingBox()
            assertEquals("El centro X pegado debe coincidir con el puntero", 350f, (cajaPeg.left + cajaPeg.right) * 0.5f, 3f)
            assertEquals("El centro Y pegado debe coincidir con el puntero", 420f, (cajaPeg.top + cajaPeg.bottom) * 0.5f, 3f)
        } finally {
            vm.guardarEstadoAlCerrar()
        }
    }

    @Test
    fun seleccionLazoTransformacionesCapasEspacioVerticalYLaserFuncionanEnEditorWindows() {
        val dirApp = tempFolder.newFolder("w61_sel_capas_vspace")
        val reloj = longArrayOf(1000L)
        val vm = EditorDesktopViewModel(directorioDatosApp = dirApp, relojMonotonicoMs = { reloj[0] })
        try {
            vm.actualizarViewport(1280f, 820f, 1.0f)
            vm.encajarAnchoActual()
            val p = vm.pestanaActiva
            val marco = p.layout.marcos[0]
            fun ptAPx(xPt: Float, yPt: Float) = p.camara.docPtAPantalla(marco.leftPt + xPt, marco.topPt + yPt)

            // Crear 2 trazos en capa 0 y añadir capa 1
            vm.seleccionarModoForma(ModoForma.RECTA)
            var a = ptAPx(80f, 100f); var b = ptAPx(160f, 100f)
            vm.alIniciarTrazo(a.first, a.second, 0.5f, false); vm.alMoverTrazo(b.first, b.second, 0.5f); vm.alFinalizarTrazo()
            a = ptAPx(80f, 400f); b = ptAPx(160f, 400f)
            vm.alIniciarTrazo(a.first, a.second, 0.5f, false); vm.alMoverTrazo(b.first, b.second, 0.5f); vm.alFinalizarTrazo()
            assertEquals(2, p.documento.totalTrazos())

            // 1. Selección por Lazo alrededor del trazo superior (y=100)
            vm.seleccionarModoSeleccion(ModoSeleccion.LAZO)
            val l0 = ptAPx(60f, 80f)
            val l1 = ptAPx(180f, 80f)
            val l2 = ptAPx(180f, 130f)
            val l3 = ptAPx(60f, 130f)
            assertTrue(vm.alIniciarTrazo(l0.first, l0.second, 0.5f, false))
            vm.alMoverTrazo(l1.first, l1.second, 0.5f)
            vm.alMoverTrazo(l2.first, l2.second, 0.5f)
            vm.alMoverTrazo(l3.first, l3.second, 0.5f)
            vm.alFinalizarTrazo()
            assertNotNull("Lazo debe seleccionar el trazo superior", vm.seleccionActiva)
            assertEquals(1, vm.seleccionActiva!!.cantidad)

            // Mover arrastrando el cuerpo de la selección + recolorear + duplicar + orden Z
            val centroSel = ptAPx(120f, 100f)
            val destSel = ptAPx(220f, 140f)
            assertTrue(vm.alIniciarInteraccionImagen(centroSel.first, centroSel.second))
            vm.alMoverInteraccionImagen(destSel.first, destSel.second)
            vm.alFinalizarInteraccionImagen()
            val trazoMovido = p.documento.paginas[0].capas[0].elementos[0] as ElementoPagina.Trazo
            assertEquals(180f, trazoMovido.x(0), 2f)
            assertEquals(140f, trazoMovido.y(0), 2f)

            vm.recolorearSeleccionActiva(0xFFD9383A.toInt())
            assertEquals(0xFFD9383A.toInt(), (p.documento.paginas[0].capas[0].elementos[0] as ElementoPagina.Trazo).colorArgb)

            vm.duplicarSeleccionActiva()
            assertEquals(3, p.documento.totalTrazos())
            vm.ordenZSeleccionActiva(AccionOrdenZ.ENVIAR_ATRAS)
            assertEquals(vm.seleccionActiva!!.items[0].elementoId, p.documento.paginas[0].capas[0].elementos.first().id)

            // 2. Capas completas: agregar, renombrar, mover selección a capa 1, fusionar hacia abajo, eliminar y ocultar fondo
            vm.agregarCapa()
            assertEquals(2, p.documento.paginas[0].capas.size)
            vm.renombrarCapa(1, "Diagramas")
            assertEquals("Diagramas", p.documento.paginas[0].capas[1].nombre)
            vm.moverSeleccionACapa(+1)
            assertEquals(1, p.documento.paginas[0].capas[1].elementos.size)
            vm.fusionarCapaAbajo(1)
            assertEquals(1, p.documento.paginas[0].capas.size)
            assertEquals(3, p.documento.paginas[0].capas[0].elementos.size)
            vm.alDeshacer()
            assertEquals(2, p.documento.paginas[0].capas.size)
            vm.eliminarCapa(1)
            assertEquals(1, p.documento.paginas[0].capas.size)

            vm.alternarOcultarFondo()
            assertTrue(vm.ocultarFondo)
            vm.alternarOcultarFondo()
            assertFalse(vm.ocultarFondo)

            // 3. Espacio vertical: abrir +100 pt desde y=350 (mueve el trazo de y=400 hacia y=500)
            vm.seleccionarHerramienta(HerramientaEditorDesktop.ESPACIO_VERTICAL)
            val vsIni = ptAPx(120f, 350f)
            val vsFin = ptAPx(120f, 450f)
            assertTrue(vm.alIniciarTrazo(vsIni.first, vsIni.second, 0.5f, false))
            vm.alMoverTrazo(vsFin.first, vsFin.second, 0.5f)
            assertNotNull(vm.espacioVerticalVivo)
            vm.alFinalizarTrazo()
            val trazoAbajo = p.documento.paginas[0].capas[0].elementos.filterIsInstance<ElementoPagina.Trazo>().maxBy { it.y(0) }
            assertEquals(500f, trazoAbajo.y(0), 2f)

            // 4. Puntero láser: genera estela efímera que se desvanece a los > 550 ms sin mutar Documento
            val elemsAntesLaser = p.documento.totalElementos()
            vm.seleccionarHerramienta(HerramientaEditorDesktop.LASER)
            val pL = ptAPx(200f, 200f)
            assertTrue(vm.alIniciarTrazo(pL.first, pL.second, 0.5f, false))
            reloj[0] += 50L
            vm.alMoverTrazo(pL.first + 40f, pL.second + 20f, 0.5f)
            assertEquals(2, vm.obtenerOverlaysAvanzados().puntosLaser.size)
            reloj[0] += 700L
            vm.avanzarEfectosLaser(reloj[0])
            assertTrue("Los puntos láser deben desvanecerse tras 550 ms", vm.obtenerOverlaysAvanzados().puntosLaser.isEmpty())
            assertEquals("El láser nunca debe mutar el documento", elemsAntesLaser, p.documento.totalElementos())
        } finally {
            vm.guardarEstadoAlCerrar()
        }
    }

    @Test
    fun modoNocheEnPdfRecoloreaVisualmenteSinAlterarExportacionYAbreEnXournalpp138() {
        val dirApp = tempFolder.newFolder("w61_pdf_noche_xopp")
        val pdfOrigen = File(tempFolder.root, "guia_w61.pdf")
        crearPdfBlancoConTextoNegro(pdfOrigen)

        // 1. Verificar persistencia de recolorearPdfNoche en PreferenciasDesktop
        PreferenciasDesktop.guardar(dirApp, PreferenciasDesktop(modoNoche = true, recolorearPdfNoche = false))
        assertFalse(PreferenciasDesktop.cargar(dirApp).recolorearPdfNoche)
        PreferenciasDesktop.guardar(dirApp, PreferenciasDesktop(modoNoche = true, recolorearPdfNoche = true))
        assertTrue(PreferenciasDesktop.cargar(dirApp).recolorearPdfNoche)

        // 2. Renderizar tesela PDF en Modo Noche CON recoloración vs SIN recoloración
        val pag = Pagina(
            width = 595.28f,
            height = 841.89f,
            fondo = FondoPagina.Pdf(domain = "attach", filename = CodecXopp.FILENAME_PDF_ATTACH, pageNo = 1),
        )
        val doc = Documento(docId = "pdf_noche_w61", titulo = "PDF Noche", paginas = mutableListOf(pag), pdfAdjunto = CodecXopp.FILENAME_PDF_ATTACH)
        val idx = IndiceEspacialDocumento().apply { reconstruir(doc) }
        val cache = CacheTeselasSkia(maxTeselas = 8)
        try {
            val bucket = cache.bucketParaEscala(1.0f)
            val tileNoche = cache.renderizarTeselaSincrona(
                clave = ClaveTeselaSkia(0, bucket, 0, 0, modoNoche = true, recolorearPdfNoche = true),
                pagina = pag,
                indiceEspacial = idx,
                archivoBgPdf = pdfOrigen,
            )
            assertNotNull(tileNoche)
            try {
                // Fondo blanco del PDF en (15, 15) debe verse oscuro Noche Mate (~#1B1C20)
                val bgPx = leerPixelArgb(tileNoche!!, 15, 15)
                val br = (bgPx ushr 16) and 0xFF
                val bg = (bgPx ushr 8) and 0xFF
                val bb = bgPx and 0xFF
                assertTrue("El fondo blanco PDF en Modo Noche debe volverse oscuro (R=$br G=$bg B=$bb)", br in 18..42 && bg in 18..42 && bb in 22..48)

                // Bloque negro del PDF en (100, 100) debe invertirse a tinta clara legible (> 200)
                val negroInv = leerPixelArgb(tileNoche, 100, 100)
                val nr = (negroInv ushr 16) and 0xFF
                val ng = (negroInv ushr 8) and 0xFF
                val nb = negroInv and 0xFF
                assertTrue("El contenido negro del PDF debe volverse claro legible en Modo Noche (R=$nr G=$ng B=$nb)", nr > 205 && ng > 205 && nb > 205)
            } finally {
                tileNoche!!.close()
            }
        } finally {
            cache.liberar()
        }

        // 3. Crear cuaderno completo con PDF + formas + texto + capas, guardar .xopp y validar en Xournal++ 1.3.8
        val vm = EditorDesktopViewModel(directorioDatosApp = dirApp)
        try {
            vm.actualizarModoNoche(true)
            assertNotNull(vm.importarPdfParaAnotar(pdfOrigen))
            vm.actualizarViewport(1280f, 820f, 1.0f)
            vm.encajarAnchoActual()
            val p = vm.pestanaActiva
            val marco = p.layout.marcos[0]
            fun ptAPx(xPt: Float, yPt: Float) = p.camara.docPtAPantalla(marco.leftPt + xPt, marco.topPt + yPt)

            // Forma flecha en capa 0
            vm.seleccionarModoForma(ModoForma.FLECHA)
            val f0 = ptAPx(80f, 260f); val f1 = ptAPx(280f, 260f)
            vm.alIniciarTrazo(f0.first, f0.second, 0.5f, false); vm.alMoverTrazo(f1.first, f1.second, 0.5f); vm.alFinalizarTrazo()

            // Capa 2 con cuadro de texto y elipse
            vm.agregarCapa()
            vm.renombrarCapa(1, "Anotaciones")
            vm.abrirOEditarTextoEn(0, 80f, 310f)
            vm.actualizarEdicionTexto(nuevoTexto = "Paridad W6.1 Xournal++", nuevoTamanoPt = 14f)
            vm.confirmarEdicionTexto()

            val xoppOut = File(tempFolder.root, "paridad_w61.xopp")
            assertNotNull(vm.guardarCuadernoActual(xoppOut))
            val pdfOut = File(tempFolder.root, "paridad_w61_export.pdf")
            assertNotNull(vm.exportarPdfActual(pdfOut))

            // El PDF exportado conserva el texto original y el texto anotado intactos
            PDDocument.load(pdfOut).use { pd ->
                val txt = PDFTextStripper().getText(pd)
                assertTrue(txt.contains("PDF Base W6.1"))
                assertTrue(txt.contains("Paridad W6.1 Xournal++"))
            }

            // Si Xournal++ 1.3.8 está instalado, verificar apertura real y exportación CLI sin errores
            val xournalppExe = File("C:\\Program Files\\Xournal++\\bin\\xournalpp.exe")
            if (xournalppExe.isFile) {
                val xoppPdf = File(tempFolder.root, "xournalpp_w61_check.pdf")
                val proc = ProcessBuilder(xournalppExe.absolutePath, "-p", xoppPdf.absolutePath, xoppOut.absolutePath)
                    .redirectErrorStream(true)
                    .start()
                val okTiempo = proc.waitFor(25, TimeUnit.SECONDS)
                val out = proc.inputStream.bufferedReader().readText()
                if (!okTiempo) proc.destroyForcibly()
                assertTrue("Xournal++ excedió tiempo: $out", okTiempo)
                assertEquals("Xournal++ devolvió error al abrir ${xoppOut.name}: $out", 0, proc.exitValue())
                assertTrue(xoppPdf.isFile && xoppPdf.length() > 800L)
            }
        } finally {
            vm.guardarEstadoAlCerrar()
        }
    }

    private fun leerPixelArgb(img: org.jetbrains.skia.Image, x: Int, y: Int): Int {
        val bmp = Bitmap.makeFromImage(img)
        return try {
            bmp.getColor(x, y)
        } finally {
            bmp.close()
        }
    }

    private fun crearPdfBlancoConTextoNegro(destino: File) {
        PDDocument().use { doc ->
            val p1 = PDPage(PDRectangle(595.28f, 841.89f))
            doc.addPage(p1)
            PDPageContentStream(doc, p1).use { cs ->
                // Bloque negro en (60..140, 60..140 top-down) para verificar inversión a tinta clara en Modo Noche
                cs.setNonStrokingColor(Color.BLACK)
                cs.addRect(60f, 841.89f - 140f, 80f, 80f)
                cs.fill()

                cs.beginText()
                cs.setFont(PDType1Font.HELVETICA_BOLD, 16f)
                cs.newLineAtOffset(70f, 841.89f - 200f)
                cs.showText("PDF Base W6.1")
                cs.endText()
            }
            doc.save(destino)
        }
    }
}
