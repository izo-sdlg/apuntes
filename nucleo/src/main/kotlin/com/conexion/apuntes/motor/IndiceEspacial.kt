package com.conexion.apuntes.motor

import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.Pagina
import com.conexion.apuntes.documento.RectanguloPt
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Índice espacial por página basado en una grilla uniforme dispersa de celdas de `32 × 32 pt`.
 *
 * Permite:
 * - Consultas por rectángulo (renderizado de teselas `512×512 px` a cualquier zoom `0.15x`–`10x`)
 *   evaluando únicamente los elementos que intersectan la tesela y preservando su orden Z real.
 * - Consultas por punto + radio en `O(1)` promedio para borrador (`deleteStroke` / `standard`)
 *   y selección en páginas densas de 2,000+ trazos.
 *
 * Seguro para lectura concurrente desde hilos de teselado y escritura desde el hilo UI.
 */
class IndiceEspacialPagina(
    val tamanoCeldaPt: Float = TAMANO_CELDA_DEFECTO_PT,
) {
    init {
        require(tamanoCeldaPt > 0f && tamanoCeldaPt.isFinite()) {
            "tamanoCeldaPt debe ser positivo: $tamanoCeldaPt"
        }
    }

    private data class EntradaElemento(
        val elemento: ElementoPagina,
        val capaIndice: Int,
        val ordenInsercion: Long,
        val subOrden: Long,
        val caja: RectanguloPt,
        val celdas: LongArray,
        val esGrande: Boolean,
    )

    private val lock = ReentrantReadWriteLock()
    private val grilla = HashMap<Long, MutableList<Long>>()
    private val entradas = HashMap<Long, EntradaElemento>()
    private val elementosGrandes = LinkedHashSet<Long>()
    private var contadorOrden = 0L
    private var contadorSubOrden = 0L

    val totalElementos: Int
        get() = lock.read { entradas.size }

    val totalCeldasOcupadas: Int
        get() = lock.read { grilla.size }

    /** Reconstruye el índice completo a partir de todas las capas de [pagina]. */
    fun reconstruir(pagina: Pagina) = lock.write {
        grilla.clear()
        entradas.clear()
        elementosGrandes.clear()
        contadorOrden = 0L
        contadorSubOrden = 0L
        for (capaIdx in pagina.capas.indices) {
            val capa = pagina.capas[capaIdx]
            for (elemento in capa.elementos) {
                insertarInterno(capaIdx, elemento)
            }
        }
    }

    /** Inserta o reemplaza un elemento en la capa indicada. */
    fun insertar(capaIndice: Int, elemento: ElementoPagina) = lock.write {
        if (entradas.containsKey(elemento.id)) {
            eliminarInterno(elemento.id)
        }
        insertarInterno(capaIndice, elemento)
    }

    /** Elimina un elemento por su ID en `O(k)` donde `k` es la cantidad de celdas que ocupaba. */
    fun eliminar(elementoId: Long): Boolean = lock.write {
        eliminarInterno(elementoId)
    }

    /** Reemplaza un elemento conservando su posición exacta en el orden Z del índice. */
    fun reemplazar(capaIndice: Int, elementoAnteriorId: Long, nuevoElemento: ElementoPagina) = lock.write {
        val ordenPrev = entradas[elementoAnteriorId]?.ordenInsercion
        eliminarInterno(elementoAnteriorId)
        insertarInterno(capaIndice, nuevoElemento, ordenForzado = ordenPrev)
    }

    /**
     * Reemplaza un elemento por 0 o más piezas derivadas (p. ej. al dividir un trazo con borrador
     * `standard`), heredando exactamente el [EntradaElemento.ordenInsercion] original para que las
     * piezas nunca salten en Z por encima de trazos posteriores (como borrador `whiteout`).
     */
    fun reemplazarPorMultiples(
        capaIndice: Int,
        elementoAnteriorId: Long,
        nuevosElementos: List<ElementoPagina>,
    ) = lock.write {
        val ordenPrev = entradas[elementoAnteriorId]?.ordenInsercion
        eliminarInterno(elementoAnteriorId)
        for (nuevo in nuevosElementos) {
            if (entradas.containsKey(nuevo.id)) {
                eliminarInterno(nuevo.id)
            }
            insertarInterno(capaIndice, nuevo, ordenForzado = ordenPrev)
        }
    }

    /** Limpia por completo el índice de la página. */
    fun limpiar() = lock.write {
        grilla.clear()
        entradas.clear()
        elementosGrandes.clear()
        contadorOrden = 0L
        contadorSubOrden = 0L
    }

    /**
     * Devuelve todos los elementos cuyo bounding box intersecta [region], ordenados en su
     * orden Z real `(capaIndice, ordenInsercion)`.
     *
     * Si [capasVisibles] no es `null`, omite directamente capas ocultas.
     */
    fun consultarRect(
        region: RectanguloPt,
        capaFiltro: Int? = null,
        capasVisibles: BooleanArray? = null,
    ): List<ElementoPagina> = lock.read {
        if (entradas.isEmpty()) return emptyList()
        val ids = HashSet<Long>(32)

        val minCx = celdaDe(region.left)
        val maxCx = celdaDe(region.right)
        val minCy = celdaDe(region.top)
        val maxCy = celdaDe(region.bottom)

        val anchoCeldas = maxCx.toLong() - minCx.toLong() + 1L
        val altoCeldas = maxCy.toLong() - minCy.toLong() + 1L

        if (anchoCeldas * altoCeldas > entradas.size.toLong() * 2L && entradas.size < 256) {
            // Para páginas muy vacías y regiones enormes, iterar directo sobre entradas es más rápido.
            for ((id, entrada) in entradas) {
                if (cumpleFiltroCapa(entrada, capaFiltro, capasVisibles) && entrada.caja.intersecta(region)) {
                    ids.add(id)
                }
            }
        } else {
            for (cx in minCx..maxCx) {
                for (cy in minCy..maxCy) {
                    val lista = grilla[claveCelda(cx, cy)] ?: continue
                    for (i in lista.indices) {
                        ids.add(lista[i])
                    }
                }
            }
            for (idGrande in elementosGrandes) {
                ids.add(idGrande)
            }
        }

        if (ids.isEmpty()) return emptyList()

        val resultado = ArrayList<EntradaElemento>(ids.size)
        for (id in ids) {
            val entrada = entradas[id] ?: continue
            if (!cumpleFiltroCapa(entrada, capaFiltro, capasVisibles)) continue
            if (entrada.caja.intersecta(region)) {
                resultado.add(entrada)
            }
        }
        if (resultado.size > 1) {
            resultado.sortWith(COMPARATOR_ORDEN_Z)
        }
        return resultado.map { it.elemento }
    }

    /**
     * Devuelve todos los elementos cuyo bounding box intersecta el entorno circular `(xPt, yPt, radioPt)`.
     */
    fun consultarPunto(
        xPt: Float,
        yPt: Float,
        radioPt: Float,
        capaFiltro: Int? = null,
        capasVisibles: BooleanArray? = null,
    ): List<ElementoPagina> {
        val r = max(0f, radioPt)
        val region = RectanguloPt(xPt - r, yPt - r, xPt + r, yPt + r)
        return consultarRect(region, capaFiltro = capaFiltro, capasVisibles = capasVisibles)
    }

    /**
     * Hit-test geométrico exacto para trazos (útil para borrador `deleteStroke`/`standard` y selección):
     * filtra primero en `O(1)` por grilla y luego verifica distancia exacta punto-a-segmento
     * teniendo en cuenta el grosor real del segmento en `pt`.
     */
    fun consultarTrazosTocando(
        xPt: Float,
        yPt: Float,
        radioPt: Float,
        capaFiltro: Int? = null,
        capasVisibles: BooleanArray? = null,
    ): List<ElementoPagina.Trazo> {
        val r = max(0f, radioPt)
        val candidatos = consultarPunto(xPt, yPt, r, capaFiltro = capaFiltro, capasVisibles = capasVisibles)
        if (candidatos.isEmpty()) return emptyList()

        val tocados = ArrayList<ElementoPagina.Trazo>()
        for (el in candidatos) {
            if (el !is ElementoPagina.Trazo) continue
            if (trazoTocaPunto(el, xPt, yPt, r)) {
                tocados.add(el)
            }
        }
        return tocados
    }

    private fun insertarInterno(capaIndice: Int, elemento: ElementoPagina, ordenForzado: Long? = null) {
        val caja = elemento.boundingBox()
        val minCx = celdaDe(caja.left)
        val maxCx = celdaDe(caja.right)
        val minCy = celdaDe(caja.top)
        val maxCy = celdaDe(caja.bottom)

        val totalCeldas = (maxCx.toLong() - minCx.toLong() + 1L) * (maxCy.toLong() - minCy.toLong() + 1L)
        val esGrande = totalCeldas > MAX_CELDAS_POR_ELEMENTO || totalCeldas <= 0L

        val celdas = if (esGrande) {
            elementosGrandes.add(elemento.id)
            LongArray(0)
        } else {
            val arr = LongArray(totalCeldas.toInt())
            var k = 0
            for (cx in minCx..maxCx) {
                for (cy in minCy..maxCy) {
                    val clave = claveCelda(cx, cy)
                    arr[k++] = clave
                    val lista = grilla.getOrPut(clave) { ArrayList(4) }
                    lista.add(elemento.id)
                }
            }
            arr
        }

        val orden = ordenForzado ?: contadorOrden++
        val sub = if (ordenForzado != null) ++contadorSubOrden else 0L

        entradas[elemento.id] = EntradaElemento(
            elemento = elemento,
            capaIndice = capaIndice,
            ordenInsercion = orden,
            subOrden = sub,
            caja = caja,
            celdas = celdas,
            esGrande = esGrande,
        )
    }

    private fun eliminarInterno(elementoId: Long): Boolean {
        val entrada = entradas.remove(elementoId) ?: return false
        if (entrada.esGrande) {
            elementosGrandes.remove(elementoId)
        } else {
            for (clave in entrada.celdas) {
                val lista = grilla[clave] ?: continue
                val idx = lista.indexOf(elementoId)
                if (idx >= 0) {
                    val ultimo = lista.lastIndex
                    if (idx != ultimo) {
                        lista[idx] = lista[ultimo]
                    }
                    lista.removeAt(ultimo)
                    if (lista.isEmpty()) {
                        grilla.remove(clave)
                    }
                }
            }
        }
        return true
    }

    private fun cumpleFiltroCapa(
        entrada: EntradaElemento,
        capaFiltro: Int?,
        capasVisibles: BooleanArray?,
    ): Boolean {
        if (capaFiltro != null && entrada.capaIndice != capaFiltro) return false
        if (capasVisibles != null) {
            val idx = entrada.capaIndice
            if (idx !in capasVisibles.indices || !capasVisibles[idx]) return false
        }
        return true
    }

    private fun celdaDe(coordPt: Float): Int = floor(coordPt / tamanoCeldaPt).toInt()

    companion object {
        const val TAMANO_CELDA_DEFECTO_PT = 32f
        private const val MAX_CELDAS_POR_ELEMENTO = 4096L

        private val COMPARATOR_ORDEN_Z = Comparator<EntradaElemento> { a, b ->
            val cmpCapa = a.capaIndice.compareTo(b.capaIndice)
            if (cmpCapa != 0) return@Comparator cmpCapa
            val cmpOrden = a.ordenInsercion.compareTo(b.ordenInsercion)
            if (cmpOrden != 0) cmpOrden else a.subOrden.compareTo(b.subOrden)
        }

        internal fun claveCelda(cx: Int, cy: Int): Long =
            (cx.toLong() shl 32) or (cy.toLong() and 0xFFFFFFFFL)

        /**
         * Evalúa con precisión geométrica si [trazo] intersecta el círculo `(xPt, yPt, radioPt)`.
         */
        fun trazoTocaPunto(
            trazo: ElementoPagina.Trazo,
            xPt: Float,
            yPt: Float,
            radioPt: Float,
        ): Boolean {
            val n = trazo.numPuntos
            if (n == 0) return false
            if (n == 1) {
                val umbral = radioPt + trazo.anchoBase * 0.5f
                val dx = xPt - trazo.x(0)
                val dy = yPt - trazo.y(0)
                return dx * dx + dy * dy <= umbral * umbral
            }
            for (i in 0 until n - 1) {
                val anchoSeg = trazo.anchoEnSegmento(i)
                val umbral = radioPt + anchoSeg * 0.5f
                val ax = trazo.x(i)
                val ay = trazo.y(i)
                val bx = trazo.x(i + 1)
                val by = trazo.y(i + 1)
                // Descarte rápido por AABB del segmento
                if (xPt < min(ax, bx) - umbral || xPt > max(ax, bx) + umbral) continue
                if (yPt < min(ay, by) - umbral || yPt > max(ay, by) + umbral) continue
                if (distanciaPuntoASegmentoSq(xPt, yPt, ax, ay, bx, by) <= umbral * umbral) {
                    return true
                }
            }
            return false
        }

        /** Distancia euclidiana al cuadrado entre el punto `P(px, py)` y el segmento `AB`. */
        fun distanciaPuntoASegmentoSq(
            px: Float,
            py: Float,
            ax: Float,
            ay: Float,
            bx: Float,
            by: Float,
        ): Float {
            val abx = bx - ax
            val aby = by - ay
            val lenSq = abx * abx + aby * aby
            if (lenSq <= 1e-8f) {
                val dx = px - ax
                val dy = py - ay
                return dx * dx + dy * dy
            }
            val t = (((px - ax) * abx + (py - ay) * aby) / lenSq).coerceIn(0f, 1f)
            val proyX = ax + t * abx
            val proyY = ay + t * aby
            val dx = px - proyX
            val dy = py - proyY
            return dx * dx + dy * dy
        }
    }
}

