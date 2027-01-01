package com.conexion.apuntes.desktop.datos

import com.conexion.apuntes.datos.GestorMateriasPuro
import com.conexion.apuntes.datos.ManifiestoSincronizacionDrive
import com.conexion.apuntes.datos.MateriaGuardada
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.SecureRandom
import java.util.Locale

/**
 * Configuración unificada de Apuntes Windows 100% retrocompatible con `conexion.toml` (`conexion/config.py`):
 * - Soporta `[rutas]` (`raiz = "auto"`, `buzon_tableta = "auto"`, `entrada`, `apuntes`, `duplicados`),
 * - `[pc]` (`archivar = true/false`),
 * - `[servidor]` (`puerto = 8787`, `clave`),
 * - `[portapapeles]` (`activo`, `intervalo`, `limite_kb`),
 * - `[ocr]` (`motor`, `idioma`, `tesseract`, `idiomas`),
 * - `[materias]`, `[materias_cortas]`, más secciones opcionales `[materias_colores]` y `[materias_ocultas]`
 *   para sincronizar la edición de materias con [GestorMateriasPuro].
 *
 * Garantía: el índice SQLite (`baseDatosLocal`) siempre se resuelve fuera de Google Drive
 * (`%LOCALAPPDATA%\Apuntes\indice.sqlite3`), nunca dentro de `Mi unidad\`.
 */
data class ConfigConexionDesktop(
    val raiz: File,
    val entrada: File,
    val apuntes: File,
    val duplicados: File,
    val baseDatosLocal: File,
    val buzonTableta: File? = null,
    val archivar: Boolean = true,
    val puerto: Int = 8787,
    val clave: String = "",
    val portapapelesActivo: Boolean = true,
    val portapapelesIntervaloSeg: Double = 0.7,
    val portapapelesLimiteKb: Int = 100,
    val ocrMotor: String = "ninguno",
    val ocrTesseract: String = "tesseract",
    val ocrIdiomas: String = "spa+eng",
    val ocrIdioma: String = "es",
    val credenciales: File = File("credenciales"),
    val materiasAlias: Map<String, String> = emptyMap(),
    val materiasCortas: Map<String, String> = emptyMap(),
    val materiasColoresHex: Map<String, String> = emptyMap(),
    val materiasOcultas: Set<String> = emptySet(),
    val driveDetectado: Boolean = false,
) {
    /** Todas las bandejas de entrada disponibles (`Entrada/` + `Apuntes-tableta/` si existe en Drive). */
    val bandejas: List<File>
        get() = buildList {
            add(entrada)
            if (buzonTableta != null && buzonTableta.isDirectory) {
                add(buzonTableta)
            }
        }

    /** Crea directorios necesarios sin tocar la ubicación de `baseDatosLocal`. */
    fun prepararDirectorios() {
        listOf(raiz, entrada, apuntes, duplicados).forEach { it.mkdirs() }
        baseDatosLocal.parentFile?.mkdirs()
    }

    /** Convierte las secciones `[materias]` / `[materias_cortas]` / `[materias_colores]` a lista [MateriaGuardada]. */
    fun aMateriasGuardadas(): List<MateriaGuardada> {
        val porClave = LinkedHashMap<String, MateriaGuardada>()
        val nombresUnicos = LinkedHashSet<String>()
        materiasAlias.values.forEach { if (it.isNotBlank()) nombresUnicos.add(it.trim()) }
        materiasCortas.keys.forEach { if (it.isNotBlank()) nombresUnicos.add(it.trim()) }
        materiasColoresHex.keys.forEach { if (it.isNotBlank()) nombresUnicos.add(it.trim()) }

        for (nombre in nombresUnicos) {
            val clave = GestorMateriasPuro.normalizarClave(nombre)
            if (clave.isEmpty() || clave in materiasOcultas) continue
            val corto = materiasCortas[nombre]
                ?: materiasCortas.entries.firstOrNull { GestorMateriasPuro.normalizarClave(it.key) == clave }?.value
                ?: materiasAlias.entries
                    .filter { GestorMateriasPuro.normalizarClave(it.value) == clave }
                    .minByOrNull { it.key.length }
                    ?.key
                ?: nombre
            val colorArgb = parsearHexArgb(materiasColoresHex[nombre])
                ?: parsearHexArgb(materiasColoresHex.entries.firstOrNull { GestorMateriasPuro.normalizarClave(it.key) == clave }?.value)
            porClave[clave] = MateriaGuardada(
                nombre = nombre,
                corto = corto,
                colorArgb = colorArgb,
            )
        }
        return porClave.values.toList()
    }

    companion object {
        private val PALETA_MATERIAS_ARGB = intArrayOf(
            0xFF007AFF.toInt(),
            0xFF7D63D9.toInt(),
            0xFF309C74.toInt(),
            0xFFE07A38.toInt(),
            0xFFC8567D.toInt(),
            0xFF4B8FA3.toInt(),
            0xFFD65A4F.toInt(),
            0xFF7B8F4E.toInt(),
        )

        internal fun parsearHexArgb(hex: String?): Int? {
            if (hex.isNullOrBlank()) return null
            val limpio = hex.trim().removePrefix("#")
            return try {
                when (limpio.length) {
                    6 -> (0xFF shl 24) or limpio.toInt(16)
                    8 -> limpio.toLong(16).toInt()
                    else -> null
                }
            } catch (_: Throwable) {
                null
            }
        }
    }
}

