package com.conexion.apuntes.documento

import com.conexion.apuntes.motor.ElementoConPosicion
import kotlin.math.max
import kotlin.math.min

/**
 * Efecto observable producido al aplicar o revertir un [ComandoDocumento], usado por
 * `EditorViewModel` para actualizar `VistaLienzo`, `IndiceEspacial`, `CacheTeselas` y `JournalAutoguardado`.
 */
data class EfectoComando(
    val paginaAfectada: Int? = null,
    val regionSuciaPt: RectanguloPt? = null,
    val requiereReindexarPagina: Boolean = false,
    val requiereReconstruirLayout: Boolean = false,
    val requiereInvalidarTodasLasPaginas: Boolean = false,
    val operacionesJournal: List<OperacionJournal> = emptyList(),
)

/**
 * Contrato de comando atómico reversible para el historial Undo/Redo (`100+` pasos).
 */
sealed interface ComandoDocumento {
    fun aplicar(documento: Documento): EfectoComando
    fun revertir(documento: Documento): EfectoComando

    /** Inserta un elemento (trazo, imagen, texto, fórmula) en una capa. */
    data class AgregarElemento(
        val paginaIndice: Int,
        val capaIndice: Int,
        val elemento: ElementoPagina,
        val indiceInsercion: Int = -1,
    ) : ComandoDocumento {
        override fun aplicar(documento: Documento): EfectoComando {
            val pagina = documento.paginas.getOrNull(paginaIndice) ?: return EfectoComando()
            val capa = pagina.capas.getOrNull(capaIndice) ?: pagina.asegurarCapaActiva()
            if (indiceInsercion < 0 || indiceInsercion >= capa.elementos.size) {
                capa.elementos.add(elemento)
            } else {
                capa.elementos.add(indiceInsercion, elemento)
            }
            documento.modificadoUtc = System.currentTimeMillis()
            return EfectoComando(
                paginaAfectada = paginaIndice,
                regionSuciaPt = elemento.boundingBox(),
                requiereReindexarPagina = true,
                operacionesJournal = listOf(
                    OperacionJournal.AgregarElemento(paginaIndice, capaIndice, elemento, indiceInsercion),
                ),
            )
        }

        override fun revertir(documento: Documento): EfectoComando {
            val pagina = documento.paginas.getOrNull(paginaIndice) ?: return EfectoComando()
            val capa = pagina.capas.getOrNull(capaIndice) ?: return EfectoComando()
            val idx = capa.elementos.indexOfLast { it.id == elemento.id }
            if (idx >= 0) capa.elementos.removeAt(idx)
            documento.modificadoUtc = System.currentTimeMillis()
            return EfectoComando(
                paginaAfectada = paginaIndice,
                regionSuciaPt = elemento.boundingBox(),
                requiereReindexarPagina = true,
                operacionesJournal = listOf(
                    OperacionJournal.EliminarElemento(paginaIndice, capaIndice, elemento.id),
                ),
            )
        }
    }

    /** Elimina un elemento individual conservando su posición Z original. */
    data class EliminarElemento(
        val paginaIndice: Int,
        val capaIndice: Int,
        val elemento: ElementoPagina,
        val indiceOriginal: Int,
    ) : ComandoDocumento {
        override fun aplicar(documento: Documento): EfectoComando {
            val pagina = documento.paginas.getOrNull(paginaIndice) ?: return EfectoComando()
            val capa = pagina.capas.getOrNull(capaIndice) ?: return EfectoComando()
            val idx = capa.elementos.indexOfFirst { it.id == elemento.id }
            if (idx >= 0) capa.elementos.removeAt(idx)
            documento.modificadoUtc = System.currentTimeMillis()
            return EfectoComando(
                paginaAfectada = paginaIndice,
                regionSuciaPt = elemento.boundingBox(),
                requiereReindexarPagina = true,
                operacionesJournal = listOf(
                    OperacionJournal.EliminarElemento(paginaIndice, capaIndice, elemento.id),
                ),
            )
        }

        override fun revertir(documento: Documento): EfectoComando {
            val pagina = documento.paginas.getOrNull(paginaIndice) ?: return EfectoComando()
            val capa = pagina.capas.getOrNull(capaIndice) ?: pagina.asegurarCapaActiva()
            val pos = indiceOriginal.coerceIn(0, capa.elementos.size)
            capa.elementos.add(pos, elemento)
            documento.modificadoUtc = System.currentTimeMillis()
            return EfectoComando(
                paginaAfectada = paginaIndice,
                regionSuciaPt = elemento.boundingBox(),
                requiereReindexarPagina = true,
                operacionesJournal = listOf(
                    OperacionJournal.AgregarElemento(paginaIndice, capaIndice, elemento, pos),
                ),
            )
        }
    }

