package com.conexion.apuntes.desktop.documento

import com.conexion.apuntes.desktop.lienzo.MotorTrazoSkia
import com.conexion.apuntes.desktop.lienzo.RenderizadorFondoSkia
import com.conexion.apuntes.documento.ConstantesXopp
import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.EstiloExtremo
import com.conexion.apuntes.documento.EstiloFondoSolido
import com.conexion.apuntes.documento.EstiloLinea
import com.conexion.apuntes.documento.FondoPagina
import com.conexion.apuntes.documento.HerramientaTrazo
import com.conexion.apuntes.documento.Pagina
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.Deflater
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Exportador PDF 1.4 100% vectorial sin dependencias externas (`W3.A4`):
 * - Dimensiones exactas de cada página en puntos PostScript (`1 pt = 1/72 in`).
 * - Plantillas vectoriales nítidas a cualquier zoom (`plain`, `graph` con cuadrícula 5×5 y borde,
 *   `ruled`, `lined`, `dotted`, `isodotted`, `isograph`, `staves`).
 * - Trazos suavizados Catmull-Rom con presión variable (cápsulas tangenciales vectoriales),
 *   estilos de línea (`dash`, `dashdot`, `dot`, personalizados), rellenos y resaltadores
 *   translúcidos con `BlendMode /Multiply`.
 * - Imágenes `<image>` / `<teximage>` con compresión `FlateDecode` y canal alfa `/SMask`,
 *   y texto `<text>` en `WinAnsiEncoding`.
 * - Guardado atómico vía archivo `.tmp`.
 */
object ExportadorPdfVectorialDesktop {

    private const val KAPPA_CIRCULO = 0.55228475f
    private val SQRT3 = sqrt(3f)
    private val SQRT3_OVER_2 = SQRT3 * 0.5f

    @Throws(IOException::class)
    fun exportar(documento: Documento, salidaPdf: File) {
        if (documento.paginas.isEmpty()) {
            throw IOException("El documento no contiene páginas para exportar")
        }
        salidaPdf.parentFile?.mkdirs()
        val bytesPdf = generarBytesPdf(documento)

        val archivoTmp = File(salidaPdf.parentFile ?: File("."), "${salidaPdf.name}.tmp")
        try {
            FileOutputStream(archivoTmp).use { fos ->
                fos.write(bytesPdf)
                fos.flush()
                try {
                    fos.fd.sync()
                } catch (_: Throwable) {
                }
            }
            if (salidaPdf.exists() && !salidaPdf.delete()) {
                archivoTmp.copyTo(salidaPdf, overwrite = true)
                archivoTmp.delete()
            } else if (!archivoTmp.renameTo(salidaPdf)) {
                archivoTmp.copyTo(salidaPdf, overwrite = true)
                archivoTmp.delete()
            }
        } catch (e: IOException) {
            archivoTmp.delete()
            throw e
        } catch (t: Throwable) {
            archivoTmp.delete()
            throw IOException("Error al escribir PDF vectorial: ${t.message}", t)
        }
    }

    /** Genera los bytes completos de un PDF 1.4 válido y 100% vectorial en memoria. */
    fun generarBytesPdf(documento: Documento): ByteArray {
        val escritor = EscritorPdf14(documento.titulo)
        for (pagina in documento.paginas) {
            escritor.agregarPagina(pagina)
        }
        return escritor.finalizar()
    }

    private class EscritorPdf14(private val titulo: String) {
        private val objetos = ArrayList<ByteArray>()
        private val idsPaginas = ArrayList<Int>()
        private val extGStates = LinkedHashMap<String, Pair<String, Int>>() // key -> ("GS1", objId)

        // Reservar IDs fijos: 1 = Catalog, 2 = Info, 3 = Pages, 4 = Font Helvetica
        init {
            repeat(4) { objetos.add(ByteArray(0)) }
            objetos[3] = "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>"
                .toByteArray(StandardCharsets.US_ASCII)
        }

        private fun reservarObjeto(): Int {
            objetos.add(ByteArray(0))
            return objetos.size // 1-based PDF object number
        }

        private fun fijarObjeto(id: Int, contenido: ByteArray) {
            objetos[id - 1] = contenido
        }