/**
 * Lector y escritor de `conexion.toml` preservando comentarios (`W4.2`).
 */
object ConfigToml {

    val NOMBRES_MI_UNIDAD: List<String> = listOf("Mi unidad", "My Drive")
    const val CARPETA_APUNTES = "Apuntes"
    const val CARPETA_BUZON_TABLETA = "Apuntes-tableta"
    const val ALFABETO_CLAVE = "abcdefghjkmnpqrstuvwxyz23456789"

    private val random = SecureRandom()

    /** Lista unidades reales montadas en Windows (`A:\`..`Z:\`). */
    fun unidadesWindows(): List<File> =
        ('A'..'Z').mapNotNull { letra ->
            val root = File("$letra:\\")
            if (root.exists()) root else null
        }

    /** Busca una carpeta (`Apuntes` o `Apuntes-tableta`) dentro de `Mi unidad` / `My Drive` en cualquier letra. */
    fun buscarEnDrive(
        nombreCarpeta: String,
        unidades: List<File> = unidadesWindows(),
    ): File? {
        for (unidad in unidades) {
            for (etiqueta in NOMBRES_MI_UNIDAD) {
                val candidata = File(File(unidad, etiqueta), nombreCarpeta)
                if (candidata.isDirectory) {
                    return candidata
                }
            }
        }
        return null
    }

    /** Detecta automáticamente la carpeta raíz de Google Drive o devuelve respaldo local `<dirFallback>\Notas`. */
    fun detectarRaiz(
        dirFallback: File,
        unidades: List<File> = unidadesWindows(),
    ): Pair<File, Boolean> {
        val encontrada = buscarEnDrive(CARPETA_APUNTES, unidades)
        return if (encontrada != null) {
            encontrada to true
        } else {
            File(dirFallback, "Notas") to false
        }
    }

    /**
     * Localiza el `conexion.toml` activo:
     * 1. Junto al directorio de trabajo actual (instalación portable o raíz del monorepo),
     * 2. Hasta 2 niveles hacia arriba (ej. ejecutando desde `windows/` o `windows/app/` en desarrollo),
     * 3. Si no existe, en `%LOCALAPPDATA%\Apuntes\conexion.toml`.
     */
    fun localizarArchivoConfig(
        dirDatosApp: File,
        dirTrabajo: File = File(System.getProperty("user.dir") ?: "."),
    ): File {
        var dirActual: File? = dirTrabajo.absoluteFile
        repeat(3) {
            val candidato = dirActual?.let { File(it, "conexion.toml") }
            if (candidato != null && candidato.isFile) return candidato
            dirActual = dirActual?.parentFile
        }
        return File(dirDatosApp, "conexion.toml")
    }

