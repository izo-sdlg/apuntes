package com.conexion.apuntes.motor

import com.conexion.apuntes.documento.ComandoDocumento
import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.EstiloLinea
import com.conexion.apuntes.documento.GeneradorIds
import com.conexion.apuntes.documento.Pagina
import com.conexion.apuntes.documento.RectanguloPt
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Modos de selección 1:1 con Xournal++ 1.3.8 (`selectRegion`, `selectRect`, `selectObject`). */
enum class ModoSeleccion(val etiqueta: String) {
    LAZO("Lazo"),
    RECTANGULO("Rectángulo"),
    OBJETO("Objeto"),
}

/** Acciones de orden Z dentro de la misma capa. */
enum class AccionOrdenZ {
    TRAER_AL_FRENTE,
    SUBIR,
    BAJAR,
    ENVIAR_ATRAS,
}

/** Identificador estable de un elemento seleccionado (capa + id). */
data class ItemSeleccionado(
    val capaIndice: Int,
    val elementoId: Long,
)

/** Estado geométrico de la selección activa sobre una página. */
data class SeleccionActiva(
    val paginaIndice: Int,
    val items: List<ItemSeleccionado>,
    val cajaPt: RectanguloPt,
    val multicapa: Boolean = false,
) {
    val cantidad: Int get() = items.size
    val estaVacia: Boolean get() = items.isEmpty()
    val idsSet: Set<Long> get() = items.mapTo(HashSet(items.size)) { it.elementoId }
}

/**
 * Motor puro de Selección Avanzada (Lazo, Rectángulo, Objeto, Multicapa) y transformaciones
 * geométricas/estilísticas (`W6.1` / `F4.3`), compartido entre Windows y Android (`0` imports `android.*`).
 */
object MotorSeleccion {

    /**
     * Selecciona todos los elementos de [pagina] cuyo contenido cae dentro del polígono de lazo
     * (`[x0, y0, x1, y1, ...]`) en coordenadas `pt`.
     */
    fun seleccionarPorLazo(
        pagina: Pagina,
        paginaIndice: Int,
        indicePagina: IndiceEspacialPagina?,
        poligonoPt: FloatArray,
        capaActiva: Int,
        multicapa: Boolean = false,
    ): SeleccionActiva? {
        val numVerts = poligonoPt.size / 2
        if (numVerts < 3) return null

        val cajaLazo = calcularCajaPoligono(poligonoPt) ?: return null
        val capasAInspeccionar = resolverCapas(pagina, capaActiva, multicapa)
        val candidatos = consultarCandidatos(pagina, indicePagina, cajaLazo, capasAInspeccionar)

        val elegidos = ArrayList<ItemSeleccionado>()
        var cajaUnion: RectanguloPt? = null

        for ((capaIdx, el) in candidatos) {
            if (elementoDentroDePoligono(el, poligonoPt)) {
                elegidos.add(ItemSeleccionado(capaIdx, el.id))
                cajaUnion = unirRects(cajaUnion, el.boundingBox())
            }
        }
        val caja = cajaUnion ?: return null
        return SeleccionActiva(paginaIndice, elegidos, caja, multicapa)
    }

    /** Selecciona todos los elementos que intersectan el rectángulo [rectPt]. */
    fun seleccionarPorRectangulo(
        pagina: Pagina,
        paginaIndice: Int,
        indicePagina: IndiceEspacialPagina?,
        rectPt: RectanguloPt,
        capaActiva: Int,
        multicapa: Boolean = false,
    ): SeleccionActiva? {
        val normalizado = RectanguloPt(
            left = min(rectPt.left, rectPt.right),
            top = min(rectPt.top, rectPt.bottom),
            right = max(rectPt.left, rectPt.right),
            bottom = max(rectPt.top, rectPt.bottom),
        )
        if (normalizado.ancho < 1f && normalizado.alto < 1f) return null

        val capasAInspeccionar = resolverCapas(pagina, capaActiva, multicapa)
        val candidatos = consultarCandidatos(pagina, indicePagina, normalizado, capasAInspeccionar)

        val elegidos = ArrayList<ItemSeleccionado>()
        var cajaUnion: RectanguloPt? = null
        for ((capaIdx, el) in candidatos) {
            if (elementoTocaRectangulo(el, normalizado)) {
                elegidos.add(ItemSeleccionado(capaIdx, el.id))
                cajaUnion = unirRects(cajaUnion, el.boundingBox())
            }
        }
        val caja = cajaUnion ?: return null
        return SeleccionActiva(paginaIndice, elegidos, caja, multicapa)
    }

