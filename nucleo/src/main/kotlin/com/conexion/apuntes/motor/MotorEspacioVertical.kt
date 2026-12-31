package com.conexion.apuntes.motor

import com.conexion.apuntes.documento.ComandoDocumento
import com.conexion.apuntes.documento.ConstantesXopp
import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.EstiloFondoSolido
import com.conexion.apuntes.documento.FondoPagina
import com.conexion.apuntes.documento.Pagina
import com.conexion.apuntes.documento.RectanguloPt
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Vista previa de una operación de Espacio Vertical (`verticalSpace`) en curso.
 */
data class EstadoEspacioVerticalVivo(
    val paginaIndice: Int,
    val yCortePt: Float,
    val deltaYPt: Float,
    val soloCapaActiva: Boolean = false,
) {
    val yActualPt: Float get() = yCortePt + deltaYPt
    val deltaCm: Float get() = deltaYPt / ConstantesXopp.PT_POR_CM.toFloat()
}

/**
 * Resultado calculado de aplicar un desplazamiento de Espacio Vertical sobre una página.
 */
data class ResultadoEspacioVertical(
    val comando: ComandoDocumento,
    val cantidadElementosMovidos: Int,
    val cantidadDesbordadosASiguientePagina: Int,
    val creoPaginaNueva: Boolean,
)

/**
 * Motor puro de Espacio Vertical (`verticalSpace`, `W6.1` / `F4.4`),
 * compartido entre Windows y Android (`0` imports `android.*`):
 * - Desplaza hacia abajo (abrir hueco) o hacia arriba (cerrar hueco) todos los elementos cuyo
 *   `boundingBox().top >= yCortePt` (en todas las capas visibles o solo la capa activa).
 * - Acota la compresión hacia arriba para que ningún elemento salga por encima de `y = 0`.
 * - Si abrir espacio empuja elementos completos más allá del borde inferior `pagina.height`,
 *   los traslada limpiamente a la parte superior de la página siguiente (creando una hoja
 *   nueva si era la última), todo en **1 solo [ComandoDocumento] reversible**.
 */
object MotorEspacioVertical {

    private const val MARGEN_SUPERIOR_DESBORDE_PT = 24f

    /**
     * Calcula el desplazamiento efectivo acotado (evita aplastar elementos por encima de `y = 0`).
     */
    fun acotarDeltaY(
        pagina: Pagina,
        yCortePt: Float,
        deltaSolicitadoPt: Float,
        capaFiltro: Int? = null,
    ): Float {
        if (deltaSolicitadoPt >= 0f) return deltaSolicitadoPt
        var minTopMovible = Float.POSITIVE_INFINITY
        val capas = resolverCapas(pagina, capaFiltro)
        for (capaIdx in capas) {
            for (el in pagina.capas[capaIdx].elementos) {
                val top = el.boundingBox().top
                if (top >= yCortePt && top < minTopMovible) {
                    minTopMovible = top
                }
            }
        }
        val limiteArriba = if (minTopMovible.isFinite()) {
            -minTopMovible
        } else {
            -yCortePt
        }
        return max(deltaSolicitadoPt, max(-yCortePt, limiteArriba))
    }

