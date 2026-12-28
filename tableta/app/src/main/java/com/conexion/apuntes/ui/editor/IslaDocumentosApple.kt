package com.conexion.apuntes.ui.editor

import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.conexion.apuntes.ui.tema.AppleSpringEasing
import com.conexion.apuntes.ui.tema.AtenuadoMiniaturaNoche
import com.conexion.apuntes.ui.tema.IconoCalmo
import com.conexion.apuntes.ui.tema.IconosPapelCalmo
import com.conexion.apuntes.ui.tema.LocalPapelCalmo
import com.conexion.apuntes.ui.tema.TextoCalmo
import com.conexion.apuntes.ui.tema.TipografiaPapelCalmo
import com.conexion.apuntes.ui.tema.appleGlass
import com.conexion.apuntes.ui.tema.applePressScale
import com.conexion.apuntes.ui.tema.menuIn
import com.conexion.apuntes.ui.tema.menuOut
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Isla Superior Izquierda estilo Apple calibrada para Honor Pad 9 (`diseno/ESPECIFICACION_DISENO.md` §2.2):
 * - Cápsula monocroma `46 dp` (`<` | `● Título ⌄` | `⇄` si hay `> 1` documento abierto).
 * - Menú desplegable translúcido `330 dp` (`radius = 20 dp`) con miniaturas reales `44 × 34 dp`
 *   (atenuadas en Noche Mate), botón de renombrado inline `✎` en el activo, `✓`, `×` y `+ Abrir otro`.
 */