    /** Selecciona el elemento superior en orden Z que toca `(xPt, yPt)` dentro de [toleranciaPt]. */
    fun seleccionarObjetoEnPunto(
        pagina: Pagina,
        paginaIndice: Int,
        xPt: Float,
        yPt: Float,
        toleranciaPt: Float = 8f,
        capaActiva: Int,
        multicapa: Boolean = false,
    ): SeleccionActiva? {
        val capasOrden = resolverCapas(pagina, capaActiva, multicapa).reversed()
        for (capaIdx in capasOrden) {
            val capa = pagina.capas.getOrNull(capaIdx) ?: continue
            if (!capa.visible) continue
            for (i in capa.elementos.indices.reversed()) {
                val el = capa.elementos[i]
                val toca = when (el) {
                    is ElementoPagina.Trazo -> IndiceEspacialPagina.trazoTocaPunto(el, xPt, yPt, toleranciaPt)
                    is ElementoPagina.Imagen -> el.boundingBox().expandido(toleranciaPt * 0.5f).contiene(xPt, yPt)
                    is ElementoPagina.Texto -> el.boundingBox().expandido(toleranciaPt * 0.6f).contiene(xPt, yPt)
                    is ElementoPagina.TexImage -> el.boundingBox().expandido(toleranciaPt * 0.5f).contiene(xPt, yPt)
                }
                if (toca) {
                    return SeleccionActiva(
                        paginaIndice = paginaIndice,
                        items = listOf(ItemSeleccionado(capaIdx, el.id)),
                        cajaPt = el.boundingBox(),
                        multicapa = multicapa,
                    )
                }
            }
        }
        return null
    }

    /** Recalcula la caja envolvente actual de [seleccion] a partir de los elementos reales de [pagina]. */
    fun recalcularCaja(pagina: Pagina, seleccion: SeleccionActiva): SeleccionActiva? {
        val itemsValidos = ArrayList<ItemSeleccionado>(seleccion.items.size)
        var cajaUnion: RectanguloPt? = null
        for (item in seleccion.items) {
            val el = pagina.capas.getOrNull(item.capaIndice)?.elementos?.firstOrNull { it.id == item.elementoId }
                ?: continue
            itemsValidos.add(item)
            cajaUnion = unirRects(cajaUnion, el.boundingBox())
        }
        val caja = cajaUnion ?: return null
        return seleccion.copy(items = itemsValidos, cajaPt = caja)
    }

    // --- Transformaciones puras de elementos ---

    fun trasladarElemento(el: ElementoPagina, dxPt: Float, dyPt: Float): ElementoPagina = when (el) {
        is ElementoPagina.Trazo -> {
            val pts = el.puntos.copyOf()
            var i = 0
            while (i + 1 < pts.size) {
                pts[i] += dxPt
                pts[i + 1] += dyPt
                i += 2
            }
            el.copiar(puntos = pts)
        }
        is ElementoPagina.Imagen -> el.copiar(
            left = el.left + dxPt,
            top = el.top + dyPt,
            right = el.right + dxPt,
            bottom = el.bottom + dyPt,
        )
        is ElementoPagina.Texto -> el.copy(x = el.x + dxPt, y = el.y + dyPt)
        is ElementoPagina.TexImage -> el.copiar(
            left = el.left + dxPt,
            top = el.top + dyPt,
            right = el.right + dxPt,
            bottom = el.bottom + dyPt,
        )
    }

