package com.conexion.apuntes.desktop.entrada

import java.awt.Canvas
import java.awt.Component
import java.awt.Container
import java.awt.Window
import java.io.File
import java.security.MessageDigest

/**
 * Declaración JNI directa hacia `apuntes_winink.dll`.
 * Los nombres de clase y método coinciden exactamente con los símbolos exportados en
 * `windows/native/apuntes_winink.cpp`.
 */
internal object WinInkNativo {
    external fun obtenerVersionNativa(): String
    external fun obtenerHwndComponente(component: Component): Long
    external fun buscarHwndProcesoActual(titulo: String?): Long
    external fun instalarHook(hwndRoot: Long, hwndCoord: Long): Boolean
    external fun desinstalarHook()
    external fun drenarEventos(
        intsOut: IntArray,
        floatsOut: FloatArray,
        longsOut: LongArray,
        maxEventos: Int,
    ): Int

    external fun obtenerSlateMode(): Int
    external fun consumirCambioSlateMode(): Boolean
    external fun consumirCambioPantalla(): Boolean
    external fun obtenerTamanoClienteEmpaquetado(hwnd: Long): Long
    external fun obtenerDigitizerCaps(): Int
    external fun obtenerMaxTouches(): Int
    external fun obtenerDpiVentana(hwnd: Long): Int
    external fun obtenerTickMs(): Long
    external fun aplicarTemaVentana(hwnd: Long, oscuro: Boolean): Boolean
    external fun mostrarDialogoArchivo(
        hwndOwner: Long,
        esGuardar: Boolean,
        titulo: String,
        nombreSugerido: String?,
        carpetaInicial: String?,
        etiquetaFiltro: String,
        patronFiltro: String,
        extensionDefecto: String?,
        indiceFiltroInicial: Int,
        modoTemaDialogo: Int,
    ): String?

    external fun iniciarMonitorPortapapeles(): Boolean
    external fun detenerMonitorPortapapeles()
    external fun obtenerSecuenciaPortapapeles(): Int
    external fun esperarCambioPortapapeles(secuenciaConocida: Int, timeoutMs: Int): Int
    external fun leerTextoPortapapeles(maxCaracteres: Int): String?
    external fun escribirTextoPortapapeles(texto: String): Boolean
    external fun leerImagenCrudaPortapapeles(maxBytesCrudos: Int): ByteArray?
}

/**
 * Resultado de la carga única de `apuntes_winink.dll`.
 * Si falla (p. ej. sistema no Windows o arquitectura no soportada), degrada limpiamente
 * a modo respaldo sin lanzar excepciones fatales.
 */
data class EstadoCargaWinInk(
    val disponible: Boolean,
    val versionNativa: String? = null,
    val rutaDll: String? = null,
    val error: String? = null,
)

object CargadorWinInk {
    private const val RECURSO_DLL = "/native/win-x64/apuntes_winink.dll"

    @Volatile
    private var estadoCache: EstadoCargaWinInk? = null

    fun cargar(): EstadoCargaWinInk {
        estadoCache?.let { return it }
        synchronized(this) {
            estadoCache?.let { return it }
            val res = intentarCargar()
            estadoCache = res
            return res
        }
    }

    private fun intentarCargar(): EstadoCargaWinInk {
        val os = System.getProperty("os.name").orEmpty().lowercase()
        if (!os.contains("win")) {
            return EstadoCargaWinInk(
                disponible = false,
                error = "Windows Ink nativo solo está disponible en Windows (SO actual: $os).",
            )
        }

        return try {
            val archivoDll = resolverArchivoDll()
                ?: return EstadoCargaWinInk(
                    disponible = false,
                    error = "No se encontró $RECURSO_DLL empaquetado ni en disco.",
                )
            System.load(archivoDll.absolutePath)
            val version = WinInkNativo.obtenerVersionNativa()
            EstadoCargaWinInk(
                disponible = true,
                versionNativa = version,
                rutaDll = archivoDll.absolutePath,
            )
        } catch (t: Throwable) {
            EstadoCargaWinInk(
                disponible = false,
                error = "${t.javaClass.simpleName}: ${t.message}",
            )
        }
    }

