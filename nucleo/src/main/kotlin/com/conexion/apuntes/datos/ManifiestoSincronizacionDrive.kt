package com.conexion.apuntes.datos

import java.util.Locale

/**
 * Manifiesto compartido de materias sincronizado vía Google Drive (`Apuntes/materias.json`)
 * entre PC Escritorio, Laptop 2-en-1 y Tableta Android (0 dependencias `android.*` ni externas).
 */
data class ManifiestoMateriasDrive(
    val actualizadoUtc: Long = 0L,
    val materias: List<MateriaGuardada> = emptyList(),
    val ocultas: Set<String> = emptySet(),
    val cortasPersonalizadas: Map<String, String> = emptyMap(),
)

/**
 * Registro de baja (tombstone) de un cuaderno eliminado en cualquiera de los 3 dispositivos,
 * almacenado en `Apuntes/eliminados.json` para propagar eliminaciones de forma segura sin
 * afectar apuntes locales nuevos o editados con posterioridad.
 */
data class RegistroBajaNota(
    val docId: String = "",
    val tituloNorm: String = "",
    val nombreArchivoNorm: String = "",
    val materiaNorm: String = "",
    val eliminadoUtc: Long = 0L,
)

/** Manifiesto compartido de eliminaciones (`Apuntes/eliminados.json`). */
data class ManifiestoEliminadosDrive(
    val actualizadoUtc: Long = 0L,
    val bajas: List<RegistroBajaNota> = emptyList(),
)

/**
 * Codec JSON puro JVM + reglas compartidas de sincronización de materias (`materias.json`),
 * deduplicación de alias (`Arqui` ↔ `Arquitectura de Computadores`) y propagación segura
 * de eliminaciones (`eliminados.json`) entre Windows y Android.
 */
object ManifiestoSincronizacionDrive {

    const val ARCHIVO_MATERIAS = "materias.json"
    const val ARCHIVO_ELIMINADOS = "eliminados.json"
    const val RETENCION_BAJAS_MS: Long = 90L * 24L * 60L * 60L * 1000L
    const val TOLERANCIA_RELOJ_BAJA_MS: Long = 5_000L

    private val REGEX_PREFIJO_FECHA = Regex("^\\d{4}-\\d{2}-\\d{2}[_\\-\\s]+")

    /**
     * Pares de alias conocidos heredados de fábrica / `conexion.toml` para unificar carpetas
     * equivalentes (`Arqui` y `Arquitectura de Computadores`) y evitar duplicados en la sidebar
     * o resurrecciones al eliminar una materia.
     */
    val ALIAS_FABRICA: List<Pair<String, String>> = listOf(
        "arquitectura de computadores" to "arqui",
        "arquitectura de computadores" to "arquitectura",
        "calculo ii" to "calc",
        "estadistica y probabilidad" to "estad",
        "estadistica y probabilidad" to "estadistica",
        "estructuras discretas" to "discretas",
        "modelamiento e integracion de sistemas" to "modelado",
        "sistemas organizacionales" to "sisorg",
        "sistemas organizacionales" to "organizacionales",
    )

    /** Devuelve la clave canónica de una materia unificando alias conocidos (ej. `arqui` → `arquitectura de computadores`). */
    fun claveCanonicaMateria(texto: String): String {
        val k = GestorMateriasPuro.normalizarClave(texto)
        if (k.isEmpty()) return ""
        for ((canon, alias) in ALIAS_FABRICA) {
            if (k == canon || k == alias) return canon
        }
        return k
    }

    /** Devuelve todas las claves equivalentes (nombre + aliases conocidos) para ocultar/emparejar sin resurrección. */
    fun clavesEquivalentesMateria(nombre: String, corto: String = ""): Set<String> {
        val out = LinkedHashSet<String>()
        val kN = GestorMateriasPuro.normalizarClave(nombre)
        val kC = GestorMateriasPuro.normalizarClave(corto)
        if (kN.isNotEmpty()) out.add(kN)
        if (kC.isNotEmpty()) out.add(kC)
        val canonN = if (kN.isNotEmpty()) claveCanonicaMateria(kN) else ""
        val canonC = if (kC.isNotEmpty()) claveCanonicaMateria(kC) else ""
        for ((canon, alias) in ALIAS_FABRICA) {
            if (canon == canonN || canon == canonC) {
                out.add(canon)
                out.add(alias)
            }
        }
        return out
    }

