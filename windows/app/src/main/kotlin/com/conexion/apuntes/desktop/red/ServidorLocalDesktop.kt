package com.conexion.apuntes.desktop.red

import com.conexion.apuntes.datos.GestorMateriasPuro
import com.conexion.apuntes.desktop.datos.BaseDatosDesktop
import com.conexion.apuntes.desktop.datos.ConfigConexionDesktop
import com.conexion.apuntes.desktop.datos.CriterioOrdenBiblioteca
import com.conexion.apuntes.desktop.datos.NotaIndexada
import com.conexion.apuntes.desktop.datos.VigilanteDrive
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.roundToLong

/** Estado instantáneo de texto del portapapeles compartido (100% en memoria, nunca en disco). */
data class InstantaneaTextoPortapapeles(
    val n: Int,
    val texto: String,
    val origen: String,
    val pausado: Boolean,
)

/** Estado instantáneo de imagen PNG del portapapeles compartido (`Win+Shift+S`, máx. 8 MB en memoria). */
data class InstantaneaImagenPortapapeles(
    val n: Int,
    val pngBytes: ByteArray,
    val anchoPx: Int = 0,
    val altoPx: Int = 0,
    val origen: String = "pc",
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is InstantaneaImagenPortapapeles) return false
        return n == other.n &&
            anchoPx == other.anchoPx &&
            altoPx == other.altoPx &&
            origen == other.origen &&
            pngBytes.contentEquals(other.pngBytes)
    }

    override fun hashCode(): Int {
        var result = n
        result = 31 * result + pngBytes.contentHashCode()
        result = 31 * result + anchoPx
        result = 31 * result + altoPx
        result = 31 * result + origen.hashCode()
        return result
    }
}

/**
 * Contrato de portapapeles consumido por [ServidorLocalDesktop] (`/api/portapapeles` y
 * `/api/portapapeles/imagen`). En `W5.2`, `PortapapelesWindows` implementa esta interfaz sobre
 * `WM_CLIPBOARDUPDATE` y `CF_DIB`; en pruebas JVM y modo sin hook nativo puede usarse
 * [PortapapelesMemoriaServidor].
 */
interface PuentePortapapelesServidor {
    val pausado: Boolean
    val limiteBytesTexto: Int
    val limiteBytesImagen: Int

    fun actualTexto(): InstantaneaTextoPortapapeles
    fun esperarTexto(desde: Int, esperaMs: Long): InstantaneaTextoPortapapeles?
    fun recibirTexto(texto: String, origen: String = "tableta"): Boolean

    fun actualImagen(): InstantaneaImagenPortapapeles?
    fun esperarImagen(desde: Int, esperaMs: Long): InstantaneaImagenPortapapeles?
    fun recibirImagen(
        pngBytes: ByteArray,
        anchoPx: Int = 0,
        altoPx: Int = 0,
        origen: String = "tableta",
    ): Boolean = false

    fun despertarEsperas() {}
}

/**
 * Implementación 100% en memoria y thread-safe de [PuentePortapapelesServidor] con soporte de
 * long-polling (`ReentrantLock` + `Condition`) para texto e imágenes PNG (sin escribir jamás a disco).
 */
class PortapapelesMemoriaServidor(
    override val limiteBytesTexto: Int = LIMITE_TEXTO_DEFECTO_BYTES,
    override val limiteBytesImagen: Int = LIMITE_IMAGEN_DEFECTO_BYTES,
    private val onTextoRecibidoRemoto: ((String) -> Unit)? = null,
) : PuentePortapapelesServidor, Closeable {

    private val lock = ReentrantLock()
    private val condicion = lock.newCondition()

    @Volatile
    private var _pausado: Boolean = false
    override val pausado: Boolean get() = _pausado

    private var cerrado: Boolean = false
    private var nTexto: Int = 0
    private var textoActual: String = ""
    private var origenTexto: String = ""

    private var nImagen: Int = 0
    private var imagenActual: InstantaneaImagenPortapapeles? = null
    private var huellaImagenActual: String = ""

    fun establecerPausado(valor: Boolean) = lock.withLock {
        _pausado = valor
        condicion.signalAll()
    }

    fun alternarPausa(): Boolean = lock.withLock {
        _pausado = !_pausado
        condicion.signalAll()
        !_pausado
    }

    override fun actualTexto(): InstantaneaTextoPortapapeles = lock.withLock {
        InstantaneaTextoPortapapeles(
            n = nTexto,
            texto = textoActual,
            origen = origenTexto,
            pausado = _pausado,
        )
    }

    override fun esperarTexto(desde: Int, esperaMs: Long): InstantaneaTextoPortapapeles? {
        if (esperaMs <= 0L) return null
        val plazoNs = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(esperaMs)
        return lock.withLock {
            while (!cerrado && nTexto <= desde) {
                val restanteNs = plazoNs - System.nanoTime()
                if (restanteNs <= 0L) return null
                try {
                    condicion.awaitNanos(minOf(restanteNs, TimeUnit.SECONDS.toNanos(1L)))
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return null
                }
            }
            if (cerrado || nTexto <= desde) {
                null
            } else {
                InstantaneaTextoPortapapeles(nTexto, textoActual, origenTexto, _pausado)
            }
        }
    }

    fun publicarTexto(textoBruto: String, origen: String = "pc"): Boolean {
        val texto = textoBruto.replace("\r\n", "\n")
        if (texto.isBlank()) return false
        if (texto.toByteArray(StandardCharsets.UTF_8).size > limiteBytesTexto) return false
        return lock.withLock {
            if (texto == textoActual) return false
            nTexto++
            textoActual = texto
            origenTexto = origen
            condicion.signalAll()
            true
        }
    }

    override fun recibirTexto(texto: String, origen: String): Boolean {
        if (_pausado) return false
        val nuevo = publicarTexto(texto, origen)
        if (nuevo) {
            try {
                onTextoRecibidoRemoto?.invoke(texto.replace("\r\n", "\n"))
            } catch (_: Throwable) {
            }
        }
        return nuevo
    }

    override fun actualImagen(): InstantaneaImagenPortapapeles? = lock.withLock {
        imagenActual
    }

    override fun esperarImagen(desde: Int, esperaMs: Long): InstantaneaImagenPortapapeles? {
        if (esperaMs <= 0L) return null
        val plazoNs = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(esperaMs)
        return lock.withLock {
            while (!cerrado && (imagenActual == null || nImagen <= desde)) {
                val restanteNs = plazoNs - System.nanoTime()
                if (restanteNs <= 0L) return null
                try {
                    condicion.awaitNanos(minOf(restanteNs, TimeUnit.SECONDS.toNanos(1L)))
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return null
                }
            }
            if (cerrado || nImagen <= desde) null else imagenActual
        }
    }

    fun publicarImagen(
        pngBytes: ByteArray,
        anchoPx: Int = 0,
        altoPx: Int = 0,
        origen: String = "pc",
    ): Boolean {
        if (pngBytes.isEmpty() || pngBytes.size > limiteBytesImagen) return false
        val huella = sha256Bytes(pngBytes)
        return lock.withLock {
            if (huella == huellaImagenActual) return false
            nImagen++
            huellaImagenActual = huella
            imagenActual = InstantaneaImagenPortapapeles(
                n = nImagen,
                pngBytes = pngBytes.copyOf(),
                anchoPx = anchoPx,
                altoPx = altoPx,
                origen = origen,
            )
            condicion.signalAll()
            true
        }
    }

    override fun recibirImagen(
        pngBytes: ByteArray,
        anchoPx: Int,
        altoPx: Int,
        origen: String,
    ): Boolean {
        if (_pausado) return false
        return publicarImagen(pngBytes, anchoPx, altoPx, origen)
    }

    override fun despertarEsperas() = lock.withLock {
        condicion.signalAll()
    }

    override fun close() = lock.withLock {
        cerrado = true
        condicion.signalAll()
    }

    companion object {
        const val LIMITE_TEXTO_DEFECTO_BYTES = 100 * 1024
        const val LIMITE_IMAGEN_DEFECTO_BYTES = 8 * 1024 * 1024
    }
}

