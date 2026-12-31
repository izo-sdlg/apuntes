package com.conexion.apuntes.ui.sync

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.conexion.apuntes.Envio
import com.conexion.apuntes.motor.AccionBotonLapiz
import com.conexion.apuntes.ui.tema.ColoresPapelCalmo
import com.conexion.apuntes.ui.tema.IconoCalmo
import com.conexion.apuntes.ui.tema.IconosPapelCalmo
import com.conexion.apuntes.ui.tema.LocalPapelCalmo
import com.conexion.apuntes.ui.tema.ModoTema
import com.conexion.apuntes.ui.tema.TextoCalmo
import com.conexion.apuntes.ui.tema.TipografiaPapelCalmo
import com.conexion.apuntes.ui.tema.appleGlass
import com.conexion.apuntes.ui.tema.applePressScale
import com.conexion.apuntes.ui.tema.menuIn
import com.conexion.apuntes.ui.tema.menuOut
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

private enum class ModalSync { NINGUNO, PC1, PC2, CLAVE, DRIVE }

/**
 * Pantalla 3 — «Transferencia, Destinos y Portapapeles» (1:1 con diseno/maqueta_papel_calmo.html
 * y diseno/ESPECIFICACION_DISENO.md sección 4).
 */
@Composable
fun PantallaTransferencia(
    viewModel: TransferenciaViewModel,
    onVolver: () -> Unit,
    onAbrirDiagnosticoLapiz: () -> Unit,
    onCambiarTema: (ModoTema) -> Unit,
    onPegarEnNotaAbierta: (String) -> Unit,
    onPedirPermisoNotificaciones: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    val estado by viewModel.ui.collectAsState()
    val contexto = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val hazeState = rememberHazeState()
    var modalActivo by remember { mutableStateOf(ModalSync.NINGUNO) }

    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refrescar()
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    Box(modifier = Modifier.fillMaxSize().background(c.desk)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(hazeState)
                .background(c.desk),
        ) {
            // --- Cabecera (sidebar bg + borde inferior 1dp) ---
            CabeceraTransferencia(
                sincronizando = estado.sincronizando,
                onVolver = onVolver,
                onSincronizar = { viewModel.sincronizarAhora() },
            )

            // --- Cuerpo responsivo centrado (maxWidth = 1160dp H / 760dp V) ---
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding(),
            ) {
                val dosColumnas = maxWidth >= maxHeight && maxWidth >= 760.dp
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    contentAlignment = Alignment.TopCenter,
                ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = if (dosColumnas) 1160.dp else 760.dp)
                        .fillMaxWidth()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    if (estado.ultimoFallo.isNotEmpty()) {
                        BannerUltimoFallo(
                            fallo = estado.ultimoFallo,
                            onCopiar = { viewModel.copiarUltimoFallo() },
                            onBorrar = { viewModel.borrarUltimoFallo() },
                        )
                    }

                    if (estado.mensajeEstado.isNotEmpty()) {
                        BannerEstadoSuave(
                            mensaje = estado.mensajeEstado,
                            onCerrar = { viewModel.limpiarMensaje() },
                        )
                    }

                    if (dosColumnas) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(20.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            ColumnaDestinos(
                                estado = estado,
                                onTocarPc1 = { modalActivo = ModalSync.PC1 },
                                onTocarPc2 = { modalActivo = ModalSync.PC2 },
                                onTocarDrive = { modalActivo = ModalSync.DRIVE },
                                onTocarClave = { modalActivo = ModalSync.CLAVE },
                                modifier = Modifier.weight(1f),
                            )
                            ColumnaDerechaSync(
                                estado = estado,
                                onAlternarPortapapeles = {
                                    viewModel.alternarPortapapeles(onPedirPermisoNotificaciones)
                                },
                                onPegarEnNota = { onPegarEnNotaAbierta(estado.ultimoPortapapeles) },
                                onEnviarCopiado = { viewModel.enviarLoCopiado(contexto) },
                                onCambiarPuntaQuieta = { viewModel.guardarPuntaQuietaMs(it) },
                                onCambiarTouchDrawing = { viewModel.guardarTouchDrawing(it) },
                                onCambiarAccionBotonLapiz = { viewModel.guardarAccionBotonLapiz(it) },
                                onCambiarTema = {
                                    viewModel.guardarModoTema(it)
                                    onCambiarTema(it)
                                },
                                onAbrirDiagnostico = onAbrirDiagnosticoLapiz,
                                onBuscarActualizacion = { viewModel.buscarActualizacion(manual = true) },
                                onInstalarActualizacion = {
                                    viewModel.descargarEInstalarActualizacion { intent ->
                                        try {
                                            contexto.startActivity(intent)
                                        } catch (_: Exception) {
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    } else {
                        ColumnaDestinos(
                            estado = estado,
                            onTocarPc1 = { modalActivo = ModalSync.PC1 },
                            onTocarPc2 = { modalActivo = ModalSync.PC2 },
                            onTocarDrive = { modalActivo = ModalSync.DRIVE },
                            onTocarClave = { modalActivo = ModalSync.CLAVE },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        ColumnaDerechaSync(
                            estado = estado,
                            onAlternarPortapapeles = {
                                viewModel.alternarPortapapeles(onPedirPermisoNotificaciones)
                            },
                            onPegarEnNota = { onPegarEnNotaAbierta(estado.ultimoPortapapeles) },
                            onEnviarCopiado = { viewModel.enviarLoCopiado(contexto) },
                            onCambiarPuntaQuieta = { viewModel.guardarPuntaQuietaMs(it) },
                            onCambiarTouchDrawing = { viewModel.guardarTouchDrawing(it) },
                            onCambiarAccionBotonLapiz = { viewModel.guardarAccionBotonLapiz(it) },
                            onCambiarTema = {
                                viewModel.guardarModoTema(it)
                                onCambiarTema(it)
                            },
                            onAbrirDiagnostico = onAbrirDiagnosticoLapiz,
                            onBuscarActualizacion = { viewModel.buscarActualizacion(manual = true) },
                            onInstalarActualizacion = {
                                viewModel.descargarEInstalarActualizacion { intent ->
                                    try {
                                        contexto.startActivity(intent)
                                    } catch (_: Exception) {
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                }
            }
        }

        // --- Hojas modales Apple Glass (cero AlertDialog de Material) ---
        AnimatedVisibility(
            visible = modalActivo != ModalSync.NINGUNO,
            enter = menuIn(),
            exit = menuOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = if (c.esOscuro) 0.45f else 0.18f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { modalActivo = ModalSync.NINGUNO },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                when (modalActivo) {
                    ModalSync.PC1 -> ModalConfigPc(
                        hazeState = hazeState,
                        titulo = "PC principal",
                        direccionInicial = estado.pc1.direccion,
                        claveInicial = estado.claveActual,
                        sugerencia = estado.sugerenciaRed,
                        estadoActual = estado.pc1.subtitulo,
                        onGuardarYProbar = { dir, clave ->
                            viewModel.guardarYProbarPc(Envio.PC1, dir, clave)
                        },
                        onCerrar = { modalActivo = ModalSync.NINGUNO },
                    )
                    ModalSync.PC2 -> ModalConfigPc(
                        hazeState = hazeState,
                        titulo = "PC secundaria",
                        direccionInicial = estado.pc2.direccion,
                        claveInicial = estado.claveActual,
                        sugerencia = estado.sugerenciaRed,
                        estadoActual = estado.pc2.subtitulo,
                        onGuardarYProbar = { dir, clave ->
                            viewModel.guardarYProbarPc(Envio.PC2, dir, clave)
                        },
                        onCerrar = { modalActivo = ModalSync.NINGUNO },
                    )
                    ModalSync.CLAVE -> ModalClavePc(
                        hazeState = hazeState,
                        claveInicial = estado.claveActual,
                        onGuardar = {
                            viewModel.guardarClave(it)
                            modalActivo = ModalSync.NINGUNO
                        },
                        onCerrar = { modalActivo = ModalSync.NINGUNO },
                    )
                    ModalSync.DRIVE -> ModalConfigDrive(
                        hazeState = hazeState,
                        estado = estado,
                        onGuardarJson = { viewModel.guardarClienteDrive(it) },
                        onConectar = {
                            viewModel.conectarDrive { url ->
                                contexto.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            }
                        },
                        onDesconectar = { viewModel.desconectarDrive() },
                        onCerrar = { modalActivo = ModalSync.NINGUNO },
                    )
                    ModalSync.NINGUNO -> Unit
                }
            }
        }
    }
}

@Composable
private fun CabeceraTransferencia(
    sincronizando: Boolean,
    onVolver: () -> Unit,
    onSincronizar: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    val interaccionBack = remember { MutableInteractionSource() }
    val interaccionSync = remember { MutableInteractionSource() }

    Column(modifier = Modifier.fillMaxWidth().background(c.sidebar).statusBarsPadding()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f),
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .applePressScale(interaccionBack)
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = interaccionBack,
                            indication = null,
                            onClick = onVolver,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    IconoCalmo(IconosPapelCalmo.Back, tint = c.ink, tamano = 18.dp)
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    TextoCalmo(
                        texto = "Transferencia, Destinos y Portapapeles",
                        estilo = TipografiaPapelCalmo.tituloSeccion18(c.ink),
                        maxLines = 1,
                    )
                    TextoCalmo(
                        texto = "Tu app actual de conexión integrada dentro del editor (actualización sin duplicados)",
                        estilo = TipografiaPapelCalmo.subtitulo11(c.muted),
                        maxLines = 1,
                    )
                }
            }

            Spacer(Modifier.width(14.dp))

            Row(
                modifier = Modifier
                    .height(40.dp)
                    .applePressScale(interaccionSync)
                    .clip(CircleShape)
                    .background(c.accent)
                    .clickable(
                        interactionSource = interaccionSync,
                        indication = null,
                        onClick = onSincronizar,
                    )
                    .padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                IconoCalmo(IconosPapelCalmo.Sync, tint = Color.White, tamano = 16.dp)
                TextoCalmo(
                    texto = if (sincronizando) "Sincronizando…" else "Sincronizar ahora",
                    estilo = TipografiaPapelCalmo.cuerpo12(Color.White, FontWeight.Medium),
                    maxLines = 1,
                )
            }
        }
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(c.border))
    }
}