    /** Expande un conjunto de materias ocultas incluyendo todos sus alias equivalentes conocidos. */
    fun expandirOcultasConAliases(ocultas: Set<String>): Set<String> {
        if (ocultas.isEmpty()) return emptySet()
        val out = LinkedHashSet<String>(ocultas.size * 2)
        for (raw in ocultas) {
            val k = GestorMateriasPuro.normalizarClave(raw)
            if (k.isEmpty()) continue
            out.add(k)
            val canon = claveCanonicaMateria(k)
            out.add(canon)
            for ((c, a) in ALIAS_FABRICA) {
                if (c == canon) {
                    out.add(c)
                    out.add(a)
                }
            }
        }
        return out
    }

    /** Normaliza el título o nombre de archivo de una nota (sin fecha `YYYY-MM-DD_`, sin extensión ni tildes). */
    fun normalizarTituloNota(texto: String): String {
        var s = texto.trim()
        if (s.isEmpty()) return ""
        val low = s.lowercase(Locale.ROOT)
        s = when {
            low.endsWith(".xopp.bg.pdf") -> s.substring(0, s.length - 12)
            low.endsWith(".xopp") -> s.substring(0, s.length - 5)
            low.endsWith(".pdf") -> s.substring(0, s.length - 4)
            else -> s
        }
        s = REGEX_PREFIJO_FECHA.replaceFirst(s, "").trim()
        return GestorMateriasPuro.normalizarClave(s)
    }

    /** Crea un [RegistroBajaNota] normalizado a partir de los metadatos de un apunte eliminado. */
    fun crearRegistroBaja(
        docId: String = "",
        titulo: String = "",
        nombreArchivo: String = "",
        materia: String = "",
        eliminadoUtc: Long = System.currentTimeMillis(),
    ): RegistroBajaNota = RegistroBajaNota(
        docId = docId.trim(),
        tituloNorm = normalizarTituloNota(titulo),
        nombreArchivoNorm = normalizarTituloNota(nombreArchivo),
        materiaNorm = claveCanonicaMateria(materia),
        eliminadoUtc = eliminadoUtc,
    )

    /** Registra una o varias bajas en [actual] manteniendo el historial limpio (máximo 90 días). */
    fun registrarBajas(
        actual: ManifiestoEliminadosDrive,
        nuevas: List<RegistroBajaNota>,
        ahoraMs: Long = System.currentTimeMillis(),
    ): ManifiestoEliminadosDrive {
        val otro = ManifiestoEliminadosDrive(actualizadoUtc = ahoraMs, bajas = nuevas)
        return fusionarEliminados(actual, otro, ahoraMs)
    }

    /** Fusiona dos manifiestos de eliminaciones conservando la fecha más reciente por `docId`/título y purgando > 90 días. */
    fun fusionarEliminados(
        a: ManifiestoEliminadosDrive,
        b: ManifiestoEliminadosDrive,
        ahoraMs: Long = System.currentTimeMillis(),
    ): ManifiestoEliminadosDrive {
        val limite = ahoraMs - RETENCION_BAJAS_MS
        val porClave = LinkedHashMap<String, RegistroBajaNota>()
        for (item in a.bajas + b.bajas) {
            if (item.eliminadoUtc <= 0L || item.eliminadoUtc < limite) continue
            val clave = when {
                item.docId.isNotBlank() -> "id:${item.docId.trim().lowercase(Locale.ROOT)}"
                item.tituloNorm.isNotBlank() -> "t:${item.tituloNorm}|${item.materiaNorm}"
                item.nombreArchivoNorm.isNotBlank() -> "f:${item.nombreArchivoNorm}|${item.materiaNorm}"
                else -> continue
            }
            val prev = porClave[clave]
            if (prev == null || item.eliminadoUtc >= prev.eliminadoUtc) {
                porClave[clave] = item
            }
        }
        val ordenadas = porClave.values.sortedByDescending { it.eliminadoUtc }.take(500)
        val ts = maxOf(a.actualizadoUtc, b.actualizadoUtc, ordenadas.firstOrNull()?.eliminadoUtc ?: 0L)
        return ManifiestoEliminadosDrive(actualizadoUtc = ts, bajas = ordenadas)
    }