    /**
     * Comando atómico para lotes de borrado (`deleteStroke`), división de trazos (`standard`)
     * o ediciones múltiples sobre una capa.
     */
    data class ModificarLoteElementos(
        val paginaIndice: Int,
        val capaIndice: Int,
        val eliminados: List<ElementoConPosicion>,
        val agregados: List<ElementoConPosicion>,
        val regionSuciaPt: RectanguloPt,
    ) : ComandoDocumento {
        override fun aplicar(documento: Documento): EfectoComando {
            val pagina = documento.paginas.getOrNull(paginaIndice) ?: return EfectoComando()
            val capa = pagina.capas.getOrNull(capaIndice) ?: return EfectoComando()
            val idsEliminar = eliminados.mapTo(HashSet()) { it.elemento.id }
            capa.elementos.removeAll { it.id in idsEliminar }
            // Reinsertar en orden ascendente de índice final para preservar exactamente el orden Z
            for (item in agregados.sortedBy { it.indice }) {
                val pos = item.indice.coerceIn(0, capa.elementos.size)
                capa.elementos.add(pos, item.elemento)
            }
            documento.modificadoUtc = System.currentTimeMillis()
            return EfectoComando(
                paginaAfectada = paginaIndice,
                regionSuciaPt = regionSuciaPt,
                requiereReindexarPagina = true,
                operacionesJournal = listOf(
                    OperacionJournal.ReemplazarCapa(paginaIndice, capaIndice, capa.elementos.toList()),
                ),
            )
        }

        override fun revertir(documento: Documento): EfectoComando {
            val pagina = documento.paginas.getOrNull(paginaIndice) ?: return EfectoComando()
            val capa = pagina.capas.getOrNull(capaIndice) ?: return EfectoComando()
            val idsAgregados = agregados.mapTo(HashSet()) { it.elemento.id }
            capa.elementos.removeAll { it.id in idsAgregados }
            // Reinsertar en orden ascendente de índice original para preservar exactamente el orden Z
            for (item in eliminados.sortedBy { it.indice }) {
                val pos = item.indice.coerceIn(0, capa.elementos.size)
                capa.elementos.add(pos, item.elemento)
            }
            documento.modificadoUtc = System.currentTimeMillis()
            return EfectoComando(
                paginaAfectada = paginaIndice,
                regionSuciaPt = regionSuciaPt,
                requiereReindexarPagina = true,
                operacionesJournal = listOf(
                    OperacionJournal.ReemplazarCapa(paginaIndice, capaIndice, capa.elementos.toList()),
                ),
            )
        }
    }

    /** Reemplaza un elemento en sitio (ej. mover/redimensionar imagen, editar texto o recolorear). */
    data class ReemplazarElemento(
        val paginaIndice: Int,
        val capaIndice: Int,
        val anterior: ElementoPagina,
        val nuevo: ElementoPagina,
    ) : ComandoDocumento {
        override fun aplicar(documento: Documento): EfectoComando =
            intercambiar(documento, buscarId = anterior.id, reemplazo = nuevo)

        override fun revertir(documento: Documento): EfectoComando =
            intercambiar(documento, buscarId = nuevo.id, reemplazo = anterior)

        private fun intercambiar(
            documento: Documento,
            buscarId: Long,
            reemplazo: ElementoPagina,
        ): EfectoComando {
            val pagina = documento.paginas.getOrNull(paginaIndice) ?: return EfectoComando()
            val capa = pagina.capas.getOrNull(capaIndice) ?: return EfectoComando()
            val idx = capa.elementos.indexOfFirst { it.id == buscarId }
            if (idx >= 0) {
                capa.elementos[idx] = reemplazo
            }
            documento.modificadoUtc = System.currentTimeMillis()
            val cajaUnion = unirRectangulos(anterior.boundingBox(), nuevo.boundingBox())
            return EfectoComando(
                paginaAfectada = paginaIndice,
                regionSuciaPt = cajaUnion,
                requiereReindexarPagina = true,
                operacionesJournal = listOf(
                    OperacionJournal.ReemplazarElemento(paginaIndice, capaIndice, buscarId, reemplazo),
                ),
            )
        }
    }

