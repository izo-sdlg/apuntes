package com.conexion.apuntes.ui.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.ExportadorPdf
import com.conexion.apuntes.documento.FondoPagina
import com.conexion.apuntes.documento.Pagina
import com.conexion.apuntes.documento.RectanguloPt
import com.conexion.apuntes.motor.MotorTrazo
import com.conexion.apuntes.motor.RenderizadorFondo
import com.conexion.apuntes.ui.tema.IconoCalmo
import com.conexion.apuntes.ui.tema.IconosPapelCalmo
import com.conexion.apuntes.ui.tema.LocalPapelCalmo
import com.conexion.apuntes.ui.tema.TextoCalmo
import com.conexion.apuntes.ui.tema.TipografiaPapelCalmo
import com.conexion.apuntes.ui.tema.appleGlass
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min

/** Entrada del índice / marcadores (TOC) de un PDF adjunto. */
data class EntradaIndicePdf(
    val titulo: String,
    val paginaPdfUnoBased: Int,
    val nivel: Int,
)

/**
 * Modal / Panel de Páginas «Papel Calmo» (`F4.5`, paridad 1:1 con Windows):
 * - Disposición de páginas: `1 col.` · `Doble` · `Rejilla` · `Horiz.`
 * - Navegación rápida: `Ant. anotada` · `Sig. anotada`
 * - Pestaña `Miniaturas`: cuadrícula renderizada en `Dispatchers.IO`, reordenamiento `←`/`→`
 *   y drag-and-drop tras pulsación larga, más Duplicar / Eliminar / Editar plantilla.
 * - Pestaña `Índice PDF`: marcadores reales (`PDDocumentOutline`) vía `pdfbox-android`.
 */
