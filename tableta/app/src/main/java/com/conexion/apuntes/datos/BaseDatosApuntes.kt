package com.conexion.apuntes.datos

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper
import java.text.Normalizer
import java.util.Locale

object EstadoSync {
    const val SINCRONIZADO = "sincronizado"
    const val EN_COLA = "en_cola"
    const val EDITADO_PC = "editado_pc"
    const val LOCAL = "local"
}

/**
 * Fila persistida en la tabla `cuadernos` de SQLite local.
 */
data class RegistroCuaderno(
    val docId: String,
    val titulo: String,
    val materiaCorta: String,
    val materiaNombre: String,
    val fechaIso: String,
    val paginas: Int = 1,
    val formato: String = ".xopp + PDF",
    val tienePdfFondo: Boolean = false,
    val modificadoMs: Long = System.currentTimeMillis(),
    val hashLocal: String = "",
    val estadoSync: String = EstadoSync.LOCAL,
    val driveXoppId: String = "",
    val drivePdfId: String = "",
    val driveBgId: String = "",
    val etiquetas: String = "",
    val rutaPreview: String = "",
    val estiloPapel: String = "graph",
    val paginaActual: Int = 1,
)

/**
 * Catálogo local SQLite (WAL) con índice de texto completo FTS5
 * (`unicode61 remove_diacritics 2`, idéntico a `conexion/almacen.py` en Windows)
 * y respaldo automático a FTS4 (`tokenize=unicode61`) en dispositivos Android cuya
 * librería SQLite del sistema solo compila FTS3/FTS4.
 */