    /**
     * Construye el [ComandoDocumento] atómico para aplicar espacio vertical en [paginaIndice]
     * a partir de [yCortePt] con desplazamiento [deltaSolicitadoPt].
     * Devuelve `null` si el desplazamiento es despreciable o no mueve ningún elemento.
     */
    fun construirComando(
        documento: Documento,
        paginaIndice: Int,
        yCortePt: Float,
        deltaSolicitadoPt: Float,
        capaFiltro: Int? = null,
        empujarDesbordeASiguientePagina: Boolean = true,
    ): ResultadoEspacioVertical? {
        val pagina = documento.paginas.getOrNull(paginaIndice) ?: return null
        val deltaY = acotarDeltaY(pagina, yCortePt, deltaSolicitadoPt, capaFiltro)
        if (abs(deltaY) < 0.5f) return null

        val capas = resolverCapas(pagina, capaFiltro)
        val antesPorCapa = LinkedHashMap<Int, List<ElementoPagina>>()
        val despuesPorCapa = LinkedHashMap<Int, List<ElementoPagina>>()
        val desbordados = ArrayList<ElementoPagina>()
        var minTopDesbordado = Float.POSITIVE_INFINITY
        var movidos = 0
        var regionSucia: RectanguloPt? = null

        for (capaIdx in capas) {
            val capa = pagina.capas[capaIdx]
            val listaAntes = capa.elementos.map { it.copiarProfundo() }
            val listaDespues = ArrayList<ElementoPagina>(capa.elementos.size)
            var capaModificada = false

            for (el in capa.elementos) {
                val cajaAntes = el.boundingBox()
                if (cajaAntes.top >= yCortePt) {
                    val movido = MotorSeleccion.trasladarElemento(el, 0f, deltaY)
                    val cajaDespues = movido.boundingBox()
                    regionSucia = MotorSeleccion.unirRects(regionSucia, cajaAntes)
                    movidos++
                    capaModificada = true

                    if (empujarDesbordeASiguientePagina && deltaY > 0f && cajaDespues.top >= pagina.height - 6f) {
                        desbordados.add(movido)
                        if (cajaDespues.top < minTopDesbordado) minTopDesbordado = cajaDespues.top
                    } else {
                        regionSucia = MotorSeleccion.unirRects(regionSucia, cajaDespues)
                        listaDespues.add(movido)
                    }
                } else {
                    listaDespues.add(el.copiarProfundo())
                }
            }

            if (capaModificada) {
                antesPorCapa[capaIdx] = listaAntes
                despuesPorCapa[capaIdx] = listaDespues
            }
        }

        if (movidos == 0) return null

        val cmdPaginaActual = ComandoDocumento.ModificarMultiplesCapas(
            paginaIndice = paginaIndice,
            antesPorCapa = antesPorCapa,
            despuesPorCapa = despuesPorCapa,
            regionSuciaPt = regionSucia,
        )

        if (desbordados.isEmpty()) {
            return ResultadoEspacioVertical(
                comando = cmdPaginaActual,
                cantidadElementosMovidos = movidos,
                cantidadDesbordadosASiguientePagina = 0,
                creoPaginaNueva = false,
            )
        }

        // Trasladar elementos que salieron del borde inferior al tope de la página siguiente (o nueva)
        val ajusteYDesborde = MARGEN_SUPERIOR_DESBORDE_PT - minTopDesbordado
        val desbordadosReubicados = desbordados.map { MotorSeleccion.trasladarElemento(it, 0f, ajusteYDesborde) }

        val siguienteIdx = paginaIndice + 1
        val existeSiguiente = siguienteIdx in documento.paginas.indices
        val comandos = ArrayList<ComandoDocumento>(2)
        comandos.add(cmdPaginaActual)

        if (existeSiguiente) {
            val pagSig = documento.paginas[siguienteIdx]
            val capaDestIdx = 0
            val antesSig = pagSig.capas.getOrNull(capaDestIdx)?.elementos?.map { it.copiarProfundo() } ?: emptyList()
            val despuesSig = ArrayList<ElementoPagina>(antesSig.size + desbordadosReubicados.size)
            despuesSig.addAll(antesSig)
            despuesSig.addAll(desbordadosReubicados)
            comandos.add(
                ComandoDocumento.ModificarMultiplesCapas(
                    paginaIndice = siguienteIdx,
                    antesPorCapa = mapOf(capaDestIdx to antesSig),
                    despuesPorCapa = mapOf(capaDestIdx to despuesSig),
                    regionSuciaPt = null,
                ),
            )
        } else {
            val fondoNueva = if (pagina.fondo is FondoPagina.Pdf) {
                FondoPagina.Solido(
                    colorArgb = ConstantesXopp.COLOR_PAPEL_BLANCO_ARGB,
                    estilo = EstiloFondoSolido.GRAPH,
                    config = ConstantesXopp.CONFIG_CUADRICULA_BORDE_NEGRITA_5,
                )
            } else {
                pagina.fondo.copiarProfundo()
            }
            val nuevaPagina = Pagina(width = pagina.width, height = pagina.height, fondo = fondoNueva)
            nuevaPagina.asegurarCapaActiva().elementos.addAll(desbordadosReubicados)
            comandos.add(ComandoDocumento.AgregarPagina(siguienteIdx, nuevaPagina))
        }

        return ResultadoEspacioVertical(
            comando = ComandoDocumento.Compuesto(comandos),
            cantidadElementosMovidos = movidos,
            cantidadDesbordadosASiguientePagina = desbordadosReubicados.size,
            creoPaginaNueva = !existeSiguiente,
        )
    }

    private fun resolverCapas(pagina: Pagina, capaFiltro: Int?): List<Int> {
        if (capaFiltro != null) {
            return if (capaFiltro in pagina.capas.indices && pagina.capas[capaFiltro].visible) {
                listOf(capaFiltro)
            } else {
                emptyList()
            }
        }
        return pagina.capas.indices.filter { pagina.capas[it].visible }
    }
}