    fun escalarElemento(
        el: ElementoPagina,
        pivoteXPt: Float,
        pivoteYPt: Float,
        escalaX: Float,
        escalaY: Float,
    ): ElementoPagina {
        val sx = escalaX.coerceIn(0.08f, 12f)
        val sy = escalaY.coerceIn(0.08f, 12f)
        val escalaMedia = (sx + sy) * 0.5f
        return when (el) {
            is ElementoPagina.Trazo -> {
                val pts = el.puntos.copyOf()
                var i = 0
                while (i + 1 < pts.size) {
                    pts[i] = pivoteXPt + (pts[i] - pivoteXPt) * sx
                    pts[i + 1] = pivoteYPt + (pts[i + 1] - pivoteYPt) * sy
                    i += 2
                }
                val pres = el.presiones?.let { arr ->
                    FloatArray(arr.size) { k -> (arr[k] * escalaMedia).coerceIn(0.15f, 48f) }
                }
                el.copiar(
                    anchoBase = (el.anchoBase * escalaMedia).coerceIn(0.15f, 48f),
                    presiones = pres,
                    puntos = pts,
                )
            }
            is ElementoPagina.Imagen -> {
                val nl = pivoteXPt + (el.left - pivoteXPt) * sx
                val nt = pivoteYPt + (el.top - pivoteYPt) * sy
                val nr = pivoteXPt + (el.right - pivoteXPt) * sx
                val nb = pivoteYPt + (el.bottom - pivoteYPt) * sy
                el.copiar(left = min(nl, nr), top = min(nt, nb), right = max(nl, nr), bottom = max(nt, nb))
            }
            is ElementoPagina.Texto -> el.copy(
                x = pivoteXPt + (el.x - pivoteXPt) * sx,
                y = pivoteYPt + (el.y - pivoteYPt) * sy,
                size = (el.size * escalaMedia).coerceIn(6f, 144f),
            )
            is ElementoPagina.TexImage -> {
                val nl = pivoteXPt + (el.left - pivoteXPt) * sx
                val nt = pivoteYPt + (el.top - pivoteYPt) * sy
                val nr = pivoteXPt + (el.right - pivoteXPt) * sx
                val nb = pivoteYPt + (el.bottom - pivoteYPt) * sy
                el.copiar(left = min(nl, nr), top = min(nt, nb), right = max(nl, nr), bottom = max(nt, nb))
            }
        }
    }

    fun rotarElemento(
        el: ElementoPagina,
        centroXPt: Float,
        centroYPt: Float,
        anguloRad: Double,
    ): ElementoPagina {
        val c = cos(anguloRad).toFloat()
        val s = sin(anguloRad).toFloat()
        fun rotarPunto(x: Float, y: Float): Pair<Float, Float> {
            val dx = x - centroXPt
            val dy = y - centroYPt
            return (centroXPt + dx * c - dy * s) to (centroYPt + dx * s + dy * c)
        }
        return when (el) {
            is ElementoPagina.Trazo -> {
                val pts = el.puntos.copyOf()
                var i = 0
                while (i + 1 < pts.size) {
                    val (rx, ry) = rotarPunto(pts[i], pts[i + 1])
                    pts[i] = rx
                    pts[i + 1] = ry
                    i += 2
                }
                el.copiar(puntos = pts)
            }
            is ElementoPagina.Imagen -> {
                val cx = (el.left + el.right) * 0.5f
                val cy = (el.top + el.bottom) * 0.5f
                val (nx, ny) = rotarPunto(cx, cy)
                val hw = abs(el.right - el.left) * 0.5f
                val hh = abs(el.bottom - el.top) * 0.5f
                el.copiar(left = nx - hw, top = ny - hh, right = nx + hw, bottom = ny + hh)
            }
            is ElementoPagina.Texto -> {
                val (nx, ny) = rotarPunto(el.x, el.y)
                el.copy(x = nx, y = ny)
            }
            is ElementoPagina.TexImage -> {
                val cx = (el.left + el.right) * 0.5f
                val cy = (el.top + el.bottom) * 0.5f
                val (nx, ny) = rotarPunto(cx, cy)
                val hw = abs(el.right - el.left) * 0.5f
                val hh = abs(el.bottom - el.top) * 0.5f
                el.copiar(left = nx - hw, top = ny - hh, right = nx + hw, bottom = ny + hh)
            }
        }
    }