/**
 * Servidor HTTP local embebido de Apuntes Windows (`W5.1`, puerto `8787` por defecto):
 *
 * 100% retrocompatible con `conexion/servidor.py` y la app Android existente en `tableta/`:
 * - Autenticación por clave de `conexion.toml`: cabecera `X-Clave`, query `?k=...` o cookie
 *   `conexion_k=<clave>` (responde `401` si no coincide; sin clave permite acceso local).
 * - `GET /api/estado` — conteo total, materias y pendientes OCR (`Envio.comprobar()` en Android).
 * - `GET /api/materias` — catálogo de materias `{nombre, corto}` (`Envio.materias()` en Android).
 * - `GET /api/buscar?q=...&materia=...` — búsqueda FTS5 sin acentos/tildes (`RepositorioApuntes`).
 * - `GET /api/notas/sync` — inventario de cuadernos `.xopp` con `doc_id`, `huella_xopp` (SHA-256) y `mtime_xopp`.
 * - `POST /api/subir` — recepción streaming hasta 512 MB con `X-Nombre`, `X-Materia`, `X-Doc-Id`,
 *   `X-Rol`, `X-Modificado`, escritura temporal `.part` + micro-manifiesto `.conexion.json` atómico.
 * - `GET /archivo/<id>` — descarga / streaming con soporte HTTP `Range` (`206 Partial Content`) y `?descargar`.
 * - `GET /archivo/xopp/<doc_id>` — descarga directa del `.xopp` por `doc_id` con `Range` y `X-Sha256`.
 * - `GET /api/portapapeles?desde=N&espera=25` y `POST /api/portapapeles` — long-polling bidireccional de texto.
 * - `GET /api/portapapeles/imagen` — entrega en memoria (PNG, máx. 8 MB) de capturas `Win+Shift+S`.
 * - `POST /api/nota/<id>` y estáticos opcionales `/` + `/visor.css` — compatibilidad con `web/visor.html`.
 */