        private fun obtenerExtGState(alpha: Float, multiply: Boolean): String {
            val a = (alpha.coerceIn(0f, 1f) * 100f).roundToInt() / 100f
            val key = "${fmt(a)}_${if (multiply) "M" else "N"}"
            extGStates[key]?.let { return it.first }
            val nombre = "GS${extGStates.size + 1}"
            val id = reservarObjeto()
            val bm = if (multiply) " /BM /Multiply" else ""
            fijarObjeto(
                id,
                "<< /Type /ExtGState /ca ${fmt(a)} /CA ${fmt(a)}$bm >>".toByteArray(StandardCharsets.US_ASCII),
            )
            extGStates[key] = nombre to id
            return nombre
        }

        private fun crearObjetoStream(dictSinLength: String, datosComprimidos: ByteArray): Int {
            val id = reservarObjeto()
            val baos = ByteArrayOutputStream(dictSinLength.length + datosComprimidos.size + 64)
            baos.write("<< $dictSinLength /Length ${datosComprimidos.size} >>\nstream\n".toByteArray(StandardCharsets.US_ASCII))
            baos.write(datosComprimidos)
            baos.write("\nendstream".toByteArray(StandardCharsets.US_ASCII))
            fijarObjeto(id, baos.toByteArray())
            return id
        }

        private fun crearImagenXObject(bytes: ByteArray): Int? {
            if (bytes.isEmpty()) return null
            val src = try {
                ImageIO.read(ByteArrayInputStream(bytes))
            } catch (_: Throwable) {
                null
            } ?: return null

            val w = src.width
            val h = src.height
            if (w <= 0 || h <= 0) return null

            val argbImg = if (src.type == BufferedImage.TYPE_INT_ARGB) {
                src
            } else {
                BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB).also { dst ->
                    val g = dst.createGraphics()
                    g.drawImage(src, 0, 0, null)
                    g.dispose()
                }
            }

            val pixels = IntArray(w * h)
            argbImg.getRGB(0, 0, w, h, pixels, 0, w)

            val rgb = ByteArray(w * h * 3)
            val alpha = ByteArray(w * h)
            var tieneTransparencia = false
            var ri = 0
            for (i in pixels.indices) {
                val p = pixels[i]
                val a = (p ushr 24) and 0xFF
                if (a < 255) tieneTransparencia = true
                alpha[i] = a.toByte()
                rgb[ri++] = ((p ushr 16) and 0xFF).toByte()
                rgb[ri++] = ((p ushr 8) and 0xFF).toByte()
                rgb[ri++] = (p and 0xFF).toByte()
            }

            val smaskRef = if (tieneTransparencia) {
                val smaskId = crearObjetoStream(
                    "/Type /XObject /Subtype /Image /Width $w /Height $h /ColorSpace /DeviceGray /BitsPerComponent 8 /Filter /FlateDecode",
                    deflate(alpha),
                )
                " /SMask $smaskId 0 R"
            } else {
                ""
            }

            return crearObjetoStream(
                "/Type /XObject /Subtype /Image /Width $w /Height $h /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /FlateDecode$smaskRef",
                deflate(rgb),
            )
        }