    fun recolorearElemento(el: ElementoPagina, nuevoColorArgb: Int): ElementoPagina = when (el) {
        is ElementoPagina.Trazo -> {
            val alphaOrig = (el.colorArgb ushr 24) and 0xFF
            val colorFinal = if (alphaOrig < 245) {
                (alphaOrig shl 24) or (nuevoColorArgb and 0x00FFFFFF)
            } else {
                nuevoColorArgb
            }
            el.copiar(colorArgb = colorFinal)
        }
        is ElementoPagina.Texto -> el.copy(colorArgb = nuevoColorArgb)
        is ElementoPagina.Imagen, is ElementoPagina.TexImage -> el
    }

    fun cambiarGrosorYEstilo(
        el: ElementoPagina,
        nuevoAnchoPt: Float? = null,
        nuevoEstilo: EstiloLinea? = null,
    ): ElementoPagina = when (el) {
        is ElementoPagina.Trazo -> {
            val escala = if (nuevoAnchoPt != null && el.anchoBase > 0.05f) nuevoAnchoPt / el.anchoBase else 1f
            val pres = if (nuevoAnchoPt != null) {
                el.presiones?.let { arr -> FloatArray(arr.size) { k -> (arr[k] * escala).coerceIn(0.15f, 48f) } }
            } else {
                el.presiones?.copyOf()
            }
            el.copiar(
                anchoBase = nuevoAnchoPt ?: el.anchoBase,
                presiones = pres,
                estiloLinea = nuevoEstilo ?: el.estiloLinea,
            )
        }
        else -> el
    }

    /** Clona los elementos seleccionados con nuevos IDs únicos y desplazamiento `(offsetXPt, offsetYPt)`. */
    fun duplicarConNuevosIds(
        elementos: List<ElementoPagina>,
        offsetXPt: Float = 18f,
        offsetYPt: Float = 18f,
    ): List<ElementoPagina> = elementos.map { orig ->
        val movido = trasladarElemento(orig, offsetXPt, offsetYPt)
        val nuevoId = GeneradorIds.siguienteElementoId()
        when (movido) {
            is ElementoPagina.Trazo -> movido.copiar(id = nuevoId)
            is ElementoPagina.Imagen -> movido.copiar(id = nuevoId)
            is ElementoPagina.Texto -> movido.copy(id = nuevoId)
            is ElementoPagina.TexImage -> movido.copiar(id = nuevoId)
        }
    }

    // --- Generadores de ComandoDocumento atómicos (Undo/Redo 1 paso) ---

    /** Aplica una transformación [transformar] a todos los ítems de [seleccion] en un único [ComandoDocumento]. */
    fun construirComandoTransformar(
        pagina: Pagina,
        seleccion: SeleccionActiva,
        transformar: (ElementoPagina) -> ElementoPagina,
    ): ComandoDocumento.ModificarMultiplesCapas? {
        val porCapa = seleccion.items.groupBy({ it.capaIndice }, { it.elementoId })
        val antes = LinkedHashMap<Int, List<ElementoPagina>>()
        val despues = LinkedHashMap<Int, List<ElementoPagina>>()
        var region: RectanguloPt? = null
        var huboCambios = false

        for ((capaIdx, ids) in porCapa) {
            val capa = pagina.capas.getOrNull(capaIdx) ?: continue
            val idSet = ids.toHashSet()
            val listaAntes = capa.elementos.map { it.copiarProfundo() }
            val listaDespues = ArrayList<ElementoPagina>(capa.elementos.size)
            for (el in capa.elementos) {
                if (el.id in idSet) {
                    val nuevo = transformar(el)
                    listaDespues.add(nuevo)
                    region = unirRects(region, el.boundingBox())
                    region = unirRects(region, nuevo.boundingBox())
                    if (nuevo != el) huboCambios = true
                } else {
                    listaDespues.add(el.copiarProfundo())
                }
            }
            antes[capaIdx] = listaAntes
            despues[capaIdx] = listaDespues
        }
        if (!huboCambios) return null
        return ComandoDocumento.ModificarMultiplesCapas(
            paginaIndice = seleccion.paginaIndice,
            antesPorCapa = antes,
            despuesPorCapa = despues,
            regionSuciaPt = region,
        )
    }