    /** Lee [archivoToml] (si existe) y devuelve un [ConfigConexionDesktop] 100% compatible con `conexion.py`. */
    fun cargar(
        archivoToml: File,
        dirDatosApp: File,
        unidades: List<File> = unidadesWindows(),
    ): ConfigConexionDesktop {
        val secciones = if (archivoToml.isFile) {
            parsearToml(archivoToml.readText(StandardCharsets.UTF_8))
        } else {
            emptyMap()
        }

        val dirBaseRelativa = archivoToml.parentFile ?: dirDatosApp
        val rutas = secciones["rutas"].orEmpty()
        val pc = secciones["pc"].orEmpty()
        val servidor = secciones["servidor"].orEmpty()
        val papel = secciones["portapapeles"].orEmpty()
        val ocr = secciones["ocr"].orEmpty()
        val materiasRaw = secciones["materias"].orEmpty()
        val materiasCortasRaw = secciones["materias_cortas"].orEmpty()
        val materiasColoresRaw = secciones["materias_colores"].orEmpty()
        val materiasOcultasRaw = secciones["materias_ocultas"].orEmpty()

        val valorRaiz = asString(rutas["raiz"])
        val (raiz, driveDetectado) = if (valorRaiz.isNullOrBlank() || valorRaiz.equals("auto", ignoreCase = true)) {
            detectarRaiz(dirDatosApp, unidades)
        } else {
            val resuelta = resolverRuta(valorRaiz, dirBaseRelativa)
            resuelta to BaseDatosDesktop.esRutaDentroDeDrive(resuelta)
        }

        val valorBuzon = asString(rutas["buzon_tableta"]) ?: "auto"
        val buzon = when {
            valorBuzon.equals("auto", ignoreCase = true) -> buscarEnDrive(CARPETA_BUZON_TABLETA, unidades)
            valorBuzon.isNotBlank() -> resolverRuta(valorBuzon, dirBaseRelativa)
            else -> null
        }

        val subEntrada = asString(rutas["entrada"])?.takeIf { it.isNotBlank() } ?: "Entrada"
        val subApuntes = asString(rutas["apuntes"])?.takeIf { it.isNotBlank() } ?: "Clases"
        val subDuplicados = asString(rutas["duplicados"])?.takeIf { it.isNotBlank() } ?: "_Duplicados"

        // Invariante W4.2: el índice SQLite SIEMPRE se guarda localmente fuera de Google Drive
        val bdConfig = asString(rutas["base_datos"])?.takeIf { it.isNotBlank() && !it.equals("auto", ignoreCase = true) }
            ?.let { resolverRuta(it, dirBaseRelativa) }
            ?.takeUnless { BaseDatosDesktop.esRutaDentroDeDrive(it) }
        val baseDatosLocal = bdConfig ?: BaseDatosDesktop.rutaPorDefecto(dirDatosApp)

        val credenciales = asString(rutas["credenciales"])?.takeIf { it.isNotBlank() }
            ?.let { resolverRuta(it, dirBaseRelativa) }
            ?: File(dirBaseRelativa, "credenciales")

        val materiasAlias = LinkedHashMap<String, String>()
        for ((k, v) in materiasRaw) {
            val nombre = asString(v)?.trim().orEmpty()
            if (k.isNotBlank() && nombre.isNotEmpty()) {
                materiasAlias[k.lowercase(Locale.ROOT)] = nombre
            }
        }
        val materiasCortas = LinkedHashMap<String, String>()
        for ((k, v) in materiasCortasRaw) {
            val corto = asString(v)?.trim().orEmpty()
            if (k.isNotBlank() && corto.isNotEmpty()) {
                materiasCortas[k] = corto
            }
        }
        val materiasColores = LinkedHashMap<String, String>()
        for ((k, v) in materiasColoresRaw) {
            val hex = asString(v)?.trim().orEmpty()
            if (k.isNotBlank() && hex.isNotEmpty()) {
                materiasColores[k] = hex
            }
        }
        val materiasOcultas = LinkedHashSet<String>()
        for ((k, v) in materiasOcultasRaw) {
            if (asBoolean(v, true)) {
                val norm = GestorMateriasPuro.normalizarClave(k)
                if (norm.isNotEmpty()) materiasOcultas.add(norm)
            }
        }

        // Si es una instalación nueva sin `conexion.toml` (o sin `archivar` explícito) y otro equipo
        // ya figura como propietario archivador en Google Drive, arrancar seguro en modo Lector/Editor.
        val archivarPorDefecto = if (pc["archivar"] == null) {
            !hayOtroArchivadorRegistradoEnRaiz(raiz)
        } else {
            true
        }

        return ConfigConexionDesktop(
            raiz = raiz,
            entrada = File(raiz, subEntrada),
            apuntes = File(raiz, subApuntes),
            duplicados = File(raiz, subDuplicados),
            baseDatosLocal = baseDatosLocal,
            buzonTableta = buzon,
            archivar = asBoolean(pc["archivar"], archivarPorDefecto),
            puerto = asInt(servidor["puerto"], 8787).coerceIn(1024, 65535),
            clave = asString(servidor["clave"]).orEmpty(),
            portapapelesActivo = asBoolean(papel["activo"], true),
            portapapelesIntervaloSeg = asDouble(papel["intervalo"], 0.7).coerceIn(0.2, 10.0),
            portapapelesLimiteKb = asInt(papel["limite_kb"], 100).coerceIn(16, 16384),
            ocrMotor = asString(ocr["motor"]) ?: "ninguno",
            ocrTesseract = asString(ocr["tesseract"]) ?: "tesseract",
            ocrIdiomas = asString(ocr["idiomas"]) ?: "spa+eng",
            ocrIdioma = asString(ocr["idioma"]) ?: "es",
            credenciales = credenciales,
            materiasAlias = materiasAlias,
            materiasCortas = materiasCortas,
            materiasColoresHex = materiasColores,
            materiasOcultas = materiasOcultas,
            driveDetectado = driveDetectado,
        )
    }

