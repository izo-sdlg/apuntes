package com.conexion.apuntes.desktop.editor

import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.RectanguloPt
import com.conexion.apuntes.motor.EstadoEspacioVerticalVivo
import com.conexion.apuntes.motor.ModoForma
import com.conexion.apuntes.motor.ModoSeleccion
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

/** Gesto activo de captura de selección (lazo poligonal libre o rectángulo de arrastre). */
data class GestoSeleccionVivo(
    val paginaIndice: Int,
    val modo: ModoSeleccion,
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

/** Punto efímero del puntero láser (`fadeOut = 550 ms`, nunca muta `Documento`). */
data class PuntoLaser(
    val paginaIndice: Int,
    val xPt: Float,
    val yPt: Float,
    val tiempoMs: Long,
)

/** Ficha/marcador de audio visible y clicable directamente sobre la hoja en Windows (`F5.A10`). */
data class MarcadorAudioEnHojaDesktop(
    val paginaIndice: Int,
    val capaIndice: Int,
    val elementoId: Long,
    val xPt: Float,
    val yPt: Float,
    val archivo: String,
    val tsMs: Long = 0L,
    val etiqueta: String = "",
    val disponibleEnDisco: Boolean = true,
)

/** Clip `.m4a` perteneciente al cuaderno abierto en Windows (`F5.A10`). */
data class ClipAudioDesktopUi(
    val archivo: String,
    val etiqueta: String,
    val paginaIndice: Int? = null,
    val disponibleEnDisco: Boolean = true,
)

/** Estado UI de reproducción y lista de clips de audio en Windows (`F5.A10`). */
data class EstadoAudioDesktopUi(
    val archivoReproduciendo: String? = null,
    val reproduciendo: Boolean = false,
    val posicionMs: Long = 0L,
    val duracionMs: Long = 0L,
    val clips: List<ClipAudioDesktopUi> = emptyList(),
    val mostrarListaClips: Boolean = false,
)

/** Instantánea inmutable de overlays avanzados que lee `LienzoDesktop` en cada frame GPU. */
data class OverlaysAvanzadosLienzo(
    val formaViva: VistaPreviaFormaViva? = null,
    val gestoSeleccion: GestoSeleccionVivo? = null,
    val seleccionActiva: SeleccionActiva? = null,
    val espacioVertical: EstadoEspacioVerticalVivo? = null,
    val puntosLaser: List<PuntoLaser> = emptyList(),
    val ahoraLaserMs: Long = 0L,
    val marcadoresAudio: List<MarcadorAudioEnHojaDesktop> = emptyList(),
    val archivoAudioReproduciendo: String? = null,
    val audioReproduciendoActivo: Boolean = false,
    val resalteAudioArchivo: String? = null,
    val resalteAudioElementoId: Long? = null,
    val resalteAudioIntensidad: Float = 0f,
    val ocultarFondo: Boolean = false,
    val recolorearPdfNoche: Boolean = true,
)
