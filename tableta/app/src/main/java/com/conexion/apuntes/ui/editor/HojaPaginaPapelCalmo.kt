package com.conexion.apuntes.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.conexion.apuntes.documento.ConstantesXopp
import com.conexion.apuntes.documento.DimensionesPagina
import com.conexion.apuntes.documento.FondoPagina
import com.conexion.apuntes.documento.OrientacionPagina
import com.conexion.apuntes.documento.TamanoHojaPreset
import com.conexion.apuntes.documento.UnidadMedida
import com.conexion.apuntes.motor.RenderizadorFondo
import com.conexion.apuntes.ui.tema.IconoCalmo
import com.conexion.apuntes.ui.tema.IconosPapelCalmo
import com.conexion.apuntes.ui.tema.LocalPapelCalmo
import com.conexion.apuntes.ui.tema.TextoCalmo
import com.conexion.apuntes.ui.tema.TipografiaPapelCalmo
import com.conexion.apuntes.ui.tema.appleGlass
import dev.chrisbanes.haze.HazeState
import java.util.Locale

/**
 * Hoja modal «Papel Calmo» para gestión completa de páginas (`F3.6`):
 * - Acciones rápidas: Antes · Después · Al final · Duplicar · Eliminar + Auto-añadir al final (`emptyLastPageAppend`).
 * - Plantillas vectoriales 1:1 con `pagetemplates.ini` (`plain`, `graph`, `graph_border`, `graph_bold5`,
 *   `ruled`, `lined` margen izq./der. `m1=-72`, `dotted`, `isodotted`, `isograph`, `staves`).
 * - Color de papel suave (6 tonos) + tamaño de hoja (`A1`–`A5`, `Carta`, `Legal` o personalizado `mm`/`cm`/`pt`,
 *   Vertical/Horizontal) aplicable a la página actual o a todo el cuaderno.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HojaPaginaPapelCalmo(
    hazeState: HazeState,
    estado: EstadoEditorUi,
    onCerrar: () -> Unit,
    onAgregarAntes: () -> Unit,
    onAgregarDespues: () -> Unit,
    onAgregarAlFinal: () -> Unit,
    onDuplicar: () -> Unit,
    onEliminar: () -> Unit,
    onAlternarAutoAgregarFinal: () -> Unit,
    onAplicarConfigPagina: (
        widthPt: Float,
        heightPt: Float,
        fondo: FondoPagina.Solido,
        aplicarATodas: Boolean,
    ) -> Unit,
) {
    val c = LocalPapelCalmo.current
    val paginaObj = estado.documento?.paginas?.getOrNull((estado.paginaActual - 1).coerceAtLeast(0))
    val esPaginaPdf = paginaObj?.fondo is FondoPagina.Pdf
    val fondoInicial = (paginaObj?.fondo as? FondoPagina.Solido) ?: FondoPagina.Solido()

    val widthInicial = paginaObj?.width ?: TamanoHojaPreset.A4.anchoVerticalPt
    val heightInicial = paginaObj?.height ?: TamanoHojaPreset.A4.altoVerticalPt
    val detectado = remember(widthInicial, heightInicial) {
        TamanoHojaPreset.detectarPreset(widthInicial, heightInicial)
    }

    var presetTamano by remember(estado.paginaActual, estado.versionDocumentoCargado) {
        mutableStateOf(detectado?.first)
    }
    var esPersonalizado by remember(estado.paginaActual, estado.versionDocumentoCargado) {
        mutableStateOf(detectado == null)
    }
    var orientacion by remember(estado.paginaActual, estado.versionDocumentoCargado) {
        mutableStateOf(detectado?.second ?: if (widthInicial > heightInicial) OrientacionPagina.HORIZONTAL else OrientacionPagina.VERTICAL)
    }
    var unidad by remember { mutableStateOf(UnidadMedida.MM) }
    var anchoPersonalizadoTxt by remember(estado.paginaActual, estado.versionDocumentoCargado) {
        mutableStateOf(formatearMedida(unidad.desdePuntos(widthInicial)))
    }
    var altoPersonalizadoTxt by remember(estado.paginaActual, estado.versionDocumentoCargado) {
        mutableStateOf(formatearMedida(unidad.desdePuntos(heightInicial)))
    }

    var plantillaActiva by remember(estado.paginaActual, estado.versionDocumentoCargado) {
        mutableStateOf(RenderizadorFondo.detectarPreset(fondoInicial))
    }
    var espaciadoMm by remember(estado.paginaActual, estado.versionDocumentoCargado) {
        val r1 = fondoInicial.parametrosConfig()["r1"]?.toFloatOrNull()
        val mm = if (r1 != null && r1 > 2f) r1 / ConstantesXopp.PT_POR_MM.toFloat() else 5f
        val cercano = listOf(4f, 5f, 7f, 10f).minByOrNull { kotlin.math.abs(it - mm) } ?: 5f
        mutableStateOf(cercano)
    }
    var colorPapelArgb by remember(estado.paginaActual, estado.versionDocumentoCargado) {
        mutableIntStateOf(fondoInicial.colorArgb)
    }
    var aplicarATodas by remember { mutableStateOf(false) }
    var errorTamano by remember { mutableStateOf<String?>(null) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = if (c.esOscuro) 0.45f else 0.22f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onCerrar,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .padding(20.dp)
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .appleGlass(hazeState, RoundedCornerShape(20.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Cabecera
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    TextoCalmo(
                        texto = "Página ${estado.paginaActual} de ${estado.totalPaginas}",
                        estilo = TipografiaPapelCalmo.titulo14(c.ink),
                    )
                    val dimMmW = UnidadMedida.MM.desdePuntos(widthInicial)
                    val dimMmH = UnidadMedida.MM.desdePuntos(heightInicial)
                    TextoCalmo(
                        texto = String.format(Locale.US, "%.0f × %.0f mm · %s", dimMmW, dimMmH, estado.descripcionFondoPagina),
                        estilo = TipografiaPapelCalmo.subtitulo11(c.muted),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(c.rowHover)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onCerrar,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    IconoCalmo(IconosPapelCalmo.Close, tint = c.muted, tamano = 13.dp)
                }
            }

            // 1. Acciones de gestión de páginas
            TextoCalmo("GESTIÓN DE PÁGINAS", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                BotonAccionPagina("Antes", Modifier.weight(1f), onClick = onAgregarAntes)
                BotonAccionPagina("Después", Modifier.weight(1f), onClick = onAgregarDespues)
                BotonAccionPagina("Al final", Modifier.weight(1f), onClick = onAgregarAlFinal)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                BotonAccionPagina("Duplicar", Modifier.weight(1f), onClick = onDuplicar)
                BotonAccionPagina(
                    texto = "Eliminar",
                    modifier = Modifier.weight(1f),
                    habilitado = estado.totalPaginas > 1,
                    destructivo = true,
                    onClick = onEliminar,
                )
            }

            // Switch Auto-añadir página al escribir al final (emptyLastPageAppend)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(c.rowHover)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onAlternarAutoAgregarFinal,
                    )
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    TextoCalmo("Auto-añadir página al final", TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.Medium))
                    TextoCalmo(
                        "Crea una hoja nueva al escribir en la parte inferior de la última página",
                        TipografiaPapelCalmo.badge10(c.muted),
                    )
                }
                Row(
                    modifier = Modifier
                        .size(width = 32.dp, height = 18.dp)
                        .clip(CircleShape)
                        .background(if (estado.autoAgregarPaginaFinal) c.accent else c.border)
                        .padding(2.dp),
                    horizontalArrangement = if (estado.autoAgregarPaginaFinal) Arrangement.End else Arrangement.Start,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(modifier = Modifier.size(14.dp).clip(CircleShape).background(Color.White))
                }
            }

            if (esPaginaPdf) {
                TextoCalmo(
                    texto = "Esta página usa un fondo PDF adjunto (su tamaño y plantilla nativa se preservan).",
                    estilo = TipografiaPapelCalmo.subtitulo11(c.muted),
                )
            } else {
                Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(c.border))

                // 2. Plantilla de papel vectorial
                TextoCalmo("PLANTILLA VECTORIAL", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    RenderizadorFondo.PLANTILLAS_PRESET.forEach { preset ->
                        val sel = plantillaActiva.id == preset.id
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (sel) c.accentSoft else c.rowHover)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = { plantillaActiva = preset },
                                )
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            TextoCalmo(
                                texto = preset.etiqueta,
                                estilo = TipografiaPapelCalmo.subtitulo11(
                                    color = if (sel) c.accent else c.ink,
                                    peso = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                            )
                        }
                    }
                }

                // 2b. Espaciado de cuadrícula / renglón (4 mm, 5 mm, 7 mm, 10 mm -> r1=...)
                val esConEspaciado = plantillaActiva.estilo in setOf(
                    com.conexion.apuntes.documento.EstiloFondoSolido.GRAPH,
                    com.conexion.apuntes.documento.EstiloFondoSolido.RULED,
                    com.conexion.apuntes.documento.EstiloFondoSolido.LINED,
                    com.conexion.apuntes.documento.EstiloFondoSolido.DOTTED,
                    com.conexion.apuntes.documento.EstiloFondoSolido.ISODOTTED,
                    com.conexion.apuntes.documento.EstiloFondoSolido.ISOGRAPH,
                )
                if (esConEspaciado) {
                    TextoCalmo("ESPACIADO", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(4f to "4 mm", 5f to "5 mm", 7f to "7 mm", 10f to "10 mm").forEach { (mm, etiq) ->
                            val sel = kotlin.math.abs(espaciadoMm - mm) < 0.2f
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (sel) c.accentSoft else c.rowHover)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = { espaciadoMm = mm },
                                    )
                                    .padding(vertical = 6.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                TextoCalmo(
                                    texto = etiq,
                                    estilo = TipografiaPapelCalmo.subtitulo11(
                                        color = if (sel) c.accent else c.ink,
                                        peso = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                    ),
                                )
                            }
                        }
                    }
                }

                // 3. Color del papel
                TextoCalmo("COLOR DEL PAPEL", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RenderizadorFondo.PALETA_COLORES_PAPEL.forEach { (nombre, argb) ->
                        val sel = colorPapelArgb == argb
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = { colorPapelArgb = argb },
                                )
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .then(if (sel) Modifier.border(2.dp, c.accent, CircleShape) else Modifier),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(17.dp)
                                        .clip(CircleShape)
                                        .background(Color(argb))
                                        .border(0.75.dp, c.border, CircleShape),
                                )
                            }
                            TextoCalmo(
                                texto = nombre,
                                estilo = TipografiaPapelCalmo.badge10(if (sel) c.accent else c.muted),
                            )
                        }
                    }
                }

                // 4. Tamaño de hoja y orientación
                TextoCalmo("TAMAÑO DE HOJA Y ORIENTACIÓN", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    TamanoHojaPreset.entries.forEach { p ->
                        val sel = !esPersonalizado && presetTamano == p
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (sel) c.accentSoft else c.rowHover)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = {
                                        presetTamano = p
                                        esPersonalizado = false
                                        errorTamano = null
                                        val d = p.dimensiones(orientacion)
                                        anchoPersonalizadoTxt = formatearMedida(unidad.desdePuntos(d.anchoPt))
                                        altoPersonalizadoTxt = formatearMedida(unidad.desdePuntos(d.altoPt))
                                    },
                                )
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            TextoCalmo(
                                texto = p.etiquetaCorta,
                                estilo = TipografiaPapelCalmo.subtitulo11(
                                    color = if (sel) c.accent else c.ink,
                                    peso = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (esPersonalizado) c.accentSoft else c.rowHover)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { esPersonalizado = true },
                            )
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        TextoCalmo(
                            texto = "Personalizado",
                            estilo = TipografiaPapelCalmo.subtitulo11(
                                color = if (esPersonalizado) c.accent else c.ink,
                                peso = if (esPersonalizado) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                        )
                    }
                }

                // Orientación Vertical / Horizontal
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OrientacionPagina.entries.forEach { ori ->
                        val sel = orientacion == ori
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (sel) c.accentSoft else c.rowHover)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = {
                                        if (orientacion != ori) {
                                            orientacion = ori
                                            val tmp = anchoPersonalizadoTxt
                                            anchoPersonalizadoTxt = altoPersonalizadoTxt
                                            altoPersonalizadoTxt = tmp
                                        }
                                    },
                                )
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            TextoCalmo(
                                texto = ori.etiqueta,
                                estilo = TipografiaPapelCalmo.subtitulo11(
                                    color = if (sel) c.accent else c.ink,
                                    peso = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                            )
                        }
                    }
                }

                if (esPersonalizado) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CampoNumericoPagina(
                            etiqueta = "Ancho",
                            valor = anchoPersonalizadoTxt,
                            onChange = { anchoPersonalizadoTxt = it; errorTamano = null },
                            modifier = Modifier.weight(1f),
                        )
                        CampoNumericoPagina(
                            etiqueta = "Alto",
                            valor = altoPersonalizadoTxt,
                            onChange = { altoPersonalizadoTxt = it; errorTamano = null },
                            modifier = Modifier.weight(1f),
                        )
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(c.rowHover)
                                .padding(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            UnidadMedida.entries.forEach { u ->
                                val sel = unidad == u
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(if (sel) c.card else Color.Transparent)
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            onClick = {
                                                val wPrev = anchoPersonalizadoTxt.replace(',', '.').toFloatOrNull()
                                                val hPrev = altoPersonalizadoTxt.replace(',', '.').toFloatOrNull()
                                                if (wPrev != null && hPrev != null && wPrev > 0f && hPrev > 0f) {
                                                    val wPt = unidad.aPuntos(wPrev)
                                                    val hPt = unidad.aPuntos(hPrev)
                                                    anchoPersonalizadoTxt = formatearMedida(u.desdePuntos(wPt))
                                                    altoPersonalizadoTxt = formatearMedida(u.desdePuntos(hPt))
                                                }
                                                unidad = u
                                            },
                                        )
                                        .padding(horizontal = 7.dp, vertical = 5.dp),
                                ) {
                                    TextoCalmo(
                                        texto = u.etiqueta,
                                        estilo = TipografiaPapelCalmo.badge10(
                                            color = if (sel) c.ink else c.muted,
                                            peso = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                    errorTamano?.let { msg ->
                        TextoCalmo(msg, TipografiaPapelCalmo.badge10(c.naranjaCola))
                    }
                }

                // Aplicar a todas las páginas + Botón Aplicar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { aplicarATodas = !aplicarATodas },
                            )
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(16.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(if (aplicarATodas) c.accent else Color.Transparent)
                                .border(1.2.dp, if (aplicarATodas) c.accent else c.border, RoundedCornerShape(5.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (aplicarATodas) {
                                IconoCalmo(IconosPapelCalmo.Check, tint = Color.White, tamano = 10.dp)
                            }
                        }
                        TextoCalmo("Aplicar a todas", TipografiaPapelCalmo.cuerpo12(c.ink))
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(c.accent)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {
                                    val dim: DimensionesPagina = if (!esPersonalizado && presetTamano != null) {
                                        presetTamano!!.dimensiones(orientacion)
                                    } else {
                                        val wVal = anchoPersonalizadoTxt.replace(',', '.').toFloatOrNull()
                                        val hVal = altoPersonalizadoTxt.replace(',', '.').toFloatOrNull()
                                        if (wVal == null || hVal == null || wVal <= 0f || hVal <= 0f) {
                                            errorTamano = "Ingresa medidas numéricas válidas"
                                            return@clickable
                                        }
                                        val wPt = unidad.aPuntos(wVal)
                                        val hPt = unidad.aPuntos(hVal)
                                        if (
                                            wPt !in ConstantesXopp.DIMENSION_MINIMA_PT..ConstantesXopp.DIMENSION_MAXIMA_PT ||
                                            hPt !in ConstantesXopp.DIMENSION_MINIMA_PT..ConstantesXopp.DIMENSION_MAXIMA_PT
                                        ) {
                                            errorTamano = "Medidas fuera de rango (13 mm – 500 cm)"
                                            return@clickable
                                        }
                                        DimensionesPagina(wPt, hPt)
                                    }
                                    val cfgFinal = construirConfigConEspaciado(plantillaActiva.config, espaciadoMm)
                                    val fondoNuevo = FondoPagina.Solido(
                                        colorArgb = colorPapelArgb,
                                        estilo = plantillaActiva.estilo,
                                        config = cfgFinal,
                                    )
                                    onAplicarConfigPagina(dim.anchoPt, dim.altoPt, fondoNuevo, aplicarATodas)
                                    onCerrar()
                                },
                            )
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        TextoCalmo(
                            texto = "Aplicar",
                            estilo = TipografiaPapelCalmo.cuerpo12(Color.White, FontWeight.SemiBold),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BotonAccionPagina(
    texto: String,
    modifier: Modifier = Modifier,
    habilitado: Boolean = true,
    destructivo: Boolean = false,
    onClick: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    val colorTexto = when {
        !habilitado -> c.muted.copy(alpha = 0.4f)
        destructivo -> Color(0xFFD64545)
        else -> c.ink
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(c.rowHover)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = habilitado,
                onClick = onClick,
            )
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        TextoCalmo(
            texto = texto,
            estilo = TipografiaPapelCalmo.cuerpo12(colorTexto, FontWeight.Medium).copy(textAlign = TextAlign.Center),
        )
    }
}

@Composable
private fun CampoNumericoPagina(
    etiqueta: String,
    valor: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = LocalPapelCalmo.current
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        TextoCalmo(etiqueta, TipografiaPapelCalmo.badge10(c.muted))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(c.card)
                .border(1.dp, c.border, RoundedCornerShape(10.dp))
                .padding(horizontal = 8.dp, vertical = 6.dp),
        ) {
            BasicTextField(
                value = valor,
                onValueChange = onChange,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                textStyle = TipografiaPapelCalmo.cuerpo12(c.ink).copy(fontSize = 12.sp),
                cursorBrush = SolidColor(c.accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private fun formatearMedida(v: Float): String =
    if (kotlin.math.abs(v - kotlin.math.round(v)) < 0.05f) {
        kotlin.math.round(v).toInt().toString()
    } else {
        String.format(Locale.US, "%.1f", v)
    }

/** Preserva parámetros existentes (`m1`, `rm`, `bli`, `blw`) y añade/reemplaza `r1=<pt>`. */
internal fun construirConfigConEspaciado(configBase: String?, espaciadoMm: Float): String? {
    val r1Pt = espaciadoMm * ConstantesXopp.PT_POR_MM.toFloat()
    val partes = configBase?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?.split(',')
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() && !it.startsWith("r1=") }
        ?.toMutableList()
        ?: mutableListOf()
    val r1Str = String.format(Locale.US, "r1=%.2f", r1Pt)
    if (kotlin.math.abs(espaciadoMm - 5f) < 0.1f && partes.isEmpty()) {
        return null
    }
    partes.add(0, r1Str)
    return partes.joinToString(",")
}