    /** Genera una clave aleatoria segura en formato `xxxxx-xxxxx` sin caracteres ambiguos (`0/o/1/l`). */
    fun inventarClave(): String {
        val sb = StringBuilder(11)
        for (i in 0 until 10) {
            if (i == 5) sb.append('-')
            sb.append(ALFABETO_CLAVE[random.nextInt(ALFABETO_CLAVE.length)])
        }
        return sb.toString()
    }

    /**
     * Si [config.clave] está vacía, inventa una clave nueva y la persiste en [archivoToml]
     * respetando los comentarios existentes. Devuelve `(configActualizada, esNueva)`.
     */
    fun asegurarClave(config: ConfigConexionDesktop, archivoToml: File): Pair<ConfigConexionDesktop, Boolean> {
        if (config.clave.isNotBlank()) return config to false
        val nueva = inventarClave()
        guardarClave(nueva, archivoToml)
        return config.copy(clave = nueva) to true
    }

    /** Actualiza `clave` dentro de `[servidor]` preservando todos los comentarios del archivo. */
    fun guardarClave(clave: String, archivoToml: File): Boolean =
        actualizarClaveSimpleEnSeccion(archivoToml, "servidor", "clave", "\"${escaparToml(clave)}\"")

    /** Actualiza `archivar = true/false` dentro de `[pc]` preservando los comentarios del archivo. */
    fun guardarArchivar(archivar: Boolean, archivoToml: File): Boolean =
        actualizarClaveSimpleEnSeccion(archivoToml, "pc", "archivar", archivar.toString())