@Composable
private fun ColumnaDestinos(
    estado: EstadoTransferenciaUi,
    onTocarPc1: () -> Unit,
    onTocarPc2: () -> Unit,
    onTocarDrive: () -> Unit,
    onTocarClave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = LocalPapelCalmo.current
    TarjetaSync(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextoCalmo(
                texto = "DESTINOS ACTIVOS (.XOPP + PDF)",
                estilo = TipografiaPapelCalmo.etiquetaSeccion10(c.muted).copy(fontSize = 11.sp),
            )
            val textoCola = if (estado.fichasPendientes == 0) {
                "Al día"
            } else {
                "${estado.fichasPendientes} en cola (${estado.entregasPendientes})"
            }
            TextoCalmo(
                texto = textoCola,
                estilo = TipografiaPapelCalmo.badge10(
                    if (estado.fichasPendientes == 0) c.verdeOk else c.naranjaCola,
                ),
            )
        }

        FilaDestino(
            icono = IconosPapelCalmo.Pc,
            tintIcono = if (estado.pc1.tipoBadge == EstadoBadgeDestino.OK) c.accent else c.muted,
            titulo = if (estado.pc1.direccion.isNotEmpty()) {
                "PC principal · ${estado.pc1.direccion}"
            } else {
                "PC principal · Sin configurar"
            },
            subtitulo = estado.pc1.subtitulo,
            badge = estado.pc1.etiquetaBadge,
            tipoBadge = estado.pc1.tipoBadge,
            onClick = onTocarPc1,
        )

        FilaDestino(
            icono = IconosPapelCalmo.Pc,
            tintIcono = if (estado.pc2.tipoBadge == EstadoBadgeDestino.OK) c.accent else c.muted,
            titulo = if (estado.pc2.direccion.isNotEmpty()) {
                "PC secundaria · ${estado.pc2.direccion}"
            } else {
                "PC secundaria · Sin usar"
            },
            subtitulo = estado.pc2.subtitulo,
            badge = estado.pc2.etiquetaBadge,
            tipoBadge = estado.pc2.tipoBadge,
            onClick = onTocarPc2,
        )

        FilaDestino(
            icono = IconosPapelCalmo.Cloud,
            tintIcono = if (estado.driveAutorizado) c.accent else c.muted,
            titulo = "Google Drive (directo · PATCH)",
            subtitulo = estado.driveSubtitulo,
            badge = estado.driveBadge,
            tipoBadge = estado.driveTipoBadge,
            onClick = onTocarDrive,
        )

        FilaDestino(
            icono = IconosPapelCalmo.Check,
            tintIcono = if (estado.claveConfigurada) c.verdeOk else c.peligro,
            titulo = "Clave compartida de las PC",
            subtitulo = if (estado.claveConfigurada) {
                "Configurada (conexion.toml) · Toca para cambiar"
            } else {
                "Sin clave · Obligatoria para subir y compartir portapapeles"
            },
            badge = if (estado.claveConfigurada) "Lista" else "Falta",
            tipoBadge = if (estado.claveConfigurada) EstadoBadgeDestino.OK else EstadoBadgeDestino.ALERTA,
            onClick = onTocarClave,
        )
    }
}