    /** Añade una página nueva o duplicada en [indice]. */
    data class AgregarPagina(
        val indice: Int,
        val pagina: Pagina,
    ) : ComandoDocumento {
        override fun aplicar(documento: Documento): EfectoComando {
            val pos = indice.coerceIn(0, documento.paginas.size)
            documento.paginas.add(pos, pagina.copiarProfundo())
            documento.modificadoUtc = System.currentTimeMillis()
            return EfectoComando(
                paginaAfectada = pos,
                requiereReconstruirLayout = true,
                requiereInvalidarTodasLasPaginas = true,
                operacionesJournal = listOf(OperacionJournal.AgregarPagina(pos, pagina)),
            )
        }

        override fun revertir(documento: Documento): EfectoComando {
            if (indice in documento.paginas.indices && documento.paginas.size > 1) {
                documento.paginas.removeAt(indice)
            }
            documento.modificadoUtc = System.currentTimeMillis()
            return EfectoComando(
                paginaAfectada = (indice - 1).coerceAtLeast(0),
                requiereReconstruirLayout = true,
                requiereInvalidarTodasLasPaginas = true,
                operacionesJournal = listOf(OperacionJournal.EliminarPagina(indice)),
            )
        }
    }

    /** Elimina una página existente (conservando copia profunda para deshacer). */
    data class EliminarPagina(
        val indice: Int,
        val paginaEliminada: Pagina,
    ) : ComandoDocumento {
        override fun aplicar(documento: Documento): EfectoComando {
            if (indice in documento.paginas.indices && documento.paginas.size > 1) {
                documento.paginas.removeAt(indice)
            }
            documento.modificadoUtc = System.currentTimeMillis()
            return EfectoComando(
                paginaAfectada = indice.coerceAtMost(documento.paginas.lastIndex),
                requiereReconstruirLayout = true,
                requiereInvalidarTodasLasPaginas = true,
                operacionesJournal = listOf(OperacionJournal.EliminarPagina(indice)),
            )
        }

        override fun revertir(documento: Documento): EfectoComando {
            val pos = indice.coerceIn(0, documento.paginas.size)
            documento.paginas.add(pos, paginaEliminada.copiarProfundo())
            documento.modificadoUtc = System.currentTimeMillis()
            return EfectoComando(
                paginaAfectada = pos,
                requiereReconstruirLayout = true,
                requiereInvalidarTodasLasPaginas = true,
                operacionesJournal = listOf(OperacionJournal.AgregarPagina(pos, paginaEliminada)),
            )
        }
    }

    /** Reordena una página moviéndola de [indiceOrigen] a [indiceDestino]. */
    data class ReordenarPagina(
        val indiceOrigen: Int,
        val indiceDestino: Int,
    ) : ComandoDocumento {
        override fun aplicar(documento: Documento): EfectoComando =
            mover(documento, origen = indiceOrigen, destino = indiceDestino)

        override fun revertir(documento: Documento): EfectoComando =
            mover(documento, origen = indiceDestino, destino = indiceOrigen)

        private fun mover(documento: Documento, origen: Int, destino: Int): EfectoComando {
            if (origen !in documento.paginas.indices) return EfectoComando()
            val destinoValido = destino.coerceIn(0, documento.paginas.lastIndex)
            if (origen == destinoValido) return EfectoComando(paginaAfectada = origen)
            val pagina = documento.paginas.removeAt(origen)
            documento.paginas.add(destinoValido, pagina)
            documento.modificadoUtc = System.currentTimeMillis()
            return EfectoComando(
                paginaAfectada = destinoValido,
                requiereReconstruirLayout = true,
                requiereInvalidarTodasLasPaginas = true,
                operacionesJournal = listOf(
                    OperacionJournal.ReordenarPagina(origen, destinoValido),
                ),
            )
        }
    }

