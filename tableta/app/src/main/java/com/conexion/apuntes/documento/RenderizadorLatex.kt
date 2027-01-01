package com.conexion.apuntes.documento

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import java.io.ByteArrayOutputStream
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * AST puro JVM de expresiones matemáticas LaTeX (100% offline, sin WebView ni red).
 * Permite previsualizar en vivo incluso fórmulas incompletas mientras el usuario escribe.
 */
sealed interface NodoLatex {
    data class Texto(val valor: String, val italica: Boolean = false, val negrita: Boolean = false, val esOperador: Boolean = false) : NodoLatex
    data class Secuencia(val hijos: List<NodoLatex>) : NodoLatex
    data class Fraccion(val numerador: NodoLatex, val denominador: NodoLatex, val conBarra: Boolean = true) : NodoLatex
    data class Raiz(val radicando: NodoLatex, val indice: NodoLatex? = null) : NodoLatex
    data class Guion(val base: NodoLatex, val sub: NodoLatex?, val sup: NodoLatex?) : NodoLatex
    data class OperadorGrande(val simbolo: String, val inferior: NodoLatex?, val superior: NodoLatex?) : NodoLatex
    data class Matriz(val entorno: String, val filas: List<List<NodoLatex>>) : NodoLatex
    data class Acento(val tipo: String, val base: NodoLatex) : NodoLatex
    data class Delimitado(val izquierda: String, val derecha: String, val contenido: NodoLatex) : NodoLatex
    data class Espacio(val em: Float) : NodoLatex
    data class Binomio(val superior: NodoLatex, val inferior: NodoLatex) : NodoLatex
}

/**
 * Parser recursivo descendente puro Kotlin JVM para un subconjunto amplio de LaTeX matemático
 * (álgebra, cálculo, física, matrices, casos, letras griegas, operadores grandes y acentos).
 * Tolera llaves sin cerrar o barras finales `\` sin lanzar excepciones.
 */
object ParserLatexPuro {

    val SIMBOLOS_GRIEGOS: Map<String, String> = mapOf(
        "alpha" to "α", "beta" to "β", "gamma" to "γ", "delta" to "δ",
        "epsilon" to "ϵ", "varepsilon" to "ε", "zeta" to "ζ", "eta" to "η",
        "theta" to "θ", "vartheta" to "ϑ", "iota" to "ι", "kappa" to "κ",
        "lambda" to "λ", "mu" to "μ", "nu" to "ν", "xi" to "ξ",
        "omicron" to "ο", "pi" to "π", "varpi" to "ϖ", "rho" to "ρ",
        "varrho" to "ϱ", "sigma" to "σ", "varsigma" to "ς", "tau" to "τ",
        "upsilon" to "υ", "phi" to "ϕ", "varphi" to "φ", "chi" to "χ",
        "psi" to "ψ", "omega" to "ω",
        "Gamma" to "Γ", "Delta" to "Δ", "Theta" to "Θ", "Lambda" to "Λ",
        "Xi" to "Ξ", "Pi" to "Π", "Sigma" to "Σ", "Upsilon" to "Υ",
        "Phi" to "Φ", "Psi" to "Ψ", "Omega" to "Ω",
    )

    val SIMBOLOS_OPERADORES: Map<String, String> = mapOf(
        "pm" to "±", "mp" to "∓", "times" to "×", "cdot" to "⋅", "div" to "÷",
        "ast" to "∗", "star" to "⋆", "circ" to "∘", "bullet" to "•",
        "leq" to "≤", "le" to "≤", "geq" to "≥", "ge" to "≥",
        "neq" to "≠", "ne" to "≠", "approx" to "≈", "equiv" to "≡",
        "sim" to "∼", "simeq" to "≃", "cong" to "≅", "propto" to "∝",
        "infty" to "∞", "partial" to "∂", "nabla" to "∇", "forall" to "∀",
        "exists" to "∃", "nexists" to "∄", "neg" to "¬", "lnot" to "¬",
        "in" to "∈", "notin" to "∉", "ni" to "∋", "subset" to "⊂",
        "subseteq" to "⊆", "supset" to "⊃", "supseteq" to "⊇",
        "cup" to "∪", "cap" to "∩", "emptyset" to "∅", "varnothing" to "∅",
        "setminus" to "∖", "land" to "∧", "wedge" to "∧", "lor" to "∨", "vee" to "∨",
        "to" to "→", "rightarrow" to "→", "leftarrow" to "←", "gets" to "←",
        "leftrightarrow" to "↔", "Rightarrow" to "⇒", "Leftarrow" to "⇐",
        "Leftrightarrow" to "⇔", "mapsto" to "↦", "implies" to "⟹", "iff" to "⟺",
        "uparrow" to "↑", "downarrow" to "↓",
        "ldots" to "…", "dots" to "…", "cdots" to "⋯", "vdots" to "⋮", "ddots" to "⋱",
        "perp" to "⊥", "parallel" to "∥", "angle" to "∠", "degree" to "°",
        "ell" to "ℓ", "hbar" to "ℏ", "Re" to "ℜ", "Im" to "ℑ", "aleph" to "ℵ",
        "therefore" to "∴", "because" to "∵", "mid" to "∣", "lvert" to "|", "rvert" to "|",
        "lVert" to "‖", "rVert" to "‖", "langle" to "⟨", "rangle" to "⟩",
        "lfloor" to "⌊", "rfloor" to "⌋", "lceil" to "⌈", "rceil" to "⌉",
        "prime" to "′", "quad" to " ",
    )

