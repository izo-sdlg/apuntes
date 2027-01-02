package com.conexion.apuntes.desktop.datos

import com.conexion.apuntes.datos.GestorMateriasPuro
import com.conexion.apuntes.datos.ManifiestoSincronizacionDrive
import com.conexion.apuntes.datos.PropietarioArchivadorDrive
import com.conexion.apuntes.desktop.documento.RenderizadorPdfDesktop
import com.conexion.apuntes.desktop.documento.RenderizadorPreviewDesktop
import com.conexion.apuntes.desktop.red.JsonLectorPlano
import com.conexion.apuntes.desktop.red.ServidorLocalDesktop
import com.conexion.apuntes.documento.CodecXopp
import com.conexion.apuntes.documento.FondoPagina
import com.conexion.apuntes.documento.GeneradorIds
import com.conexion.apuntes.motor.UtilAudioXopp
import org.jetbrains.skia.EncodedImageFormat
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.AccessDeniedException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** Resumen de una pasada de [ArchivadorBandejas]. */
data class ResumenArchivado(
    val archivadas: Int = 0,
    val duplicadas: Int = 0,
    val omitidas: Int = 0,
) {
    val huboCambios: Boolean get() = archivadas > 0 || duplicadas > 0
}

/** Metadatos del micro-manifiesto `<archivo>.conexion.json` emitido por Android / `:8787`. */
data class ManifiestoSubida(
    val docId: String,
    val rol: String = "",
    val titulo: String = "",
    val materia: String = "",
    val modificado: String = "",
    val archivo: String = "",
)

/** Resultado de deducir `(materia, fechaIso, titulo)` a partir del nombre y carpeta en bandeja. */
data class ResultadoAnalisisArchivo(
    val materia: String,
    val fechaIso: String,
    val titulo: String,
)

/**
 * Archivador automático de bandejas (`Entrada/` y `Apuntes-tableta/`) para Apuntes Windows (`W5.3`):
 *
 * 100% equivalente a `conexion/ingesta.py`, respetando estrictamente la regla de archivador único:
 * - Si `config.archivar == false` (ej. Lenovo IdeaPad 5 2-en-1), **no toca ningún archivo** en las
 *   bandejas (devuelve resumen vacío y no programa barridos).
 * - Si `config.archivar == true` (PC principal):
 *   1. Recoge lotes de `Entrada/` (subidos por Wi-Fi `:8787`) y `Apuntes-tableta/` (subidos directo
 *      a Google Drive desde Android), esperando a que el archivo sea estable.
 *   2. Ordena `.xopp` antes que `.pdf` y `.xopp.bg.pdf` para emparejarlos en una sola vuelta.
 *   3. Para artefactos con micro-manifiesto `.conexion.json` (`doc_id`): actualiza en sitio en
 *      `Clases/<Materia>/<YYYY-MM>/<fecha>_<titulo>.*` (**0 duplicados**, **0 copias `-2`**),
 *      migrando `.xopp` + `.pdf` + `.xopp.bg.pdf` si cambia el título o la materia y eliminando
 *      el `.conexion.json` al concluir.
 *   4. Para archivos clásicos sin `doc_id`: deduplica por SHA-256 moviendo repetidos a `_Duplicados/`,
 *      deduce materia/fecha/título y archiva limpiamente.
 *   5. Limpia manifiestos huérfanos y subcarpetas vacías de profundidad >= 2 (conservando siempre los
 *      buzones de primer nivel por materia).
 */