    /**
     * Persiste las secciones `[materias]`, `[materias_cortas]`, `[materias_colores]` y `[materias_ocultas]`
     * preservando el resto del archivo `conexion.toml` (comentarios y secciones `[rutas]`, `[pc]`, `[servidor]`).
     */
    @Throws(IOException::class)
    fun guardarMaterias(
        archivoToml: File,
        materias: List<MateriaGuardada>,
        ocultas: Set<String> = emptySet(),
        materiasCortasExtra: Map<String, String> = emptyMap(),
    ) {
        val textoActual = if (archivoToml.isFile) archivoToml.readText(StandardCharsets.UTF_8) else PLANTILLA_INICIAL_TOML
        val seccionesGestionadas = setOf("materias", "materias_cortas", "materias_colores", "materias_ocultas")
        val lineasConservadas = ArrayList<String>()
        var seccionActual = ""

        for (linea in textoActual.lines()) {
            val trim = linea.trim()
            if (trim.startsWith("[") && trim.endsWith("]") && !trim.startsWith("[[")) {
                seccionActual = trim.substring(1, trim.length - 1).trim().lowercase(Locale.ROOT)
                if (seccionActual !in seccionesGestionadas) {
                    lineasConservadas.add(linea)
                }
                continue
            }
            if (seccionActual !in seccionesGestionadas) {
                lineasConservadas.add(linea)
            }
        }

        // Quitar líneas en blanco sobrantes al final
        while (lineasConservadas.isNotEmpty() && lineasConservadas.last().isBlank()) {
            lineasConservadas.removeAt(lineasConservadas.lastIndex)
        }

        val salida = StringBuilder()
        if (lineasConservadas.isNotEmpty()) {
            salida.append(lineasConservadas.joinToString("\n"))
            salida.append("\n\n")
        }

        salida.append("[materias]\n")
        val aliasEscritos = LinkedHashSet<String>()
        for (m in materias) {
            val cod = m.corto.trim().lowercase(Locale.ROOT)
            if (cod.isNotEmpty() && aliasEscritos.add(cod)) {
                salida.append("\"${escaparToml(cod)}\" = \"${escaparToml(m.nombre)}\"\n")
            }
            val normNombre = GestorMateriasPuro.normalizarClave(m.nombre)
            if (normNombre.isNotEmpty() && normNombre != cod && aliasEscritos.add(normNombre)) {
                salida.append("\"${escaparToml(normNombre)}\" = \"${escaparToml(m.nombre)}\"\n")
            }
        }

        if (materiasCortasExtra.isNotEmpty()) {
            salida.append("\n[materias_cortas]\n")
            for ((completo, corto) in materiasCortasExtra) {
                salida.append("\"${escaparToml(completo)}\" = \"${escaparToml(corto)}\"\n")
            }
        }

        val materiasConColor = materias.filter { it.colorArgb != null }
        if (materiasConColor.isNotEmpty()) {
            salida.append("\n[materias_colores]\n")
            for (m in materiasConColor) {
                val argb = m.colorArgb ?: continue
                val hex = String.format(Locale.US, "#%06X", argb and 0x00FFFFFF)
                salida.append("\"${escaparToml(m.nombre)}\" = \"$hex\"\n")
            }
        }

        if (ocultas.isNotEmpty()) {
            salida.append("\n[materias_ocultas]\n")
            for (claveOculta in ocultas.sorted()) {
                salida.append("\"${escaparToml(claveOculta)}\" = true\n")
            }
        }

        escribirAtomicoUtf8(archivoToml, salida.toString())
    }

