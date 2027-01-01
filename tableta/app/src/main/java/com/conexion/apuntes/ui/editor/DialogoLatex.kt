package com.conexion.apuntes.ui.editor

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.conexion.apuntes.documento.RenderizadorLatex
import com.conexion.apuntes.ui.tema.IconoCalmo
import com.conexion.apuntes.ui.tema.IconosPapelCalmo
import com.conexion.apuntes.ui.tema.LocalPapelCalmo
import com.conexion.apuntes.ui.tema.TextoCalmo
import com.conexion.apuntes.ui.tema.TipografiaPapelCalmo
import com.conexion.apuntes.ui.tema.appleGlass
import dev.chrisbanes.haze.HazeState

private data class ChipLatexRapido(
    val etiqueta: String,
    val snippet: String,
    val offsetCursor: Int = snippet.length,
)

private val CHIPS_LATEX: List<ChipLatexRapido> = listOf(
    ChipLatexRapido("a/b", "\\frac{}{}", 6),
    ChipLatexRapido("√x", "\\sqrt{}", 6),
    ChipLatexRapido("x²", "^{}", 2),
    ChipLatexRapido("xᵢ", "_{}", 2),
    ChipLatexRapido("∫", "\\int_{}^{}", 6),
    ChipLatexRapido("∑", "\\sum_{}^{}", 6),
    ChipLatexRapido("lim", "\\lim_{}", 6),
    ChipLatexRapido("Mat 2×2", "\\begin{pmatrix} a & b \\\\ c & d \\end{pmatrix}"),
    ChipLatexRapido("Casos", "\\begin{cases} x & x \\geq 0 \\\\ -x & x < 0 \\end{cases}"),
    ChipLatexRapido("x⃗", "\\vec{}", 5),
    ChipLatexRapido("α", "\\alpha "),
    ChipLatexRapido("β", "\\beta "),
    ChipLatexRapido("θ", "\\theta "),
    ChipLatexRapido("π", "\\pi "),
    ChipLatexRapido("∞", "\\infty "),
    ChipLatexRapido("∂", "\\partial "),
    ChipLatexRapido("∇", "\\nabla "),
    ChipLatexRapido("≤", "\\leq "),
    ChipLatexRapido("≥", "\\geq "),
    ChipLatexRapido("≠", "\\neq "),
    ChipLatexRapido("→", "\\to "),
    ChipLatexRapido("⇒", "\\Rightarrow "),
    ChipLatexRapido("ℝ", "\\mathbb{R}"),
)

/**
 * Editor modal offline de fórmulas LaTeX `<teximage>` («Papel Calmo», `F5.1`):
 * - Vista previa viva renderizada a alta densidad con `RenderizadorLatex`.
 * - Barra horizontal de plantillas y símbolos rápidos (posiciona el cursor dentro de `{}`).
 * - Compatible 100% bidireccionalmente con Xournal++ 1.3.8.
 */
