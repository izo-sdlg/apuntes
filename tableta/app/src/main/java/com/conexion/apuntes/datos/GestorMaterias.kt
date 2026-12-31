package com.conexion.apuntes.datos

import android.content.Context
import com.conexion.apuntes.Envio
import org.json.JSONArray
import org.json.JSONObject

/**
 * Adaptador Android (`SharedPreferences` en `Envio.prefs`) sobre [GestorMateriasPuro] (`nucleo/`).
 *
 * Mantiene la misma API pública para `RepositorioApuntes`, `Envio` y tests Android,
 * delegando toda la lógica pura de normalización, combinación y edición a `nucleo/`.
 */
object GestorMaterias {

    const val PREF_MATERIAS_LOCALES = "materias_locales"
    const val PREF_MATERIAS_OCULTAS = "materias_ocultas"
    const val PREF_MATERIAS_SYNC_UTC = "materias_sync_utc"

    fun normalizarClave(texto: String): String = GestorMateriasPuro.normalizarClave(texto)

    fun limpiarNombreMateria(bruto: String): String = GestorMateriasPuro.limpiarNombreMateria(bruto)

    fun esNombreReservado(nombre: String): Boolean = GestorMateriasPuro.esNombreReservado(nombre)

    fun combinar(
        base: List<Pair<String, String>>,
        locales: List<MateriaGuardada>,
        ocultas: Set<String>,
    ): List<MateriaGuardada> = GestorMateriasPuro.combinar(base, locales, ocultas)

    fun aplicarEdicion(
        base: List<Pair<String, String>>,
        locales: List<MateriaGuardada>,
        ocultas: Set<String>,
        nombreAnterior: String,
        cortoAnterior: String,
        nuevoNombreRaw: String,
        nuevoColorArgb: Int?,
        materiasFabrica: Array<Array<String>> = Envio.MATERIAS_POR_DEFECTO,
    ): ResultadoEdicionMateria = GestorMateriasPuro.aplicarEdicion(
        base = base,
        locales = locales,
        ocultas = ocultas,
        nombreAnterior = nombreAnterior,
        cortoAnterior = cortoAnterior,
        nuevoNombreRaw = nuevoNombreRaw,
        nuevoColorArgb = nuevoColorArgb,
        materiasFabrica = materiasFabrica,
    )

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
        val ocultas = ManifiestoSincronizacionDrive.expandirOcultasConAliases(leerOcultas(context))
        val eq = ManifiestoSincronizacionDrive.clavesEquivalentesMateria(nombre, corto)
        return eq.any { it in ocultas }
    }

    fun leerSyncUtc(context: Context): Long =
        Envio.prefs(context).getLong(PREF_MATERIAS_SYNC_UTC, 0L)

    fun exportarManifiesto(
        context: Context,
        baseAdicional: List<Pair<String, String>> = emptyList(),
    ): ManifiestoMateriasDrive {
        val base = leerBaseCrudaEnCache(context) + baseAdicional
        val ocultasExp = ManifiestoSincronizacionDrive.expandirOcultasConAliases(leerOcultas(context))
        val combinadas = combinar(
            base = base,
            locales = leerLocales(context),
            ocultas = ocultasExp,
        )
        val ts = leerSyncUtc(context).takeIf { it > 0L } ?: System.currentTimeMillis()
        return ManifiestoMateriasDrive(
            actualizadoUtc = ts,
            materias = combinadas,
            ocultas = ocultasExp,
        )
    }

    /**
     * Aplica un [ManifiestoMateriasDrive] leído desde Google Drive si es más reciente que el estado
     * local, actualizando `materias_locales` y `materias_ocultas` para reflejar altas, ediciones y
     * bajas de materias hechas en PC o Laptop.
     */
    fun aplicarManifiestoDesdeDrive(context: Context, remoto: ManifiestoMateriasDrive): Boolean {
        val localUtc = leerSyncUtc(context)
        if (remoto.actualizadoUtc <= localUtc && localUtc > 0L) {
            return false
        }
        val ocultasExp = ManifiestoSincronizacionDrive.expandirOcultasConAliases(remoto.ocultas)
        Envio.prefs(context).edit()
            .putString(PREF_MATERIAS_LOCALES, codificarLocales(remoto.materias))
            .putString(PREF_MATERIAS_OCULTAS, codificarOcultas(ocultasExp))
            .putLong(PREF_MATERIAS_SYNC_UTC, remoto.actualizadoUtc.coerceAtLeast(1L))
            .apply()
        return true
    }

    fun colorPersonalizadoDe(context: Context, nombre: String, corto: String = ""): Int? {
        val kN = normalizarClave(nombre)
        val kC = normalizarClave(corto)
        return leerLocales(context).firstOrNull {
            normalizarClave(it.nombre) == kN || (kC.isNotEmpty() && normalizarClave(it.corto) == kC)
        }?.colorArgb
    }

    fun agregarMateria(context: Context, nombreRaw: String, colorArgb: Int?): MateriaGuardada? {
        val nombre = limpiarNombreMateria(nombreRaw)
        if (esNombreReservado(nombre)) return null
        val clave = normalizarClave(nombre)

        val ocultas = leerOcultas(context).toMutableSet()
        ocultas.removeAll(ManifiestoSincronizacionDrive.clavesEquivalentesMateria(nombre, nombre))
        for (par in Envio.MATERIAS_POR_DEFECTO) {
            if (normalizarClave(par[0]) == clave || normalizarClave(par[1]) == clave) {
                ocultas.remove(normalizarClave(par[0]))
                ocultas.remove(normalizarClave(par[1]))
            }
        }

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
            .putLong(PREF_MATERIAS_SYNC_UTC, System.currentTimeMillis())
            .apply()
        return nueva
    }

    fun eliminarMateria(context: Context, nombre: String, corto: String = ""): Boolean {
        if (esNombreReservado(nombre)) return false
        val equivalentes = ManifiestoSincronizacionDrive.clavesEquivalentesMateria(nombre, corto)

        val locales = leerLocales(context).filterNot {
            normalizarClave(it.nombre) in equivalentes || normalizarClave(it.corto) in equivalentes
        }

        val ocultas = leerOcultas(context).toMutableSet()
        ocultas.addAll(equivalentes)

        Envio.prefs(context).edit()
            .putString(PREF_MATERIAS_LOCALES, codificarLocales(locales))
            .putString(PREF_MATERIAS_OCULTAS, codificarOcultas(ocultas))
            .putLong(PREF_MATERIAS_SYNC_UTC, System.currentTimeMillis())
            .apply()
        return true
    }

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
                .putLong(PREF_MATERIAS_SYNC_UTC, System.currentTimeMillis())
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
        }
        if (salida.isEmpty()) {
            for (par in Envio.MATERIAS_POR_DEFECTO) {
                salida.add(par[0] to par[1])
            }
        }
        return salida
    }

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
        }
        return salida
    }
}