@Composable
fun IslaDocumentosApple(
    hazeState: HazeState,
    estado: EstadoEditorUi,
    onVolverBiblioteca: () -> Unit,
    onAlternarMenu: () -> Unit,
    onAlternarSiguienteDoc: () -> Unit,
    onSeleccionarDoc: (String) -> Unit,
    onCerrarPestana: (String) -> Unit,
    onRenombrarDocActual: (String) -> Unit,
    onMostrarAbrirOtro: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = LocalPapelCalmo.current
    val menuAbierto = estado.popoverAbierto == PopoverEditor.TABS
    val docActivo = estado.pestanaActiva
    val hayMultiples = estado.pestanasAbiertas.size > 1
    var editandoTitulo by remember(menuAbierto, estado.docActivoId) { mutableStateOf(false) }
    var borradorTitulo by remember(menuAbierto, docActivo?.titulo) {
        mutableStateOf(docActivo?.titulo.orEmpty())
    }

    val rotacionChevron by animateFloatAsState(
        targetValue = if (menuAbierto) 180f else 0f,
        animationSpec = tween(durationMillis = 160, easing = AppleSpringEasing),
        label = "chevronIsla",
    )

    Box(modifier = modifier.statusBarsPadding()) {
        // Cápsula superior izquierda 46dp (monocroma en reposo)
        Row(
            modifier = Modifier
                .padding(top = 16.dp, start = 16.dp)
                .height(46.dp)
                .appleGlass(hazeState, CircleShape)
                .padding(horizontal = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            val interBack = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .applePressScale(interBack)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = interBack,
                        indication = null,
                        onClick = onVolverBiblioteca,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                IconoCalmo(IconosPapelCalmo.Back, tint = c.ink, tamano = 18.dp)
            }

            Box(
                modifier = Modifier
                    .padding(horizontal = 2.dp)
                    .width(1.dp)
                    .height(18.dp)
                    .background(c.border),
            )

            val interTrigger = remember { MutableInteractionSource() }
            Row(
                modifier = Modifier
                    .height(36.dp)
                    .applePressScale(interTrigger)
                    .clip(CircleShape)
                    .background(if (menuAbierto) c.rowHover else Color.Transparent)
                    .clickable(
                        interactionSource = interTrigger,
                        indication = null,
                        onClick = onAlternarMenu,
                    )
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(docActivo?.color ?: c.accent),
                )
                TextoCalmo(
                    texto = docActivo?.titulo ?: "Sin título",
                    estilo = TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.Medium),
                    modifier = Modifier.widthIn(max = 220.dp),
                    maxLines = 1,
                )
                IconoCalmo(
                    icono = IconosPapelCalmo.ChevDown,
                    tint = c.muted,
                    tamano = 15.dp,
                    modifier = Modifier.graphicsLayer { rotationZ = rotacionChevron },
                )
            }

            if (hayMultiples) {
                Box(
                    modifier = Modifier
                        .padding(horizontal = 2.dp)
                        .width(1.dp)
                        .height(18.dp)
                        .background(c.border),
                )

                val interSwap = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .applePressScale(interSwap)
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = interSwap,
                            indication = null,
                            onClick = onAlternarSiguienteDoc,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    IconoCalmo(IconosPapelCalmo.Swap, tint = c.muted, tamano = 16.dp)
                }
            }
        }

        // Menú desplegable translúcido 330dp (top = 68dp, start = 16dp, radius = 20dp)
        AnimatedVisibility(
            visible = menuAbierto,
            enter = menuIn(durationMillis = 170, transformOrigin = TransformOrigin(0f, 0f)),
            exit = menuOut(durationMillis = 130, transformOrigin = TransformOrigin(0f, 0f)),
            modifier = Modifier.padding(top = 68.dp, start = 16.dp),
        ) {
            val formaMenu = RoundedCornerShape(20.dp)
            Column(
                modifier = Modifier
                    .width(330.dp)
                    .appleGlass(hazeState, formaMenu)
                    .padding(8.dp),
            ) {
                // Cabecera ABIERTOS + conteo
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 5.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextoCalmo("ABIERTOS", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
                    TextoCalmo(
                        estado.pestanasAbiertas.size.toString(),
                        TipografiaPapelCalmo.etiquetaSeccion10(c.muted),
                    )
                }

                // Filas de documentos abiertos
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    estado.pestanasAbiertas.forEach { tab ->
                        val activo = tab.docId == estado.docActivoId
                        FilaDocumentoMenuApple(
                            tab = tab,
                            activo = activo,
                            mostrarRenombrar = activo,
                            mostrarCerrar = estado.pestanasAbiertas.size > 1,
                            subtitulo = "${tab.materiaCorta} · ${tab.paginaActual}/${tab.paginas}",
                            onClick = { onSeleccionarDoc(tab.docId) },
                            onRenombrarClick = {
                                borradorTitulo = tab.titulo
                                editandoTitulo = !editandoTitulo
                            },
                            onCerrar = { onCerrarPestana(tab.docId) },
                        )
                        if (activo && editandoTitulo) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(c.paperAlt)
                                        .border(1.dp, c.accent.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                ) {
                                    BasicTextField(
                                        value = borradorTitulo,
                                        onValueChange = { borradorTitulo = it },
                                        singleLine = true,
                                        textStyle = TipografiaPapelCalmo.cuerpo12(c.ink),
                                        cursorBrush = SolidColor(c.accent),
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                        keyboardActions = KeyboardActions(
                                            onDone = {
                                                onRenombrarDocActual(borradorTitulo)
                                                editandoTitulo = false
                                            },
                                        ),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(c.accent)
                                        .clickable {
                                            onRenombrarDocActual(borradorTitulo)
                                            editandoTitulo = false
                                        }
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                ) {
                                    TextoCalmo(
                                        "Guardar",
                                        TipografiaPapelCalmo.subtitulo11(Color.White, FontWeight.Medium),
                                    )
                                }
                            }
                        }
                    }
                }

                // Sección «+ Abrir otro documento» (si existen cuadernos cerrados)
                if (estado.documentosParaAbrir.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 7.dp)
                            .height(1.dp)
                            .background(c.border),
                    )

                    if (estado.mostrarListaAbrirOtro) {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            estado.documentosParaAbrir.forEach { doc ->
                                FilaDocumentoMenuApple(
                                    tab = doc,
                                    activo = false,
                                    mostrarRenombrar = false,
                                    mostrarCerrar = false,
                                    subtitulo = "${doc.materiaCorta} · ${doc.formatoCorto}",
                                    onClick = { onSeleccionarDoc(doc.docId) },
                                    onRenombrarClick = {},
                                    onCerrar = {},
                                )
                            }
                        }
                    } else {
                        val interMas = remember { MutableInteractionSource() }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .applePressScale(interMas)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(
                                    interactionSource = interMas,
                                    indication = null,
                                    onClick = { onMostrarAbrirOtro(true) },
                                )
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            IconoCalmo(IconosPapelCalmo.Plus, tint = c.accent, tamano = 15.dp)
                            TextoCalmo(
                                "Abrir otro documento",
                                TipografiaPapelCalmo.cuerpo12(c.accent, FontWeight.Medium),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilaDocumentoMenuApple(
    tab: PestanaDocumentoUi,
    activo: Boolean,
    mostrarRenombrar: Boolean,
    mostrarCerrar: Boolean,
    subtitulo: String,
    onClick: () -> Unit,
    onRenombrarClick: () -> Unit,
    onCerrar: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    val interRow = remember { MutableInteractionSource() }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(13.dp))
            .background(if (activo) c.rowHover else Color.Transparent)
            .clickable(
                interactionSource = interRow,
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 9.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        MiniaturaDocumento36x28(tab = tab)

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            TextoCalmo(
                texto = tab.titulo,
                estilo = TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.Medium),
                maxLines = 1,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(tab.color),
                )
                TextoCalmo(
                    texto = subtitulo,
                    estilo = TipografiaPapelCalmo.subtitulo11(c.muted),
                    maxLines = 1,
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (mostrarRenombrar) {
                val interEdit = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .applePressScale(interEdit)
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = interEdit,
                            indication = null,
                            onClick = onRenombrarClick,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    IconoCalmo(IconosPapelCalmo.Edit, tint = c.muted, tamano = 14.dp)
                }
            }
            if (activo) {
                IconoCalmo(IconosPapelCalmo.Check, tint = c.accent, tamano = 15.dp)
            }
            if (mostrarCerrar) {
                val interClose = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .applePressScale(interClose)
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = interClose,
                            indication = null,
                            onClick = onCerrar,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    IconoCalmo(
                        icono = IconosPapelCalmo.Close,
                        tint = c.muted.copy(alpha = 0.72f),
                        tamano = 13.dp,
                    )
                }
            }
        }
    }
}