    val OPERADORES_GRANDES: Map<String, String> = mapOf(
        "int" to "∫", "iint" to "∬", "iiint" to "∭", "oint" to "∮",
        "sum" to "∑", "prod" to "∏", "coprod" to "∐",
        "lim" to "lim", "bigcup" to "⋃", "bigcap" to "⋂",
        "limsup" to "lim sup", "liminf" to "lim inf",
        "max" to "max", "min" to "min", "sup" to "sup", "inf" to "inf",
    )

    val FUNCIONES_RECTAS: Set<String> = setOf(
        "sin", "cos", "tan", "cot", "sec", "csc",
        "arcsin", "arccos", "arctan", "sinh", "cosh", "tanh",
        "ln", "log", "exp", "det", "dim", "ker", "deg", "gcd",
        "mod", "bmod", "pmod", "arg", "sgn", "sen", "tg", "ctg",
    )

    val BLACKBOARD_BOLD: Map<Char, String> = mapOf(
        'R' to "ℝ", 'N' to "ℕ", 'Z' to "ℤ", 'Q' to "ℚ", 'C' to "ℂ",
        'P' to "ℙ", 'E' to "𝔼", 'F' to "𝔽", 'H' to "ℍ", 'K' to "𝕂",
    )

    private val ACENTOS: Set<String> = setOf(
        "vec", "hat", "widehat", "bar", "overline", "underline", "dot", "ddot", "tilde", "widetilde",
    )

    fun parsear(entrada: String): NodoLatex {
        val lector = Lector(entrada)
        return leerSecuencia(lector, detenerEn = emptySet())
    }

    private class Lector(val s: String) {
        var pos: Int = 0
        val fin: Boolean get() = pos >= s.length

        fun mirar(): Char? = if (pos < s.length) s[pos] else null
        fun consumir(): Char = s[pos++]

        fun saltarEspacios() {
            while (pos < s.length && s[pos].isWhitespace()) pos++
        }

        fun empiezaCon(prefijo: String): Boolean = s.startsWith(prefijo, pos)

        fun leerNombreComando(): String {
            if (fin) return ""
            val primero = s[pos]
            if (!primero.isLetter()) {
                pos++
                return primero.toString()
            }
            val ini = pos
            while (pos < s.length && s[pos].isLetter()) pos++
            return s.substring(ini, pos)
        }

