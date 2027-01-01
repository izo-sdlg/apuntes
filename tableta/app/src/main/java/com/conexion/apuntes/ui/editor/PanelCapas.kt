package com.conexion.apuntes.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.conexion.apuntes.ui.tema.IconoCalmo
import com.conexion.apuntes.ui.tema.IconosPapelCalmo
import com.conexion.apuntes.ui.tema.LocalPapelCalmo
import com.conexion.apuntes.ui.tema.TextoCalmo
import com.conexion.apuntes.ui.tema.TipografiaPapelCalmo
import com.conexion.apuntes.ui.tema.appleGlass
import dev.chrisbanes.haze.HazeState

/**
 * Popover completo de Capas «Papel Calmo» (`F4.5`, paridad 1:1 con Windows):
 * - `+ Arriba` / `+ Abajo` respecto a la capa activa.
 * - Renombrar inline, visibilidad (`Ver` / `Oculta`), fusionar abajo (`↓`) y eliminar (`×`).
 * - Toggle de fondo visible (`Fondo`) + acceso directo a `Editar` plantilla/tamaño.
 * - Switch persistido `Modo noche en PDF` (solo visual, nunca altera el PDF original).
 */
@Composable
fun PanelCapas(
    hazeState: HazeState,
    estado: EstadoEditorUi,
    onSeleccionarCapa: (Int) -> Unit,
    onAgregarCapaArriba: () -> Unit,
    onAgregarCapaAbajo: () -> Unit,
    onRenombrarCapa: (Int, String) -> Unit,
    onAlternarVisibilidadCapa: (Int) -> Unit,
    onFusionarCapaAbajo: (Int) -> Unit,
    onEliminarCapa: (Int) -> Unit,
    onAlternarOcultarFondo: () -> Unit,
    onAlternarRecolorearPdfNoche: () -> Unit,
    onAbrirHojaPagina: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = LocalPapelCalmo.current
    var indiceEditando by remember(estado.paginaActual, estado.versionDocumentoCargado) {
        mutableIntStateOf(-1)
    }
    var borradorNombre by remember { mutableStateOf("") }

    Column(
        modifier = modifier
            .width(276.dp)
            .appleGlass(hazeState, RoundedCornerShape(20.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Cabecera: Capas + Arriba / + Abajo
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextoCalmo("Capas", TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.SemiBold))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextoCalmo(
                    texto = "+ Arriba",
                    estilo = TipografiaPapelCalmo.subtitulo11(c.accent, FontWeight.Medium),
                    modifier = Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onAgregarCapaArriba,
                    ),
                )
                TextoCalmo(
                    texto = "+ Abajo",
                    estilo = TipografiaPapelCalmo.subtitulo11(c.accent, FontWeight.Medium),
                    modifier = Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onAgregarCapaAbajo,
                    ),
                )
            }
        }

        // Lista de capas (orden superior → inferior)
        estado.capasPagina.forEach { capa ->
            val editando = indiceEditando == capa.indice
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (capa.esActiva) c.rowHover else Color.Transparent)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { onSeleccionarCapa(capa.indice) },
                    )
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(if (capa.visible) c.accent else c.border)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { onAlternarVisibilidadCapa(capa.indice) },
                            ),
                    )

                    if (editando) {
                        BasicTextField(
                            value = borradorNombre,
                            onValueChange = { borradorNombre = it },
                            singleLine = true,
                            textStyle = TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.Medium),
                            cursorBrush = SolidColor(c.accent),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    onRenombrarCapa(capa.indice, borradorNombre)
                                    indiceEditando = -1
                                },
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(6.dp))
                                .background(c.card)
                                .border(1.dp, c.accent, RoundedCornerShape(6.dp))
                                .padding(horizontal = 6.dp, vertical = 3.dp),
                        )
                        TextoCalmo(
                            texto = "OK",
                            estilo = TipografiaPapelCalmo.badge10(c.accent, FontWeight.SemiBold),
                            modifier = Modifier.clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {
                                    onRenombrarCapa(capa.indice, borradorNombre)
                                    indiceEditando = -1
                                },
                            ),
                        )
                    } else {
                        Column(modifier = Modifier.weight(1f)) {
                            TextoCalmo(
                                texto = capa.nombre,
                                estilo = TipografiaPapelCalmo.cuerpo12(
                                    color = when {
                                        !capa.visible -> c.muted.copy(alpha = 0.55f)
                                        capa.esActiva -> c.ink
                                        else -> c.muted
                                    },
                                    peso = if (capa.esActiva) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                maxLines = 1,
                            )
                            TextoCalmo(
                                texto = "${capa.elementos} elem.",
                                estilo = TipografiaPapelCalmo.badge10(c.muted),
                            )
                        }

                        // Acciones rápidas compactas por capa
                        TextoCalmo(
                            texto = if (capa.visible) "Ver" else "Oculta",
                            estilo = TipografiaPapelCalmo.badge10(if (capa.visible) c.accent else c.muted),
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = { onAlternarVisibilidadCapa(capa.indice) },
                                )
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                        )
                        IconoCalmo(
                            icono = IconosPapelCalmo.Edit,
                            tint = c.muted,
                            tamano = 12.dp,
                            modifier = Modifier
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = {
                                        borradorNombre = capa.nombre
                                        indiceEditando = capa.indice
                                    },
                                )
                                .padding(2.dp),
                        )
                        if (capa.indice > 0) {
                            TextoCalmo(
                                texto = "↓",
                                estilo = TipografiaPapelCalmo.cuerpo12(c.muted, FontWeight.SemiBold),
                                modifier = Modifier
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = { onFusionarCapaAbajo(capa.indice) },
                                    )
                                    .padding(horizontal = 4.dp, vertical = 1.dp),
                            )
                        }
                        if (estado.capasPagina.size > 1) {
                            TextoCalmo(
                                texto = "×",
                                estilo = TipografiaPapelCalmo.cuerpo12(Color(0xFFD64545), FontWeight.SemiBold),
                                modifier = Modifier
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = { onEliminarCapa(capa.indice) },
                                    )
                                    .padding(horizontal = 4.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
            }
        }

        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(c.border))

        // Fila Fondo: toggle visible + editar plantilla/tamaño
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onAlternarOcultarFondo,
                ),
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(if (!estado.ocultarFondo) c.accent else c.border),
                )
                TextoCalmo(
                    texto = "Fondo (${estado.descripcionFondoPagina})",
                    estilo = TipografiaPapelCalmo.cuerpo12(
                        if (!estado.ocultarFondo) c.ink else c.muted.copy(alpha = 0.6f),
                    ),
                    maxLines = 1,
                )
            }
            TextoCalmo(
                texto = "Editar",
                estilo = TipografiaPapelCalmo.subtitulo11(c.accent, FontWeight.Medium),
                modifier = Modifier.clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onAbrirHojaPagina,
                ),
            )
        }

        // Switch Modo noche en PDF (solo visual, sin tocar el PDF en disco)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onAlternarRecolorearPdfNoche,
                )
                .padding(horizontal = 6.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                IconoCalmo(IconosPapelCalmo.Moon, tint = if (estado.recolorearPdfNoche) c.accent else c.muted, tamano = 13.dp)
                TextoCalmo("Modo noche en PDF", TipografiaPapelCalmo.cuerpo12(c.ink))
            }
            Row(
                modifier = Modifier
                    .size(width = 32.dp, height = 18.dp)
                    .clip(CircleShape)
                    .background(if (estado.recolorearPdfNoche) c.accent else c.border)
                    .padding(2.dp),
                horizontalArrangement = if (estado.recolorearPdfNoche) Arrangement.End else Arrangement.Start,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(modifier = Modifier.size(14.dp).clip(CircleShape).background(Color.White))
            }
        }
    }
}
