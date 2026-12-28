package com.conexion.apuntes.ui.tema

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

/**
 * Tokens visuales exactos 1:1 del sistema de diseño «Papel Calmo»
 * (diseno/ESPECIFICACION_DISENO.md y diseno/maqueta_papel_calmo.html).
 *
 * PROHIBIDO introducir blanco puro (#FFFFFF) o negro absoluto (#000000) como
 * superficies de fondo, ni sustituir estos tokens por colores Material 3.
 */
@Immutable
data class ColoresPapelCalmo(
    val esOscuro: Boolean,
    val desk: Color,
    val paper: Color,
    val paperAlt: Color,
    val grid: Color,
    val margin: Color,
    val ink: Color,
    val muted: Color,
    val sidebar: Color,
    val card: Color,
    val rowHover: Color,
    val border: Color,
    val accent: Color,
    val accentSoft: Color,
    val glassBg: Color,
    val glassBorder: Color,
    val glassHighlight: Color,
    val rulerFill: Color,
    val rulerStroke: Color,
    val coloresRapidos: List<Color>,
    val sombraGlassSpot: Color,
    val sombraPapelSpot: Color,
    val peligro: Color,
    val peligroSuave: Color,
) {
    val verdeOk: Color get() = Color(0xFF2E9E6B)
    val verdePunto: Color get() = Color(0xFF30A46C)
    val verdeFondo: Color get() = Color(0x242E9E6B)
    val naranjaCola: Color get() = Color(0xFFD97736)
    val naranjaFondo: Color get() = Color(0x24D97736)
}

val PapelCalidoLight = ColoresPapelCalmo(
    esOscuro = false,
    desk = Color(0xFFEBE8E1),
    paper = Color(0xFFFAF8F4),
    paperAlt = Color(0xFFF3EFE7),
    grid = Color(0xFFE4E0D8),
    margin = Color(0xFFE5B5B5),
    ink = Color(0xFF1D1F24),
    muted = Color(0xFF73767C),
    sidebar = Color(0xFFF4F2EC),
    card = Color(0xFFFCFBF8),
    rowHover = Color(0x0C1D1F24),
    border = Color(0x171D1F24),
    accent = Color(0xFF007AFF),
    accentSoft = Color(0x1C007AFF),
    glassBg = Color(0xCCFFFEFC),
    glassBorder = Color(0x161C1E22),
    glassHighlight = Color(0xBFFFFFFF),
    rulerFill = Color(0xC7FCFAF6),
    rulerStroke = Color(0x421D1F24),
    coloresRapidos = listOf(
        Color(0xFF1D1F24),
        Color(0xFF007AFF),
        Color(0xFFD9383A),
        Color(0xFF2A8C55),
    ),
    sombraGlassSpot = Color(0x1F14120F),
    sombraPapelSpot = Color(0x171E1B16),
    peligro = Color(0xFFC0392B),
    peligroSuave = Color(0x1CC0392B),
)

val NocheMateDark = ColoresPapelCalmo(
    esOscuro = true,
    desk = Color(0xFF111214),
    paper = Color(0xFF1B1C20),
    paperAlt = Color(0xFF23252B),
    grid = Color(0xFF282B32),
    margin = Color(0xFF543539),
    ink = Color(0xFFEAE8E3),
    muted = Color(0xFF8E929B),
    sidebar = Color(0xFF16171B),
    card = Color(0xFF212328),
    rowHover = Color(0x0FFFFFFF),
    border = Color(0x17FFFFFF),
    accent = Color(0xFF5AA9FF),
    accentSoft = Color(0x295AA9FF),
    glassBg = Color(0xD1222429),
    glassBorder = Color(0x1AFFFFFF),
    glassHighlight = Color(0x0FFFFFFF),
    rulerFill = Color(0xC72A2D34),
    rulerStroke = Color(0x4DEAE8E3),
    coloresRapidos = listOf(
        Color(0xFFEAE8E3),
        Color(0xFF5AA9FF),
        Color(0xFFFF6961),
        Color(0xFF65C486),
    ),
    sombraGlassSpot = Color(0x9E000000),
    sombraPapelSpot = Color(0x8C000000),
    peligro = Color(0xFFFF6961),
    peligroSuave = Color(0x26FF6961),
)

enum class ModoTema(val codigo: String, val etiqueta: String) {
    PAPEL_CALIDO("light", "Papel Cálido"),
    NOCHE_MATE("dark", "Noche Mate"),
    SISTEMA("system", "Sistema");

    companion object {
        fun desdeCodigo(codigo: String?): ModoTema =
            entries.firstOrNull { it.codigo == codigo } ?: PAPEL_CALIDO
    }
}

val LocalPapelCalmo = staticCompositionLocalOf { PapelCalidoLight }

