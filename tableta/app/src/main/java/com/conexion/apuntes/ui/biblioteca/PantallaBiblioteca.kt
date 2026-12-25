package com.conexion.apuntes.ui.biblioteca

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.conexion.apuntes.ui.tema.ColoresPapelCalmo
import com.conexion.apuntes.ui.tema.IconoCalmo
import com.conexion.apuntes.ui.tema.IconosPapelCalmo
import com.conexion.apuntes.ui.tema.LocalPapelCalmo
import com.conexion.apuntes.ui.tema.TextoCalmo
import com.conexion.apuntes.ui.tema.TipografiaPapelCalmo
import com.conexion.apuntes.ui.tema.applePressScale

/**
 * Pantalla 2 — «Biblioteca Apuntes» (1:1 con diseno/maqueta_papel_calmo.html
 * y diseno/ESPECIFICACION_DISENO.md sección 3).
 *
 * - Horizontal (`>= 640dp`): sidebar fija de `208dp` (`sidebar`, borde `1dp`) + área principal `desk` (3 cols).
 * - Vertical (`< 640dp`): cabecera compacta + fila horizontal de chips de materias + grid de 2 cols.
 */
@Composable
fun PantallaBiblioteca(
    viewModel: BibliotecaViewModel,
    onAbrirCuaderno: (String) -> Unit,
    onNuevoCuaderno: () -> Unit,
    onAbrirTransferencia: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    val estado by viewModel.ui.collectAsState()
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.recargar()
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(c.desk),
    ) {
        val esHorizontal = maxWidth >= maxHeight && maxWidth >= 640.dp

        if (esHorizontal) {
            Row(modifier = Modifier.fillMaxSize()) {
                SidebarBiblioteca(
                    estado = estado,
                    onSeleccionarMateria = { viewModel.seleccionarMateria(it) },
                    onAbrirTransferencia = onAbrirTransferencia,
                )
                AreaPrincipalBiblioteca(
                    estado = estado,
                    columnas = 3,
                    esHorizontal = true,
                    onBusqueda = { viewModel.actualizarBusqueda(it) },
                    onAbrirCuaderno = onAbrirCuaderno,
                    onNuevoCuaderno = onNuevoCuaderno,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                CabeceraCompactaVertical(
                    estado = estado,
                    onSeleccionarMateria = { viewModel.seleccionarMateria(it) },
                    onAbrirTransferencia = onAbrirTransferencia,
                )
                AreaPrincipalBiblioteca(
                    estado = estado,
                    columnas = 2,
                    esHorizontal = false,
                    onBusqueda = { viewModel.actualizarBusqueda(it) },
                    onAbrirCuaderno = onAbrirCuaderno,
                    onNuevoCuaderno = onNuevoCuaderno,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun SidebarBiblioteca(
    estado: EstadoBibliotecaUi,
    onSeleccionarMateria: (String) -> Unit,
    onAbrirTransferencia: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    val interaccionSync = remember { MutableInteractionSource() }

    Row(modifier = Modifier.fillMaxHeight()) {
        Column(
            modifier = Modifier
                .width(208.dp)
                .fillMaxHeight()
                .background(c.sidebar)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Cabecera «Apuntes» + punto verde #2E9E6B
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextoCalmo("Apuntes", TipografiaPapelCalmo.titulo14(c.ink))
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (estado.enLinea) c.verdeOk else c.naranjaCola),
                    )
                }

                // Lista MATERIAS
                Column(modifier = Modifier.weight(1f)) {
                    TextoCalmo(
                        texto = "MATERIAS",
                        estilo = TipografiaPapelCalmo.etiquetaSeccion10(c.muted),
                        modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 4.dp),
                    )
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(estado.materias, key = { it.id }) { materia ->
                            val activa = estado.materiaSeleccionada == materia.id
                            FilaMateriaSidebar(
                                materia = materia,
                                activa = activa,
                                onClick = { onSeleccionarMateria(materia.id) },
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Tarjeta inferior fija: PC + Drive · Online / Portapapeles activo
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .applePressScale(interaccionSync)
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.card)
                    .border(1.dp, c.border, RoundedCornerShape(12.dp))
                    .clickable(
                        interactionSource = interaccionSync,
                        indication = null,
                        onClick = onAbrirTransferencia,
                    )
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        IconoCalmo(IconosPapelCalmo.Pc, tint = c.ink, tamano = 15.dp)
                        TextoCalmo(
                            texto = "PC + Drive",
                            estilo = TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.Medium),
                            maxLines = 1,
                        )
                    }
                    TextoCalmo(
                        texto = if (estado.enLinea) "Online" else "Local",
                        estilo = TipografiaPapelCalmo.badge10(
                            if (estado.enLinea) c.verdeOk else c.muted,
                        ),
                    )
                }
                TextoCalmo(
                    texto = when {
                        estado.pendientesCola > 0 -> "${estado.pendientesCola} pendiente(s) en cola"
                        estado.portapapelesActivo -> "Portapapeles activo"
                        else -> "Portapapeles en pausa"
                    },
                    estilo = TipografiaPapelCalmo.subtitulo11(c.muted),
                    maxLines = 1,
                )
            }
        }

        // Borde derecho 1dp border
        Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(c.border))
    }
}