    private fun resolverArchivoDll(): File? {
        // 1. Recurso empaquetado dentro del JAR / distribución portable
        val stream = CargadorWinInk::class.java.getResourceAsStream(RECURSO_DLL)
        if (stream != null) {
            val bytes = stream.use { it.readBytes() }
            val hashCorto = sha256Corto(bytes)
            val dirDestino = directorioNativoLocal()
            dirDestino.mkdirs()
            val destino = File(dirDestino, "apuntes_winink_$hashCorto.dll")
            if (!destino.isFile || destino.length() != bytes.size.toLong()) {
                val tmp = File(dirDestino, "apuntes_winink_$hashCorto.tmp")
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(destino)) {
                    destino.writeBytes(bytes)
                    tmp.delete()
                }
            }
            return destino
        }

        // 2. Respaldo en ejecución de desarrollo directa
        val candidatos = listOf(
            File("app/src/main/resources/native/win-x64/apuntes_winink.dll"),
            File("windows/app/src/main/resources/native/win-x64/apuntes_winink.dll"),
            File("apuntes_winink.dll"),
        )
        return candidatos.firstOrNull { it.isFile }
    }

    private fun directorioNativoLocal(): File {
        val localAppData = System.getenv("LOCALAPPDATA")
        return if (!localAppData.isNullOrBlank()) {
            File(localAppData, "Apuntes/native")
        } else {
            File(System.getProperty("java.io.tmpdir"), "Apuntes/native")
        }
    }

    private fun sha256Corto(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return buildString(12) {
            for (i in 0 until 6) {
                val v = digest[i].toInt() and 0xFF
                append("0123456789abcdef"[v ushr 4])
                append("0123456789abcdef"[v and 0x0F])
            }
        }
    }
}

/**
 * Puente Kotlin de alto rendimiento hacia `apuntes_winink.dll`.
 *
 * - Instala el hook `SetWindowSubclass` sobre la ventana `ComposeWindow` y su `SkiaLayer` hijo.
 * - Drena lotes de [EventoPunteroWin] reutilizando buffers primitivos sin presión sobre el GC.
 * - Consulta DPI real y cambios en vivo de bisagra 360° (`SM_CONVERTIBLESLATEMODE`).
 */
