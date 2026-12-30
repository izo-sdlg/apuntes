package com.conexion.apuntes.desktop.red

import com.conexion.apuntes.desktop.datos.BaseDatosDesktop
import com.conexion.apuntes.desktop.datos.ConfigConexionDesktop
import com.conexion.apuntes.desktop.entrada.PuenteWinInk
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image as SkiaImage
import org.jetbrains.skia.ImageInfo
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

class PortapapelesWindowsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    /** Doble en memoria de `ProveedorPortapapelesSistema` que simula `WM_CLIPBOARDUPDATE` al instante. */
    private class ProveedorPortapapelesFalso(
        textoInicial: String? = null,
    ) : ProveedorPortapapelesSistema {
        private val lock = ReentrantLock()
        private val cond = lock.newCondition()
        private var monitorActivo = false
        private var secuencia = 1
        private var textoActual: String? = textoInicial
        private var imagenActual: ByteArray? = null

        val ultimosTextosEscritos = ArrayList<String>()

        override val soportaMonitorNativo: Boolean = true

        override fun iniciarMonitor(): Boolean = lock.withLock {
            monitorActivo = true
            true
        }

        override fun detenerMonitor() = lock.withLock {
            monitorActivo = false
            cond.signalAll()
        }

        override fun obtenerSecuencia(): Int = lock.withLock { secuencia }

        override fun esperarCambio(secuenciaConocida: Int, timeoutMs: Int): Int {
            val plazoNs = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs.toLong())
            return lock.withLock {
                while (monitorActivo && secuencia == secuenciaConocida) {
                    val rem = plazoNs - System.nanoTime()
                    if (rem <= 0L) break
                    try {
                        cond.awaitNanos(rem)
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        break
                    }
                }
                secuencia
            }
        }

        override fun leerTexto(maxCaracteres: Int): String? = lock.withLock {
            textoActual?.take(maxCaracteres)
        }

        override fun escribirTexto(texto: String): Boolean = lock.withLock {
            ultimosTextosEscritos.add(texto)
            textoActual = texto
            imagenActual = null
            secuencia++
            cond.signalAll()
            true
        }

        override fun leerImagenCruda(maxBytesCrudos: Int): ByteArray? = lock.withLock {
            val img = imagenActual ?: return null
            if (img.size > maxBytesCrudos) null else img.copyOf()
        }

        fun simularCopiaUsuarioTexto(texto: String) = lock.withLock {
            textoActual = texto
            imagenActual = null
            secuencia++
            cond.signalAll()
        }

        fun simularCopiaUsuarioImagen(datosCrudos: ByteArray) = lock.withLock {
            textoActual = null
            imagenActual = datosCrudos.copyOf()
            secuencia++
            cond.signalAll()
        }
    }

    /** Construye un bloque `CF_DIB` 24-bit BGR bottom-up con relleno de fila (stride múltiplo de 4). */
    private fun crearDib24BottomUp(ancho: Int, alto: Int, pixelesRgb: (x: Int, y: Int) -> Int): ByteArray {
        val stride = ((ancho * 24 + 31) / 32) * 4
        val buf = ByteBuffer.allocate(40 + stride * alto).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(40) // biSize
        buf.putInt(ancho)
        buf.putInt(alto) // positivo -> bottom-up
        buf.putShort(1) // biPlanes
        buf.putShort(24) // biBitCount
        buf.putInt(0) // BI_RGB
        buf.putInt(stride * alto)
        buf.putInt(2835)
        buf.putInt(2835)
        buf.putInt(0)
        buf.putInt(0)

        val arr = buf.array()
        for (y in 0 until alto) {
            val filaSrc = alto - 1 - y
            val base = 40 + filaSrc * stride
            for (x in 0 until ancho) {
                val rgb = pixelesRgb(x, y)
                arr[base + x * 3 + 0] = (rgb and 0xFF).toByte() // B
                arr[base + x * 3 + 1] = ((rgb ushr 8) and 0xFF).toByte() // G
                arr[base + x * 3 + 2] = ((rgb ushr 16) and 0xFF).toByte() // R
            }
        }
        return arr
    }

    /** Construye un `CF_DIB` 32-bit `BI_RGB` top-down con cuarto byte en `0x00` (típico de GDI / Win+Shift+S). */
    private fun crearDib32TopDownAlphaCero(ancho: Int, alto: Int, rgb: Int): ByteArray {
        val stride = ancho * 4
        val buf = ByteBuffer.allocate(40 + stride * alto).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(40)
        buf.putInt(ancho)
        buf.putInt(-alto) // negativo -> top-down
        buf.putShort(1)
        buf.putShort(32)
        buf.putInt(0) // BI_RGB
        buf.putInt(stride * alto)
        buf.putInt(0)
        buf.putInt(0)
        buf.putInt(0)
        buf.putInt(0)

        val arr = buf.array()
        for (y in 0 until alto) {
            val base = 40 + y * stride
            for (x in 0 until ancho) {
                arr[base + x * 4 + 0] = (rgb and 0xFF).toByte()
                arr[base + x * 4 + 1] = ((rgb ushr 8) and 0xFF).toByte()
                arr[base + x * 4 + 2] = ((rgb ushr 16) and 0xFF).toByte()
                arr[base + x * 4 + 3] = 0x00 // Windows GDI deja el byte reservado en 0
            }
        }
        return arr
    }

    /** Construye un `CF_DIBV5` (`biSize = 124`) 32-bit `BI_BITFIELDS` con alfa real semitransparente. */
    private fun crearDibV5BitfieldsConAlpha(ancho: Int, alto: Int, argb: Int): ByteArray {
        val stride = ancho * 4
        val buf = ByteBuffer.allocate(124 + stride * alto).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(124) // BITMAPV5HEADER
        buf.putInt(ancho)
        buf.putInt(-alto)
        buf.putShort(1)
        buf.putShort(32)
        buf.putInt(3) // BI_BITFIELDS
        buf.putInt(stride * alto)
        buf.putInt(0)
        buf.putInt(0)
        buf.putInt(0)
        buf.putInt(0)
        // Máscaras en offsets 40, 44, 48, 52
        buf.putInt(0x00FF0000) // R
        buf.putInt(0x0000FF00) // G
        buf.putInt(0x000000FF) // B
        buf.putInt(-0x1000000) // A (0xFF000000)

        val arr = buf.array()
        val a = (argb ushr 24) and 0xFF
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        for (y in 0 until alto) {
            val base = 124 + y * stride
            for (x in 0 until ancho) {
                arr[base + x * 4 + 0] = b.toByte()
                arr[base + x * 4 + 1] = g.toByte()
                arr[base + x * 4 + 2] = r.toByte()
                arr[base + x * 4 + 3] = a.toByte()
            }
        }
        return arr
    }

    private fun leerPixelArgbDePng(pngBytes: ByteArray, x: Int, y: Int): Int {
        val img = SkiaImage.makeFromEncoded(pngBytes)
        val bmp = Bitmap()
        try {
            bmp.allocPixels(ImageInfo(img.width, img.height, ColorType.BGRA_8888, ColorAlphaType.UNPREMUL))
            assertTrue(img.readPixels(bmp, 0, 0))
            return bmp.getColor(x, y)
        } finally {
            bmp.close()
            img.close()
        }
    }

    private fun httpGet(puerto: Int, ruta: String, clave: String): Pair<Int, ByteArray> {
        val con = (URI("http://127.0.0.1:$puerto$ruta").toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 4_000
            readTimeout = 8_000
            if (clave.isNotEmpty()) setRequestProperty("X-Clave", clave)
        }
        return try {
            val code = con.responseCode
            val stream = if (code in 200..399) con.inputStream else con.errorStream
            val bytes = stream?.use { it.readBytes() } ?: ByteArray(0)
            code to bytes
        } finally {
            con.disconnect()
        }
    }

    private fun httpPostTexto(puerto: Int, ruta: String, clave: String, texto: String): Pair<Int, String> {
        val datos = texto.toByteArray(StandardCharsets.UTF_8)
        val con = (URI("http://127.0.0.1:$puerto$ruta").toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 4_000
            readTimeout = 8_000
            setFixedLengthStreamingMode(datos.size)
            setRequestProperty("Content-Type", "text/plain; charset=utf-8")
            if (clave.isNotEmpty()) setRequestProperty("X-Clave", clave)
            outputStream.use { it.write(datos) }
        }
        return try {
            val code = con.responseCode
            val stream = if (code in 200..399) con.inputStream else con.errorStream
            val resp = stream?.use { String(it.readBytes(), StandardCharsets.UTF_8) }.orEmpty()
            code to resp
        } finally {
            con.disconnect()
        }
    }

    @Test
    fun decodificadorDibConvierte24Bit32BitGdiYBitfieldsV5APngEnMemoriaYRespetaLimite8Mb() {
        // 1. CF_DIB 24-bit bottom-up con ancho impar (3x2 -> stride con padding de 3 bytes)
        val dib24 = crearDib24BottomUp(3, 2) { x, y ->
            when {
                x == 0 && y == 0 -> 0x007AFF // azul Apple arriba-izquierda
                x == 2 && y == 1 -> 0xD9383A // rojo abajo-derecha
                else -> 0xFAF8F4
            }
        }
        val dec24 = DecodificadorImagenPortapapeles.convertirCrudoAPng(dib24)
        assertNotNull(dec24)
        assertEquals(3, dec24!!.anchoPx)
        assertEquals(2, dec24.altoPx)
        assertTrue(DecodificadorImagenPortapapeles.esFirmaPng(dec24.pngBytes))
        assertEquals(0xFF007AFF.toInt(), leerPixelArgbDePng(dec24.pngBytes, 0, 0))
        assertEquals(0xFFD9383A.toInt(), leerPixelArgbDePng(dec24.pngBytes, 2, 1))

        // 2. CF_DIB 32-bit top-down con alpha=0x00 (Windows GDI / Win+Shift+S) -> debe quedar opaco 0xFF
        val dib32Gdi = crearDib32TopDownAlphaCero(4, 3, 0x2A8C55)
        val dec32 = DecodificadorImagenPortapapeles.convertirCrudoAPng(dib32Gdi)
        assertNotNull(dec32)
        assertEquals(4, dec32!!.anchoPx)
        assertEquals(3, dec32.altoPx)
        assertEquals(0xFF2A8C55.toInt(), leerPixelArgbDePng(dec32.pngBytes, 1, 1))

        // 3. CF_DIBV5 BI_BITFIELDS con alfa real semitransparente (0x80) -> preserva alfa
        val dibV5 = crearDibV5BitfieldsConAlpha(2, 2, 0x80E07A38.toInt())
        val decV5 = DecodificadorImagenPortapapeles.convertirCrudoAPng(dibV5)
        assertNotNull(decV5)
        assertEquals(0x80, (leerPixelArgbDePng(decV5!!.pngBytes, 0, 0) ushr 24) and 0xFF)

        // 4. PNG directo (formato registrado "PNG" de Win+Shift+S) pasa sin recodificar y respeta límite
        val passthrough = DecodificadorImagenPortapapeles.convertirCrudoAPng(dec24.pngBytes)
        assertNotNull(passthrough)
        assertArrayEquals(dec24.pngBytes, passthrough!!.pngBytes)
        assertEquals(3, passthrough.anchoPx)
        assertEquals(2, passthrough.altoPx)

        // Rechazo estricto si excede el límite configurado
        assertNull(DecodificadorImagenPortapapeles.convertirCrudoAPng(dec24.pngBytes, maxBytesPng = dec24.pngBytes.size - 1))
        assertNull(DecodificadorImagenPortapapeles.convertirCrudoAPng(byteArrayOf(1, 2, 3, 4)))
    }

    @Test
    fun portapapelesWindowsIntegraConServidorHttpTextoCapturaDibAntiEcoYPausaSegura() {
        val dirApp = tempFolder.newFolder("app_papel")
        val raiz = tempFolder.newFolder("apuntes_papel")
        val cfg = ConfigConexionDesktop(
            raiz = raiz,
            entrada = File(raiz, "Entrada"),
            apuntes = File(raiz, "Clases"),
            duplicados = File(raiz, "_Duplicados"),
            baseDatosLocal = File(dirApp, "indice.sqlite3"),
            puerto = 0,
            clave = "clave-w52-test",
        )
        cfg.prepararDirectorios()

        val proveedor = ProveedorPortapapelesFalso(textoInicial = "contrasena-previa-al-arranque")

        BaseDatosDesktop(cfg.baseDatosLocal).use { bd ->
            PortapapelesWindows(
                proveedor = proveedor,
                limiteBytesTexto = 64 * 1024,
                limiteBytesImagen = 8 * 1024 * 1024,
                intervaloRespaldoMs = 200L,
            ).use { papel ->
                papel.iniciar()
                ServidorLocalDesktop(
                    config = cfg,
                    baseDatos = bd,
                    portapapeles = papel,
                    host = "127.0.0.1",
                    puertoSolicitado = 0,
                ).use { srv ->
                    assertTrue(srv.iniciar())
                    val p = srv.puertoActivo

                    // 1. Lo que ya estaba copiado ANTES de abrir Apuntes NO se difunde por Wi-Fi
                    assertEquals(204, httpGet(p, "/api/portapapeles?desde=0", cfg.clave).first)
                    assertEquals(204, httpGet(p, "/api/portapapeles/imagen", cfg.clave).first)

                    // 2. Copiar texto en Windows despierta al instante el long-poll /api/portapapeles
                    val respPoll = AtomicReference<Pair<Int, ByteArray>>()
                    val listo = CountDownLatch(1)
                    val hilo = Thread {
                        respPoll.set(httpGet(p, "/api/portapapeles?desde=0&espera=5", cfg.clave))
                        listo.countDown()
                    }.apply { start() }

                    Thread.sleep(120L)
                    proveedor.simularCopiaUsuarioTexto("Teorema de Stokes\r\n∮ F·dr")
                    assertTrue("El long-poll debe despertarse al instante", listo.await(3, TimeUnit.SECONDS))
                    hilo.join(1000)

                    val (codPoll, bodyPoll) = respPoll.get()
                    val jsonPoll = String(bodyPoll, StandardCharsets.UTF_8)
                    assertEquals(200, codPoll)
                    assertTrue(jsonPoll.contains("\"n\":1"))
                    assertTrue(jsonPoll.contains("\"origen\":\"pc\""))
                    assertTrue(jsonPoll.contains("Teorema de Stokes\\n∮ F·dr"))

                    // 3. POST /api/portapapeles desde Android escribe \r\n en Windows y NO genera eco de vuelta
                    val (codPost, respPost) = httpPostTexto(p, "/api/portapapeles", cfg.clave, "Línea 1\nLínea 2")
                    assertEquals(200, codPost)
                    assertTrue(respPost.contains("\"ok\":true"))
                    assertTrue(respPost.contains("\"n\":2"))
                    assertEquals("Línea 1\r\nLínea 2", proveedor.ultimosTextosEscritos.last())

                    // Esperar un ciclo del monitor y confirmar que el eco NO subió n a 3 ni cambió origen a "pc"
                    Thread.sleep(260L)
                    val snapTrasEco = papel.actualTexto()
                    assertEquals(2, snapTrasEco.n)
                    assertEquals("tableta", snapTrasEco.origen)

                    // 4. Captura Win+Shift+S (CF_DIB 32-bit) -> convertida a PNG en memoria y servida en /api/portapapeles/imagen
                    val dibCaptura = crearDib32TopDownAlphaCero(8, 6, 0x007AFF)
                    proveedor.simularCopiaUsuarioImagen(dibCaptura)

                    // Esperar a que el monitor publique la captura (máx. 2 s)
                    val t0 = System.currentTimeMillis()
                    while (papel.actualImagen() == null && System.currentTimeMillis() - t0 < 2_000L) {
                        Thread.sleep(25L)
                    }
                    assertNotNull("Debe haber capturado y codificado el CF_DIB a PNG en memoria", papel.actualImagen())

                    val (codImg, pngHttp) = httpGet(p, "/api/portapapeles/imagen", cfg.clave)
                    assertEquals(200, codImg)
                    assertTrue(DecodificadorImagenPortapapeles.esFirmaPng(pngHttp))
                    assertEquals(0xFF007AFF.toInt(), leerPixelArgbDePng(pngHttp, 4, 3))
                    assertEquals(8, papel.estado.value.imagenAnchoPx)
                    assertEquals(6, papel.estado.value.imagenAltoPx)

                    // Verificar que NINGÚN archivo temporal de imagen se creó en disco
                    val pngsEnDisco = dirApp.walkTopDown().filter { it.extension.equals("png", true) }.toList()
                    assertTrue("El portapapeles nunca debe escribir imágenes en disco", pngsEnDisco.isEmpty())

                    // 5. Pausa de seguridad: copiar contraseña en pausa + reanudar NO la filtra nunca
                    assertFalse("alternarPausa debe devolver false al pausar", papel.alternarPausa())
                    assertTrue(papel.pausado)
                    assertEquals(204, httpGet(p, "/api/portapapeles/imagen", cfg.clave).first)
                    val (_, respPausa) = httpPostTexto(p, "/api/portapapeles", cfg.clave, "desde-android-pausado")
                    assertTrue(respPausa.contains("\"pausado\":true"))

                    proveedor.simularCopiaUsuarioTexto("MI_CONTRASENA_PRIVADA_12345")
                    Thread.sleep(220L)
                    assertEquals(2, papel.actualTexto().n)

                    assertTrue("alternarPausa debe devolver true al reanudar", papel.alternarPausa())
                    Thread.sleep(220L)
                    assertEquals("Al reanudar no debe enviar lo copiado durante la pausa", 2, papel.actualTexto().n)

                    // 6. copiarTextoLocalSinCompartir (ej. botón Copiar clave) no difunde por Wi-Fi
                    assertTrue(papel.copiarTextoLocalSinCompartir("clave-w52-test"))
                    Thread.sleep(220L)
                    assertEquals(2, papel.actualTexto().n)
                }
            }
        }
    }

    @Test
    fun monitorNativoWin32WmClipboardUpdateIniciaYDetieneLimpiamenteEnWindows() {
        val os = System.getProperty("os.name").orEmpty().lowercase()
        if (!os.contains("win")) return

        val puente = PuenteWinInk()
        assertTrue("apuntes_winink.dll debe cargar limpiamente", puente.disponible)
        assertTrue(
            "La versión nativa debe incluir soporte Clipboard: ${puente.estadoCarga.versionNativa}",
            puente.estadoCarga.versionNativa.orEmpty().contains("Clipboard"),
        )

        val iniciado = puente.iniciarMonitorPortapapeles()
        assertTrue("AddClipboardFormatListener sobre HWND_MESSAGE debe iniciar en Windows", iniciado)
        try {
            val seq = puente.obtenerSecuenciaPortapapeles()
            val t0 = System.nanoTime()
            val seqDespues = puente.esperarCambioPortapapeles(seq, 50)
            val transcurridoMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0)
            assertTrue("esperarCambioPortapapeles no debe colgarse (tardó ${transcurridoMs}ms)", transcurridoMs < 2_000L)
            assertTrue(seqDespues == seq || seqDespues != 0)
        } finally {
            puente.detenerMonitorPortapapeles()
        }
    }
}
