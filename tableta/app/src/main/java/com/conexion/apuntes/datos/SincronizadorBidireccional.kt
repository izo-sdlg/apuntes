package com.conexion.apuntes.datos

import android.content.Context
import com.conexion.apuntes.Drive
import com.conexion.apuntes.Envio
import com.conexion.apuntes.documento.CodecXopp
import com.conexion.apuntes.documento.FondoPagina
import com.conexion.apuntes.motor.RenderizadorPreview
import org.json.JSONArray
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/** Decisión determinista de sincronización bidireccional de 3 vías (`F5.4`). */
enum class AccionSyncBidireccional {
    AL_DIA,
    DESCARGAR_REMOTO,
    SUBIR_LOCAL,
    RESGUARDAR_CONFLICTO,
}

/**
 * Motor puro Kotlin JVM de decisión bidireccional de 3 vías (`hashLocal`, `hashBaseSync`,
 * `huellaRemota`): garantiza que una edición simultánea offline **jamás** sobrescriba trabajo.
 */
object MotorDecisionSyncBidireccional {

    fun decidir(
        hashLocal: String,
        hashBaseSync: String,
        tieneCambiosLocales: Boolean,
        huellaRemota: String,
        remotoExiste: Boolean,
    ): AccionSyncBidireccional {
        val local = hashLocal.trim().lowercase(Locale.ROOT)
        val base = hashBaseSync.trim().lowercase(Locale.ROOT)
        val remoto = huellaRemota.trim().lowercase(Locale.ROOT)

        // Si ambos archivos existen con idéntico hash -> al día (reconciliar estado/cola si quedó pendiente)
        if (remotoExiste && remoto.isNotEmpty() && local.isNotEmpty() && remoto == local) {
            return AccionSyncBidireccional.AL_DIA
        }

        // Caso 1: Sin cambios locales pendientes (cola Drive vacía y sin journal) -> bajar versión remota si difiere
        if (!tieneCambiosLocales) {
            return if (remotoExiste && remoto.isNotEmpty() && remoto != local) {
                AccionSyncBidireccional.DESCARGAR_REMOTO
            } else {
                AccionSyncBidireccional.AL_DIA
            }
        }

        // Caso 2: Solo cambió la tableta (remoto no existe, coincide con base previa o no había base previa registrada)
        if (!remotoExiste || remoto.isEmpty() || base.isEmpty() || remoto == base) {
            return AccionSyncBidireccional.SUBIR_LOCAL
        }

        // Caso 3: Divergencia real de 3 vías (base conocida, local con cambios pendientes Y remoto cambió respecto a base)
        return AccionSyncBidireccional.RESGUARDAR_CONFLICTO
    }
}

/** Entrada devuelta por `GET /api/notas/sync` en el servidor LAN `:8787` de Windows. */
data class NotaSyncPc(
    val docId: String,
    val ruta: String,
    val rutaXopp: String,
    val huellaXopp: String,
    val mtimeXopp: Long,
    val titulo: String,
    val materia: String,
)

/** Resumen observable de un ciclo de sincronización bidireccional (`F5.4` / `F5.A5`). */
data class ResultadoSyncBidireccional(
    val descargados: Int = 0,
    val subidos: Int = 0,
    val reconciliados: Int = 0,
    val conflictosResguardados: Int = 0,
    val docIdsActualizados: Set<String> = emptySet(),
    val titulosConflicto: List<String> = emptyList(),
) {
    fun resumen(): String {
        val partes = ArrayList<String>()
        if (descargados > 0) partes += if (descargados == 1) "1 descargado de PC" else "$descargados descargados de PC"
        if (subidos > 0) partes += if (subidos == 1) "1 subido" else "$subidos subidos"
        if (conflictosResguardados > 0) {
            partes += if (conflictosResguardados == 1) {
                "1 conflicto resguardado"
            } else {
                "$conflictosResguardados conflictos resguardados"
            }
        }
        return if (partes.isEmpty()) "Todo al día" else partes.joinToString(" · ")
    }
}