@Composable
private fun ColumnaDerechaSync(
    estado: EstadoTransferenciaUi,
    onAlternarPortapapeles: () -> Unit,
    onPegarEnNota: () -> Unit,
    onEnviarCopiado: () -> Unit,
    onCambiarPuntaQuieta: (Int) -> Unit,
    onCambiarTouchDrawing: (Boolean) -> Unit,
    onCambiarAccionBotonLapiz: (AccionBotonLapiz) -> Unit,
    onCambiarTema: (ModoTema) -> Unit,
    onAbrirDiagnostico: () -> Unit,
    onBuscarActualizacion: () -> Unit,
    onInstalarActualizacion: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = LocalPapelCalmo.current
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // --- Tarjeta Portapapeles Compartido ---
        TarjetaSync {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextoCalmo(
                    texto = "PORTAPAPELES COMPARTIDO",
                    estilo = TipografiaPapelCalmo.etiquetaSeccion10(c.muted).copy(fontSize = 11.sp),
                )
                val interaccionToggle = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .applePressScale(interaccionToggle)
                        .clip(CircleShape)
                        .background(if (estado.portapapelesActivo) c.verdeFondo else c.paperAlt)
                        .clickable(
                            interactionSource = interaccionToggle,
                            indication = null,
                            onClick = onAlternarPortapapeles,
                        )
                        .padding(horizontal = 9.dp, vertical = 3.dp),
                ) {
                    TextoCalmo(
                        texto = if (estado.portapapelesActivo) "Escuchando PC" else "Apagado · Activar",
                        estilo = TipografiaPapelCalmo.badge10(
                            if (estado.portapapelesActivo) c.verdeOk else c.muted,
                        ),
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.paperAlt)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                TextoCalmo(
                    texto = "Último recibido desde PC principal:",
                    estilo = TipografiaPapelCalmo.cuerpo12(c.muted),
                )
                TextoCalmo(
                    texto = estado.ultimoPortapapeles.ifBlank {
                        if (estado.portapapelesActivo) {
                            "Esperando texto copiado desde tu PC…"
                        } else {
                            "Activa «Escuchando PC» para recibir automáticamente"
                        }
                    },
                    estilo = TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.Medium),
                    maxLines = 2,
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BotonCalmo(
                    texto = "Pegar en nota abierta",
                    fondo = c.accentSoft,
                    textoColor = c.accent,
                    peso = FontWeight.Medium,
                    onClick = onPegarEnNota,
                )
                BotonCalmo(
                    texto = "Enviar lo copiado",
                    fondo = c.paperAlt,
                    textoColor = c.ink,
                    peso = FontWeight.Normal,
                    onClick = onEnviarCopiado,
                )
            }
        }

        // --- Tarjeta Lápiz Activo (Honor Choice Pencil calibrado + universal Android) ---
        TarjetaSync {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextoCalmo(
                    texto = "Lápiz activo · Honor Choice Pencil",
                    estilo = TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.SemiBold),
                )
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(c.verdeFondo)
                        .padding(horizontal = 9.dp, vertical = 3.dp),
                ) {
                    TextoCalmo(
                        texto = "Calibrado · 246 Hz",
                        estilo = TipografiaPapelCalmo.badge10(c.verdeOk),
                    )
                }
            }
            TextoCalmo(
                texto = "Rechazo de palma estricto activado (solo lápiz escribe · dedos navegan). Curva calibrada (4,096 niveles, inclinación 81.5°) y doble toque / botón configurables.",
                estilo = TipografiaPapelCalmo.subtitulo11(c.muted).copy(lineHeight = 16.sp),
            )

            // Selector acción doble toque / botón del lápiz (`F3.1`)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TextoCalmo(
                    texto = "Doble toque / botón físico del lápiz",
                    estilo = TipografiaPapelCalmo.subtitulo11(c.muted, FontWeight.Medium),
                )
                ControlSegmentadoApple(
                    opciones = AccionBotonLapiz.entries.map { it to it.etiqueta },
                    seleccionada = estado.accionBotonLapiz,
                    onSeleccionar = onCambiarAccionBotonLapiz,
                )
            }

            // Selector «punta quieta» (350 / 460 / 700 ms)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TextoCalmo(
                    texto = "Tiempo de «punta quieta» para invocar barra",
                    estilo = TipografiaPapelCalmo.subtitulo11(c.muted, FontWeight.Medium),
                )
                ControlSegmentadoApple(
                    opciones = listOf(350 to "350 ms", 460 to "460 ms", 700 to "700 ms"),
                    seleccionada = estado.puntaQuietaMs,
                    onSeleccionar = onCambiarPuntaQuieta,
                )
            }

            // Toggle opcional touchDrawing (desactivado por defecto por rechazo de palma estricto)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(c.paperAlt)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { onCambiarTouchDrawing(!estado.touchDrawing) },
                    )
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    TextoCalmo(
                        texto = "Escribir con el dedo (sin lápiz)",
                        estilo = TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.Medium),
                    )
                    TextoCalmo(
                        texto = if (estado.touchDrawing) {
                            "1 dedo escribe · 2 dedos navegan y hacen zoom"
                        } else {
                            "Desactivado · Solo el lápiz escribe (rechazo de palma)"
                        },
                        estilo = TipografiaPapelCalmo.subtitulo11(c.muted),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Row(
                    modifier = Modifier
                        .size(width = 32.dp, height = 18.dp)
                        .clip(CircleShape)
                        .background(if (estado.touchDrawing) c.accent else c.border)
                        .padding(2.dp),
                    horizontalArrangement = if (estado.touchDrawing) Arrangement.End else Arrangement.Start,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(Color.White),
                    )
                }
            }

            // Selector de apariencia (Papel Cálido / Noche Mate / Sistema)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TextoCalmo(
                    texto = "Apariencia «Papel Calmo»",
                    estilo = TipografiaPapelCalmo.subtitulo11(c.muted, FontWeight.Medium),
                )
                ControlSegmentadoApple(
                    opciones = ModoTema.entries.map { it to it.etiqueta },
                    seleccionada = estado.modoTema,
                    onSeleccionar = onCambiarTema,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BotonCalmo(
                    texto = "Diagnóstico del lápiz (MotionEvent / KeyEvent)",
                    fondo = c.accentSoft,
                    textoColor = c.accent,
                    peso = FontWeight.Medium,
                    onClick = onAbrirDiagnostico,
                )
            }
        }

        // --- Tarjeta Actualizaciones de la app vía Google Drive (`Apuntes/app/actualizaciones.json`) ---
        TarjetaSync {
            val pkg = estado.actualizacionDisponible
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextoCalmo(
                    texto = "ACTUALIZACIONES DE LA APP",
                    estilo = TipografiaPapelCalmo.etiquetaSeccion10(c.muted).copy(fontSize = 11.sp),
                )
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (pkg != null) c.accentSoft else c.paperAlt)
                        .padding(horizontal = 9.dp, vertical = 3.dp),
                ) {
                    TextoCalmo(
                        texto = if (pkg != null) "v${pkg.versionName} lista" else "v${estado.versionInstalada.ifBlank { "1.0.2" }}",
                        estilo = TipografiaPapelCalmo.badge10(if (pkg != null) c.accent else c.muted),
                    )
                }
            }
            if (pkg != null) {
                val tamTxt = com.conexion.apuntes.datos.ManifiestoActualizaciones.formatearTamanoMb(pkg.bytes)
                TextoCalmo(
                    texto = buildString {
                        append("Nueva versión v${pkg.versionName}")
                        if (tamTxt.isNotBlank()) append(" ($tamTxt)")
                        if (pkg.notas.isNotBlank()) append(" — ${pkg.notas}")
                    },
                    estilo = TipografiaPapelCalmo.cuerpo12(c.ink),
                )
                if (estado.textoProgresoActualizacion.isNotBlank()) {
                    TextoCalmo(
                        texto = estado.textoProgresoActualizacion,
                        estilo = TipografiaPapelCalmo.subtitulo11(c.muted),
                    )
                }
                if (estado.descargandoActualizacion) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(c.border),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(estado.progresoActualizacion.coerceIn(0.05f, 1f))
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(c.accent),
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BotonCalmo(
                        texto = when {
                            estado.descargandoActualizacion -> "Descargando…"
                            estado.apkActualizacionListo -> "Instalar v${pkg.versionName}"
                            else -> "Descargar y actualizar"
                        },
                        fondo = if (estado.descargandoActualizacion) c.accent.copy(alpha = 0.55f) else c.accent,
                        textoColor = Color.White,
                        peso = FontWeight.SemiBold,
                        onClick = { if (!estado.descargandoActualizacion) onInstalarActualizacion() },
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextoCalmo(
                        texto = if (estado.buscandoActualizacion) {
                            "Buscando en Google Drive…"
                        } else {
                            "Vía Apuntes/app en Google Drive (sin USB)"
                        },
                        estilo = TipografiaPapelCalmo.subtitulo11(c.muted),
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(10.dp))
                    BotonCalmo(
                        texto = "Buscar",
                        fondo = c.accentSoft,
                        textoColor = c.accent,
                        peso = FontWeight.Medium,
                        onClick = onBuscarActualizacion,
                    )
                }
            }
        }
    }
}

