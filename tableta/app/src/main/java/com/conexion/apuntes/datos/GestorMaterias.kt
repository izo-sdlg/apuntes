package com.conexion.apuntes.datos

import android.content.Context
import com.conexion.apuntes.Envio
import org.json.JSONArray
import org.json.JSONObject
import java.text.Collator
import java.text.Normalizer
import java.util.Locale

/**
 * Definición persistida de una materia en la tableta.
 * - `colorArgb`: `null` usa el color determinista de `ColoresMaterias.colorDe(...)`.
 */
data class MateriaGuardada(
    val nombre: String,
    val corto: String,
    val colorArgb: Int? = null,
)

/** Resultado de editar (renombrar y/o cambiar color) una materia existente (`F3.A6`). */
sealed interface ResultadoEdicionMateria {
    data class Exito(
        val materia: MateriaGuardada,
        val cambioNombre: Boolean,
        val localesActualizadas: List<MateriaGuardada>,
        val ocultasActualizadas: Set<String>,
    ) : ResultadoEdicionMateria

    data class Error(val mensaje: String) : ResultadoEdicionMateria
}

/**
 * Gestión persistente de materias creadas y eliminadas por el usuario en la tableta (`F3.A5`).
 *
 * - Las materias añadidas se guardan en `materias_locales` (con su color elegido y nombre limpio
 *   como código corto para que PC `Clases/<Materia>/` y Drive `Apuntes-tableta/<Materia>/`
 *   creen carpetas legibles automáticamente).
 * - Las materias eliminadas se registran en `materias_ocultas` (claves normalizadas sin tildes)
 *   para que reconectar la PC (`/api/materias`) o usar las de fábrica NO las resucite.
 * - Si el usuario vuelve a crear una materia que había eliminado antes, se desoculta limpiamente.
 */
object GestorMaterias {

    const val PREF_MATERIAS_LOCALES = "materias_locales"
    const val PREF_MATERIAS_OCULTAS = "materias_ocultas"

    private val REGEX_MARCAS = Regex("\\p{Mn}+")
    private val REGEX_ESPACIOS = Regex("\\s+")
    private val REGEX_CARACTERES_PROHIBIDOS = Regex("[<>:\"/\\\\|?*\\x00-\\x1F]")

    /** Normaliza una clave de materia (minúsculas, sin acentos ni espacios duplicados). */
    fun normalizarClave(texto: String): String {
        val sinAcentos = REGEX_MARCAS.replace(
            Normalizer.normalize(texto.trim(), Normalizer.Form.NFD),
            "",
        )
        return REGEX_ESPACIOS.replace(sinAcentos.lowercase(Locale.ROOT), " ").trim()
    }

    /** Limpia un nombre de materia para carpeta segura en Android, Windows y Google Drive. */
    fun limpiarNombreMateria(bruto: String): String {
        val limpio = REGEX_ESPACIOS.replace(
            REGEX_CARACTERES_PROHIBIDOS.replace(bruto, " "),
            " ",
        ).trim(' ', '.')
        return limpio.take(60).trim()
    }

    /** Verifica si un nombre está reservado y no puede crearse ni eliminarse como materia. */
    fun esNombreReservado(nombre: String): Boolean {
        val k = normalizarClave(nombre)
        return k.isEmpty() || k == "todas" || k == "sin clasificar"
    }