@Composable
fun DialogoLatex(
    hazeState: HazeState,
    edicion: EstadoEdicionLatex,
    onCambiar: ((EstadoEdicionLatex) -> EstadoEdicionLatex) -> Unit,
    onConfirmar: () -> Unit,
    onCancelar: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    val focusRequester = remember { FocusRequester() }
    var tfv by remember(edicion.elementoOriginalId, edicion.xPt, edicion.yPt) {
        mutableStateOf(
            TextFieldValue(
                text = edicion.latex,
                selection = TextRange(edicion.latex.length),
            ),
        )
    }

    LaunchedEffect(edicion.elementoOriginalId, edicion.xPt, edicion.yPt) {
        try {
            focusRequester.requestFocus()
        } catch (_: Throwable) {
        }
    }

    val preview = remember(edicion.latex, edicion.tamanoBasePt, c.esOscuro) {
        if (edicion.latex.isBlank()) null
        else {
            try {
                RenderizadorLatex.renderizar(
                    latex = edicion.latex,
                    tamanoPt = edicion.tamanoBasePt,
                    colorTintaArgb = c.ink.toArgb(),
                    escalaDpi = 3.0f,
                )
            } catch (_: Throwable) {
                null
            }
        }
    }

    fun insertarSnippet(chip: ChipLatexRapido) {
        val inicio = tfv.selection.min.coerceIn(0, tfv.text.length)
        val fin = tfv.selection.max.coerceIn(inicio, tfv.text.length)
        val nuevoTexto = tfv.text.substring(0, inicio) + chip.snippet + tfv.text.substring(fin)
        val nuevoCursor = (inicio + chip.offsetCursor).coerceIn(0, nuevoTexto.length)
        tfv = TextFieldValue(nuevoTexto, TextRange(nuevoCursor))
        onCambiar { it.copy(latex = nuevoTexto) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = if (c.esOscuro) 0.45f else 0.22f))
            .imePadding()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onCancelar,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .padding(20.dp)
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .appleGlass(hazeState, RoundedCornerShape(20.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Cabecera
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextoCalmo(
                    texto = if (edicion.elementoOriginalId != null) "Editar fórmula LaTeX (Σ)" else "Fórmula LaTeX (Σ)",
                    estilo = TipografiaPapelCalmo.titulo14(c.ink),
                )
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(c.rowHover)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onCancelar,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    IconoCalmo(IconosPapelCalmo.Close, tint = c.muted, tamano = 13.dp)
                }
            }

            // Vista previa viva
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 76.dp, max = 148.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (c.esOscuro) Color(0xFF191B20) else Color(0xFFFAF8F4))
                    .border(1.dp, c.border, RoundedCornerShape(14.dp))
                    .padding(12.dp),
                contentAlignment = Alignment.Center,
            ) {
                val prev = preview
                if (prev != null) {
                    Image(
                        bitmap = prev.bitmap.asImageBitmap(),
                        contentDescription = "Vista previa LaTeX",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.heightIn(max = 120.dp),
                    )
                } else {
                    TextoCalmo(
                        texto = "Ejemplo: \\int_0^1 x^2\\,dx = \\frac{1}{3}",
                        estilo = TipografiaPapelCalmo.subtitulo11(c.muted),
                    )
                }
            }

            // Chips de inserción rápida
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CHIPS_LATEX.forEach { chip ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(c.rowHover)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { insertarSnippet(chip) },
                            )
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        TextoCalmo(chip.etiqueta, TipografiaPapelCalmo.subtitulo11(c.ink, FontWeight.Medium))
                    }
                }
            }

            // Tamaños
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextoCalmo("Tamaño:", TipografiaPapelCalmo.badge10(c.muted))
                listOf(12f, 16f, 20f, 26f).forEach { sz ->
                    val sel = kotlin.math.abs(edicion.tamanoBasePt - sz) < 0.5f
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (sel) c.accentSoft else c.rowHover)
                            .clickable { onCambiar { it.copy(tamanoBasePt = sz) } }
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                    ) {
                        TextoCalmo("${sz.toInt()}pt", TipografiaPapelCalmo.badge10(if (sel) c.accent else c.muted))
                    }
                }
            }

            // Campo de texto LaTeX monoespaciado
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(84.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.card)
                    .border(1.dp, c.border, RoundedCornerShape(12.dp))
                    .padding(10.dp),
            ) {
                BasicTextField(
                    value = tfv,
                    onValueChange = { nuevo ->
                        tfv = nuevo
                        onCambiar { it.copy(latex = nuevo.text) }
                    },
                    textStyle = TipografiaPapelCalmo.cuerpo12(c.ink).copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                    ),
                    cursorBrush = SolidColor(c.accent),
                    modifier = Modifier
                        .fillMaxSize()
                        .focusRequester(focusRequester),
                )
            }

            // Botones Cancelar / Insertar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextoCalmo(
                    texto = "Cancelar",
                    estilo = TipografiaPapelCalmo.cuerpo12(c.muted),
                    modifier = Modifier
                        .clickable(onClick = onCancelar)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
                val habilitado = edicion.latex.trim().isNotEmpty()
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (habilitado) c.accent else c.border)
                        .clickable(enabled = habilitado, onClick = onConfirmar)
                        .padding(horizontal = 16.dp, vertical = 7.dp),
                ) {
                    TextoCalmo(
                        texto = if (edicion.elementoOriginalId != null) "Actualizar Σ" else "Insertar Σ",
                        estilo = TipografiaPapelCalmo.cuerpo12(Color.White, FontWeight.SemiBold),
                    )
                }
            }
        }
    }
}
