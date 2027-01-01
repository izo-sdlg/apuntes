package com.conexion.apuntes.datos

import java.text.Collator
import java.text.Normalizer
import java.util.Locale

/**
 * Definición persistida de una materia (compartida entre Android y Windows).
 * - `colorArgb`: `null` usa el color determinista de `ColoresMaterias.colorDe(...)`.
 */
data class MateriaGuardada(
    val nombre: String,
    val corto: String,
    val colorArgb: Int? = null,
)

/** Resultado de editar (renombrar y/o cambiar color) una materia existente. */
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
 * Lógica pura JVM de gestión de materias (normalización sin tildes, saneado de nombres para
 * carpetas multiplataforma, combinación de base + locales − ocultas y edición segura anti-colisiones).
 *
 * La persistencia concreta vive en cada plataforma (`SharedPreferences` en Android y
 * `conexion.toml`/JSON en Windows).
 */
object GestorMateriasPuro {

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
     * Combina la lista base (de PC, Drive o fábrica) con las materias creadas localmente y
     * filtra las eliminadas por el usuario.
     */
    fun combinar(
        base: List<Pair<String, String>>,
        locales: List<MateriaGuardada>,
        ocultas: Set<String>,
    ): List<MateriaGuardada> {
        val ocultasRaw = ocultas.map { normalizarClave(it) }.filter { it.isNotEmpty() }.toSet()
        val ocultasExpand = ManifiestoSincronizacionDrive.expandirOcultasConAliases(ocultasRaw)
        val porClave = LinkedHashMap<String, MateriaGuardada>()

        for ((nombreRaw, cortoRaw) in base) {
            val nombre = limpiarNombreMateria(nombreRaw)
            if (esNombreReservado(nombre)) continue
            val corto = limpiarNombreMateria(cortoRaw).ifEmpty { nombre }
            val esColisionDrive = ManifiestoSincronizacionDrive.esNombreColisionDrive(nombre)
            val nombreBase = if (esColisionDrive) {
                ManifiestoSincronizacionDrive.quitarSufijoColisionDrive(nombre)
            } else {
                nombre
            }
            val kNombre = normalizarClave(nombre)
            val kBase = normalizarClave(nombreBase)
            val kCorto = normalizarClave(corto)
            val kCanon = ManifiestoSincronizacionDrive.claveCanonicaMateria(nombreBase)
            if (kNombre in ocultasExpand || kBase in ocultasExpand || kCanon in ocultasExpand ||
                (kCorto.isNotEmpty() && kCorto in ocultasExpand)
            ) {
                continue
            }
            // Nunca crear una materia fantasma por carpeta duplicada de colisión de Drive (`Calc (1)`)
            if (esColisionDrive) {
                continue
            }
            val existente = porClave[kCanon]
            if (existente == null) {
                porClave[kCanon] = MateriaGuardada(nombre = nombre, corto = corto, colorArgb = null)
            } else if (nombre.length > existente.nombre.length) {
                // Preferir el nombre completo ("Arquitectura de Computadores") sobre la carpeta alias ("Arqui")
                porClave[kCanon] = existente.copy(nombre = nombre)
            }
        }

        for (loc in locales) {
            val nombre = limpiarNombreMateria(loc.nombre)
            if (esNombreReservado(nombre)) continue
            val corto = limpiarNombreMateria(loc.corto).ifEmpty { nombre }
            val kNombre = normalizarClave(nombre)
            val kCorto = normalizarClave(corto)
            val kCanon = ManifiestoSincronizacionDrive.claveCanonicaMateria(nombre)
            // Las materias explícitamente guardadas por el usuario en `locales` solo se ocultan
            // si su clave exacta está en `ocultasRaw` (permite renombrar "Arquitectura..." -> "Arqui").
            if (kNombre in ocultasRaw || (kCorto.isNotEmpty() && kCorto in ocultasRaw)) {
                continue
            }
            val existente = porClave[kCanon]
            porClave[kCanon] = if (existente != null) {
                existente.copy(
                    nombre = nombre,
                    corto = corto,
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

    /**
     * Lógica pura para editar una materia existente:
     * - Valida nombres vacíos y reservados (`Todas` / `Sin clasificar`).
     * - Si solo cambia el color (misma clave normalizada), conserva intacto el código corto.
     * - Si cambia el nombre a otra clave, rechaza colisiones con otras materias visibles,
     *   oculta el nombre y alias anteriores y desoculta el destino si existía.
     */
    fun aplicarEdicion(
        base: List<Pair<String, String>>,
        locales: List<MateriaGuardada>,
        ocultas: Set<String>,
        nombreAnterior: String,
        cortoAnterior: String,
        nuevoNombreRaw: String,
        nuevoColorArgb: Int?,
        materiasFabrica: Array<Array<String>> = emptyArray(),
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
}