    /** Cambia tamaño o plantilla/fondo de una página. */
    data class ActualizarPagina(
        val indice: Int,
        val widthAnterior: Float,
        val heightAnterior: Float,
        val fondoAnterior: FondoPagina,
        val widthNuevo: Float,
        val heightNuevo: Float,
        val fondoNuevo: FondoPagina,
    ) : ComandoDocumento {
        override fun aplicar(documento: Documento): EfectoComando =
            aplicarConfig(documento, widthNuevo, heightNuevo, fondoNuevo)

        override fun revertir(documento: Documento): EfectoComando =
            aplicarConfig(documento, widthAnterior, heightAnterior, fondoAnterior)

        private fun aplicarConfig(
            documento: Documento,
            w: Float,
            h: Float,
            fondo: FondoPagina,
        ): EfectoComando {
            val pagina = documento.paginas.getOrNull(indice) ?: return EfectoComando()
            pagina.width = w
            pagina.height = h
            pagina.fondo = fondo.copiarProfundo()
            documento.modificadoUtc = System.currentTimeMillis()
            return EfectoComando(
                paginaAfectada = indice,
                requiereReconstruirLayout = true,
                operacionesJournal = listOf(OperacionJournal.ActualizarPagina(indice, w, h, fondo)),
            )
        }
    }

    /** Aplica un lote de cambios de tamaño/fondo a múltiples páginas en una sola acción atómica. */
    data class ActualizarMultiplesPaginas(
        val cambios: List<ActualizarPagina>,
    ) : ComandoDocumento {
        override fun aplicar(documento: Documento): EfectoComando {
            val ops = ArrayList<OperacionJournal>(cambios.size)
            for (c in cambios) {
                ops.addAll(c.aplicar(documento).operacionesJournal)
            }
            return EfectoComando(
                paginaAfectada = cambios.firstOrNull()?.indice,
                requiereReconstruirLayout = true,
                requiereInvalidarTodasLasPaginas = true,
                operacionesJournal = ops,
            )
        }

        override fun revertir(documento: Documento): EfectoComando {
            val ops = ArrayList<OperacionJournal>(cambios.size)
            for (c in cambios) {
                ops.addAll(c.revertir(documento).operacionesJournal)
            }
            return EfectoComando(
                paginaAfectada = cambios.firstOrNull()?.indice,
                requiereReconstruirLayout = true,
                requiereInvalidarTodasLasPaginas = true,
                operacionesJournal = ops,
            )
        }
    }

    /** Añade una capa en [paginaIndice]. */
    data class AgregarCapa(
        val paginaIndice: Int,
        val capaIndice: Int,
        val nombre: String?,
        val visible: Boolean = true,
    ) : ComandoDocumento {
        override fun aplicar(documento: Documento): EfectoComando {
            val pagina = documento.paginas.getOrNull(paginaIndice) ?: return EfectoComando()
            val pos = capaIndice.coerceIn(0, pagina.capas.size)
            pagina.capas.add(pos, Capa(nombre = nombre, visible = visible))
            documento.modificadoUtc = System.currentTimeMillis()
            return EfectoComando(
                paginaAfectada = paginaIndice,
                requiereReindexarPagina = true,
                operacionesJournal = listOf(OperacionJournal.AgregarCapa(paginaIndice, pos, nombre, visible)),
            )
        }

        override fun revertir(documento: Documento): EfectoComando {
            val pagina = documento.paginas.getOrNull(paginaIndice) ?: return EfectoComando()
            if (capaIndice in pagina.capas.indices && pagina.capas.size > 1) {
                pagina.capas.removeAt(capaIndice)
            }
            documento.modificadoUtc = System.currentTimeMillis()
            return EfectoComando(
                paginaAfectada = paginaIndice,
                requiereReindexarPagina = true,
                operacionesJournal = listOf(OperacionJournal.EliminarCapa(paginaIndice, capaIndice)),
            )
        }
    }