@Composable
private fun TarjetaSync(
    modifier: Modifier = Modifier,
    contenido: @Composable () -> Unit,
) {
    val c = LocalPapelCalmo.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(c.card)
            .border(1.dp, c.border, RoundedCornerShape(16.dp))
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        contenido()
    }
}

@Composable
private fun FilaDestino(
    icono: androidx.compose.ui.graphics.vector.ImageVector,
    tintIcono: Color,
    titulo: String,
    subtitulo: String,
    badge: String,
    tipoBadge: EstadoBadgeDestino,
    onClick: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    val interaccion = remember { MutableInteractionSource() }
    val (bgBadge, fgBadge) = coloresBadge(tipoBadge, c)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .applePressScale(interaccion)
            .clip(RoundedCornerShape(12.dp))
            .background(c.paperAlt)
            .clickable(
                interactionSource = interaccion,
                indication = null,
                onClick = onClick,
            )
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f),
        ) {
            IconoCalmo(icono, tint = tintIcono, tamano = 18.dp)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                TextoCalmo(
                    texto = titulo,
                    estilo = TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.SemiBold),
                    maxLines = 1,
                )
                TextoCalmo(
                    texto = subtitulo,
                    estilo = TipografiaPapelCalmo.subtitulo11(c.muted),
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(bgBadge)
                .padding(horizontal = 10.dp, vertical = 4.dp),
        ) {
            TextoCalmo(
                texto = badge,
                estilo = TipografiaPapelCalmo.badge10(fgBadge),
                maxLines = 1,
            )
        }
    }
}