    /**
     * Determina si un cuaderno local debe eliminarse por una baja registrada en Drive.
     * Solo aplica si `baja.eliminadoUtc + tolerancia >= modificadoLocalMs` para proteger
     * apuntes editados o recreados después de la eliminación.
     */
    fun buscarBajaAplicable(
        bajas: List<RegistroBajaNota>,
        docId: String,
        titulo: String,
        nombreArchivo: String = "",
        materia: String = "",
        modificadoLocalMs: Long = 0L,
        toleranciaMs: Long = TOLERANCIA_RELOJ_BAJA_MS,
    ): RegistroBajaNota? {
        if (bajas.isEmpty()) return null
        val idNorm = docId.trim()
        val titNorm = normalizarTituloNota(titulo)
        val archNorm = normalizarTituloNota(nombreArchivo)
        val matNorm = claveCanonicaMateria(materia)

        for (baja in bajas) {
            if (baja.eliminadoUtc + toleranciaMs < modificadoLocalMs) continue

            if (idNorm.isNotEmpty() && baja.docId.isNotEmpty() &&
                baja.docId.equals(idNorm, ignoreCase = true)
            ) {
                return baja
            }

            val coincideNombre = (titNorm.isNotEmpty() && (titNorm == baja.tituloNorm || titNorm == baja.nombreArchivoNorm)) ||
                (archNorm.isNotEmpty() && (archNorm == baja.nombreArchivoNorm || archNorm == baja.tituloNorm))
            if (coincideNombre) {
                val coincideMat = baja.materiaNorm.isEmpty() || matNorm.isEmpty() ||
                    baja.materiaNorm == matNorm || baja.materiaNorm == "sin clasificar" || matNorm == "sin clasificar"
                if (coincideMat) {
                    return baja
                }
            }
        }
        return null
    }

    // =========================================================================
    // Serialización y parsing JSON puro JVM (0 dependencias externas)
    // =========================================================================

    fun codificarMateriasJson(m: ManifiestoMateriasDrive): String {
        val sb = StringBuilder(512)
        sb.append("{\n")
        sb.append("  \"version\": 1,\n")
        sb.append("  \"actualizadoUtc\": ").append(m.actualizadoUtc).append(",\n")
        sb.append("  \"materias\": [")
        m.materias.forEachIndexed { idx, mat ->
            if (idx > 0) sb.append(',')
            sb.append("\n    {")
            sb.append("\"nombre\": ").append(jsonString(mat.nombre))
            sb.append(", \"corto\": ").append(jsonString(mat.corto))
            if (mat.colorArgb != null) {
                sb.append(", \"colorArgb\": ").append(mat.colorArgb)
            }
            sb.append('}')
        }
        if (m.materias.isNotEmpty()) sb.append("\n  ")
        sb.append("],\n")

        val ocultasLimpias = m.ocultas.map { GestorMateriasPuro.normalizarClave(it) }
            .filter { it.isNotEmpty() }
            .distinct()
            .sorted()
        sb.append("  \"ocultas\": [")
        ocultasLimpias.forEachIndexed { idx, k ->
            if (idx > 0) sb.append(", ")
            sb.append(jsonString(k))
        }
        sb.append("],\n")

        sb.append("  \"cortasPersonalizadas\": {")
        val entries = m.cortasPersonalizadas.entries.sortedBy { it.key }
        entries.forEachIndexed { idx, (k, v) ->
            if (idx > 0) sb.append(", ")
            sb.append(jsonString(k)).append(": ").append(jsonString(v))
        }
        sb.append("}\n")
        sb.append("}\n")
        return sb.toString()
    }