/** Curva Apple Spring exacta de la especificación (0.22, 1, 0.36, 1). */
val AppleSpringEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/** Aparición de barra invocada al mantener la punta quieta (200 ms, scale 0.92 -> 1, +5dp -> 0). */
@Composable
fun bloomIn(durationMillis: Int = 200): EnterTransition {
    val offsetPx = with(LocalDensity.current) { 5.dp.roundToPx() }
    return fadeIn(animationSpec = tween(durationMillis, easing = AppleSpringEasing)) +
        scaleIn(
            initialScale = 0.92f,
            animationSpec = tween(durationMillis, easing = AppleSpringEasing),
        ) +
        slideInVertically(
            initialOffsetY = { offsetPx },
            animationSpec = tween(durationMillis, easing = AppleSpringEasing),
        )
}

@Composable
fun bloomOut(durationMillis: Int = 150): ExitTransition {
    val offsetPx = with(LocalDensity.current) { 4.dp.roundToPx() }
    return fadeOut(animationSpec = tween(durationMillis, easing = AppleSpringEasing)) +
        scaleOut(
            targetScale = 0.94f,
            animationSpec = tween(durationMillis, easing = AppleSpringEasing),
        ) +
        slideOutVertically(
            targetOffsetY = { offsetPx },
            animationSpec = tween(durationMillis, easing = AppleSpringEasing),
        )
}

/** Apertura de menús y popovers Apple Glass (170 ms, scale 0.95 -> 1, -4dp -> 0). */
@Composable
fun menuIn(
    durationMillis: Int = 170,
    transformOrigin: TransformOrigin = TransformOrigin(0f, 0f),
): EnterTransition {
    val offsetPx = with(LocalDensity.current) { (-4).dp.roundToPx() }
    return fadeIn(animationSpec = tween(durationMillis, easing = AppleSpringEasing)) +
        scaleIn(
            initialScale = 0.95f,
            transformOrigin = transformOrigin,
            animationSpec = tween(durationMillis, easing = AppleSpringEasing),
        ) +
        slideInVertically(
            initialOffsetY = { offsetPx },
            animationSpec = tween(durationMillis, easing = AppleSpringEasing),
        )
}

@Composable
fun menuOut(
    durationMillis: Int = 130,
    transformOrigin: TransformOrigin = TransformOrigin(0f, 0f),
): ExitTransition {
    val offsetPx = with(LocalDensity.current) { (-4).dp.roundToPx() }
    return fadeOut(animationSpec = tween(durationMillis, easing = AppleSpringEasing)) +
        scaleOut(
            targetScale = 0.96f,
            transformOrigin = transformOrigin,
            animationSpec = tween(durationMillis, easing = AppleSpringEasing),
        ) +
        slideOutVertically(
            targetOffsetY = { offsetPx },
            animationSpec = tween(durationMillis, easing = AppleSpringEasing),
        )
}

/** Escala sutil de pulsación (0.92f en 120 ms) equivalente a `.tool-btn:active`. */
fun Modifier.applePressScale(interactionSource: MutableInteractionSource): Modifier = composed {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = tween(durationMillis = 120, easing = AppleSpringEasing),
        label = "applePressScale",
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Tipografía limpia sans-serif Papel Calmo calibrada para Honor Pad 9
 * (12.1", 2560 × 1600 px @ 288 dpi → 1422 × 889 dp, pesos Regular 400 / Medium 500 / SemiBold 600).
 */
object TipografiaPapelCalmo {
    /** Título principal calmado de sección (Biblioteca estilo Papel Calmo / Honor Notes). */
    fun tituloPantalla26(color: Color) = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 26.sp,
        letterSpacing = (-0.5).sp,
        color = color,
    )

    /** Título de cabecera de panel o marca (Sidebar `Apuntes`, cabecera Transferencia). */
    fun tituloSeccion18(color: Color) = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        letterSpacing = (-0.25).sp,
        color = color,
    )

    /** Título de tarjetas destacadas y modales (calibrado a 16 sp para 12.1"). */
    fun titulo14(color: Color) = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        letterSpacing = (-0.16).sp,
        color = color,
    )

    /** Texto principal de filas, buscador, controles y botones (calibrado a 14 sp para 12.1"). */
    fun cuerpo12(color: Color, peso: FontWeight = FontWeight.Normal) = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = peso,
        fontSize = 14.sp,
        color = color,
    )

    /** Metadatos, subtítulos y contador de página (calibrado a 12.5 sp para 12.1"). */
    fun subtitulo11(color: Color, peso: FontWeight = FontWeight.Normal) = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = peso,
        fontSize = 12.5.sp,
        color = color,
    )

    /** Etiquetas de sección en mayúsculas (calibrado a 11 sp para 12.1"). */
    fun etiquetaSeccion10(color: Color) = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
        letterSpacing = 0.7.sp,
        color = color,
    )

    /** Badges de estado y píldoras de formato (calibrado a 11 sp para 12.1"). */
    fun badge10(color: Color, peso: FontWeight = FontWeight.Medium) = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = peso,
        fontSize = 11.sp,
        color = color,
    )
}