    /**
     * Combina la lista base (de PC, caché o fábrica) con las materias creadas localmente y
     * filtra las eliminadas por el usuario. Lógica pura testeable en JVM.
     */
    fun combinar(
        base: List<Pair<String, String>>,
        locales: List<MateriaGuardada>,
        ocultas: Set<String>,
    ): List<MateriaGuardada> {
        val porClave = LinkedHashMap<String, MateriaGuardada>()

        for ((nombreRaw, cortoRaw) in base) {
            val nombre = limpiarNombreMateria(nombreRaw)
            if (esNombreReservado(nombre)) continue
            val corto = limpiarNombreMateria(cortoRaw).ifEmpty { nombre }
            val kNombre = normalizarClave(nombre)
            val kCorto = normalizarClave(corto)
            if (kNombre in ocultas || (kCorto.isNotEmpty() && kCorto in ocultas)) continue
            porClave[kNombre] = MateriaGuardada(nombre = nombre, corto = corto, colorArgb = null)
        }

        for (loc in locales) {
            val nombre = limpiarNombreMateria(loc.nombre)
            if (esNombreReservado(nombre)) continue
            val corto = limpiarNombreMateria(loc.corto).ifEmpty { nombre }
            val kNombre = normalizarClave(nombre)
            val kCorto = normalizarClave(corto)
            if (kNombre in ocultas || (kCorto.isNotEmpty() && kCorto in ocultas)) continue
            val existente = porClave[kNombre]
            porClave[kNombre] = if (existente != null) {
                existente.copy(
                    nombre = nombre,
                    colorArgb = loc.colorArgb ?: existente.colorArgb,
                )
            } else {
                MateriaGuardada(nombre = nombre, corto = corto, colorArgb = loc.colorArgb)
            }
        }

        val collator = Collator.getInstance(Locale.forLanguageTag("es")).apply {
            strength = Collator.PRIMARY
        }
        return porClave.values.sortedWith { a, b -> collator.compare(a.nombre, b.nombre) }
    }

    // --- Persistencia en SharedPreferences (`Envio.prefs`) ---

    fun leerLocales(context: Context): List<MateriaGuardada> {
        val bruto = Envio.prefs(context).getString(PREF_MATERIAS_LOCALES, "[]") ?: "[]"
        return decodificarLocales(bruto)
    }

    fun leerOcultas(context: Context): Set<String> {
        val bruto = Envio.prefs(context).getString(PREF_MATERIAS_OCULTAS, "[]") ?: "[]"
        return decodificarOcultas(bruto)
    }

    fun estaOculta(context: Context, nombre: String, corto: String = ""): Boolean {
        val ocultas = leerOcultas(context)
        val kN = normalizarClave(nombre)
        val kC = normalizarClave(corto)
        return (kN.isNotEmpty() && kN in ocultas) || (kC.isNotEmpty() && kC in ocultas)
    }

    /** Devuelve el color ARGB personalizado de una materia si el usuario eligió uno. */
    fun colorPersonalizadoDe(context: Context, nombre: String, corto: String = ""): Int? {
        val kN = normalizarClave(nombre)
        val kC = normalizarClave(corto)
        return leerLocales(context).firstOrNull {
            normalizarClave(it.nombre) == kN || (kC.isNotEmpty() && normalizarClave(it.corto) == kC)
        }?.colorArgb
    }

    /**
     * Añade una nueva materia (o restaura/actualiza su color si ya existía o estaba oculta).
     * Devuelve la materia guardada, o `null` si el nombre es inválido/reservado.
     */
    fun agregarMateria(context: Context, nombreRaw: String, colorArgb: Int?): MateriaGuardada? {
        val nombre = limpiarNombreMateria(nombreRaw)
        if (esNombreReservado(nombre)) return null
        val clave = normalizarClave(nombre)

        // Si había sido ocultada previamente, desocultarla junto con su alias si coincide con fábrica
        val ocultas = leerOcultas(context).toMutableSet()
        ocultas.remove(clave)
        for (par in Envio.MATERIAS_POR_DEFECTO) {
            if (normalizarClave(par[0]) == clave || normalizarClave(par[1]) == clave) {
                ocultas.remove(normalizarClave(par[0]))
                ocultas.remove(normalizarClave(par[1]))
            }
        }

        // Conservar alias corto original si coincide con una materia de fábrica; si es nueva, usar su nombre limpio
        val aliasFabrica = Envio.MATERIAS_POR_DEFECTO.firstOrNull {
            normalizarClave(it[0]) == clave || normalizarClave(it[1]) == clave
        }?.get(1)
        val corto = aliasFabrica ?: nombre

        val locales = leerLocales(context)
            .filterNot { normalizarClave(it.nombre) == clave }
            .toMutableList()
        val nueva = MateriaGuardada(nombre = nombre, corto = corto, colorArgb = colorArgb)
        locales.add(nueva)

        Envio.prefs(context).edit()
            .putString(PREF_MATERIAS_LOCALES, codificarLocales(locales))
            .putString(PREF_MATERIAS_OCULTAS, codificarOcultas(ocultas))
            .apply()
        return nueva
    }