class BaseDatosApuntes(
    context: Context,
    nombreBd: String = NOMBRE_BD,
) : SQLiteOpenHelper(context.applicationContext, nombreBd, null, VERSION_BD) {

    private enum class ModoFts { FTS5, FTS4, NINGUNO }

    @Volatile
    private var modoFts: ModoFts = ModoFts.NINGUNO

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS cuadernos (
                doc_id          TEXT PRIMARY KEY,
                titulo          TEXT NOT NULL,
                materia_corta   TEXT NOT NULL,
                materia_nombre  TEXT NOT NULL,
                fecha_iso       TEXT NOT NULL,
                paginas         INTEGER NOT NULL DEFAULT 1,
                formato         TEXT NOT NULL DEFAULT '.xopp + PDF',
                tiene_pdf_fondo INTEGER NOT NULL DEFAULT 0,
                modificado_ms   INTEGER NOT NULL,
                hash_local      TEXT NOT NULL DEFAULT '',
                estado_sync     TEXT NOT NULL DEFAULT 'local',
                drive_xopp_id   TEXT NOT NULL DEFAULT '',
                drive_pdf_id    TEXT NOT NULL DEFAULT '',
                drive_bg_id     TEXT NOT NULL DEFAULT '',
                etiquetas       TEXT NOT NULL DEFAULT '',
                ruta_preview    TEXT NOT NULL DEFAULT '',
                estilo_papel    TEXT NOT NULL DEFAULT 'graph',
                pagina_actual   INTEGER NOT NULL DEFAULT 1
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_cuadernos_materia ON cuadernos(materia_corta, modificado_ms DESC)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_cuadernos_modificado ON cuadernos(modificado_ms DESC)")

        asegurarIndiceFts(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            asegurarIndiceFts(db)
        }
    }

    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        modoFts = detectarModoFts(db)
    }

    private fun asegurarIndiceFts(db: SQLiteDatabase) {
        if (detectarModoFts(db) != ModoFts.NINGUNO) {
            modoFts = detectarModoFts(db)
            return
        }
        // 1. Intentar FTS5 (unicode61 remove_diacritics 2, idéntico a Windows)
        try {
            db.execSQL(
                """
                CREATE VIRTUAL TABLE IF NOT EXISTS cuadernos_fts USING fts5(
                    titulo,
                    materia_nombre,
                    materia_corta,
                    etiquetas,
                    content='cuadernos',
                    content_rowid='rowid',
                    tokenize="unicode61 remove_diacritics 2"
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TRIGGER IF NOT EXISTS cuadernos_ai AFTER INSERT ON cuadernos BEGIN
                    INSERT INTO cuadernos_fts(rowid, titulo, materia_nombre, materia_corta, etiquetas)
                    VALUES (new.rowid, new.titulo, new.materia_nombre, new.materia_corta, new.etiquetas);
                END
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TRIGGER IF NOT EXISTS cuadernos_ad AFTER DELETE ON cuadernos BEGIN
                    INSERT INTO cuadernos_fts(cuadernos_fts, rowid, titulo, materia_nombre, materia_corta, etiquetas)
                    VALUES ('delete', old.rowid, old.titulo, old.materia_nombre, old.materia_corta, old.etiquetas);
                END
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TRIGGER IF NOT EXISTS cuadernos_au AFTER UPDATE ON cuadernos BEGIN
                    INSERT INTO cuadernos_fts(cuadernos_fts, rowid, titulo, materia_nombre, materia_corta, etiquetas)
                    VALUES ('delete', old.rowid, old.titulo, old.materia_nombre, old.materia_corta, old.etiquetas);
                    INSERT INTO cuadernos_fts(rowid, titulo, materia_nombre, materia_corta, etiquetas)
                    VALUES (new.rowid, new.titulo, new.materia_nombre, new.materia_corta, new.etiquetas);
                END
                """.trimIndent()
            )
            db.execSQL("INSERT INTO cuadernos_fts(cuadernos_fts) VALUES('rebuild')")
            modoFts = ModoFts.FTS5
            return
        } catch (_: SQLiteException) {
            // Seguir a respaldo FTS4
        }

        // 2. Respaldo nativo FTS4 con unicode61 (presente en AOSP/Android 7..14, remueve tildes)
        try {
            db.execSQL(
                """
                CREATE VIRTUAL TABLE IF NOT EXISTS cuadernos_fts4 USING fts4(
                    content="cuadernos",
                    titulo,
                    materia_nombre,
                    materia_corta,
                    etiquetas,
                    tokenize=unicode61
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TRIGGER IF NOT EXISTS cuadernos_fts4_ai AFTER INSERT ON cuadernos BEGIN
                    INSERT INTO cuadernos_fts4(docid, titulo, materia_nombre, materia_corta, etiquetas)
                    VALUES (new.rowid, new.titulo, new.materia_nombre, new.materia_corta, new.etiquetas);
                END
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TRIGGER IF NOT EXISTS cuadernos_fts4_bu BEFORE UPDATE ON cuadernos BEGIN
                    DELETE FROM cuadernos_fts4 WHERE docid = old.rowid;
                END
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TRIGGER IF NOT EXISTS cuadernos_fts4_bd BEFORE DELETE ON cuadernos BEGIN
                    DELETE FROM cuadernos_fts4 WHERE docid = old.rowid;
                END
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TRIGGER IF NOT EXISTS cuadernos_fts4_au AFTER UPDATE ON cuadernos BEGIN
                    INSERT INTO cuadernos_fts4(docid, titulo, materia_nombre, materia_corta, etiquetas)
                    VALUES (new.rowid, new.titulo, new.materia_nombre, new.materia_corta, new.etiquetas);
                END
                """.trimIndent()
            )
            db.execSQL("INSERT INTO cuadernos_fts4(cuadernos_fts4) VALUES('rebuild')")
            modoFts = ModoFts.FTS4
        } catch (_: SQLiteException) {
            modoFts = ModoFts.NINGUNO
        }
    }

    private fun detectarModoFts(db: SQLiteDatabase): ModoFts {
        return try {
            val hayFts5 = db.rawQuery(
                "SELECT 1 FROM sqlite_master WHERE type='table' AND name='cuadernos_fts'",
                null,
            ).use { it.moveToFirst() }
            if (hayFts5) return ModoFts.FTS5

            val hayFts4 = db.rawQuery(
                "SELECT 1 FROM sqlite_master WHERE type='table' AND name='cuadernos_fts4'",
                null,
            ).use { it.moveToFirst() }
            if (hayFts4) ModoFts.FTS4 else ModoFts.NINGUNO
        } catch (_: SQLiteException) {
            ModoFts.NINGUNO
        }
    }

    /**
     * Inserta o actualiza usando `UPDATE` explícito seguido de `INSERT` (nunca `INSERT OR REPLACE`)
     * para garantizar que los triggers `AFTER UPDATE` / `AFTER INSERT` mantengan FTS5 100% íntegro.
     */
    @Synchronized
    fun guardar(registro: RegistroCuaderno) {
        val db = writableDatabase
        val valores = aContentValues(registro)
        db.beginTransaction()
        try {
            val actualizados = db.update(
                TABLA_CUADERNOS,
                valores,
                "doc_id = ?",
                arrayOf(registro.docId),
            )
            if (actualizados == 0) {
                db.insertOrThrow(TABLA_CUADERNOS, null, valores)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    fun obtener(docId: String): RegistroCuaderno? {
        readableDatabase.query(
            TABLA_CUADERNOS,
            null,
            "doc_id = ?",
            arrayOf(docId),
            null,
            null,
            null,
            "1",
        ).use { cursor ->
            return if (cursor.moveToFirst()) leerRegistro(cursor) else null
        }
    }

    @Synchronized
    fun listarTodos(limite: Int = 500): List<RegistroCuaderno> {
        val lista = ArrayList<RegistroCuaderno>()
        readableDatabase.query(
            TABLA_CUADERNOS,
            null,
            null,
            null,
            null,
            null,
            "modificado_ms DESC",
            limite.toString(),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                lista.add(leerRegistro(cursor))
            }
        }
        return lista
    }

    /**
     * Busca cuadernos por texto libre (prefijos sin tildes vía FTS5 `unicode61 remove_diacritics 2`)
     * y/o filtro de materia (acepta código corto o nombre completo).
     */
    @Synchronized
    fun buscar(
        consulta: String = "",
        materiaFiltro: String = "",
        limite: Int = 200,
    ): List<RegistroCuaderno> {
        val q = consulta.trim()
        val mat = materiaFiltro.trim()
        val filtrarMateria = mat.isNotEmpty() && !mat.equals("Todas", ignoreCase = true)

        if (q.isNotEmpty() && modoFts != ModoFts.NINGUNO) {
            val expr = if (modoFts == ModoFts.FTS5) {
                construirExpresionFts(q)
            } else {
                construirExpresionFts4(q)
            }
            if (expr.isNotEmpty()) {
                val args = ArrayList<String>()
                args.add(expr)
                val sql = if (modoFts == ModoFts.FTS5) {
                    StringBuilder(
                        """
                        SELECT c.* FROM cuadernos_fts f
                        JOIN cuadernos c ON c.rowid = f.rowid
                        WHERE cuadernos_fts MATCH ?
                        """.trimIndent()
                    )
                } else {
                    StringBuilder(
                        """
                        SELECT c.* FROM cuadernos_fts4 f
                        JOIN cuadernos c ON c.rowid = f.docid
                        WHERE cuadernos_fts4 MATCH ?
                        """.trimIndent()
                    )
                }
                if (filtrarMateria) {
                    sql.append(" AND (LOWER(c.materia_nombre) = LOWER(?) OR LOWER(c.materia_corta) = LOWER(?))")
                    args.add(mat)
                    args.add(mat)
                }
                if (modoFts == ModoFts.FTS5) {
                    sql.append(" ORDER BY bm25(cuadernos_fts, 8.0, 4.0, 4.0, 6.0), c.modificado_ms DESC LIMIT ?")
                } else {
                    sql.append(" ORDER BY c.modificado_ms DESC LIMIT ?")
                }
                args.add(limite.toString())

                try {
                    val res = ArrayList<RegistroCuaderno>()
                    readableDatabase.rawQuery(sql.toString(), args.toTypedArray()).use { cursor ->
                        while (cursor.moveToNext()) {
                            res.add(leerRegistro(cursor))
                        }
                    }
                    return res
                } catch (_: SQLiteException) {
                    // Respaldo transparente si la consulta FTS falla por sintaxis
                }
            }
        }

        // Sin consulta de texto o respaldo sin FTS5: consulta directa + filtro sin diacríticos en Kotlin
        val seleccion = if (filtrarMateria) {
            "LOWER(materia_nombre) = LOWER(?) OR LOWER(materia_corta) = LOWER(?)"
        } else {
            null
        }
        val selArgs = if (filtrarMateria) arrayOf(mat, mat) else null

        val base = ArrayList<RegistroCuaderno>()
        readableDatabase.query(
            TABLA_CUADERNOS,
            null,
            seleccion,
            selArgs,
            null,
            null,
            "modificado_ms DESC",
            if (q.isEmpty()) limite.toString() else null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                base.add(leerRegistro(cursor))
            }
        }

        if (q.isEmpty()) return base
        val tokens = normalizarSinAcentos(q).split(' ').filter { it.isNotEmpty() }
        return base.filter { reg ->
            val pajar = normalizarSinAcentos(
                "${reg.titulo} ${reg.materiaNombre} ${reg.materiaCorta} ${reg.etiquetas}"
            )
            tokens.all { token -> pajar.contains(token) }
        }.take(limite)
    }

    @Synchronized
    fun renombrar(docId: String, nuevoTitulo: String, modificadoMs: Long = System.currentTimeMillis()): Boolean {
        val cv = ContentValues().apply {
            put("titulo", nuevoTitulo.trim())
            put("modificado_ms", modificadoMs)
        }
        return writableDatabase.update(TABLA_CUADERNOS, cv, "doc_id = ?", arrayOf(docId)) > 0
    }

    @Synchronized
    fun cambiarMateria(
        docId: String,
        materiaCorta: String,
        materiaNombre: String,
        modificadoMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val cv = ContentValues().apply {
            put("materia_corta", materiaCorta.trim())
            put("materia_nombre", materiaNombre.trim())
            put("modificado_ms", modificadoMs)
        }
        return writableDatabase.update(TABLA_CUADERNOS, cv, "doc_id = ?", arrayOf(docId)) > 0
    }

    @Synchronized
    fun actualizarEstadoSync(
        docId: String,
        estadoSync: String,
        hashLocal: String? = null,
    ): Boolean {
        val cv = ContentValues().apply {
            put("estado_sync", estadoSync)
            if (hashLocal != null) put("hash_local", hashLocal)
        }
        return writableDatabase.update(TABLA_CUADERNOS, cv, "doc_id = ?", arrayOf(docId)) > 0
    }

    /**
     * Actualiza los metadatos del cuaderno tras compilar en segundo plano `doc.xopp` + `preview.png`
     * sin sobreescribir `drive_*_id`, `etiquetas`, `titulo` ni `materia_*`.
     */
    @Synchronized
    fun actualizarTrasCompilacion(
        docId: String,
        paginas: Int,
        paginaActual: Int,
        estiloPapel: String,
        tienePdfFondo: Boolean,
        modificadoMs: Long,
        hashLocal: String,
        rutaPreview: String,
        marcarLocalSiEstabaSincronizado: Boolean = true,
    ): Boolean {
        val existente = obtener(docId) ?: return false
        val paginasSeguro = paginas.coerceAtLeast(1)
        val cv = ContentValues().apply {
            put("paginas", paginasSeguro)
            put("pagina_actual", paginaActual.coerceIn(1, paginasSeguro))
            put("estilo_papel", estiloPapel)
            put("tiene_pdf_fondo", if (tienePdfFondo) 1 else 0)
            put("formato", if (tienePdfFondo) "PDF anotado" else ".xopp + PDF")
            put("modificado_ms", modificadoMs)
            put("hash_local", hashLocal)
            if (rutaPreview.isNotBlank()) {
                put("ruta_preview", rutaPreview)
            }
            if (
                marcarLocalSiEstabaSincronizado &&
                existente.estadoSync == EstadoSync.SINCRONIZADO &&
                hashLocal.isNotBlank() &&
                existente.hashLocal != hashLocal
            ) {
                put("estado_sync", EstadoSync.LOCAL)
            }
        }
        return writableDatabase.update(TABLA_CUADERNOS, cv, "doc_id = ?", arrayOf(docId)) > 0
    }

    @Synchronized
    fun actualizarDriveIds(
        docId: String,
        driveXoppId: String? = null,
        drivePdfId: String? = null,
        driveBgId: String? = null,
    ): Boolean {
        val cv = ContentValues().apply {
            if (driveXoppId != null) put("drive_xopp_id", driveXoppId)
            if (drivePdfId != null) put("drive_pdf_id", drivePdfId)
            if (driveBgId != null) put("drive_bg_id", driveBgId)
        }
        if (cv.size() == 0) return false
        return writableDatabase.update(TABLA_CUADERNOS, cv, "doc_id = ?", arrayOf(docId)) > 0
    }

    @Synchronized
    fun eliminar(docId: String): Boolean =
        writableDatabase.delete(TABLA_CUADERNOS, "doc_id = ?", arrayOf(docId)) > 0

    @Synchronized
    fun totalCuadernos(): Int {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM $TABLA_CUADERNOS", null).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    private fun aContentValues(r: RegistroCuaderno): ContentValues = ContentValues().apply {
        put("doc_id", r.docId)
        put("titulo", r.titulo)
        put("materia_corta", r.materiaCorta)
        put("materia_nombre", r.materiaNombre)
        put("fecha_iso", r.fechaIso)
        put("paginas", r.paginas)
        put("formato", r.formato)
        put("tiene_pdf_fondo", if (r.tienePdfFondo) 1 else 0)
        put("modificado_ms", r.modificadoMs)
        put("hash_local", r.hashLocal)
        put("estado_sync", r.estadoSync)
        put("drive_xopp_id", r.driveXoppId)
        put("drive_pdf_id", r.drivePdfId)
        put("drive_bg_id", r.driveBgId)
        put("etiquetas", r.etiquetas)
        put("ruta_preview", r.rutaPreview)
        put("estilo_papel", r.estiloPapel)
        put("pagina_actual", r.paginaActual)
    }

    private fun leerRegistro(c: Cursor): RegistroCuaderno = RegistroCuaderno(
        docId = c.getString(c.getColumnIndexOrThrow("doc_id")),
        titulo = c.getString(c.getColumnIndexOrThrow("titulo")),
        materiaCorta = c.getString(c.getColumnIndexOrThrow("materia_corta")),
        materiaNombre = c.getString(c.getColumnIndexOrThrow("materia_nombre")),
        fechaIso = c.getString(c.getColumnIndexOrThrow("fecha_iso")),
        paginas = c.getInt(c.getColumnIndexOrThrow("paginas")),
        formato = c.getString(c.getColumnIndexOrThrow("formato")),
        tienePdfFondo = c.getInt(c.getColumnIndexOrThrow("tiene_pdf_fondo")) != 0,
        modificadoMs = c.getLong(c.getColumnIndexOrThrow("modificado_ms")),
        hashLocal = c.getString(c.getColumnIndexOrThrow("hash_local")),
        estadoSync = c.getString(c.getColumnIndexOrThrow("estado_sync")),
        driveXoppId = c.getString(c.getColumnIndexOrThrow("drive_xopp_id")),
        drivePdfId = c.getString(c.getColumnIndexOrThrow("drive_pdf_id")),
        driveBgId = c.getString(c.getColumnIndexOrThrow("drive_bg_id")),
        etiquetas = c.getString(c.getColumnIndexOrThrow("etiquetas")),
        rutaPreview = c.getString(c.getColumnIndexOrThrow("ruta_preview")),
        estiloPapel = c.getString(c.getColumnIndexOrThrow("estilo_papel")),
        paginaActual = c.getInt(c.getColumnIndexOrThrow("pagina_actual")),
    )

    companion object {
        const val NOMBRE_BD = "apuntes_catalogo.sqlite3"
        const val TABLA_CUADERNOS = "cuadernos"
        const val VERSION_BD = 2

        @Volatile
        private var instancia: BaseDatosApuntes? = null

        fun obtener(context: Context): BaseDatosApuntes {
            return instancia ?: synchronized(this) {
                instancia ?: BaseDatosApuntes(context.applicationContext).also { instancia = it }
            }
        }

        /**
         * Convierte texto libre en una consulta FTS5 segura por prefijo (idéntica a `_expresion_fts`
         * de `conexion/almacen.py` en Windows).
         */
        fun construirExpresionFts(consulta: String): String {
            val piezas = ArrayList<String>()
            for (palabra in consulta.trim().split(Regex("\\s+"))) {
                val limpia = buildString {
                    for (ch in palabra) {
                        if (ch.isLetterOrDigit() || ch == '-' || ch == '_') {
                            append(ch)
                        }
                    }
                }
                if (limpia.isNotEmpty()) {
                    piezas.add("\"$limpia\"*")
                }
            }
            return piezas.joinToString(" ")
        }

        /** Convierte texto libre en una consulta FTS4 (`unicode61`) segura por prefijo. */
        fun construirExpresionFts4(consulta: String): String {
            val piezas = ArrayList<String>()
            val token = StringBuilder()
            for (ch in consulta.trim()) {
                if (ch.isLetterOrDigit()) {
                    token.append(ch)
                } else if (token.isNotEmpty()) {
                    piezas.add("${token}*")
                    token.setLength(0)
                }
            }
            if (token.isNotEmpty()) {
                piezas.add("${token}*")
            }
            return piezas.joinToString(" ")
        }

        /** Normaliza texto eliminando tildes y diacríticos para búsquedas insensibles a acentos. */
        fun normalizarSinAcentos(texto: String): String {
            val nfd = Normalizer.normalize(texto, Normalizer.Form.NFD)
            val sb = StringBuilder(nfd.length)
            for (ch in nfd) {
                if (Character.getType(ch) != Character.NON_SPACING_MARK.toInt()) {
                    sb.append(ch.lowercaseChar())
                }
            }
            return sb.toString().replace(Regex("\\s+"), " ").trim()
        }
    }
}