    /** Crea un `conexion.toml` inicial documentado si todavía no existe en [archivoToml]. */
    fun crearSiNoExiste(archivoToml: File, archivarPorDefecto: Boolean = true): Boolean {
        if (archivoToml.isFile) return false
        return try {
            val contenido = PLANTILLA_INICIAL_TOML.replace(
                "archivar = true",
                "archivar = $archivarPorDefecto",
            )
            escribirAtomicoUtf8(archivoToml, contenido)
            true
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Comprueba si en [raiz] ya existe `.archivador_propietario.json` perteneciente a otro equipo
     * para evitar que una laptop/instalación nueva entre como segundo `Archivador` sobre Drive.
     */
    internal fun hayOtroArchivadorRegistradoEnRaiz(
        raiz: File,
        miEquipo: String = VigilanteDrive.obtenerNombreEquipoSeguro(),
    ): Boolean {
        val archivo = File(raiz, ManifiestoSincronizacionDrive.ARCHIVO_ARCHIVADOR_PROPIETARIO)
        if (!archivo.isFile) return false
        return try {
            val prop = ManifiestoSincronizacionDrive.decodificarPropietarioArchivadorJson(
                archivo.readText(StandardCharsets.UTF_8),
            )
            ManifiestoSincronizacionDrive.perteneceArchivadorAOtroEquipo(prop, miEquipo)
        } catch (_: Throwable) {
            false
        }
    }

    // --- Parser TOML liviano 100% compatible con `conexion.toml` ---

    internal fun parsearToml(contenido: String): Map<String, Map<String, Any>> {
        val resultado = LinkedHashMap<String, LinkedHashMap<String, Any>>()
        var seccionActual = ""
        for (lineaCruda in contenido.lines()) {
            val linea = quitarComentarioFueraDeComillas(lineaCruda).trim()
            if (linea.isEmpty()) continue

            if (linea.startsWith("[") && linea.endsWith("]") && !linea.startsWith("[[")) {
                seccionActual = linea.substring(1, linea.length - 1).trim().lowercase(Locale.ROOT)
                resultado.getOrPut(seccionActual) { LinkedHashMap() }
                continue
            }

            val eqIdx = encontrarIgualFueraDeComillas(linea)
            if (eqIdx <= 0) continue

            val claveRaw = linea.substring(0, eqIdx).trim()
            val valorRaw = linea.substring(eqIdx + 1).trim()
            val clave = desentrecomillarClave(claveRaw)
            val valor = parsearValorToml(valorRaw) ?: continue

            val mapa = resultado.getOrPut(seccionActual) { LinkedHashMap() }
            mapa[clave] = valor
        }
        return resultado
    }

    private fun quitarComentarioFueraDeComillas(linea: String): String {
        var enDoble = false
        var enSimple = false
        var escapado = false
        for (i in linea.indices) {
            val ch = linea[i]
            if (escapado) {
                escapado = false
                continue
            }
            if (enDoble && ch == '\\') {
                escapado = true
                continue
            }
            if (!enSimple && ch == '"') {
                enDoble = !enDoble
                continue
            }
            if (!enDoble && ch == '\'') {
                enSimple = !enSimple
                continue
            }
            if (!enDoble && !enSimple && ch == '#') {
                return linea.substring(0, i)
            }
        }
        return linea
    }

    private fun encontrarIgualFueraDeComillas(linea: String): Int {
        var enDoble = false
        var enSimple = false
        var escapado = false
        for (i in linea.indices) {
            val ch = linea[i]
            if (escapado) {
                escapado = false
                continue
            }
            if (enDoble && ch == '\\') {
                escapado = true
                continue
            }
            if (!enSimple && ch == '"') enDoble = !enDoble
            else if (!enDoble && ch == '\'') enSimple = !enSimple
            else if (!enDoble && !enSimple && ch == '=') return i
        }
        return -1
    }

    private fun desentrecomillarClave(raw: String): String {
        if (raw.length >= 2 && raw.startsWith("\"") && raw.endsWith("\"")) {
            return desescaparStringToml(raw.substring(1, raw.length - 1))
        }
        if (raw.length >= 2 && raw.startsWith("'") && raw.endsWith("'")) {
            return raw.substring(1, raw.length - 1)
        }
        return raw
    }

    private fun parsearValorToml(raw: String): Any? {
        if (raw.isEmpty()) return null
        if (raw.length >= 2 && raw.startsWith("\"") && raw.endsWith("\"")) {
            return desescaparStringToml(raw.substring(1, raw.length - 1))
        }
        if (raw.length >= 2 && raw.startsWith("'") && raw.endsWith("'")) {
            return raw.substring(1, raw.length - 1)
        }
        if (raw.equals("true", ignoreCase = true)) return true
        if (raw.equals("false", ignoreCase = true)) return false
        val sinGuiones = raw.replace("_", "")
        sinGuiones.toLongOrNull()?.let { return it }
        sinGuiones.toDoubleOrNull()?.let { return it }
        return raw
    }

    private fun desescaparStringToml(s: String): String {
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (ch == '\\' && i + 1 < s.length) {
                when (val sig = s[i + 1]) {
                    '\\' -> sb.append('\\')
                    '"' -> sb.append('"')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    else -> sb.append(sig)
                }
                i += 2
            } else {
                sb.append(ch)
                i++
            }
        }
        return sb.toString()
    }

    private fun escaparToml(s: String): String =
        s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "")