        fun leerTextoLlaves(): String {
            saltarEspacios()
            if (mirar() != '{') {
                return if (!fin) consumir().toString() else ""
            }
            consumir() // {
            val sb = StringBuilder()
            var prof = 1
            while (!fin && prof > 0) {
                val ch = consumir()
                when (ch) {
                    '{' -> {
                        prof++
                        sb.append(ch)
                    }
                    '}' -> {
                        prof--
                        if (prof > 0) sb.append(ch)
                    }
                    '\\' -> {
                        if (!fin) {
                            val sig = consumir()
                            sb.append(sig)
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            return sb.toString()
        }
    }

    private fun leerSecuencia(l: Lector, detenerEn: Set<String>): NodoLatex {
        val hijos = ArrayList<NodoLatex>()
        while (!l.fin) {
            l.saltarEspacios()
            if (l.fin) break

            val ch = l.mirar() ?: break
            if (ch == '}' && "}" in detenerEn) break
            if (ch == ']' && "]" in detenerEn) break
            if (ch == '&' && "&" in detenerEn) break
            if (ch == '\\') {
                if (l.empiezaCon("\\\\") && "\\\\" in detenerEn) break
                if (l.empiezaCon("\\end") && "\\end" in detenerEn) break
                if (l.empiezaCon("\\right") && "\\right" in detenerEn) break
            }

            if (ch == '_' || ch == '^') {
                // Guión huérfano al inicio de secuencia: anclar a espacio vacío
                val base = if (hijos.isNotEmpty()) hijos.removeAt(hijos.lastIndex) else NodoLatex.Texto("")
                hijos.add(leerGuiones(l, base))
                continue
            }

            val atomo = leerAtomo(l)
            val conGuion = if (!l.fin) {
                l.saltarEspacios()
                val sig = l.mirar()
                if (sig == '_' || sig == '^') {
                    leerGuiones(l, atomo)
                } else {
                    atomo
                }
            } else {
                atomo
            }
            hijos.add(conGuion)
        }
        return when (hijos.size) {
            0 -> NodoLatex.Texto("")
            1 -> hijos[0]
            else -> NodoLatex.Secuencia(hijos)
        }
    }

    private fun leerGuiones(l: Lector, base: NodoLatex): NodoLatex {
        var sub: NodoLatex? = null
        var sup: NodoLatex? = null
        while (!l.fin) {
            l.saltarEspacios()
            val sig = l.mirar()
            if (sig == '_') {
                l.consumir()
                sub = leerArgumento(l)
            } else if (sig == '^') {
                l.consumir()
                sup = leerArgumento(l)
            } else {
                break
            }
        }
        return if (base is NodoLatex.OperadorGrande) {
            base.copy(inferior = sub ?: base.inferior, superior = sup ?: base.superior)
        } else {
            NodoLatex.Guion(base, sub, sup)
        }
    }

    private fun leerArgumento(l: Lector): NodoLatex {
        l.saltarEspacios()
        if (l.fin) return NodoLatex.Texto("")
        return if (l.mirar() == '{') {
            l.consumir()
            val n = leerSecuencia(l, detenerEn = setOf("}"))
            if (l.mirar() == '}') l.consumir()
            n
        } else {
            leerAtomo(l)
        }
    }

    private fun leerArgumentoOpcional(l: Lector): NodoLatex? {
        l.saltarEspacios()
        if (l.mirar() != '[') return null
        l.consumir()
        val n = leerSecuencia(l, detenerEn = setOf("]"))
        if (l.mirar() == ']') l.consumir()
        return n
    }

    private fun leerAtomo(l: Lector): NodoLatex {
        l.saltarEspacios()
        if (l.fin) return NodoLatex.Texto("")
        val ch = l.mirar() ?: return NodoLatex.Texto("")

        return when {
            ch == '{' -> {
                l.consumir()
                val n = leerSecuencia(l, detenerEn = setOf("}"))
                if (l.mirar() == '}') l.consumir()
                n
            }

            ch == '}' -> {
                l.consumir()
                NodoLatex.Texto("")
            }

            ch == '\\' -> {
                l.consumir()
                if (l.fin) return NodoLatex.Texto("")
                val cmd = l.leerNombreComando()
                leerComando(l, cmd)
            }

            ch.isDigit() -> {
                val ini = l.pos
                while (!l.fin && (l.s[l.pos].isDigit() || l.s[l.pos] == '.')) l.pos++
                NodoLatex.Texto(l.s.substring(ini, l.pos), italica = false)
            }

            ch.isLetter() -> {
                l.consumir()
                NodoLatex.Texto(ch.toString(), italica = true)
            }

            ch == '-' -> {
                l.consumir()
                NodoLatex.Texto("−", esOperador = true)
            }

            ch in "+=<>*/(),.;:!|[]" -> {
                l.consumir()
                NodoLatex.Texto(ch.toString(), esOperador = ch in "+=<>*")
            }

            else -> {
                l.consumir()
                NodoLatex.Texto(ch.toString(), italica = false)
            }
        }
    }

    private fun leerComando(l: Lector, cmd: String): NodoLatex {
        return when (cmd) {
            "frac", "dfrac", "tfrac", "cfrac" -> {
                val num = leerArgumento(l)
                val den = leerArgumento(l)
                NodoLatex.Fraccion(num, den, conBarra = true)
            }

            "binom", "dbinom", "tbinom" -> {
                val sup = leerArgumento(l)
                val inf = leerArgumento(l)
                NodoLatex.Binomio(sup, inf)
            }

            "sqrt" -> {
                val indice = leerArgumentoOpcional(l)
                val rad = leerArgumento(l)
                NodoLatex.Raiz(rad, indice)
            }

            "left" -> {
                val izq = leerDelimitador(l)
                val contenido = leerSecuencia(l, detenerEn = setOf("\\right"))
                val der = if (l.empiezaCon("\\right")) {
                    l.pos += 6
                    leerDelimitador(l)
                } else {
                    ""
                }
                NodoLatex.Delimitado(izq, der, contenido)
            }

            "right" -> {
                val _d = leerDelimitador(l)
                NodoLatex.Texto(_d)
            }

            "begin" -> {
                val entorno = l.leerTextoLlaves().trim()
                leerEntorno(l, entorno)
            }

            "text", "mathrm", "operatorname" -> {
                val txt = l.leerTextoLlaves()
                NodoLatex.Texto(txt, italica = false)
            }

            "mathbf", "boldsymbol", "bm" -> {
                val arg = leerArgumento(l)
                aplicarEstilo(arg, negrita = true, italica = false)
            }

            "mathit" -> {
                val arg = leerArgumento(l)
                aplicarEstilo(arg, negrita = false, italica = true)
            }

            "mathbb" -> {
                val txt = l.leerTextoLlaves()
                val mapped = buildString {
                    for (ch in txt) append(BLACKBOARD_BOLD[ch] ?: ch.toString())
                }
                NodoLatex.Texto(mapped, italica = false)
            }

            "limits", "nolimits", "displaystyle", "textstyle", "scriptstyle", "Big", "big", "Bigg", "bigg" ->
                NodoLatex.Espacio(0f)

            "," -> NodoLatex.Espacio(0.18f)
            ";" -> NodoLatex.Espacio(0.28f)
            ":" -> NodoLatex.Espacio(0.22f)
            " " -> NodoLatex.Espacio(0.28f)
            "!" -> NodoLatex.Espacio(-0.10f)
            "quad" -> NodoLatex.Espacio(0.95f)
            "qquad" -> NodoLatex.Espacio(1.9f)
            "{" -> NodoLatex.Texto("{")
            "}" -> NodoLatex.Texto("}")
            "%" -> NodoLatex.Texto("%")
            "&" -> NodoLatex.Texto("&")
            "_" -> NodoLatex.Texto("_")
            "$" -> NodoLatex.Texto("$")
            "#" -> NodoLatex.Texto("#")

            in ACENTOS -> {
                val base = leerArgumento(l)
                NodoLatex.Acento(cmd, base)
            }

            in OPERADORES_GRANDES -> {
                NodoLatex.OperadorGrande(OPERADORES_GRANDES[cmd] ?: cmd, null, null)
            }

            in FUNCIONES_RECTAS -> {
                val nombre = if (cmd == "bmod" || cmd == "pmod") "mod" else cmd
                NodoLatex.Texto(nombre, italica = false)
            }

            in SIMBOLOS_GRIEGOS -> {
                val esMayuscula = cmd.first().isUpperCase()
                NodoLatex.Texto(SIMBOLOS_GRIEGOS[cmd]!!, italica = !esMayuscula)
            }

            in SIMBOLOS_OPERADORES -> {
                NodoLatex.Texto(SIMBOLOS_OPERADORES[cmd]!!, esOperador = cmd in setOf(
                    "pm", "mp", "times", "cdot", "div", "leq", "le", "geq", "ge",
                    "neq", "ne", "approx", "equiv", "sim", "propto", "in", "notin",
                    "subset", "subseteq", "cup", "cap", "to", "rightarrow", "leftarrow",
                    "leftrightarrow", "Rightarrow", "Leftarrow", "Leftrightarrow", "mapsto",
                    "implies", "iff", "land", "lor", "wedge", "vee",
                ))
            }

            else -> NodoLatex.Texto(cmd, italica = false)
        }
    }

    private fun leerDelimitador(l: Lector): String {
        l.saltarEspacios()
        if (l.fin) return ""
        val ch = l.consumir()
        if (ch == '.') return ""
        if (ch == '\\') {
            val cmd = l.leerNombreComando()
            return when (cmd) {
                "{" -> "{"
                "}" -> "}"
                "|", "Vert", "lVert", "rVert" -> "‖"
                "lvert", "rvert" -> "|"
                "langle" -> "⟨"
                "rangle" -> "⟩"
                "lfloor" -> "⌊"
                "rfloor" -> "⌋"
                "lceil" -> "⌈"
                "rceil" -> "⌉"
                else -> cmd
            }
        }
        return ch.toString()
    }

    private fun leerEntorno(l: Lector, entorno: String): NodoLatex {
        val filas = ArrayList<List<NodoLatex>>()
        var filaActual = ArrayList<NodoLatex>()

        while (!l.fin) {
            l.saltarEspacios()
            if (l.empiezaCon("\\end")) {
                l.pos += 4
                l.leerTextoLlaves() // nombre entorno
                break
            }
            val celda = leerSecuencia(l, detenerEn = setOf("&", "\\\\", "\\end"))
            filaActual.add(celda)
            l.saltarEspacios()
            when {
                l.mirar() == '&' -> l.consumir()
                l.empiezaCon("\\\\") -> {
                    l.pos += 2
                    // Saltar espaciado opcional \\[4pt]
                    if (l.mirar() == '[') {
                        while (!l.fin && l.consumir() != ']') { /* ignorar */ }
                    }
                    filas.add(filaActual)
                    filaActual = ArrayList()
                }
                l.empiezaCon("\\end") -> {
                    l.pos += 4
                    l.leerTextoLlaves()
                    break
                }
                else -> break
            }
        }
        if (filaActual.isNotEmpty()) filas.add(filaActual)
        return NodoLatex.Matriz(entorno, filas)
    }

    private fun aplicarEstilo(nodo: NodoLatex, negrita: Boolean, italica: Boolean): NodoLatex = when (nodo) {
        is NodoLatex.Texto -> nodo.copy(negrita = negrita, italica = italica)
        is NodoLatex.Secuencia -> NodoLatex.Secuencia(nodo.hijos.map { aplicarEstilo(it, negrita, italica) })
        else -> nodo
    }
}

/** Resultado del renderizado offline de una fórmula LaTeX listo para `<teximage>` o vista previa. */
data class ResultadoRenderLatex(
    val pngBytes: ByteArray,
    val bitmap: Bitmap,
    val anchoPt: Float,
    val altoPt: Float,
)

/**
 * Motor tipográfico offline Android `Canvas` 2D para fórmulas LaTeX (`F5.1`):
 * renderiza a `~288 DPI` (`escalaDpi = 4.0f`) con fondo transparente y tinta oscura `#1D1F24`
 * (compatible 100% con Xournal++ 1.3.8 en `<teximage>`).
 */
object RenderizadorLatex {

    const val ESCALA_DPI_DEFECTO = 4.0f
    const val COLOR_TINTA_XOPP_ARGB = 0xFF1D1F24.toInt()

    private class Caja(
        val ancho: Float,
        val ascent: Float,
        val descent: Float,
        val dibujar: (Canvas, Float, Float) -> Unit,
    ) {
        val alto: Float get() = ascent + descent
    }

    private val tfNormal: Typeface by lazy { Typeface.create(Typeface.SERIF, Typeface.NORMAL) }
    private val tfItalica: Typeface by lazy { Typeface.create(Typeface.SERIF, Typeface.ITALIC) }
    private val tfNegrita: Typeface by lazy { Typeface.create(Typeface.SERIF, Typeface.BOLD) }
    private val tfNegritaItalica: Typeface by lazy { Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC) }

    fun renderizar(
        latex: String,
        tamanoPt: Float = 16f,
        colorTintaArgb: Int = COLOR_TINTA_XOPP_ARGB,
        escalaDpi: Float = ESCALA_DPI_DEFECTO,
    ): ResultadoRenderLatex {
        val limpio = latex.trim().ifEmpty { " " }
        val ast = ParserLatexPuro.parsear(limpio)
        val tamPx = (tamanoPt.coerceIn(8f, 48f) * escalaDpi)
        val padPx = (4f * escalaDpi)

        val caja = medir(ast, tamPx, colorTintaArgb)
        val anchoPx = max(16, ceil(caja.ancho + padPx * 2f).toInt()).coerceAtMost(2400)
        val altoPx = max(16, ceil(caja.alto + padPx * 2f).toInt()).coerceAtMost(1600)

        val bmp = Bitmap.createBitmap(anchoPx, altoPx, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.TRANSPARENT)
        val canvas = Canvas(bmp)
        caja.dibujar(canvas, padPx, padPx + caja.ascent)

        val baos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, baos)
        return ResultadoRenderLatex(
            pngBytes = baos.toByteArray(),
            bitmap = bmp,
            anchoPt = anchoPx / escalaDpi,
            altoPt = altoPx / escalaDpi,
        )
    }

    private fun crearPaintTexto(tamPx: Float, colorArgb: Int, italica: Boolean, negrita: Boolean): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = colorArgb
            textSize = tamPx
            typeface = when {
                negrita && italica -> tfNegritaItalica
                negrita -> tfNegrita
                italica -> tfItalica
                else -> tfNormal
            }
        }