private fun coloresBadge(tipo: EstadoBadgeDestino, c: ColoresPapelCalmo): Pair<Color, Color> =
    when (tipo) {
        EstadoBadgeDestino.OK -> c.verdeFondo to c.verdeOk
        EstadoBadgeDestino.COLA -> c.naranjaFondo to c.naranjaCola
        EstadoBadgeDestino.ALERTA -> c.peligroSuave to c.peligro
        EstadoBadgeDestino.INACTIVO -> c.rowHover to c.muted
    }

@Composable
private fun BotonCalmo(
    texto: String,
    fondo: Color,
    textoColor: Color,
    peso: FontWeight = FontWeight.Medium,
    onClick: () -> Unit,
) {
    val interaccion = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .applePressScale(interaccion)
            .clip(RoundedCornerShape(12.dp))
            .background(fondo)
            .clickable(
                interactionSource = interaccion,
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        TextoCalmo(
            texto = texto,
            estilo = TipografiaPapelCalmo.cuerpo12(textoColor, peso),
            maxLines = 1,
        )
    }
}

@Composable
private fun <T> ControlSegmentadoApple(
    opciones: List<Pair<T, String>>,
    seleccionada: T,
    onSeleccionar: (T) -> Unit,
) {
    val c = LocalPapelCalmo.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(c.rowHover)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for ((valor, etiqueta) in opciones) {
            val activa = valor == seleccionada
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (activa) c.card else Color.Transparent)
                    .clickable { onSeleccionar(valor) }
                    .padding(vertical = 8.dp, horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                TextoCalmo(
                    texto = etiqueta,
                    estilo = TipografiaPapelCalmo.subtitulo11(
                        color = if (activa) c.ink else c.muted,
                        peso = if (activa) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun BannerEstadoSuave(mensaje: String, onCerrar: () -> Unit) {
    val c = LocalPapelCalmo.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(c.card)
            .border(1.dp, c.border, RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        TextoCalmo(
            texto = mensaje,
            estilo = TipografiaPapelCalmo.cuerpo12(c.ink),
            modifier = Modifier.weight(1f),
            maxLines = 3,
        )
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(CircleShape)
                .clickable(onClick = onCerrar),
            contentAlignment = Alignment.Center,
        ) {
            IconoCalmo(IconosPapelCalmo.Close, tint = c.muted, tamano = 12.dp)
        }
    }
}

@Composable
private fun BannerUltimoFallo(
    fallo: String,
    onCopiar: () -> Unit,
    onBorrar: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(c.card)
            .border(1.dp, c.peligro.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TextoCalmo(
            texto = "ÚLTIMO FALLO REGISTRADO",
            estilo = TipografiaPapelCalmo.etiquetaSeccion10(c.peligro),
        )
        TextoCalmo(
            texto = if (fallo.length > 600) fallo.substring(0, 600) + "…" else fallo,
            estilo = TipografiaPapelCalmo.subtitulo11(c.ink),
            maxLines = 6,
            overflow = TextOverflow.Ellipsis,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BotonCalmo("Copiar el fallo", c.peligroSuave, c.peligro, onClick = onCopiar)
            BotonCalmo("Borrarlo", c.paperAlt, c.ink, FontWeight.Normal, onClick = onBorrar)
        }
    }
}

@Composable
private fun ModalConfigPc(
    hazeState: dev.chrisbanes.haze.HazeState,
    titulo: String,
    direccionInicial: String,
    claveInicial: String,
    sugerencia: String,
    estadoActual: String,
    onGuardarYProbar: (String, String) -> Unit,
    onCerrar: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    var direccion by remember(direccionInicial) { mutableStateOf(direccionInicial) }
    var clave by remember(claveInicial) { mutableStateOf(claveInicial) }

    Column(
        modifier = Modifier
            .padding(24.dp)
            .widthIn(max = 440.dp)
            .fillMaxWidth()
            .appleGlass(hazeState, RoundedCornerShape(20.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextoCalmo(titulo, TipografiaPapelCalmo.titulo14(c.ink))
            Box(
                modifier = Modifier.size(28.dp).clip(CircleShape).clickable(onClick = onCerrar),
                contentAlignment = Alignment.Center,
            ) {
                IconoCalmo(IconosPapelCalmo.Close, tint = c.muted, tamano = 13.dp)
            }
        }

        CampoTextoCalmo(
            etiqueta = "Dirección IP y puerto",
            valor = direccion,
            placeholder = "192.168.1.50:8787",
            onCambio = { direccion = it },
        )
        TextoCalmo(
            texto = "Sugerencia de esta red: $sugerencia · Déjalo vacío para desactivar.",
            estilo = TipografiaPapelCalmo.subtitulo11(c.muted),
        )

        CampoTextoCalmo(
            etiqueta = "Clave de las PC (conexion.toml)",
            valor = clave,
            placeholder = "abcde-12345",
            onCambio = { clave = it },
        )

        if (estadoActual.isNotBlank()) {
            TextoCalmo(
                texto = estadoActual,
                estilo = TipografiaPapelCalmo.subtitulo11(c.muted),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BotonCalmo("Cerrar", c.rowHover, c.ink, FontWeight.Normal, onClick = onCerrar)
            Spacer(Modifier.width(8.dp))
            BotonCalmo(
                texto = "Guardar y probar",
                fondo = c.accent,
                textoColor = Color.White,
                onClick = { onGuardarYProbar(direccion, clave) },
            )
        }
    }
}

@Composable
private fun ModalClavePc(
    hazeState: dev.chrisbanes.haze.HazeState,
    claveInicial: String,
    onGuardar: (String) -> Unit,
    onCerrar: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    var clave by remember(claveInicial) { mutableStateOf(claveInicial) }

    Column(
        modifier = Modifier
            .padding(24.dp)
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .appleGlass(hazeState, RoundedCornerShape(20.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TextoCalmo("Clave de las PC", TipografiaPapelCalmo.titulo14(c.ink))
        TextoCalmo(
            texto = "Es la misma clave que aparece en conexion.toml y en la barra inferior de Apuntes en Windows.",
            estilo = TipografiaPapelCalmo.subtitulo11(c.muted),
        )
        CampoTextoCalmo(
            etiqueta = "Clave",
            valor = clave,
            placeholder = "abcde-12345",
            onCambio = { clave = it },
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            BotonCalmo("Cancelar", c.rowHover, c.ink, FontWeight.Normal, onClick = onCerrar)
            Spacer(Modifier.width(8.dp))
            BotonCalmo("Guardar clave", c.accent, Color.White, onClick = { onGuardar(clave) })
        }
    }
}

@Composable
private fun ModalConfigDrive(
    hazeState: dev.chrisbanes.haze.HazeState,
    estado: EstadoTransferenciaUi,
    onGuardarJson: (String) -> Unit,
    onConectar: () -> Unit,
    onDesconectar: () -> Unit,
    onCerrar: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    var jsonOauth by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .padding(24.dp)
            .widthIn(max = 480.dp)
            .fillMaxWidth()
            .appleGlass(hazeState, RoundedCornerShape(20.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextoCalmo("Google Drive (directo · PATCH)", TipografiaPapelCalmo.titulo14(c.ink))
            Box(
                modifier = Modifier.size(28.dp).clip(CircleShape).clickable(onClick = onCerrar),
                contentAlignment = Alignment.Center,
            ) {
                IconoCalmo(IconosPapelCalmo.Close, tint = c.muted, tamano = 13.dp)
            }
        }

        TextoCalmo(
            texto = estado.driveSubtitulo,
            estilo = TipografiaPapelCalmo.cuerpo12(c.muted),
        )

        CampoTextoCalmo(
            etiqueta = "Cliente OAuth (.json de Google Cloud)",
            valor = jsonOauth,
            placeholder = "Pega aquí el contenido completo del archivo .json…",
            multilinea = true,
            onCambio = { jsonOauth = it },
        )

        if (estado.driveMensaje.isNotBlank()) {
            TextoCalmo(
                texto = estado.driveMensaje,
                estilo = TipografiaPapelCalmo.subtitulo11(c.accent, FontWeight.Medium),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BotonCalmo(
                texto = "Guardar JSON",
                fondo = c.paperAlt,
                textoColor = c.ink,
                onClick = { onGuardarJson(jsonOauth) },
            )
            BotonCalmo(
                texto = if (estado.driveConectando) "Esperando…" else "Conectar con Google",
                fondo = c.accent,
                textoColor = Color.White,
                onClick = onConectar,
            )
            if (estado.driveAutorizado || estado.driveConfigurado) {
                BotonCalmo(
                    texto = "Desconectar",
                    fondo = c.peligroSuave,
                    textoColor = c.peligro,
                    onClick = onDesconectar,
                )
            }
        }
    }
}

@Composable
private fun CampoTextoCalmo(
    etiqueta: String,
    valor: String,
    placeholder: String,
    multilinea: Boolean = false,
    onCambio: (String) -> Unit,
) {
    val c = LocalPapelCalmo.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        TextoCalmo(etiqueta, TipografiaPapelCalmo.subtitulo11(c.muted, FontWeight.Medium))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = if (multilinea) 84.dp else 40.dp, max = if (multilinea) 140.dp else 44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(c.paperAlt)
                .border(1.dp, c.border, RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            contentAlignment = if (multilinea) Alignment.TopStart else Alignment.CenterStart,
        ) {
            if (valor.isEmpty()) {
                TextoCalmo(
                    texto = placeholder,
                    estilo = TipografiaPapelCalmo.cuerpo12(c.muted.copy(alpha = 0.7f)),
                    maxLines = if (multilinea) 3 else 1,
                )
            }
            BasicTextField(
                value = valor,
                onValueChange = onCambio,
                singleLine = !multilinea,
                textStyle = TipografiaPapelCalmo.cuerpo12(c.ink),
                cursorBrush = SolidColor(c.accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