@Composable
fun PanelPaginas(
    hazeState: HazeState,
    estado: EstadoEditorUi,
    archivoPdf: File?,
    onCerrar: () -> Unit,
    onCambiarDisposicion: (ModoDisposicionPaginas) -> Unit,
    onIrAPagina: (Int) -> Unit,
    onIrAPaginaAnotada: (Int) -> Unit,
    onReordenarPagina: (origen: Int, destino: Int) -> Unit,
    onDuplicarActual: () -> Unit,
    onEliminarActual: () -> Unit,
    onAbrirConfigPagina: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    val context = LocalContext.current
    var pestanaActiva by remember { mutableIntStateOf(0) } // 0 = Miniaturas, 1 = Índice PDF
    val paginas = estado.documento?.paginas.orEmpty()

    var entradasIndice by remember(archivoPdf?.absolutePath) { mutableStateOf<List<EntradaIndicePdf>>(emptyList()) }
    var cargandoIndice by remember(archivoPdf?.absolutePath) { mutableStateOf(false) }

    LaunchedEffect(archivoPdf?.absolutePath, pestanaActiva) {
        if (pestanaActiva == 1 && archivoPdf != null && archivoPdf.isFile) {
            cargandoIndice = true
            entradasIndice = withContext(Dispatchers.IO) {
                ExportadorPdf.asegurarPdfBoxInicializado(context)
                leerIndicePdf(archivoPdf)
            }
            cargandoIndice = false
        }
    }

    var dragOrigenIdx by remember { mutableIntStateOf(-1) }
    var dragOffsetX by remember { mutableFloatStateOf(0f) }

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
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .height(520.dp)
                .appleGlass(hazeState, RoundedCornerShape(20.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Cabecera
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    TextoCalmo("Páginas y vista", TipografiaPapelCalmo.titulo14(c.ink))
                    TextoCalmo(
                        "${estado.paginaActual} de ${estado.totalPaginas} páginas",
                        TipografiaPapelCalmo.subtitulo11(c.muted),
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

            // Disposición: 1 col. / Doble / Rejilla / Horiz.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.rowHover)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ModoDisposicionPaginas.entries.forEach { modo ->
                    val activo = estado.modoDisposicionPaginas == modo
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (activo) c.card else Color.Transparent)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { onCambiarDisposicion(modo) },
                            )
                            .padding(vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        TextoCalmo(
                            texto = modo.etiqueta,
                            estilo = TipografiaPapelCalmo.subtitulo11(
                                color = if (activo) c.accent else c.muted,
                                peso = if (activo) FontWeight.SemiBold else FontWeight.Normal,
                            ).copy(textAlign = TextAlign.Center),
                        )
                    }
                }
            }

            // Acciones rápidas: Ant./Sig. anotada + Plantilla/Duplicar/Eliminar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ChipAccionPag("← Anotada", Modifier.weight(1f)) {
                    onIrAPaginaAnotada(-1)
                    onCerrar()
                }
                ChipAccionPag("Anotada →", Modifier.weight(1f)) {
                    onIrAPaginaAnotada(1)
                    onCerrar()
                }
                ChipAccionPag("Plantilla", Modifier.weight(1f)) {
                    onCerrar()
                    onAbrirConfigPagina()
                }
                ChipAccionPag("Duplicar", Modifier.weight(1f)) { onDuplicarActual() }
                ChipAccionPag(
                    texto = "Eliminar",
                    modifier = Modifier.weight(1f),
                    colorTexto = if (estado.totalPaginas > 1) Color(0xFFD64545) else c.muted.copy(alpha = 0.4f),
                    habilitado = estado.totalPaginas > 1,
                ) { onEliminarActual() }
            }

            // Pestañas Miniaturas / Índice PDF
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val tabs = if (archivoPdf != null) listOf("Miniaturas", "Índice PDF") else listOf("Miniaturas")
                tabs.forEachIndexed { idx, label ->
                    val sel = pestanaActiva == idx
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (sel) c.accentSoft else c.rowHover)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { pestanaActiva = idx },
                            )
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        TextoCalmo(
                            label,
                            TipografiaPapelCalmo.subtitulo11(
                                color = if (sel) c.accent else c.muted,
                                peso = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                        )
                    }
                }
            }

            // Contenido principal
            if (pestanaActiva == 0 || archivoPdf == null) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 112.dp),
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    itemsIndexed(paginas, key = { idx, p -> "${idx}_${p.width}_${p.height}_${p.capas.sumOf { it.elementos.size }}" }) { idx, pag ->
                        val esActual = (idx + 1) == estado.paginaActual
                        val siendoArrastrada = dragOrigenIdx == idx
                        val bmp by produceState<Bitmap?>(initialValue = null, key1 = idx, key2 = pag.capas.sumOf { it.elementos.size }, key3 = c.esOscuro) {
                            value = withContext(Dispatchers.IO) {
                                renderizarMiniaturaPagina(pag, c.esOscuro)
                            }
                        }
                        val ratio = (pag.width / pag.height.coerceAtLeast(1f)).coerceIn(0.55f, 1.8f)

                        Column(
                            modifier = Modifier
                                .zIndex(if (siendoArrastrada) 10f else 0f)
                                .graphicsLayer {
                                    if (siendoArrastrada) {
                                        translationX = dragOffsetX
                                        scaleX = 1.05f
                                        scaleY = 1.05f
                                    }
                                }
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (esActual) c.accentSoft else c.rowHover)
                                .border(
                                    width = if (esActual) 1.5.dp else 0.75.dp,
                                    color = if (esActual) c.accent else c.border,
                                    shape = RoundedCornerShape(12.dp),
                                )
                                .pointerInput(paginas.size, idx) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = {
                                            dragOrigenIdx = idx
                                            dragOffsetX = 0f
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            dragOffsetX += dragAmount.x
                                        },
                                        onDragEnd = {
                                            val step = (dragOffsetX / 110f).toInt()
                                            if (step != 0) {
                                                onReordenarPagina(idx, (idx + step).coerceIn(0, paginas.lastIndex))
                                            }
                                            dragOrigenIdx = -1
                                            dragOffsetX = 0f
                                        },
                                        onDragCancel = {
                                            dragOrigenIdx = -1
                                            dragOffsetX = 0f
                                        },
                                    )
                                }
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = {
                                        onIrAPagina(idx)
                                        onCerrar()
                                    },
                                )
                                .padding(6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(ratio)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (c.esOscuro) Color(0xFF191B20) else Color(0xFFFAF8F4))
                                    .border(0.5.dp, c.border, RoundedCornerShape(8.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                val b = bmp
                                if (b != null) {
                                    Image(
                                        bitmap = b.asImageBitmap(),
                                        contentDescription = "Página ${idx + 1}",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    TextoCalmo("${idx + 1}", TipografiaPapelCalmo.subtitulo11(c.muted))
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TextoCalmo(
                                    texto = "←",
                                    estilo = TipografiaPapelCalmo.subtitulo11(
                                        if (idx > 0) c.muted else c.muted.copy(alpha = 0.25f),
                                        FontWeight.Bold,
                                    ),
                                    modifier = Modifier
                                        .clickable(enabled = idx > 0) { onReordenarPagina(idx, idx - 1) }
                                        .padding(horizontal = 4.dp),
                                )
                                TextoCalmo(
                                    texto = "${idx + 1}",
                                    estilo = TipografiaPapelCalmo.badge10(
                                        color = if (esActual) c.accent else c.ink,
                                        peso = if (esActual) FontWeight.Bold else FontWeight.Medium,
                                    ),
                                )
                                TextoCalmo(
                                    texto = "→",
                                    estilo = TipografiaPapelCalmo.subtitulo11(
                                        if (idx < paginas.lastIndex) c.muted else c.muted.copy(alpha = 0.25f),
                                        FontWeight.Bold,
                                    ),
                                    modifier = Modifier
                                        .clickable(enabled = idx < paginas.lastIndex) { onReordenarPagina(idx, idx + 1) }
                                        .padding(horizontal = 4.dp),
                                )
                            }
                        }
                    }
                }
            } else {
                // Índice PDF real (PDDocumentOutline)
                if (cargandoIndice) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        TextoCalmo("Leyendo índice del PDF…", TipografiaPapelCalmo.cuerpo12(c.muted))
                    }
                } else if (entradasIndice.isEmpty()) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        TextoCalmo("Este PDF no contiene marcadores / índice.", TipografiaPapelCalmo.cuerpo12(c.muted))
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(entradasIndice) { entry ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(c.rowHover)
                                    .clickable {
                                        val idxDestino = paginas.indexOfFirst {
                                            val f = it.fondo as? FondoPagina.Pdf
                                            f != null && f.pageNo == entry.paginaPdfUnoBased
                                        }.takeIf { it >= 0 } ?: (entry.paginaPdfUnoBased - 1).coerceIn(0, paginas.lastIndex)
                                        onIrAPagina(idxDestino)
                                        onCerrar()
                                    }
                                    .padding(start = (10 + entry.nivel * 12).dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TextoCalmo(
                                    texto = entry.titulo,
                                    estilo = TipografiaPapelCalmo.cuerpo12(c.ink).copy(fontSize = 12.sp),
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                )
                                TextoCalmo(
                                    texto = "p.${entry.paginaPdfUnoBased}",
                                    estilo = TipografiaPapelCalmo.badge10(c.accent, FontWeight.SemiBold),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChipAccionPag(
    texto: String,
    modifier: Modifier = Modifier,
    colorTexto: Color? = null,
    habilitado: Boolean = true,
    onClick: () -> Unit,
) {
    val c = LocalPapelCalmo.current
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
            .padding(horizontal = 4.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        TextoCalmo(
            texto = texto,
            estilo = TipografiaPapelCalmo.badge10(colorTexto ?: c.ink, FontWeight.Medium)
                .copy(textAlign = TextAlign.Center),
            maxLines = 1,
        )
    }
}

private fun leerIndicePdf(archivoPdf: File): List<EntradaIndicePdf> {
    val res = ArrayList<EntradaIndicePdf>()
    try {
        PDDocument.load(archivoPdf).use { doc ->
            val outline = doc.documentCatalog?.documentOutline ?: return emptyList()
            fun recorrer(item: PDOutlineItem?, nivel: Int) {
                var actual = item
                while (actual != null && res.size < 300) {
                    val dest = try {
                        actual.findDestinationPage(doc)
                    } catch (_: Throwable) {
                        null
                    }
                    val pagIdx = if (dest != null) doc.pages.indexOf(dest) else -1
                    val destAlt = actual.destination
                    val pagAlt = if (pagIdx < 0 && destAlt is PDPageDestination) {
                        destAlt.retrievePageNumber()
                    } else {
                        -1
                    }
                    val finalIdx = if (pagIdx >= 0) pagIdx else pagAlt
                    if (finalIdx >= 0) {
                        res.add(
                            EntradaIndicePdf(
                                titulo = actual.title?.trim().orEmpty().ifEmpty { "Sección" },
                                paginaPdfUnoBased = finalIdx + 1,
                                nivel = nivel.coerceAtMost(4),
                            ),
                        )
                    }
                    recorrer(actual.firstChild, nivel + 1)
                    actual = actual.nextSibling
                }
            }
            recorrer(outline.firstChild, 0)
        }
    } catch (_: Throwable) {
        return emptyList()
    }
    return res
}

private fun renderizarMiniaturaPagina(pagina: Pagina, modoNoche: Boolean): Bitmap {
    val maxLado = 220f
    val escala = min(maxLado / max(1f, pagina.width), maxLado / max(1f, pagina.height))
    val wPx = max(24, (pagina.width * escala).toInt())
    val hPx = max(24, (pagina.height * escala).toInt())
    val bmp = Bitmap.createBitmap(wPx, hPx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val recolorear = RenderizadorFondo.debeRecolorearTintaOscura(pagina.fondo, modoNoche)
    when (val f = pagina.fondo) {
        is FondoPagina.Solido -> {
            canvas.scale(escala, escala)
            RenderizadorFondo.dibujarFondoSolido(
                canvas = canvas,
                pagina = pagina,
                fondo = f,
                regionPt = RectanguloPt(0f, 0f, pagina.width, pagina.height),
                pxPorPt = escala,
                modoNoche = modoNoche,
                pintarRellenoPapel = true,
            )
        }
        is FondoPagina.Pdf -> {
            canvas.drawColor(if (modoNoche) RenderizadorFondo.COLOR_PAPEL_NOCHE_ARGB else AndroidColor.WHITE)
            canvas.scale(escala, escala)
            val pPdf = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (modoNoche) 0xFF8C919E.toInt() else 0xFF6B707B.toInt()
                textSize = 44f
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("PDF p.${f.pageNo}", pagina.width * 0.5f, pagina.height * 0.52f, pPdf)
        }
        is FondoPagina.Imagen -> {
            canvas.drawColor(if (modoNoche) RenderizadorFondo.COLOR_PAPEL_NOCHE_ARGB else RenderizadorFondo.COLOR_PAPEL_CALIDO_ARGB)
            canvas.scale(escala, escala)
        }
    }
    val paintStroke = Paint(Paint.ANTI_ALIAS_FLAG)
    val paintFill = Paint(Paint.ANTI_ALIAS_FLAG)
    val pathTemp = Path()
    for (capa in pagina.capas) {
        if (!capa.visible) continue
        for (el in capa.elementos) {
            when (el) {
                is ElementoPagina.Trazo -> MotorTrazo.dibujarTrazo(
                    canvas = canvas,
                    trazo = el,
                    pxPorPt = escala,
                    modoNoche = modoNoche,
                    recolorearTintaOscura = recolorear,
                    paintStroke = paintStroke,
                    paintFill = paintFill,
                    pathTemporal = pathTemp,
                )
                is ElementoPagina.Texto -> {
                    paintFill.reset()
                    paintFill.isAntiAlias = true
                    paintFill.color = if (recolorear) 0xFFEAE8E3.toInt() else el.colorArgb
                    paintFill.textSize = el.size.coerceAtLeast(6f)
                    canvas.drawText(el.contenido.lineSequence().firstOrNull().orEmpty(), el.x, el.y + el.size, paintFill)
                }
                else -> Unit
            }
        }
    }
    return bmp
}