    /** Elimina una materia de la lista visible y evita que vuelva a aparecer tras sincronizar PC. */
    fun eliminarMateria(context: Context, nombre: String, corto: String = ""): Boolean {
        if (esNombreReservado(nombre)) return false
        val kN = normalizarClave(nombre)
        val kC = normalizarClave(corto)

        val locales = leerLocales(context).filterNot {
            val lkN = normalizarClave(it.nombre)
            val lkC = normalizarClave(it.corto)
            lkN == kN || (kC.isNotEmpty() && (lkC == kC || lkN == kC))
        }

        val ocultas = leerOcultas(context).toMutableSet()
        if (kN.isNotEmpty()) ocultas.add(kN)
        if (kC.isNotEmpty()) ocultas.add(kC)

        Envio.prefs(context).edit()
            .putString(PREF_MATERIAS_LOCALES, codificarLocales(locales))
            .putString(PREF_MATERIAS_OCULTAS, codificarOcultas(ocultas))
            .apply()
        return true
    }

    /**
     * Lógica pura (testeable en JVM) para editar una materia existente (`F3.A6`):
     * - Valida que ni la materia original ni el nuevo nombre sean vacíos o reservados
     *   (`Todas` / `Sin clasificar`).
     * - Si solo cambia el color (misma clave normalizada), conserva intacto el código corto
     *   (`calc`, `arqui`, etc.) y actualiza `colorArgb` en `materias_locales` sin ocultar nada.
     * - Si cambia el nombre a otra clave:
     *   1. Rechaza colisiones con otra materia visible distinta (por nombre o por código corto).
     *   2. Oculta el nombre y código corto anteriores en `materias_ocultas` para que reconectar
     *      la PC (`/api/materias`) o las materias de fábrica NO resuciten el nombre viejo.
     *   3. Desoculta el nuevo nombre (y su alias de fábrica si aplica) si había estado oculto antes.
     *   4. Asigna el nombre limpio como nuevo código corto (o el alias de fábrica si coincide
     *      exactamente con una materia de fábrica distinta a la original).
     */
    fun aplicarEdicion(
        base: List<Pair<String, String>>,
        locales: List<MateriaGuardada>,
        ocultas: Set<String>,
        nombreAnterior: String,
        cortoAnterior: String,
        nuevoNombreRaw: String,
        nuevoColorArgb: Int?,
        materiasFabrica: Array<Array<String>> = Envio.MATERIAS_POR_DEFECTO,
    ): ResultadoEdicionMateria {
        val viejoNombre = limpiarNombreMateria(nombreAnterior)
        if (esNombreReservado(viejoNombre)) {
            return ResultadoEdicionMateria.Error("Esta materia no se puede editar.")
        }
        val nuevoNombre = limpiarNombreMateria(nuevoNombreRaw)
        if (esNombreReservado(nuevoNombre)) {
            return ResultadoEdicionMateria.Error(
                "Escribe un nombre válido (no puede estar vacío ni ser «Todas» o «Sin clasificar»).",
            )
        }

        val viejoCorto = limpiarNombreMateria(cortoAnterior).ifEmpty { viejoNombre }
        val kViejoNombre = normalizarClave(viejoNombre)
        val kViejoCorto = normalizarClave(viejoCorto)
        val kNuevoNombre = normalizarClave(nuevoNombre)

        val mismaClave = kNuevoNombre == kViejoNombre
        val cambioNombre = !mismaClave || nuevoNombre != viejoNombre

        val nuevasLocales = locales.filterNot {
            val lkN = normalizarClave(it.nombre)
            val lkC = normalizarClave(it.corto)
            lkN == kViejoNombre || (kViejoCorto.isNotEmpty() && lkC == kViejoCorto)
        }.toMutableList()

        if (mismaClave) {
            val nuevasOcultas = ocultas.toMutableSet()
            nuevasOcultas.remove(kNuevoNombre)
            if (kViejoCorto.isNotEmpty()) nuevasOcultas.remove(kViejoCorto)

            val actualizada = MateriaGuardada(
                nombre = nuevoNombre,
                corto = viejoCorto,
                colorArgb = nuevoColorArgb,
            )
            nuevasLocales.add(actualizada)
            return ResultadoEdicionMateria.Exito(
                materia = actualizada,
                cambioNombre = cambioNombre,
                localesActualizadas = nuevasLocales,
                ocultasActualizadas = nuevasOcultas,
            )
        }

        val visibles = combinar(base, locales, ocultas)
        val colision = visibles.firstOrNull { mat ->
            val mkN = normalizarClave(mat.nombre)
            val mkC = normalizarClave(mat.corto)
            val esLaMisma = mkN == kViejoNombre ||
                (kViejoCorto.isNotEmpty() && mkC == kViejoCorto)
            !esLaMisma && (mkN == kNuevoNombre || (mkC.isNotEmpty() && mkC == kNuevoNombre))
        }
        if (colision != null) {
            return ResultadoEdicionMateria.Error(
                "Ya existe otra materia llamada «${colision.nombre}».",
            )
        }

        val nuevasOcultas = ocultas.toMutableSet()
        if (kViejoNombre.isNotEmpty()) nuevasOcultas.add(kViejoNombre)
        if (kViejoCorto.isNotEmpty()) nuevasOcultas.add(kViejoCorto)
        nuevasOcultas.remove(kNuevoNombre)

        val parFabricaDestino = materiasFabrica.firstOrNull {
            val fN = normalizarClave(it[0])
            fN == kNuevoNombre && fN != kViejoNombre
        }
        val nuevoCorto = if (parFabricaDestino != null) {
            val aliasDestino = parFabricaDestino[1]
            val kAliasDestino = normalizarClave(aliasDestino)
            if (kAliasDestino != kViejoNombre && kAliasDestino != kViejoCorto) {
                nuevasOcultas.remove(kAliasDestino)
                aliasDestino
            } else {
                nuevoNombre
            }
        } else {
            nuevoNombre
        }

        nuevasLocales.removeAll { normalizarClave(it.nombre) == kNuevoNombre }
        val actualizada = MateriaGuardada(
            nombre = nuevoNombre,
            corto = nuevoCorto,
            colorArgb = nuevoColorArgb,
        )
        nuevasLocales.add(actualizada)

        return ResultadoEdicionMateria.Exito(
            materia = actualizada,
            cambioNombre = true,
            localesActualizadas = nuevasLocales,
            ocultasActualizadas = nuevasOcultas,
        )
    }