    /** Elimina una capa existente conservando todos sus elementos para Undo/Redo atómico. */
    data class EliminarCapa(
        val paginaIndice: Int,
        val capaIndice: Int,
        val capaEliminada: Capa,
    ) : ComandoDocumento {
        override fun aplicar(documento: Documento): EfectoComando {
            val pagina = documento.paginas.getOrNull(paginaIndice) ?: return EfectoComando()
            if (capaIndice !in pagina.capas.indices || pagina.capas.size <= 1) return EfectoComando()
            pagina.capas.removeAt(capaIndice)
            documento.modificadoUtc = System.currentTimeMillis()
            return EfectoComando(
                paginaAfectada = paginaIndice,
                requiereReindexarPagina = true,
                operacionesJournal = listOf(OperacionJournal.EliminarCapa(paginaIndice, capaIndice)),
            )
        }

        override fun revertir(documento: Documento): EfectoComando {
            val pagina = documento.paginas.getOrNull(paginaIndice) ?: return EfectoComando()
            val pos = capaIndice.coerceIn(0, pagina.capas.size)
            val restaurada = capaEliminada.copiarProfundo()
            pagina.capas.add(pos, restaurada)
            documento.modificadoUtc = System.currentTimeMillis()
            val ops = ArrayList<OperacionJournal>(2)
            ops.add(OperacionJournal.AgregarCapa(paginaIndice, pos, restaurada.nombre, restaurada.visible))
            if (restaurada.elementos.isNotEmpty()) {
                ops.add(OperacionJournal.ReemplazarCapa(paginaIndice, pos, restaurada.elementos.toList()))
            }
            return EfectoComando(
                paginaAfectada = paginaIndice,
                requiereReindexarPagina = true,
                operacionesJournal = ops,
            )
        }
    }

    /** Renombra o cambia la visibilidad de una capa con soporte completo de Undo/Redo. */
    data class ActualizarCapa(
        val paginaIndice: Int,
        val capaIndice: Int,
        val nombreAnterior: String?,
        val visibleAnterior: Boolean,
        val nombreNuevo: String?,
        val visibleNuevo: Boolean,
    ) : ComandoDocumento {
        override fun aplicar(documento: Documento): EfectoComando =
            aplicarEstado(documento, nombreNuevo, visibleNuevo)

        override fun revertir(documento: Documento): EfectoComando =
            aplicarEstado(documento, nombreAnterior, visibleAnterior)

        private fun aplicarEstado(documento: Documento, nombre: String?, visible: Boolean): EfectoComando {
            val capa = documento.paginas.getOrNull(paginaIndice)?.capas?.getOrNull(capaIndice)
                ?: return EfectoComando()
            capa.nombre = nombre
            capa.visible = visible
            documento.modificadoUtc = System.currentTimeMillis()
            return EfectoComando(
                paginaAfectada = paginaIndice,
                requiereReindexarPagina = false,
                operacionesJournal = listOf(OperacionJournal.ActualizarCapa(paginaIndice, capaIndice, nombre, visible)),
            )
        }
    }

    /**
     * Fusiona la capa [capaIndiceSuperior] (`>= 1`) sobre la capa inmediatamente inferior (`idx - 1`)
     * conservando el orden Z y eliminando la capa superior en un único paso reversible.
     */
    data class FusionarCapaAbajo(
        val paginaIndice: Int,
        val capaIndiceSuperior: Int,
        val capaSuperiorOriginal: Capa,
        val elementosInferiorAntes: List<ElementoPagina>,
    ) : ComandoDocumento {
        override fun aplicar(documento: Documento): EfectoComando {
            val pagina = documento.paginas.getOrNull(paginaIndice) ?: return EfectoComando()
            if (capaIndiceSuperior <= 0 || capaIndiceSuperior !in pagina.capas.indices) return EfectoComando()
            val inferiorIdx = capaIndiceSuperior - 1
            val inferior = pagina.capas[inferiorIdx]
            inferior.elementos.clear()
            elementosInferiorAntes.forEach { inferior.elementos.add(it.copiarProfundo()) }
            capaSuperiorOriginal.elementos.forEach { inferior.elementos.add(it.copiarProfundo()) }
            pagina.capas.removeAt(capaIndiceSuperior)
            documento.modificadoUtc = System.currentTimeMillis()
            return EfectoComando(
                paginaAfectada = paginaIndice,
                requiereReindexarPagina = true,
                operacionesJournal = listOf(
                    OperacionJournal.ReemplazarCapa(paginaIndice, inferiorIdx, inferior.elementos.toList()),
                    OperacionJournal.EliminarCapa(paginaIndice, capaIndiceSuperior),
                ),
            )
        }

        override fun revertir(documento: Documento): EfectoComando {
            val pagina = documento.paginas.getOrNull(paginaIndice) ?: return EfectoComando()
            val inferiorIdx = capaIndiceSuperior - 1
            if (inferiorIdx !in pagina.capas.indices) return EfectoComando()
            val inferior = pagina.capas[inferiorIdx]
            inferior.elementos.clear()
            elementosInferiorAntes.forEach { inferior.elementos.add(it.copiarProfundo()) }
            val restaurada = capaSuperiorOriginal.copiarProfundo()
            val pos = capaIndiceSuperior.coerceIn(0, pagina.capas.size)
            pagina.capas.add(pos, restaurada)
            documento.modificadoUtc = System.currentTimeMillis()
            return EfectoComando(
                paginaAfectada = paginaIndice,
                requiereReindexarPagina = true,
                operacionesJournal = listOf(
                    OperacionJournal.ReemplazarCapa(paginaIndice, inferiorIdx, inferior.elementos.toList()),
                    OperacionJournal.AgregarCapa(paginaIndice, pos, restaurada.nombre, restaurada.visible),
                    OperacionJournal.ReemplazarCapa(paginaIndice, pos, restaurada.elementos.toList()),
                ),
            )
        }
    }