    fun decodificarMateriasJson(json: String): ManifiestoMateriasDrive? {
        val root = parsearObjetoJson(json) ?: return null
        val actualizado = (root["actualizadoUtc"] as? Number)?.toLong() ?: 0L

        val materias = ArrayList<MateriaGuardada>()
        val rawMats = root["materias"] as? List<*>
        if (rawMats != null) {
            for (item in rawMats) {
                val obj = item as? Map<*, *> ?: continue
                val nombre = (obj["nombre"] as? String)?.trim().orEmpty()
                if (nombre.isEmpty() || GestorMateriasPuro.esNombreReservado(nombre)) continue
                val corto = (obj["corto"] as? String)?.trim().orEmpty().ifEmpty { nombre }
                val color = (obj["colorArgb"] as? Number)?.toInt()
                materias.add(MateriaGuardada(nombre = nombre, corto = corto, colorArgb = color))
            }
        }

        val ocultas = LinkedHashSet<String>()
        val rawOcultas = root["ocultas"] as? List<*>
        if (rawOcultas != null) {
            for (item in rawOcultas) {
                val k = GestorMateriasPuro.normalizarClave((item as? String).orEmpty())
                if (k.isNotEmpty()) ocultas.add(k)
            }
        }

        val cortas = LinkedHashMap<String, String>()
        val rawCortas = root["cortasPersonalizadas"] as? Map<*, *>
        if (rawCortas != null) {
            for ((k, v) in rawCortas) {
                val ks = (k as? String)?.trim().orEmpty()
                val vs = (v as? String)?.trim().orEmpty()
                if (ks.isNotEmpty() && vs.isNotEmpty()) cortas[ks] = vs
            }
        }

        return ManifiestoMateriasDrive(
            actualizadoUtc = actualizado,
            materias = materias,
            ocultas = ocultas,
            cortasPersonalizadas = cortas,
        )
    }

    fun codificarEliminadosJson(m: ManifiestoEliminadosDrive): String {
        val sb = StringBuilder(512)
        sb.append("{\n")
        sb.append("  \"version\": 1,\n")
        sb.append("  \"actualizadoUtc\": ").append(m.actualizadoUtc).append(",\n")
        sb.append("  \"bajas\": [")
        m.bajas.forEachIndexed { idx, b ->
            if (idx > 0) sb.append(',')
            sb.append("\n    {")
            sb.append("\"docId\": ").append(jsonString(b.docId))
            sb.append(", \"tituloNorm\": ").append(jsonString(b.tituloNorm))
            sb.append(", \"nombreArchivoNorm\": ").append(jsonString(b.nombreArchivoNorm))
            sb.append(", \"materiaNorm\": ").append(jsonString(b.materiaNorm))
            sb.append(", \"eliminadoUtc\": ").append(b.eliminadoUtc)
            sb.append('}')
        }
        if (m.bajas.isNotEmpty()) sb.append("\n  ")
        sb.append("]\n")
        sb.append("}\n")
        return sb.toString()
    }

    fun decodificarEliminadosJson(json: String): ManifiestoEliminadosDrive? {
        val root = parsearObjetoJson(json) ?: return null
        val actualizado = (root["actualizadoUtc"] as? Number)?.toLong() ?: 0L
        val bajas = ArrayList<RegistroBajaNota>()
        val rawBajas = root["bajas"] as? List<*>
        if (rawBajas != null) {
            for (item in rawBajas) {
                val obj = item as? Map<*, *> ?: continue
                val docId = (obj["docId"] as? String)?.trim().orEmpty()
                val tit = normalizarTituloNota((obj["tituloNorm"] as? String).orEmpty())
                val arch = normalizarTituloNota((obj["nombreArchivoNorm"] as? String).orEmpty())
                val mat = claveCanonicaMateria((obj["materiaNorm"] as? String).orEmpty())
                val ts = (obj["eliminadoUtc"] as? Number)?.toLong() ?: 0L
                if (ts > 0L && (docId.isNotEmpty() || tit.isNotEmpty() || arch.isNotEmpty())) {
                    bajas.add(
                        RegistroBajaNota(
                            docId = docId,
                            tituloNorm = tit,
                            nombreArchivoNorm = arch,
                            materiaNorm = mat,
                            eliminadoUtc = ts,
                        ),
                    )
                }
            }
        }
        return ManifiestoEliminadosDrive(actualizadoUtc = actualizado, bajas = bajas)
    }

    private fun jsonString(s: String): String {
        val sb = StringBuilder(s.length + 2)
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
        return sb.toString()
    }