    /**
     * Edita (renombra y/o cambia el color) una materia persistida en `SharedPreferences`.
     * Devuelve [ResultadoEdicionMateria.Exito] o [ResultadoEdicionMateria.Error] sin mutar
     * las preferencias si la validación o detección de colisiones falla.
     */
    fun editarMateria(
        context: Context,
        nombreAnterior: String,
        cortoAnterior: String,
        nuevoNombreRaw: String,
        nuevoColorArgb: Int?,
        materiasAdicionales: List<Pair<String, String>> = emptyList(),
    ): ResultadoEdicionMateria {
        val base = leerBaseCrudaEnCache(context) + materiasAdicionales
        val resultado = aplicarEdicion(
            base = base,
            locales = leerLocales(context),
            ocultas = leerOcultas(context),
            nombreAnterior = nombreAnterior,
            cortoAnterior = cortoAnterior,
            nuevoNombreRaw = nuevoNombreRaw,
            nuevoColorArgb = nuevoColorArgb,
        )
        if (resultado is ResultadoEdicionMateria.Exito) {
            Envio.prefs(context).edit()
                .putString(PREF_MATERIAS_LOCALES, codificarLocales(resultado.localesActualizadas))
                .putString(PREF_MATERIAS_OCULTAS, codificarOcultas(resultado.ocultasActualizadas))
                .apply()
        }
        return resultado
    }