    private fun crearPaintTrazo(grosor: Float, colorArgb: Int): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorArgb
            style = Paint.Style.STROKE
            strokeWidth = max(1.2f, grosor)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

    private fun medir(nodo: NodoLatex, tamPx: Float, colorArgb: Int): Caja = when (nodo) {
        is NodoLatex.Texto -> medirTexto(nodo, tamPx, colorArgb)
        is NodoLatex.Espacio -> Caja((nodo.em * tamPx).coerceAtLeast(-tamPx * 0.2f), 0f, 0f) { _, _, _ -> }

        is NodoLatex.Secuencia -> {
            val cajas = nodo.hijos.map { medir(it, tamPx, colorArgb) }
            val anchoTotal = cajas.sumOf { it.ancho.toDouble() }.toFloat()
            val maxAsc = cajas.maxOfOrNull { it.ascent } ?: (tamPx * 0.72f)
            val maxDesc = cajas.maxOfOrNull { it.descent } ?: (tamPx * 0.20f)
            Caja(anchoTotal, maxAsc, maxDesc) { canvas, x, baseY ->
                var cx = x
                for (c in cajas) {
                    c.dibujar(canvas, cx, baseY)
                    cx += c.ancho
                }
            }
        }

        is NodoLatex.Fraccion -> {
            val esc = 0.84f
            val cNum = medir(nodo.numerador, tamPx * esc, colorArgb)
            val cDen = medir(nodo.denominador, tamPx * esc, colorArgb)
            val padH = tamPx * 0.14f
            val gap = tamPx * 0.14f
            val anchoBarra = max(cNum.ancho, cDen.ancho) + padH * 2f
            val ejeY = tamPx * 0.28f // altura del centro matemático sobre la línea base
            val grosorBarra = tamPx * 0.055f
            val asc = ejeY + gap + cNum.alto
            val desc = max(0f, gap + cDen.alto - ejeY)
            Caja(anchoBarra + tamPx * 0.12f, asc, desc) { canvas, x, baseY ->
                val xIni = x + tamPx * 0.06f
                val yBarra = baseY - ejeY
                if (nodo.conBarra) {
                    val p = crearPaintTrazo(grosorBarra, colorArgb)
                    canvas.drawLine(xIni, yBarra, xIni + anchoBarra, yBarra, p)
                }
                cNum.dibujar(
                    canvas,
                    xIni + (anchoBarra - cNum.ancho) * 0.5f,
                    yBarra - gap - cNum.descent,
                )
                cDen.dibujar(
                    canvas,
                    xIni + (anchoBarra - cDen.ancho) * 0.5f,
                    yBarra + gap + cDen.ascent,
                )
            }
        }

        is NodoLatex.Binomio -> {
            val inner = medir(NodoLatex.Fraccion(nodo.superior, nodo.inferior, conBarra = false), tamPx, colorArgb)
            medirDelimitado("(", ")", inner, tamPx, colorArgb)
        }

        is NodoLatex.Raiz -> {
            val cRad = medir(nodo.radicando, tamPx, colorArgb)
            val cInd = nodo.indice?.let { medir(it, tamPx * 0.56f, colorArgb) }
            val grosor = tamPx * 0.055f
            val padTop = tamPx * 0.14f
            val padRight = tamPx * 0.10f
            val anchoGancho = tamPx * 0.42f
            val extraIzq = if (cInd != null) max(0f, cInd.ancho - anchoGancho * 0.52f) else 0f
            val asc = cRad.ascent + padTop + (if (cInd != null) max(0f, cInd.alto * 0.35f) else 0f)
            val desc = cRad.descent + tamPx * 0.06f
            val totalW = extraIzq + anchoGancho + cRad.ancho + padRight

            Caja(totalW, asc, desc) { canvas, x, baseY ->
                val xGancho = x + extraIzq
                val yTop = baseY - cRad.ascent - padTop
                val yBot = baseY + cRad.descent
                val yMid = baseY - cRad.ascent * 0.32f
                val p = crearPaintTrazo(grosor, colorArgb)
                val path = Path().apply {
                    moveTo(xGancho + anchoGancho * 0.04f, yMid)
                    lineTo(xGancho + anchoGancho * 0.24f, yMid - tamPx * 0.06f)
                    lineTo(xGancho + anchoGancho * 0.50f, yBot)
                    lineTo(xGancho + anchoGancho * 0.94f, yTop)
                    lineTo(xGancho + anchoGancho + cRad.ancho + padRight * 0.6f, yTop)
                }
                canvas.drawPath(path, p)
                if (cInd != null) {
                    cInd.dibujar(
                        canvas,
                        xGancho + anchoGancho * 0.46f - cInd.ancho,
                        yMid - tamPx * 0.10f - cInd.descent,
                    )
                }
                cRad.dibujar(canvas, xGancho + anchoGancho, baseY)
            }
        }

        is NodoLatex.Guion -> {
            val cBase = medir(nodo.base, tamPx, colorArgb)
            val esc = 0.68f
            val cSup = nodo.sup?.let { medir(it, tamPx * esc, colorArgb) }
            val cSub = nodo.sub?.let { medir(it, tamPx * esc, colorArgb) }
            val extraW = max(cSup?.ancho ?: 0f, cSub?.ancho ?: 0f) + tamPx * 0.05f
            val supShift = cBase.ascent * 0.54f
            val subShift = max(tamPx * 0.24f, cBase.descent + tamPx * 0.10f)
            val asc = max(cBase.ascent, if (cSup != null) supShift + cSup.ascent else 0f)
            val desc = max(cBase.descent, if (cSub != null) subShift + cSub.descent else 0f)
            Caja(cBase.ancho + extraW, asc, desc) { canvas, x, baseY ->
                cBase.dibujar(canvas, x, baseY)
                val xG = x + cBase.ancho + tamPx * 0.02f
                cSup?.dibujar(canvas, xG, baseY - supShift)
                cSub?.dibujar(canvas, xG, baseY + subShift)
            }
        }

        is NodoLatex.OperadorGrande -> {
            val esLim = nodo.simbolo.startsWith("lim") || nodo.simbolo in setOf("max", "min", "sup", "inf")
            val escSim = if (esLim) 0.96f else 1.48f
            val pSim = crearPaintTexto(tamPx * escSim, colorArgb, italica = false, negrita = false)
            val wSim = pSim.measureText(nodo.simbolo)
            val fm = pSim.fontMetrics
            val ascSim = -fm.ascent * 0.86f
            val descSim = fm.descent * 0.72f
            val cSup = nodo.superior?.let { medir(it, tamPx * 0.60f, colorArgb) }
            val cInf = nodo.inferior?.let { medir(it, tamPx * 0.60f, colorArgb) }

            if (nodo.simbolo.contains("∫")) {
                // Integral: límites a la derecha
                val offSup = wSim * 0.86f
                val offInf = wSim * 0.68f
                val wTotal = max(wSim, max(offSup + (cSup?.ancho ?: 0f), offInf + (cInf?.ancho ?: 0f))) + tamPx * 0.12f
                val asc = max(ascSim, if (cSup != null) ascSim * 0.75f + cSup.ascent else 0f)
                val desc = max(descSim, if (cInf != null) descSim * 0.85f + cInf.descent else 0f)
                Caja(wTotal, asc, desc) { canvas, x, baseY ->
                    canvas.drawText(nodo.simbolo, x, baseY, pSim)
                    cSup?.dibujar(canvas, x + offSup, baseY - ascSim * 0.72f)
                    cInf?.dibujar(canvas, x + offInf, baseY + descSim * 0.88f)
                }
            } else {
                // Sumatoria, Productoria, lim: límites arriba/abajo centrados
                val wTotal = max(wSim, max(cSup?.ancho ?: 0f, cInf?.ancho ?: 0f)) + tamPx * 0.18f
                val gap = tamPx * 0.08f
                val asc = ascSim + if (cSup != null) gap + cSup.alto else 0f
                val desc = descSim + if (cInf != null) gap + cInf.alto else 0f
                Caja(wTotal, asc, desc) { canvas, x, baseY ->
                    canvas.drawText(nodo.simbolo, x + (wTotal - wSim) * 0.5f, baseY, pSim)
                    cSup?.dibujar(
                        canvas,
                        x + (wTotal - cSup.ancho) * 0.5f,
                        baseY - ascSim - gap - cSup.descent,
                    )
                    cInf?.dibujar(
                        canvas,
                        x + (wTotal - cInf.ancho) * 0.5f,
                        baseY + descSim + gap + cInf.ascent,
                    )
                }
            }
        }

        is NodoLatex.Matriz -> {
            val cols = nodo.filas.maxOfOrNull { it.size } ?: 1
            val gridCajas = nodo.filas.map { fila -> fila.map { medir(it, tamPx * 0.90f, colorArgb) } }
            val anchosCol = FloatArray(cols) { c ->
                gridCajas.maxOfOrNull { fila -> fila.getOrNull(c)?.ancho ?: 0f } ?: 0f
            }
            val altosAsc = gridCajas.map { fila -> max(tamPx * 0.65f, fila.maxOfOrNull { it.ascent } ?: 0f) }
            val altosDesc = gridCajas.map { fila -> max(tamPx * 0.22f, fila.maxOfOrNull { it.descent } ?: 0f) }
            val gapCol = tamPx * 0.58f
            val gapFila = tamPx * 0.34f
            val totalW = anchosCol.sum() + gapCol * max(0, cols - 1) + tamPx * 0.20f
            val totalH = altosAsc.indices.sumOf { (altosAsc[it] + altosDesc[it]).toDouble() }.toFloat() +
                gapFila * max(0, gridCajas.size - 1)
            val ejeY = tamPx * 0.28f
            val asc = totalH * 0.5f + ejeY
            val desc = max(0f, totalH * 0.5f - ejeY)
            val contenido = Caja(totalW, asc, desc) { canvas, x, baseY ->
                var curY = baseY - asc
                for (r in gridCajas.indices) {
                    val filaBaseY = curY + altosAsc[r]
                    var curX = x + tamPx * 0.10f
                    for (c in 0 until cols) {
                        val celda = gridCajas[r].getOrNull(c)
                        if (celda != null) {
                            val alignOffset = if (nodo.entorno == "cases" || nodo.entorno == "aligned") 0f
                            else (anchosCol[c] - celda.ancho) * 0.5f
                            celda.dibujar(canvas, curX + alignOffset, filaBaseY)
                        }
                        curX += anchosCol[c] + gapCol
                    }
                    curY += altosAsc[r] + altosDesc[r] + gapFila
                }
            }
            val (izq, der) = when (nodo.entorno) {
                "pmatrix" -> "(" to ")"
                "bmatrix" -> "[" to "]"
                "Bmatrix" -> "{" to "}"
                "vmatrix" -> "|" to "|"
                "Vmatrix" -> "‖" to "‖"
                "cases" -> "{" to ""
                else -> "" to ""
            }
            if (izq.isEmpty() && der.isEmpty()) contenido else medirDelimitado(izq, der, contenido, tamPx, colorArgb)
        }

        is NodoLatex.Acento -> {
            val cBase = medir(nodo.base, tamPx, colorArgb)
            val extraTop = tamPx * 0.28f
            val extraBot = if (nodo.tipo == "underline") tamPx * 0.16f else 0f
            val grosor = tamPx * 0.05f
            Caja(cBase.ancho, cBase.ascent + extraTop, cBase.descent + extraBot) { canvas, x, baseY ->
                cBase.dibujar(canvas, x, baseY)
                val p = crearPaintTrazo(grosor, colorArgb)
                val yAcc = baseY - cBase.ascent - tamPx * 0.10f
                val cx = x + cBase.ancho * 0.5f
                when (nodo.tipo) {
                    "overline" -> canvas.drawLine(x, yAcc, x + cBase.ancho, yAcc, p)
                    "bar" -> canvas.drawLine(x + cBase.ancho * 0.12f, yAcc, x + cBase.ancho * 0.88f, yAcc, p)
                    "underline" -> {
                        val ySub = baseY + cBase.descent + tamPx * 0.08f
                        canvas.drawLine(x, ySub, x + cBase.ancho, ySub, p)
                    }
                    "vec" -> {
                        val l = x + cBase.ancho * 0.10f
                        val r = x + cBase.ancho * 0.90f
                        canvas.drawLine(l, yAcc, r, yAcc, p)
                        canvas.drawLine(r - tamPx * 0.14f, yAcc - tamPx * 0.10f, r, yAcc, p)
                        canvas.drawLine(r - tamPx * 0.14f, yAcc + tamPx * 0.10f, r, yAcc, p)
                    }
                    "hat", "widehat" -> {
                        val l = x + cBase.ancho * 0.12f
                        val r = x + cBase.ancho * 0.88f
                        canvas.drawLine(l, yAcc + tamPx * 0.06f, cx, yAcc - tamPx * 0.14f, p)
                        canvas.drawLine(cx, yAcc - tamPx * 0.14f, r, yAcc + tamPx * 0.06f, p)
                    }
                    "tilde", "widetilde" -> {
                        val path = Path().apply {
                            moveTo(x + cBase.ancho * 0.10f, yAcc + tamPx * 0.04f)
                            cubicTo(
                                x + cBase.ancho * 0.35f, yAcc - tamPx * 0.14f,
                                x + cBase.ancho * 0.65f, yAcc + tamPx * 0.16f,
                                x + cBase.ancho * 0.90f, yAcc - tamPx * 0.02f,
                            )
                        }
                        canvas.drawPath(path, p)
                    }
                    "dot" -> {
                        val pf = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colorArgb; style = Paint.Style.FILL }
                        canvas.drawCircle(cx, yAcc, max(1.8f, tamPx * 0.06f), pf)
                    }
                    "ddot" -> {
                        val pf = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colorArgb; style = Paint.Style.FILL }
                        val rr = max(1.6f, tamPx * 0.055f)
                        canvas.drawCircle(cx - tamPx * 0.12f, yAcc, rr, pf)
                        canvas.drawCircle(cx + tamPx * 0.12f, yAcc, rr, pf)
                    }
                }
            }
        }