    @Suppress("UNCHECKED_CAST")
    private fun parsearObjetoJson(texto: String): Map<String, Any?>? {
        return try {
            val p = LectorJsonMinimo(texto)
            p.saltarEspacios()
            val v = p.leerValor()
            v as? Map<String, Any?>
        } catch (_: Throwable) {
            null
        }
    }

    private class LectorJsonMinimo(private val s: String) {
        private var pos = 0

        fun saltarEspacios() {
            while (pos < s.length) {
                val c = s[pos]
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\uFEFF') pos++ else break
            }
        }

        fun leerValor(): Any? {
            saltarEspacios()
            if (pos >= s.length) throw IllegalArgumentException("EOF")
            return when (val c = s[pos]) {
                '{' -> leerObjeto()
                '[' -> leerArreglo()
                '"' -> leerCadena()
                't' -> { consumirLiteral("true"); true }
                'f' -> { consumirLiteral("false"); false }
                'n' -> { consumirLiteral("null"); null }
                '-', in '0'..'9' -> leerNumero()
                else -> throw IllegalArgumentException("Carácter inesperado: $c")
            }
        }

        private fun leerObjeto(): Map<String, Any?> {
            pos++ // '{'
            val mapa = LinkedHashMap<String, Any?>()
            saltarEspacios()
            if (pos < s.length && s[pos] == '}') {
                pos++
                return mapa
            }
            while (pos < s.length) {
                saltarEspacios()
                val clave = leerCadena()
                saltarEspacios()
                if (pos >= s.length || s[pos] != ':') throw IllegalArgumentException("Esperaba ':'")
                pos++
                val valor = leerValor()
                mapa[clave] = valor
                saltarEspacios()
                if (pos < s.length && s[pos] == ',') {
                    pos++
                    continue
                }
                if (pos < s.length && s[pos] == '}') {
                    pos++
                    return mapa
                }
                throw IllegalArgumentException("Esperaba ',' o '}'")
            }
            throw IllegalArgumentException("Objeto sin cierre")
        }

        private fun leerArreglo(): List<Any?> {
            pos++ // '['
            val lista = ArrayList<Any?>()
            saltarEspacios()
            if (pos < s.length && s[pos] == ']') {
                pos++
                return lista
            }
            while (pos < s.length) {
                lista.add(leerValor())
                saltarEspacios()
                if (pos < s.length && s[pos] == ',') {
                    pos++
                    continue
                }
                if (pos < s.length && s[pos] == ']') {
                    pos++
                    return lista
                }
                throw IllegalArgumentException("Esperaba ',' o ']'")
            }
            throw IllegalArgumentException("Arreglo sin cierre")
        }

        private fun leerCadena(): String {
            if (pos >= s.length || s[pos] != '"') throw IllegalArgumentException("Esperaba '\"'")
            pos++
            val sb = StringBuilder()
            while (pos < s.length) {
                val c = s[pos++]
                when {
                    c == '"' -> return sb.toString()
                    c == '\\' -> {
                        if (pos >= s.length) throw IllegalArgumentException("Escape incompleto")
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
                                if (pos + 4 > s.length) throw IllegalArgumentException("Unicode incompleto")
                                val hex = s.substring(pos, pos + 4)
                                pos += 4
                                sb.append(hex.toInt(16).toChar())
                            }
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(c)
                }
            }
            throw IllegalArgumentException("Cadena sin cierre")
        }

        private fun leerNumero(): Number {
            val ini = pos
            if (s[pos] == '-') pos++
            while (pos < s.length && s[pos] in '0'..'9') pos++
            var esDecimal = false
            if (pos < s.length && s[pos] == '.') {
                esDecimal = true
                pos++
                while (pos < s.length && s[pos] in '0'..'9') pos++
            }
            if (pos < s.length && (s[pos] == 'e' || s[pos] == 'E')) {
                esDecimal = true
                pos++
                if (pos < s.length && (s[pos] == '+' || s[pos] == '-')) pos++
                while (pos < s.length && s[pos] in '0'..'9') pos++
            }
            val token = s.substring(ini, pos)
            return if (esDecimal) token.toDouble() else token.toLong()
        }

        private fun consumirLiteral(lit: String) {
            if (!s.startsWith(lit, pos)) throw IllegalArgumentException("Literal inválido")
            pos += lit.length
        }
    }
}
