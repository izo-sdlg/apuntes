package com.conexion.apuntes.desktop.datos

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.sql.Connection
import java.sql.DriverManager
import java.sql.ResultSet
import java.sql.SQLException
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** Criterios de ordenación de la Biblioteca «Papel Calmo» 1:1 con Android y maqueta. */
enum class CriterioOrdenBiblioteca(val etiqueta: String) {
    RECIENTES("Recientes"),
    TITULO_AZ("Título A–Z"),
    PAGINAS("Más páginas"),
}

/** Registro indexado en `%LOCALAPPDATA%\Apuntes\indice.sqlite3` (compatible con `conexion/almacen.py`). */
data class NotaIndexada(
    val id: Long = 0L,
    val docId: String = "",
    val ruta: String,
    val rutaXopp: String = "",
    val titulo: String,
    val materia: String = "Sin clasificar",
    val fecha: String = "",
    val tipo: String = "xopp",
    val bytes: Long = 0L,
    val huella: String = "",
    val sha256Base: String = "",
    val etiquetas: String = "",
    val texto: String = "",
    val ocrEstado: String = "ok",
    val rol: String = "",
    val paginas: Int = 1,
    val estiloPapel: String = "graph",
    val tienePdfFondo: Boolean = false,
    val rutaPreview: String = "",
    val estadoSync: String = "ok",
    val modificadoEn: String = "",
    val modificadoMs: Long = System.currentTimeMillis(),
    val creado: String = "",
    val actualizado: String = "",
    val extracto: String = "",
)

/**
 * Índice SQLite local + FTS5 (`unicode61 remove_diacritics 2`) para Apuntes Windows (`W4.2`):
 *
 * - Vive estrictamente en almacenamiento local (`%LOCALAPPDATA%\Apuntes\indice.sqlite3` y caché
 *   `.miniaturas\` local) — **NUNCA dentro de Google Drive**, eliminando conflictos de locks.
 * - Mantiene esquema 100% retrocompatible con `conexion/almacen.py` (`notas`, FTS5 `busqueda`,
 *   triggers `notas_ai`/`notas_ad`/`notas_au`) y migra automáticamente bases previas sin perder datos.
 * - Protegido con candado reentrante para compartir conexión segura entre UI, `VigilanteDrive` y `:8787`.
 */