@Composable
private fun FilaMateriaSidebar(
    materia: MateriaUi,
    activa: Boolean,
    onClick: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (activa) c.accentSoft else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(materia.color),
            )
            TextoCalmo(
                texto = materia.cortoVisible,
                estilo = TipografiaPapelCalmo.cuerpo12(
                    color = if (activa) c.accent else c.ink,
                    peso = if (activa) FontWeight.SemiBold else FontWeight.Normal,
                ),
                maxLines = 1,
            )
        }
        Spacer(Modifier.width(6.dp))
        TextoCalmo(
            texto = materia.conteo.toString(),
            estilo = TipografiaPapelCalmo.subtitulo11(
                color = (if (activa) c.accent else c.ink).copy(alpha = 0.6f),
            ),
        )
    }
}

@Composable
private fun CabeceraCompactaVertical(
    estado: EstadoBibliotecaUi,
    onSeleccionarMateria: (String) -> Unit,
    onAbrirTransferencia: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(c.sidebar)
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextoCalmo("Apuntes", TipografiaPapelCalmo.titulo14(c.ink))
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (estado.enLinea) c.verdeOk else c.naranjaCola),
                )
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.card)
                    .border(1.dp, c.border, RoundedCornerShape(12.dp))
                    .clickable(onClick = onAbrirTransferencia)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                IconoCalmo(IconosPapelCalmo.Pc, tint = c.ink, tamano = 14.dp)
                TextoCalmo(
                    texto = "PC + Drive",
                    estilo = TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.Medium),
                )
                TextoCalmo(
                    texto = if (estado.enLinea) "Online" else "Local",
                    estilo = TipografiaPapelCalmo.badge10(
                        if (estado.enLinea) c.verdeOk else c.muted,
                    ),
                )
            }
        }

        LazyRow(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(estado.materias, key = { it.id }) { materia ->
                val activa = estado.materiaSeleccionada == materia.id
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (activa) c.accentSoft else c.card)
                        .border(
                            1.dp,
                            if (activa) Color.Transparent else c.border,
                            RoundedCornerShape(12.dp),
                        )
                        .clickable { onSeleccionarMateria(materia.id) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(materia.color),
                    )
                    TextoCalmo(
                        texto = materia.cortoVisible,
                        estilo = TipografiaPapelCalmo.cuerpo12(
                            color = if (activa) c.accent else c.ink,
                            peso = if (activa) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        maxLines = 1,
                    )
                }
            }
        }
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(c.border))
    }
}