    /** Elimina todos los elementos de [seleccion] en un único comando reversible. */
    fun construirComandoEliminar(
        pagina: Pagina,
        seleccion: SeleccionActiva,
    ): ComandoDocumento.ModificarMultiplesCapas? {
        val porCapa = seleccion.items.groupBy({ it.capaIndice }, { it.elementoId })
        val antes = LinkedHashMap<Int, List<ElementoPagina>>()
        val despues = LinkedHashMap<Int, List<ElementoPagina>>()
        var region: RectanguloPt? = null
        var eliminados = 0

        for ((capaIdx, ids) in porCapa) {
            val capa = pagina.capas.getOrNull(capaIdx) ?: continue
            val idSet = ids.toHashSet()
            antes[capaIdx] = capa.elementos.map { it.copiarProfundo() }
            val restantes = ArrayList<ElementoPagina>(capa.elementos.size)
            for (el in capa.elementos) {
                if (el.id in idSet) {
                    region = unirRects(region, el.boundingBox())
                    eliminados++
                } else {
                    restantes.add(el.copiarProfundo())
                }
            }
            despues[capaIdx] = restantes
        }
        if (eliminados == 0) return null
        return ComandoDocumento.ModificarMultiplesCapas(
            paginaIndice = seleccion.paginaIndice,
            antesPorCapa = antes,
            despuesPorCapa = despues,
            regionSuciaPt = region,
        )
    }

    /** Reordena Z de los elementos seleccionados dentro de su(s) capa(s). */
    fun construirComandoOrdenZ(
        pagina: Pagina,
        seleccion: SeleccionActiva,
        accion: AccionOrdenZ,
    ): ComandoDocumento.ModificarMultiplesCapas? {
        val porCapa = seleccion.items.groupBy({ it.capaIndice }, { it.elementoId })
        val antes = LinkedHashMap<Int, List<ElementoPagina>>()
        val despues = LinkedHashMap<Int, List<ElementoPagina>>()
        var cambio = false

        for ((capaIdx, ids) in porCapa) {
            val capa = pagina.capas.getOrNull(capaIdx) ?: continue
            val idSet = ids.toHashSet()
            val orig = capa.elementos.map { it.copiarProfundo() }
            val nueva = reordenarListaZ(orig, idSet, accion)
            if (nueva.map { it.id } != orig.map { it.id }) {
                cambio = true
                antes[capaIdx] = orig
                despues[capaIdx] = nueva
            }
        }
        if (!cambio) return null
        return ComandoDocumento.ModificarMultiplesCapas(
            paginaIndice = seleccion.paginaIndice,
            antesPorCapa = antes,
            despuesPorCapa = despues,
            regionSuciaPt = seleccion.cajaPt,
        )
    }

