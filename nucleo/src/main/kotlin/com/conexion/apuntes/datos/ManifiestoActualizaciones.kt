package com.conexion.apuntes.datos

import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.Locale

/**
 * Metadatos de un paquete de actualización disponible en `Apuntes/app/actualizaciones.json`.
 */
data class PaqueteActualizacion(
    val versionCode: Int,
    val versionName: String,
    val archivo: String,
    val archivoPortable: String = "",
    val sha256: String = "",
    val sha256Portable: String = "",
    val bytes: Long = 0L,
    val bytesPortable: Long = 0L,
    val notas: String = "",
    val publicadoUtc: Long = 0L,
)

/**
 * Manifiesto compartido `Apuntes/app/actualizaciones.json` leído tanto por Windows (PC/Laptop)
 * como por Android (Honor Pad 9 y cualquier tableta Android 7.0+) vía Google Drive.
 */
data class ManifiestoActualizaciones(
    val version: Int = 1,
    val windows: PaqueteActualizacion? = null,
    val android: PaqueteActualizacion? = null,
) {
    /**
     * Codec JSON puro JVM (0 dependencias externas) + verificación de versión e integridad `SHA-256`
     * para el auto-actualizador multiplataforma (`F3.A9`).
     */
    companion object {

    const val CARPETA_APP = "app"
    const val ARCHIVO_MANIFIESTO = "actualizaciones.json"

    /**
     * Determina si [paquete] representa una versión estrictamente más nueva que la instalada.
     * Prioriza `versionCode` entero monotónico y usa comparación SemVer como respaldo si coinciden.
     */
    fun hayActualizacionDisponible(
        paquete: PaqueteActualizacion?,
        versionCodeActual: Int,
        versionNameActual: String,
    ): Boolean {
        if (paquete == null) return false
        if (paquete.archivo.isBlank() && paquete.archivoPortable.isBlank()) return false
        if (paquete.versionCode > versionCodeActual) return true
        if (paquete.versionCode < versionCodeActual) return false
        return compararSemVer(paquete.versionName, versionNameActual) > 0
    }

    /** Compara versiones numéricas tipo `1.0.2` vs `1.0.10` (`> 0` si `a > b`). */
    fun compararSemVer(a: String, b: String): Int {
        val pa = parsearSemVer(a)
        val pb = parsearSemVer(b)
        val maxLen = maxOf(pa.size, pb.size)
        for (i in 0 until maxLen) {
            val va = pa.getOrElse(i) { 0 }
            val vb = pb.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }

    private fun parsearSemVer(raw: String): List<Int> {
        val limpio = raw.trim().removePrefix("v").removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
        if (limpio.isEmpty()) return emptyList()
        return limpio.split('.').map { parte ->
            parte.filter { it.isDigit() }.toIntOrNull() ?: 0
        }
    }

    /** Calcula el hash `SHA-256` en minúsculas de [archivo] leyendo en bloques de 64 KB. */
    fun calcularSha256(archivo: File): String {
        if (!archivo.isFile) return ""
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        FileInputStream(archivo).use { fis ->
            while (true) {
                val n = fis.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        val digest = md.digest()
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            sb.append(String.format(Locale.US, "%02x", b.toInt() and 0xFF))
        }
        return sb.toString()
    }

    /**
     * Verifica la integridad `SHA-256` de [archivo].
     * Si [sha256Esperado] está vacío o no tiene 64 hexadecimales válidos, devuelve `false` por seguridad.
     */
    fun verificarSha256(archivo: File, sha256Esperado: String): Boolean {
        val esperado = sha256Esperado.trim().lowercase(Locale.ROOT)
        if (esperado.length != 64 || !esperado.all { it in '0'..'9' || it in 'a'..'f' }) {
            return false
        }
        if (!archivo.isFile || archivo.length() <= 0L) return false
        return calcularSha256(archivo) == esperado
    }

    /** Formatea tamaño en MB legible para la UI (`"73.4 MB"`, `"18.9 MB"`). */
    fun formatearTamanoMb(bytes: Long): String {
        if (bytes <= 0L) return ""
        val mb = bytes.toDouble() / (1024.0 * 1024.0)
        return String.format(Locale.US, "%.1f MB", mb)
    }

    // --- Codec JSON puro JVM ---

    fun codificarJson(m: ManifiestoActualizaciones): String {
        val sb = StringBuilder(512)
        sb.append("{\n")
        sb.append("  \"version\": ").append(m.version)
        if (m.windows != null) {
            sb.append(",\n  \"windows\": ")
            escribirPaquete(sb, m.windows)
        }
        if (m.android != null) {
            sb.append(",\n  \"android\": ")
            escribirPaquete(sb, m.android)
        }
        sb.append("\n}\n")
        return sb.toString()
    }

    private fun escribirPaquete(sb: StringBuilder, p: PaqueteActualizacion) {
        sb.append("{\n")
        sb.append("    \"versionCode\": ").append(p.versionCode).append(",\n")
        sb.append("    \"versionName\": \"").append(escaparJson(p.versionName)).append("\",\n")
        sb.append("    \"archivo\": \"").append(escaparJson(p.archivo)).append("\",\n")
        if (p.archivoPortable.isNotBlank()) {
            sb.append("    \"archivoPortable\": \"").append(escaparJson(p.archivoPortable)).append("\",\n")
        }
        sb.append("    \"sha256\": \"").append(escaparJson(p.sha256.lowercase(Locale.ROOT))).append("\",\n")
        if (p.sha256Portable.isNotBlank()) {
            sb.append("    \"sha256Portable\": \"").append(escaparJson(p.sha256Portable.lowercase(Locale.ROOT))).append("\",\n")
        }
        sb.append("    \"bytes\": ").append(p.bytes).append(",\n")
        if (p.bytesPortable > 0L) {
            sb.append("    \"bytesPortable\": ").append(p.bytesPortable).append(",\n")
        }
        sb.append("    \"notas\": \"").append(escaparJson(p.notas)).append("\",\n")
        sb.append("    \"publicadoUtc\": ").append(p.publicadoUtc).append("\n")
        sb.append("  }")
    }

    fun decodificarJson(json: String): ManifiestoActualizaciones? {
        if (json.isBlank()) return null
        val raiz = try {
            MiniJsonParser(json).leerValor() as? Map<*, *>
        } catch (_: Throwable) {
            null
        } ?: return null

        val version = (raiz["version"] as? Number)?.toInt() ?: 1
        val windows = parsearPaquete(raiz["windows"] as? Map<*, *>)
        val android = parsearPaquete(raiz["android"] as? Map<*, *>)
        if (windows == null && android == null) return null
        return ManifiestoActualizaciones(
            version = version,
            windows = windows,
            android = android,
        )
    }

    private fun parsearPaquete(mapa: Map<*, *>?): PaqueteActualizacion? {
        if (mapa == null) return null
        val versionCode = (mapa["versionCode"] as? Number)?.toInt() ?: return null
        val versionName = (mapa["versionName"] as? String)?.trim().orEmpty()
        val archivo = (mapa["archivo"] as? String)?.trim().orEmpty()
        val archivoPortable = (mapa["archivoPortable"] as? String)?.trim().orEmpty()
        if (versionCode <= 0 || (archivo.isBlank() && archivoPortable.isBlank())) return null
        return PaqueteActualizacion(
            versionCode = versionCode,
            versionName = versionName.ifBlank { versionCode.toString() },
            archivo = archivo,
            archivoPortable = archivoPortable,
            sha256 = (mapa["sha256"] as? String)?.trim().orEmpty().lowercase(Locale.ROOT),
            sha256Portable = (mapa["sha256Portable"] as? String)?.trim().orEmpty().lowercase(Locale.ROOT),
            bytes = (mapa["bytes"] as? Number)?.toLong() ?: 0L,
            bytesPortable = (mapa["bytesPortable"] as? Number)?.toLong() ?: 0L,
            notas = (mapa["notas"] as? String)?.trim().orEmpty(),
            publicadoUtc = (mapa["publicadoUtc"] as? Number)?.toLong() ?: 0L,
        )
    }

    private fun escaparJson(s: String): String {
        val sb = StringBuilder(s.length + 8)
        for (c in s) {
            when (c) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (c.code < 0x20) {
                    sb.append(String.format(Locale.US, "\\u%04x", c.code))
                } else {
                    sb.append(c)
                }
            }
        }
        return sb.toString()
    }

    private class MiniJsonParser(private val src: String) {
        private var pos = 0

        fun leerValor(): Any? {
            saltarEspacios()
            if (pos >= src.length) return null
            return when (src[pos]) {
                '{' -> leerObjeto()
                '[' -> leerLista()
                '"' -> leerCadena()
                't', 'f' -> leerBooleano()
                'n' -> leerNull()
                else -> leerNumero()
            }
        }

        private fun leerObjeto(): Map<String, Any?> {
            pos++ // '{'
            val map = LinkedHashMap<String, Any?>()
            saltarEspacios()
            if (pos < src.length && src[pos] == '}') {
                pos++
                return map
            }
            while (pos < src.length) {
                saltarEspacios()
                val clave = leerCadena()
                saltarEspacios()
                if (pos < src.length && src[pos] == ':') pos++
                val valor = leerValor()
                map[clave] = valor
                saltarEspacios()
                if (pos < src.length && src[pos] == ',') {
                    pos++
                } else if (pos < src.length && src[pos] == '}') {
                    pos++
                    break
                } else {
                    break
                }
            }
            return map
        }

        private fun leerLista(): List<Any?> {
            pos++ // '['
            val lista = ArrayList<Any?>()
            saltarEspacios()
            if (pos < src.length && src[pos] == ']') {
                pos++
                return lista
            }
            while (pos < src.length) {
                lista.add(leerValor())
                saltarEspacios()
                if (pos < src.length && src[pos] == ',') {
                    pos++
                } else if (pos < src.length && src[pos] == ']') {
                    pos++
                    break
                } else {
                    break
                }
            }
            return lista
        }

        private fun leerCadena(): String {
            if (pos >= src.length || src[pos] != '"') return ""
            pos++
            val sb = StringBuilder()
            while (pos < src.length) {
                val c = src[pos++]
                if (c == '"') break
                if (c == '\\' && pos < src.length) {
                    val esc = src[pos++]
                    when (esc) {
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'u' -> if (pos + 4 <= src.length) {
                            val hex = src.substring(pos, pos + 4)
                            pos += 4
                            hex.toIntOrNull(16)?.let { sb.append(it.toChar()) }
                        }
                        else -> sb.append(esc)
                    }
                } else {
                    sb.append(c)
                }
            }
            return sb.toString()
        }

        private fun leerBooleano(): Boolean {
            return if (src.startsWith("true", pos)) {
                pos += 4
                true
            } else {
                pos += 5
                false
            }
        }

        private fun leerNull(): Any? {
            if (src.startsWith("null", pos)) pos += 4
            return null
        }

        private fun leerNumero(): Number {
            val inicio = pos
            while (pos < src.length && src[pos] in "-0123456789.eE+") pos++
            val tok = src.substring(inicio, pos)
            return tok.toLongOrNull() ?: tok.toDoubleOrNull() ?: 0L
        }

        private fun saltarEspacios() {
            while (pos < src.length && src[pos] <= ' ') pos++
        }
    }
    }
}
