package com.conexion.apuntes.desktop.editor

import com.conexion.apuntes.desktop.datos.PreferenciasDesktop
import com.conexion.apuntes.desktop.documento.ExportadorPdfVectorialDesktop
import com.conexion.apuntes.documento.CodecXopp
import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.EstiloLinea
import com.conexion.apuntes.documento.HerramientaTrazo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import javax.imageio.ImageIO

class EditorDesktopViewModelTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun flujoCompletoDibujarBorrarUndoRedoGuardarXoppConPreviewYRecuperarJournal() {
        val dirApp = tempFolder.newFolder("apuntes_win_data")
        val vm = EditorDesktopViewModel(directorioDatosApp = dirApp)
        try {
            vm.actualizarViewport(1280f, 820f, 1.0f)
            vm.encajarAnchoActual()

            val p = vm.pestanaActiva
            val marco = p.layout.marcos[0]
            val (sx0, sy0) = p.camara.docPtAPantalla(marco.leftPt + 100f, marco.topPt + 120f)
            val (sx1, sy1) = p.camara.docPtAPantalla(marco.leftPt + 260f, marco.topPt + 180f)

            // 1. Dibujar un trazo con presión real: verificar trazo húmedo vivo e incremento de versionRender en CADA punto
            val v0 = vm.versionRender.value
            assertTrue(vm.alIniciarTrazo(sx0, sy0, 0.35f, borradorRapido = false))
            assertNotNull("trazoHumedo debe existir inmediatamente al apoyar la punta", vm.trazoHumedo)
            assertEquals(1, vm.trazoHumedo!!.numPuntos)
            assertTrue("alIniciarTrazo debe disparar repintado inmediato", vm.versionRender.value > v0)

            val v1 = vm.versionRender.value
            vm.alMoverTrazo((sx0 + sx1) * 0.5f, (sy0 + sy1) * 0.5f, 0.75f)
            assertEquals(2, vm.trazoHumedo!!.numPuntos)
            assertTrue("alMoverTrazo debe disparar repintado en vivo", vm.versionRender.value > v1)

            vm.alMoverTrazo(sx1, sy1, 0.55f)
            vm.alFinalizarTrazo()
            assertEquals(null, vm.trazoHumedo)

            assertEquals(1, p.documento.totalTrazos())
            assertTrue(vm.ui.value.puedeDeshacer)

            // 1b. Maximizar (1920x1080) y restaurar (1280x820) debe centrar horizontalmente automáticamente
            vm.actualizarViewport(1920f, 1080f, 1.0f)
            val docWMax = p.layout.anchoMaxPt * p.camara.pxPorPt
            assertEquals((1920f - docWMax) * 0.5f, p.camara.offsetXPx, 2f)
            vm.actualizarViewport(1280f, 820f, 1.0f)
            val docWRest = p.layout.anchoMaxPt * p.camara.pxPorPt
            assertEquals((1280f - docWRest) * 0.5f, p.camara.offsetXPx, 2f)

            // 2. Undo y Redo deben incrementar versionRender (dispara redibujado Canvas inmediato)
            val vAntesUndo = vm.versionRender.value
            vm.alDeshacer()
            assertEquals(0, p.documento.totalTrazos())
            assertTrue("Undo debe incrementar versionRender", vm.versionRender.value > vAntesUndo)
            assertTrue(vm.ui.value.puedeRehacer)
            val vAntesRedo = vm.versionRender.value
            vm.alRehacer()
            assertEquals(1, p.documento.totalTrazos())
            assertTrue("Redo debe incrementar versionRender", vm.versionRender.value > vAntesRedo)

            // 2b. Rueda del ratón (scroll vertical, Shift+rueda horizontal, Ctrl+rueda zoom y scrollbars)
            val yAntesScroll = p.camara.offsetYPx
            val vAntesScroll = vm.versionRender.value
            vm.gestorEntrada.procesarRuedaMouse(0f, +2f, ctrlPulsado = false, shiftPulsado = false, xPx = 640f, yPx = 400f)
            assertTrue("Scroll hacia abajo debe mover offsetYPx", p.camara.offsetYPx < yAntesScroll)
            assertTrue("Scroll debe incrementar versionRender", vm.versionRender.value > vAntesScroll)

            val zoomAntes = p.camara.zoom
            vm.gestorEntrada.procesarRuedaMouse(0f, -1f, ctrlPulsado = true, shiftPulsado = false, xPx = 640f, yPx = 400f)
            assertTrue("Ctrl+rueda arriba debe aumentar zoom", p.camara.zoom > zoomAntes)

            // Hacer zoom al ~300% para probar navegación horizontal completa (Shift+rueda en deltaX y deltaY + scrollbar H)
            vm.ajustarZoomRelativo(2.6f)
            assertTrue("A zoom alto debe requerirse scroll horizontal", p.camara.necesitaScrollHorizontal(p.layout, vm.viewportAnchoPx))
            val xAntesShiftAwt = p.camara.offsetXPx
            // Caso Windows/AWT: Shift+rueda llega con magnitud en deltaX y deltaY = 0
            vm.gestorEntrada.procesarRuedaMouse(+2f, 0f, ctrlPulsado = false, shiftPulsado = true, xPx = 640f, yPx = 400f)
            assertTrue("Shift+rueda (deltaX Windows/AWT) debe desplazar horizontalmente", p.camara.offsetXPx < xAntesShiftAwt)

            val xAntesShiftY = p.camara.offsetXPx
            // Caso alternativo: Shift+rueda con magnitud en deltaY
            vm.gestorEntrada.procesarRuedaMouse(0f, -2f, ctrlPulsado = false, shiftPulsado = true, xPx = 640f, yPx = 400f)
            assertTrue("Shift+rueda (deltaY) debe desplazar horizontalmente", p.camara.offsetXPx > xAntesShiftY)

            // Scrollbar horizontal interactiva 0% -> 100%
            vm.irAProgresoScrollHorizontal(0f)
            val xIzq = p.camara.offsetXPx
            vm.irAProgresoScrollHorizontal(1f)
            val xDer = p.camara.offsetXPx
            assertTrue("Scrollbar horizontal debe recorrer de extremo izquierdo a derecho", xDer < xIzq - 50f)
            assertEquals(1f, p.camara.progresoScrollHorizontal(p.layout, vm.viewportAnchoPx), 0.02f)

            // 3. Guardar archivo .xopp v4 con <preview> PNG generado en Skia
            val archivoXopp = File(tempFolder.root, "prueba_ideapad5.xopp")
            val guardado = vm.guardarCuadernoActual(archivoXopp)
            assertNotNull(guardado)
            assertTrue(archivoXopp.isFile && archivoXopp.length() > 100L)
            assertFalse(vm.ui.value.cambiosSinGuardar)

            // Verificar que el .xopp guardado tiene <preview> PNG válido y 1 trazo
            val previewExtraido = CodecXopp.extraerPreviewPng(archivoXopp)
            assertNotNull("El .xopp guardado debe incluir <preview> PNG", previewExtraido)
            assertTrue("El preview PNG debe empezar por cabecera PNG 89 50 4E 47", previewExtraido!![0] == 0x89.toByte())
            val recargado = CodecXopp.leerArchivo(archivoXopp)
            assertEquals(1, recargado.totalTrazos())

            // 4. Borrador deleteStroke elimina el trazo (recalculando coords tras scroll/zoom) y permite Undo
            vm.seleccionarHerramienta(HerramientaEditorDesktop.BORRADOR)
            vm.cambiarModoBorrador(ModoBorradorDesktop.DELETE_STROKE)
            val (midSx, midSy) = p.camara.docPtAPantalla(marco.leftPt + 180f, marco.topPt + 150f)
            assertTrue(vm.alIniciarTrazo(midSx, midSy, 0.5f, borradorRapido = false))
            vm.alFinalizarTrazo()
            assertEquals(0, p.documento.totalTrazos())
            vm.alDeshacer()
            assertEquals(1, p.documento.totalTrazos())

            // 5. Verificar que journal.bin persiste cambios incrementales sin pérdida ante caída
            vm.escritorJournal.vaciarSincrono(p.documento.docId, forzarDisco = true)
            val rec = vm.journal.recuperar(p.documento.docId, CodecXopp.leerArchivo(archivoXopp, docId = p.documento.docId))
            assertNotNull(rec.documento)
            assertEquals(0, rec.registrosCorruptosOmitidos)
        } finally {
            vm.guardarEstadoAlCerrar()
        }
    }

    @Test
    fun exportarPdfVectorialGeneraPdf14ValidoConTrazosResaltadorImagenYTextoSinAlterarRutaXopp() {
        val dirApp = tempFolder.newFolder("apuntes_win_pdf_test")
        val vm = EditorDesktopViewModel(directorioDatosApp = dirApp)
        try {
            val p = vm.pestanaActiva
            val capa = p.documento.paginas[0].capas[0]
            // Trazo bolígrafo con presión variable
            capa.elementos.add(
                ElementoPagina.Trazo(
                    tool = HerramientaTrazo.PEN,
                    colorArgb = 0xFF007AFF.toInt(),
                    anchoBase = 2.0f,
                    presiones = floatArrayOf(1.2f, 2.8f, 1.6f),
                    puntos = floatArrayOf(80f, 120f, 160f, 140f, 240f, 130f, 320f, 160f),
                ),
            )
            // Resaltador Multiply
            capa.elementos.add(
                ElementoPagina.Trazo(
                    tool = HerramientaTrazo.HIGHLIGHTER,
                    colorArgb = 0x7FF6D365,
                    anchoBase = 14f,
                    puntos = floatArrayOf(80f, 200f, 300f, 200f),
                ),
            )
            // Línea discontinua
            capa.elementos.add(
                ElementoPagina.Trazo(
                    tool = HerramientaTrazo.PEN,
                    colorArgb = 0xFFD9383A.toInt(),
                    anchoBase = 1.4f,
                    puntos = floatArrayOf(80f, 250f, 280f, 250f),
                    estiloLinea = EstiloLinea.DASH,
                ),
            )
            // Imagen PNG con canal alfa
            val bi = BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB).apply {
                setRGB(0, 0, 0x80FF0000.toInt())
                setRGB(4, 4, 0xFF00AA55.toInt())
            }
            val pngBytes = ByteArrayOutputStream().use {
                ImageIO.write(bi, "png", it)
                it.toByteArray()
            }
            capa.elementos.add(ElementoPagina.Imagen(90f, 300f, 170f, 380f, pngBytes))
            // Texto con acentos españoles
            capa.elementos.add(ElementoPagina.Texto(x = 80f, y = 420f, size = 14f, contenido = "Cálculo II · Distribución Γ"))

            // Añadir segunda página
            vm.agregarPagina(alFinal = true, navegar = false)

            // Guardar primero .xopp y luego exportar PDF -> verificar que ruta .xopp no cambia
            val archivoXopp = File(tempFolder.root, "calculo.xopp")
            assertNotNull(vm.guardarCuadernoActual(archivoXopp))
            val archivoPdf = File(tempFolder.root, "calculo_exportado.pdf")
            val exportado = vm.exportarPdfActual(archivoPdf)
            assertNotNull(exportado)
            assertTrue(archivoPdf.isFile && archivoPdf.length() > 500L)
            assertEquals(archivoXopp.absolutePath, p.archivoDestino?.absolutePath)

            // Inspeccionar estructura PDF 1.4 generada
            val textoPdf = String(archivoPdf.readBytes(), StandardCharsets.ISO_8859_1)
            assertTrue("Debe iniciar con %PDF-1.4", textoPdf.startsWith("%PDF-1.4"))
            assertTrue("Debe contener tabla xref", textoPdf.contains("\nxref\n"))
            assertTrue("Debe terminar con %%EOF", textoPdf.trimEnd().endsWith("%%EOF"))
            assertTrue("Debe contener 2 páginas", textoPdf.contains("/Count 2"))
            assertTrue("Debe incluir BlendMode Multiply para resaltador", textoPdf.contains("/BM /Multiply"))
            assertTrue("Debe incluir imagen XObject y SMask alfa", textoPdf.contains("/Subtype /Image") && textoPdf.contains("/SMask"))
            assertTrue("Debe incluir fuente Helvetica WinAnsi", textoPdf.contains("/BaseFont /Helvetica"))

            // Verificar también helper directo en memoria
            val bytesMem = ExportadorPdfVectorialDesktop.generarBytesPdf(p.documento)
            assertTrue(bytesMem.size > 500)
        } finally {
            vm.guardarEstadoAlCerrar()
        }
    }

    @Test
    fun rotacionHYVMoverRedimensionarImagenYPreferenciasNocheMate() {
        val dirApp = tempFolder.newFolder("apuntes_win_w3a5")
        val prefsGuardadas = PreferenciasDesktop(
            modoNoche = true,
            barraFijada = false,
            umbralPuntaQuietaMs = 350L,
            ultimaCarpetaXopp = dirApp.absolutePath,
        )
        PreferenciasDesktop.guardar(dirApp, prefsGuardadas)
        val prefsCargadas = PreferenciasDesktop.cargar(dirApp)
        assertTrue("Modo Noche Mate debe persistir tras reiniciar", prefsCargadas.modoNoche)
        assertEquals(350L, prefsCargadas.umbralPuntaQuietaMs)

        val vm = EditorDesktopViewModel(directorioDatosApp = dirApp)
        try {
            // 1. Horizontal (1920x1200) -> zoom alto -> giro a Vertical (1200x1920) y vuelta a Horizontal (1920x1200)
            vm.actualizarViewport(1920f, 1200f, 1.25f)
            vm.ajustarZoomRelativo(4.0f)
            vm.actualizarViewport(1200f, 1920f, 1.25f)
            val p = vm.pestanaActiva
            val docWVert = p.layout.anchoMaxPt * p.camara.pxPorPt
            assertTrue("Al pasar a vertical debe reencuadrar dentro del ancho 1200px", docWVert <= 1200f)
            assertEquals((1200f - docWVert) * 0.5f, p.camara.offsetXPx, 2f)

            vm.actualizarViewport(1920f, 1200f, 1.25f)
            val docWHoriz = p.layout.anchoMaxPt * p.camara.pxPorPt
            assertTrue("Al volver a horizontal debe reencuadrar dentro del ancho 1920px", docWHoriz <= 1920f)
            assertEquals((1920f - docWHoriz) * 0.5f, p.camara.offsetXPx, 2f)

            // 2. Insertar imagen -> queda seleccionada -> mover y redimensionar con manija -> Undo/Redo -> eliminar
            val bi = BufferedImage(40, 20, BufferedImage.TYPE_INT_ARGB)
            val png = ByteArrayOutputStream().use { ImageIO.write(bi, "png", it); it.toByteArray() }
            vm.insertarImagenBytes(png, 40, 20)
            val selIni = vm.imagenSeleccionada
            assertNotNull("Imagen insertada debe quedar seleccionada para mover/redimensionar", selIni)
            val marco = p.layout.marcos[0]

            // Mover arrastrando el centro
            val (cx, cy) = p.camara.docPtAPantalla(
                marco.leftPt + (selIni!!.leftPt + selIni.rightPt) * 0.5f,
                marco.topPt + (selIni.topPt + selIni.bottomPt) * 0.5f,
            )
            assertTrue(vm.alIniciarInteraccionImagen(cx, cy))
            vm.alMoverInteraccionImagen(cx + 80f, cy + 60f)
            vm.alFinalizarInteraccionImagen()
            val selMovida = vm.imagenSeleccionada!!
            assertTrue("La imagen debe haberse movido a la derecha", selMovida.leftPt > selIni.leftPt + 10f)
            assertTrue("La imagen debe haberse movido hacia abajo", selMovida.topPt > selIni.topPt + 10f)

            // Redimensionar arrastrando esquina inferior derecha (SE)
            val (seX, seY) = p.camara.docPtAPantalla(marco.leftPt + selMovida.rightPt, marco.topPt + selMovida.bottomPt)
            assertTrue(vm.alIniciarInteraccionImagen(seX, seY))
            vm.alMoverInteraccionImagen(seX + 90f, seY + 45f)
            vm.alFinalizarInteraccionImagen()
            val selRedim = vm.imagenSeleccionada!!
            assertTrue("La imagen debe crecer al arrastrar esquina SE", selRedim.anchoPt > selMovida.anchoPt + 10f)

            // Undo revierte redimensionado y eliminar borra la imagen
            vm.alDeshacer()
            val imgTrasUndo = p.documento.paginas[0].capas[0].elementos.filterIsInstance<ElementoPagina.Imagen>().first()
            assertEquals(selMovida.anchoPt, imgTrasUndo.right - imgTrasUndo.left, 1f)

            vm.seleccionarImagen(0, 0, imgTrasUndo)
            vm.eliminarImagenSeleccionada()
            assertTrue(p.documento.paginas[0].capas[0].elementos.filterIsInstance<ElementoPagina.Imagen>().isEmpty())
            assertEquals(null, vm.imagenSeleccionada)
        } finally {
            vm.guardarEstadoAlCerrar()
        }
    }

    @Test
    fun margenSuperiorHojaEsCompactoYConstantePorDpiYZoomEnBarraDesfijadaYFijada() {
        val dirApp = tempFolder.newFolder("apuntes_win_w4a4")
        val vm = EditorDesktopViewModel(directorioDatosApp = dirApp)
        try {
            // 1. PC 100% DPI (barra desfijada): página 1 inicia exactamente en 72 dp (10 dp bajo las cápsulas de 62 dp)
            vm.actualizarViewport(1280f, 820f, 1.0f)
            val p = vm.pestanaActiva
            val topInicialPx = p.camara.docPtAPantalla(0f, p.layout.marcos[0].topPt).second
            assertEquals(72f, topInicialPx, 1f)

            // Hacer zoom 2.5x y desplazarse todo hacia arriba -> el tope superior sigue siendo exactamente 72 px (sin hueco gigante)
            vm.ajustarZoomRelativo(2.5f)
            vm.alPanear(0f, +2000f)
            val topConZoomPx = p.camara.docPtAPantalla(0f, p.layout.marcos[0].topPt).second
            assertEquals(72f, topConZoomPx, 1f)

            // 2. IdeaPad 5 a 125% DPI: 72 dp = 90 px (desfijada) y 136 dp = 170 px (fijada con pin)
            vm.actualizarViewport(1920f, 1200f, 1.25f)
            vm.encajarAnchoActual()
            assertEquals(72f * 1.25f, p.camara.docPtAPantalla(0f, p.layout.marcos[0].topPt).second, 1f)

            vm.alternarFijarBarra()
            assertTrue(vm.ui.value.barraFijada)
            assertEquals(136f * 1.25f, p.camara.docPtAPantalla(0f, p.layout.marcos[0].topPt).second, 1f)

            // Desfijar barra vuelve a recuperar el espacio superior de inmediato
            vm.alternarFijarBarra()
            assertFalse(vm.ui.value.barraFijada)
            assertEquals(72f * 1.25f, p.camara.docPtAPantalla(0f, p.layout.marcos[0].topPt).second, 1f)
        } finally {
            vm.guardarEstadoAlCerrar()
        }
    }

    @Test
    fun f5A1SegundoClicEnReglasQuitaInstrumentoActivo() {
        val dirApp = tempFolder.newFolder("apuntes_win_f5a1")
        val vm = EditorDesktopViewModel(directorioDatosApp = dirApp)
        try {
            vm.seleccionarInstrumento(com.conexion.apuntes.desktop.lienzo.InstrumentoGeometrico.REGLA)
            assertEquals(com.conexion.apuntes.desktop.lienzo.InstrumentoGeometrico.REGLA, vm.ui.value.instrumentoActivo)
            assertEquals(PopoverEditorDesktop.NINGUNO, vm.ui.value.popoverAbierto)

            // 1.er clic en Reglas -> abre el popover conservando la regla activa
            vm.alternarPopover(PopoverEditorDesktop.REGLAS)
            assertEquals(PopoverEditorDesktop.REGLAS, vm.ui.value.popoverAbierto)
            assertEquals(com.conexion.apuntes.desktop.lienzo.InstrumentoGeometrico.REGLA, vm.ui.value.instrumentoActivo)

            // 2.º clic en Reglas (con popover abierto) -> quita directamente la regla y cierra el popover
            vm.alternarPopover(PopoverEditorDesktop.REGLAS)
            assertEquals(PopoverEditorDesktop.NINGUNO, vm.ui.value.popoverAbierto)
            assertEquals(com.conexion.apuntes.desktop.lienzo.InstrumentoGeometrico.NINGUNO, vm.ui.value.instrumentoActivo)
        } finally {
            vm.guardarEstadoAlCerrar()
        }
    }

    @Test
    fun f5A10EditorWindowsExtraeMarcadoresAudioYHitTestEnHoja() {
        val dirApp = tempFolder.newFolder("apuntes_win_f5a10")
        val dirNota = tempFolder.newFolder("nota_con_audio")
        val audioFile = File(dirNota, "audio_1767200000000.m4a").apply { writeBytes(ByteArray(32) { 1 }) }
        val xoppFile = File(dirNota, "Clase_Audio.xopp")

        val pag = com.conexion.apuntes.documento.Pagina.crear(com.conexion.apuntes.documento.TamanoHojaPreset.A4)
        pag.capas[0].elementos.add(
            ElementoPagina.Trazo(
                tool = HerramientaTrazo.PEN,
                colorArgb = 0x00000000,
                anchoBase = 0.2f,
                puntos = floatArrayOf(90f, 120f, 90.5f, 120.5f),
                audioFn = audioFile.name,
                audioTs = 0L,
            ),
        )
        val doc = com.conexion.apuntes.documento.Documento(
            docId = "doc_win_audio",
            titulo = "Clase Audio",
            paginas = mutableListOf(pag),
        )
        CodecXopp.escribirArchivo(doc, xoppFile)

        val vm = EditorDesktopViewModel(directorioDatosApp = dirApp)
        try {
            vm.actualizarViewport(1280f, 820f, 1.0f)
            vm.abrirArchivoXopp(xoppFile)
            assertEquals(1, vm.ui.value.audio.clips.size)
            assertEquals("Audio 1", vm.ui.value.audio.clips[0].etiqueta)
            assertTrue(vm.ui.value.audio.clips[0].disponibleEnDisco)
            assertEquals(1, vm.marcadoresAudioActivos.size)

            val p = vm.pestanaActiva
            val marco = p.layout.marcos[0]
            val (sx, sy) = p.camara.docPtAPantalla(marco.leftPt + 90f, marco.topPt + 120f)
            val hit = vm.buscarMarcadorAudioEnPantalla(sx + 20f, sy)
            assertNotNull("Clic sobre la píldora de audio en hoja debe detectarse", hit)
            assertEquals(audioFile.name, hit!!.archivo)
        } finally {
            vm.guardarEstadoAlCerrar()
        }
    }

    @Test
    fun f5A11RefrescaAudioEnVivoAlLlegarADiscoYReproduceConWorkerWindows() {
        val dirApp = tempFolder.newFolder("apuntes_win_f5a11")
        val dirNota = tempFolder.newFolder("nota_audio_vivo")
        val nombreAudio = "audio_1798804121729.wav"
        val xoppFile = File(dirNota, "Clase_Vivo.xopp")

        val pag = com.conexion.apuntes.documento.Pagina.crear(com.conexion.apuntes.documento.TamanoHojaPreset.A4)
        pag.capas[0].elementos.add(
            ElementoPagina.Trazo(
                tool = HerramientaTrazo.PEN,
                colorArgb = 0xFF007AFF.toInt(),
                anchoBase = 2.26f,
                puntos = floatArrayOf(100f, 140f, 100.1f, 140.1f),
                audioFn = nombreAudio,
                audioTs = 0L,
            ),
        )
        CodecXopp.escribirArchivo(
            com.conexion.apuntes.documento.Documento(
                docId = "doc_win_audio_vivo",
                titulo = "Clase Vivo",
                paginas = mutableListOf(pag),
            ),
            xoppFile,
        )

        val vm = EditorDesktopViewModel(directorioDatosApp = dirApp)
        try {
            vm.actualizarViewport(1280f, 820f, 1.0f)
            vm.abrirArchivoXopp(xoppFile)
            assertEquals(1, vm.ui.value.audio.clips.size)
            assertFalse("Antes de llegar el archivo debe marcarse como no disponible", vm.ui.value.audio.clips[0].disponibleEnDisco)
            assertFalse(vm.marcadoresAudioActivos[0].disponibleEnDisco)

            // Escribir un WAV PCM válido de 300 ms en silencio (0 dB ruido) y notificar llegada en vivo
            val wav = File(dirNota, nombreAudio)
            escribirWavSilencioso(wav, duracionMs = 300)
            vm.refrescarAudiosActivos()

            assertTrue("Al llegar el archivo a disco debe activarse al instante", vm.ui.value.audio.clips[0].disponibleEnDisco)
            assertTrue(vm.marcadoresAudioActivos[0].disponibleEnDisco)

            // Probar worker real PowerShell STA en Windows (sin Task::Run sobre ScriptBlock)
            val esWin = System.getProperty("os.name").orEmpty().lowercase().contains("win")
            if (esWin) {
                assertTrue("Debe iniciar reproducción nativa Windows", vm.reproducirOPausarAudio(nombreAudio))
                val deadline = System.currentTimeMillis() + 5_000L
                while (System.currentTimeMillis() < deadline && vm.ui.value.audio.duracionMs <= 0L) {
                    Thread.sleep(60L)
                }
                assertTrue(
                    "El worker MediaPlayer debe reportar la duración real (> 0 ms), recibido=${vm.ui.value.audio.duracionMs}",
                    vm.ui.value.audio.duracionMs > 0L,
                )
                vm.detenerAudio()
            }
        } finally {
            vm.guardarEstadoAlCerrar()
        }
    }

    @Test
    fun f5A12IndiceAudioNavegaYCentraCamaraYActivaResalteSutilSinReproducir() {
        val dirApp = tempFolder.newFolder("apuntes_win_f5a12")
        val dirNota = tempFolder.newFolder("nota_indice_audio")
        val nombreAudio = "audio_1798855184783.m4a"
        File(dirNota, nombreAudio).writeBytes(byteArrayOf(0, 0, 0, 24, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte()))
        val xoppFile = File(dirNota, "Clase_Indice.xopp")

        val pag1 = com.conexion.apuntes.documento.Pagina.crear(com.conexion.apuntes.documento.TamanoHojaPreset.A4)
        val pag2 = com.conexion.apuntes.documento.Pagina.crear(com.conexion.apuntes.documento.TamanoHojaPreset.A4)
        pag2.capas[0].elementos.add(
            ElementoPagina.Trazo(
                tool = HerramientaTrazo.PEN,
                colorArgb = 0xFF007AFF.toInt(),
                anchoBase = 2.26f,
                puntos = floatArrayOf(310f, 420f, 310.1f, 420.1f),
                audioFn = nombreAudio,
                audioTs = 0L,
            ),
        )
        CodecXopp.escribirArchivo(
            com.conexion.apuntes.documento.Documento(
                docId = "doc_win_indice_audio",
                titulo = "Clase Indice",
                paginas = mutableListOf(pag1, pag2),
            ),
            xoppFile,
        )

        var relojMs = 1_000L
        val vm = EditorDesktopViewModel(
            directorioDatosApp = dirApp,
            relojMonotonicoMs = { relojMs },
        )
        try {
            vm.actualizarViewport(1280f, 820f, 1.0f)
            vm.abrirArchivoXopp(xoppFile)
            assertEquals("Al abrir debe comenzar en página 0", 0, vm.ui.value.paginaActual)
            assertNull("En reposo no debe haber audio reproduciéndose", vm.ui.value.audio.archivoReproduciendo)

            // Abrir el popover del Índice de Audios y seleccionar Audio 1 (anclado en página 2)
            vm.alternarPopover(PopoverEditorDesktop.AUDIOS)
            assertEquals(PopoverEditorDesktop.AUDIOS, vm.ui.value.popoverAbierto)

            assertTrue(vm.irAMarcadorAudio(nombreAudio))
            assertEquals("Debe cerrar el popover del índice", PopoverEditorDesktop.NINGUNO, vm.ui.value.popoverAbierto)
            assertEquals("Debe llevar a la página 2 (índice 1) donde está Audio 1", 1, vm.ui.value.paginaActual)
            assertNull("No debe reproducir automáticamente; el usuario le dará Play en la hoja", vm.ui.value.audio.archivoReproduciendo)

            // Verificar pulso sutil en el primer pico (~366 ms) y extinción tras DURACION_RESALTE_AUDIO_MS
            relojMs = 1_000L + (com.conexion.apuntes.motor.UtilAudioXopp.DURACION_RESALTE_AUDIO_MS / 6L)
            vm.avanzarEfectosLaser(relojMs)
            val ovPico = vm.obtenerOverlaysAvanzados()
            assertEquals(nombreAudio, ovPico.resalteAudioArchivo)
            assertTrue("Intensidad de pulso debe ser > 0.9 en el pico (${ovPico.resalteAudioIntensidad})", ovPico.resalteAudioIntensidad > 0.9f)

            relojMs = 1_000L + com.conexion.apuntes.motor.UtilAudioXopp.DURACION_RESALTE_AUDIO_MS + 50L
            vm.avanzarEfectosLaser(relojMs)
            val ovFin = vm.obtenerOverlaysAvanzados()
            assertNull("El parpadeo debe limpiarse automáticamente al terminar", ovFin.resalteAudioArchivo)
            assertEquals(0f, ovFin.resalteAudioIntensidad, 0.0001f)
        } finally {
            vm.guardarEstadoAlCerrar()
        }
    }

    private fun escribirWavSilencioso(destino: File, duracionMs: Int) {
        val sampleRate = 8000
        val numSamples = (sampleRate * duracionMs) / 1000
        val dataSize = numSamples * 2
        val byteRate = sampleRate * 2
        val out = java.io.ByteArrayOutputStream(44 + dataSize)
        fun writeLE32(v: Int) {
            out.write(v and 0xFF); out.write((v shr 8) and 0xFF)
            out.write((v shr 16) and 0xFF); out.write((v shr 24) and 0xFF)
        }
        fun writeLE16(v: Int) {
            out.write(v and 0xFF); out.write((v shr 8) and 0xFF)
        }
        out.write("RIFF".toByteArray())
        writeLE32(36 + dataSize)
        out.write("WAVEfmt ".toByteArray())
        writeLE32(16)
        writeLE16(1) // PCM
        writeLE16(1) // mono
        writeLE32(sampleRate)
        writeLE32(byteRate)
        writeLE16(2) // blockAlign
        writeLE16(16) // bitsPerSample
        out.write("data".toByteArray())
        writeLE32(dataSize)
        out.write(ByteArray(dataSize))
        destino.writeBytes(out.toByteArray())
    }
}