/**
 * Miniatura calibrada `44 × 34 dp` (`radius = 7 dp`, borde `0.5 dp`) del menú Apple:
 * carga `preview.png` real atenuado en Noche Mate y cae al trazo vectorial de respaldo.
 */
@Composable
private fun MiniaturaDocumento36x28(tab: PestanaDocumentoUi) {
    val c = LocalPapelCalmo.current
    val forma = RoundedCornerShape(7.dp)
    var bitmap by remember(tab.rutaPreview, tab.modificadoMs) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(tab.rutaPreview, tab.modificadoMs) {
        bitmap = if (tab.rutaPreview.isNotBlank()) {
            withContext(Dispatchers.IO) {
                val f = File(tab.rutaPreview)
                if (f.isFile && f.length() > 0L) {
                    try {
                        BitmapFactory.decodeFile(f.absolutePath)?.asImageBitmap()
                    } catch (_: Throwable) {
                        null
                    }
                } else {
                    null
                }
            }
        } else {
            null
        }
    }

    Box(
        modifier = Modifier
            .size(width = 44.dp, height = 34.dp)
            .clip(forma)
            .background(c.paper)
            .border(0.5.dp, c.border, forma),
    ) {
        val img = bitmap
        if (img != null) {
            Image(
                bitmap = img,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                alpha = AtenuadoMiniaturaNoche.alfaImagen(c.esOscuro),
                modifier = Modifier.fillMaxSize(),
            )
            if (c.esOscuro) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(AtenuadoMiniaturaNoche.colorVelo(true)),
                )
            }
        } else {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(if (c.esOscuro) 0.78f else 1f),
            ) {
                val w = size.width
                val h = size.height
                if (tab.tipoPapel == "graph") {
                    val stroke = 0.6.dp.toPx()
                    drawLine(c.grid, Offset(0f, h * 0.32f), Offset(w, h * 0.32f), stroke)
                    drawLine(c.grid, Offset(0f, h * 0.64f), Offset(w, h * 0.64f), stroke)
                    drawLine(c.grid, Offset(w * 0.32f, 0f), Offset(w * 0.32f, h), stroke)
                    drawLine(c.grid, Offset(w * 0.66f, 0f), Offset(w * 0.66f, h), stroke)
                }
                if (tab.tipoPapel == "pdf") {
                    drawRoundRect(
                        color = c.ink.copy(alpha = 0.65f),
                        topLeft = Offset(w * 0.11f, h * 0.18f),
                        size = Size(w * 0.58f, h * 0.09f),
                        cornerRadius = CornerRadius(2f, 2f),
                    )
                    drawRoundRect(
                        color = Color(0xFFF6D365).copy(alpha = 0.55f),
                        topLeft = Offset(w * 0.11f, h * 0.39f),
                        size = Size(w * 0.74f, h * 0.12f),
                        cornerRadius = CornerRadius(2f, 2f),
                    )
                    drawRoundRect(
                        color = c.paperAlt,
                        topLeft = Offset(w * 0.11f, h * 0.64f),
                        size = Size(w * 0.48f, h * 0.18f),
                        cornerRadius = CornerRadius(2f, 2f),
                    )
                } else {
                    drawRoundRect(
                        color = tab.color.copy(alpha = 0.7f),
                        topLeft = Offset(w * 0.13f, h * 0.21f),
                        size = Size(w * 0.42f, h * 0.09f),
                        cornerRadius = CornerRadius(2f, 2f),
                    )
                    val p1 = Path().apply {
                        moveTo(w * 0.13f, h * 0.50f)
                        quadraticTo(w * 0.37f, h * 0.39f, w * 0.63f, h * 0.50f)
                        quadraticTo(w * 0.76f, h * 0.55f, w * 0.87f, h * 0.46f)
                    }
                    drawPath(p1, c.ink.copy(alpha = 0.7f), style = Stroke(1.2.dp.toPx(), cap = StrokeCap.Round))
                    val p2 = Path().apply {
                        moveTo(w * 0.13f, h * 0.71f)
                        quadraticTo(w * 0.42f, h * 0.64f, w * 0.74f, h * 0.75f)
                    }
                    drawPath(p2, c.ink.copy(alpha = 0.45f), style = Stroke(1.dp.toPx(), cap = StrokeCap.Round))
                }
            }
        }
    }
}