    private fun leerBaseCrudaEnCache(context: Context): List<Pair<String, String>> {
        val salida = ArrayList<Pair<String, String>>()
        try {
            val arr = JSONArray(Envio.prefs(context).getString(Envio.CLAVE_MATERIAS, "[]") ?: "[]")
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val n = o.optString("nombre", "").trim()
                if (n.isEmpty()) continue
                val c = o.optString("corto", n).trim().ifEmpty { n }
                salida.add(n to c)
            }
        } catch (_: Exception) {
            // Usar materias por defecto si la caché está vacía o dañada.
        }
        if (salida.isEmpty()) {
            for (par in Envio.MATERIAS_POR_DEFECTO) {
                salida.add(par[0] to par[1])
            }
        }
        return salida
    }

    /** Puente directo invocado por `Envio.materias(Context)` y `Envio.materiasEnCache(Context)`. */
    @JvmStatic
    fun combinarParaEnvio(context: Context, baseJava: List<Array<String>>): List<Array<String>> {
        val base = baseJava.mapNotNull { par ->
            val n = par.getOrNull(0)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val c = par.getOrNull(1).orEmpty()
            n to c
        }
        val resultado = combinar(
            base = base,
            locales = leerLocales(context),
            ocultas = leerOcultas(context),
        )
        return resultado.map { arrayOf(it.nombre, it.corto) }
    }

    internal fun codificarLocales(lista: List<MateriaGuardada>): String {
        val arr = JSONArray()
        for (m in lista) {
            val o = JSONObject()
            o.put("nombre", m.nombre)
            o.put("corto", m.corto)
            if (m.colorArgb != null) o.put("color", m.colorArgb)
            arr.put(o)
        }
        return arr.toString()
    }

    internal fun decodificarLocales(json: String): List<MateriaGuardada> {
        val salida = ArrayList<MateriaGuardada>()
        try {
            val arr = JSONArray(json)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val n = o.optString("nombre", "").trim()
                if (n.isEmpty()) continue
                val c = o.optString("corto", n).trim().ifEmpty { n }
                val col = if (o.has("color") && !o.isNull("color")) o.optInt("color") else null
                salida.add(MateriaGuardada(nombre = n, corto = c, colorArgb = col))
            }
        } catch (_: Exception) {
            // Ignorar JSON malformado.
        }
        return salida
    }

    internal fun codificarOcultas(ocultas: Set<String>): String {
        val arr = JSONArray()
        for (k in ocultas.sorted()) {
            if (k.isNotBlank()) arr.put(k)
        }
        return arr.toString()
    }

    internal fun decodificarOcultas(json: String): Set<String> {
        val salida = LinkedHashSet<String>()
        try {
            val arr = JSONArray(json)
            for (i in 0 until arr.length()) {
                val k = normalizarClave(arr.optString(i, ""))
                if (k.isNotEmpty()) salida.add(k)
            }
        } catch (_: Exception) {
            // Ignorar JSON malformado.
        }
        return salida
    }
}