class BaseDatosDesktop(
    val archivoBd: File,
    val directorioMiniaturas: File = File(archivoBd.parentFile ?: File("."), NOMBRE_DIR_MINIATURAS),
) : Closeable {

    private val lock = ReentrantLock()
    private val cx: Connection

    init {
        archivoBd.parentFile?.mkdirs()
        directorioMiniaturas.mkdirs()
        cx = DriverManager.getConnection("jdbc:sqlite:${archivoBd.absolutePath}")
        cx.autoCommit = true
        inicializarEsquema()
    }

    private fun inicializarEsquema() = lock.withLock {
        cx.createStatement().use { st ->
            st.execute("PRAGMA journal_mode=WAL")
            st.execute("PRAGMA synchronous=NORMAL")
            st.execute("PRAGMA busy_timeout=5000")
            st.execute("PRAGMA foreign_keys=ON")
        }

        // 1. Si ya existe tabla `notas` previa (ej. creada por Python `almacen.py`), migrar columnas nuevas sin pérdida
        val existeNotas = tablaExiste("notas")
        val existiaBusqueda = tablaExiste("busqueda")
        if (existeNotas) {
            val cols = columnasDe("notas")
            val nuevas = listOf(
                "doc_id" to "TEXT NOT NULL DEFAULT ''",
                "rol" to "TEXT NOT NULL DEFAULT ''",
                "ruta_xopp" to "TEXT NOT NULL DEFAULT ''",
                "modificado_en" to "TEXT NOT NULL DEFAULT ''",
                "paginas" to "INTEGER NOT NULL DEFAULT 1",
                "estilo_papel" to "TEXT NOT NULL DEFAULT 'graph'",
                "tiene_pdf_fondo" to "INTEGER NOT NULL DEFAULT 0",
                "ruta_preview" to "TEXT NOT NULL DEFAULT ''",
                "estado_sync" to "TEXT NOT NULL DEFAULT 'ok'",
                "sha256_base" to "TEXT NOT NULL DEFAULT ''",
                "modificado_ms" to "INTEGER NOT NULL DEFAULT 0",
            )
            cx.createStatement().use { st ->
                for ((col, def) in nuevas) {
                    if (col !in cols) {
                        st.execute("ALTER TABLE notas ADD COLUMN $col $def")
                    }
                }
            }
        }

        // 2. Esquema principal + FTS5 sin acentos/tildes (`unicode61 remove_diacritics 2`) + triggers
        cx.createStatement().use { st ->
            for (ddl in SENTENCIAS_ESQUEMA) {
                st.execute(ddl)
            }
            // Si la tabla `notas` ya tenía filas y `busqueda` acaba de crearse, poblar FTS5 inmediatamente
            if (existeNotas && !existiaBusqueda) {
                st.execute("INSERT INTO busqueda(busqueda) VALUES('rebuild')")
            }
        }
    }

    /** Reconstruye el índice FTS5 desde `notas` (seguro e idempotente). */
    fun reconstruirIndiceFts5() = lock.withLock {
        cx.createStatement().use { st ->
            st.execute("INSERT INTO busqueda(busqueda) VALUES('rebuild')")
        }
    }

    private fun tablaExiste(nombre: String): Boolean {
        cx.prepareStatement("SELECT 1 FROM sqlite_master WHERE type='table' AND name=? LIMIT 1").use { ps ->
            ps.setString(1, nombre)
            ps.executeQuery().use { rs -> return rs.next() }
        }
    }

    private fun columnasDe(tabla: String): Set<String> {
        val res = HashSet<String>()
        cx.createStatement().use { st ->
            st.executeQuery("PRAGMA table_info($tabla)").use { rs ->
                while (rs.next()) {
                    res.add(rs.getString("name"))
                }
            }
        }
        return res
    }

    // --- Escritura y sincronización de índice ---

    /**
     * Inserta o actualiza una nota manteniendo un único registro por `doc_id` (si existe) o `ruta`,
     * disparando los triggers de FTS5 sin dejar duplicados.
     */
    fun upsertNota(nota: NotaIndexada): Long = lock.withLock {
        val ahoraIso = ahoraUtcIso()
        val existente = (if (nota.docId.isNotBlank()) porDocIdSinLock(nota.docId) else null)
            ?: porRutaSinLock(nota.ruta)
            ?: (if (nota.rutaXopp.isNotBlank()) porRutaSinLock(nota.rutaXopp) else null)

        val fechaFinal = nota.fecha.ifBlank { ahoraIso.substring(0, 10) }
        val modEnFinal = nota.modificadoEn.ifBlank { ahoraIso }
        val modMsFinal = if (nota.modificadoMs > 0L) nota.modificadoMs else System.currentTimeMillis()

        if (existente != null) {
            val sql = """
                UPDATE notas SET
                    ruta = ?, titulo = ?, materia = ?, fecha = ?, tipo = ?, bytes = ?,
                    huella = ?, etiquetas = ?, texto = ?, ocr_estado = ?, actualizado = ?,
                    doc_id = ?, rol = ?, ruta_xopp = ?, modificado_en = ?,
                    paginas = ?, estilo_papel = ?, tiene_pdf_fondo = ?, ruta_preview = ?,
                    estado_sync = ?, sha256_base = ?, modificado_ms = ?
                WHERE id = ?
            """.trimIndent()
            cx.prepareStatement(sql).use { ps ->
                ps.setString(1, nota.ruta)
                ps.setString(2, nota.titulo)
                ps.setString(3, nota.materia.ifBlank { "Sin clasificar" })
                ps.setString(4, fechaFinal)
                ps.setString(5, nota.tipo.ifBlank { "xopp" })
                ps.setLong(6, nota.bytes)
                ps.setString(7, nota.huella)
                ps.setString(8, nota.etiquetas)
                ps.setString(9, nota.texto)
                ps.setString(10, nota.ocrEstado)
                ps.setString(11, ahoraIso)
                ps.setString(12, nota.docId.ifBlank { existente.docId })
                ps.setString(13, nota.rol.ifBlank { existente.rol })
                ps.setString(14, nota.rutaXopp)
                ps.setString(15, modEnFinal)
                ps.setInt(16, nota.paginas.coerceAtLeast(1))
                ps.setString(17, nota.estiloPapel.ifBlank { "graph" })
                ps.setInt(18, if (nota.tienePdfFondo) 1 else 0)
                ps.setString(19, nota.rutaPreview)
                ps.setString(20, nota.estadoSync.ifBlank { "ok" })
                ps.setString(21, nota.sha256Base.ifBlank { nota.huella })
                ps.setLong(22, modMsFinal)
                ps.setLong(23, existente.id)
                ps.executeUpdate()
            }
            return existente.id
        } else {
            val sql = """
                INSERT INTO notas (
                    ruta, titulo, materia, fecha, tipo, bytes, huella, etiquetas, texto,
                    ocr_estado, creado, actualizado, doc_id, rol, ruta_xopp, modificado_en,
                    paginas, estilo_papel, tiene_pdf_fondo, ruta_preview, estado_sync,
                    sha256_base, modificado_ms
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent()
            cx.prepareStatement(sql, java.sql.Statement.RETURN_GENERATED_KEYS).use { ps ->
                ps.setString(1, nota.ruta)
                ps.setString(2, nota.titulo)
                ps.setString(3, nota.materia.ifBlank { "Sin clasificar" })
                ps.setString(4, fechaFinal)
                ps.setString(5, nota.tipo.ifBlank { "xopp" })
                ps.setLong(6, nota.bytes)
                ps.setString(7, nota.huella)
                ps.setString(8, nota.etiquetas)
                ps.setString(9, nota.texto)
                ps.setString(10, nota.ocrEstado)
                ps.setString(11, nota.creado.ifBlank { ahoraIso })
                ps.setString(12, ahoraIso)
                ps.setString(13, nota.docId)
                ps.setString(14, nota.rol)
                ps.setString(15, nota.rutaXopp)
                ps.setString(16, modEnFinal)
                ps.setInt(17, nota.paginas.coerceAtLeast(1))
                ps.setString(18, nota.estiloPapel.ifBlank { "graph" })
                ps.setInt(19, if (nota.tienePdfFondo) 1 else 0)
                ps.setString(20, nota.rutaPreview)
                ps.setString(21, nota.estadoSync.ifBlank { "ok" })
                ps.setString(22, nota.sha256Base.ifBlank { nota.huella })
                ps.setLong(23, modMsFinal)
                ps.executeUpdate()
                ps.generatedKeys.use { gk ->
                    return if (gk.next()) gk.getLong(1) else 0L
                }
            }
        }
    }

    fun renombrarNota(
        id: Long,
        nuevoTitulo: String,
        nuevaRuta: String? = null,
        nuevaRutaXopp: String? = null,
    ): Boolean = lock.withLock {
        val actual = obtenerPorIdSinLock(id) ?: return false
        val sql = "UPDATE notas SET titulo = ?, ruta = ?, ruta_xopp = ?, actualizado = ?, modificado_ms = ? WHERE id = ?"
        cx.prepareStatement(sql).use { ps ->
            ps.setString(1, nuevoTitulo.trim().ifEmpty { actual.titulo })
            ps.setString(2, nuevaRuta ?: actual.ruta)
            ps.setString(3, nuevaRutaXopp ?: actual.rutaXopp)
            ps.setString(4, ahoraUtcIso())
            ps.setLong(5, System.currentTimeMillis())
            ps.setLong(6, id)
            ps.executeUpdate() > 0
        }
    }

    fun moverNotaAMateria(
        id: Long,
        nuevaMateria: String,
        nuevaRuta: String? = null,
        nuevaRutaXopp: String? = null,
    ): Boolean = lock.withLock {
        val actual = obtenerPorIdSinLock(id) ?: return false
        val sql = "UPDATE notas SET materia = ?, ruta = ?, ruta_xopp = ?, actualizado = ?, modificado_ms = ? WHERE id = ?"
        cx.prepareStatement(sql).use { ps ->
            ps.setString(1, nuevaMateria.trim().ifEmpty { "Sin clasificar" })
            ps.setString(2, nuevaRuta ?: actual.ruta)
            ps.setString(3, nuevaRutaXopp ?: actual.rutaXopp)
            ps.setString(4, ahoraUtcIso())
            ps.setLong(5, System.currentTimeMillis())
            ps.setLong(6, id)
            ps.executeUpdate() > 0
        }
    }

    /**
     * Actualiza metadatos editables de una nota (`POST /api/nota/<id>`, retrocompatible con `servidor.py`
     * y `visor.html`), disparando los triggers FTS5 automáticamente.
     */
    fun actualizarMetadatosNota(
        id: Long,
        titulo: String? = null,
        materia: String? = null,
        etiquetas: String? = null,
        fecha: String? = null,
    ): Boolean = lock.withLock {
        val actual = obtenerPorIdSinLock(id) ?: return false
        val sql = """
            UPDATE notas SET
                titulo = ?, materia = ?, etiquetas = ?, fecha = ?, actualizado = ?, modificado_ms = ?
            WHERE id = ?
        """.trimIndent()
        cx.prepareStatement(sql).use { ps ->
            ps.setString(1, titulo?.trim()?.ifEmpty { actual.titulo } ?: actual.titulo)
            ps.setString(2, materia?.trim()?.ifEmpty { actual.materia } ?: actual.materia)
            ps.setString(3, etiquetas ?: actual.etiquetas)
            ps.setString(4, fecha?.trim()?.ifEmpty { actual.fecha } ?: actual.fecha)
            ps.setString(5, ahoraUtcIso())
            ps.setLong(6, System.currentTimeMillis())
            ps.setLong(7, id)
            ps.executeUpdate() > 0
        }
    }

    fun renombrarMateriaEnNotas(materiaAnterior: String, materiaNueva: String): Int = lock.withLock {
        cx.prepareStatement("UPDATE notas SET materia = ?, actualizado = ? WHERE lower(materia) = lower(?)").use { ps ->
            ps.setString(1, materiaNueva.trim())
            ps.setString(2, ahoraUtcIso())
            ps.setString(3, materiaAnterior.trim())
            ps.executeUpdate()
        }
    }

    fun reasignarMateriaEliminada(materiaEliminada: String, destino: String = "Sin clasificar"): Int =
        renombrarMateriaEnNotas(materiaEliminada, destino)

    fun eliminarPorId(id: Long): Boolean = lock.withLock {
        cx.prepareStatement("DELETE FROM notas WHERE id = ?").use { ps ->
            ps.setLong(1, id)
            ps.executeUpdate() > 0
        }
    }

    fun eliminarPorRuta(ruta: String): Int = lock.withLock {
        cx.prepareStatement("DELETE FROM notas WHERE ruta = ? OR ruta_xopp = ?").use { ps ->
            ps.setString(1, ruta)
            ps.setString(2, ruta)
            ps.executeUpdate()
        }
    }

    /**
     * Elimina únicamente filas PDF independientes (`ruta_xopp == ''`), protegiendo filas unificadas
     * `.xopp` + `.pdf` (ej. cuadernos archivados por `doc_id` en [ArchivadorBandejas]).
     */
    fun eliminarPdfIndependientePorRuta(rutaPdf: String): Int = lock.withLock {
        cx.prepareStatement("DELETE FROM notas WHERE ruta = ? AND ruta_xopp = ''").use { ps ->
            ps.setString(1, rutaPdf)
            ps.executeUpdate()
        }
    }

    /**
     * Elimina entradas del índice cuyos archivos ya no existen en disco (tras borrado remoto en Drive)
     * o PDFs independientes que ya fueron reemplazados por su cuaderno hermano `<nombre>.xopp`.
     */
    fun depurarInexistentes(): Int = lock.withLock {
        val todas = todasSinLock(CriterioOrdenBiblioteca.RECIENTES)
        val aBorrar = ArrayList<Long>()
        for (n in todas) {
            val fPrincipal = n.ruta.takeIf { it.isNotBlank() }?.let(::File)
            val fXopp = n.rutaXopp.takeIf { it.isNotBlank() }?.let(::File)
            val existeAlguno = (fPrincipal?.isFile == true) || (fXopp?.isFile == true)
            val pdfReemplazadoPorXopp = n.tipo.equals("pdf", ignoreCase = true) &&
                n.rutaXopp.isBlank() &&
                fPrincipal != null &&
                File(fPrincipal.parentFile, "${fPrincipal.nameWithoutExtension}.xopp").isFile
            if (!existeAlguno || pdfReemplazadoPorXopp) {
                aBorrar.add(n.id)
            }
        }
        var borradas = 0
        for (id in aBorrar) {
            if (eliminarPorId(id)) borradas++
        }
        borradas
    }

    // --- Consultas y búsqueda FTS5 sin acentos/tildes ---

    fun obtenerPorId(id: Long): NotaIndexada? = lock.withLock { obtenerPorIdSinLock(id) }
    fun porDocId(docId: String): NotaIndexada? = lock.withLock { porDocIdSinLock(docId) }
    fun porRuta(ruta: String): NotaIndexada? = lock.withLock { porRutaSinLock(ruta) }

    fun porHuella(huella: String): NotaIndexada? = lock.withLock {
        if (huella.isBlank()) return null
        cx.prepareStatement("SELECT *, '' AS extracto FROM notas WHERE huella = ? LIMIT 1").use { ps ->
            ps.setString(1, huella)
            ps.executeQuery().use { rs -> if (rs.next()) mapearFila(rs) else null }
        }
    }

    fun todas(orden: CriterioOrdenBiblioteca = CriterioOrdenBiblioteca.RECIENTES): List<NotaIndexada> =
        lock.withLock { todasSinLock(orden) }

    fun notasSincronizables(): List<NotaIndexada> = lock.withLock {
        val sql = """
            SELECT *, '' AS extracto FROM notas
            WHERE doc_id != '' OR ruta_xopp != '' OR tipo = 'xopp'
            ORDER BY actualizado DESC, id DESC
        """.trimIndent()
        cx.createStatement().use { st ->
            st.executeQuery(sql).use { rs -> leerLista(rs) }
        }
    }

    fun materiasConConteo(): List<Pair<String, Int>> = lock.withLock {
        val res = ArrayList<Pair<String, Int>>()
        cx.createStatement().use { st ->
            st.executeQuery("SELECT materia, COUNT(*) AS n FROM notas GROUP BY materia ORDER BY n DESC, lower(materia) ASC").use { rs ->
                while (rs.next()) {
                    res.add(rs.getString("materia") to rs.getInt("n"))
                }
            }
        }
        res
    }

    /**
     * Búsqueda instantánea FTS5 tolerante a acentos, tildes y prefijos (`unicode61 remove_diacritics 2`).
     * Ejemplo: `"calculo integracion"` encuentra `"Cálculo II · Integración por partes"`.
     */
    fun buscar(
        consulta: String = "",
        materia: String = "",
        orden: CriterioOrdenBiblioteca = CriterioOrdenBiblioteca.RECIENTES,
        limite: Int = 200,
    ): List<NotaIndexada> = lock.withLock {
        val materiaLimpia = materia.trim().takeIf { it.isNotEmpty() && !it.equals("Todas", ignoreCase = true) }
        val consultaLimpia = consulta.trim()
        val exprFts = construirExpresionFts5(consultaLimpia)

        val clausulaOrden = when (orden) {
            CriterioOrdenBiblioteca.RECIENTES -> "n.modificado_ms DESC, n.fecha DESC, n.id DESC"
            CriterioOrdenBiblioteca.TITULO_AZ -> "lower(n.titulo) ASC, n.id DESC"
            CriterioOrdenBiblioteca.PAGINAS -> "n.paginas DESC, n.modificado_ms DESC"
        }

        if (exprFts != null) {
            val sql = buildString {
                append("SELECT n.*, snippet(busqueda, 3, '<b>', '</b>', '…', 14) AS extracto ")
                append("FROM busqueda b JOIN notas n ON n.id = b.rowid ")
                append("WHERE busqueda MATCH ? ")
                if (materiaLimpia != null) append("AND lower(n.materia) = lower(?) ")
                append("ORDER BY bm25(busqueda, 8.0, 4.0, 6.0, 1.0), ")
                append(clausulaOrden)
                append(" LIMIT ?")
            }
            return try {
                cx.prepareStatement(sql).use { ps ->
                    var idx = 1
                    ps.setString(idx++, exprFts)
                    if (materiaLimpia != null) ps.setString(idx++, materiaLimpia)
                    ps.setInt(idx, limite.coerceAtLeast(1))
                    ps.executeQuery().use { rs -> leerLista(rs) }
                }
            } catch (_: SQLException) {
                emptyList()
            }
        } else {
            val sql = buildString {
                append("SELECT n.*, '' AS extracto FROM notas n ")
                if (materiaLimpia != null) append("WHERE lower(n.materia) = lower(?) ")
                append("ORDER BY ")
                append(clausulaOrden)
                append(" LIMIT ?")
            }
            cx.prepareStatement(sql).use { ps ->
                var idx = 1
                if (materiaLimpia != null) ps.setString(idx++, materiaLimpia)
                ps.setInt(idx, limite.coerceAtLeast(1))
                ps.executeQuery().use { rs -> leerLista(rs) }
            }
        }
    }

    // --- Caché local `.miniaturas\` (fuera de Google Drive) ---

    fun rutaMiniaturaLocal(clave: String): File {
        val segura = clave.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(80).ifBlank { "thumb" }
        return File(directorioMiniaturas, "$segura.png")
    }

    @Throws(IOException::class)
    fun guardarMiniaturaLocal(clave: String, pngBytes: ByteArray): File {
        directorioMiniaturas.mkdirs()
        val destino = rutaMiniaturaLocal(clave)
        val tmp = File(directorioMiniaturas, "${destino.name}.tmp")
        try {
            tmp.writeBytes(pngBytes)
            try {
                Files.move(tmp.toPath(), destino.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: Throwable) {
                Files.move(tmp.toPath(), destino.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            return destino
        } catch (t: Throwable) {
            tmp.delete()
            if (t is IOException) throw t
            throw IOException("Error al guardar miniatura local: ${t.message}", t)
        }
    }

    fun cargarMiniaturaLocal(clave: String): ByteArray? {
        val f = rutaMiniaturaLocal(clave)
        return if (f.isFile && f.length() > 0L) f.readBytes() else null
    }

    override fun close() = lock.withLock {
        try {
            cx.close()
        } catch (_: Throwable) {
        }
    }

    // --- Helpers internos ---

    private fun obtenerPorIdSinLock(id: Long): NotaIndexada? {
        cx.prepareStatement("SELECT *, '' AS extracto FROM notas WHERE id = ? LIMIT 1").use { ps ->
            ps.setLong(1, id)
            ps.executeQuery().use { rs -> return if (rs.next()) mapearFila(rs) else null }
        }
    }

    private fun porDocIdSinLock(docId: String): NotaIndexada? {
        if (docId.isBlank()) return null
        cx.prepareStatement("SELECT *, '' AS extracto FROM notas WHERE doc_id = ? LIMIT 1").use { ps ->
            ps.setString(1, docId)
            ps.executeQuery().use { rs -> return if (rs.next()) mapearFila(rs) else null }
        }
    }

    private fun porRutaSinLock(ruta: String): NotaIndexada? {
        if (ruta.isBlank()) return null
        cx.prepareStatement("SELECT *, '' AS extracto FROM notas WHERE ruta = ? OR ruta_xopp = ? LIMIT 1").use { ps ->
            ps.setString(1, ruta)
            ps.setString(2, ruta)
            ps.executeQuery().use { rs -> return if (rs.next()) mapearFila(rs) else null }
        }
    }

    private fun todasSinLock(orden: CriterioOrdenBiblioteca): List<NotaIndexada> {
        val ord = when (orden) {
            CriterioOrdenBiblioteca.RECIENTES -> "modificado_ms DESC, fecha DESC, id DESC"
            CriterioOrdenBiblioteca.TITULO_AZ -> "lower(titulo) ASC, id DESC"
            CriterioOrdenBiblioteca.PAGINAS -> "paginas DESC, modificado_ms DESC"
        }
        cx.createStatement().use { st ->
            st.executeQuery("SELECT *, '' AS extracto FROM notas ORDER BY $ord").use { rs -> return leerLista(rs) }
        }
    }

    private fun leerLista(rs: ResultSet): List<NotaIndexada> {
        val lista = ArrayList<NotaIndexada>()
        while (rs.next()) {
            lista.add(mapearFila(rs))
        }
        return lista
    }

    private fun mapearFila(rs: ResultSet): NotaIndexada = NotaIndexada(
        id = rs.getLong("id"),
        docId = rs.getString("doc_id").orEmpty(),
        ruta = rs.getString("ruta").orEmpty(),
        rutaXopp = rs.getString("ruta_xopp").orEmpty(),
        titulo = rs.getString("titulo").orEmpty(),
        materia = rs.getString("materia").orEmpty(),
        fecha = rs.getString("fecha").orEmpty(),
        tipo = rs.getString("tipo").orEmpty(),
        bytes = rs.getLong("bytes"),
        huella = rs.getString("huella").orEmpty(),
        sha256Base = rs.getString("sha256_base").orEmpty(),
        etiquetas = rs.getString("etiquetas").orEmpty(),
        texto = rs.getString("texto").orEmpty(),
        ocrEstado = rs.getString("ocr_estado").orEmpty(),
        rol = rs.getString("rol").orEmpty(),
        paginas = rs.getInt("paginas").coerceAtLeast(1),
        estiloPapel = rs.getString("estilo_papel").orEmpty(),
        tienePdfFondo = rs.getInt("tiene_pdf_fondo") != 0,
        rutaPreview = rs.getString("ruta_preview").orEmpty(),
        estadoSync = rs.getString("estado_sync").orEmpty(),
        modificadoEn = rs.getString("modificado_en").orEmpty(),
        modificadoMs = rs.getLong("modificado_ms"),
        creado = rs.getString("creado").orEmpty(),
        actualizado = rs.getString("actualizado").orEmpty(),
        extracto = rs.getString("extracto").orEmpty(),
    )

    companion object {
        const val NOMBRE_BD = "indice.sqlite3"
        const val NOMBRE_DIR_MINIATURAS = ".miniaturas"

        private val FORMATO_ISO_UTC: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'").withZone(ZoneOffset.UTC)

        fun ahoraUtcIso(): String = FORMATO_ISO_UTC.format(Instant.now())

        /** Ruta obligatoria local (`%LOCALAPPDATA%\Apuntes\indice.sqlite3`), nunca dentro de Drive. */
        fun rutaPorDefecto(dirDatosApp: File): File = File(dirDatosApp, NOMBRE_BD)

        /** Detecta si una ruta apunta erróneamente dentro de Google Drive (`Mi unidad` / `My Drive`). */
        fun esRutaDentroDeDrive(archivo: File): Boolean {
            val norm = archivo.absolutePath.replace('\\', '/').lowercase()
            return norm.contains("/mi unidad/") || norm.contains("/my drive/")
        }

        /**
         * Convierte texto libre en una consulta FTS5 segura y tolerante a prefijos (`"palabra"*`).
         * FTS5 con `unicode61 remove_diacritics 2` ignora tildes, diéresis y mayúsculas automáticamente.
         */
        internal fun construirExpresionFts5(consulta: String): String? {
            if (consulta.isBlank()) return null
            val piezas = ArrayList<String>()
            for (token in consulta.trim().split(Regex("\\s+"))) {
                val limpio = buildString {
                    for (ch in token) {
                        if (ch.isLetterOrDigit() || ch == '_' || ch == '-') {
                            append(ch)
                        }
                    }
                }
                if (limpio.isNotEmpty()) {
                    piezas.add("\"$limpio\"*")
                }
            }
            return if (piezas.isEmpty()) null else piezas.joinToString(" ")
        }

        private val SENTENCIAS_ESQUEMA = listOf(
            """
            CREATE TABLE IF NOT EXISTS notas (
                id              INTEGER PRIMARY KEY,
                ruta            TEXT NOT NULL UNIQUE,
                titulo          TEXT NOT NULL,
                materia         TEXT NOT NULL,
                fecha           TEXT NOT NULL,
                tipo            TEXT NOT NULL,
                bytes           INTEGER NOT NULL,
                huella          TEXT NOT NULL,
                etiquetas       TEXT NOT NULL DEFAULT '',
                texto           TEXT NOT NULL DEFAULT '',
                ocr_estado      TEXT NOT NULL DEFAULT 'pendiente',
                creado          TEXT NOT NULL,
                actualizado     TEXT NOT NULL,
                doc_id          TEXT NOT NULL DEFAULT '',
                rol             TEXT NOT NULL DEFAULT '',
                ruta_xopp       TEXT NOT NULL DEFAULT '',
                modificado_en   TEXT NOT NULL DEFAULT '',
                paginas         INTEGER NOT NULL DEFAULT 1,
                estilo_papel    TEXT NOT NULL DEFAULT 'graph',
                tiene_pdf_fondo INTEGER NOT NULL DEFAULT 0,
                ruta_preview    TEXT NOT NULL DEFAULT '',
                estado_sync     TEXT NOT NULL DEFAULT 'ok',
                sha256_base     TEXT NOT NULL DEFAULT '',
                modificado_ms   INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent(),
            "CREATE INDEX IF NOT EXISTS idx_notas_huella  ON notas(huella)",
            "CREATE INDEX IF NOT EXISTS idx_notas_materia ON notas(materia, fecha DESC)",
            "CREATE INDEX IF NOT EXISTS idx_notas_doc_id  ON notas(doc_id)",
            """
            CREATE VIRTUAL TABLE IF NOT EXISTS busqueda USING fts5(
                titulo, materia, etiquetas, texto,
                content='notas', content_rowid='id',
                tokenize="unicode61 remove_diacritics 2"
            )
            """.trimIndent(),
            """
            CREATE TRIGGER IF NOT EXISTS notas_ai AFTER INSERT ON notas BEGIN
                INSERT INTO busqueda(rowid, titulo, materia, etiquetas, texto)
                VALUES (new.id, new.titulo, new.materia, new.etiquetas, new.texto);
            END
            """.trimIndent(),
            """
            CREATE TRIGGER IF NOT EXISTS notas_ad AFTER DELETE ON notas BEGIN
                INSERT INTO busqueda(busqueda, rowid, titulo, materia, etiquetas, texto)
                VALUES ('delete', old.id, old.titulo, old.materia, old.etiquetas, old.texto);
            END
            """.trimIndent(),
            """
            CREATE TRIGGER IF NOT EXISTS notas_au AFTER UPDATE ON notas BEGIN
                INSERT INTO busqueda(busqueda, rowid, titulo, materia, etiquetas, texto)
                VALUES ('delete', old.id, old.titulo, old.materia, old.etiquetas, old.texto);
                INSERT INTO busqueda(rowid, titulo, materia, etiquetas, texto)
                VALUES (new.id, new.titulo, new.materia, new.etiquetas, new.texto);
            END
            """.trimIndent(),
        )
    }
}