    private fun actualizarClaveSimpleEnSeccion(
        archivoToml: File,
        seccionObjetivo: String,
        claveObjetivo: String,
        valorTomlFormateado: String,
    ): Boolean {
        return try {
            val texto = if (archivoToml.isFile) archivoToml.readText(StandardCharsets.UTF_8) else ""
            val lineas = if (texto.isEmpty()) ArrayList() else ArrayList(texto.lines())
            var seccion = ""
            var idxCabecera = -1
            var reemplazado = false
            val regexClave = Regex("^(\\s*)${Regex.escape(claveObjetivo)}(\\s*)=")

            for (i in lineas.indices) {
                val linea = lineas[i]
                val trim = linea.trim()
                if (trim.startsWith("[") && trim.endsWith("]") && !trim.startsWith("[[")) {
                    seccion = trim.substring(1, trim.length - 1).trim().lowercase(Locale.ROOT)
                    if (seccion == seccionObjetivo.lowercase(Locale.ROOT)) {
                        idxCabecera = i
                    }
                    continue
                }
                if (seccion == seccionObjetivo.lowercase(Locale.ROOT) && regexClave.containsMatchIn(linea)) {
                    val eqPos = linea.indexOf('=')
                    val izquierda = linea.substring(0, eqPos)
                    val parteDerecha = linea.substring(eqPos + 1)
                    val sinCom = quitarComentarioFueraDeComillas(parteDerecha)
                    val comentario = if (sinCom.length < parteDerecha.length) {
                        parteDerecha.substring(sinCom.length)
                    } else {
                        ""
                    }
                    val sufijo = if (comentario.isNotEmpty()) "  $comentario" else ""
                    lineas[i] = "$izquierda= $valorTomlFormateado$sufijo"
                    reemplazado = true
                    break
                }
            }

            if (!reemplazado) {
                val nuevaLinea = "$claveObjetivo = $valorTomlFormateado"
                if (idxCabecera >= 0) {
                    lineas.add(idxCabecera + 1, nuevaLinea)
                } else {
                    if (lineas.isNotEmpty() && lineas.last().isNotBlank()) lineas.add("")
                    lineas.add("[$seccionObjetivo]")
                    lineas.add(nuevaLinea)
                }
            }

            escribirAtomicoUtf8(archivoToml, lineas.joinToString("\n").trimEnd('\n') + "\n")
            true
        } catch (_: Throwable) {
            false
        }
    }

    @Throws(IOException::class)
    private fun escribirAtomicoUtf8(destino: File, contenido: String) {
        destino.parentFile?.mkdirs()
        val tmp = File(destino.parentFile ?: File("."), "${destino.name}.tmp")
        try {
            tmp.writeText(contenido, StandardCharsets.UTF_8)
            try {
                Files.move(tmp.toPath(), destino.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: Throwable) {
                Files.move(tmp.toPath(), destino.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (t: Throwable) {
            tmp.delete()
            if (t is IOException) throw t
            throw IOException("Error al escribir ${destino.name}: ${t.message}", t)
        }
    }

    private fun resolverRuta(valor: String, base: File): File {
        val expandido = if (valor.startsWith("~")) {
            System.getProperty("user.home") + valor.substring(1)
        } else {
            valor
        }
        val f = File(expandido)
        return if (f.isAbsolute) f else File(base, expandido)
    }

    private fun asString(v: Any?): String? = when (v) {
        null -> null
        is String -> v
        else -> v.toString()
    }

    private fun asBoolean(v: Any?, defecto: Boolean): Boolean = when (v) {
        is Boolean -> v
        is String -> v.trim().equals("true", ignoreCase = true)
        else -> defecto
    }

    private fun asInt(v: Any?, defecto: Int): Int = when (v) {
        is Number -> v.toInt()
        is String -> v.trim().toIntOrNull() ?: defecto
        else -> defecto
    }

    private fun asDouble(v: Any?, defecto: Double): Double = when (v) {
        is Number -> v.toDouble()
        is String -> v.trim().toDoubleOrNull() ?: defecto
        else -> defecto
    }

    private val PLANTILLA_INICIAL_TOML = """
        # Apuntes Windows — configuracion compatible 100% con conexion.toml
        [rutas]
        raiz          = "auto"
        buzon_tableta = "auto"
        entrada       = "Entrada"
        apuntes       = "Clases"
        duplicados    = "_Duplicados"

        [pc]
        archivar = true

        [servidor]
        puerto = 8787
        clave  = ""  # vacia = se genera automaticamente

        [portapapeles]
        activo    = true
        intervalo = 0.7
        limite_kb = 100

        [ocr]
        motor     = "ninguno"
        idioma    = "es"
        tesseract = "tesseract"
        idiomas   = "spa+eng"
    """.trimIndent() + "\n"
}
