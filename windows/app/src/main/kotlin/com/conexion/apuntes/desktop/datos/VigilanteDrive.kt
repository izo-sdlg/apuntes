package com.conexion.apuntes.desktop.datos

import com.conexion.apuntes.desktop.documento.RenderizadorPdfDesktop
import com.conexion.apuntes.desktop.documento.RenderizadorPreviewDesktop
import com.conexion.apuntes.documento.CodecXopp
import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.FondoPagina
import com.conexion.apuntes.documento.GeneradorIds
import org.jetbrains.skia.EncodedImageFormat
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.InetAddress
import java.nio.file.AccessDeniedException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.ClosedWatchServiceException
import java.nio.file.FileSystems
import java.nio.file.FileSystemException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.StandardWatchEventKinds
import java.nio.file.WatchKey
import java.nio.file.WatchService
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Evento emitido por [VigilanteDrive] tras el debounce de `1.5 s` sobre Google Drive. */
sealed class EventoDrive {
    data class ArchivoActualizado(
        val archivo: File,
        val sha256: String,
        val nota: NotaIndexada? = null,
    ) : EventoDrive()

    data class ArchivoEliminado(val archivo: File) : EventoDrive()

    data class EscaneoInicialCompletado(val totalIndexados: Int) : EventoDrive()

    data class ErrorVigilancia(val mensaje: String) : EventoDrive()
}

/** Resultado de evaluar si un archivo remoto en Drive cambió respecto a [sha256Base]. */
sealed class EstadoConcurrenciaDrive {
    data class SinCambioRemoto(val sha256Actual: String?) : EstadoConcurrenciaDrive()
    data class CambioRemotoLimpio(val sha256Remoto: String) : EstadoConcurrenciaDrive()
    data class ConflictoSimultaneo(val sha256Remoto: String) : EstadoConcurrenciaDrive()
}

/** Resultado del guardado atómico anti-conflicto en Drive (`W4.3`). */
sealed class ResultadoGuardadoDrive {
    data class GuardadoLimpio(
        val archivo: File,
        val nuevoSha256: String,
        val archivoBgPdf: File? = null,
    ) : ResultadoGuardadoDrive()

    data class RequiereRecargaRemota(
        val archivo: File,
        val sha256Remoto: String,
        val mensaje: String = "Actualizado desde otro dispositivo",
    ) : ResultadoGuardadoDrive()

    data class GuardadoComoConflicto(
        val archivoOriginalRemoto: File,
        val archivoConflictoLocal: File,
        val sha256Remoto: String,
        val sha256Conflicto: String,
        val archivoBgPdfConflicto: File? = null,
        val mensaje: String,
    ) : ResultadoGuardadoDrive()
}

/**
 * Estrategia de movimiento de archivo (inyectable en pruebas para simular `AccessDeniedException`
 * transitorios de Google Drive for Desktop).
 */
fun interface MovedorArchivoDrive {
    @Throws(IOException::class)
    fun mover(origen: Path, destino: Path)
}

/**
 * Vigilante y motor de sincronización segura con Google Drive para escritorio (`W4.3`):
 *
 * 1. **`WatchService` recursivo sobre `<Drive>\Mi unidad\Apuntes\Clases\`** con debounce de
 *    `1.5 s` para no disparar recargas a mitad de descarga/subida de Drive.
 * 2. **Escritura atómica compatible con Drive:** escribe primero en
 *    `%LOCALAPPDATA%\Apuntes\staging\<doc_id>.tmp`, ejecuta `fsync` (`fd.sync()`), y mueve al
 *    destino final con reintento corto ante `AccessDeniedException` / `FileSystemException` de Drive.
 * 3. **Control optimista de conflictos por SHA-256:**
 *    - `sha256Actual == sha256Base` → reemplaza limpiamente.
 *    - `sha256Actual != sha256Base` y sin cambios locales → indica recarga remota limpia.
 *    - `sha256Actual != sha256Base` y con cambios locales → **NUNCA sobreescribe**; guarda
 *      `<Título> (conflicto <Equipo> YYYY-MM-DD HH-mm).xopp` en la misma carpeta y avisa.
 */