@Composable
private fun AreaPrincipalBiblioteca(
    estado: EstadoBibliotecaUi,
    columnas: Int,
    esHorizontal: Boolean,
    onBusqueda: (String) -> Unit,
    onAbrirCuaderno: (String) -> Unit,
    onNuevoCuaderno: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = LocalPapelCalmo.current
    val interaccionNuevo = remember { MutableInteractionSource() }
    val filtrados = estado.cuadernosFiltrados

    Column(
        modifier = modifier
            .background(c.desk)
            .then(if (esHorizontal) Modifier.statusBarsPadding() else Modifier)
            .navigationBarsPadding(),
    ) {
        // Cabecera principal (padding 14dp 20dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                TextoCalmo(
                    texto = if (estado.materiaSeleccionada == "Todas") {
                        "Recientes y Cuadernos"
                    } else {
                        estado.materiaSeleccionada
                    },
                    estilo = TipografiaPapelCalmo.titulo14(c.ink),
                    maxLines = 1,
                )
                TextoCalmo(
                    texto = "Toca cualquier cuaderno para abrir el editor",
                    estilo = TipografiaPapelCalmo.subtitulo11(c.muted),
                    maxLines = 1,
                )
            }

            Spacer(Modifier.width(12.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Buscador redondeado (12dp)
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.card)
                        .border(1.dp, c.border, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IconoCalmo(IconosPapelCalmo.Search, tint = c.muted, tamano = 15.dp)
                    Box(modifier = Modifier.width(if (esHorizontal) 150.dp else 110.dp)) {
                        if (estado.consultaBusqueda.isEmpty()) {
                            TextoCalmo("Buscar…", TipografiaPapelCalmo.cuerpo12(c.muted))
                        }
                        BasicTextField(
                            value = estado.consultaBusqueda,
                            onValueChange = onBusqueda,
                            singleLine = true,
                            textStyle = TipografiaPapelCalmo.cuerpo12(c.ink),
                            cursorBrush = SolidColor(c.accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (estado.consultaBusqueda.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .clickable { onBusqueda("") },
                            contentAlignment = Alignment.Center,
                        ) {
                            IconoCalmo(IconosPapelCalmo.Close, tint = c.muted, tamano = 11.dp)
                        }
                    }
                }

                // Botón + Nuevo (accent)
                Row(
                    modifier = Modifier
                        .applePressScale(interaccionNuevo)
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.accent)
                        .clickable(
                            interactionSource = interaccionNuevo,
                            indication = null,
                            onClick = onNuevoCuaderno,
                        )
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    IconoCalmo(IconosPapelCalmo.Plus, tint = Color.White, tamano = 14.dp)
                    TextoCalmo(
                        texto = "Nuevo",
                        estilo = TipografiaPapelCalmo.cuerpo12(Color.White, FontWeight.Medium),
                    )
                }
            }
        }

        // Cuadrícula de tarjetas (3 cols horizontal, 2 cols vertical, gap 14dp)
        if (filtrados.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                TextoCalmo(
                    texto = "Sin cuadernos para este filtro.",
                    estilo = TipografiaPapelCalmo.cuerpo12(c.muted),
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(columnas),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(filtrados, key = { it.id }) { cuaderno ->
                    TarjetaCuaderno(
                        cuaderno = cuaderno,
                        onClick = { onAbrirCuaderno(cuaderno.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun TarjetaCuaderno(
    cuaderno: CuadernoUi,
    onClick: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    val interaccion = remember { MutableInteractionSource() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .applePressScale(interaccion)
            .clip(RoundedCornerShape(16.dp))
            .background(c.card)
            .border(1.dp, c.border, RoundedCornerShape(16.dp))
            .clickable(
                interactionSource = interaccion,
                indication = null,
                onClick = onClick,
            ),
    ) {
        // Cabecera 3:2 con miniatura + píldora de formato en (top=8dp, start=8dp)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 2f),
        ) {
            MiniaturaVectorial(
                tipo = cuaderno.miniatura,
                colores = c,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(top = 8.dp, start = 8.dp)
                    .clip(CircleShape)
                    .background(c.card)
                    .border(1.dp, c.border, CircleShape)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                TextoCalmo(
                    texto = cuaderno.formato,
                    estilo = TipografiaPapelCalmo.badge10(c.ink),
                    maxLines = 1,
                )
            }
        }

        // Borde inferior hairline de la miniatura
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(c.border))

        // Cuerpo de tarjeta (padding 12dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                TextoCalmo(
                    texto = cuaderno.titulo,
                    estilo = TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.SemiBold),
                    maxLines = 1,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(cuaderno.color),
                    )
                    TextoCalmo(
                        texto = "${cuaderno.materiaCortaVisible} · ${cuaderno.paginas} p.",
                        estilo = TipografiaPapelCalmo.subtitulo11(c.muted),
                        maxLines = 1,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BadgeEstadoCuaderno(
                    texto = cuaderno.estadoTexto,
                    tipo = cuaderno.estadoTipo,
                )
                TextoCalmo(
                    texto = cuaderno.actualizado,
                    estilo = TipografiaPapelCalmo.badge10(c.muted, FontWeight.Normal),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun BadgeEstadoCuaderno(
    texto: String,
    tipo: TipoEstadoCuaderno,
) {
    val c = LocalPapelCalmo.current
    val (prefijo, bg, fg) = when (tipo) {
        TipoEstadoCuaderno.OK -> Triple("✓", c.verdeFondo, c.verdeOk)
        TipoEstadoCuaderno.QUEUE -> Triple("↻", c.naranjaFondo, c.naranjaCola)
        TipoEstadoCuaderno.PC -> Triple("↓", c.accentSoft, c.accent)
        TipoEstadoCuaderno.REMOTE -> Triple("☁", c.paperAlt, c.muted)
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        TextoCalmo(
            texto = "$prefijo $texto",
            estilo = TipografiaPapelCalmo.badge10(fg),
            maxLines = 1,
        )
    }
}

/**
 * Miniatura vectorial fiel 1:1 a `renderThumbSvg` de diseno/maqueta_papel_calmo.html
 * (viewBox 180×120 escalado exactamente al contenedor 3:2).
 */
@Composable
private fun MiniaturaVectorial(
    tipo: TipoMiniatura,
    colores: ColoresPapelCalmo,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val sx = size.width / 180f
        val sy = size.height / 120f
        fun px(x: Float, y: Float) = Offset(x * sx, y * sy)

        drawRect(color = colores.paper)

        when (tipo) {
            TipoMiniatura.PDF -> {
                drawRoundRect(
                    color = colores.ink.copy(alpha = 0.7f),
                    topLeft = px(14f, 14f),
                    size = Size(110f * sx, 7f * sy),
                    cornerRadius = CornerRadius(3f * sx, 3f * sy),
                )
                drawRoundRect(
                    color = colores.muted.copy(alpha = 0.5f),
                    topLeft = px(14f, 27f),
                    size = Size(80f * sx, 4f * sy),
                    cornerRadius = CornerRadius(2f * sx, 2f * sy),
                )
                drawRoundRect(
                    color = Color(0xFFF6D365).copy(alpha = 0.45f),
                    topLeft = px(14f, 42f),
                    size = Size(152f * sx, 10f * sy),
                    cornerRadius = CornerRadius(2f * sx, 2f * sy),
                )
                drawRoundRect(
                    color = colores.ink.copy(alpha = 0.65f),
                    topLeft = px(14f, 45f),
                    size = Size(140f * sx, 4f * sy),
                    cornerRadius = CornerRadius(2f * sx, 2f * sy),
                )
                drawRoundRect(
                    color = colores.paperAlt,
                    topLeft = px(14f, 60f),
                    size = Size(95f * sx, 36f * sy),
                    cornerRadius = CornerRadius(4f * sx, 4f * sy),
                )
                drawRoundRect(
                    color = colores.grid,
                    topLeft = px(14f, 60f),
                    size = Size(95f * sx, 36f * sy),
                    cornerRadius = CornerRadius(4f * sx, 4f * sy),
                    style = Stroke(width = 1f * sx),
                )
                val curva = Path().apply {
                    moveTo(116f * sx, 70f * sy)
                    quadraticTo(138f * sx, 72f * sy, 122f * sx, 86f * sy)
                }
                drawPath(
                    path = curva,
                    color = Color(0xFFC93B3B),
                    style = Stroke(width = 2f * sx, cap = StrokeCap.Round),
                )
                drawRoundRect(
                    color = Color(0xFFC93B3B).copy(alpha = 0.8f),
                    topLeft = px(128f, 84f),
                    size = Size(38f * sx, 4f * sy),
                    cornerRadius = CornerRadius(2f * sx, 2f * sy),
                )
            }

            TipoMiniatura.GRAPH -> {
                drawLine(colores.ink, px(61f, 42f), px(109f, 37f), strokeWidth = 1.6f * sx)
                drawLine(colores.ink, px(58f, 51f), px(88f, 79f), strokeWidth = 1.6f * sx)
                drawLine(
                    color = colores.ink,
                    start = px(113f, 44f),
                    end = px(99f, 78f),
                    strokeWidth = 1.6f * sx,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f * sx, 3f * sx)),
                )
                listOf(px(52f, 44f), px(118f, 36f), px(94f, 86f)).forEach { centro ->
                    drawCircle(
                        color = colores.accent,
                        radius = 9f * sx,
                        center = centro,
                        style = Stroke(width = 2f * sx),
                    )
                }
            }

            TipoMiniatura.CALC -> {
                for (i in 1..5) {
                    val y = 20f * i * sy
                    drawLine(colores.grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 0.8f * sx)
                }
                for (i in 1..7) {
                    val x = 22f * i * sx
                    drawLine(colores.grid, Offset(x, 0f), Offset(x, size.height), strokeWidth = 0.8f * sx)
                }
                drawRoundRect(
                    color = Color(0xFFF6D365).copy(alpha = 0.45f),
                    topLeft = px(14f, 14f),
                    size = Size(76f * sx, 8f * sy),
                    cornerRadius = CornerRadius(3f * sx, 3f * sy),
                )
                val trazo1 = Path().apply {
                    moveTo(16f * sx, 46f * sy)
                    quadraticTo(42f * sx, 38f * sy, 72f * sx, 48f * sy)
                    quadraticTo(102f * sx, 58f * sy, 122f * sx, 44f * sy)
                }
                drawPath(
                    path = trazo1,
                    color = colores.ink,
                    style = Stroke(width = 1.8f * sx, cap = StrokeCap.Round),
                )
                val trazo2 = Path().apply {
                    moveTo(16f * sx, 66f * sy)
                    quadraticTo(50f * sx, 60f * sy, 88f * sx, 68f * sy)
                }
                drawPath(
                    path = trazo2,
                    color = colores.accent,
                    style = Stroke(width = 1.6f * sx, cap = StrokeCap.Round),
                )
                drawRoundRect(
                    color = colores.accentSoft,
                    topLeft = px(108f, 64f),
                    size = Size(56f * sx, 38f * sy),
                    cornerRadius = CornerRadius(4f * sx, 4f * sy),
                )
                drawRoundRect(
                    color = colores.accent,
                    topLeft = px(108f, 64f),
                    size = Size(56f * sx, 38f * sy),
                    cornerRadius = CornerRadius(4f * sx, 4f * sy),
                    style = Stroke(width = 1.2f * sx),
                )
                val curvaCaja = Path().apply {
                    moveTo(116f * sx, 94f * sy)
                    quadraticTo(130f * sx, 68f * sy, 156f * sx, 90f * sy)
                }
                drawPath(
                    path = curvaCaja,
                    color = colores.accent,
                    style = Stroke(width = 1.6f * sx, cap = StrokeCap.Round),
                )
            }
        }
    }
}