    /**
     * Reemplaza atómicamente los elementos de una o varias capas de una página (ideal para
     * selección multicapa, movimiento entre capas, reordenamiento Z y espacio vertical).
     */
    data class ModificarMultiplesCapas(
        val paginaIndice: Int,
        val antesPorCapa: Map<Int, List<ElementoPagina>>,
        val despuesPorCapa: Map<Int, List<ElementoPagina>>,
        val regionSuciaPt: RectanguloPt? = null,
    ) : ComandoDocumento {
        override fun aplicar(documento: Documento): EfectoComando =
            aplicarMapa(documento, despuesPorCapa)

        override fun revertir(documento: Documento): EfectoComando =
            aplicarMapa(documento, antesPorCapa)

        private fun aplicarMapa(
            documento: Documento,
            mapa: Map<Int, List<ElementoPagina>>,
        ): EfectoComando {
            val pagina = documento.paginas.getOrNull(paginaIndice) ?: return EfectoComando()
            val ops = ArrayList<OperacionJournal>(mapa.size)
            for ((capaIdx, nuevos) in mapa.entries.sortedBy { it.key }) {
                val capa = pagina.capas.getOrNull(capaIdx) ?: continue
                capa.elementos.clear()
                nuevos.forEach { capa.elementos.add(it.copiarProfundo()) }
                ops.add(OperacionJournal.ReemplazarCapa(paginaIndice, capaIdx, capa.elementos.toList()))
            }
            documento.modificadoUtc = System.currentTimeMillis()
            return EfectoComando(
                paginaAfectada = paginaIndice,
                regionSuciaPt = regionSuciaPt,
                requiereReindexarPagina = true,
                operacionesJournal = ops,
            )
        }
    }

