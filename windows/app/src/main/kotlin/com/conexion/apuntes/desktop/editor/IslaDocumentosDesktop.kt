package com.conexion.apuntes.desktop.editor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.conexion.apuntes.desktop.entrada.EstadoModoDispositivo
import com.conexion.apuntes.desktop.entrada.PreferenciaModoDispositivo
import com.conexion.apuntes.desktop.tema.AtenuadoMiniaturaNoche
import com.conexion.apuntes.desktop.tema.ColoresMaterias
import com.conexion.apuntes.desktop.tema.IconoCalmo
import com.conexion.apuntes.desktop.tema.IconosPapelCalmo
import com.conexion.apuntes.desktop.tema.LocalPapelCalmo
import com.conexion.apuntes.desktop.tema.TextoCalmo
import com.conexion.apuntes.desktop.tema.TipografiaPapelCalmo
import com.conexion.apuntes.desktop.tema.appleGlass
import com.conexion.apuntes.desktop.tema.applePressScale
import com.conexion.apuntes.desktop.tema.menuIn
import com.conexion.apuntes.desktop.tema.menuOut
import dev.chrisbanes.haze.HazeState
import org.jetbrains.skia.Image as SkiaImage

/**
 * Isla superior izquierda (Multipestañas Apple + Renombrado rápido `✎`) y
 * Cápsula superior derecha (`Undo`, `Redo`, `Capas`, Guardado, Modo `Auto/2-en-1/Escritorio`, Tema)
 * 1:1 con `diseno/ESPECIFICACION_DISENO.md` §2.2–§2.3.
 */