class ArchivadorBandejas(
    private val proveedorConfig: () -> ConfigConexionDesktop,
    private val baseDatos: BaseDatosDesktop,
    private val esperaEstableMs: Long = ESPERA_ESTABLE_DEFECTO_MS,
    private val intervaloSondeoMs: Long = INTERVALO_SONDEO_DEFECTO_MS,
    private val nombreEquipo: String = VigilanteDrive.obtenerNombreEquipoSeguro(),
    private val ttlLeaseArchivadorMs: Long = ManifiestoSincronizacionDrive.TTL_LEASE_ARCHIVADOR_MS,
    private val relojMs: () -> Long = System::currentTimeMillis,
    private val proveedorMateriasOcultas: () -> Set<String> = { emptySet() },
    private val onConflictoArchivador: (equipoPropietario: String?) -> Unit = {},
    private val onArchivadoCompletado: (ResumenArchivado) -> Unit = {},
) : Closeable {

    constructor(
        config: ConfigConexionDesktop,
        baseDatos: BaseDatosDesktop,
        esperaEstableMs: Long = ESPERA_ESTABLE_DEFECTO_MS,
        intervaloSondeoMs: Long = INTERVALO_SONDEO_DEFECTO_MS,
        onArchivadoCompletado: (ResumenArchivado) -> Unit = {},
    ) : this(
        proveedorConfig = { config },
        baseDatos = baseDatos,
        esperaEstableMs = esperaEstableMs,
        intervaloSondeoMs = intervaloSondeoMs,
        onArchivadoCompletado = onArchivadoCompletado,
    )

    private val lockEjecucion = ReentrantLock()
    private val activo = AtomicBoolean(false)
    private var scheduler: ScheduledExecutorService? = null
    private var tareaPeriodica: ScheduledFuture<*>? = null
    private var tareaInmediata: ScheduledFuture<*>? = null
    @Volatile
    private var ultimoRefreshLeaseMs: Long = 0L
    @Volatile
    var equipoPropietarioEnConflicto: String? = null
        private set

    val enMarcha: Boolean get() = activo.get()

    /** Arranca el vigilante periódico de bandejas (inactivo si `archivar = false`). */
    fun iniciar() {
        if (!activo.compareAndSet(false, true)) return
        val exec = Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "apuntes-archivador-bandejas").apply { isDaemon = true }
        }
        scheduler = exec

        if (intervaloSondeoMs > 0L) {
            tareaPeriodica = exec.scheduleWithFixedDelay(
                {
                    if (activo.get() && proveedorConfig().archivar) {
                        try {
                            archivarAhora()
                        } catch (_: Throwable) {
                        }
                    }
                },
                1_200L,
                intervaloSondeoMs,
                TimeUnit.MILLISECONDS,
            )
        }
    }

    /** Programa una pasada rápida tras recibir un archivo por `POST /api/subir` (con debounce corto). */
    fun solicitarArchivadoPronto(retardoMs: Long = 350L) {
        if (!activo.get() || !proveedorConfig().archivar) return
        val exec = scheduler ?: return
        synchronized(this) {
            tareaInmediata?.cancel(false)
            tareaInmediata = exec.schedule(
                {
                    if (activo.get() && proveedorConfig().archivar) {
                        try {
                            archivarAhora()
                        } catch (_: Throwable) {
                        }
                    }
                },
                retardoMs.coerceAtLeast(50L),
                TimeUnit.MILLISECONDS,
            )
        }
    }

    fun detener() {
        if (!activo.compareAndSet(true, false)) return
        tareaPeriodica?.cancel(false)
        tareaPeriodica = null
        synchronized(this) {
            tareaInmediata?.cancel(false)
            tareaInmediata = null
        }
        scheduler?.shutdownNow()
        scheduler = null
        marcarPropietarioInactivoSiEsMio(borrarEquipo = false)
    }

    override fun close() = detener()

    /** Reclama explícitamente la propiedad del archivador en Drive (cuando el usuario activa el rol). */
    fun reclamarPropiedadArchivadorAhora() = lockEjecucion.withLock {
        val cfg = proveedorConfig()
        val ahora = relojMs()
        escribirPropietarioArchivador(
            cfg.raiz,
            PropietarioArchivadorDrive(equipo = nombreEquipo, activo = true, actualizadoUtc = ahora),
        )
        ultimoRefreshLeaseMs = ahora
        actualizarConflictoArchivador(null)
    }

    /** Libera la propiedad del archivador en Drive si pertenece a este equipo (al cambiar a Lector/Editor). */
    fun liberarPropiedadArchivadorSiEsMia() = lockEjecucion.withLock {
        marcarPropietarioInactivoSiEsMio(borrarEquipo = true)
        actualizarConflictoArchivador(null)
    }

    private fun archivoPropietario(raiz: File): File =
        File(raiz, ManifiestoSincronizacionDrive.ARCHIVO_ARCHIVADOR_PROPIETARIO)

    private fun leerPropietarioArchivador(raiz: File): PropietarioArchivadorDrive? {
        val f = archivoPropietario(raiz)
        if (!f.isFile) return null
        return try {
            ManifiestoSincronizacionDrive.decodificarPropietarioArchivadorJson(
                f.readText(StandardCharsets.UTF_8),
            )
        } catch (_: Throwable) {
            null
        }
    }

    private fun escribirPropietarioArchivador(raiz: File, prop: PropietarioArchivadorDrive) {
        try {
            val destino = archivoPropietario(raiz)
            destino.parentFile?.mkdirs()
            val tmp = File(destino.parentFile ?: raiz, ".archivador_propietario.tmp")
            tmp.writeText(
                ManifiestoSincronizacionDrive.codificarPropietarioArchivadorJson(prop),
                StandardCharsets.UTF_8,
            )
            moverReemplazandoSeguro(tmp, destino)
        } catch (_: Throwable) {
        }
    }

    private fun marcarPropietarioInactivoSiEsMio(borrarEquipo: Boolean) {
        val cfg = proveedorConfig()
        val actual = leerPropietarioArchivador(cfg.raiz) ?: return
        if (actual.equipo.equals(nombreEquipo, ignoreCase = true)) {
            escribirPropietarioArchivador(
                cfg.raiz,
                PropietarioArchivadorDrive(
                    equipo = if (borrarEquipo) "" else nombreEquipo,
                    activo = false,
                    actualizadoUtc = relojMs(),
                ),
            )
        }
    }

    private fun actualizarConflictoArchivador(otroEquipo: String?) {
        val prev = equipoPropietarioEnConflicto
        equipoPropietarioEnConflicto = otroEquipo
        if (prev != otroEquipo) {
            try {
                onConflictoArchivador(otroEquipo)
            } catch (_: Throwable) {
            }
        }
    }

    /**
     * Comprueba el lease `.archivador_propietario.json` en Drive antes de tocar bandejas:
     * si otro equipo distinto está archivando activamente, pausa este archivador y devuelve `false`.
     */
    private fun asegurarPropiedadArchivador(cfg: ConfigConexionDesktop): Boolean {
        val ahora = relojMs()
        val existente = leerPropietarioArchivador(cfg.raiz)
        if (ManifiestoSincronizacionDrive.estaArchivadorOcupadoPorOtro(
                propietario = existente,
                miEquipo = nombreEquipo,
                ahoraMs = ahora,
                ttlMs = ttlLeaseArchivadorMs,
            )
        ) {
            actualizarConflictoArchivador(existente?.equipo?.takeIf { it.isNotBlank() } ?: "otro equipo")
            return false
        }
        actualizarConflictoArchivador(null)
        val debeRefrescar = existente == null ||
            !existente.activo ||
            !existente.equipo.equals(nombreEquipo, ignoreCase = true) ||
            (ahora - ultimoRefreshLeaseMs) >= INTERVALO_REFRESH_LEASE_MS
        if (debeRefrescar) {
            escribirPropietarioArchivador(
                cfg.raiz,
                PropietarioArchivadorDrive(
                    equipo = nombreEquipo,
                    activo = true,
                    actualizadoUtc = ahora,
                ),
            )
            ultimoRefreshLeaseMs = ahora
        }
        return true
    }

    /** Resuelve una materia evitando colisiones de Drive `*(1)` y evitando resucitar materias ocultas. */
    private fun resolverMateriaSeguraParaArchivar(
        bruta: String,
        cfg: ConfigConexionDesktop,
    ): String {
        val sinColision = ManifiestoSincronizacionDrive.quitarSufijoColisionDrive(bruta)
        if (sinColision.isBlank() || GestorMateriasPuro.esNombreReservado(sinColision)) {
            return "Sin clasificar"
        }
        val esGeneralExplicita = cfg.materiasAlias.any { (k, v) ->
            k.equals("general", ignoreCase = true) || v.equals("general", ignoreCase = true)
        }
        if (sinColision.equals("General", ignoreCase = true) && !esGeneralExplicita) {
            return "Sin clasificar"
        }
        val ocultas = ManifiestoSincronizacionDrive.expandirOcultasConAliases(
            cfg.materiasOcultas + proveedorMateriasOcultas(),
        )
        val kNorm = GestorMateriasPuro.normalizarClave(sinColision)
        val kCanon = ManifiestoSincronizacionDrive.claveCanonicaMateria(sinColision)
        if (kNorm in ocultas || kCanon in ocultas) {
            return "Sin clasificar"
        }
        val desdeAlias = canonica(sinColision, cfg.materiasAlias)
        val kAliasNorm = GestorMateriasPuro.normalizarClave(desdeAlias)
        val kAliasCanon = ManifiestoSincronizacionDrive.claveCanonicaMateria(desdeAlias)
        if (kAliasNorm in ocultas || kAliasCanon in ocultas) {
            return "Sin clasificar"
        }
        // Si no había alias explícito en conexion.toml, preferir nombre legible de fábrica (calc -> Cálculo II)
        if (desdeAlias.equals(sinColision, ignoreCase = true)) {
            ManifiestoSincronizacionDrive.nombreFabricaParaAlias(sinColision)?.let { return it }
        }
        return desdeAlias.ifBlank { "Sin clasificar" }
    }

    /**
     * Ejecuta una pasada síncrona sobre todas las bandejas configuradas (`Entrada/` y `Apuntes-tableta/`).
     * Respeta de forma absoluta `config.archivar` y el lease de propietario único en Drive (`F5.A6`).
     */
    fun archivarAhora(esperaMs: Long = esperaEstableMs): ResumenArchivado = lockEjecucion.withLock {
        val cfg = proveedorConfig()
        if (!cfg.archivar) {
            actualizarConflictoArchivador(null)
            return ResumenArchivado()
        }
        if (!asegurarPropiedadArchivador(cfg)) {
            return ResumenArchivado()
        }

        var archivadas = 0
        var duplicadas = 0
        var omitidas = 0

        for ((bandeja, ruta) in candidatos(cfg)) {
            if (!ruta.isFile) {
                // Pudo haber sido movido ya como `.xopp.bg.pdf` hermano del `.xopp` recién archivado.
                continue
            }
            try {
                if (!esEstable(ruta, esperaMs)) {
                    omitidas++
                    continue
                }

                val meta = leerManifiesto(ruta)
                if (meta != null) {
                    val archivado = ingerirConDocId(cfg, bandeja, ruta, meta)
                    if (archivado) archivadas++ else omitidas++
                    continue
                }

                // Ignorar `.xopp.bg.pdf` sin manifiesto; para audios `.m4a` sueltos sin manifiesto,
                // buscar si algún `.xopp` en `Clases/` ya los referencia por `fn="..."` (`F5.A11`).
                if (esBgPdf(ruta) || UtilAudioXopp.esArchivoAudioSoportado(ruta.name)) {
                    if (esBgPdf(ruta)) {
                        val xoppHermano = File(ruta.parentFile, ruta.name.dropLast(7))
                        if (!xoppHermano.exists()) {
                            omitidas++
                        }
                    } else {
                        val carpetasRef = buscarCarpetasDeXoppQueReferencianAudio(cfg, ruta.name)
                        if (carpetasRef.isNotEmpty()) {
                            val nombreLimpio = UtilAudioXopp.limpiarNombreArchivoAudio(ruta.name) ?: ruta.name
                            archivarAudioEnCarpetasDestino(ruta, nombreLimpio, carpetasRef)
                            archivadas++
                        } else {
                            omitidas++
                        }
                    }
                    continue
                }

                val hh = VigilanteDrive.sha256Archivo(ruta)
                val previaHuella = baseDatos.porHuella(hh)
                if (previaHuella != null && existeArchivoRegistrado(previaHuella.ruta, cfg.raiz)) {
                    cfg.duplicados.mkdirs()
                    val destDup = resolverUnicoEnCarpeta(cfg.duplicados, ruta.name)
                    moverReemplazandoSeguro(ruta, destDup)
                    duplicadas++
                    continue
                }

                val analisisCrudo = analizar(ruta, bandeja, cfg.materiasAlias)
                val analisis = analisisCrudo.copy(
                    materia = resolverMateriaSeguraParaArchivar(analisisCrudo.materia, cfg),
                )
                val ext = extensionConPunto(ruta.name)
                val destinoFinal = resolverDestino(
                    cfg = cfg,
                    materia = analisis.materia,
                    fecha = analisis.fechaIso,
                    titulo = analisis.titulo,
                    extConPunto = ext,
                    permitirReemplazo = false,
                )
                val bgHermano = if (ext.equals(".xopp", ignoreCase = true)) bgPdfDeXopp(ruta) else null

                moverReemplazandoSeguro(ruta, destinoFinal)
                if (bgHermano != null && bgHermano.isFile) {
                    moverReemplazandoSeguro(bgHermano, bgPdfDeXopp(destinoFinal))
                }

                registrarArchivoSinDocId(cfg, destinoFinal, analisis, hh)
                archivadas++
            } catch (_: IOException) {
                omitidas++
            } catch (_: SecurityException) {
                omitidas++
            }
        }

        // Limpiar manifiestos huérfanos y subcarpetas vacías (conservando buzones de primer nivel)
        for (bandeja in cfg.bandejas) {
            if (!bandeja.isDirectory) continue
            bandeja.walkTopDown()
                .filter { it.isFile && esManifiesto(it) }
                .forEach { m ->
                    val nombreObjetivo = m.name.dropLast(SUFIJO_MANIFIESTO.length)
                    val objetivo = File(m.parentFile, nombreObjetivo)
                    // Respetar manifiestos recién llegados (< 20 s) cuyo .xopp todavía está subiendo/sincronizando
                    val edadMs = relojMs() - m.lastModified()
                    if (!objetivo.exists() && edadMs > 20_000L) {
                        m.delete()
                    }
                }
            limpiarDirectoriosVacios(bandeja)
        }

        val resumen = ResumenArchivado(
            archivadas = archivadas,
            duplicadas = duplicadas,
            omitidas = omitidas,
        )
        if (resumen.huboCambios) {
            try {
                onArchivadoCompletado(resumen)
            } catch (_: Throwable) {
            }
        }
        return resumen
    }

    // =========================================================================
    // INGESTA POR DOC_ID (ACTUALIZACIÓN EN SITIO SIN DUPLICADOS)
    // =========================================================================

    @Throws(IOException::class)
    private fun ingerirConDocId(
        cfg: ConfigConexionDesktop,
        bandeja: File,
        ruta: File,
        meta: ManifiestoSubida,
    ): Boolean {
        val docId = meta.docId.trim()
        val rol = meta.rol.trim().lowercase(Locale.ROOT).ifEmpty {
            when {
                esBgPdf(ruta) -> "bgpdf"
                ruta.name.endsWith(".xopp", ignoreCase = true) -> "xopp"
                ruta.name.endsWith(".pdf", ignoreCase = true) -> "pdf"
                UtilAudioXopp.esArchivoAudioSoportado(ruta.name) -> "audio"
                else -> ""
            }
        }
        val esAudio = rol == "audio" || rol.startsWith("audio:") || UtilAudioXopp.esArchivoAudioSoportado(ruta.name)
        val modificado = meta.modificado.trim()
        val analisis = analizar(ruta, bandeja, cfg.materiasAlias)

        val materia = if (meta.materia.isNotBlank()) {
            resolverMateriaSeguraParaArchivar(meta.materia, cfg)
        } else {
            resolverMateriaSeguraParaArchivar(analisis.materia, cfg)
        }
        val titulo = if (meta.titulo.isNotBlank()) {
            pulir(meta.titulo).ifBlank { analisis.titulo }
        } else {
            analisis.titulo
        }

        val previaPorDocId = baseDatos.porDocId(docId)
        val previa = previaPorDocId ?: buscarNotaEquivalenteEnClases(cfg, titulo, materia, meta.materia)
        val fecha = previa?.fecha?.takeIf { it.isNotBlank() }
            ?: fechaDesdeModificado(modificado, analisis.fechaIso)

        val carpetaExistenteXopp = previa?.let { resolverArchivoExistente(it.rutaXopp, cfg.raiz)?.parentFile }
            ?.takeIf { it.isDirectory && previaPorDocId == null }
        val carpetaDest = carpetaExistenteXopp
            ?: File(File(cfg.apuntes, seguro(materia)), fecha.take(7)).apply { mkdirs() }
        val materiaFinal = if (carpetaExistenteXopp != null && !previa?.materia.isNullOrBlank()) {
            previa!!.materia
        } else {
            materia
        }
        val stemDest = "${fecha}_${seguro(titulo)}"

        // Si llegó un `bgpdf` suelto antes que el `.xopp`, esperar a la siguiente vuelta para emparejarlo
        if (rol == "bgpdf" && previa == null) {
            val xoppHermano = File(ruta.parentFile, ruta.name.dropLast(7))
            if (xoppHermano.exists()) {
                return false
            }
            val edadMs = System.currentTimeMillis() - ruta.lastModified()
            if (edadMs in 0L..2_999L) {
                return false
            }
        }

        val manifiestoArchivo = rutaManifiestoDe(ruta)

        // --- CASO AUDIO (`F5.A10` / `F5.A11`): archivar `.m4a` junto al `.xopp` exacto conservando `fn` ---
        if (esAudio) {
            val nombreAudio = UtilAudioXopp.limpiarNombreArchivoAudio(meta.archivo.trim().ifBlank { ruta.name })
                ?: ruta.name
            val carpetasPorRefXml = buscarCarpetasDeXoppQueReferencianAudio(cfg, nombreAudio)
            val carpetaPrevia = previa?.let { resolverArchivoExistente(it.rutaXopp, cfg.raiz)?.parentFile }
                ?.takeIf { it.isDirectory }
            val destinosAudio = LinkedHashSet<File>().apply {
                addAll(carpetasPorRefXml)
                if (isEmpty() && carpetaPrevia != null) add(carpetaPrevia)
            }

            if (destinosAudio.isEmpty()) {
                // Si llegó antes que el `.xopp` del mismo lote, esperar a la siguiente vuelta para emparejarlo
                val hayXoppHermanoEnBandeja = ruta.parentFile?.listFiles()?.any {
                    it.isFile && it.name.endsWith(".xopp", ignoreCase = true)
                } == true
                val edadMs = relojMs() - ruta.lastModified()
                if (hayXoppHermanoEnBandeja || edadMs in 0L..8_000L) {
                    return false
                }
                destinosAudio.add(carpetaDest)
            }

            archivarAudioEnCarpetasDestino(ruta, nombreAudio, destinosAudio.toList())
            manifiestoArchivo.delete()
            return true
        }

        // --- CASO 1: ya existe una nota con este doc_id -> actualizar EN SITIO (0 duplicados) ---
        if (previa != null) {
            val rutaPrev = resolverArchivoExistente(previa.ruta, cfg.raiz)
            val rutaXoppPrev = resolverArchivoExistente(previa.rutaXopp, cfg.raiz)

            val nuevoPdfPath = File(carpetaDest, "$stemDest.pdf")
            val nuevoXoppPath = File(carpetaDest, "$stemDest.xopp")
            val nuevoBgPath = bgPdfDeXopp(nuevoXoppPath)

            var nuevaRutaStr = rutaPrev?.absolutePath ?: previa.ruta
            var nuevaXoppStr = rutaXoppPrev?.absolutePath ?: previa.rutaXopp
            val prevRutaEraIgualAXopp = previa.ruta.isNotBlank() &&
                mismaRuta(previa.ruta, previa.rutaXopp, cfg.raiz)

            // Si cambió la materia o el título, migrar primero los artefactos ya archivados
            if (rutaXoppPrev != null && rutaXoppPrev.isFile) {
                val bgPrev = bgPdfDeXopp(rutaXoppPrev)
                val audiosPrev = extraerAudiosExistentesDeXopp(rutaXoppPrev)
                if (!mismoArchivoCanonico(rutaXoppPrev, nuevoXoppPath)) {
                    moverReemplazandoSeguro(rutaXoppPrev, nuevoXoppPath)
                    nuevaXoppStr = nuevoXoppPath.absolutePath
                    if (prevRutaEraIgualAXopp) {
                        nuevaRutaStr = nuevaXoppStr
                    }
                    for (audioOrig in audiosPrev) {
                        val destAudio = File(nuevoXoppPath.parentFile, audioOrig.name)
                        if (audioOrig.isFile && !mismoArchivoCanonico(audioOrig, destAudio)) {
                            try {
                                moverReemplazandoSeguro(audioOrig, destAudio)
                            } catch (_: Throwable) {
                            }
                        }
                    }
                }
                if (bgPrev.isFile && !mismoArchivoCanonico(bgPrev, nuevoBgPath)) {
                    moverReemplazandoSeguro(bgPrev, nuevoBgPath)
                }
            }

            if (rutaPrev != null &&
                rutaPrev.isFile &&
                !prevRutaEraIgualAXopp &&
                rutaPrev.name.endsWith(".pdf", ignoreCase = true) &&
                !mismoArchivoCanonico(rutaPrev, nuevoPdfPath)
            ) {
                moverReemplazandoSeguro(rutaPrev, nuevoPdfPath)
                nuevaRutaStr = nuevoPdfPath.absolutePath
            }

            // Aplicar el artefacto entrante según su rol
            when (rol) {
                "bgpdf" -> {
                    moverReemplazandoSeguro(ruta, nuevoBgPath)
                    manifiestoArchivo.delete()
                    baseDatos.upsertNota(
                        previa.copy(
                            titulo = titulo,
                            materia = materia,
                            fecha = fecha,
                            ruta = nuevaRutaStr,
                            rutaXopp = nuevaXoppStr,
                            tienePdfFondo = true,
                            modificadoEn = modificado.ifBlank { previa.modificadoEn },
                            modificadoMs = System.currentTimeMillis(),
                        ),
                    )
                    return true
                }

                "xopp" -> {
                    val bgBandeja = bgPdfDeXopp(ruta)
                    val bgBandejaMeta = rutaManifiestoDe(bgBandeja)

                    // Protección anti-pérdida de trazos PC/Laptop:
                    // Si el .xopp ya existente en Clases/ fue modificado localmente en PC/Laptop desde
                    // la última base archivada y difiere del archivo entrante de la tablet, preservar
                    // la versión de PC/Laptop como copia de conflicto antes de reemplazar.
                    if (nuevoXoppPath.isFile && previa.sha256Base.isNotBlank()) {
                        val shaEnDisco = VigilanteDrive.sha256Archivo(nuevoXoppPath)
                        val shaEntrante = VigilanteDrive.sha256Archivo(ruta)
                        if (!shaEnDisco.equals(previa.sha256Base, ignoreCase = true) &&
                            !shaEnDisco.equals(shaEntrante, ignoreCase = true)
                        ) {
                            resguardarVersionPcAntesDeSobreescribir(nuevoXoppPath, titulo, materiaFinal, fecha)
                        }
                    }

                    moverReemplazandoSeguro(ruta, nuevoXoppPath)
                    manifiestoArchivo.delete()
                    if (bgBandeja.isFile) {
                        moverReemplazandoSeguro(bgBandeja, nuevoBgPath)
                        bgBandejaMeta.delete()
                    }

                    val shaXopp = VigilanteDrive.sha256Archivo(nuevoXoppPath)
                    val metaXopp = extraerMetadatosXoppYPreview(nuevoXoppPath, docId, titulo, previa.rutaPreview)
                    val mantenerPdfPrincipal = nuevaRutaStr.isNotBlank() &&
                        !prevRutaEraIgualAXopp &&
                        !previa.tipo.equals("xopp", ignoreCase = true) &&
                        File(nuevaRutaStr).isFile

                    val rutaPrincipalFinal = if (mantenerPdfPrincipal) nuevaRutaStr else nuevoXoppPath.absolutePath
                    val archivoPrincipal = File(rutaPrincipalFinal)
                    baseDatos.upsertNota(
                        previa.copy(
                            docId = docId,
                            titulo = titulo,
                            materia = materiaFinal,
                            fecha = fecha,
                            ruta = rutaPrincipalFinal,
                            rutaXopp = nuevoXoppPath.absolutePath,
                            tipo = if (mantenerPdfPrincipal) previa.tipo else "xopp",
                            bytes = if (archivoPrincipal.isFile) archivoPrincipal.length() else nuevoXoppPath.length(),
                            huella = if (mantenerPdfPrincipal) previa.huella else shaXopp,
                            sha256Base = shaXopp,
                            paginas = metaXopp.paginas,
                            estiloPapel = metaXopp.estiloPapel,
                            tienePdfFondo = metaXopp.tienePdfFondo || nuevoBgPath.isFile,
                            rutaPreview = metaXopp.rutaPreview,
                            modificadoEn = modificado.ifBlank { previa.modificadoEn },
                            modificadoMs = nuevoXoppPath.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis(),
                        ),
                    )
                    return true
                }

                else -> {
                    // rol == "pdf" u otro formato principal
                    val ext = extensionConPunto(ruta.name).ifEmpty { ".pdf" }
                    val carpetaPdf = if (nuevaXoppStr.isNotBlank() && File(nuevaXoppStr).parentFile?.isDirectory == true) {
                        File(nuevaXoppStr).parentFile!!
                    } else {
                        carpetaDest
                    }
                    val destinoPrincipal = File(carpetaPdf, "$stemDest$ext")
                    moverReemplazandoSeguro(ruta, destinoPrincipal)
                    manifiestoArchivo.delete()
                    val tipoFinal = tipoDe(destinoPrincipal)
                    val shaFinal = VigilanteDrive.sha256Archivo(destinoPrincipal)

                    // Si existía alguna fila PDF independiente huérfana en el destino, limpiarla antes del upsert
                    if (tipoFinal == "pdf" && nuevaXoppStr.isNotBlank()) {
                        baseDatos.eliminarPdfIndependientePorRuta(destinoPrincipal.absolutePath)
                    }

                    val previewPdf = if (previa.rutaPreview.isNotBlank() && File(previa.rutaPreview).isFile) {
                        previa.rutaPreview
                    } else if (tipoFinal == "pdf") {
                        extraerPreviewPdfSiAplica(destinoPrincipal, docId).second
                    } else {
                        previa.rutaPreview
                    }
                    val paginasFinal = if (previa.paginas > 1 || nuevaXoppStr.isNotBlank()) {
                        previa.paginas
                    } else if (tipoFinal == "pdf") {
                        extraerPreviewPdfSiAplica(destinoPrincipal, docId).first
                    } else {
                        previa.paginas
                    }

                    baseDatos.upsertNota(
                        previa.copy(
                            docId = docId,
                            ruta = destinoPrincipal.absolutePath,
                            rutaXopp = nuevaXoppStr,
                            titulo = titulo,
                            materia = materiaFinal,
                            fecha = fecha,
                            tipo = tipoFinal,
                            bytes = destinoPrincipal.length(),
                            huella = shaFinal,
                            rol = rol.ifEmpty { tipoFinal },
                            ocrEstado = if (tipoFinal == "xopp") "hecho" else "pendiente",
                            paginas = paginasFinal,
                            rutaPreview = previewPdf,
                            modificadoEn = modificado.ifBlank { previa.modificadoEn },
                            modificadoMs = destinoPrincipal.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis(),
                        ),
                    )
                    return true
                }
            }
        }

        // --- CASO 2: primera vez que vemos este doc_id -> crear registro único ---
        if (rol == "bgpdf") {
            val finalBg = File(carpetaDest, "$stemDest.xopp.bg.pdf")
            moverReemplazandoSeguro(ruta, finalBg)
            manifiestoArchivo.delete()
            return true
        }

        val ext = extensionConPunto(ruta.name)
        val destinoFinal = resolverDestino(
            cfg = cfg,
            materia = materia,
            fecha = fecha,
            titulo = titulo,
            extConPunto = ext,
            permitirReemplazo = true,
        )
        val bgBandeja = if (rol == "xopp") bgPdfDeXopp(ruta) else null
        val bgBandejaMeta = bgBandeja?.let { rutaManifiestoDe(it) }

        moverReemplazandoSeguro(ruta, destinoFinal)
        manifiestoArchivo.delete()

        val destinoBg = if (bgBandeja != null && bgBandeja.isFile) {
            val targetBg = bgPdfDeXopp(destinoFinal)
            moverReemplazandoSeguro(bgBandeja, targetBg)
            bgBandejaMeta?.delete()
            targetBg
        } else {
            null
        }

        val tipo = tipoDe(destinoFinal)
        val sha = VigilanteDrive.sha256Archivo(destinoFinal)
        val mtimeMs = destinoFinal.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis()

        var paginas = 1
        var estiloPapel = if (tipo == "pdf") "pdf" else "graph"
        var tienePdfFondo = tipo == "pdf" || (destinoBg?.isFile == true)
        var rutaPreview = ""

        if (tipo == "xopp") {
            val metaXopp = extraerMetadatosXoppYPreview(destinoFinal, docId, titulo, "")
            paginas = metaXopp.paginas
            estiloPapel = metaXopp.estiloPapel
            tienePdfFondo = metaXopp.tienePdfFondo || (destinoBg?.isFile == true)
            rutaPreview = metaXopp.rutaPreview
        } else if (tipo == "pdf") {
            val (pags, prev) = extraerPreviewPdfSiAplica(destinoFinal, docId)
            paginas = pags
            rutaPreview = prev
        }

        baseDatos.upsertNota(
            NotaIndexada(
                docId = docId,
                ruta = destinoFinal.absolutePath,
                rutaXopp = if (tipo == "xopp") destinoFinal.absolutePath else "",
                titulo = titulo,
                materia = materia,
                fecha = fecha,
                tipo = tipo,
                bytes = destinoFinal.length(),
                huella = sha,
                sha256Base = sha,
                ocrEstado = if (tipo == "xopp") "hecho" else "pendiente",
                rol = rol.ifEmpty { tipo },
                paginas = paginas,
                estiloPapel = estiloPapel,
                tienePdfFondo = tienePdfFondo,
                rutaPreview = rutaPreview,
                estadoSync = "ok",
                modificadoEn = modificado,
                modificadoMs = mtimeMs,
            ),
        )
        return true
    }

    /**
     * Localiza todas las carpetas de `Clases/` que contienen un `.xopp` cuya definición XML
     * referencia exactamente [nombreAudio] en un atributo `fn="..."` (`F5.A11`).
     * Inmune a cambios de materia (`Calc` → `Sin clasificar`), renombrados y `doc_id` distintos.
     */
    private fun buscarCarpetasDeXoppQueReferencianAudio(
        cfg: ConfigConexionDesktop,
        nombreAudio: String,
    ): List<File> {
        val objetivo = UtilAudioXopp.limpiarNombreArchivoAudio(nombreAudio) ?: return emptyList()
        val xopps = LinkedHashMap<String, File>()
        for (n in baseDatos.todas()) {
            if (n.rutaXopp.isBlank()) continue
            val f = resolverArchivoExistente(n.rutaXopp, cfg.raiz) ?: continue
            if (f.isFile && f.name.endsWith(".xopp", ignoreCase = true)) {
                val key = try { f.canonicalPath.lowercase(Locale.ROOT) } catch (_: Throwable) { f.absolutePath.lowercase(Locale.ROOT) }
                xopps.putIfAbsent(key, f)
            }
        }
        if (cfg.apuntes.isDirectory) {
            try {
                cfg.apuntes.walkTopDown().maxDepth(4).forEach { f ->
                    if (f.isFile && f.name.endsWith(".xopp", ignoreCase = true)) {
                        val key = try { f.canonicalPath.lowercase(Locale.ROOT) } catch (_: Throwable) { f.absolutePath.lowercase(Locale.ROOT) }
                        xopps.putIfAbsent(key, f)
                    }
                }
            } catch (_: Throwable) {
            }
        }
        val carpetas = LinkedHashMap<String, File>()
        for (fXopp in xopps.values) {
            val dir = fXopp.parentFile ?: continue
            if (!dir.isDirectory) continue
            if (UtilAudioXopp.xoppReferenciaAudio(fXopp, objetivo)) {
                val kDir = try { dir.canonicalPath.lowercase(Locale.ROOT) } catch (_: Throwable) { dir.absolutePath.lowercase(Locale.ROOT) }
                carpetas.putIfAbsent(kDir, dir)
            }
        }
        return carpetas.values.toList()
    }

    @Throws(IOException::class)
    private fun archivarAudioEnCarpetasDestino(
        origen: File,
        nombreAudio: String,
        carpetasDestino: List<File>,
    ) {
        if (carpetasDestino.isEmpty()) return
        val principalDir = carpetasDestino.first().apply { mkdirs() }
        val principalDest = File(principalDir, nombreAudio)
        moverReemplazandoSeguro(origen, principalDest)
        for (i in 1 until carpetasDestino.size) {
            val extraDir = carpetasDestino[i].apply { mkdirs() }
            val extraDest = File(extraDir, nombreAudio)
            if (!mismoArchivoCanonico(principalDest, extraDest)) {
                try {
                    Files.copy(principalDest.toPath(), extraDest.toPath(), StandardCopyOption.REPLACE_EXISTING)
                } catch (_: Throwable) {
                }
            }
        }
    }

    /**
     * Busca si ya existe un cuaderno `.xopp` en `Clases/` con el mismo título limpio y una materia
     * equivalente (exacta, alias o prefijo como `Arqui` ↔ `Arquitectura de Computadores`) para
     * actualizar en sitio en la misma carpeta y evitar separar `.xopp`/`.pdf` en dos carpetas.
     */
    private fun buscarNotaEquivalenteEnClases(
        cfg: ConfigConexionDesktop,
        titulo: String,
        materiaCanonica: String,
        materiaCruda: String,
    ): NotaIndexada? {
        val tObj = normalizarClaveSync(VigilanteDrive.limpiarPrefijoFechaArchivo(titulo))
        if (tObj.isBlank()) return null
        val mCan = normalizarClaveSync(materiaCanonica)
        val mRaw = normalizarClaveSync(materiaCruda)
        val candidatasTitulo = baseDatos.todas().filter { n ->
            if (n.rutaXopp.isBlank()) return@filter false
            val fXopp = resolverArchivoExistente(n.rutaXopp, cfg.raiz) ?: return@filter false
            if (!fXopp.isFile) return@filter false
            val tN = normalizarClaveSync(VigilanteDrive.limpiarPrefijoFechaArchivo(n.titulo.ifBlank { fXopp.nameWithoutExtension }))
            tN == tObj
        }
        candidatasTitulo.firstOrNull { n ->
            val mN = normalizarClaveSync(n.materia)
            materiasEquivalentesSync(mN, mCan) || (mRaw.isNotBlank() && materiasEquivalentesSync(mN, mRaw))
        }?.let { return it }

        // Respaldo seguro (`F5.A11`): si la nota vive en una materia ya ocultada (ej. Calc -> Sin clasificar)
        // y existe un único `.xopp` no-conflicto con ese título exacto en `Clases/`, emparejarlo en sitio.
        val sinConflicto = candidatasTitulo.filterNot { n ->
            n.estadoSync.equals("conflicto", ignoreCase = true) ||
                n.rutaXopp.contains("(conflicto ", ignoreCase = true)
        }
        return if (sinConflicto.size == 1) sinConflicto.first() else null
    }

    private fun normalizarClaveSync(s: String): String {
        val sinAcentos = Normalizer.normalize(s.trim(), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
        val sinProhibidos = sinAcentos.replace(Regex("[<>:\"/\\\\|?*\\x00-\\x1F]"), " ")
        return sinProhibidos.lowercase(Locale.ROOT).replace(Regex("\\s+"), " ").trim()
    }

    private fun materiasEquivalentesSync(a: String, b: String): Boolean {
        if (a.isBlank() || b.isBlank()) return false
        if (a == b) return true
        if (a.length >= 4 && b.startsWith(a)) return true
        if (b.length >= 4 && a.startsWith(b)) return true
        val p1 = a.substringBefore(' ')
        val p2 = b.substringBefore(' ')
        return p1.length >= 4 && p2.length >= 4 && (p1 == p2 || p1.startsWith(p2) || p2.startsWith(p1))
    }

    /** Preserva una copia local de `Clases/` antes de reemplazarla con un `.xopp` divergente de la tablet. */
    private fun resguardarVersionPcAntesDeSobreescribir(
        archivoExistente: File,
        titulo: String,
        materia: String,
        fecha: String,
    ) {
        try {
            val copiaConflicto = VigilanteDrive.construirArchivoConflicto(
                archivoOriginal = archivoExistente,
                tituloDocumento = titulo,
                nombreEquipo = VigilanteDrive.obtenerNombreEquipoSeguro(),
            )
            archivoExistente.copyTo(copiaConflicto, overwrite = true)
            val bgOrig = bgPdfDeXopp(archivoExistente)
            if (bgOrig.isFile) {
                bgOrig.copyTo(bgPdfDeXopp(copiaConflicto), overwrite = true)
            }
            val shaConf = VigilanteDrive.sha256Archivo(copiaConflicto)
            val docIdConf = GeneradorIds.generarDocId()
            val metaConf = extraerMetadatosXoppYPreview(copiaConflicto, docIdConf, copiaConflicto.nameWithoutExtension, "")
            baseDatos.upsertNota(
                NotaIndexada(
                    docId = docIdConf,
                    ruta = copiaConflicto.absolutePath,
                    rutaXopp = copiaConflicto.absolutePath,
                    titulo = copiaConflicto.nameWithoutExtension,
                    materia = materia,
                    fecha = fecha,
                    tipo = "xopp",
                    bytes = copiaConflicto.length(),
                    huella = shaConf,
                    sha256Base = shaConf,
                    ocrEstado = "hecho",
                    rol = "xopp",
                    paginas = metaConf.paginas,
                    estiloPapel = metaConf.estiloPapel,
                    tienePdfFondo = metaConf.tienePdfFondo,
                    rutaPreview = metaConf.rutaPreview,
                    estadoSync = "conflicto",
                    modificadoMs = copiaConflicto.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis(),
                ),
            )
        } catch (_: Throwable) {
        }
    }

    private fun registrarArchivoSinDocId(
        @Suppress("UNUSED_PARAMETER") cfg: ConfigConexionDesktop,
        destinoFinal: File,
        analisis: ResultadoAnalisisArchivo,
        huellaSha: String,
    ) {
        val tipo = tipoDe(destinoFinal)
        val docId = GeneradorIds.generarDocId()
        val mtimeMs = destinoFinal.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis()
        var texto = ""
        var paginas = 1
        var estiloPapel = if (tipo == "pdf") "pdf" else "graph"
        var tienePdfFondo = tipo == "pdf"
        var rutaPreview = ""

        when (tipo) {
            "texto" -> {
                texto = try {
                    destinoFinal.readText(StandardCharsets.UTF_8).take(200_000)
                } catch (_: Throwable) {
                    ""
                }
            }
            "xopp" -> {
                val metaXopp = extraerMetadatosXoppYPreview(destinoFinal, docId, analisis.titulo, "")
                paginas = metaXopp.paginas
                estiloPapel = metaXopp.estiloPapel
                tienePdfFondo = metaXopp.tienePdfFondo
                rutaPreview = metaXopp.rutaPreview
            }
            "pdf" -> {
                val (pags, prev) = extraerPreviewPdfSiAplica(destinoFinal, docId)
                paginas = pags
                rutaPreview = prev
            }
        }

        baseDatos.upsertNota(
            NotaIndexada(
                docId = docId,
                ruta = destinoFinal.absolutePath,
                rutaXopp = if (tipo == "xopp") destinoFinal.absolutePath else "",
                titulo = analisis.titulo,
                materia = analisis.materia,
                fecha = analisis.fechaIso,
                tipo = tipo,
                bytes = destinoFinal.length(),
                huella = huellaSha,
                sha256Base = huellaSha,
                texto = texto,
                ocrEstado = if (tipo == "texto" || tipo == "xopp") "hecho" else "pendiente",
                paginas = paginas,
                estiloPapel = estiloPapel,
                tienePdfFondo = tienePdfFondo,
                rutaPreview = rutaPreview,
                estadoSync = "ok",
                modificadoMs = mtimeMs,
            ),
        )
    }

    // =========================================================================
    // EXTRACCIÓN DE METADATOS Y MINIATURAS LOCALES (FUERA DE DRIVE)
    // =========================================================================

    private data class MetaXoppExtraida(
        val paginas: Int,
        val estiloPapel: String,
        val tienePdfFondo: Boolean,
        val rutaPreview: String,
    )

    private fun extraerMetadatosXoppYPreview(
        archivoXopp: File,
        docId: String,
        tituloDefecto: String,
        previewPrevio: String,
    ): MetaXoppExtraida {
        var paginas = 1
        var estiloPapel = "graph"
        var tienePdfFondo = false
        var rutaPreview = previewPrevio.takeIf { it.isNotBlank() && File(it).isFile } ?: ""
        try {
            val doc = CodecXopp.leerArchivo(archivoXopp, docId = docId, tituloPorDefecto = tituloDefecto)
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
                archivoXoppReferencia = archivoXopp,
            )
            if (prevBytes != null && prevBytes.isNotEmpty()) {
                rutaPreview = baseDatos.guardarMiniaturaLocal(docId, prevBytes).absolutePath
            }
        } catch (_: Throwable) {
        }
        return MetaXoppExtraida(paginas, estiloPapel, tienePdfFondo, rutaPreview)
    }

    private fun extraerPreviewPdfSiAplica(archivoPdf: File, docId: String): Pair<Int, String> {
        return try {
            val resumen = RenderizadorPdfDesktop.inspeccionarPdf(archivoPdf)
            val paginas = resumen.totalPaginas.coerceAtLeast(1)
            var rutaPrev = ""
            val p1 = resumen.paginas.firstOrNull()
            if (p1 != null) {
                val escala = 380f / maxOf(p1.widthPt, p1.heightPt, 1f)
                val wPx = maxOf(64, (p1.widthPt * escala).toInt())
                val hPx = maxOf(64, (p1.heightPt * escala).toInt())
                val img = RenderizadorPdfDesktop.renderizarPaginaCompleta(
                    archivoPdf = archivoPdf,
                    pageNo = 1,
                    anchoPx = wPx,
                    altoPx = hPx,
                    modoNoche = false,
                )
                if (img != null) {
                    try {
                        val pngBytes = img.encodeToData(EncodedImageFormat.PNG)?.bytes
                        if (pngBytes != null && pngBytes.isNotEmpty()) {
                            rutaPrev = baseDatos.guardarMiniaturaLocal(docId, pngBytes).absolutePath
                        }
                    } finally {
                        img.close()
                    }
                }
            }
            paginas to rutaPrev
        } catch (_: Throwable) {
            1 to ""
        }
    }

    // =========================================================================
    // UTILIDADES Y REGLAS PURAS (1:1 CON conexion/ingesta.py)
    // =========================================================================

    companion object {
        const val SUFIJO_MANIFIESTO = ServidorLocalDesktop.SUFIJO_MANIFIESTO
        const val SUFIJO_BG_PDF = ".xopp.bg.pdf"
        const val ESPERA_ESTABLE_DEFECTO_MS = 800L
        const val INTERVALO_SONDEO_DEFECTO_MS = 4_000L
        private const val INTERVALO_REFRESH_LEASE_MS = 45_000L

        private val EXTENSIONES_IGNORADAS = setOf(
            ".tmp", ".crdownload", ".part", ".partial", ".ds_store", ".driveupload", ".lock",
        )

        private val TIPOS_POR_EXT: Map<String, String> = mapOf(
            ".pdf" to "pdf",
            ".xopp" to "xopp",
            ".jpg" to "imagen",
            ".jpeg" to "imagen",
            ".png" to "imagen",
            ".webp" to "imagen",
            ".heic" to "imagen",
            ".gif" to "imagen",
            ".bmp" to "imagen",
            ".txt" to "texto",
            ".md" to "texto",
            ".html" to "texto",
            ".htm" to "texto",
            ".rtf" to "texto",
            ".m4a" to "audio",
            ".mp3" to "audio",
            ".aac" to "audio",
            ".wav" to "audio",
            ".opus" to "audio",
            ".ogg" to "audio",
            ".docx" to "documento",
            ".doc" to "documento",
            ".odt" to "documento",
            ".pptx" to "documento",
        )

        private val PATRON_FECHA_YMD = Regex("(20\\d{2})[-_. ](\\d{1,2})[-_. ](\\d{1,2})")
        private val PATRON_FECHA_DMY = Regex("(\\d{1,2})[-_. ](\\d{1,2})[-_. ](20\\d{2})")
        private val PATRON_FECHA_COMPACTA = Regex("(20\\d{2})(\\d{2})(\\d{2})")

        private val RUIDO = Regex(
            "^(nota|notas|note|documento|doc|scan|escaneo|escaner|img|image|imagen|foto|pxl|screenshot|captura)[\\s_-]*\\d*[\\s_-]*",
            RegexOption.IGNORE_CASE,
        )
        private val TIEMPO_SEP = Regex(
            "(?:^|(?<=[_\\-. ]))([01]\\d|2[0-3])([-_.:])([0-5]\\d)(?:\\2([0-5]\\d))?(?=[_\\-. ]|$)",
        )
        private val TIEMPO_LARGO = Regex(
            "(?:^|(?<=[_\\-. ]))([01]\\d|2[0-3])([0-5]\\d)([0-5]\\d)(?=[_\\-. ]|$)",
        )
        private val SELLO_EPOCH = Regex("[\\s_-]*\\b\\d{10,14}\\b\\s*$")
        private val PREFIJO_MATERIA = Regex("^\\s*([^-–—_]{2,30}?)\\s+[-–—]\\s+(\\S.*)$")
        private val DOS_LETRAS = Regex("[A-Za-zÁÉÍÓÚÜÑáéíóúüñ]{2}")
        private val FECHA_ISO_PREFIJO = Regex("^\\d{4}-\\d{2}-\\d{2}")
        private val FMT_HH_MM = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

        fun esManifiesto(archivo: File): Boolean =
            archivo.name.lowercase(Locale.ROOT).endsWith(SUFIJO_MANIFIESTO)

        fun esBgPdf(archivo: File): Boolean =
            archivo.name.lowercase(Locale.ROOT).endsWith(SUFIJO_BG_PDF)

        fun rutaManifiestoDe(archivo: File): File =
            File(archivo.parentFile, "${archivo.name}$SUFIJO_MANIFIESTO")

        fun bgPdfDeXopp(archivoXopp: File): File =
            File(archivoXopp.parentFile, "${archivoXopp.name}.bg.pdf")

        fun tipoDe(archivo: File): String =
            TIPOS_POR_EXT[extensionConPunto(archivo.name).lowercase(Locale.ROOT)] ?: "otro"

        fun leerManifiesto(archivo: File): ManifiestoSubida? {
            val m = rutaManifiestoDe(archivo)
            if (!m.isFile) return null
            return try {
                val texto = m.readText(StandardCharsets.UTF_8)
                val datos = JsonLectorPlano.parsearObjeto(texto) ?: return null
                val docId = datos["doc_id"]?.trim().orEmpty()
                if (docId.isEmpty()) return null
                ManifiestoSubida(
                    docId = docId,
                    rol = datos["rol"]?.trim().orEmpty(),
                    titulo = datos["titulo"]?.trim().orEmpty(),
                    materia = datos["materia"]?.trim().orEmpty(),
                    modificado = datos["modificado"]?.trim().orEmpty(),
                    archivo = datos["archivo"]?.trim().orEmpty(),
                )
            } catch (_: Throwable) {
                null
            }
        }

        /**
         * Recolecta `(bandeja, archivo)` de todas las bandejas activas (`Entrada/` + `Apuntes-tableta/`),
         * priorizando carpetas más profundas y `.xopp` antes que `.pdf` y `.xopp.bg.pdf`.
         */
        fun candidatos(cfg: ConfigConexionDesktop): List<Pair<File, File>> {
            val encontrados = ArrayList<Pair<File, File>>()
            for (bandeja in cfg.bandejas) {
                if (!bandeja.isDirectory) continue
                bandeja.walkTopDown().forEach { ruta ->
                    if (!ruta.isFile) return@forEach
                    val nombre = ruta.name
                    val ext = extensionConPunto(nombre).lowercase(Locale.ROOT)
                    if (nombre.startsWith("~") || nombre.startsWith(".") || ext in EXTENSIONES_IGNORADAS) {
                        return@forEach
                    }
                    if (esManifiesto(ruta)) return@forEach
                    encontrados.add(bandeja to ruta)
                }
            }

            return encontrados.sortedWith(
                compareBy<Pair<File, File>>(
                    { (bandeja, ruta) -> -profundidadRelativa(bandeja, ruta) },
                    { (_, ruta) -> prioridadExtension(ruta) },
                    { (_, ruta) -> ruta.name.lowercase(Locale.ROOT) },
                ),
            )
        }

        /** Deduce `(materia, fechaIso, titulo)` exactamente igual que `conexion/ingesta.py`. */
        fun analizar(
            archivo: File,
            bandeja: File,
            aliasMaterias: Map<String, String>,
        ): ResultadoAnalisisArchivo {
            val stem = nombreBaseParaAnalisis(archivo)
            val fechaArchivo = Instant.ofEpochMilli(
                archivo.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis(),
            ).atZone(ZoneId.systemDefault()).toLocalDate().toString()
            val fecha = fechaDelNombre(stem) ?: fechaArchivo

            val sinFecha = pulir(quitarFechas(stem))
            val sinRuido = pulir(RUIDO.replaceFirst(sinFecha, ""))
            val limpio = pulir(TIEMPO_LARGO.replace(TIEMPO_SEP.replace(sinRuido, " "), " "))

            val partesRel = partesRelativas(bandeja, archivo)
            var materia = ""
            val titulo: String
            if (partesRel.size > 1) {
                // Entrada/<materia>/archivo
                materia = canonica(partesRel[0], aliasMaterias)
                titulo = limpio
            } else {
                val m = PREFIJO_MATERIA.matchEntire(limpio)
                if (m != null && DOS_LETRAS.containsMatchIn(m.groupValues[1])) {
                    materia = canonica(m.groupValues[1], aliasMaterias)
                    titulo = pulir(m.groupValues[2])
                } else {
                    titulo = limpio
                }
            }

            val tituloFinal = titulo.ifBlank { tituloDeReserva(archivo, sinFecha) }
            return ResultadoAnalisisArchivo(
                materia = materia.ifBlank { "Sin clasificar" },
                fechaIso = fecha,
                titulo = tituloFinal,
            )
        }

        /**
         * Elimina subcarpetas vacías dentro de una bandeja con profundidad >= 2, preservando SIEMPRE
         * los buzones de primer nivel (`Entrada/<Materia>/` o `Apuntes-tableta/<Materia>/`).
         */
        fun limpiarDirectoriosVacios(raizBandeja: File) {
            if (!raizBandeja.isDirectory) return
            val raizPath = raizBandeja.toPath().toAbsolutePath().normalize()
            val dirs = raizBandeja.walkBottomUp()
                .filter { it.isDirectory && it != raizBandeja }
                .toList()
            for (dir in dirs) {
                val rel = try {
                    raizPath.relativize(dir.toPath().toAbsolutePath().normalize())
                } catch (_: Throwable) {
                    continue
                }
                if (rel.nameCount < 2) continue
                val hijos = dir.listFiles()
                if (hijos != null && hijos.isEmpty()) {
                    dir.delete()
                }
            }
        }

        internal fun canonica(bruta: String, alias: Map<String, String>): String {
            val clave = sinAcentos(bruta).trim().lowercase(Locale.ROOT)
            alias[clave]?.let { return it }
            for ((k, v) in alias) {
                if (sinAcentos(k).trim().lowercase(Locale.ROOT) == clave) {
                    return v
                }
            }
            val limpia = bruta.trim()
            return if (limpia.isNotEmpty() && limpia == limpia.lowercase(Locale.ROOT)) {
                limpia.split(Regex("\\s+")).joinToString(" ") { palabra ->
                    palabra.replaceFirstChar { ch ->
                        if (ch.isLowerCase()) ch.titlecase(Locale.getDefault()) else ch.toString()
                    }
                }
            } else {
                limpia
            }
        }

        internal fun pulir(texto: String): String {
            var s = SELLO_EPOCH.replace(texto, "")
            s = s.replace(Regex("_+"), " ")
            s = s.replace(Regex("\\(\\d+\\)\\s*$"), "") // copias "(1)" de Google Drive
            s = s.replace(Regex("\\s{2,}"), " ")
            return s.trim(' ', '-', '–', '—', '.')
        }

        internal fun seguro(nombre: String): String {
            val limpio = nombre.replace(Regex("[<>:\"/\\\\|?*\\x00-\\x1F]"), "").trim(' ', '.')
            return limpio.ifEmpty { "sin-nombre" }.take(90)
        }

        private fun esEstable(archivo: File, esperaMs: Long): Boolean {
            return try {
                val antes = archivo.length()
                if (antes <= 0L) return false
                if (esperaMs > 0L) {
                    Thread.sleep(esperaMs)
                }
                archivo.isFile && archivo.length() == antes
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                false
            } catch (_: Throwable) {
                false
            }
        }

        private fun prioridadExtension(ruta: File): Int {
            val low = ruta.name.lowercase(Locale.ROOT)
            return when {
                low.endsWith(".xopp") -> 0
                low.endsWith(SUFIJO_BG_PDF) -> 2
                UtilAudioXopp.esArchivoAudioSoportado(low) -> 3
                else -> 1
            }
        }

        private fun extraerAudiosExistentesDeXopp(archivoXopp: File): List<File> {
            val dir = archivoXopp.parentFile ?: return emptyList()
            return try {
                val doc = CodecXopp.leerArchivo(archivoXopp)
                UtilAudioXopp.archivosAudioReferenciados(doc)
                    .mapNotNull { UtilAudioXopp.resolverArchivoAudioEnCarpeta(dir, it) }
            } catch (_: Throwable) {
                emptyList()
            }
        }

        private fun profundidadRelativa(bandeja: File, ruta: File): Int =
            partesRelativas(bandeja, ruta).size

        private fun partesRelativas(base: File, archivo: File): List<String> {
            return try {
                val rel = base.toPath().toAbsolutePath().normalize()
                    .relativize(archivo.toPath().toAbsolutePath().normalize())
                (0 until rel.nameCount).map { rel.getName(it).toString() }
            } catch (_: Throwable) {
                listOf(archivo.name)
            }
        }

        private fun extensionConPunto(nombre: String): String {
            val idx = nombre.lastIndexOf('.')
            return if (idx > 0) nombre.substring(idx) else ""
        }

        private fun nombreBaseParaAnalisis(archivo: File): String {
            val nombre = archivo.name
            val low = nombre.lowercase(Locale.ROOT)
            return when {
                low.endsWith(SUFIJO_BG_PDF) -> nombre.dropLast(SUFIJO_BG_PDF.length)
                else -> archivo.nameWithoutExtension
            }
        }

        private fun sinAcentos(texto: String): String {
            val norm = Normalizer.normalize(texto, Normalizer.Form.NFD)
            val sb = StringBuilder(norm.length)
            for (ch in norm) {
                if (Character.getType(ch) != Character.NON_SPACING_MARK.toInt()) {
                    sb.append(ch)
                }
            }
            return sb.toString()
        }

        private fun fechaDelNombre(stem: String): String? {
            PATRON_FECHA_YMD.find(stem)?.let { m ->
                validarFecha(m.groupValues[1], m.groupValues[2], m.groupValues[3])?.let { return it }
            }
            PATRON_FECHA_DMY.find(stem)?.let { m ->
                validarFecha(m.groupValues[3], m.groupValues[2], m.groupValues[1])?.let { return it }
            }
            PATRON_FECHA_COMPACTA.find(stem)?.let { m ->
                validarFecha(m.groupValues[1], m.groupValues[2], m.groupValues[3])?.let { return it }
            }
            return null
        }

        private fun validarFecha(a: String, m: String, d: String): String? = try {
            LocalDate.of(a.toInt(), m.toInt(), d.toInt()).toString()
        } catch (_: Throwable) {
            null
        }

        private fun quitarFechas(stem: String): String {
            var s = PATRON_FECHA_YMD.replace(stem, " ")
            s = PATRON_FECHA_DMY.replace(s, " ")
            s = PATRON_FECHA_COMPACTA.replace(s, " ")
            return s
        }

        private fun tituloDeReserva(archivo: File, stemSinFecha: String): String {
            val mSep = TIEMPO_SEP.find(stemSinFecha)
            val mLargo = if (mSep == null) TIEMPO_LARGO.find(stemSinFecha) else null
            val hora = when {
                mSep != null -> "${mSep.groupValues[1]}:${mSep.groupValues[3]}"
                mLargo != null -> "${mLargo.groupValues[1]}:${mLargo.groupValues[2]}"
                else -> Instant.ofEpochMilli(
                    archivo.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis(),
                ).atZone(ZoneId.systemDefault()).format(FMT_HH_MM)
            }
            val etiqueta = if (tipoDe(archivo) == "imagen") "Foto" else "Nota"
            return "$etiqueta $hora"
        }

        private fun fechaDesdeModificado(modificado: String, respaldo: String): String {
            if (modificado.length >= 10 && FECHA_ISO_PREFIJO.containsMatchIn(modificado)) {
                val cand = modificado.substring(0, 10)
                if (validarFecha(cand.substring(0, 4), cand.substring(5, 7), cand.substring(8, 10)) != null) {
                    return cand
                }
            }
            return respaldo
        }

        private fun resolverDestino(
            cfg: ConfigConexionDesktop,
            materia: String,
            fecha: String,
            titulo: String,
            extConPunto: String,
            permitirReemplazo: Boolean,
        ): File {
            val carpeta = File(File(cfg.apuntes, seguro(materia)), fecha.take(7)).apply { mkdirs() }
            val base = "${fecha}_${seguro(titulo)}"
            var candidato = File(carpeta, "$base$extConPunto")
            if (permitirReemplazo) return candidato
            var n = 2
            while (candidato.exists()) {
                candidato = File(carpeta, "$base-$n$extConPunto")
                n++
            }
            return candidato
        }

        private fun resolverUnicoEnCarpeta(carpeta: File, nombre: String): File {
            var cand = File(carpeta, nombre)
            if (!cand.exists()) return cand
            val ext = extensionConPunto(nombre)
            val stem = if (ext.isNotEmpty()) nombre.dropLast(ext.length) else nombre
            var n = 2
            while (cand.exists()) {
                cand = File(carpeta, "$stem-$n$ext")
                n++
            }
            return cand
        }

        private fun resolverArchivoExistente(rutaGuardada: String, raiz: File): File? {
            if (rutaGuardada.isBlank()) return null
            val f = File(rutaGuardada)
            return if (f.isAbsolute) f else File(raiz, rutaGuardada)
        }

        private fun existeArchivoRegistrado(rutaGuardada: String, raiz: File): Boolean =
            resolverArchivoExistente(rutaGuardada, raiz)?.isFile == true

        private fun mismaRuta(a: String, b: String, raiz: File): Boolean {
            if (a.isBlank() || b.isBlank()) return false
            val fa = resolverArchivoExistente(a, raiz) ?: return false
            val fb = resolverArchivoExistente(b, raiz) ?: return false
            return mismoArchivoCanonico(fa, fb)
        }

        private fun mismoArchivoCanonico(a: File, b: File): Boolean = try {
            a.canonicalPath.equals(b.canonicalPath, ignoreCase = true)
        } catch (_: Throwable) {
            a.absolutePath.equals(b.absolutePath, ignoreCase = true)
        }

        /**
         * Mueve [origen] hacia [destino] reemplazando en sitio de forma segura para Google Drive y
         * Windows (cierra descriptores PDFBox previos y reintenta ante `AccessDeniedException`).
         */
        @Throws(IOException::class)
        internal fun moverReemplazandoSeguro(origen: File, destino: File) {
            destino.parentFile?.mkdirs()
            if (mismoArchivoCanonico(origen, destino)) return

            if (origen.name.endsWith(".pdf", ignoreCase = true)) {
                RenderizadorPdfDesktop.cerrarArchivo(origen)
            }
            if (destino.name.endsWith(".pdf", ignoreCase = true)) {
                RenderizadorPdfDesktop.cerrarArchivo(destino)
            }

            val pausasMs = longArrayOf(60L, 140L, 260L, 420L)
            var ultimoError: IOException? = null
            for (intento in 0..pausasMs.size) {
                try {
                    try {
                        Files.move(
                            origen.toPath(),
                            destino.toPath(),
                            StandardCopyOption.REPLACE_EXISTING,
                            StandardCopyOption.ATOMIC_MOVE,
                        )
                    } catch (_: AtomicMoveNotSupportedException) {
                        Files.move(
                            origen.toPath(),
                            destino.toPath(),
                            StandardCopyOption.REPLACE_EXISTING,
                        )
                    }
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

            // Respaldo para movimiento entre unidades/volúmenes bloqueados: copiar + borrar origen
            try {
                Files.copy(origen.toPath(), destino.toPath(), StandardCopyOption.REPLACE_EXISTING)
                origen.delete()
            } catch (e: IOException) {
                throw ultimoError ?: e
            }
        }
    }
}
