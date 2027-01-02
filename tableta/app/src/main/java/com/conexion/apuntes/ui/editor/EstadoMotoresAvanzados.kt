package com.conexion.apuntes.ui.editor

import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.RectanguloPt
import com.conexion.apuntes.motor.EstadoEspacioVerticalVivo
import com.conexion.apuntes.motor.ModoForma
import com.conexion.apuntes.motor.SeleccionActiva

/** Vista previa en vivo de una forma geométrica arrastrada (o spline multinodo en curso). */
data class VistaPreviaFormaViva(
    val paginaIndice: Int,
    val modo: ModoForma,
    val trazos: List<ElementoPagina.Trazo>,
    val nodosSplinePt: List<Pair<Float, Float>> = emptyList(),
)

/** Zona interactiva de la caja de selección (cuerpo, 4 esquinas de escala o manija superior `↻` de rotación). */
enum class ZonaManijaSeleccion {
    NINGUNA,
    CUERPO,
    ESQUINA_NO,
    ESQUINA_NE,
    ESQUINA_SO,
    ESQUINA_SE,
    ROTAR,
}

/** Modo de selección unificado en la UI Android (3 modos de `nucleo/` + selección de texto PDF `F4.6`). */
enum class ModoSeleccionUi(val etiqueta: String) {
    LAZO("Lazo"),
    RECTANGULO("Rect."),
    OBJETO("Objeto"),
    TEXTO_PDF("Texto PDF"),
}

/** Gesto activo de captura de selección (lazo poligonal libre, rectángulo de arrastre o texto PDF). */
data class GestoSeleccionVivo(
    val paginaIndice: Int,
    val modo: ModoSeleccionUi,
    val poligonoPt: FloatArray = FloatArray(0),
    val rectPt: RectanguloPt? = null,
)

/** Estado del editor flotante inline para crear o editar un cuadro de texto `<text>`. */
data class EstadoEdicionTexto(
    val paginaIndice: Int,
    val capaIndice: Int,
    val xPt: Float,
    val yPt: Float,
    val texto: String = "",
    val tamanoPt: Float = 14f,
    val colorArgb: Int = 0xFF1D1F24.toInt(),
    val fuente: String = "Sans",
    val elementoOriginalId: Long? = null,
)

/** Selección activa de texto real extraído desde una página PDF (`F4.6`). */
data class SeleccionTextoPdfActiva(
    val paginaIndice: Int,
    val texto: String,
    val rectangulosPt: List<RectanguloPt>,
)

/** Modo de disposición de páginas en el lienzo (`F4.5`, paridad con Windows). */
enum class ModoDisposicionPaginas(val etiqueta: String) {
    UNA_COLUMNA("1 col."),
    DOBLE_HOJA("Doble"),
    REJILLA("Rejilla"),
    HORIZONTAL("Horiz."),
}

/** Estado del editor modal offline para crear o editar una fórmula LaTeX `<teximage>` (`F5.1`). */
data class EstadoEdicionLatex(
    val paginaIndice: Int,
    val capaIndice: Int,
    val xPt: Float,
    val yPt: Float,
    val latex: String = "",
    val tamanoBasePt: Float = 16f,
    val elementoOriginalId: Long? = null,
    val rectOriginalPt: RectanguloPt? = null,
)

/** Modo del puntero láser efímero (`F5.2`). */
enum class ModoLaser(val etiqueta: String) {
    PLUMA("Pluma"),
    RESALTADOR("Resaltador"),
}

/** Punto efímero del puntero láser (`fadeOut = 550 ms`, nunca muta `Documento`). */
data class PuntoLaser(
    val paginaIndice: Int,
    val xPt: Float,
    val yPt: Float,
    val tiempoMs: Long,
    val modo: ModoLaser = ModoLaser.PLUMA,
)

/**
 * Instantánea en vivo de elementos seleccionados durante arrastre/escala/rotación a 120 Hz (`F5.A3`):
 * se dibuja en el overlay GPU de `VistaLienzo` sin mutar `Documento` ni invalidar `CacheTeselas`.
 */
data class ArrastreSeleccionVivo(
    val paginaIndice: Int,
    val idsOcultos: Set<Long>,
    val elementosVivos: List<ElementoPagina>,
    val cajaActualPt: RectanguloPt,
)

/** Ficha/marcador de audio visible y clicable directamente sobre la hoja (`F5.A4`). */
data class MarcadorAudioEnHoja(
    val paginaIndice: Int,
    val capaIndice: Int,
    val elementoId: Long,
    val xPt: Float,
    val yPt: Float,
    val archivo: String,
    val tsMs: Long = 0L,
    val duracionMs: Long = 0L,
    val etiqueta: String = "",
)

/** Clip `.m4a` perteneciente al cuaderno activo, listado directo en `BarraAudioPapelCalmo` (`F5.A4`). */
data class ClipAudioCuadernoUi(
    val archivo: String,
    val etiqueta: String,
    val duracionMs: Long = 0L,
    val paginaIndice: Int? = null,
    val tieneMarcadorEnHoja: Boolean = false,
)

/** Instantánea inmutable de overlays avanzados que lee `VistaLienzo` en cada frame (`120 Hz`). */
data class OverlaysAvanzadosLienzo(
    val formaViva: VistaPreviaFormaViva? = null,
    val gestoSeleccion: GestoSeleccionVivo? = null,
    val seleccionActiva: SeleccionActiva? = null,
    val arrastreSeleccion: ArrastreSeleccionVivo? = null,
    val seleccionTextoPdf: SeleccionTextoPdfActiva? = null,
    val espacioVertical: EstadoEspacioVerticalVivo? = null,
    val puntosLaser: List<PuntoLaser> = emptyList(),
    val marcadoresAudio: List<MarcadorAudioEnHoja> = emptyList(),
    val archivoAudioReproduciendo: String? = null,
    val audioReproduciendoActivo: Boolean = false,
    val resalteAudioArchivo: String? = null,
    val resalteAudioElementoId: Long? = null,
    val resalteAudioInicioMs: Long = 0L,
    val ocultarFondo: Boolean = false,
    val recolorearPdfNoche: Boolean = true,
)