class PuenteWinInk(
    private val maxPorLote: Int = 512,
) {
    val estadoCarga: EstadoCargaWinInk = CargadorWinInk.cargar()
    val disponible: Boolean get() = estadoCarga.disponible

    @Volatile
    var hookInstalado: Boolean = false
        private set

    @Volatile
    var hwndRoot: Long = 0L
        private set

    @Volatile
    var hwndCanvas: Long = 0L
        private set

    @Volatile
    var detalleHook: String = "sin iniciar"
        private set

    private val bufInts = IntArray(maxPorLote * EventoPunteroWin.INTS_POR_EVENTO)
    private val bufFloats = FloatArray(maxPorLote * EventoPunteroWin.FLOATS_POR_EVENTO)
    private val bufLongs = LongArray(maxPorLote * EventoPunteroWin.LONGS_POR_EVENTO)

    /**
     * Obtiene el `HWND` de [window] (y del `Canvas` / `SkiaLayer` hijo si existe) usando JAWT
     * (con respaldo automático por `EnumWindows` del proceso actual) e instala el hook nativo
     * `WM_POINTER` + `WM_SETTINGCHANGE`.
     */
    fun instalarEnVentana(window: Window): Boolean {
        if (!disponible) return false
        // Asegurar que jawt.dll del JRE actual esté cargada antes de consultar JAWT
        try {
            System.loadLibrary("jawt")
        } catch (_: Throwable) {
        }

        var root = try {
            WinInkNativo.obtenerHwndComponente(window)
        } catch (t: Throwable) {
            detalleHook = "jawt err: ${t.message}"
            0L
        }
        val fuenteRoot = if (root != 0L) "JAWT" else "EnumWindows"
        if (root == 0L) {
            val titulo = (window as? java.awt.Frame)?.title
            root = try {
                WinInkNativo.buscarHwndProcesoActual(titulo)
            } catch (t: Throwable) {
                detalleHook = "enum err: ${t.message}"
                0L
            }
        }
        if (root == 0L) {
            detalleHook = "hwndRoot=0 (JAWT+EnumWindows)"
            return false
        }

        val canvasHijo = buscarCanvasHijo(window)
        val coord = if (canvasHijo != null) {
            try {
                WinInkNativo.obtenerHwndComponente(canvasHijo)
            } catch (_: Throwable) {
                0L
            }
        } else {
            0L
        }

        val ok = WinInkNativo.instalarHook(root, coord)
        if (ok) {
            hwndRoot = root
            hwndCanvas = if (coord != 0L) coord else root
            hookInstalado = true
            detalleHook = "OK ($fuenteRoot root=0x${root.toULong().toString(16)} canvas=0x${hwndCanvas.toULong().toString(16)})"
        } else {
            detalleHook = "instalarHook=false ($fuenteRoot root=0x${root.toULong().toString(16)})"
        }
        return ok
    }

    fun desinstalar() {
        if (disponible && hookInstalado) {
            try {
                WinInkNativo.desinstalarHook()
            } catch (_: Throwable) {
            }
        }
        hookInstalado = false
        hwndRoot = 0L
        hwndCanvas = 0L
    }

    /** Drena hasta [maxPorLote] eventos en orden cronológico real desde el ring-buffer nativo. */
    fun drenarEventos(): List<EventoPunteroWin> {
        if (!disponible || !hookInstalado) return emptyList()
        val count = WinInkNativo.drenarEventos(bufInts, bufFloats, bufLongs, maxPorLote)
        if (count <= 0) return emptyList()

        val lista = ArrayList<EventoPunteroWin>(count)
        for (i in 0 until count) {
            val oi = i * EventoPunteroWin.INTS_POR_EVENTO
            val of = i * EventoPunteroWin.FLOATS_POR_EVENTO
            val flags = bufInts[oi + 3]
            lista.add(
                EventoPunteroWin(
                    pointerId = bufInts[oi + 0],
                    tipo = TipoPunteroWin.desdeCodigo(bufInts[oi + 1]),
                    accion = AccionPunteroWin.desdeCodigo(bufInts[oi + 2]),
                    xPx = bufFloats[of + 0],
                    yPx = bufFloats[of + 1],
                    presion = bufFloats[of + 2],
                    tiltX = bufFloats[of + 3],
                    tiltY = bufFloats[of + 4],
                    botonBarril = (flags and EventoPunteroWin.FLAG_BOTON_BARRIL) != 0,
                    botonSecundario = (flags and EventoPunteroWin.FLAG_BOTON_SECUNDARIO) != 0,
                    borradorInvertido = (flags and EventoPunteroWin.FLAG_BORRADOR_INV) != 0,
                    enContacto = (flags and EventoPunteroWin.FLAG_EN_CONTACTO) != 0,
                    tienePresion = (flags and EventoPunteroWin.FLAG_TIENE_PRESION) != 0,
                    tieneTilt = (flags and EventoPunteroWin.FLAG_TIENE_TILT) != 0,
                    esSubpixelHimetric = (flags and EventoPunteroWin.FLAG_SUBPIXEL_HIMETRIC) != 0,
                    contactoAnchoPx = bufFloats[of + 5],
                    contactoAltoPx = bufFloats[of + 6],
                    penFlagsCrudo = bufInts[oi + 4],
                    penMaskCrudo = bufInts[oi + 5],
                    pointerFlagsCrudo = bufInts[oi + 6],
                    tiempoMs = bufLongs[i],
                    esHistorico = bufInts[oi + 7] != 0,
                ),
            )
        }
        return lista
    }

    /** `0` = Modo Tablet 2-en-1 (bisagra plegada), `1` = Escritorio/Laptop, `-1` = no disponible. */
    fun obtenerSlateModeRaw(): Int {
        if (!disponible) return -1
        return try {
            WinInkNativo.obtenerSlateMode()
        } catch (_: Throwable) {
            -1
        }
    }

    fun consumirCambioSlateMode(): Boolean {
        if (!disponible) return false
        return try {
            WinInkNativo.consumirCambioSlateMode()
        } catch (_: Throwable) {
            false
        }
    }

    /** `true` cuando Windows disparó `WM_DISPLAYCHANGE` o `WM_DPICHANGED` (p. ej. giro 90° de la 2-en-1). */
    fun consumirCambioPantalla(): Boolean {
        if (!disponible) return false
        return try {
            WinInkNativo.consumirCambioPantalla()
        } catch (_: Throwable) {
            false
        }
    }

    /** Devuelve `(anchoClientePx, altoClientePx)` físico actual de la ventana nativa, o `null` si no aplica. */
    fun obtenerTamanoClientePx(): Pair<Int, Int>? {
        if (!disponible || hwndRoot == 0L) return null
        return try {
            val empaquetado = WinInkNativo.obtenerTamanoClienteEmpaquetado(hwndRoot)
            if (empaquetado <= 0L) return null
            val w = (empaquetado ushr 32).toInt()
            val h = (empaquetado and 0xFFFFFFFFL).toInt()
            if (w > 0 && h > 0) w to h else null
        } catch (_: Throwable) {
            null
        }
    }

    fun obtenerDigitizerCaps(): Int {
        if (!disponible) return 0
        return try {
            WinInkNativo.obtenerDigitizerCaps()
        } catch (_: Throwable) {
            0
        }
    }

    fun obtenerMaxTouches(): Int {
        if (!disponible) return 0
        return try {
            WinInkNativo.obtenerMaxTouches()
        } catch (_: Throwable) {
            0
        }
    }

    /** `true` si el equipo cuenta con pantalla táctil integrada (p. ej. Lenovo IdeaPad 5 2-en-1). */
    fun tienePantallaTactilIntegrada(): Boolean {
        val caps = obtenerDigitizerCaps()
        // NID_INTEGRATED_TOUCH = 0x01
        return (caps and 0x01) != 0
    }

    fun obtenerDpiVentana(): Int {
        if (!disponible) return 96
        val target = if (hwndCanvas != 0L) hwndCanvas else hwndRoot
        if (target == 0L) return 96
        return try {
            WinInkNativo.obtenerDpiVentana(target)
        } catch (_: Throwable) {
            96
        }
    }

    val escalaDpi: Float
        get() = (obtenerDpiVentana().toFloat() / 96f).coerceIn(0.75f, 4f)

    /** Reloj monotónico en ms idéntico al campo `tiempoMs` de `EventoPunteroWin` (`GetTickCount64`). */
    fun obtenerTickMs(): Long {
        if (!disponible) return System.nanoTime() / 1_000_000L
        return try {
            WinInkNativo.obtenerTickMs()
        } catch (_: Throwable) {
            System.nanoTime() / 1_000_000L
        }
    }

    /** Sincroniza barra de título nativa Win11 (`DWMWA_USE_IMMERSIVE_DARK_MODE`) y tema de diálogos. */
    fun aplicarTemaVentana(oscuro: Boolean): Boolean {
        if (!disponible) return false
        val target = hwndRoot
        if (target == 0L) return false
        return try {
            WinInkNativo.aplicarTemaVentana(target, oscuro)
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Abre el explorador de archivos moderno nativo de Windows 11 (`IFileOpenDialog` / `IFileSaveDialog`)
     * con soporte de tema oscuro (`AllowDark` / `ForceDark`), filtros reales y extensión por defecto.
     *
     * Debe invocarse fuera del EDT (hilo COM STA dedicado) para mantener la ventana Compose fluida.
     */
    fun mostrarDialogoArchivoNativo(
        esGuardar: Boolean,
        titulo: String,
        nombreSugerido: String? = null,
        carpetaInicial: File? = null,
        etiquetaFiltro: String,
        patronFiltro: String,
        extensionDefecto: String? = null,
        indiceFiltroInicial: Int = 1,
        forzarOscuro: Boolean = false,
    ): File? {
        if (!disponible) return null
        return try {
            val carpeta = carpetaInicial?.takeIf { it.isDirectory }?.absolutePath
            val modoTema = if (forzarOscuro) 2 else 1 // 1 = AllowDark (sigue Windows 11 oscuro), 2 = ForceDark
            val ruta = WinInkNativo.mostrarDialogoArchivo(
                hwndOwner = hwndRoot,
                esGuardar = esGuardar,
                titulo = titulo,
                nombreSugerido = nombreSugerido,
                carpetaInicial = carpeta,
                etiquetaFiltro = etiquetaFiltro,
                patronFiltro = patronFiltro,
                extensionDefecto = extensionDefecto,
                indiceFiltroInicial = indiceFiltroInicial,
                modoTemaDialogo = modoTema,
            )
            ruta?.takeIf { it.isNotBlank() }?.let { File(it) }
        } catch (_: Throwable) {
            null
        }
    }

    // --- Portapapeles nativo Win32 (`WM_CLIPBOARDUPDATE` + `CF_UNICODETEXT` + `CF_DIB` / `PNG`) ---

    fun iniciarMonitorPortapapeles(): Boolean {
        if (!disponible) return false
        return try {
            WinInkNativo.iniciarMonitorPortapapeles()
        } catch (_: Throwable) {
            false
        }
    }

    fun detenerMonitorPortapapeles() {
        if (!disponible) return
        try {
            WinInkNativo.detenerMonitorPortapapeles()
        } catch (_: Throwable) {
        }
    }

    fun obtenerSecuenciaPortapapeles(): Int {
        if (!disponible) return 0
        return try {
            WinInkNativo.obtenerSecuenciaPortapapeles()
        } catch (_: Throwable) {
            0
        }
    }

    fun esperarCambioPortapapeles(secuenciaConocida: Int, timeoutMs: Int): Int {
        if (!disponible) {
            if (timeoutMs > 0) {
                try {
                    Thread.sleep(timeoutMs.toLong())
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                }
            }
            return secuenciaConocida
        }
        return try {
            WinInkNativo.esperarCambioPortapapeles(secuenciaConocida, timeoutMs)
        } catch (_: Throwable) {
            secuenciaConocida
        }
    }

    fun leerTextoPortapapeles(maxCaracteres: Int = 524_288): String? {
        if (!disponible) return null
        return try {
            WinInkNativo.leerTextoPortapapeles(maxCaracteres)
        } catch (_: Throwable) {
            null
        }
    }

    fun escribirTextoPortapapeles(texto: String): Boolean {
        if (!disponible) return false
        return try {
            WinInkNativo.escribirTextoPortapapeles(texto)
        } catch (_: Throwable) {
            false
        }
    }

    fun leerImagenCrudaPortapapeles(maxBytesCrudos: Int = 64 * 1024 * 1024): ByteArray? {
        if (!disponible) return null
        return try {
            WinInkNativo.leerImagenCrudaPortapapeles(maxBytesCrudos)
        } catch (_: Throwable) {
            null
        }
    }

    private fun buscarCanvasHijo(root: Container): Canvas? {
        for (comp in root.components) {
            if (comp is Canvas) return comp
            if (comp is Container) {
                val encontrado = buscarCanvasHijo(comp)
                if (encontrado != null) return encontrado
            }
        }
        return null
    }
}