        fun agregarPagina(pagina: Pagina) {
            val wPt = max(36f, pagina.width)
            val hPt = max(36f, pagina.height)
            val sb = StringBuilder(4096)
            val imagenesPagina = LinkedHashMap<String, Int>()
            val gsUsados = LinkedHashSet<String>()

            fun usarGs(alpha: Float, multiply: Boolean): String {
                val nombre = obtenerExtGState(alpha, multiply)
                gsUsados.add(nombre)
                return nombre
            }

            // 1. Fondo vectorial
            val fondoSolido = (pagina.fondo as? FondoPagina.Solido) ?: FondoPagina.Solido(
                colorArgb = ConstantesXopp.COLOR_PAPEL_BLANCO_ARGB,
                estilo = EstiloFondoSolido.PLAIN,
            )
            val colorPapelPdf = fondoSolido.colorArgb
            dibujarFondoSolido(sb, pagina, fondoSolido, wPt, hPt)

            // 2. Capas visibles en orden Z exacto
            for (capa in pagina.capas) {
                if (!capa.visible) continue
                for (el in capa.elementos) {
                    when (el) {
                        is ElementoPagina.Trazo -> dibujarTrazo(sb, el, hPt, colorPapelPdf, ::usarGs)
                        is ElementoPagina.Imagen -> {
                            val imgId = crearImagenXObject(el.pngBytes) ?: continue
                            val nombre = "Im${imagenesPagina.size + 1}"
                            imagenesPagina[nombre] = imgId
                            dibujarImagen(sb, nombre, el.left, el.top, el.right, el.bottom, hPt)
                        }
                        is ElementoPagina.TexImage -> {
                            val imgId = crearImagenXObject(el.previewBytes) ?: continue
                            val nombre = "Im${imagenesPagina.size + 1}"
                            imagenesPagina[nombre] = imgId
                            dibujarImagen(sb, nombre, el.left, el.top, el.right, el.bottom, hPt)
                        }
                        is ElementoPagina.Texto -> dibujarTexto(sb, el, hPt)
                    }
                }
            }

            val streamBytes = deflate(sb.toString().toByteArray(StandardCharsets.ISO_8859_1))
            val contentsId = crearObjetoStream("/Filter /FlateDecode", streamBytes)

            val resSb = StringBuilder()
            resSb.append("<< /Font << /F1 4 0 R >>")
            if (gsUsados.isNotEmpty()) {
                resSb.append(" /ExtGState << ")
                for (nombre in gsUsados) {
                    val objId = extGStates.values.first { it.first == nombre }.second
                    resSb.append("/$nombre $objId 0 R ")
                }
                resSb.append(">>")
            }
            if (imagenesPagina.isNotEmpty()) {
                resSb.append(" /XObject << ")
                for ((nombre, objId) in imagenesPagina) {
                    resSb.append("/$nombre $objId 0 R ")
                }
                resSb.append(">>")
            }
            resSb.append(" >>")

            val pageId = reservarObjeto()
            fijarObjeto(
                pageId,
                "<< /Type /Page /Parent 3 0 R /MediaBox [0 0 ${fmt(wPt)} ${fmt(hPt)}] /Resources $resSb /Contents $contentsId 0 R >>"
                    .toByteArray(StandardCharsets.US_ASCII),
            )
            idsPaginas.add(pageId)
        }