class ServidorLocalDesktop(
    private val proveedorConfig: () -> ConfigConexionDesktop,
    private val baseDatos: BaseDatosDesktop,
    private val portapapeles: PuentePortapapelesServidor? = null,
    private val host: String = "0.0.0.0",
    private val puertoSolicitado: Int = proveedorConfig().puerto,
    private val directorioWeb: File? = localizarDirectorioWebPorDefecto(),
    private val onArchivoSubido: (File) -> Unit = {},
) : Closeable {

    constructor(
        config: ConfigConexionDesktop,
        baseDatos: BaseDatosDesktop,
        portapapeles: PuentePortapapelesServidor? = null,
        host: String = "0.0.0.0",
        puertoSolicitado: Int = config.puerto,
        directorioWeb: File? = localizarDirectorioWebPorDefecto(),
        onArchivoSubido: (File) -> Unit = {},
    ) : this(
        proveedorConfig = { config },
        baseDatos = baseDatos,
        portapapeles = portapapeles,
        host = host,
        puertoSolicitado = puertoSolicitado,
        directorioWeb = directorioWeb,
        onArchivoSubido = onArchivoSubido,
    )

    private val enMarcha = AtomicBoolean(false)
    private var servidor: HttpServer? = null
    private var ejecutor: ExecutorService? = null

    @Volatile
    var puertoActivo: Int = -1
        private set

    @Volatile
    var ultimoErrorInicio: String? = null
        private set

    val activo: Boolean
        get() = enMarcha.get()

    /**
     * Inicia el servidor HTTP en [host]:[puertoSolicitado].
     * En Windows, `HttpServer.create` falla limpiamente con `BindException` si otra instancia ya
     * ocupa el puerto (sin robar el socket), devolviendo `false` y dejando el motivo en [ultimoErrorInicio].
     */
    fun iniciar(): Boolean {
        if (!enMarcha.compareAndSet(false, true)) return true
        return try {
            val srv = HttpServer.create(InetSocketAddress(host, puertoSolicitado), 64)
            val seqHilo = AtomicInteger(1)
            val pool = Executors.newCachedThreadPool { runnable ->
                Thread(runnable, "apuntes-http-${seqHilo.getAndIncrement()}").apply {
                    isDaemon = true
                }
            }
            srv.executor = pool
            srv.createContext("/") { exchange -> manejarIntercambio(exchange) }
            srv.start()

            servidor = srv
            ejecutor = pool
            puertoActivo = srv.address.port
            ultimoErrorInicio = null
            true
        } catch (t: Throwable) {
            enMarcha.set(false)
            puertoActivo = -1
            ultimoErrorInicio = t.message ?: t.javaClass.simpleName
            false
        }
    }

    /** Detiene limpiamente el servidor HTTP y despierta cualquier petición long-poll en espera. */
    fun detener() {
        if (!enMarcha.compareAndSet(true, false)) return
        try {
            portapapeles?.despertarEsperas()
        } catch (_: Throwable) {
        }
        try {
            servidor?.stop(0)
        } catch (_: Throwable) {
        }
        servidor = null
        try {
            ejecutor?.shutdownNow()
        } catch (_: Throwable) {
        }
        ejecutor = null
        puertoActivo = -1
    }

    override fun close() = detener()

    // =========================================================================
    // ENRUTADOR PRINCIPAL Y AUTENTICACIÓN
    // =========================================================================

    private fun manejarIntercambio(exchange: HttpExchange) {
        try {
            exchange.responseHeaders.set("Server", "conexion")
            val cfg = proveedorConfig()
            val metodo = exchange.requestMethod.uppercase(Locale.ROOT)
            val rawPath = exchange.requestURI.rawPath ?: "/"
            val ruta = decodificarPorcentajeUtf8(rawPath)
            val consulta = parsearQuery(exchange.requestURI.rawQuery)

            if (!estaAutorizado(exchange, consulta, cfg.clave)) {
                val msg = if (metodo == "GET") "Falta la clave (?k=...)" else "Falta la clave"
                enviarTexto(exchange, HTTP_UNAUTHORIZED, msg)
                return
            }

            when (metodo) {
                "GET" -> despacharGet(exchange, cfg, rawPath, ruta, consulta)
                "POST" -> despacharPost(exchange, cfg, rawPath, ruta)
                else -> {
                    exchange.responseHeaders.set("Allow", "GET, POST")
                    enviarTexto(exchange, HTTP_METHOD_NOT_ALLOWED, "Metodo no permitido")
                }
            }
        } catch (_: IOException) {
            // Cliente cerró conexión (común en cancelación de long-poll o streaming).
        } catch (t: Throwable) {
            try {
                enviarTexto(exchange, HTTP_INTERNAL_ERROR, "Error interno: ${t.message ?: "desconocido"}")
            } catch (_: Throwable) {
            }
        } finally {
            try {
                exchange.close()
            } catch (_: Throwable) {
            }
        }
    }

    private fun despacharGet(
        exchange: HttpExchange,
        cfg: ConfigConexionDesktop,
        rawPath: String,
        ruta: String,
        consulta: Map<String, List<String>>,
    ) {
        when {
            ruta == "/" -> servirEstatico(exchange, "visor.html", cfg.clave)
            ruta == "/visor.css" -> servirEstatico(exchange, "visor.css", claveCookie = "")
            ruta == "/api/estado" -> manejarApiEstado(exchange)
            ruta == "/api/materias" -> manejarApiMaterias(exchange, cfg)
            ruta == "/api/buscar" -> manejarApiBuscar(exchange, cfg, consulta)
            ruta == "/api/notas/sync" -> manejarApiNotasSync(exchange, cfg)
            ruta == "/api/portapapeles" -> manejarGetPortapapeles(exchange, consulta)
            ruta == "/api/portapapeles/imagen" -> manejarGetPortapapelesImagen(exchange, consulta)
            rawPath.startsWith("/archivo/xopp/") -> manejarDescargarXoppPorDocId(exchange, cfg, rawPath, consulta)
            rawPath.startsWith("/archivo/") -> manejarDescargarArchivoPorId(exchange, cfg, rawPath, consulta)
            else -> enviarTexto(exchange, HTTP_NOT_FOUND, "No encontrado")
        }
    }

    private fun despacharPost(
        exchange: HttpExchange,
        cfg: ConfigConexionDesktop,
        rawPath: String,
        ruta: String,
    ) {
        when {
            ruta == "/api/subir" -> manejarPostSubir(exchange, cfg)
            ruta == "/api/portapapeles" -> manejarPostPortapapeles(exchange)
            rawPath.startsWith("/api/nota/") -> manejarPostActualizarNota(exchange, rawPath)
            else -> enviarTexto(exchange, HTTP_NOT_FOUND, "No encontrado")
        }
    }

    private fun estaAutorizado(
        exchange: HttpExchange,
        consulta: Map<String, List<String>>,
        claveConfigurada: String,
    ): Boolean {
        if (claveConfigurada.isEmpty()) return true
        val claveQuery = consulta["k"]?.firstOrNull().orEmpty()
        if (clavesIguales(claveQuery, claveConfigurada)) return true

        val claveCabecera = exchange.requestHeaders.getFirst("X-Clave").orEmpty()
        if (clavesIguales(claveCabecera, claveConfigurada)) return true

        val cookies = exchange.requestHeaders["Cookie"].orEmpty()
        for (lineaCookie in cookies) {
            for (parte in lineaCookie.split(';')) {
                val par = parte.trim()
                if (par.startsWith("conexion_k=")) {
                    val valor = par.substring("conexion_k=".length)
                    if (clavesIguales(valor, claveConfigurada)) return true
                }
            }
        }
        return false
    }

    // =========================================================================
    // ENDPOINTS GET (/api/estado, /api/materias, /api/buscar, /api/notas/sync)
    // =========================================================================

    private fun manejarApiEstado(exchange: HttpExchange) {
        val filas = baseDatos.todas()
        val materias = baseDatos.materiasConConteo()
        val pendientesOcr = filas.count { it.ocrEstado.equals("pendiente", ignoreCase = true) }

        val json = JsonEscritor.objeto(
            "total" to filas.size,
            "materias" to materias.map { (nombre, n) ->
                JsonEscritor.ObjetoJson(
                    linkedMapOf(
                        "nombre" to nombre,
                        "n" to n,
                    ),
                )
            },
            "pendientes_ocr" to pendientesOcr,
        )
        enviarJson(exchange, HTTP_OK, json)
    }

    private fun manejarApiMaterias(exchange: HttpExchange, cfg: ConfigConexionDesktop) {
        val ocultas = cfg.materiasOcultas
        val configuradas = cfg.materiasAlias.values
            .map { it.trim() }
            .filter {
                it.isNotEmpty() &&
                    !it.equals("Sin clasificar", ignoreCase = true) &&
                    GestorMateriasPuro.normalizarClave(it) !in ocultas
            }
            .distinct()
            .sorted()

        val usadas = baseDatos.materiasConConteo()
            .map { it.first.trim() }
            .filter {
                it.isNotEmpty() &&
                    !it.equals("Sin clasificar", ignoreCase = true) &&
                    GestorMateriasPuro.normalizarClave(it) !in ocultas
            }

        val orden = LinkedHashSet<String>()
        orden.addAll(configuradas)
        orden.addAll(usadas)

        // Exactamente como `servidor.py`: el primer alias declarado en `[materias]` para cada nombre gana como `corto`.
        val cortosPorNombre = HashMap<String, String>()
        for ((alias, nombre) in cfg.materiasAlias) {
            val nomLimpio = nombre.trim()
            if (nomLimpio.isNotEmpty()) {
                cortosPorNombre.putIfAbsent(nomLimpio, alias)
            }
        }

        val items = orden.map { nombre ->
            JsonEscritor.ObjetoJson(
                linkedMapOf(
                    "nombre" to nombre,
                    "corto" to (cortosPorNombre[nombre] ?: nombre),
                ),
            )
        }
        enviarJson(exchange, HTTP_OK, JsonEscritor.lista(items))
    }

    private fun manejarApiBuscar(
        exchange: HttpExchange,
        cfg: ConfigConexionDesktop,
        consulta: Map<String, List<String>>,
    ) {
        val q = consulta["q"]?.firstOrNull().orEmpty()
        val materia = consulta["materia"]?.firstOrNull().orEmpty()
        val limite = consulta["limite"]?.firstOrNull()?.toIntOrNull()?.coerceIn(1, 500) ?: 200

        val filas = baseDatos.buscar(
            consulta = q,
            materia = materia,
            orden = CriterioOrdenBiblioteca.RECIENTES,
            limite = limite,
        )
        val items = filas.map { nota -> notaAObjetoJson(nota, cfg) }
        enviarJson(exchange, HTTP_OK, JsonEscritor.lista(items))
    }

    private fun notaAObjetoJson(nota: NotaIndexada, cfg: ConfigConexionDesktop): JsonEscritor.ObjetoJson {
        val extracto = nota.extracto.ifBlank { nota.texto.take(180) }
        val kb = (nota.bytes.toDouble() / 1024.0).roundToLong()
        val etiquetas = nota.etiquetas
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        return JsonEscritor.ObjetoJson(
            linkedMapOf(
                "id" to nota.id,
                "ruta" to rutaPublicaPosix(nota.ruta, cfg.raiz),
                "titulo" to nota.titulo,
                "materia" to nota.materia,
                "fecha" to nota.fecha,
                "tipo" to nota.tipo,
                "bytes" to nota.bytes,
                "kb" to kb,
                "huella" to nota.huella,
                "etiquetas" to etiquetas,
                "extracto" to extracto,
                "ocr_estado" to nota.ocrEstado,
                "creado" to nota.creado,
                "actualizado" to nota.actualizado,
                "doc_id" to nota.docId,
                "rol" to nota.rol,
                "ruta_xopp" to if (nota.rutaXopp.isNotBlank()) rutaPublicaPosix(nota.rutaXopp, cfg.raiz) else "",
                "modificado_en" to nota.modificadoEn,
            ),
        )
    }

    private fun manejarApiNotasSync(exchange: HttpExchange, cfg: ConfigConexionDesktop) {
        val notas = baseDatos.notasSincronizables()
        val salida = notas.map { nota ->
            val rutaXoppGuardada = nota.rutaXopp.ifBlank {
                if (nota.tipo.equals("xopp", ignoreCase = true)) nota.ruta else ""
            }
            val rutaXoppRel = if (rutaXoppGuardada.isNotBlank()) {
                rutaPublicaPosix(rutaXoppGuardada, cfg.raiz)
            } else {
                ""
            }
            var huellaXopp = ""
            var mtimeXopp = 0L
            if (rutaXoppGuardada.isNotBlank()) {
                val archivoXopp = resolverArchivoSeguro(rutaXoppGuardada, cfg.raiz)
                if (archivoXopp != null && archivoXopp.isFile) {
                    try {
                        huellaXopp = VigilanteDrive.sha256Archivo(archivoXopp)
                        mtimeXopp = archivoXopp.lastModified()
                    } catch (_: IOException) {
                    }
                }
            }

            JsonEscritor.ObjetoJson(
                linkedMapOf(
                    "doc_id" to nota.docId,
                    "ruta" to rutaPublicaPosix(nota.ruta, cfg.raiz),
                    "ruta_xopp" to rutaXoppRel,
                    "huella_xopp" to huellaXopp,
                    "mtime_xopp" to mtimeXopp,
                    "modificado_en" to nota.modificadoEn.ifBlank { nota.actualizado },
                    "titulo" to nota.titulo,
                    "materia" to nota.materia,
                ),
            )
        }
        enviarJson(exchange, HTTP_OK, JsonEscritor.lista(salida))
    }

    // =========================================================================
    // DESCARGA DE ARCHIVOS: GET /archivo/<id> y GET /archivo/xopp/<doc_id>
    // =========================================================================

    private fun manejarDescargarArchivoPorId(
        exchange: HttpExchange,
        cfg: ConfigConexionDesktop,
        rawPath: String,
        consulta: Map<String, List<String>>,
    ) {
        val segmento = rawPath.removePrefix("/archivo/")
        if (segmento.isEmpty() || '/' in segmento) {
            enviarTexto(exchange, HTTP_BAD_REQUEST, "Id invalido")
            return
        }
        val idNota = segmento.toLongOrNull()
        if (idNota == null) {
            enviarTexto(exchange, HTTP_BAD_REQUEST, "Id invalido")
            return
        }
        val nota = baseDatos.obtenerPorId(idNota)
        if (nota == null) {
            enviarTexto(exchange, HTTP_NOT_FOUND, "Nota no encontrada")
            return
        }
        val archivo = resolverArchivoSeguro(nota.ruta, cfg.raiz)
        if (archivo == null || !archivo.isFile) {
            enviarTexto(exchange, HTTP_NOT_FOUND, "Archivo no disponible")
            return
        }
        servirArchivoConRangos(
            exchange = exchange,
            archivo = archivo,
            descargar = consulta.containsKey("descargar"),
            incluirSha256 = false,
        )
    }

    private fun manejarDescargarXoppPorDocId(
        exchange: HttpExchange,
        cfg: ConfigConexionDesktop,
        rawPath: String,
        consulta: Map<String, List<String>>,
    ) {
        val docIdRaw = rawPath.removePrefix("/archivo/xopp/")
        val docId = decodificarPorcentajeUtf8(docIdRaw).trim()
        if (docId.isEmpty() || '/' in docId || '\\' in docId) {
            enviarTexto(exchange, HTTP_BAD_REQUEST, "doc_id invalido")
            return
        }
        val nota = baseDatos.porDocId(docId)
        if (nota == null) {
            enviarTexto(exchange, HTTP_NOT_FOUND, "Nota no encontrada")
            return
        }
        val rutaXopp = nota.rutaXopp.ifBlank {
            if (nota.tipo.equals("xopp", ignoreCase = true)) nota.ruta else ""
        }
        val archivo = resolverArchivoSeguro(rutaXopp, cfg.raiz)
        if (archivo == null || !archivo.isFile) {
            enviarTexto(exchange, HTTP_NOT_FOUND, "Archivo .xopp no disponible")
            return
        }
        servirArchivoConRangos(
            exchange = exchange,
            archivo = archivo,
            descargar = consulta.containsKey("descargar"),
            incluirSha256 = true,
        )
    }

    private fun servirArchivoConRangos(
        exchange: HttpExchange,
        archivo: File,
        descargar: Boolean,
        incluirSha256: Boolean,
    ) {
        val total = archivo.length()
        val tipo = detectarTipoMime(archivo.name)
        val disposicion = if (descargar) "attachment" else "inline"
        val nombreLimpio = archivo.name.replace("\"", "").replace("\r", "").replace("\n", "")

        val cabeceras = exchange.responseHeaders
        cabeceras.set("Content-Type", tipo)
        cabeceras.set("Accept-Ranges", "bytes")
        cabeceras.set("Content-Disposition", "$disposicion; filename=\"$nombreLimpio\"")
        if (incluirSha256) {
            try {
                val sha = VigilanteDrive.sha256Archivo(archivo)
                cabeceras.set("X-Sha256", sha)
                cabeceras.set("ETag", "\"$sha\"")
            } catch (_: IOException) {
            }
        }

        val rangoHeader = exchange.requestHeaders.getFirst("Range")?.trim().orEmpty()
        var inicio = 0L
        var fin = total - 1L
        var parcial = false

        if (rangoHeader.startsWith("bytes=", ignoreCase = true)) {
            val espec = rangoHeader.substring(6).substringBefore(',').trim()
            val guion = espec.indexOf('-')
            if (guion < 0 || total == 0L) {
                cabeceras.set("Content-Range", "bytes */$total")
                enviarTexto(exchange, HTTP_RANGE_NOT_SATISFIABLE, "Rango invalido")
                return
            }
            val parteInicio = espec.substring(0, guion).trim()
            val parteFin = espec.substring(guion + 1).trim()
            try {
                if (parteInicio.isEmpty()) {
                    val sufijo = parteFin.toLong()
                    if (sufijo <= 0L) throw NumberFormatException()
                    inicio = maxOf(0L, total - sufijo)
                    fin = total - 1L
                } else {
                    inicio = parteInicio.toLong()
                    fin = if (parteFin.isEmpty()) total - 1L else minOf(parteFin.toLong(), total - 1L)
                }
            } catch (_: NumberFormatException) {
                cabeceras.set("Content-Range", "bytes */$total")
                enviarTexto(exchange, HTTP_RANGE_NOT_SATISFIABLE, "Rango invalido")
                return
            }
            if (inicio < 0L || inicio >= total || fin < inicio) {
                cabeceras.set("Content-Range", "bytes */$total")
                enviarTexto(exchange, HTTP_RANGE_NOT_SATISFIABLE, "Rango fuera de limites")
                return
            }
            parcial = true
        }

        if (total == 0L) {
            exchange.sendResponseHeaders(HTTP_OK, -1L)
            return
        }

        val longitud = if (parcial) (fin - inicio + 1L) else total
        if (parcial) {
            cabeceras.set("Content-Range", "bytes $inicio-$fin/$total")
        }
        exchange.sendResponseHeaders(if (parcial) HTTP_PARTIAL_CONTENT else HTTP_OK, longitud)

        RandomAccessFile(archivo, "r").use { raf ->
            raf.seek(inicio)
            val buffer = ByteArray(TAMANO_BLOQUE_IO)
            var restante = longitud
            exchange.responseBody.use { salida ->
                while (restante > 0L) {
                    val pedir = minOf(buffer.size.toLong(), restante).toInt()
                    val leidos = raf.read(buffer, 0, pedir)
                    if (leidos <= 0) break
                    salida.write(buffer, 0, leidos)
                    restante -= leidos.toLong()
                }
            }
        }
    }

    // =========================================================================
    // SUBIDA DE ARCHIVOS DESDE ANDROID: POST /api/subir
    // =========================================================================

    private fun manejarPostSubir(exchange: HttpExchange, cfg: ConfigConexionDesktop) {
        val headers = exchange.requestHeaders
        val nombre = nombreSeguro(decodificarPorcentajeUtf8(headers.getFirst("X-Nombre").orEmpty()))
        val materia = nombreSeguro(decodificarPorcentajeUtf8(headers.getFirst("X-Materia").orEmpty()))
        val docId = nombreSeguro(decodificarPorcentajeUtf8(headers.getFirst("X-Doc-Id").orEmpty()))
        val rol = nombreSeguro(decodificarPorcentajeUtf8(headers.getFirst("X-Rol").orEmpty()))
            .lowercase(Locale.ROOT)
        val modificado = decodificarPorcentajeUtf8(headers.getFirst("X-Modificado").orEmpty()).trim()

        val largo = headers.getFirst("Content-Length")?.trim()?.toLongOrNull() ?: 0L
        if (nombre.isEmpty() || largo <= 0L) {
            enviarTexto(exchange, HTTP_BAD_REQUEST, "Falta nombre o cuerpo")
            return
        }
        if (largo > LIMITE_SUBIDA_BYTES) {
            enviarTexto(exchange, HTTP_PAYLOAD_TOO_LARGE, "Archivo demasiado grande")
            return
        }

        val entradaCanon = cfg.entrada.canonicalFile
        val carpeta = if (materia.isNotEmpty()) File(entradaCanon, materia) else entradaCanon
        val carpetaCanon = carpeta.canonicalFile
        if (!estaDentroOIgual(carpetaCanon, entradaCanon)) {
            enviarTexto(exchange, HTTP_BAD_REQUEST, "Ruta de destino invalida")
            return
        }
        carpetaCanon.mkdirs()

        var archivoFinal = File(carpetaCanon, nombre)
        if (docId.isEmpty()) {
            val (stem, ext) = separarNombreYExtension(nombre)
            var sufijo = 2
            while (archivoFinal.exists()) {
                archivoFinal = File(carpetaCanon, "$stem-$sufijo$ext")
                sufijo++
            }
        }

        // Escribir primero en `.part` único para que el archivador nunca recoja archivos a medias.
        val archivoParcial = File(carpetaCanon, "${archivoFinal.name}.${System.nanoTime()}.part")
        var leidosTotal = 0L
        try {
            FileOutputStream(archivoParcial, false).use { fos ->
                val buffer = ByteArray(TAMANO_BLOQUE_IO)
                var restante = largo
                val cuerpo = exchange.requestBody
                while (restante > 0L) {
                    val pedir = minOf(buffer.size.toLong(), restante).toInt()
                    val n = cuerpo.read(buffer, 0, pedir)
                    if (n <= 0) break
                    fos.write(buffer, 0, n)
                    leidosTotal += n.toLong()
                    restante -= n.toLong()
                }
                fos.flush()
                try {
                    fos.fd.sync()
                } catch (_: Throwable) {
                }
            }

            if (leidosTotal < largo) {
                archivoParcial.delete()
                enviarTexto(exchange, HTTP_BAD_REQUEST, "Subida incompleta")
                return
            }

            // Si viene doc_id, escribir el micro-manifiesto `<archivo>.conexion.json` ANTES de renombrar `.part`.
            if (docId.isNotEmpty()) {
                val manifiesto = File(carpetaCanon, "${archivoFinal.name}$SUFIJO_MANIFIESTO")
                val manifiestoPart = File(carpetaCanon, "${archivoFinal.name}$SUFIJO_MANIFIESTO.${System.nanoTime()}.part")
                val metaJson = JsonEscritor.objeto(
                    "doc_id" to docId,
                    "rol" to rol,
                    "titulo" to quitarExtensionesCuaderno(nombre),
                    "materia" to materia,
                    "modificado" to modificado.ifEmpty { ahoraUtcIso() },
                    "archivo" to archivoFinal.name,
                )
                try {
                    FileOutputStream(manifiestoPart, false).use { fos ->
                        fos.write(metaJson.toByteArray(StandardCharsets.UTF_8))
                        fos.flush()
                        try {
                            fos.fd.sync()
                        } catch (_: Throwable) {
                        }
                    }
                    moverAtomicoReemplazando(manifiestoPart, manifiesto)
                } catch (t: Throwable) {
                    manifiestoPart.delete()
                    throw t
                }
            }

            moverAtomicoReemplazando(archivoParcial, archivoFinal)
        } catch (t: Throwable) {
            archivoParcial.delete()
            throw t
        }

        try {
            onArchivoSubido(archivoFinal)
        } catch (_: Throwable) {
        }

        val respuesta = JsonEscritor.objeto(
            "ok" to true,
            "archivo" to archivoFinal.name,
            "materia" to materia,
            "doc_id" to docId,
            "rol" to rol,
        )
        enviarJson(exchange, HTTP_OK, respuesta)
    }

    // =========================================================================
    // PORTAPAPELES COMPARTIDO: GET/POST /api/portapapeles + GET /api/portapapeles/imagen
    // =========================================================================

    private fun manejarGetPortapapeles(
        exchange: HttpExchange,
        consulta: Map<String, List<String>>,
    ) {
        val papel = portapapeles
        if (papel == null) {
            enviarTexto(exchange, HTTP_NOT_FOUND, "El portapapeles esta desactivado")
            return
        }

        val desde = consulta["desde"]?.firstOrNull()?.toDoubleOrNull()?.toInt() ?: 0
        val esperaSeg = (consulta["espera"]?.firstOrNull()?.toDoubleOrNull() ?: 0.0)
            .coerceIn(0.0, ESPERA_LARGA_SEG)

        var snap = papel.actualTexto()
        if (snap.n <= desde) {
            if (esperaSeg <= 0.0) {
                enviarSinContenido(exchange)
                return
            }
            val nuevo = papel.esperarTexto(desde, (esperaSeg * 1000.0).roundToLong())
            if (nuevo == null) {
                enviarSinContenido(exchange)
                return
            }
            snap = nuevo
        }

        val img = papel.actualImagen()
        val json = JsonEscritor.objeto(
            "n" to snap.n,
            "texto" to snap.texto,
            "origen" to snap.origen,
            "pausado" to snap.pausado,
            "tiene_imagen" to (img != null && img.pngBytes.isNotEmpty() && !snap.pausado),
            "imagen_n" to (img?.n ?: 0),
        )
        enviarJson(exchange, HTTP_OK, json)
    }

    private fun manejarPostPortapapeles(exchange: HttpExchange) {
        val papel = portapapeles
        if (papel == null) {
            enviarTexto(exchange, HTTP_NOT_FOUND, "El portapapeles esta desactivado")
            return
        }

        val contentLength = exchange.requestHeaders.getFirst("Content-Length")?.trim()?.toLongOrNull()
        if (contentLength != null && contentLength > papel.limiteBytesTexto.toLong()) {
            enviarTexto(exchange, HTTP_PAYLOAD_TOO_LARGE, "Demasiado texto")
            return
        }

        val crudo = leerCuerpoAcotado(exchange.requestBody, papel.limiteBytesTexto)
        if (crudo == null) {
            enviarTexto(exchange, HTTP_PAYLOAD_TOO_LARGE, "Demasiado texto")
            return
        }

        val texto = String(crudo, StandardCharsets.UTF_8)
        if (texto.isBlank()) {
            enviarTexto(exchange, HTTP_BAD_REQUEST, "Nada que copiar")
            return
        }
        if (papel.pausado) {
            enviarJson(exchange, HTTP_OK, JsonEscritor.objeto("ok" to false, "pausado" to true))
            return
        }

        val nuevo = papel.recibirTexto(texto, "tableta")
        val nActual = papel.actualTexto().n
        enviarJson(
            exchange,
            HTTP_OK,
            JsonEscritor.objeto(
                "ok" to true,
                "nuevo" to nuevo,
                "n" to nActual,
            ),
        )
    }

    private fun manejarGetPortapapelesImagen(
        exchange: HttpExchange,
        consulta: Map<String, List<String>>,
    ) {
        val papel = portapapeles
        if (papel == null) {
            enviarTexto(exchange, HTTP_NOT_FOUND, "El portapapeles esta desactivado")
            return
        }
        if (papel.pausado) {
            enviarSinContenido(exchange)
            return
        }

        val desde = consulta["desde"]?.firstOrNull()?.toDoubleOrNull()?.toInt() ?: 0
        val esperaSeg = (consulta["espera"]?.firstOrNull()?.toDoubleOrNull() ?: 0.0)
            .coerceIn(0.0, ESPERA_LARGA_SEG)

        var img = papel.actualImagen()
        if (img == null || img.pngBytes.isEmpty() || img.n <= desde) {
            if (esperaSeg <= 0.0) {
                enviarSinContenido(exchange)
                return
            }
            img = papel.esperarImagen(desde, (esperaSeg * 1000.0).roundToLong())
            if (img == null || img.pngBytes.isEmpty() || papel.pausado) {
                enviarSinContenido(exchange)
                return
            }
        }

        val bytes = img.pngBytes
        val cabeceras = exchange.responseHeaders
        cabeceras.set("Content-Type", "image/png")
        cabeceras.set("Cache-Control", "no-store")
        cabeceras.set("X-Portapapeles-N", img.n.toString())
        cabeceras.set("X-Portapapeles-Origen", img.origen)
        if (img.anchoPx > 0) cabeceras.set("X-Imagen-Ancho", img.anchoPx.toString())
        if (img.altoPx > 0) cabeceras.set("X-Imagen-Alto", img.altoPx.toString())
        exchange.sendResponseHeaders(HTTP_OK, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    // =========================================================================
    // ACTUALIZACIÓN DE METADATOS (POST /api/nota/<id>) Y ESTÁTICOS WEB
    // =========================================================================

    private fun manejarPostActualizarNota(exchange: HttpExchange, rawPath: String) {
        val segmento = rawPath.removePrefix("/api/nota/")
        val idNota = if ('/' in segmento) null else segmento.toLongOrNull()
        if (idNota == null) {
            enviarTexto(exchange, HTTP_BAD_REQUEST, "Peticion invalida")
            return
        }
        val crudo = leerCuerpoAcotado(exchange.requestBody, 64 * 1024)
        if (crudo == null) {
            enviarTexto(exchange, HTTP_PAYLOAD_TOO_LARGE, "Peticion demasiado grande")
            return
        }
        val textoJson = String(crudo, StandardCharsets.UTF_8).trim().ifEmpty { "{}" }
        val mapa = JsonLectorPlano.parsearObjeto(textoJson)
        if (mapa == null) {
            enviarTexto(exchange, HTTP_BAD_REQUEST, "Peticion invalida")
            return
        }
        if (baseDatos.obtenerPorId(idNota) == null) {
            enviarTexto(exchange, HTTP_NOT_FOUND, "Nota no encontrada")
            return
        }

        val permitidos = setOf("titulo", "materia", "etiquetas", "fecha")
        val campos = LinkedHashMap<String, String>()
        for ((k, v) in mapa) {
            if (k in permitidos && v != null) {
                campos[k] = v
            }
        }
        if (campos.isNotEmpty()) {
            baseDatos.actualizarMetadatosNota(
                id = idNota,
                titulo = campos["titulo"],
                materia = campos["materia"],
                etiquetas = campos["etiquetas"],
                fecha = campos["fecha"],
            )
        }

        val resp = LinkedHashMap<String, Any?>()
        resp["ok"] = true
        resp.putAll(campos)
        enviarJson(exchange, HTTP_OK, JsonEscritor.objetoMapa(resp))
    }

    private fun servirEstatico(exchange: HttpExchange, nombreArchivo: String, claveCookie: String) {
        val dir = directorioWeb
        val archivo = dir?.let { File(it, nombreArchivo) }
        if (archivo == null || !archivo.isFile) {
            enviarTexto(exchange, HTTP_NOT_FOUND, "No encontrado")
            return
        }
        val bytes = archivo.readBytes()
        val tipo = detectarTipoMime(archivo.name)
        exchange.responseHeaders.set("Content-Type", tipo)
        if (claveCookie.isNotEmpty()) {
            exchange.responseHeaders.set("Set-Cookie", "conexion_k=$claveCookie; Path=/; SameSite=Lax")
        }
        if (bytes.isEmpty()) {
            exchange.sendResponseHeaders(HTTP_OK, -1L)
        } else {
            exchange.sendResponseHeaders(HTTP_OK, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
    }

    // =========================================================================
    // RESPUESTAS HTTP HELPER
    // =========================================================================

    private fun enviarJson(exchange: HttpExchange, estado: Int, json: String) {
        val bytes = json.toByteArray(StandardCharsets.UTF_8)
        exchange.responseHeaders.set("Content-Type", "application/json; charset=utf-8")
        exchange.sendResponseHeaders(estado, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    private fun enviarTexto(exchange: HttpExchange, estado: Int, mensaje: String) {
        val bytes = mensaje.toByteArray(StandardCharsets.UTF_8)
        exchange.responseHeaders.set("Content-Type", "text/plain; charset=utf-8")
        exchange.sendResponseHeaders(estado, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    private fun enviarSinContenido(exchange: HttpExchange) {
        exchange.sendResponseHeaders(HTTP_NO_CONTENT, -1L)
    }

    companion object {
        const val PUERTO_DEFECTO = 8787
        const val LIMITE_SUBIDA_BYTES = 512L * 1024L * 1024L // 512 MB por archivo
        const val SUFIJO_MANIFIESTO = ".conexion.json"
        const val ESPERA_LARGA_SEG = 25.0
        private const val TAMANO_BLOQUE_IO = 64 * 1024

        private const val HTTP_OK = 200
        private const val HTTP_NO_CONTENT = 204
        private const val HTTP_PARTIAL_CONTENT = 206
        private const val HTTP_BAD_REQUEST = 400
        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_NOT_FOUND = 404
        private const val HTTP_METHOD_NOT_ALLOWED = 405
        private const val HTTP_PAYLOAD_TOO_LARGE = 413
        private const val HTTP_RANGE_NOT_SATISFIABLE = 416
        private const val HTTP_INTERNAL_ERROR = 500

        private val FORMATO_ISO_UTC: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'").withZone(ZoneOffset.UTC)

        fun ahoraUtcIso(): String = FORMATO_ISO_UTC.format(Instant.now())

        /** Devuelve la IP LAN saliente de esta máquina (equivalente a `ip_local()` de `servidor.py`). */
        fun ipLocal(): String {
            try {
                DatagramSocket().use { s ->
                    s.connect(InetAddress.getByName("8.8.8.8"), 80)
                    val addr = s.localAddress
                    if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isAnyLocalAddress) {
                        val ip = addr.hostAddress
                        if (!ip.isNullOrBlank()) return ip
                    }
                }
            } catch (_: Throwable) {
            }
            try {
                val ifaces = NetworkInterface.getNetworkInterfaces()
                while (ifaces != null && ifaces.hasMoreElements()) {
                    val iface = ifaces.nextElement()
                    if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
                    val addrs = iface.inetAddresses
                    while (addrs.hasMoreElements()) {
                        val addr = addrs.nextElement()
                        if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                            return addr.hostAddress
                        }
                    }
                }
            } catch (_: Throwable) {
            }
            return "127.0.0.1"
        }

        /** Sanitiza un segmento de nombre o materia (impide traversal fuera de `Entrada/`). */
        internal fun nombreSeguro(bruto: String): String {
            val ultimo = bruto.replace('\\', '/').substringAfterLast('/')
            val sb = StringBuilder(ultimo.length)
            for (ch in ultimo) {
                val imprimible = !Character.isISOControl(ch) && ch != '\u007F'
                if (imprimible && ch !in "<>:\"|?*") {
                    sb.append(ch)
                }
            }
            val limpio = sb.toString().trim(' ', '.')
            return if (limpio.length > 120) limpio.substring(0, 120) else limpio
        }

        /** Quita `.xopp.bg.pdf`, `.xopp` o `.pdf` preservando el título base del cuaderno. */
        internal fun quitarExtensionesCuaderno(nombre: String): String {
            val low = nombre.lowercase(Locale.ROOT)
            return when {
                low.endsWith(".xopp.bg.pdf") -> nombre.dropLast(12)
                low.endsWith(".xopp") -> nombre.dropLast(5)
                low.endsWith(".pdf") -> nombre.dropLast(4)
                else -> {
                    val idx = nombre.lastIndexOf('.')
                    if (idx > 0) nombre.substring(0, idx) else nombre
                }
            }
        }

        /**
         * Resuelve una ruta guardada en SQLite (absoluta como en `VigilanteDrive` o relativa como
         * en `conexion/almacen.py`) garantizando que reside estrictamente dentro de [raiz].
         */
        internal fun resolverArchivoSeguro(rutaGuardada: String, raiz: File): File? {
            if (rutaGuardada.isBlank()) return null
            return try {
                val f = File(rutaGuardada)
                val candidato = if (f.isAbsolute) f else File(raiz, rutaGuardada)
                val canonRaiz = raiz.canonicalFile.toPath()
                val canonArchivo = candidato.canonicalFile.toPath()
                if (canonArchivo.startsWith(canonRaiz) && canonArchivo != canonRaiz && Files.isRegularFile(canonArchivo)) {
                    canonArchivo.toFile()
                } else {
                    null
                }
            } catch (_: Throwable) {
                null
            }
        }

        /** Convierte una ruta de archivo dentro de [raiz] a formato POSIX relativo (`Clases/...`). */
        internal fun rutaPublicaPosix(rutaGuardada: String, raiz: File): String {
            if (rutaGuardada.isBlank()) return ""
            return try {
                val f = File(rutaGuardada)
                val candidato = if (f.isAbsolute) f else File(raiz, rutaGuardada)
                val canonRaiz = raiz.canonicalFile.toPath()
                val canonArchivo = candidato.canonicalFile.toPath()
                if (canonArchivo.startsWith(canonRaiz)) {
                    canonRaiz.relativize(canonArchivo).toString().replace('\\', '/')
                } else {
                    rutaGuardada.replace('\\', '/')
                }
            } catch (_: Throwable) {
                rutaGuardada.replace('\\', '/')
            }
        }

        /**
         * Decodifica secuencias `%XX` UTF-8 preservando signos `+` literales (equivalente exacto a
         * `urllib.parse.unquote` de Python — imprescindible para nombres como `C++ Notas.xopp`).
         */
        internal fun decodificarPorcentajeUtf8(raw: String): String {
            if ('%' !in raw) return raw
            val out = ByteArrayOutputStream(raw.length)
            var i = 0
            while (i < raw.length) {
                val ch = raw[i]
                if (ch == '%' && i + 2 < raw.length) {
                    val hi = hexValor(raw[i + 1])
                    val lo = hexValor(raw[i + 2])
                    if (hi >= 0 && lo >= 0) {
                        out.write((hi shl 4) or lo)
                        i += 3
                        continue
                    }
                }
                val bytesChar = ch.toString().toByteArray(StandardCharsets.UTF_8)
                out.write(bytesChar)
                i++
            }
            return String(out.toByteArray(), StandardCharsets.UTF_8)
        }

        /** Parsea query string (`?a=1&b=hola+mundo`) decodificando `+` como espacio y `%XX` UTF-8. */
        internal fun parsearQuery(rawQuery: String?): Map<String, List<String>> {
            if (rawQuery.isNullOrEmpty()) return emptyMap()
            val mapa = LinkedHashMap<String, MutableList<String>>()
            for (par in rawQuery.split('&')) {
                if (par.isEmpty()) continue
                val eq = par.indexOf('=')
                val claveRaw = if (eq >= 0) par.substring(0, eq) else par
                val valorRaw = if (eq >= 0) par.substring(eq + 1) else ""
                val clave = decodificarPorcentajeUtf8(claveRaw.replace('+', ' '))
                val valor = decodificarPorcentajeUtf8(valorRaw.replace('+', ' '))
                mapa.getOrPut(clave) { ArrayList(1) }.add(valor)
            }
            return mapa
        }

        private fun hexValor(c: Char): Int = when (c) {
            in '0'..'9' -> c - '0'
            in 'a'..'f' -> c - 'a' + 10
            in 'A'..'F' -> c - 'A' + 10
            else -> -1
        }

        private fun clavesIguales(recibida: String, esperada: String): Boolean {
            if (recibida.isEmpty() || esperada.isEmpty()) return false
            return MessageDigest.isEqual(
                recibida.toByteArray(StandardCharsets.UTF_8),
                esperada.toByteArray(StandardCharsets.UTF_8),
            )
        }

        private fun estaDentroOIgual(candidato: File, base: File): Boolean {
            val pCand = candidato.canonicalFile.toPath()
            val pBase = base.canonicalFile.toPath()
            return pCand.startsWith(pBase)
        }

        private fun separarNombreYExtension(nombre: String): Pair<String, String> {
            val idx = nombre.lastIndexOf('.')
            return if (idx > 0) {
                nombre.substring(0, idx) to nombre.substring(idx)
            } else {
                nombre to ""
            }
        }

        @Throws(IOException::class)
        private fun moverAtomicoReemplazando(origen: File, destino: File) {
            try {
                Files.move(
                    origen.toPath(),
                    destino.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(origen.toPath(), destino.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        }

        private fun leerCuerpoAcotado(input: InputStream, limiteBytes: Int): ByteArray? {
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                total += n
                if (total > limiteBytes) return null
                out.write(buf, 0, n)
            }
            return out.toByteArray()
        }

        internal fun detectarTipoMime(nombreArchivo: String): String {
            val ext = nombreArchivo.substringAfterLast('.', "").lowercase(Locale.ROOT)
            return when (ext) {
                "html", "htm" -> "text/html; charset=utf-8"
                "css" -> "text/css; charset=utf-8"
                "js" -> "application/javascript; charset=utf-8"
                "json" -> "application/json; charset=utf-8"
                "txt", "md" -> "text/plain; charset=utf-8"
                "pdf" -> "application/pdf"
                "xopp" -> "application/x-xopp"
                "png" -> "image/png"
                "jpg", "jpeg" -> "image/jpeg"
                "webp" -> "image/webp"
                "gif" -> "image/gif"
                "bmp" -> "image/bmp"
                "svg" -> "image/svg+xml"
                "mp3" -> "audio/mpeg"
                "m4a", "aac" -> "audio/mp4"
                "wav" -> "audio/wav"
                "ogg", "opus" -> "audio/ogg"
                else -> "application/octet-stream"
            }
        }

        private fun localizarDirectorioWebPorDefecto(): File? {
            var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
            repeat(3) {
                val cand = dir?.let { File(it, "web") }
                if (cand != null && File(cand, "visor.html").isFile) return cand
                dir = dir?.parentFile
            }
            return null
        }
    }
}

private fun sha256Bytes(datos: ByteArray): String {
    val dig = MessageDigest.getInstance("SHA-256").digest(datos)
    return dig.joinToString("") { "%02x".format(it) }
}

/** Serializador JSON RFC 8259 mínimo (0 dependencias externas, UTF-8 estricto). */
internal object JsonEscritor {
    class ObjetoJson(val campos: Map<String, Any?>)

    fun objeto(vararg pares: Pair<String, Any?>): String {
        val mapa = LinkedHashMap<String, Any?>(pares.size)
        for ((k, v) in pares) mapa[k] = v
        return objetoMapa(mapa)
    }

    fun objetoMapa(campos: Map<String, Any?>): String {
        val sb = StringBuilder(128)
        escribirObjeto(sb, campos)
        return sb.toString()
    }

    fun lista(elementos: List<Any?>): String {
        val sb = StringBuilder(256)
        escribirLista(sb, elementos)
        return sb.toString()
    }

    private fun escribirValor(sb: StringBuilder, valor: Any?) {
        when (valor) {
            null -> sb.append("null")
            is String -> escribirString(sb, valor)
            is Boolean -> sb.append(if (valor) "true" else "false")
            is Int, is Long, is Short, is Byte -> sb.append(valor.toString())
            is Double -> if (valor.isFinite()) sb.append(valor.toString()) else sb.append("null")
            is Float -> if (valor.isFinite()) sb.append(valor.toString()) else sb.append("null")
            is ObjetoJson -> escribirObjeto(sb, valor.campos)
            is Map<*, *> -> {
                val mapa = LinkedHashMap<String, Any?>()
                for ((k, v) in valor) {
                    if (k != null) mapa[k.toString()] = v
                }
                escribirObjeto(sb, mapa)
            }
            is Iterable<*> -> escribirLista(sb, valor)
            else -> escribirString(sb, valor.toString())
        }
    }

    private fun escribirObjeto(sb: StringBuilder, campos: Map<String, Any?>) {
        sb.append('{')
        var primero = true
        for ((k, v) in campos) {
            if (!primero) sb.append(',')
            primero = false
            escribirString(sb, k)
            sb.append(':')
            escribirValor(sb, v)
        }
        sb.append('}')
    }

    private fun escribirLista(sb: StringBuilder, elementos: Iterable<Any?>) {
        sb.append('[')
        var primero = true
        for (el in elementos) {
            if (!primero) sb.append(',')
            primero = false
            escribirValor(sb, el)
        }
        sb.append(']')
    }

    private fun escribirString(sb: StringBuilder, s: String) {
        sb.append('"')
        for (ch in s) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch.code < 0x20) {
                    sb.append(String.format(Locale.US, "\\u%04x", ch.code))
                } else {
                    sb.append(ch)
                }
            }
        }
        sb.append('"')
    }
}

/** Parser mínimo de objeto JSON plano (`{"clave": "valor", ...}`) para `POST /api/nota/<id>`. */
internal object JsonLectorPlano {
    fun parsearObjeto(json: String): Map<String, String?>? {
        val p = Parser(json)
        p.saltarEspacios()
        if (!p.consumir('{')) return null
        val resultado = LinkedHashMap<String, String?>()
        p.saltarEspacios()
        if (p.consumir('}')) {
            p.saltarEspacios()
            return if (p.fin()) resultado else null
        }
        while (true) {
            p.saltarEspacios()
            val clave = p.leerString() ?: return null
            p.saltarEspacios()
            if (!p.consumir(':')) return null
            p.saltarEspacios()
            val valor = p.leerValorEscalar() ?: return null
            resultado[clave] = if (valor === VALOR_NULL) null else valor as String
            p.saltarEspacios()
            when {
                p.consumir(',') -> continue
                p.consumir('}') -> {
                    p.saltarEspacios()
                    return if (p.fin()) resultado else null
                }
                else -> return null
            }
        }
    }

    private val VALOR_NULL = Any()

    private class Parser(private val s: String) {
        private var pos = 0

        fun fin(): Boolean = pos >= s.length

        fun saltarEspacios() {
            while (pos < s.length && s[pos] in " \t\r\n") pos++
        }

        fun consumir(ch: Char): Boolean {
            if (pos < s.length && s[pos] == ch) {
                pos++
                return true
            }
            return false
        }

        fun leerString(): String? {
            if (!consumir('"')) return null
            val sb = StringBuilder()
            while (pos < s.length) {
                val ch = s[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= s.length) return null
                        when (val esc = s[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > s.length) return null
                                val code = s.substring(pos, pos + 4).toIntOrNull(16) ?: return null
                                sb.append(code.toChar())
                                pos += 4
                            }
                            else -> return null
                        }
                    }
                    else -> {
                        if (ch.code < 0x20) return null
                        sb.append(ch)
                    }
                }
            }
            return null
        }

        fun leerValorEscalar(): Any? {
            if (pos >= s.length) return null
            return when (s[pos]) {
                '"' -> leerString()
                't' -> if (s.startsWith("true", pos)) {
                    pos += 4; "true"
                } else null
                'f' -> if (s.startsWith("false", pos)) {
                    pos += 5; "false"
                } else null
                'n' -> if (s.startsWith("null", pos)) {
                    pos += 4; VALOR_NULL
                } else null
                '-', in '0'..'9' -> {
                    val inicio = pos
                    if (s[pos] == '-') pos++
                    var digitos = 0
                    while (pos < s.length && s[pos] in '0'..'9') {
                        pos++; digitos++
                    }
                    if (digitos == 0) return null
                    if (pos < s.length && s[pos] == '.') {
                        pos++
                        var frac = 0
                        while (pos < s.length && s[pos] in '0'..'9') {
                            pos++; frac++
                        }
                        if (frac == 0) return null
                    }
                    if (pos < s.length && (s[pos] == 'e' || s[pos] == 'E')) {
                        pos++
                        if (pos < s.length && (s[pos] == '+' || s[pos] == '-')) pos++
                        var exp = 0
                        while (pos < s.length && s[pos] in '0'..'9') {
                            pos++; exp++
                        }
                        if (exp == 0) return null
                    }
                    s.substring(inicio, pos)
                }
                else -> null
            }
        }
    }
}