    /** Mueve todos los elementos de [seleccion] hacia [capaDestino]. */
    fun construirComandoMoverACapa(
        pagina: Pagina,
        seleccion: SeleccionActiva,
        capaDestino: Int,
    ): Pair<ComandoDocumento.ModificarMultiplesCapas, SeleccionActiva>? {
        if (capaDestino !in pagina.capas.indices) return null
        val porCapa = seleccion.items.groupBy({ it.capaIndice }, { it.elementoId })
        val movidos = ArrayList<ElementoPagina>()
        val antes = LinkedHashMap<Int, List<ElementoPagina>>()
        val despues = LinkedHashMap<Int, List<ElementoPagina>>()

        for ((capaIdx, ids) in porCapa) {
            if (capaIdx == capaDestino) continue
            val capa = pagina.capas.getOrNull(capaIdx) ?: continue
            val idSet = ids.toHashSet()
            antes[capaIdx] = capa.elementos.map { it.copiarProfundo() }
            val restantes = ArrayList<ElementoPagina>(capa.elementos.size)
            for (el in capa.elementos) {
                if (el.id in idSet) {
                    movidos.add(el.copiarProfundo())
                } else {
                    restantes.add(el.copiarProfundo())
                }
            }
            despues[capaIdx] = restantes
        }
        if (movidos.isEmpty()) return null

        val capaDest = pagina.capas[capaDestino]
        antes[capaDestino] = capaDest.elementos.map { it.copiarProfundo() }
        val listaDest = ArrayList<ElementoPagina>(capaDest.elementos.size + movidos.size)
        capaDest.elementos.forEach { listaDest.add(it.copiarProfundo()) }
        listaDest.addAll(movidos)
        despues[capaDestino] = listaDest

        val nuevosItems = seleccion.items.map { ItemSeleccionado(capaDestino, it.elementoId) }
        val cmd = ComandoDocumento.ModificarMultiplesCapas(
            paginaIndice = seleccion.paginaIndice,
            antesPorCapa = antes,
            despuesPorCapa = despues,
            regionSuciaPt = seleccion.cajaPt,
        )
        return cmd to seleccion.copy(items = nuevosItems)
    }

    // --- Geometría de prueba (Point-in-Polygon ray-casting + rect) ---

    internal fun puntoEnPoligono(px: Float, py: Float, poligonoPt: FloatArray): Boolean {
        val n = poligonoPt.size / 2
        if (n < 3) return false
        var dentro = false
        var j = n - 1
        for (i in 0 until n) {
            val xi = poligonoPt[i * 2]
            val yi = poligonoPt[i * 2 + 1]
            val xj = poligonoPt[j * 2]
            val yj = poligonoPt[j * 2 + 1]
            val intersecta = ((yi > py) != (yj > py)) &&
                (px < (xj - xi) * (py - yi) / ((yj - yi).takeIf { abs(it) > 1e-6f } ?: 1e-6f) + xi)
            if (intersecta) dentro = !dentro
            j = i
        }
        return dentro
    }

    private fun elementoDentroDePoligono(el: ElementoPagina, poligonoPt: FloatArray): Boolean = when (el) {
        is ElementoPagina.Trazo -> {
            val n = el.numPuntos
            if (n == 0) false
            else {
                var dentro = 0
                val paso = max(1, n / 24)
                var evaluados = 0
                var i = 0
                while (i < n) {
                    evaluados++
                    if (puntoEnPoligono(el.x(i), el.y(i), poligonoPt)) dentro++
                    i += paso
                }
                // Si el último punto no se evaluó, incluirlo
                if ((n - 1) % paso != 0) {
                    evaluados++
                    if (puntoEnPoligono(el.x(n - 1), el.y(n - 1), poligonoPt)) dentro++
                }
                dentro > 0 && (dentro * 2 >= evaluados || dentro >= 2)
            }
        }
        else -> {
            val b = el.boundingBox()
            val cx = (b.left + b.right) * 0.5f
            val cy = (b.top + b.bottom) * 0.5f
            puntoEnPoligono(cx, cy, poligonoPt) ||
                puntoEnPoligono(b.left, b.top, poligonoPt) ||
                puntoEnPoligono(b.right, b.bottom, poligonoPt)
        }
    }