/**
 * Sincronizador bidireccional seguro (`F5.4` + correcciones `F5.A5`) entre Android y Windows (`:8787` LAN + Google Drive):
 * - Reconcilia automáticamente tarjetas atascadas en `En cola · Drive` cuando Drive ya tiene el mismo MD5.
 * - Caso 1 (solo cambió PC / Xournal++ Windows, sin cola Drive ni `journal.bin` local): descarga `.xopp`
 *   atómicamente y refresca miniatura (sin bloquearse por `EstadoSync.LOCAL` heredado).
 * - Caso 2 (cambios locales sin base previa o sin divergencia remota): respeta la cola `Envio` sin crear duplicados.
 * - Caso 3 (conflicto real de 3 vías con base conocida): resguarda la versión remota como `<Título> (conflicto PC)`
 *   sin sobrescribir ni entrar en bucles de re-subida.
 */
class SincronizadorBidireccional(
    private val context: Context,
    private val repositorio: RepositorioApuntes,
) {
    private val prefs get() = Envio.prefs(context)
    private val carpetaTemp by lazy { File(context.cacheDir, "sync_bidir").apply { mkdirs() } }

    /** `docId` que fueron detectados con cambios en PC antes de completar su descarga. */
    @Volatile
    var docIdsEditadosEnPcPendientes: Set<String> = emptySet()
        private set

    fun obtenerHashBaseLan(docId: String): String =
        prefs.getString(PREF_BASE_SHA + docId, "").orEmpty()

    fun guardarHashBaseLan(docId: String, sha256: String) {
        if (sha256.isNotBlank()) prefs.edit().putString(PREF_BASE_SHA + docId, sha256).apply()
    }

    fun obtenerHashBaseDrive(docId: String): String =
        prefs.getString(PREF_BASE_MD5 + docId, "").orEmpty()

    fun guardarHashBaseDrive(docId: String, md5: String) {
        if (md5.isNotBlank()) prefs.edit().putString(PREF_BASE_MD5 + docId, md5).apply()
    }

    /** Semilla de hashes base para cuadernos ya marcados `SINCRONIZADO` en SQLite. */
    private fun asegurarSemillaBase(reg: RegistroCuaderno) {
        if (reg.estadoSync != EstadoSync.SINCRONIZADO) return
        val rutas = repositorio.journal.rutas(reg.docId)
        if (!rutas.archivoXopp.isFile) return
        if (obtenerHashBaseLan(reg.docId).isBlank()) {
            val sha = reg.hashLocal.ifBlank { RepositorioApuntes.sha256Archivo(rutas.archivoXopp) }
            guardarHashBaseLan(reg.docId, sha)
        }
        if (obtenerHashBaseDrive(reg.docId).isBlank()) {
            guardarHashBaseDrive(reg.docId, RepositorioApuntes.md5Archivo(rutas.archivoXopp))
        }
    }

    /** Ejecuta la sincronización bidireccional segura contra Google Drive (`Apuntes/Clases/`). */
    fun sincronizarConDrive(notasDrive: List<NotaRemotaPc>): ResultadoSyncBidireccional {
        if (!Drive.tieneAccesoLecturaClases(context) || notasDrive.isEmpty()) {
            return ResultadoSyncBidireccional()
        }
        val locales = repositorio.bd.listarTodos()
        if (locales.isEmpty()) return ResultadoSyncBidireccional()

        var descargados = 0
        var subidos = 0
        var reconciliados = 0
        var conflictos = 0
        val actualizados = LinkedHashSet<String>()
        val titulosConf = ArrayList<String>()

        for (reg in locales) {
            asegurarSemillaBase(reg)
            val pareja = RepositorioApuntes.buscarParejaDriveParaLocal(reg, notasDrive) ?: continue
            val rutas = repositorio.journal.rutas(reg.docId)
            val md5Local = RepositorioApuntes.md5Archivo(rutas.archivoXopp)
            val pendientes = Envio.destinosPendientesDeDoc(context, reg.docId)
            val tienePendienteDrive = Envio.DRIVE in pendientes
            val tieneJournal = repositorio.journal.existeJournal(reg.docId)
            // Solo un envío pendiente en cola o un journal sin compilar bloquea la bajada PC -> Tablet
            // (restaura el comportamiento estable de d10075a y evita atascos por EstadoSync.LOCAL).
            val tieneCambiosLocales = tienePendienteDrive || tieneJournal

            val accion = MotorDecisionSyncBidireccional.decidir(
                hashLocal = md5Local,
                hashBaseSync = obtenerHashBaseDrive(reg.docId),
                tieneCambiosLocales = tieneCambiosLocales,
                huellaRemota = pareja.huella,
                remotoExiste = true,
            )

            when (accion) {
                AccionSyncBidireccional.AL_DIA -> {
                    if (pareja.huella.isNotBlank()) guardarHashBaseDrive(reg.docId, pareja.huella)
                    // F5.A5: Si Drive ya tiene exactamente el mismo MD5 y no hay journal pendiente,
                    // destrabar cualquier estado atascado en "En cola · Drive" o "Local".
                    if (!tieneJournal) {
                        var cambioEstado = false
                        if (pendientes.isNotEmpty()) {
                            Envio.cancelarPendientesDeDoc(context, reg.docId)
                            cambioEstado = true
                        }
                        if (reg.estadoSync != EstadoSync.SINCRONIZADO) {
                            repositorio.bd.actualizarEstadoSync(reg.docId, EstadoSync.SINCRONIZADO)
                            cambioEstado = true
                        }
                        if (pareja.driveFileId.isNotBlank() && reg.driveXoppId != pareja.driveFileId) {
                            repositorio.bd.actualizarDriveIds(
                                docId = reg.docId,
                                driveXoppId = pareja.driveFileId,
                                drivePdfId = pareja.drivePdfFileId.takeIf { it.isNotBlank() },
                                driveBgId = pareja.driveBgPdfFileId.takeIf { it.isNotBlank() },
                            )
                            cambioEstado = true
                        }
                        if (cambioEstado) {
                            reconciliados++
                            actualizados.add(reg.docId)
                        }
                        // F5.A11: Aunque el .xopp ya coincida por MD5, verificar y subir/bajar los
                        // archivos de audio `.m4a` referenciados que falten en Drive o en la tableta.
                        val (subAud, descAud) = repositorio.reconciliarAudiosLocalesConDrive(reg, pareja)
                        if (subAud > 0) subidos += subAud
                        if (descAud > 0) {
                            descargados += descAud
                            actualizados.add(reg.docId)
                        }
                    }
                }

                AccionSyncBidireccional.DESCARGAR_REMOTO -> {
                    if (
                        RepositorioApuntes.debeActualizarLocalDesdeDrive(
                            reg = reg,
                            md5Local = md5Local,
                            notaDrive = pareja,
                            tienePendienteDrive = false,
                            tieneJournalPendiente = false,
                        )
                    ) {
                        val n = repositorio.sincronizarActualizacionesDesdeDrive(listOf(pareja), soloDocId = reg.docId)
                        if (n > 0) {
                            descargados++
                            actualizados.add(reg.docId)
                            if (pareja.huella.isNotBlank()) guardarHashBaseDrive(reg.docId, pareja.huella)
                        }
                    } else if (!tieneJournal) {
                        val (subAud, descAud) = repositorio.reconciliarAudiosLocalesConDrive(reg, pareja)
                        if (subAud > 0) subidos += subAud
                        if (descAud > 0) {
                            descargados += descAud
                            actualizados.add(reg.docId)
                        }
                    }
                }

                AccionSyncBidireccional.RESGUARDAR_CONFLICTO -> {
                    val ultimoResguardado = prefs.getString(PREF_CONF_DRIVE + reg.docId, "").orEmpty()
                    if (pareja.huella.isNotBlank() && pareja.huella.equals(ultimoResguardado, ignoreCase = true)) {
                        continue
                    }
                    val tempXopp = File(carpetaTemp, "conf_drv_${reg.docId.take(16)}.xopp.part")
                    try {
                        Drive.descargarArchivo(context, pareja.driveFileId, tempXopp)
                        if (tempXopp.isFile && tempXopp.length() > 0L) {
                            val tituloConf = "${reg.titulo} (conflicto PC)"
                            val bgOpt = rutas.archivoBgPdf.takeIf { it.isFile && it.length() > 0L }
                            repositorio.importarXoppDesdeArchivo(
                                archivoXopp = tempXopp,
                                tituloOpcional = tituloConf,
                                materiaCorta = reg.materiaCorta,
                                materiaNombre = reg.materiaNombre,
                                archivoBgPdfOpcional = bgOpt,
                                estadoInicialSync = EstadoSync.LOCAL,
                            )
                            if (pareja.huella.isNotBlank()) {
                                prefs.edit().putString(PREF_CONF_DRIVE + reg.docId, pareja.huella).apply()
                            }
                            conflictos++
                            titulosConf.add(tituloConf)
                        }
                    } catch (_: Throwable) {
                    } finally {
                        tempXopp.delete()
                    }
                }

                AccionSyncBidireccional.SUBIR_LOCAL -> Unit // Se gestiona por Envio.enviarPendientes()
            }
        }

        return ResultadoSyncBidireccional(
            descargados = descargados,
            subidos = subidos,
            reconciliados = reconciliados,
            conflictosResguardados = conflictos,
            docIdsActualizados = actualizados,
            titulosConflicto = titulosConf,
        )
    }

    /**
     * Ejecuta la sincronización bidireccional contra el servidor LAN `:8787` de la PC.
     * Nunca re-sube automáticamente borradores `LOCAL` ni copias `(conflicto PC)` (`F5.A5`).
     */
    fun sincronizarConPcLan(host: String): ResultadoSyncBidireccional {
        if (host.isBlank()) return ResultadoSyncBidireccional()
        val clave = Envio.clave(context)
        val notasPc = try {
            consultarNotasSyncPc(host, clave)
        } catch (_: Throwable) {
            return ResultadoSyncBidireccional()
        }
        if (notasPc.isEmpty()) return ResultadoSyncBidireccional()

        val mapaPorDocId = notasPc.filter { it.docId.isNotBlank() }.associateBy { it.docId }
        val locales = repositorio.bd.listarTodos()
        val detectados = LinkedHashSet<String>()
        var descargados = 0
        var subidos = 0
        var reconciliados = 0
        var conflictos = 0
        val actualizados = LinkedHashSet<String>()
        val titulosConf = ArrayList<String>()

        for (reg in locales) {
            asegurarSemillaBase(reg)
            val remota = mapaPorDocId[reg.docId] ?: continue
            val rutas = repositorio.journal.rutas(reg.docId)
            val shaLocal = if (rutas.archivoXopp.isFile) {
                RepositorioApuntes.sha256Archivo(rutas.archivoXopp)
            } else {
                reg.hashLocal
            }
            val pendientes = Envio.destinosPendientesDeDoc(context, reg.docId)
            val tieneJournal = repositorio.journal.existeJournal(reg.docId)
            val tieneCambiosLocales = (Envio.PC1 in pendientes || Envio.PC2 in pendientes) || tieneJournal

            val accion = MotorDecisionSyncBidireccional.decidir(
                hashLocal = shaLocal,
                hashBaseSync = obtenerHashBaseLan(reg.docId),
                tieneCambiosLocales = tieneCambiosLocales,
                huellaRemota = remota.huellaXopp,
                remotoExiste = true,
            )

            when (accion) {
                AccionSyncBidireccional.AL_DIA -> {
                    if (remota.huellaXopp.isNotBlank()) {
                        guardarHashBaseLan(reg.docId, remota.huellaXopp)
                    }
                    if (!tieneJournal && reg.estadoSync != EstadoSync.SINCRONIZADO &&
                        Envio.DRIVE !in pendientes
                    ) {
                        if (pendientes.isNotEmpty()) Envio.cancelarPendientesDeDoc(context, reg.docId)
                        repositorio.bd.actualizarEstadoSync(reg.docId, EstadoSync.SINCRONIZADO)
                        reconciliados++
                        actualizados.add(reg.docId)
                    }
                }

                AccionSyncBidireccional.DESCARGAR_REMOTO -> {
                    // Solo descargar si la PC es estrictamente más reciente (> 2 s) para no pisar ediciones recién guardadas
                    if (remota.mtimeXopp > reg.modificadoMs + 2_000L) {
                        detectados.add(reg.docId)
                        docIdsEditadosEnPcPendientes = detectados.toSet()
                        if (descargarYReemplazarDesdePc(host, clave, reg, remota)) {
                            detectados.remove(reg.docId)
                            descargados++
                            actualizados.add(reg.docId)
                            guardarHashBaseLan(reg.docId, remota.huellaXopp)
                            if (rutas.archivoXopp.isFile) {
                                guardarHashBaseDrive(reg.docId, RepositorioApuntes.md5Archivo(rutas.archivoXopp))
                            }
                        }
                    }
                }

                AccionSyncBidireccional.SUBIR_LOCAL -> Unit // Las subidas se gestionan exclusivamente vía cola Envio

                AccionSyncBidireccional.RESGUARDAR_CONFLICTO -> {
                    val ultimoConf = prefs.getString(PREF_CONF_LAN + reg.docId, "").orEmpty()
                    if (remota.huellaXopp.isNotBlank() && remota.huellaXopp.equals(ultimoConf, ignoreCase = true)) {
                        continue
                    }
                    val tituloConf = resguardarConflictoDesdePc(host, clave, reg, remota)
                    if (tituloConf != null) {
                        if (remota.huellaXopp.isNotBlank()) {
                            prefs.edit().putString(PREF_CONF_LAN + reg.docId, remota.huellaXopp).apply()
                        }
                        conflictos++
                        titulosConf.add(tituloConf)
                    }
                }
            }
        }

        docIdsEditadosEnPcPendientes = detectados
        return ResultadoSyncBidireccional(
            descargados = descargados,
            subidos = subidos,
            reconciliados = reconciliados,
            conflictosResguardados = conflictos,
            docIdsActualizados = actualizados,
            titulosConflicto = titulosConf,
        )
    }

    private fun descargarYReemplazarDesdePc(
        host: String,
        clave: String,
        reg: RegistroCuaderno,
        remota: NotaSyncPc,
    ): Boolean {
        val temp = File(carpetaTemp, "lan_${reg.docId.take(16)}.xopp.part")
        return try {
            val shaDescargado = descargarXoppPc(host, clave, reg.docId, temp)
            if (remota.huellaXopp.isNotBlank() && shaDescargado.isNotBlank() &&
                !remota.huellaXopp.equals(shaDescargado, ignoreCase = true)
            ) {
                return false
            }
            val doc = CodecXopp.leerArchivo(temp, reg.docId, reg.titulo, reg.materiaCorta)
            val rutas = repositorio.journal.rutas(reg.docId)
            rutas.asegurarDirectorio()
            if (rutas.archivoXopp.exists()) rutas.archivoXopp.delete()
            if (!temp.renameTo(rutas.archivoXopp)) {
                temp.copyTo(rutas.archivoXopp, overwrite = true)
                temp.delete()
            }
            repositorio.journal.limpiarJournal(reg.docId)
            val bgPdf = rutas.archivoBgPdf.takeIf { it.isFile && it.length() > 0L }
            val prevBytes = doc.previewPng ?: RenderizadorPreview.renderizarDocumentoPng(doc, rutas.archivoXopp, bgPdf)
            val rutaPrev = if (prevBytes != null && prevBytes.isNotEmpty()) {
                repositorio.journal.guardarPreviewPng(reg.docId, prevBytes).absolutePath
            } else {
                reg.rutaPreview
            }
            val tienePdf = doc.paginas.any { it.fondo is FondoPagina.Pdf } || bgPdf != null
            val estilo = (doc.paginas.firstOrNull()?.fondo as? FondoPagina.Solido)?.estilo?.valorXopp
                ?: if (tienePdf) "pdf" else reg.estiloPapel
            repositorio.bd.guardar(
                reg.copy(
                    paginas = doc.cantidadPaginas.coerceAtLeast(1),
                    tienePdfFondo = tienePdf,
                    formato = if (tienePdf) "PDF + .xopp" else ".xopp + PDF",
                    modificadoMs = maxOf(remota.mtimeXopp, System.currentTimeMillis()),
                    hashLocal = RepositorioApuntes.sha256Archivo(rutas.archivoXopp),
                    estadoSync = EstadoSync.SINCRONIZADO,
                    rutaPreview = rutaPrev,
                    estiloPapel = estilo,
                    paginaActual = reg.paginaActual.coerceIn(1, doc.cantidadPaginas.coerceAtLeast(1)),
                ),
            )
            true
        } catch (_: Throwable) {
            false
        } finally {
            temp.delete()
        }
    }

    private fun resguardarConflictoDesdePc(
        host: String,
        clave: String,
        reg: RegistroCuaderno,
        remota: NotaSyncPc,
    ): String? {
        val temp = File(carpetaTemp, "conf_lan_${reg.docId.take(16)}.xopp.part")
        return try {
            descargarXoppPc(host, clave, reg.docId, temp)
            val tituloConf = "${reg.titulo} (conflicto PC)"
            val rutas = repositorio.journal.rutas(reg.docId)
            val bgOpt = rutas.archivoBgPdf.takeIf { it.isFile && it.length() > 0L }
            repositorio.importarXoppDesdeArchivo(
                archivoXopp = temp,
                tituloOpcional = tituloConf,
                materiaCorta = reg.materiaCorta,
                materiaNombre = reg.materiaNombre,
                archivoBgPdfOpcional = bgOpt,
                estadoInicialSync = EstadoSync.LOCAL,
            )
            tituloConf
        } catch (_: Throwable) {
            null
        } finally {
            temp.delete()
        }
    }

    @Throws(IOException::class)
    private fun descargarXoppPc(host: String, clave: String, docId: String, destino: File): String {
        val idEnc = URLEncoder.encode(docId, "UTF-8")
        val con = (URL("http://$host/archivo/xopp/$idEnc").openConnection() as HttpURLConnection).apply {
            connectTimeout = 2000
            readTimeout = 20000
            if (clave.isNotBlank()) setRequestProperty("X-Clave", clave)
        }
        try {
            if (con.responseCode != 200) throw IOException("HTTP ${con.responseCode}")
            con.inputStream.use { inp ->
                FileOutputStream(destino).use { out -> inp.copyTo(out, 64 * 1024) }
            }
            return con.getHeaderField("X-Sha256").orEmpty()
        } finally {
            con.disconnect()
        }
    }

    @Throws(IOException::class)
    private fun consultarNotasSyncPc(host: String, clave: String): List<NotaSyncPc> {
        val con = (URL("http://$host/api/notas/sync").openConnection() as HttpURLConnection).apply {
            connectTimeout = 1500
            readTimeout = 5000
            if (clave.isNotBlank()) setRequestProperty("X-Clave", clave)
        }
        try {
            if (con.responseCode != 200) throw IOException("HTTP ${con.responseCode}")
            val texto = con.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            return parsearNotasSyncJson(texto)
        } finally {
            con.disconnect()
        }
    }

    companion object {
        private const val PREF_BASE_SHA = "sync_base_sha256_"
        private const val PREF_BASE_MD5 = "sync_base_md5_"
        private const val PREF_CONF_LAN = "sync_conf_lan_"
        private const val PREF_CONF_DRIVE = "sync_conf_drive_"

        /** Persiste la huella MD5 base tras una subida confirmada a Google Drive (`F5.A5`). */
        fun guardarHashBaseDriveGlobal(context: Context, docId: String, md5: String) {
            if (docId.isNotBlank() && md5.isNotBlank()) {
                Envio.prefs(context).edit().putString(PREF_BASE_MD5 + docId, md5).apply()
            }
        }

        fun parsearNotasSyncJson(jsonTexto: String): List<NotaSyncPc> {
            val arr = JSONArray(jsonTexto)
            val lista = ArrayList<NotaSyncPc>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("doc_id")
                if (id.isBlank()) continue
                lista.add(
                    NotaSyncPc(
                        docId = id,
                        ruta = o.optString("ruta"),
                        rutaXopp = o.optString("ruta_xopp"),
                        huellaXopp = o.optString("huella_xopp"),
                        mtimeXopp = o.optLong("mtime_xopp"),
                        titulo = o.optString("titulo"),
                        materia = o.optString("materia"),
                    ),
                )
            }
            return lista
        }
    }
}