/**
 * Atenuado visual de vistas previas (`preview.png`) en Modo Noche Mate:
 * suaviza el brillo de hojas claras sobre tarjetas oscuras sin modificar el archivo guardado.
 */
object AtenuadoMiniaturaNoche {
    fun alfaImagen(esOscuro: Boolean): Float = if (esOscuro) 0.56f else 1.0f
    fun colorVelo(esOscuro: Boolean): Color = if (esOscuro) Color(0x241B1C20) else Color.Transparent
}

/**
 * Colores exactos de materias definidos en diseno/ESPECIFICACION_DISENO.md, con
 * paleta armónica de respaldo para materias nuevas configuradas en conexion.toml.
 */
object ColoresMaterias {
    val Todas = Color(0xFF64748B)

    /** Paleta curada «Papel Calmo» (8 tonos armónicos) para crear nuevas materias. */
    val PaletaCreacion: List<Color> = listOf(
        Color(0xFF007AFF), // Azul Apple
        Color(0xFF7D63D9), // Violeta
        Color(0xFF309C74), // Esmeralda
        Color(0xFFE07A38), // Ámbar
        Color(0xFFC8567D), // Frambuesa
        Color(0xFF4B8FA3), // Petróleo
        Color(0xFFD65A4F), // Terracota
        Color(0xFF7B8F4E), // Oliva
    )

    private val respaldo = PaletaCreacion

    fun colorDe(claveONombre: String, colorPersonalizadoArgb: Int? = null): Color {
        if (colorPersonalizadoArgb != null) return Color(colorPersonalizadoArgb)
        val k = claveONombre.lowercase()
        return when {
            k == "todas" || k == "sin clasificar" || k.isEmpty() -> Todas
            k.contains("calc") || k.contains("cálc") -> Color(0xFF007AFF)
            k.contains("discret") -> Color(0xFF7D63D9)
            k.contains("estad") || k.contains("probab") -> Color(0xFF309C74)
            k.contains("arqui") -> Color(0xFFE07A38)
            k.contains("model") -> Color(0xFFC8567D)
            k.contains("org") || k.contains("sisorg") -> Color(0xFF4B8FA3)
            else -> respaldo[abs(k.hashCode()) % respaldo.size]
        }
    }

    /** Etiqueta corta visual coherente con la sidebar de la Biblioteca. */
    fun etiquetaCorta(nombreCompleto: String, corto: String): String {
        val k = corto.lowercase().ifEmpty { nombreCompleto.lowercase() }
        val nom = nombreCompleto.trim()
        return when {
            k == "todas" -> "Todas"
            k == "sin clasificar" -> "Sin clasificar"
            k == "calc" && (nom.isEmpty() || nom.equals("Cálculo II", ignoreCase = true) || nom.equals("Calculo II", ignoreCase = true)) -> "Cálculo II"
            k == "discretas" && (nom.isEmpty() || nom.equals("Estructuras Discretas", ignoreCase = true)) -> "Discretas"
            k == "estad" && (nom.isEmpty() || nom.startsWith("Estadística", ignoreCase = true) || nom.startsWith("Estadistica", ignoreCase = true)) -> "Estadística"
            k == "arqui" && (nom.isEmpty() || nom.startsWith("Arquitectura", ignoreCase = true)) -> "Arquitectura"
            k == "modelado" && (nom.isEmpty() || nom.startsWith("Modelamiento", ignoreCase = true)) -> "Modelado"
            k == "sisorg" && (nom.isEmpty() || nom.startsWith("Sistemas Organizacionales", ignoreCase = true)) -> "Organizacionales"
            else -> nom.ifBlank { corto }
        }
    }
}

@Composable
fun TemaPapelCalmo(
    oscuro: Boolean,
    content: @Composable () -> Unit,
) {
    val colores = if (oscuro) NocheMateDark else PapelCalidoLight
    CompositionLocalProvider(
        LocalPapelCalmo provides colores,
        content = content,
    )
}

@Composable
fun TextoCalmo(
    texto: String,
    estilo: TextStyle,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    overflow: androidx.compose.ui.text.style.TextOverflow =
        androidx.compose.ui.text.style.TextOverflow.Ellipsis,
) {
    BasicText(
        text = texto,
        style = estilo,
        modifier = modifier,
        maxLines = maxLines,
        overflow = overflow,
    )
}