/**
 * Contenedor de índices espaciales para todas las páginas de un [Documento].
 */
class IndiceEspacialDocumento(
    private val tamanoCeldaPt: Float = IndiceEspacialPagina.TAMANO_CELDA_DEFECTO_PT,
) {
    private val lock = ReentrantReadWriteLock()
    private val porPagina = ArrayList<IndiceEspacialPagina>()

    fun reconstruir(documento: Documento) = lock.write {
        porPagina.clear()
        for (pagina in documento.paginas) {
            val idx = IndiceEspacialPagina(tamanoCeldaPt)
            idx.reconstruir(pagina)
            porPagina.add(idx)
        }
    }

    fun reconstruirPagina(paginaIndice: Int, pagina: Pagina) = lock.write {
        asegurarTamano(paginaIndice + 1)
        porPagina[paginaIndice].reconstruir(pagina)
    }

    fun obtenerPagina(paginaIndice: Int): IndiceEspacialPagina? = lock.read {
        porPagina.getOrNull(paginaIndice)
    }

    fun agregarElemento(paginaIndice: Int, capaIndice: Int, elemento: ElementoPagina) = lock.write {
        asegurarTamano(paginaIndice + 1)
        porPagina[paginaIndice].insertar(capaIndice, elemento)
    }

    fun eliminarElemento(paginaIndice: Int, elementoId: Long): Boolean = lock.write {
        porPagina.getOrNull(paginaIndice)?.eliminar(elementoId) ?: false
    }

    fun reemplazarElemento(
        paginaIndice: Int,
        capaIndice: Int,
        anteriorId: Long,
        nuevoElemento: ElementoPagina,
    ) = lock.write {
        asegurarTamano(paginaIndice + 1)
        porPagina[paginaIndice].reemplazar(capaIndice, anteriorId, nuevoElemento)
    }

    fun insertarPagina(indice: Int, pagina: Pagina) = lock.write {
        val pos = indice.coerceIn(0, porPagina.size)
        val nuevo = IndiceEspacialPagina(tamanoCeldaPt)
        nuevo.reconstruir(pagina)
        porPagina.add(pos, nuevo)
    }

    fun eliminarPagina(indice: Int) = lock.write {
        if (indice in porPagina.indices) {
            porPagina.removeAt(indice)
        }
    }

    fun limpiar() = lock.write {
        porPagina.clear()
    }

    private fun asegurarTamano(minimo: Int) {
        while (porPagina.size < minimo) {
            porPagina.add(IndiceEspacialPagina(tamanoCeldaPt))
        }
    }
}