    private fun elementoTocaRectangulo(el: ElementoPagina, rect: RectanguloPt): Boolean {
        val caja = el.boundingBox()
        if (!caja.intersecta(rect)) return false
        return when (el) {
            is ElementoPagina.Trazo -> {
                for (i in 0 until el.numPuntos) {
                    if (rect.contiene(el.x(i), el.y(i))) return true
                }
                // Comprobar si algún segmento atraviesa el rectángulo
                val cx = (rect.left + rect.right) * 0.5f
                val cy = (rect.top + rect.bottom) * 0.5f
                val radio = hypot(rect.ancho * 0.5f, rect.alto * 0.5f)
                IndiceEspacialPagina.trazoTocaPunto(el, cx, cy, radio)
            }
            else -> true
        }
    }

    private fun calcularCajaPoligono(poligonoPt: FloatArray): RectanguloPt? {
        val n = poligonoPt.size / 2
        if (n < 3) return null
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (i in 0 until n) {
            val x = poligonoPt[i * 2]
            val y = poligonoPt[i * 2 + 1]
            if (x < minX) minX = x
            if (x > maxX) maxX = x
            if (y < minY) minY = y
            if (y > maxY) maxY = y
        }
        return RectanguloPt(minX, minY, maxX, maxY)
    }

    private fun resolverCapas(pagina: Pagina, capaActiva: Int, multicapa: Boolean): List<Int> {
        if (multicapa) {
            return pagina.capas.indices.filter { pagina.capas[it].visible }
        }
        val idx = capaActiva.coerceIn(0, max(0, pagina.capas.lastIndex))
        val capa = pagina.capas.getOrNull(idx) ?: return emptyList()
        return if (capa.visible) listOf(idx) else emptyList()
    }

    private fun consultarCandidatos(
        pagina: Pagina,
        indicePagina: IndiceEspacialPagina?,
        region: RectanguloPt,
        capas: List<Int>,
    ): List<Pair<Int, ElementoPagina>> {
        val res = ArrayList<Pair<Int, ElementoPagina>>()
        for (capaIdx in capas) {
            val elems = if (indicePagina != null) {
                indicePagina.consultarRect(region, capaFiltro = capaIdx)
            } else {
                pagina.capas.getOrNull(capaIdx)?.elementos?.filter { it.boundingBox().intersecta(region) }.orEmpty()
            }
            for (el in elems) res.add(capaIdx to el)
        }
        return res
    }

    private fun reordenarListaZ(
        lista: List<ElementoPagina>,
        ids: Set<Long>,
        accion: AccionOrdenZ,
    ): List<ElementoPagina> {
        if (lista.size <= 1 || ids.isEmpty()) return lista
        return when (accion) {
            AccionOrdenZ.TRAER_AL_FRENTE -> {
                val otros = lista.filter { it.id !in ids }
                val sel = lista.filter { it.id in ids }
                otros + sel
            }
            AccionOrdenZ.ENVIAR_ATRAS -> {
                val sel = lista.filter { it.id in ids }
                val otros = lista.filter { it.id !in ids }
                sel + otros
            }
            AccionOrdenZ.SUBIR -> {
                val mut = lista.toMutableList()
                for (i in mut.lastIndex - 1 downTo 0) {
                    if (mut[i].id in ids && mut[i + 1].id !in ids) {
                        val tmp = mut[i]
                        mut[i] = mut[i + 1]
                        mut[i + 1] = tmp
                    }
                }
                mut
            }
            AccionOrdenZ.BAJAR -> {
                val mut = lista.toMutableList()
                for (i in 1..mut.lastIndex) {
                    if (mut[i].id in ids && mut[i - 1].id !in ids) {
                        val tmp = mut[i]
                        mut[i] = mut[i - 1]
                        mut[i - 1] = tmp
                    }
                }
                mut
            }
        }
    }

    internal fun unirRects(a: RectanguloPt?, b: RectanguloPt): RectanguloPt {
        if (a == null) return b
        return RectanguloPt(
            left = min(a.left, b.left),
            top = min(a.top, b.top),
            right = max(a.right, b.right),
            bottom = max(a.bottom, b.bottom),
        )
    }
}