@Composable
fun IslasSuperioresDesktop(
    ui: EstadoEditorDesktopUi,
    hazeState: HazeState,
    estadoModo: EstadoModoDispositivo,
    esOscuro: Boolean,
    onRegistrarZonaUi: (String, Rect?) -> Unit,
    onAlternarPopover: (PopoverEditorDesktop) -> Unit,
    onSeleccionarPestana: (Int) -> Unit,
    onAlternarUltimaPestana: () -> Unit,
    onCerrarPestana: (Int) -> Unit,
    onRenombrarActivo: (String) -> Unit,
    onVolverBiblioteca: () -> Unit,
    onNuevoCuaderno: () -> Unit,
    onAbrirXopp: () -> Unit,
    onImportarPdf: () -> Unit,
    onGuardarXopp: () -> Unit,
    onGuardarComoXopp: () -> Unit,
    onExportarPdf: () -> Unit,
    onDeshacer: () -> Unit,
    onRehacer: () -> Unit,
    onSeleccionarCapa: (Int) -> Unit,
    onAgregarCapa: () -> Unit,
    onAlternarVisibilidadCapa: (Int) -> Unit,
    onRenombrarCapa: (Int, String) -> Unit,
    onEliminarCapa: (Int) -> Unit,
    onFusionarCapaAbajo: (Int) -> Unit,
    onAlternarOcultarFondo: () -> Unit,
    onAlternarRecolorearPdfNoche: () -> Unit,
    onEditandoNombreCapaCambio: (Boolean) -> Unit,
    onIrAMarcadorAudio: (String) -> Unit,
    onCambiarModo: (PreferenciaModoDispositivo) -> Unit,
    onAlternarTema: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = LocalPapelCalmo.current

    Box(modifier = modifier.fillMaxSize()) {
        // 1. Isla superior izquierda
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(top = 16.dp, start = 16.dp)
                .height(46.dp)
                .onGloballyPositioned { onRegistrarZonaUi("isla_izq", it.boundsInWindow()) }
                .appleGlass(hazeState = hazeState, shape = CircleShape)
                .padding(horizontal = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            BotonIslaCircular(
                icono = IconosPapelCalmo.Back,
                tint = c.ink,
                onClick = onVolverBiblioteca,
            )
            DivisorIsla()
            Row(
                modifier = Modifier
                    .height(36.dp)
                    .clip(CircleShape)
                    .background(if (ui.popoverAbierto == PopoverEditorDesktop.DOCUMENTOS) c.rowHover else Color.Transparent)
                    .clickable { onAlternarPopover(PopoverEditorDesktop.DOCUMENTOS) }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(ColoresMaterias.colorDe(ui.materiaActiva)),
                )
                TextoCalmo(
                    texto = ui.tituloActivo,
                    estilo = TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.Medium),
                    modifier = Modifier.widthIn(max = 220.dp),
                    maxLines = 1,
                )
                IconoCalmo(icono = IconosPapelCalmo.ChevDown, tint = c.muted, tamano = 15.dp)
            }
            if (ui.pestanas.size > 1) {
                DivisorIsla()
                BotonIslaCircular(
                    icono = IconosPapelCalmo.Swap,
                    tint = c.muted,
                    onClick = onAlternarUltimaPestana,
                )
            }
        }

        // Menú desplegable de Documentos (width = 330dp, radius = 20dp, Apple Glass 26dp)
        AnimatedVisibility(
            visible = ui.popoverAbierto == PopoverEditorDesktop.DOCUMENTOS,
            enter = menuIn(transformOrigin = TransformOrigin(0f, 0f)),
            exit = menuOut(transformOrigin = TransformOrigin(0f, 0f)),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(top = 68.dp, start = 16.dp),
        ) {
            DisposableEffect(Unit) {
                onDispose { onRegistrarZonaUi("pop_docs", null) }
            }
            var editandoTitulo by remember(ui.docIdActivo) { mutableStateOf(false) }
            var textoTitulo by remember(ui.docIdActivo, ui.tituloActivo) { mutableStateOf(ui.tituloActivo) }

            Column(
                modifier = Modifier
                    .width(330.dp)
                    .onGloballyPositioned { onRegistrarZonaUi("pop_docs", it.boundsInWindow()) }
                    .appleGlass(hazeState = hazeState, shape = RoundedCornerShape(20.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextoCalmo("ABIERTOS", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
                    TextoCalmo("${ui.pestanas.size}", TipografiaPapelCalmo.badge10(c.muted))
                }

                ui.pestanas.forEachIndexed { idx, tab ->
                    val activo = tab.docId == ui.docIdActivo
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(13.dp))
                            .background(if (activo) c.rowHover else Color.Transparent)
                            .clickable {
                                onSeleccionarPestana(idx)
                                onAlternarPopover(PopoverEditorDesktop.DOCUMENTOS)
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        MiniaturaDocumento(previewPng = tab.previewPng, esOscuro = esOscuro)
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            TextoCalmo(
                                texto = tab.titulo,
                                estilo = TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.Medium),
                                maxLines = 1,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Box(
                                    Modifier.size(6.dp).clip(CircleShape)
                                        .background(ColoresMaterias.colorDe(tab.materiaCorta)),
                                )
                                TextoCalmo(
                                    texto = "pág. ${tab.paginaActual + 1}/${tab.totalPaginas}" +
                                        (if (tab.esPdf) " · PDF" else "") +
                                        (if (tab.cambiosSinGuardar) " · editado" else ""),
                                    estilo = TipografiaPapelCalmo.badge10(c.muted),
                                    maxLines = 1,
                                )
                            }
                        }
                        if (activo) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .clickable { editandoTitulo = !editandoTitulo },
                                contentAlignment = Alignment.Center,
                            ) {
                                IconoCalmo(icono = IconosPapelCalmo.Edit, tint = c.muted, tamano = 14.dp)
                            }
                            IconoCalmo(icono = IconosPapelCalmo.Check, tint = c.accent, tamano = 15.dp)
                        }
                        if (ui.pestanas.size > 1) {
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .clickable { onCerrarPestana(idx) },
                                contentAlignment = Alignment.Center,
                            ) {
                                IconoCalmo(icono = IconosPapelCalmo.Close, tint = c.muted, tamano = 13.dp)
                            }
                        }
                    }
                }

                if (editandoTitulo) {
                    val focusReq = remember { FocusRequester() }
                    LaunchedEffect(Unit) {
                        try {
                            focusReq.requestFocus()
                        } catch (_: Throwable) {
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(c.card)
                            .border(1.dp, c.accent.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BasicTextField(
                            value = textoTitulo,
                            onValueChange = { textoTitulo = it },
                            singleLine = true,
                            textStyle = TipografiaPapelCalmo.cuerpo12(c.ink),
                            cursorBrush = SolidColor(c.accent),
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(focusReq)
                                .onPreviewKeyEvent { kev ->
                                    if (kev.type == KeyEventType.KeyDown) {
                                        when (kev.key) {
                                            Key.Enter, Key.NumPadEnter -> {
                                                onRenombrarActivo(textoTitulo)
                                                editandoTitulo = false
                                                true
                                            }
                                            Key.Escape -> {
                                                textoTitulo = ui.tituloActivo
                                                editandoTitulo = false
                                                true
                                            }
                                            else -> false
                                        }
                                    } else false
                                },
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(c.accent)
                                .clickable {
                                    onRenombrarActivo(textoTitulo)
                                    editandoTitulo = false
                                }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            TextoCalmo("Guardar", TipografiaPapelCalmo.badge10(Color.White, FontWeight.SemiBold))
                        }
                    }
                }

                Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    BotonMenuPlano("+ Nuevo", c.accent, Modifier.weight(1f)) {
                        onNuevoCuaderno()
                        onAlternarPopover(PopoverEditorDesktop.DOCUMENTOS)
                    }
                    BotonMenuPlano("Abrir .xopp", c.ink, Modifier.weight(1f)) {
                        onAlternarPopover(PopoverEditorDesktop.DOCUMENTOS)
                        onAbrirXopp()
                    }
                    BotonMenuPlano("Importar PDF", c.accent, Modifier.weight(1f)) {
                        onAlternarPopover(PopoverEditorDesktop.DOCUMENTOS)
                        onImportarPdf()
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    BotonMenuPlano("Guardar (Ctrl+S)", c.ink, Modifier.weight(1f)) {
                        onAlternarPopover(PopoverEditorDesktop.DOCUMENTOS)
                        onGuardarXopp()
                    }
                    BotonMenuPlano("Guardar como…", c.muted, Modifier.weight(1f)) {
                        onAlternarPopover(PopoverEditorDesktop.DOCUMENTOS)
                        onGuardarComoXopp()
                    }
                }
                BotonMenuPlano("Exportar como PDF…", c.accent, Modifier.fillMaxWidth()) {
                    onAlternarPopover(PopoverEditorDesktop.DOCUMENTOS)
                    onExportarPdf()
                }
            }
        }

        // 2. Cápsula superior derecha
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 16.dp, end = 16.dp)
                .height(46.dp)
                .onGloballyPositioned { onRegistrarZonaUi("isla_der", it.boundsInWindow()) }
                .appleGlass(hazeState = hazeState, shape = CircleShape)
                .padding(horizontal = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            BotonIslaCircular(
                icono = IconosPapelCalmo.Undo,
                tint = if (ui.puedeDeshacer) c.ink else c.muted.copy(alpha = 0.4f),
                onClick = { if (ui.puedeDeshacer) onDeshacer() },
            )
            BotonIslaCircular(
                icono = IconosPapelCalmo.Redo,
                tint = if (ui.puedeRehacer) c.ink else c.muted.copy(alpha = 0.4f),
                onClick = { if (ui.puedeRehacer) onRehacer() },
            )
            DivisorIsla()
            BotonIslaCircular(
                icono = IconosPapelCalmo.Layers,
                tint = if (ui.popoverAbierto == PopoverEditorDesktop.CAPAS) c.accent else c.ink,
                fondo = if (ui.popoverAbierto == PopoverEditorDesktop.CAPAS) c.accentSoft else Color.Transparent,
                onClick = { onAlternarPopover(PopoverEditorDesktop.CAPAS) },
            )
            if (ui.audio.clips.isNotEmpty()) {
                val audiosAbierto = ui.popoverAbierto == PopoverEditorDesktop.AUDIOS
                val audioActivo = audiosAbierto || ui.audio.reproduciendo
                BotonIslaCircular(
                    icono = IconosPapelCalmo.Audio,
                    tint = if (audioActivo) c.accent else c.ink,
                    fondo = if (audiosAbierto) c.accentSoft else Color.Transparent,
                    onClick = { onAlternarPopover(PopoverEditorDesktop.AUDIOS) },
                )
            }
            DivisorIsla()

            // Selector rápido de modo Auto / 2-en-1 / Escritorio
            val siguienteModo = when (estadoModo.preferencia) {
                PreferenciaModoDispositivo.AUTO -> PreferenciaModoDispositivo.TABLET_2EN1
                PreferenciaModoDispositivo.TABLET_2EN1 -> PreferenciaModoDispositivo.ESCRITORIO
                PreferenciaModoDispositivo.ESCRITORIO -> PreferenciaModoDispositivo.AUTO
            }
            Box(
                modifier = Modifier
                    .height(32.dp)
                    .clip(CircleShape)
                    .background(c.accentSoft)
                    .clickable { onCambiarModo(siguienteModo) }
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                TextoCalmo(
                    texto = if (estadoModo.esTablet2en1) "2-en-1" else "Escritorio",
                    estilo = TipografiaPapelCalmo.badge10(c.accent, FontWeight.SemiBold),
                )
            }

            BotonIslaCircular(
                icono = if (esOscuro) IconosPapelCalmo.Moon else IconosPapelCalmo.Sun,
                tint = c.accent,
                onClick = onAlternarTema,
            )

            // Indicador silencioso de guardado (clic para guardar Ctrl+S)
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onGuardarXopp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(if (ui.cambiosSinGuardar) c.naranjaCola else c.verdePunto),
                )
            }
        }

        // Popover Índice de Audios (`F5.A12`, `width = 256dp`, `radius = 20dp`, Apple Glass 26dp)
        AnimatedVisibility(
            visible = ui.popoverAbierto == PopoverEditorDesktop.AUDIOS && ui.audio.clips.isNotEmpty(),
            enter = menuIn(transformOrigin = TransformOrigin(1f, 0f)),
            exit = menuOut(transformOrigin = TransformOrigin(1f, 0f)),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 68.dp, end = 16.dp),
        ) {
            DisposableEffect(Unit) {
                onDispose { onRegistrarZonaUi("pop_audios", null) }
            }
            Column(
                modifier = Modifier
                    .width(256.dp)
                    .onGloballyPositioned { onRegistrarZonaUi("pop_audios", it.boundsInWindow()) }
                    .appleGlass(hazeState = hazeState, shape = RoundedCornerShape(20.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextoCalmo("AUDIOS", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
                    TextoCalmo("${ui.audio.clips.size}", TipografiaPapelCalmo.badge10(c.muted))
                }
                for (clip in ui.audio.clips) {
                    val esActual = ui.audio.archivoReproduciendo.equals(clip.archivo, ignoreCase = true)
                    val icono = if (esActual && ui.audio.reproduciendo) "❚❚" else "▶"
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(38.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (esActual) c.accentSoft else c.rowHover)
                            .clickable { onIrAMarcadorAudio(clip.archivo) }
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(if (esActual) c.accent else c.accentSoft),
                            contentAlignment = Alignment.Center,
                        ) {
                            TextoCalmo(
                                texto = icono,
                                estilo = TipografiaPapelCalmo.badge10(
                                    if (esActual) Color.White else c.accent,
                                    FontWeight.SemiBold,
                                ),
                            )
                        }
                        TextoCalmo(
                            texto = clip.etiqueta,
                            estilo = TipografiaPapelCalmo.subtitulo11(
                                if (esActual) c.accent else c.ink,
                                if (esActual) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                        )
                        val meta = when {
                            !clip.disponibleEnDisco -> "Drive…"
                            clip.paginaIndice != null -> "pág. ${clip.paginaIndice + 1}"
                            else -> ""
                        }
                        if (meta.isNotEmpty()) {
                            TextoCalmo(meta, TipografiaPapelCalmo.badge10(c.muted))
                        }
                    }
                }
            }
        }

        // Popover Capas (`width = 276dp`, `radius = 20dp`): renombrar, visibilidad, fusionar abajo, borrar, fondo y PDF modo noche
        AnimatedVisibility(
            visible = ui.popoverAbierto == PopoverEditorDesktop.CAPAS,
            enter = menuIn(transformOrigin = TransformOrigin(1f, 0f)),
            exit = menuOut(transformOrigin = TransformOrigin(1f, 0f)),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 68.dp, end = 16.dp),
        ) {
            var capaRenombrandoIdx by remember { mutableStateOf<Int?>(null) }
            var textoCapa by remember { mutableStateOf("") }

            DisposableEffect(Unit) {
                onDispose {
                    onEditandoNombreCapaCambio(false)
                    onRegistrarZonaUi("pop_capas", null)
                }
            }
            Column(
                modifier = Modifier
                    .width(276.dp)
                    .onGloballyPositioned { onRegistrarZonaUi("pop_capas", it.boundsInWindow()) }
                    .appleGlass(hazeState = hazeState, shape = RoundedCornerShape(20.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextoCalmo("CAPAS", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(c.accentSoft)
                            .clickable(onClick = onAgregarCapa)
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                    ) {
                        TextoCalmo("+ Nueva", TipografiaPapelCalmo.badge10(c.accent, FontWeight.SemiBold))
                    }
                }
                // Mostrar de arriba hacia abajo (orden visual de apilamiento como Xournal++ / maqueta)
                ui.capasPaginaActual.indices.reversed().forEach { idx ->
                    val (nombre, visible) = ui.capasPaginaActual[idx]
                    val activa = idx == ui.capaActiva
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (activa) c.accentSoft else c.rowHover)
                            .clickable { onSeleccionarCapa(idx) }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            TextoCalmo(
                                texto = nombre,
                                estilo = TipografiaPapelCalmo.subtitulo11(
                                    if (activa) c.accent else c.ink,
                                    if (activa) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                            )
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        if (capaRenombrandoIdx == idx) {
                                            capaRenombrandoIdx = null
                                            onEditandoNombreCapaCambio(false)
                                        } else {
                                            capaRenombrandoIdx = idx
                                            textoCapa = nombre
                                            onEditandoNombreCapaCambio(true)
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                IconoCalmo(icono = IconosPapelCalmo.Edit, tint = c.muted, tamano = 13.dp)
                            }
                            if (idx > 0) {
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(c.card)
                                        .clickable { onFusionarCapaAbajo(idx) }
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                ) {
                                    TextoCalmo("↓", TipografiaPapelCalmo.badge10(c.ink, FontWeight.SemiBold))
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (visible) c.verdeFondo else c.card)
                                    .clickable { onAlternarVisibilidadCapa(idx) }
                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                            ) {
                                TextoCalmo(
                                    texto = if (visible) "Ver" else "Oculta",
                                    estilo = TipografiaPapelCalmo.badge10(if (visible) c.verdeOk else c.muted),
                                )
                            }
                            if (ui.capasPaginaActual.size > 1) {
                                Box(
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(c.peligroSuave)
                                        .clickable { onEliminarCapa(idx) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    IconoCalmo(icono = IconosPapelCalmo.Close, tint = c.peligro, tamano = 11.dp)
                                }
                            }
                        }

                        if (capaRenombrandoIdx == idx) {
                            val focusReq = remember(idx) { FocusRequester() }
                            LaunchedEffect(idx) {
                                try {
                                    focusReq.requestFocus()
                                } catch (_: Throwable) {
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(c.card)
                                    .border(1.dp, c.accent.copy(alpha = 0.5f), RoundedCornerShape(9.dp))
                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                BasicTextField(
                                    value = textoCapa,
                                    onValueChange = { textoCapa = it },
                                    singleLine = true,
                                    textStyle = TipografiaPapelCalmo.subtitulo11(c.ink),
                                    cursorBrush = SolidColor(c.accent),
                                    modifier = Modifier
                                        .weight(1f)
                                        .focusRequester(focusReq)
                                        .onPreviewKeyEvent { kev ->
                                            if (kev.type == KeyEventType.KeyDown) {
                                                when (kev.key) {
                                                    Key.Enter, Key.NumPadEnter -> {
                                                        onRenombrarCapa(idx, textoCapa)
                                                        capaRenombrandoIdx = null
                                                        onEditandoNombreCapaCambio(false)
                                                        true
                                                    }
                                                    Key.Escape -> {
                                                        capaRenombrandoIdx = null
                                                        onEditandoNombreCapaCambio(false)
                                                        true
                                                    }
                                                    else -> false
                                                }
                                            } else false
                                        },
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(c.accent)
                                        .clickable {
                                            onRenombrarCapa(idx, textoCapa)
                                            capaRenombrandoIdx = null
                                            onEditandoNombreCapaCambio(false)
                                        }
                                        .padding(horizontal = 8.dp, vertical = 3.dp),
                                ) {
                                    TextoCalmo("OK", TipografiaPapelCalmo.badge10(Color.White, FontWeight.SemiBold))
                                }
                            }
                        }
                    }
                }

                Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))

                // Fila Fondo (ocultar / mostrar plantilla o PDF de fondo)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.rowHover)
                        .clickable(onClick = onAlternarOcultarFondo)
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    val etiquetaFondo = if (ui.esDocumentoPdfActivo) "Fondo (PDF)" else "Fondo (${ui.plantillaEstiloActual.nombreUi})"
                    TextoCalmo(etiquetaFondo, TipografiaPapelCalmo.subtitulo11(c.muted), maxLines = 1)
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (!ui.ocultarFondo) c.verdeFondo else c.card)
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    ) {
                        TextoCalmo(
                            texto = if (!ui.ocultarFondo) "Ver" else "Oculto",
                            estilo = TipografiaPapelCalmo.badge10(if (!ui.ocultarFondo) c.verdeOk else c.muted),
                        )
                    }
                }

                // Recoloración Modo Noche en PDFs (sin alterar el archivo PDF guardado ni exportado)
                if (ui.esDocumentoPdfActivo && esOscuro) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (ui.recolorearPdfNoche) c.accentSoft else c.rowHover)
                            .clickable(onClick = onAlternarRecolorearPdfNoche)
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        TextoCalmo(
                            "Modo noche en PDF",
                            TipografiaPapelCalmo.subtitulo11(if (ui.recolorearPdfNoche) c.accent else c.ink, FontWeight.Medium),
                        )
                        Box(
                            modifier = Modifier
                                .size(width = 32.dp, height = 18.dp)
                                .clip(CircleShape)
                                .background(if (ui.recolorearPdfNoche) c.accent else c.border)
                                .padding(2.dp),
                            contentAlignment = if (ui.recolorearPdfNoche) Alignment.CenterEnd else Alignment.CenterStart,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(Color.White),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniaturaDocumento(previewPng: ByteArray?, esOscuro: Boolean) {
    val c = LocalPapelCalmo.current
    val bitmap = remember(previewPng) {
        if (previewPng == null || previewPng.isEmpty()) null
        else try {
            SkiaImage.makeFromEncoded(previewPng).toComposeImageBitmap()
        } catch (_: Throwable) {
            null
        }
    }
    Box(
        modifier = Modifier
            .size(width = 44.dp, height = 34.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(c.paper)
            .border(0.5.dp, c.border, RoundedCornerShape(7.dp)),
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(AtenuadoMiniaturaNoche.alfaImagen(esOscuro)),
            )
            if (esOscuro) {
                Box(Modifier.fillMaxSize().background(AtenuadoMiniaturaNoche.colorVelo(true)))
            }
        }
    }
}

@Composable
internal fun BotonIslaCircular(
    icono: ImageVector,
    tint: Color,
    fondo: Color = Color.Transparent,
    onClick: () -> Unit,
) {
    val inter = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .size(36.dp)
            .applePressScale(inter)
            .clip(CircleShape)
            .background(fondo)
            .clickable(interactionSource = inter, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        IconoCalmo(icono = icono, tint = tint, tamano = 17.dp)
    }
}

@Composable
internal fun DivisorIsla(altura: androidx.compose.ui.unit.Dp = 18.dp) {
    val c = LocalPapelCalmo.current
    Box(
        modifier = Modifier
            .padding(horizontal = 2.dp)
            .width(1.dp)
            .height(altura)
            .background(c.border),
    )
}

@Composable
private fun BotonMenuPlano(
    texto: String,
    colorTexto: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    Box(
        modifier = modifier
            .height(34.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(c.rowHover)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        TextoCalmo(texto, TipografiaPapelCalmo.badge10(colorTexto, FontWeight.Medium), maxLines = 1)
    }
}