class VigilanteDrive(
    val raizClases: File,
    val directorioStaging: File,
    val baseDatos: BaseDatosDesktop? = null,
    val debounceMs: Long = DEBOUNCE_DEFECTO_MS,
    val intervaloReescaneoFallbackMs: Long = 0L,
    val nombreEquipo: String = obtenerNombreEquipoSeguro(),
    private val movedor: MovedorArchivoDrive = MOVEDOR_DEFECTO,
    private val onEvento: (EventoDrive) -> Unit = {},
) : Closeable {

    private val activo = AtomicBoolean(false)
    private val keysPorDirectorio = ConcurrentHashMap<WatchKey, Path>()
    private val directoriosRegistrados = ConcurrentHashMap.newKeySet<String>()
    private val tareasDebounce = ConcurrentHashMap<String, ScheduledFuture<*>>()
    private val escriturasPropias = ConcurrentHashMap<String, RegistroEscrituraPropia>()
    private val estadoArchivosObservados = ConcurrentHashMap<String, EstadoStatArchivo>()

    private var watchService: WatchService? = null
    private var hiloVigilante: Thread? = null
    private var scheduler: ScheduledExecutorService? = null
    private var tareaFallback: ScheduledFuture<*>? = null

    private data class RegistroEscrituraPropia(
        val sha256: String,
        val expiraMs: Long,
    )

    private data class EstadoStatArchivo(
        val archivo: File,
        val bytes: Long,
        val lastModified: Long,
    )

    // --- Ciclo de vida de vigilancia (`WatchService` + debounce 1.5 s) ---

    fun iniciar(escanearAlInicio: Boolean = true) {
        if (!activo.compareAndSet(false, true)) return
        directorioStaging.mkdirs()
        if (!raizClases.exists()) {
            raizClases.mkdirs()
        }

        val exec = Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "apuntes-drive-debounce").apply { isDaemon = true }
        }
        scheduler = exec

        if (escanearAlInicio) {
            exec.submit {
                try {
                    val total = escanearEIndexarTodo()
                    onEvento(EventoDrive.EscaneoInicialCompletado(total))
                } catch (t: Throwable) {
                    onEvento(EventoDrive.ErrorVigilancia("Error en escaneo inicial: ${t.message}"))
                }
            }
        }

        try {
            val ws = FileSystems.getDefault().newWatchService()
            watchService = ws
            registrarArbolRecursivo(raizClases.toPath(), ws)

            val hilo = Thread({ bucleWatch(ws) }, "apuntes-drive-watch").apply {
                isDaemon = true
                start()
            }
            hiloVigilante = hilo

            if (intervaloReescaneoFallbackMs > 0L) {
                tareaFallback = exec.scheduleWithFixedDelay(
                    {
                        if (activo.get()) {
                            try {
                                reconciliarCambiosEnDisco()
                            } catch (_: Throwable) {
                            }
                        }
                    },
                    intervaloReescaneoFallbackMs,
                    intervaloReescaneoFallbackMs,
                    TimeUnit.MILLISECONDS,
                )
            }
        } catch (t: Throwable) {
            onEvento(EventoDrive.ErrorVigilancia("No se pudo iniciar WatchService en ${raizClases.absolutePath}: ${t.message}"))
        }
    }

    fun detener() {
        if (!activo.compareAndSet(true, false)) return
        tareaFallback?.cancel(false)
        tareaFallback = null
        tareasDebounce.values.forEach { it.cancel(false) }
        tareasDebounce.clear()
        try {
            watchService?.close()
        } catch (_: Throwable) {
        }
        watchService = null
        hiloVigilante?.interrupt()
        hiloVigilante = null
        scheduler?.shutdownNow()
        scheduler = null
        keysPorDirectorio.clear()
        directoriosRegistrados.clear()
        estadoArchivosObservados.clear()
    }

    override fun close() = detener()

    private fun registrarArbolRecursivo(raiz: Path, ws: WatchService) {
        if (!Files.isDirectory(raiz)) return
        try {
            Files.walkFileTree(
                raiz,
                object : SimpleFileVisitor<Path>() {
                    override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                        registrarDirectorio(dir, ws)
                        return FileVisitResult.CONTINUE
                    }

                    override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult =
                        FileVisitResult.CONTINUE
                },
            )
        } catch (_: Throwable) {
        }
    }

    private fun registrarDirectorio(dir: Path, ws: WatchService) {
        try {
            if (!Files.isDirectory(dir)) return
            val norm = rutaNormalizada(dir.toFile())
            if (!directoriosRegistrados.add(norm)) return
            val key = dir.register(
                ws,
                StandardWatchEventKinds.ENTRY_CREATE,
                StandardWatchEventKinds.ENTRY_MODIFY,
                StandardWatchEventKinds.ENTRY_DELETE,
            )
            keysPorDirectorio[key] = dir
        } catch (_: Throwable) {
        }
    }

    private fun bucleWatch(ws: WatchService) {
        while (activo.get()) {
            val key = try {
                ws.take()
            } catch (_: InterruptedException) {
                break
            } catch (_: ClosedWatchServiceException) {
                break
            } catch (_: Throwable) {
                break
            }

            val dir = keysPorDirectorio[key]
            if (dir != null) {
                for (event in key.pollEvents()) {
                    val kind = event.kind()
                    if (kind == StandardWatchEventKinds.OVERFLOW) {
                        programarReescaneoGlobal()
                        continue
                    }
                    @Suppress("UNCHECKED_CAST")
                    val nombreRel = (event.context() as? Path) ?: continue
                    val rutaCompleta = dir.resolve(nombreRel)
                    val archivo = rutaCompleta.toFile()

                    if (kind == StandardWatchEventKinds.ENTRY_CREATE && Files.isDirectory(rutaCompleta)) {
                        registrarArbolRecursivo(rutaCompleta, ws)
                        // Indexar todo el subárbol recién creado (ej. Materia/2026-12/nota.xopp sincronizado por Drive)
                        archivo.walkTopDown()
                            .filter { it.isFile && esArchivoSincronizable(it) }
                            .forEach { hijo ->
                                programarDebounceArchivo(hijo, eliminado = false)
                            }
                        continue
                    }

                    if (!esArchivoSincronizable(archivo)) continue
                    programarDebounceArchivo(
                        archivo = archivo,
                        eliminado = (kind == StandardWatchEventKinds.ENTRY_DELETE),
                    )
                }
            }

            val valida = key.reset()
            if (!valida) {
                val removido = keysPorDirectorio.remove(key)
                if (removido != null) {
                    directoriosRegistrados.remove(rutaNormalizada(removido.toFile()))
                }
            }
        }
    }

    private fun programarReescaneoGlobal() {
        val exec = scheduler ?: return
        val clave = "__GLOBAL_RESCAN__"
        tareasDebounce[clave]?.cancel(false)
        tareasDebounce[clave] = exec.schedule(
            {
                tareasDebounce.remove(clave)
                if (activo.get()) {
                    try {
                        escanearEIndexarTodo()
                    } catch (_: Throwable) {
                    }
                }
            },
            debounceMs,
            TimeUnit.MILLISECONDS,
        )
    }

    private fun programarDebounceArchivo(archivo: File, eliminado: Boolean) {
        val exec = scheduler ?: return
        val clave = rutaNormalizada(archivo)
        tareasDebounce[clave]?.cancel(false)
        tareasDebounce[clave] = exec.schedule(
            {
                tareasDebounce.remove(clave)
                if (!activo.get()) return@schedule
                procesarCambioEstabilizado(archivo, eliminado)
            },
            debounceMs,
            TimeUnit.MILLISECONDS,
        )
    }

    private fun procesarCambioEstabilizado(archivo: File, fueEventoEliminado: Boolean) {
        val claveNorm = rutaNormalizada(archivo)
        if (fueEventoEliminado || !archivo.isFile) {
            if (!archivo.exists()) {
                estadoArchivosObservados.remove(claveNorm)
                baseDatos?.eliminarPorRuta(archivo.absolutePath)
                onEvento(EventoDrive.ArchivoEliminado(archivo))
            }
            return
        }

        val sha = try {
            sha256Archivo(archivo)
        } catch (_: Throwable) {
            // Archivo temporalmente bloqueado por Google Drive -> reintentar tras un ciclo de debounce
            programarDebounceArchivo(archivo, eliminado = false)
            return
        }

        estadoArchivosObservados[claveNorm] = EstadoStatArchivo(archivo, archivo.length(), archivo.lastModified())

        // Suprimir eco inmediato de nuestras propias escrituras atómicas
        if (esEcoEscrituraPropia(archivo, sha)) {
            return
        }

        val nota = indexarArchivoEnBd(archivo, sha)
        onEvento(EventoDrive.ArchivoActualizado(archivo, sha, nota))
    }

    // --- Escaneo e indexación local en BaseDatosDesktop ---

    /**
     * Reconciliación liviana de metadatos (`length` + `lastModified`) para sistemas virtuales como
     * Google Drive for Desktop (`G:\Mi unidad\`) donde Windows `ReadDirectoryChangesW` puede omitir
     * eventos de archivos/subcarpetas descargados desde otro dispositivo.
     * Solo calcula SHA-256 e indexa archivos realmente nuevos o modificados y emite [EventoDrive].
     */
    fun reconciliarCambiosEnDisco(): Int {
        if (!raizClases.isDirectory) return 0
        val ws = watchService
        val vistosEnEstaPasada = HashSet<String>()
        var cambios = 0

        raizClases.walkTopDown().forEach { entry ->
            if (entry.isDirectory) {
                if (ws != null) {
                    registrarDirectorio(entry.toPath(), ws)
                }
                return@forEach
            }
            if (!entry.isFile || !esArchivoSincronizable(entry)) return@forEach

            val clave = rutaNormalizada(entry)
            vistosEnEstaPasada.add(clave)
            val len = entry.length()
            val mtime = entry.lastModified()
            if (len <= 0L) return@forEach

            val previo = estadoArchivosObservados[clave]
            if (previo != null && previo.bytes == len && previo.lastModified == mtime) {
                return@forEach
            }

            val sha = try {
                sha256Archivo(entry)
            } catch (_: Throwable) {
                // Archivo temporalmente bloqueado por Google Drive -> se reintentará en la próxima pasada
                return@forEach
            }

            estadoArchivosObservados[clave] = EstadoStatArchivo(entry, len, mtime)
            if (esEcoEscrituraPropia(entry, sha)) {
                return@forEach
            }

            val nota = indexarArchivoEnBd(entry, sha)
            if (nota != null) {
                cambios++
                onEvento(EventoDrive.ArchivoActualizado(entry, sha, nota))
            }
        }

        // Detectar eliminaciones remotas no notificadas por WatchService
        val eliminados = ArrayList<Pair<String, File>>()
        for ((clave, stat) in estadoArchivosObservados) {
            if (clave !in vistosEnEstaPasada && !stat.archivo.exists()) {
                eliminados.add(clave to stat.archivo)
            }
        }
        for ((clave, archivoElim) in eliminados) {
            estadoArchivosObservados.remove(clave)
            val esPdf = archivoElim.name.endsWith(".pdf", ignoreCase = true) &&
                !archivoElim.name.endsWith(".xopp.bg.pdf", ignoreCase = true)
            val xoppHermanoExiste = esPdf &&
                File(archivoElim.parentFile, "${archivoElim.nameWithoutExtension}.xopp").isFile
            if (xoppHermanoExiste) {
                baseDatos?.eliminarPdfIndependientePorRuta(archivoElim.absolutePath)
            } else {
                baseDatos?.eliminarPorRuta(archivoElim.absolutePath)
            }
            cambios++
            onEvento(EventoDrive.ArchivoEliminado(archivoElim))
        }
        return cambios
    }

    /** Recorre `<raizClases>` y sincroniza todos los `.xopp` / `.pdf` válidos en [baseDatos]. */
    fun escanearEIndexarTodo(): Int {
        if (!raizClases.isDirectory) return 0
        val ws = watchService
        var count = 0
        val vistos = HashSet<String>()
        raizClases.walkTopDown().forEach { entry ->
            if (entry.isDirectory) {
                if (ws != null) registrarDirectorio(entry.toPath(), ws)
                return@forEach
            }
            if (!entry.isFile || !esArchivoSincronizable(entry)) return@forEach
            val clave = rutaNormalizada(entry)
            vistos.add(clave)
            try {
                val nota = indexarArchivoEnBd(entry, shaPrecalculado = null)
                estadoArchivosObservados[clave] = EstadoStatArchivo(entry, entry.length(), entry.lastModified())
                if (nota != null) count++
            } catch (_: Throwable) {
            }
        }
        estadoArchivosObservados.keys.retainAll(vistos)
        baseDatos?.depurarInexistentes()
        return count
    }

    /** Indexa un archivo `.xopp` o `.pdf` individual en [baseDatos] extrayendo metadatos y miniatura local. */
    fun indexarArchivoEnBd(archivo: File, shaPrecalculado: String? = null): NotaIndexada? {
        val bd = baseDatos ?: return null
        if (!archivo.isFile || archivo.length() <= 0L) return null

        val nombreLower = archivo.name.lowercase(Locale.ROOT)
        val esXopp = nombreLower.endsWith(".xopp")
        val esPdf = nombreLower.endsWith(".pdf") && !nombreLower.endsWith(".xopp.bg.pdf")
        if (!esXopp && !esPdf) return null

        // Si ya existe un `.xopp` hermano en la misma carpeta, limpiar solo filas PDF independientes
        // (sin borrar nunca una fila unificada que ya vincula `.pdf` + `ruta_xopp` por `doc_id`).
        if (esPdf) {
            val xoppHermano = File(archivo.parentFile, "${archivo.nameWithoutExtension}.xopp")
            if (xoppHermano.isFile) {
                bd.eliminarPdfIndependientePorRuta(archivo.absolutePath)
                return null
            }
        } else if (esXopp) {
            val pdfHermano = File(archivo.parentFile, "${archivo.nameWithoutExtension}.pdf")
            if (pdfHermano.isFile) {
                bd.eliminarPdfIndependientePorRuta(pdfHermano.absolutePath)
            }
        }

        val sha = shaPrecalculado ?: sha256Archivo(archivo)
        val existente = bd.porRuta(archivo.absolutePath)
        val mtimeMs = archivo.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis()
        val tienePreviewValido = existente != null &&
            existente.rutaPreview.isNotBlank() &&
            File(existente.rutaPreview).let { it.isFile && it.length() > 0L }
        val huellaCoincide = existente != null && (
            (existente.huella == sha && existente.bytes == archivo.length()) ||
                (esXopp && existente.sha256Base == sha && existente.rutaXopp.equals(archivo.absolutePath, ignoreCase = true))
            )
        if (huellaCoincide && tienePreviewValido) {
            return existente
        }

        val materia = inferirMateriaDesdeRuta(archivo, raizClases)
        val fechaIso = Instant.ofEpochMilli(mtimeMs)
            .atZone(ZoneOffset.UTC)
            .toLocalDate()
            .toString()

        var titulo = limpiarPrefijoFechaArchivo(archivo.nameWithoutExtension)
        var paginas = 1
        var estiloPapel = if (esPdf) "pdf" else "graph"
        var tienePdfFondo = esPdf
        var rutaPreview = existente?.rutaPreview?.takeIf { File(it).isFile } ?: ""
        val docId = existente?.docId?.takeIf { it.isNotBlank() } ?: GeneradorIds.generarDocId()

        if (esXopp) {
            try {
                val doc = CodecXopp.leerArchivo(archivo, docId = docId, tituloPorDefecto = titulo)
                if (doc.titulo.isNotBlank()) titulo = doc.titulo
                paginas = doc.cantidadPaginas.coerceAtLeast(1)
                val primerFondo = doc.paginas.firstOrNull()?.fondo
                tienePdfFondo = doc.paginas.any { it.fondo is FondoPagina.Pdf }
                estiloPapel = when (primerFondo) {
                    is FondoPagina.Pdf -> "pdf"
                    is FondoPagina.Solido -> primerFondo.estilo.valorXopp
                    else -> "plain"
                }
                val prevBytes = doc.previewPng ?: RenderizadorPreviewDesktop.generarPreviewPng(
                    documento = doc,
                    anchoMaxPx = 380,
                    archivoXoppReferencia = archivo,
                )
                if (prevBytes != null && prevBytes.isNotEmpty()) {
                    rutaPreview = bd.guardarMiniaturaLocal(docId, prevBytes).absolutePath
                }
            } catch (_: Throwable) {
            }
        } else if (esPdf) {
            try {
                val resumen = RenderizadorPdfDesktop.inspeccionarPdf(archivo)
                paginas = resumen.totalPaginas.coerceAtLeast(1)
                if (rutaPreview.isBlank() || existente?.huella != sha) {
                    val p1 = resumen.paginas.firstOrNull()
                    if (p1 != null) {
                        val escala = 380f / maxOf(p1.widthPt, p1.heightPt, 1f)
                        val wPx = maxOf(64, (p1.widthPt * escala).toInt())
                        val hPx = maxOf(64, (p1.heightPt * escala).toInt())
                        val imgPdf = RenderizadorPdfDesktop.renderizarPaginaCompleta(
                            archivoPdf = archivo,
                            pageNo = 1,
                            anchoPx = wPx,
                            altoPx = hPx,
                            modoNoche = false,
                        )
                        if (imgPdf != null) {
                            try {
                                val pngBytes = imgPdf.encodeToData(EncodedImageFormat.PNG)?.bytes
                                if (pngBytes != null && pngBytes.isNotEmpty()) {
                                    rutaPreview = bd.guardarMiniaturaLocal(docId, pngBytes).absolutePath
                                }
                            } finally {
                                imgPdf.close()
                            }
                        }
                    }
                }
            } catch (_: Throwable) {
            }
        }

        val conservaPdfPrincipal = esXopp &&
            existente != null &&
            existente.ruta.endsWith(".pdf", ignoreCase = true) &&
            !existente.ruta.equals(archivo.absolutePath, ignoreCase = true) &&
            File(existente.ruta).isFile

        val archivoPrincipal = if (conservaPdfPrincipal) File(existente!!.ruta) else archivo
        val nota = NotaIndexada(
            id = existente?.id ?: 0L,
            docId = docId,
            ruta = archivoPrincipal.absolutePath,
            rutaXopp = if (esXopp) archivo.absolutePath else "",
            titulo = titulo,
            materia = materia,
            fecha = existente?.fecha?.takeIf { it.isNotBlank() } ?: fechaIso,
            tipo = if (conservaPdfPrincipal) "pdf" else if (esXopp) "xopp" else "pdf",
            bytes = archivoPrincipal.length(),
            huella = if (conservaPdfPrincipal) existente!!.huella.ifBlank { sha } else sha,
            sha256Base = sha,
            etiquetas = existente?.etiquetas.orEmpty(),
            texto = existente?.texto.orEmpty(),
            ocrEstado = existente?.ocrEstado?.takeIf { it.isNotBlank() } ?: if (esXopp) "hecho" else "ok",
            rol = existente?.rol.orEmpty(),
            paginas = paginas,
            estiloPapel = estiloPapel,
            tienePdfFondo = tienePdfFondo,
            rutaPreview = rutaPreview,
            estadoSync = "ok",
            modificadoEn = existente?.modificadoEn.orEmpty(),
            modificadoMs = mtimeMs,
        )
        val idGuardado = bd.upsertNota(nota)
        return nota.copy(id = idGuardado)
    }

    // --- Guardado atómico vía staging + fsync + reintento Drive + Control Optimista SHA-256 ---

    /**
     * Guarda [documento] en [destinoXopp] cumpliendo las 3 reglas anti-corrupción de `W4.3`:
     * - **Sin conflicto** (`sha256Actual == sha256Base` o archivo nuevo): staging + `fsync` + move con reintentos.
     * - **Cambio remoto limpio** (`sha256Actual != sha256Base` y `!hayCambiosLocales`): NO sobreescribe; pide recarga.
     * - **Conflicto offline simultáneo** (`sha256Actual != sha256Base` y `hayCambiosLocales`): NUNCA sobreescribe;
     *   guarda copia `<Título> (conflicto <Equipo> YYYY-MM-DD HH-mm).xopp` (y su `.bg.pdf` si aplica).
     */
    @Throws(IOException::class)
    fun guardarCuadernoSeguro(
        documento: Documento,
        destinoXopp: File,
        sha256Base: String?,
        hayCambiosLocales: Boolean,
        archivoBgPdfOrigen: File? = null,
        ahora: LocalDateTime = LocalDateTime.now(),
    ): ResultadoGuardadoDrive {
        val concurrencia = evaluarConcurrencia(destinoXopp, sha256Base, hayCambiosLocales)

        return when (concurrencia) {
            is EstadoConcurrenciaDrive.CambioRemotoLimpio -> {
                ResultadoGuardadoDrive.RequiereRecargaRemota(
                    archivo = destinoXopp,
                    sha256Remoto = concurrencia.sha256Remoto,
                )
            }

            is EstadoConcurrenciaDrive.ConflictoSimultaneo -> {
                val archivoConflicto = construirArchivoConflicto(
                    archivoOriginal = destinoXopp,
                    tituloDocumento = documento.titulo,
                    nombreEquipo = nombreEquipo,
                    ahora = ahora,
                )
                val bgConflicto = copiarSidecarPdfSiAplica(
                    documento = documento,
                    destinoXopp = archivoConflicto,
                    archivoBgPdfOrigen = archivoBgPdfOrigen,
                )
                val shaConflicto = escribirDocumentoAtomicoViaStaging(documento, archivoConflicto)
                registrarEscrituraPropia(archivoConflicto, shaConflicto)
                indexarArchivoEnBd(archivoConflicto, shaConflicto)

                ResultadoGuardadoDrive.GuardadoComoConflicto(
                    archivoOriginalRemoto = destinoXopp,
                    archivoConflictoLocal = archivoConflicto,
                    sha256Remoto = concurrencia.sha256Remoto,
                    sha256Conflicto = shaConflicto,
                    archivoBgPdfConflicto = bgConflicto,
                    mensaje = "Conflicto detectado en Drive: tu versión se guardó como ${archivoConflicto.name}",
                )
            }

            is EstadoConcurrenciaDrive.SinCambioRemoto -> {
                val bgFinal = copiarSidecarPdfSiAplica(
                    documento = documento,
                    destinoXopp = destinoXopp,
                    archivoBgPdfOrigen = archivoBgPdfOrigen,
                )
                val nuevoSha = escribirDocumentoAtomicoViaStaging(documento, destinoXopp)
                registrarEscrituraPropia(destinoXopp, nuevoSha)
                indexarArchivoEnBd(destinoXopp, nuevoSha)

                ResultadoGuardadoDrive.GuardadoLimpio(
                    archivo = destinoXopp,
                    nuevoSha256 = nuevoSha,
                    archivoBgPdf = bgFinal,
                )
            }
        }
    }

    /**
     * Escribe bytes arbitrarios (`.xopp`, `.pdf` exportado, etc.) mediante
     * `%LOCALAPPDATA%\Apuntes\staging\<doc_id>.tmp` + `fsync` + `Files.move` con reintento ante
     * `AccessDeniedException` de Google Drive. Devuelve el SHA-256 escrito.
     */
    @Throws(IOException::class)
    fun escribirBytesAtomicoViaStaging(
        docId: String,
        destino: File,
        escribirContenido: (FileOutputStream) -> Unit,
    ): String {
        directorioStaging.mkdirs()
        destino.parentFile?.mkdirs()

        val idSeguro = docId.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "doc" }
        val archivoStaging = File(directorioStaging, "${idSeguro}_${System.nanoTime()}.tmp")
        try {
            FileOutputStream(archivoStaging, false).use { fos ->
                escribirContenido(fos)
                fos.flush()
                try {
                    fos.fd.sync()
                } catch (_: Throwable) {
                }
            }
            val sha = sha256Archivo(archivoStaging)
            moverConReintentos(archivoStaging.toPath(), destino.toPath())
            registrarEscrituraPropia(destino, sha)
            return sha
        } catch (t: Throwable) {
            archivoStaging.delete()
            if (t is IOException) throw t
            throw IOException("Error en guardado atómico hacia ${destino.name}: ${t.message}", t)
        }
    }

    @Throws(IOException::class)
    private fun escribirDocumentoAtomicoViaStaging(documento: Documento, destinoXopp: File): String =
        escribirBytesAtomicoViaStaging(documento.docId, destinoXopp) { fos ->
            BufferedOutputStream(fos, 32 * 1024).use { bos ->
                CodecXopp.escribir(documento, bos)
                bos.flush()
            }
        }

    @Throws(IOException::class)
    private fun copiarSidecarPdfSiAplica(
        documento: Documento,
        destinoXopp: File,
        archivoBgPdfOrigen: File?,
    ): File? {
        if (documento.paginas.none { it.fondo is FondoPagina.Pdf }) return null
        val origen = archivoBgPdfOrigen?.takeIf { it.isFile && it.length() > 0L } ?: return null
        val destinoBg = File(
            destinoXopp.parentFile ?: File("."),
            "${destinoXopp.name}.${CodecXopp.FILENAME_PDF_ATTACH}",
        )
        if (mismoArchivo(origen, destinoBg)) return destinoBg
        RenderizadorPdfDesktop.cerrarArchivo(destinoBg)
        escribirBytesAtomicoViaStaging("${documento.docId}_bgpdf", destinoBg) { fos ->
            FileInputStream(origen).use { fis ->
                fis.copyTo(fos, bufferSize = 64 * 1024)
            }
        }
        return destinoBg
    }

    @Throws(IOException::class)
    private fun moverConReintentos(origen: Path, destino: Path) {
        val pausasMs = longArrayOf(60L, 140L, 260L, 420L, 650L)
        var ultimoError: IOException? = null
        for (intento in 0..pausasMs.size) {
            try {
                movedor.mover(origen, destino)
                return
            } catch (e: AccessDeniedException) {
                ultimoError = e
            } catch (e: FileSystemException) {
                ultimoError = e
            } catch (e: IOException) {
                ultimoError = e
            }
            if (intento < pausasMs.size) {
                try {
                    Thread.sleep(pausasMs[intento])
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    break
                }
            }
        }
        throw ultimoError ?: IOException("No se pudo mover ${origen.fileName} a $destino tras reintentos")
    }

    private fun registrarEscrituraPropia(archivo: File, sha256: String) {
        val ahora = System.currentTimeMillis()
        val key = rutaNormalizada(archivo)
        if (archivo.isFile) {
            estadoArchivosObservados[key] = EstadoStatArchivo(archivo, archivo.length(), archivo.lastModified())
        }
        escriturasPropias[key] = RegistroEscrituraPropia(
            sha256 = sha256,
            expiraMs = ahora + maxOf(4_000L, debounceMs * 3L),
        )
        // Limpieza oportunista de entradas expiradas
        if (escriturasPropias.size > 64) {
            escriturasPropias.entries.removeIf { it.value.expiraMs < ahora }
        }
    }

    private fun esEcoEscrituraPropia(archivo: File, shaActual: String): Boolean {
        val key = rutaNormalizada(archivo)
        val reg = escriturasPropias[key] ?: return false
        val ahora = System.currentTimeMillis()
        if (ahora > reg.expiraMs) {
            escriturasPropias.remove(key)
            return false
        }
        return reg.sha256 == shaActual
    }

    companion object {
        const val DEBOUNCE_DEFECTO_MS = 1_500L
        const val NOMBRE_DIR_STAGING = "staging"

        private val FORMATO_CONFLICTO: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH-mm", Locale.ROOT)

        private val EXTENSIONES_IGNORADAS = setOf(
            ".tmp", ".crdownload", ".part", ".partial", ".ds_store", ".driveupload", ".lock",
        )

        val MOVEDOR_DEFECTO = MovedorArchivoDrive { origen, destino ->
            try {
                Files.move(
                    origen,
                    destino,
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(origen, destino, StandardCopyOption.REPLACE_EXISTING)
            }
        }

        fun directorioStagingPorDefecto(dirDatosApp: File): File = File(dirDatosApp, NOMBRE_DIR_STAGING)

        /** Evalúa los 3 casos de concurrencia optimista por SHA-256 antes de sobrescribir Drive. */
        fun evaluarConcurrencia(
            archivoDestino: File,
            sha256Base: String?,
            hayCambiosLocales: Boolean,
        ): EstadoConcurrenciaDrive {
            if (!archivoDestino.isFile) {
                return EstadoConcurrenciaDrive.SinCambioRemoto(null)
            }
            val shaActual = sha256Archivo(archivoDestino)
            if (sha256Base.isNullOrBlank() || shaActual.equals(sha256Base, ignoreCase = true)) {
                return EstadoConcurrenciaDrive.SinCambioRemoto(shaActual)
            }
            return if (hayCambiosLocales) {
                EstadoConcurrenciaDrive.ConflictoSimultaneo(shaActual)
            } else {
                EstadoConcurrenciaDrive.CambioRemotoLimpio(shaActual)
            }
        }

        /**
         * Construye la ruta de copia segura `<Título> (conflicto <Equipo> YYYY-MM-DD HH-mm).xopp`
         * garantizando nombre válido en Windows y evitando colisiones con sufijo `-2`, `-3`, ...
         */
        fun construirArchivoConflicto(
            archivoOriginal: File,
            tituloDocumento: String,
            nombreEquipo: String = obtenerNombreEquipoSeguro(),
            ahora: LocalDateTime = LocalDateTime.now(),
        ): File {
            val carpeta = archivoOriginal.parentFile ?: File(".")
            val baseTitulo = limpiarNombreArchivo(
                tituloDocumento.ifBlank { archivoOriginal.nameWithoutExtension }.ifBlank { "apunte" },
            )
            val equipoLimpio = limpiarNombreArchivo(nombreEquipo).ifBlank { "PC" }
            val sello = FORMATO_CONFLICTO.format(ahora)
            val ext = if (archivoOriginal.extension.isNotBlank()) ".${archivoOriginal.extension}" else ".xopp"

            var candidato = File(carpeta, "$baseTitulo (conflicto $equipoLimpio $sello)$ext")
            var n = 2
            while (candidato.exists()) {
                candidato = File(carpeta, "$baseTitulo (conflicto $equipoLimpio $sello)-$n$ext")
                n++
            }
            return candidato
        }

        /** Calcula el SHA-256 hexadecimal en streaming (64 KB buffer) de [archivo]. */
        @Throws(IOException::class)
        fun sha256Archivo(archivo: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(64 * 1024)
            BufferedInputStream(FileInputStream(archivo), buf.size).use { bis ->
                while (true) {
                    val leidos = bis.read(buf)
                    if (leidos <= 0) break
                    md.update(buf, 0, leidos)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }

        fun obtenerNombreEquipoSeguro(): String {
            val env = System.getenv("COMPUTERNAME")?.takeIf { it.isNotBlank() }
                ?: System.getenv("HOSTNAME")?.takeIf { it.isNotBlank() }
                ?: try {
                    InetAddress.getLocalHost().hostName
                } catch (_: Throwable) {
                    "PC"
                }
            return limpiarNombreArchivo(env).take(24).ifBlank { "PC" }
        }

        internal fun esArchivoSincronizable(archivo: File): Boolean {
            val nombre = archivo.name
            if (nombre.isBlank() || nombre.startsWith(".") || nombre.startsWith("~$")) return false
            val low = nombre.lowercase(Locale.ROOT)
            if (low.endsWith(".conexion.json") || low.endsWith(".xopp.bg.pdf")) return false
            if (EXTENSIONES_IGNORADAS.any { low.endsWith(it) }) return false
            return low.endsWith(".xopp") || low.endsWith(".pdf")
        }

        internal fun inferirMateriaDesdeRuta(archivo: File, raizClases: File): String {
            return try {
                val rel = raizClases.toPath().toAbsolutePath().normalize()
                    .relativize(archivo.toPath().toAbsolutePath().normalize())
                if (rel.nameCount >= 2) {
                    rel.getName(0).toString().trim().ifBlank { "Sin clasificar" }
                } else {
                    "Sin clasificar"
                }
            } catch (_: Throwable) {
                "Sin clasificar"
            }
        }

        private val REGEX_PREFIJO_FECHA = Regex("^\\d{4}-\\d{2}-\\d{2}[_\\-\\s]+")

        internal fun limpiarPrefijoFechaArchivo(nombreSinExt: String): String {
            val sinPrefijo = REGEX_PREFIJO_FECHA.replaceFirst(nombreSinExt.trim(), "").trim()
            return sinPrefijo.ifBlank { nombreSinExt.trim() }
        }

        private fun limpiarNombreArchivo(s: String): String =
            s.replace(Regex("[<>:\"/\\\\|?*\\x00-\\x1F]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim(' ', '.')

        private fun rutaNormalizada(archivo: File): String = try {
            archivo.canonicalPath.lowercase(Locale.ROOT)
        } catch (_: Throwable) {
            archivo.absolutePath.lowercase(Locale.ROOT)
        }

        private fun mismoArchivo(a: File, b: File): Boolean = rutaNormalizada(a) == rutaNormalizada(b)
    }
}