        is NodoLatex.Delimitado -> {
            val inner = medir(nodo.contenido, tamPx, colorArgb)
            medirDelimitado(nodo.izquierda, nodo.derecha, inner, tamPx, colorArgb)
        }
    }

    private fun medirTexto(nodo: NodoLatex.Texto, tamPx: Float, colorArgb: Int): Caja {
        val p = crearPaintTexto(tamPx, colorArgb, italica = nodo.italica, negrita = nodo.negrita)
        val texto = if (nodo.esOperador) " ${nodo.valor} " else nodo.valor
        val w = if (texto.isEmpty()) 0f else p.measureText(texto)
        val fm = p.fontMetrics
        return Caja(w, max(0f, -fm.ascent * 0.85f), max(0f, fm.descent * 0.85f)) { canvas, x, baseY ->
            if (texto.isNotEmpty()) canvas.drawText(texto, x, baseY, p)
        }
    }

    private fun medirDelimitado(izq: String, der: String, inner: Caja, tamPx: Float, colorArgb: Int): Caja {
        val anchoDelimIzq = if (izq.isEmpty()) 0f else tamPx * 0.34f
        val anchoDelimDer = if (der.isEmpty()) 0f else tamPx * 0.34f
        val grosor = tamPx * 0.055f
        val asc = inner.ascent + tamPx * 0.06f
        val desc = inner.descent + tamPx * 0.06f
        return Caja(anchoDelimIzq + inner.ancho + anchoDelimDer, asc, desc) { canvas, x, baseY ->
            val top = baseY - asc
            val bot = baseY + desc
            val p = crearPaintTrazo(grosor, colorArgb)
            if (izq.isNotEmpty()) dibujarDelimitador(canvas, izq, x, top, bot, anchoDelimIzq, p)
            inner.dibujar(canvas, x + anchoDelimIzq, baseY)
            if (der.isNotEmpty()) dibujarDelimitador(canvas, der, x + anchoDelimIzq + inner.ancho, top, bot, anchoDelimDer, p)
        }
    }

    private fun dibujarDelimitador(
        canvas: Canvas,
        simbolo: String,
        x: Float,
        top: Float,
        bot: Float,
        ancho: Float,
        p: Paint,
    ) {
        val mid = (top + bot) * 0.5f
        when (simbolo) {
            "(" -> {
                val path = Path().apply {
                    moveTo(x + ancho * 0.82f, top)
                    quadTo(x + ancho * 0.14f, mid, x + ancho * 0.82f, bot)
                }
                canvas.drawPath(path, p)
            }
            ")" -> {
                val path = Path().apply {
                    moveTo(x + ancho * 0.18f, top)
                    quadTo(x + ancho * 0.86f, mid, x + ancho * 0.18f, bot)
                }
                canvas.drawPath(path, p)
            }
            "[" -> {
                val path = Path().apply {
                    moveTo(x + ancho * 0.78f, top)
                    lineTo(x + ancho * 0.28f, top)
                    lineTo(x + ancho * 0.28f, bot)
                    lineTo(x + ancho * 0.78f, bot)
                }
                canvas.drawPath(path, p)
            }
            "]" -> {
                val path = Path().apply {
                    moveTo(x + ancho * 0.22f, top)
                    lineTo(x + ancho * 0.72f, top)
                    lineTo(x + ancho * 0.72f, bot)
                    lineTo(x + ancho * 0.22f, bot)
                }
                canvas.drawPath(path, p)
            }
            "{" -> {
                val path = Path().apply {
                    moveTo(x + ancho * 0.82f, top)
                    cubicTo(x + ancho * 0.34f, top, x + ancho * 0.58f, mid, x + ancho * 0.16f, mid)
                    cubicTo(x + ancho * 0.58f, mid, x + ancho * 0.34f, bot, x + ancho * 0.82f, bot)
                }
                canvas.drawPath(path, p)
            }
            "}" -> {
                val path = Path().apply {
                    moveTo(x + ancho * 0.18f, top)
                    cubicTo(x + ancho * 0.66f, top, x + ancho * 0.42f, mid, x + ancho * 0.84f, mid)
                    cubicTo(x + ancho * 0.42f, mid, x + ancho * 0.66f, bot, x + ancho * 0.18f, bot)
                }
                canvas.drawPath(path, p)
            }
            "|" -> canvas.drawLine(x + ancho * 0.5f, top, x + ancho * 0.5f, bot, p)
            "‖" -> {
                canvas.drawLine(x + ancho * 0.34f, top, x + ancho * 0.34f, bot, p)
                canvas.drawLine(x + ancho * 0.66f, top, x + ancho * 0.66f, bot, p)
            }
            else -> {
                val pt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = p.color
                    textSize = min(48f, (bot - top) * 0.85f)
                    typeface = tfNormal
                }
                canvas.drawText(simbolo, x + ancho * 0.15f, mid + pt.textSize * 0.32f, pt)
            }
        }
    }
}