    /** Agrupa múltiples comandos en una única operación atómica de Undo/Redo (ej. espacio vertical con desborde a página siguiente). */
    data class Compuesto(
        val comandos: List<ComandoDocumento>,
    ) : ComandoDocumento {
        override fun aplicar(documento: Documento): EfectoComando {
            val ops = ArrayList<OperacionJournal>()
            var layout = false
            var invalidarTodo = false
            var reindexar = false
            var paginaUnica: Int? = null
            var multiplesPaginas = false
            var region: RectanguloPt? = null
            for (cmd in comandos) {
                val ef = cmd.aplicar(documento)
                ops.addAll(ef.operacionesJournal)
                layout = layout || ef.requiereReconstruirLayout
                invalidarTodo = invalidarTodo || ef.requiereInvalidarTodasLasPaginas
                reindexar = reindexar || ef.requiereReindexarPagina
                val p = ef.paginaAfectada
                if (p != null) {
                    if (paginaUnica == null) paginaUnica = p else if (paginaUnica != p) multiplesPaginas = true
                }
                val r = ef.regionSuciaPt
                if (r != null) region = if (region == null) r else unirRectangulos(region, r)
            }
            return EfectoComando(
                paginaAfectada = if (multiplesPaginas) null else paginaUnica,
                regionSuciaPt = if (multiplesPaginas) null else region,
                requiereReindexarPagina = reindexar,
                requiereReconstruirLayout = layout,
                requiereInvalidarTodasLasPaginas = invalidarTodo || multiplesPaginas,
                operacionesJournal = ops,
            )
        }

        override fun revertir(documento: Documento): EfectoComando {
            val ops = ArrayList<OperacionJournal>()
            var layout = false
            var invalidarTodo = false
            var reindexar = false
            var paginaUnica: Int? = null
            var multiplesPaginas = false
            var region: RectanguloPt? = null
            for (cmd in comandos.asReversed()) {
                val ef = cmd.revertir(documento)
                ops.addAll(ef.operacionesJournal)
                layout = layout || ef.requiereReconstruirLayout
                invalidarTodo = invalidarTodo || ef.requiereInvalidarTodasLasPaginas
                reindexar = reindexar || ef.requiereReindexarPagina
                val p = ef.paginaAfectada
                if (p != null) {
                    if (paginaUnica == null) paginaUnica = p else if (paginaUnica != p) multiplesPaginas = true
                }
                val r = ef.regionSuciaPt
                if (r != null) region = if (region == null) r else unirRectangulos(region, r)
            }
            return EfectoComando(
                paginaAfectada = if (multiplesPaginas) null else paginaUnica,
                regionSuciaPt = if (multiplesPaginas) null else region,
                requiereReindexarPagina = reindexar,
                requiereReconstruirLayout = layout,
                requiereInvalidarTodasLasPaginas = invalidarTodo || multiplesPaginas,
                operacionesJournal = ops,
            )
        }
    }
}

/**
 * Pila Undo/Redo profunda (`150` pasos por defecto, superando el requisito de `100+` pasos)
 * basada en comandos atómicos reversibles.
 */
class HistorialComandos(
    val capacidadMaxima: Int = CAPACIDAD_DEFECTO,
) {
    init {
        require(capacidadMaxima >= 1) { "capacidadMaxima debe ser >= 1" }
    }

    private val pilaUndo = ArrayDeque<ComandoDocumento>()
    private val pilaRedo = ArrayDeque<ComandoDocumento>()

    val puedeDeshacer: Boolean get() = pilaUndo.isNotEmpty()
    val puedeRehacer: Boolean get() = pilaRedo.isNotEmpty()
    val cantidadUndo: Int get() = pilaUndo.size
    val cantidadRedo: Int get() = pilaRedo.size

    /** Aplica [comando] sobre [documento], lo registra en Undo y limpia Redo. */
    fun ejecutar(documento: Documento, comando: ComandoDocumento): EfectoComando {
        val efecto = comando.aplicar(documento)
        registrarAplicado(comando)
        return efecto
    }

    /**
     * Registra un comando que ya se aplicó incrementalmente en vivo durante un gesto
     * (por ej. un trazo consolidado o un barrido de borrador), limpiando Redo.
     */
    fun registrarAplicado(comando: ComandoDocumento) {
        pilaUndo.addLast(comando)
        while (pilaUndo.size > capacidadMaxima) {
            pilaUndo.removeFirst()
        }
        pilaRedo.clear()
    }

    /** Revierte el último comando y lo mueve a la pila de Redo. */
    fun deshacer(documento: Documento): EfectoComando? {
        val cmd = pilaUndo.removeLastOrNull() ?: return null
        val efecto = cmd.revertir(documento)
        pilaRedo.addLast(cmd)
        return efecto
    }

    /** Re-aplica el último comando deshecho y lo devuelve a Undo. */
    fun rehacer(documento: Documento): EfectoComando? {
        val cmd = pilaRedo.removeLastOrNull() ?: return null
        val efecto = cmd.aplicar(documento)
        pilaUndo.addLast(cmd)
        return efecto
    }

    fun limpiar() {
        pilaUndo.clear()
        pilaRedo.clear()
    }

    companion object {
        const val CAPACIDAD_DEFECTO = 150
    }
}

private fun unirRectangulos(a: RectanguloPt, b: RectanguloPt): RectanguloPt = RectanguloPt(
    left = min(a.left, b.left),
    top = min(a.top, b.top),
    right = max(a.right, b.right),
    bottom = max(a.bottom, b.bottom),
)