        fun finalizar(): ByteArray {
            fijarObjeto(1, "<< /Type /Catalog /Pages 3 0 R >>".toByteArray(StandardCharsets.US_ASCII))
            fijarObjeto(
                2,
                "<< /Title (${escaparTextoPdf(titulo)}) /Creator (Apuntes Windows - Papel Calmo) /Producer (Apuntes PDF Vectorial 1.4) >>"
                    .toByteArray(StandardCharsets.ISO_8859_1),
            )
            val kids = idsPaginas.joinToString(" ") { "$it 0 R" }
            fijarObjeto(
                3,
                "<< /Type /Pages /Kids [ $kids ] /Count ${idsPaginas.size} >>".toByteArray(StandardCharsets.US_ASCII),
            )

            val out = ByteArrayOutputStream(32 * 1024)
            out.write("%PDF-1.4\n".toByteArray(StandardCharsets.US_ASCII))
            out.write(byteArrayOf('%'.code.toByte(), 0xE2.toByte(), 0xE3.toByte(), 0xCF.toByte(), 0xD3.toByte(), '\n'.code.toByte()))

            val offsets = IntArray(objetos.size + 1)
            for (i in objetos.indices) {
                val objId = i + 1
                offsets[objId] = out.size()
                out.write("$objId 0 obj\n".toByteArray(StandardCharsets.US_ASCII))
                out.write(objetos[i])
                out.write("\nendobj\n".toByteArray(StandardCharsets.US_ASCII))
            }

            val xrefOffset = out.size()
            out.write("xref\n0 ${objetos.size + 1}\n".toByteArray(StandardCharsets.US_ASCII))
            out.write("0000000000 65535 f \n".toByteArray(StandardCharsets.US_ASCII))
            for (i in 1..objetos.size) {
                out.write(String.format(Locale.US, "%010d 00000 n \n", offsets[i]).toByteArray(StandardCharsets.US_ASCII))
            }

            out.write(
                "trailer\n<< /Size ${objetos.size + 1} /Root 1 0 R /Info 2 0 R >>\nstartxref\n$xrefOffset\n%%EOF\n"
                    .toByteArray(StandardCharsets.US_ASCII),
            )
            return out.toByteArray()
        }
    }

    // --- Dibujo vectorial de plantillas de fondo ---

    private fun dibujarFondoSolido(
        sb: StringBuilder,
        pagina: Pagina,
        fondo: FondoPagina.Solido,
        wPt: Float,
        hPt: Float,
    ) {
        sb.append("q\n")
        colorRelleno(sb, fondo.colorArgb)
        sb.append("0 0 ${fmt(wPt)} ${fmt(hPt)} re f\n")

        if (fondo.estilo == EstiloFondoSolido.PLAIN) {
            sb.append("Q\n")
            return
        }

        val params = fondo.parametrosConfig()
        val fondoOscuro = RenderizadorFondoSkia.esColorOscuro(fondo.colorArgb)
        val gridArgb = if (fondoOscuro) RenderizadorFondoSkia.COLOR_GRID_NOCHE_ARGB else RenderizadorFondoSkia.COLOR_GRID_DIA_ARGB
        val margenArgb = if (fondoOscuro) RenderizadorFondoSkia.COLOR_MARGEN_NOCHE_ARGB else RenderizadorFondoSkia.COLOR_MARGEN_DIA_ARGB
        val grosor = 0.5f

        colorTrazo(sb, gridArgb)
        colorRelleno(sb, gridArgb)
        sb.append("${fmt(grosor)} w\n")

        fun linea(x0: Float, y0: Float, x1: Float, y1: Float) {
            sb.append("${fmt(x0)} ${fmt(hPt - y0)} m ${fmt(x1)} ${fmt(hPt - y1)} l\n")
        }

        when (fondo.estilo) {
            EstiloFondoSolido.GRAPH -> {
                val paso = params["r1"]?.toFloatOrNull()?.takeIf { it > 2f } ?: RenderizadorFondoSkia.PASO_CUADRICULA_PT
                val margen = params["m1"]?.toFloatOrNull()?.coerceAtLeast(0f) ?: 0f
                val negritaCada = params["bli"]?.toIntOrNull()?.takeIf { it > 1 } ?: 0
                val anchoNegrita = params["blw"]?.toFloatOrNull()?.takeIf { it > 0f } ?: 1.45f

                val leftLim = margen
                val rightLim = max(leftLim, pagina.width - margen)
                val topLim = margen
                val botLim = max(topLim, pagina.height - margen)

                val cols = floor((rightLim - leftLim) / paso).toInt()
                val filas = floor((botLim - topLim) / paso).toInt()

                // Líneas finas
                for (c in 0..cols) {
                    if (negritaCada > 0 && c % negritaCada == 0) continue
                    val x = leftLim + c * paso
                    if (x <= rightLim + 0.1f) linea(x, topLim, x, botLim)
                }
                for (f in 0..filas) {
                    if (negritaCada > 0 && f % negritaCada == 0) continue
                    val y = topLim + f * paso
                    if (y <= botLim + 0.1f) linea(leftLim, y, rightLim, y)
                }
                sb.append("S\n")

                // Líneas reforzadas (5×5) si aplica
                if (negritaCada > 0) {
                    sb.append("${fmt(grosor * anchoNegrita)} w\n")
                    for (c in 0..cols step negritaCada) {
                        val x = leftLim + c * paso
                        if (x <= rightLim + 0.1f) linea(x, topLim, x, botLim)
                    }
                    for (f in 0..filas step negritaCada) {
                        val y = topLim + f * paso
                        if (y <= botLim + 0.1f) linea(leftLim, y, rightLim, y)
                    }
                    sb.append("S\n")
                }
            }

            EstiloFondoSolido.RULED, EstiloFondoSolido.LINED -> {
                val paso = params["r1"]?.toFloatOrNull()?.takeIf { it > 4f } ?: RenderizadorFondoSkia.PASO_RENGLON_PT
                val topEnc = params["m1"]?.toFloatOrNull()?.takeIf { it > 0f } ?: 80f
                var y = topEnc
                while (y <= pagina.height - 16f) {
                    linea(0f, y, pagina.width, y)
                    y += paso
                }
                sb.append("S\n")

                if (fondo.estilo == EstiloFondoSolido.LINED) {
                    val m1 = params["m1"]?.toFloatOrNull() ?: 72f
                    val derecho = params["ma"] == "1" || m1 < 0f
                    val xMargen = if (derecho) pagina.width - abs(m1) else abs(m1)
                    colorTrazo(sb, margenArgb)
                    sb.append("${fmt(grosor * 1.35f)} w\n")
                    linea(xMargen, 0f, xMargen, pagina.height)
                    sb.append("S\n")
                }
            }

            EstiloFondoSolido.DOTTED -> {
                val paso = params["r1"]?.toFloatOrNull()?.takeIf { it > 2f } ?: RenderizadorFondoSkia.PASO_CUADRICULA_PT
                val radio = 0.75f
                val nx = floor(pagina.width / paso).toInt()
                val ny = floor(pagina.height / paso).toInt()
                for (iy in 1..ny) {
                    val yPdf = hPt - iy * paso
                    for (ix in 1..nx) {
                        agregarCirculoBezier(sb, ix * paso, yPdf, radio)
                    }
                }
                sb.append("f\n")
            }

            EstiloFondoSolido.ISODOTTED -> {
                val paso = params["r1"]?.toFloatOrNull()?.takeIf { it > 2f } ?: RenderizadorFondoSkia.PASO_CUADRICULA_PT
                val dy = paso * SQRT3_OVER_2
                val radio = 0.75f
                val filas = floor(pagina.height / dy).toInt()
                for (fila in 0..filas) {
                    val yPdf = hPt - fila * dy
                    val despX = if (fila % 2 == 1) paso * 0.5f else 0f
                    var x = despX
                    while (x <= pagina.width) {
                        agregarCirculoBezier(sb, x, yPdf, radio)
                        x += paso
                    }
                }
                sb.append("f\n")
            }

            EstiloFondoSolido.ISOGRAPH -> {
                val paso = params["r1"]?.toFloatOrNull()?.takeIf { it > 2f } ?: RenderizadorFondoSkia.PASO_CUADRICULA_PT
                val pasoX = paso * SQRT3_OVER_2
                var x = 0f
                while (x <= pagina.width) {
                    linea(x, 0f, x, pagina.height)
                    x += pasoX
                }
                val pendiente = 1f / SQRT3
                var y0 = -pagina.width * pendiente
                while (y0 < pagina.height + pagina.width * pendiente) {
                    linea(0f, y0, pagina.width, y0 + pagina.width * pendiente)
                    linea(0f, y0, pagina.width, y0 - pagina.width * pendiente)
                    y0 += paso
                }
                sb.append("S\n")
            }

            EstiloFondoSolido.STAVES -> {
                val margenX = 36f
                val pasoLinea = 6f
                var top = 64f
                while (top + pasoLinea * 4f < pagina.height - 40f) {
                    for (l in 0..4) {
                        linea(margenX, top + l * pasoLinea, pagina.width - margenX, top + l * pasoLinea)
                    }
                    top += 68f
                }
                sb.append("S\n")
            }

            EstiloFondoSolido.PLAIN -> Unit
        }
        sb.append("Q\n")
    }

    // --- Dibujo vectorial de trazos ---

    private fun dibujarTrazo(
        sb: StringBuilder,
        trazo: ElementoPagina.Trazo,
        hPt: Float,
        colorPapelArgb: Int,
        usarGs: (alpha: Float, multiply: Boolean) -> String,
    ) {
        val n = trazo.numPuntos
        if (n == 0) return

        val esResaltador = trazo.tool == HerramientaTrazo.HIGHLIGHTER
        val esDiscontinuo = trazo.estiloLinea != EstiloLinea.PLAIN || !trazo.patronLineaPersonalizado.isNullOrBlank()
        val colorEfectivo = if (trazo.tool == HerramientaTrazo.ERASER) colorPapelArgb else trazo.colorArgb
        val alphaInt = (colorEfectivo ushr 24) and 0xFF
        val alphaFloat = if (esResaltador) {
            (alphaInt / 255f).coerceIn(0.28f, 0.55f)
        } else {
            (alphaInt / 255f).coerceIn(0f, 1f)
        }

        sb.append("q\n")

        // 1. Relleno opcional (`fill="0..255"`)
        val fillAlpha = trazo.rellenoAlpha
        if (fillAlpha != null && fillAlpha > 0 && n >= 3) {
            sb.append("q\n")
            val gsFill = usarGs(fillAlpha / 255f, esResaltador)
            sb.append("/$gsFill gs\n")
            colorRelleno(sb, colorEfectivo)
            sb.append("${fmt(trazo.x(0))} ${fmt(hPt - trazo.y(0))} m\n")
            for (i in 1 until n) {
                sb.append("${fmt(trazo.x(i))} ${fmt(hPt - trazo.y(i))} l\n")
            }
            sb.append("h f\nQ\n")
        }

        // Estado gráfico (opacidad / Multiply para resaltadores)
        if (esResaltador || alphaInt < 255) {
            val gs = usarGs(alphaFloat, esResaltador)
            sb.append("/$gs gs\n")
        }

        // 2. Punto único o micro-trazo degenerado
        val esPuntoDegenerado = n == 1 || (
            n == 2 && hypot(trazo.x(1) - trazo.x(0), trazo.y(1) - trazo.y(0)) < 0.01f
            )
        if (esPuntoDegenerado) {
            colorRelleno(sb, colorEfectivo)
            agregarCirculoBezier(sb, trazo.x(0), hPt - trazo.y(0), max(0.25f, trazo.anchoBase * 0.5f))
            sb.append("f\nQ\n")
            return
        }

        // 3. Trazo opaco con presión variable -> cápsulas tangenciales suavizadas Catmull-Rom
        if (trazo.tienePresion && tieneVariacionPresion(trazo) && !esResaltador && !esDiscontinuo && alphaInt >= 250) {
            val muestras = MotorTrazoSkia.muestrearCatmullRom(trazo, subdivisionesPorSegmento = 4, pasoObjetivoPt = 0.65f)
            colorRelleno(sb, colorEfectivo)
            val m = muestras.cantidad
            if (m == 1) {
                agregarCirculoBezier(sb, muestras.x(0), hPt - muestras.y(0), max(0.15f, muestras.ancho(0) * 0.5f))
                sb.append("f\n")
            } else if (m >= 2) {
                for (i in 0 until m - 1) {
                    emitirCapsula(
                        sb = sb,
                        x0 = muestras.x(i),
                        y0 = hPt - muestras.y(i),
                        r0 = max(0.15f, muestras.ancho(i) * 0.5f),
                        x1 = muestras.x(i + 1),
                        y1 = hPt - muestras.y(i + 1),
                        r1 = max(0.15f, muestras.ancho(i + 1) * 0.5f),
                        incluirInicio = (i == 0),
                    )
                }
                sb.append("f\n")
            }
            sb.append("Q\n")
            return
        }

        // 4. Trazo uniforme, discontinuo o resaltador -> Path vectorial continuo
        colorTrazo(sb, colorEfectivo)
        val ancho = max(0.2f, trazo.anchoBase)
        val cap = when (trazo.capStyle) {
            EstiloExtremo.BUTT -> 0
            EstiloExtremo.SQUARE -> 2
            EstiloExtremo.ROUND -> 1
        }
        sb.append("${fmt(ancho)} w $cap J 1 j\n")
        aplicarPatronLinea(sb, trazo, ancho)

        val muestras = if (!esDiscontinuo && n >= 3) {
            MotorTrazoSkia.muestrearCatmullRom(trazo, subdivisionesPorSegmento = 3, pasoObjetivoPt = 1.2f)
        } else {
            null
        }

        if (muestras != null && muestras.cantidad >= 2) {
            sb.append("${fmt(muestras.x(0))} ${fmt(hPt - muestras.y(0))} m\n")
            for (i in 1 until muestras.cantidad) {
                sb.append("${fmt(muestras.x(i))} ${fmt(hPt - muestras.y(i))} l\n")
            }
        } else {
            sb.append("${fmt(trazo.x(0))} ${fmt(hPt - trazo.y(0))} m\n")
            for (i in 1 until n) {
                sb.append("${fmt(trazo.x(i))} ${fmt(hPt - trazo.y(i))} l\n")
            }
        }
        sb.append("S\nQ\n")
    }

    private fun emitirCapsula(
        sb: StringBuilder,
        x0: Float,
        y0: Float,
        r0: Float,
        x1: Float,
        y1: Float,
        r1: Float,
        incluirInicio: Boolean,
    ) {
        val dx = x1 - x0
        val dy = y1 - y0
        val d = hypot(dx, dy)
        if (d <= abs(r1 - r0) + 1e-4f) {
            val cx = if (r0 >= r1) x0 else x1
            val cy = if (r0 >= r1) y0 else y1
            agregarCirculoBezier(sb, cx, cy, max(r0, r1))
            return
        }

        val ux = dx / d
        val uy = dy / d
        val cosT = ((r0 - r1) / d).coerceIn(-1f, 1f)
        val sinT = sqrt(max(0f, 1f - cosT * cosT))

        val n1x = ux * cosT - uy * sinT
        val n1y = uy * cosT + ux * sinT
        val n2x = ux * cosT + uy * sinT
        val n2y = uy * cosT - ux * sinT

        // Cuadrilátero tangencial en sentido ANTIHORARIO (CCW, winding +1 en coordenadas PDF Y-arriba),
        // idéntico al sentido CCW de agregarCirculoBezier para que la regla non-zero winding (`f`)
        // nunca se cancele ni produzca puntos blancos en las uniones entre segmentos.
        sb.append("${fmt(x0 + r0 * n2x)} ${fmt(y0 + r0 * n2y)} m ")
        sb.append("${fmt(x1 + r1 * n2x)} ${fmt(y1 + r1 * n2y)} l ")
        sb.append("${fmt(x1 + r1 * n1x)} ${fmt(y1 + r1 * n1y)} l ")
        sb.append("${fmt(x0 + r0 * n1x)} ${fmt(y0 + r0 * n1y)} l h\n")

        if (incluirInicio) {
            agregarCirculoBezier(sb, x0, y0, r0)
        }
        agregarCirculoBezier(sb, x1, y1, r1)
    }

    private fun agregarCirculoBezier(sb: StringBuilder, cx: Float, cy: Float, r: Float) {
        val k = r * KAPPA_CIRCULO
        sb.append("${fmt(cx + r)} ${fmt(cy)} m ")
        sb.append("${fmt(cx + r)} ${fmt(cy + k)} ${fmt(cx + k)} ${fmt(cy + r)} ${fmt(cx)} ${fmt(cy + r)} c ")
        sb.append("${fmt(cx - k)} ${fmt(cy + r)} ${fmt(cx - r)} ${fmt(cy + k)} ${fmt(cx - r)} ${fmt(cy)} c ")
        sb.append("${fmt(cx - r)} ${fmt(cy - k)} ${fmt(cx - k)} ${fmt(cy - r)} ${fmt(cx)} ${fmt(cy - r)} c ")
        sb.append("${fmt(cx + k)} ${fmt(cy - r)} ${fmt(cx + r)} ${fmt(cy - k)} ${fmt(cx + r)} ${fmt(cy)} c h\n")
    }

    private fun aplicarPatronLinea(sb: StringBuilder, trazo: ElementoPagina.Trazo, ancho: Float) {
        val custom = trazo.patronLineaPersonalizado
        if (!custom.isNullOrBlank()) {
            val vals = custom.trim().split(Regex("\\s+")).mapNotNull { it.toFloatOrNull()?.takeIf { v -> v >= 0f } }
            if (vals.size >= 2) {
                sb.append("[${vals.joinToString(" ") { fmt(it) }}] 0 d\n")
                return
            }
        }
        val u = max(1f, ancho)
        val patron = when (trazo.estiloLinea) {
            EstiloLinea.PLAIN -> null
            EstiloLinea.DASH -> floatArrayOf(6f * u, 3f * u)
            EstiloLinea.DASHDOT -> floatArrayOf(6f * u, 3f * u, 0.5f * u, 3f * u)
            EstiloLinea.DOT -> floatArrayOf(0.5f * u, 3f * u)
        }
        if (patron != null) {
            sb.append("[${patron.joinToString(" ") { fmt(it) }}] 0 d\n")
        }
    }

    private fun dibujarImagen(
        sb: StringBuilder,
        nombreXObj: String,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        hPt: Float,
    ) {
        val w = right - left
        val h = bottom - top
        if (w <= 0.1f || h <= 0.1f) return
        val bottomPdf = hPt - bottom
        sb.append("q\n${fmt(w)} 0 0 ${fmt(h)} ${fmt(left)} ${fmt(bottomPdf)} cm /$nombreXObj Do\nQ\n")
    }

    private fun dibujarTexto(sb: StringBuilder, texto: ElementoPagina.Texto, hPt: Float) {
        if (texto.contenido.isEmpty()) return
        val tam = texto.size.coerceIn(6f, 144f)
        val lineas = texto.contenido.split('\n')
        val salto = tam * 1.25f
        sb.append("q\n")
        colorRelleno(sb, texto.colorArgb)
        sb.append("BT /F1 ${fmt(tam)} Tf\n")
        var yXopp = texto.y + tam
        for (linea in lineas) {
            val yPdf = hPt - yXopp
            sb.append("1 0 0 1 ${fmt(texto.x)} ${fmt(yPdf)} Tm (${escaparTextoPdf(linea)}) Tj\n")
            yXopp += salto
        }
        sb.append("ET\nQ\n")
    }

    private fun tieneVariacionPresion(trazo: ElementoPagina.Trazo): Boolean {
        val p = trazo.presiones ?: return false
        if (p.size < 2) return false
        val first = p[0]
        for (i in 1 until p.size) {
            if (abs(p[i] - first) > 0.05f) return true
        }
        return false
    }

    private fun colorTrazo(sb: StringBuilder, argb: Int) {
        val r = ((argb ushr 16) and 0xFF) / 255f
        val g = ((argb ushr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        sb.append("${fmtColor(r)} ${fmtColor(g)} ${fmtColor(b)} RG\n")
    }

    private fun colorRelleno(sb: StringBuilder, argb: Int) {
        val r = ((argb ushr 16) and 0xFF) / 255f
        val g = ((argb ushr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        sb.append("${fmtColor(r)} ${fmtColor(g)} ${fmtColor(b)} rg\n")
    }

    private fun fmt(v: Float): String {
        val x = if (v.isFinite()) v else 0f
        val s = String.format(Locale.US, "%.2f", x)
        return when {
            s.endsWith(".00") -> s.dropLast(3)
            s.endsWith("0") -> s.dropLast(1)
            else -> s
        }
    }

    private fun fmtColor(v: Float): String {
        val x = if (v.isFinite()) v.coerceIn(0f, 1f) else 0f
        val s = String.format(Locale.US, "%.3f", x)
        return s.trimEnd('0').trimEnd('.').ifEmpty { "0" }
    }

    private fun escaparTextoPdf(texto: String): String {
        val out = StringBuilder(texto.length + 8)
        for (ch in texto) {
            when (ch) {
                '\\' -> out.append("\\\\")
                '(' -> out.append("\\(")
                ')' -> out.append("\\)")
                '\r', '\n' -> out.append(' ')
                else -> {
                    val code = ch.code
                    when {
                        code in 0x20..0x7E -> out.append(ch)
                        code in 0xA0..0xFF -> out.append(String.format(Locale.US, "\\%03o", code))
                        ch == '€' -> out.append("\\200")
                        ch == '•' -> out.append("\\225")
                        ch == '–' -> out.append("\\226")
                        ch == '—' -> out.append("\\227")
                        ch == '‘' -> out.append("\\221")
                        ch == '’' -> out.append("\\222")
                        ch == '“' -> out.append("\\223")
                        ch == '”' -> out.append("\\224")
                        else -> out.append('?')
                    }
                }
            }
        }
        return out.toString()
    }

    private fun deflate(datos: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION)
        deflater.setInput(datos)
        deflater.finish()
        val out = ByteArrayOutputStream(max(64, datos.size / 2))
        val buf = ByteArray(4096)
        while (!deflater.finished()) {
            val n = deflater.deflate(buf)
            if (n > 0) out.write(buf, 0, n)
        }
        deflater.end()
        return out.toByteArray()
    }
}
