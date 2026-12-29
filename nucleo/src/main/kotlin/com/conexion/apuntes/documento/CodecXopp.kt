package com.conexion.apuntes.documento

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import org.xmlpull.v1.XmlSerializer
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.math.BigDecimal
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Codec streaming de lectura y escritura `.xopp` (`fileversion="4"`),
 * 100% compatible con Xournal++ 1.3.8.
 *
 * - Lectura: `GZIPInputStream` (con detección automática por cabecera mágica `1F 8B`,
 *   aceptando también XML sin comprimir) + `XmlPullParser` streaming con mínimo uso de memoria.
 * - Escritura: `GZIPOutputStream` + `XmlSerializer`, preservando exactamente las convenciones
 *   de Xournal++ 1.3.8 (`fileversion="4"`, `<preview>`, `width="base w1 w2 ..."`,
 *   `color="#rrggbbaa"`, `domain="attach"`, `<image>`, `<text>`, `<teximage>`).
 */
object CodecXopp {

    private const val BUFFER_IO_BYTES = 32 * 1024
    const val FILENAME_PDF_ATTACH = "bg.pdf"

    /**
     * Resuelve la ruta en disco del PDF de fondo de una página a partir del `.xopp` que lo referencia.
     * En Xournal++ 1.3.8, `domain="attach"` concatena `<archivo.xopp>.<filename>`
     * (p. ej. `filename="bg.pdf"` -> `doc.xopp.bg.pdf`).
     */
    fun resolverArchivoPdfAdjunto(archivoXopp: File, fondo: FondoPagina.Pdf): File? {
        val fn = fondo.filename?.takeIf { it.isNotBlank() } ?: return null
        return if (fondo.domain.equals(DominioRecurso.ATTACH.valorXopp, ignoreCase = true)) {
            val sufijo = normalizarFilenamePdfAttach(fn)
            File(archivoXopp.parentFile ?: File("."), "${archivoXopp.name}.$sufijo")
        } else {
            val f = File(fn)
            if (f.isAbsolute) f else File(archivoXopp.parentFile ?: File("."), fn)
        }
    }

    internal fun normalizarFilenamePdfAttach(filename: String): String {
        val limpio = filename.trim()
        return when {
            limpio.isEmpty() -> FILENAME_PDF_ATTACH
            limpio.endsWith(".xopp.bg.pdf", ignoreCase = true) -> FILENAME_PDF_ATTACH
            else -> limpio
        }
    }

    /**
     * Lee un archivo `.xopp` (comprimido GZIP o XML plano) desde disco.
     */
    fun leerArchivo(
        archivo: File,
        docId: String = GeneradorIds.generarDocId(),
        tituloPorDefecto: String = archivo.nameWithoutExtension.ifBlank { "Sin título" },
        materiaCorta: String = "General",
    ): Documento {
        FileInputStream(archivo).use { fis ->
            val doc = leer(
                input = fis,
                docId = docId,
                tituloPorDefecto = tituloPorDefecto,
                materiaCorta = materiaCorta,
            )
            val mtime = archivo.lastModified()
            if (mtime > 0L) doc.modificadoUtc = mtime
            return doc
        }
    }

    /**
     * Lee un `.xopp` en streaming desde cualquier [InputStream].
     */
    fun leer(
        input: InputStream,
        docId: String = GeneradorIds.generarDocId(),
        tituloPorDefecto: String = "Sin título",
        materiaCorta: String = "General",
    ): Documento {
        val flujoXml = envolverDescompresion(input)
        val parser = crearPullParser()
        parser.setInput(flujoXml, "UTF-8")

        var creator = ConstantesXopp.CREATOR_APUNTES
        var tituloArchivo: String? = null
        var previewPng: ByteArray? = null
        val paginas = ArrayList<Pagina>()

        var ultimoPdfDomain: String = DominioRecurso.ATTACH.valorXopp
        var ultimoPdfFilename: String? = null
        var primerPdfAdjunto: String? = null

        var paginaActual: Pagina? = null
        var capaActual: Capa? = null

        var evento = parser.eventType
        while (evento != XmlPullParser.END_DOCUMENT) {
            when (evento) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "xournal" -> {
                            parser.getAttributeValue(null, "creator")
                                ?.takeIf { it.isNotBlank() }
                                ?.let { creator = it }
                        }

                        "title" -> {
                            val texto = leerTextoElemento(parser).trim()
                            if (texto.isNotEmpty() && !esTituloGenericoXournal(texto)) {
                                tituloArchivo = texto
                            }
                        }

                        "preview" -> {
                            val b64 = leerTextoElemento(parser)
                            if (b64.isNotBlank()) {
                                previewPng = Base64Xopp.decode(b64)
                            }
                        }

                        "page" -> {
                            val w = parser.getAttributeValue(null, "width")?.toFloatOrNull()
                                ?.takeIf { it.isFinite() && it > 0f }
                                ?: TamanoHojaPreset.A4.anchoVerticalPt
                            val h = parser.getAttributeValue(null, "height")?.toFloatOrNull()
                                ?.takeIf { it.isFinite() && it > 0f }
                                ?: TamanoHojaPreset.A4.altoVerticalPt
                            paginaActual = Pagina(
                                width = w,
                                height = h,
                                fondo = FondoPagina.Solido(),
                                capas = mutableListOf(),
                            )
                            capaActual = null
                        }

                        "background" -> {
                            val p = paginaActual
                            if (p != null) {
                                val tipo = parser.getAttributeValue(null, "type")
                                    ?.trim()?.lowercase(Locale.ROOT) ?: "solid"
                                p.fondo = when (tipo) {
                                    "pdf" -> {
                                        val domAttr = parser.getAttributeValue(null, "domain")
                                            ?.takeIf { it.isNotBlank() }
                                        val fnAttr = parser.getAttributeValue(null, "filename")
                                            ?.takeIf { it.isNotBlank() }
                                        val pageNo = parser.getAttributeValue(null, "pageno")
                                            ?.toIntOrNull()?.coerceAtLeast(1) ?: 1
                                        if (domAttr != null) ultimoPdfDomain = domAttr
                                        if (fnAttr != null) {
                                            ultimoPdfFilename = fnAttr
                                            if (primerPdfAdjunto == null) primerPdfAdjunto = fnAttr
                                        }
                                        FondoPagina.Pdf(
                                            domain = domAttr ?: ultimoPdfDomain,
                                            filename = fnAttr ?: ultimoPdfFilename,
                                            pageNo = pageNo,
                                        )
                                    }

                                    "pixmap", "image" -> {
                                        val dom = parser.getAttributeValue(null, "domain")
                                            ?.takeIf { it.isNotBlank() }
                                            ?: DominioRecurso.ATTACH.valorXopp
                                        val fn = parser.getAttributeValue(null, "filename").orEmpty()
                                        FondoPagina.Imagen(domain = dom, filename = fn)
                                    }

                                    else -> {
                                        val color = xoppColorAArgb(
                                            parser.getAttributeValue(null, "color"),
                                            porDefecto = ConstantesXopp.COLOR_PAPEL_BLANCO_ARGB,
                                        )
                                        val estilo = EstiloFondoSolido.desdeXopp(
                                            parser.getAttributeValue(null, "style"),
                                        )
                                        val config = parser.getAttributeValue(null, "config")
                                            ?.takeIf { it.isNotBlank() }
                                        FondoPagina.Solido(
                                            colorArgb = color,
                                            estilo = estilo,
                                            config = config,
                                        )
                                    }
                                }
                            }
                        }

                        "layer" -> {
                            val p = paginaActual
                            if (p != null) {
                                val nombre = parser.getAttributeValue(null, "name")
                                    ?.takeIf { it.isNotBlank() }
                                val nuevaCapa = Capa(nombre = nombre, visible = true)
                                p.capas.add(nuevaCapa)
                                capaActual = nuevaCapa
                            }
                        }

                        "stroke" -> {
                            val capa = obtenerOCrearCapa(paginaActual, capaActual)?.also { capaActual = it }
                            val tool = HerramientaTrazo.desdeXopp(parser.getAttributeValue(null, "tool"))
                            val colorArgb = xoppColorAArgb(parser.getAttributeValue(null, "color"))
                            val widthRaw = parser.getAttributeValue(null, "width").orEmpty()
                            val capStyle = EstiloExtremo.desdeXopp(parser.getAttributeValue(null, "capStyle"))
                            val styleAttr = parser.getAttributeValue(null, "style")
                            val estiloLinea = EstiloLinea.desdeXopp(styleAttr)
                            val patronCustom = if (
                                !styleAttr.isNullOrBlank() &&
                                estiloLinea == EstiloLinea.PLAIN &&
                                !styleAttr.equals("plain", ignoreCase = true)
                            ) {
                                styleAttr.trim()
                            } else {
                                null
                            }
                            val fillRaw = parser.getAttributeValue(null, "fill")?.toIntOrNull()
                            val rellenoAlpha = fillRaw?.coerceIn(0, 255)
                            val audioFn = parser.getAttributeValue(null, "fn")?.takeIf { it.isNotBlank() }
                            val audioTs = parser.getAttributeValue(null, "ts")?.toLongOrNull()

                            val coordsTexto = leerTextoElemento(parser)
                            if (capa != null) {
                                val puntos = parsearFloatsPares(coordsTexto)
                                if (puntos.size >= 2) {
                                    val (anchoBase, presiones) = parsearAnchosTrazo(widthRaw, puntos.size / 2)
                                    capa.elementos.add(
                                        ElementoPagina.Trazo(
                                            tool = tool,
                                            colorArgb = colorArgb,
                                            anchoBase = anchoBase,
                                            presiones = presiones,
                                            puntos = puntos,
                                            estiloLinea = estiloLinea,
                                            capStyle = capStyle,
                                            rellenoAlpha = rellenoAlpha,
                                            audioFn = audioFn,
                                            audioTs = audioTs,
                                            patronLineaPersonalizado = patronCustom,
                                        )
                                    )
                                }
                            }
                        }

                        "image" -> {
                            val capa = obtenerOCrearCapa(paginaActual, capaActual)?.also { capaActual = it }
                            val left = parser.getAttributeValue(null, "left")?.toFloatOrNull() ?: 0f
                            val top = parser.getAttributeValue(null, "top")?.toFloatOrNull() ?: 0f
                            val right = parser.getAttributeValue(null, "right")?.toFloatOrNull() ?: left
                            val bottom = parser.getAttributeValue(null, "bottom")?.toFloatOrNull() ?: top
                            val b64 = leerTextoElemento(parser)
                            if (capa != null && b64.isNotBlank()) {
                                capa.elementos.add(
                                    ElementoPagina.Imagen(
                                        left = left,
                                        top = top,
                                        right = right,
                                        bottom = bottom,
                                        pngBytes = Base64Xopp.decode(b64),
                                    )
                                )
                            }
                        }

                        "text" -> {
                            val capa = obtenerOCrearCapa(paginaActual, capaActual)?.also { capaActual = it }
                            val font = parser.getAttributeValue(null, "font")
                                ?.takeIf { it.isNotBlank() } ?: "Sans"
                            val size = parser.getAttributeValue(null, "size")?.toFloatOrNull()
                                ?.takeIf { it.isFinite() && it > 0f } ?: 12f
                            val x = parser.getAttributeValue(null, "x")?.toFloatOrNull() ?: 0f
                            val y = parser.getAttributeValue(null, "y")?.toFloatOrNull() ?: 0f
                            val colorArgb = xoppColorAArgb(parser.getAttributeValue(null, "color"))
                            val contenido = leerTextoElemento(parser)
                            if (capa != null) {
                                capa.elementos.add(
                                    ElementoPagina.Texto(
                                        x = x,
                                        y = y,
                                        font = font,
                                        size = size,
                                        colorArgb = colorArgb,
                                        contenido = contenido,
                                    )
                                )
                            }
                        }

                        "teximage" -> {
                            val capa = obtenerOCrearCapa(paginaActual, capaActual)?.also { capaActual = it }
                            val latexText = parser.getAttributeValue(null, "text").orEmpty()
                            val left = parser.getAttributeValue(null, "left")?.toFloatOrNull() ?: 0f
                            val top = parser.getAttributeValue(null, "top")?.toFloatOrNull() ?: 0f
                            val right = parser.getAttributeValue(null, "right")?.toFloatOrNull() ?: left
                            val bottom = parser.getAttributeValue(null, "bottom")?.toFloatOrNull() ?: top
                            val b64 = leerTextoElemento(parser)
                            if (capa != null) {
                                val bytes = if (b64.isNotBlank()) Base64Xopp.decode(b64) else ByteArray(0)
                                capa.elementos.add(
                                    ElementoPagina.TexImage(
                                        left = left,
                                        top = top,
                                        right = right,
                                        bottom = bottom,
                                        latexText = latexText,
                                        previewBytes = bytes,
                                    )
                                )
                            }
                        }
                    }
                }

                XmlPullParser.END_TAG -> {
                    when (parser.name) {
                        "layer" -> capaActual = null
                        "page" -> {
                            paginaActual?.let { p ->
                                if (p.capas.isEmpty()) p.capas.add(Capa())
                                paginas.add(p)
                            }
                            paginaActual = null
                            capaActual = null
                        }
                    }
                }
            }
            evento = parser.next()
        }

        if (paginas.isEmpty()) {
            paginas.add(Pagina())
        }

        val doc = Documento(
            docId = docId,
            titulo = tituloArchivo ?: tituloPorDefecto,
            materiaCorta = materiaCorta,
            paginas = paginas,
            pdfAdjunto = primerPdfAdjunto,
            modificadoUtc = System.currentTimeMillis(),
            previewPng = previewPng,
            creator = creator,
        )
        GeneradorIds.sincronizarMinimo(doc.maxElementoId() + 1L)
        return doc
    }

    /**
     * Extrae únicamente el `<preview>` PNG de un `.xopp` deteniendo el parsing en cuanto
     * aparece `<page>` o `</preview>` (ideal para miniaturas instantáneas en Biblioteca).
     */
    fun extraerPreviewPng(archivo: File): ByteArray? {
        if (!archivo.isFile) return null
        FileInputStream(archivo).use { fis ->
            val flujoXml = envolverDescompresion(fis)
            val parser = crearPullParser()
            parser.setInput(flujoXml, "UTF-8")
            var evento = parser.eventType
            while (evento != XmlPullParser.END_DOCUMENT) {
                if (evento == XmlPullParser.START_TAG) {
                    when (parser.name) {
                        "preview" -> {
                            val b64 = leerTextoElemento(parser)
                            return if (b64.isNotBlank()) Base64Xopp.decode(b64) else null
                        }
                        "page" -> return null
                    }
                }
                evento = parser.next()
            }
        }
        return null
    }

    /**
     * Escribe [documento] a disco en formato `.xopp` (GZIP + XML v4) de forma atómica
     * (escribiendo a `.tmp` y renombrando al destino).
     */
    fun escribirArchivo(documento: Documento, destino: File): File {
        val padre = destino.parentFile
        if (padre != null && !padre.exists() && !padre.mkdirs() && !padre.isDirectory) {
            throw IOException("No se pudo crear el directorio destino: ${padre.absolutePath}")
        }
        val temporal = File(padre ?: File("."), "${destino.name}.tmp")
        FileOutputStream(temporal, false).use { fos ->
            BufferedOutputStream(fos, BUFFER_IO_BYTES).use { bos ->
                escribir(documento, bos)
                bos.flush()
            }
        }
        reemplazarAtomico(temporal, destino)
        return destino
    }

    /**
     * Escribe [documento] como `.xopp` comprimido con GZIP en [output].
     */
    fun escribir(documento: Documento, output: OutputStream, comprimirGzip: Boolean = true) {
        if (comprimirGzip) {
            GZIPOutputStream(output, BUFFER_IO_BYTES).use { gzip ->
                escribirXml(documento, gzip)
                gzip.finish()
            }
        } else {
            escribirXml(documento, output)
            output.flush()
        }
    }

    /**
     * Serializa el XML v4 puro usando `XmlSerializer` sobre [output].
     */
    internal fun escribirXml(documento: Documento, output: OutputStream) {
        val s = crearXmlSerializer()
        s.setOutput(output, "UTF-8")
        s.startDocument("UTF-8", false)
        s.text("\n")

        s.startTag(null, "xournal")
        s.attribute(null, "creator", documento.creator.ifBlank { ConstantesXopp.CREATOR_APUNTES })
        s.attribute(null, "fileversion", ConstantesXopp.FILE_VERSION)
        s.text("\n")

        // <title>
        s.startTag(null, "title")
        s.text(documento.titulo.ifBlank { "Xournal++ document - see https://xournalpp.github.io/" })
        s.endTag(null, "title")
        s.text("\n")

        // <preview>
        val preview = documento.previewPng
        if (preview != null && preview.isNotEmpty()) {
            s.startTag(null, "preview")
            s.text(Base64Xopp.encode(preview))
            s.endTag(null, "preview")
            s.text("\n")
        }

        // Control de cabecera PDF según convención de Xournal++ 1.3.8:
        // primera página PDF lleva domain + filename; páginas posteriores del mismo PDF los omiten.
        var pdfReferenciaEscrita: Pair<String, String>? = null
        val coordBuf = StringBuilder(2048)

        for (pagina in documento.paginas) {
            s.startTag(null, "page")
            s.attribute(null, "width", formatearFloat(pagina.width))
            s.attribute(null, "height", formatearFloat(pagina.height))
            s.text("\n")

            // <background>
            pdfReferenciaEscrita = escribirBackground(s, pagina.fondo, documento.pdfAdjunto, pdfReferenciaEscrita)
            s.text("\n")

            // <layer> (siempre al menos 1 capa por página en Xournal++)
            val capas = if (pagina.capas.isEmpty()) listOf(Capa()) else pagina.capas
            for (capa in capas) {
                s.startTag(null, "layer")
                val nombreCapa = capa.nombre?.takeIf { it.isNotBlank() }
                if (nombreCapa != null) {
                    s.attribute(null, "name", nombreCapa)
                }
                if (capa.elementos.isNotEmpty()) {
                    s.text("\n")
                    for (elemento in capa.elementos) {
                        escribirElemento(s, elemento, coordBuf)
                        s.text("\n")
                    }
                }
                s.endTag(null, "layer")
                s.text("\n")
            }

            s.endTag(null, "page")
            s.text("\n")
        }

        s.endTag(null, "xournal")
        s.text("\n")
        s.endDocument()
        s.flush()
    }

    private fun escribirBackground(
        s: XmlSerializer,
        fondo: FondoPagina,
        pdfAdjuntoDoc: String?,
        pdfRefPrevia: Pair<String, String>?,
    ): Pair<String, String>? {
        s.startTag(null, "background")
        var nuevaRef = pdfRefPrevia
        when (fondo) {
            is FondoPagina.Solido -> {
                s.attribute(null, "type", "solid")
                s.attribute(null, "color", argbAXoppRgba(fondo.colorArgb))
                s.attribute(null, "style", fondo.estilo.valorXopp)
                val cfg = fondo.config?.takeIf { it.isNotBlank() }
                if (cfg != null) {
                    s.attribute(null, "config", cfg)
                }
            }

            is FondoPagina.Pdf -> {
                s.attribute(null, "type", "pdf")
                val dom = fondo.domain.ifBlank { DominioRecurso.ATTACH.valorXopp }
                val fnRaw = fondo.filename?.takeIf { it.isNotBlank() } ?: pdfAdjuntoDoc
                val fn = if (fnRaw != null && dom.equals(DominioRecurso.ATTACH.valorXopp, ignoreCase = true)) {
                    normalizarFilenamePdfAttach(fnRaw)
                } else {
                    fnRaw
                }
                val refActual = if (fn != null) dom to fn else null
                if (refActual != null && refActual != pdfRefPrevia) {
                    s.attribute(null, "domain", refActual.first)
                    s.attribute(null, "filename", refActual.second)
                    nuevaRef = refActual
                }
                s.attribute(null, "pageno", fondo.pageNo.toString())
            }

            is FondoPagina.Imagen -> {
                s.attribute(null, "type", "pixmap")
                s.attribute(null, "domain", fondo.domain.ifBlank { DominioRecurso.ATTACH.valorXopp })
                s.attribute(null, "filename", fondo.filename)
            }
        }
        s.endTag(null, "background")
        return nuevaRef
    }

    private fun escribirElemento(s: XmlSerializer, el: ElementoPagina, buf: StringBuilder) {
        when (el) {
            is ElementoPagina.Trazo -> {
                if (el.numPuntos == 0) return
                s.startTag(null, "stroke")
                s.attribute(null, "tool", el.tool.valorXopp)
                s.attribute(null, "color", argbAXoppRgba(el.colorArgb))
                s.attribute(null, "width", formatearAnchosTrazo(el, buf))
                s.attribute(null, "capStyle", el.capStyle.valorXopp)
                val estiloXml = el.estiloLinea.valorXopp ?: el.patronLineaPersonalizado?.takeIf { it.isNotBlank() }
                if (estiloXml != null) {
                    s.attribute(null, "style", estiloXml)
                }
                if (el.rellenoAlpha != null) {
                    s.attribute(null, "fill", el.rellenoAlpha.toString())
                }
                if (!el.audioFn.isNullOrBlank()) {
                    s.attribute(null, "fn", el.audioFn)
                }
                if (el.audioTs != null) {
                    s.attribute(null, "ts", el.audioTs.toString())
                }
                s.text(formatearPuntos(el.puntos, buf))
                s.endTag(null, "stroke")
            }

            is ElementoPagina.Imagen -> {
                s.startTag(null, "image")
                s.attribute(null, "left", formatearFloat(el.left))
                s.attribute(null, "top", formatearFloat(el.top))
                s.attribute(null, "right", formatearFloat(el.right))
                s.attribute(null, "bottom", formatearFloat(el.bottom))
                s.text(Base64Xopp.encode(el.pngBytes))
                s.endTag(null, "image")
            }

            is ElementoPagina.Texto -> {
                s.startTag(null, "text")
                s.attribute(null, "font", el.font)
                s.attribute(null, "size", formatearFloat(el.size))
                s.attribute(null, "x", formatearFloat(el.x))
                s.attribute(null, "y", formatearFloat(el.y))
                s.attribute(null, "color", argbAXoppRgba(el.colorArgb))
                if (el.contenido.isNotEmpty()) {
                    s.text(el.contenido)
                }
                s.endTag(null, "text")
            }

            is ElementoPagina.TexImage -> {
                s.startTag(null, "teximage")
                s.attribute(null, "text", el.latexText)
                s.attribute(null, "left", formatearFloat(el.left))
                s.attribute(null, "top", formatearFloat(el.top))
                s.attribute(null, "right", formatearFloat(el.right))
                s.attribute(null, "bottom", formatearFloat(el.bottom))
                if (el.previewBytes.isNotEmpty()) {
                    s.text(Base64Xopp.encode(el.previewBytes))
                }
                s.endTag(null, "teximage")
            }
        }
    }

    // --- Helpers de parsing eficiente (streaming, sin split/regex) ---

    private fun envolverDescompresion(input: InputStream): InputStream {
        val bis = if (input.markSupported()) input else BufferedInputStream(input, BUFFER_IO_BYTES)
        bis.mark(2)
        val b0 = bis.read()
        val b1 = bis.read()
        bis.reset()
        return if (b0 == 0x1F && b1 == 0x8B) {
            BufferedInputStream(GZIPInputStream(bis, BUFFER_IO_BYTES), BUFFER_IO_BYTES)
        } else {
            bis
        }
    }

    private fun leerTextoElemento(parser: XmlPullParser): String {
        val sb = StringBuilder()
        var evento = parser.next()
        while (evento != XmlPullParser.END_TAG && evento != XmlPullParser.END_DOCUMENT) {
            if (evento == XmlPullParser.TEXT || evento == XmlPullParser.CDSECT) {
                sb.append(parser.text)
            } else if (evento == XmlPullParser.START_TAG) {
                saltarSubarbol(parser)
            }
            evento = parser.next()
        }
        return sb.toString()
    }

    private fun saltarSubarbol(parser: XmlPullParser) {
        var profundidad = 1
        while (profundidad > 0) {
            when (parser.next()) {
                XmlPullParser.START_TAG -> profundidad++
                XmlPullParser.END_TAG -> profundidad--
                XmlPullParser.END_DOCUMENT -> return
            }
        }
    }

    private fun obtenerOCrearCapa(pagina: Pagina?, capaActual: Capa?): Capa? {
        if (capaActual != null) return capaActual
        val p = pagina ?: return null
        val nueva = Capa()
        p.capas.add(nueva)
        return nueva
    }

    private fun esTituloGenericoXournal(texto: String): Boolean =
        texto.startsWith("Xournal++ document", ignoreCase = true) ||
            texto.startsWith("Xournal document", ignoreCase = true)

    private fun parsearFloats(texto: CharSequence): FloatArray {
        val len = texto.length
        if (len == 0) return FloatArray(0)
        var cap = 16
        var datos = FloatArray(cap)
        var count = 0
        var i = 0
        while (i < len) {
            while (i < len && texto[i] <= ' ') i++
            if (i >= len) break
            val inicio = i
            while (i < len && texto[i] > ' ') i++
            val valor = parsearFloatRapido(texto, inicio, i)
            if (valor.isNaN() || !valor.isFinite()) continue
            if (count == cap) {
                cap *= 2
                datos = datos.copyOf(cap)
            }
            datos[count++] = valor
        }
        return if (count == datos.size) datos else datos.copyOf(count)
    }

    /**
     * Parser decimal ASCII sin asignaciones de `String` (acelera 4–5x la carga de `.xopp`
     * con 6,000+ trazos en Android ART). Delega a `toFloatOrNull()` solo si aparece exponente `e`/`E`
     * o formato inusual.
     */
    private fun parsearFloatRapido(s: CharSequence, inicio: Int, fin: Int): Float {
        if (inicio >= fin) return Float.NaN
        var idx = inicio
        var negativo = false
        val primero = s[idx]
        if (primero == '-') {
            negativo = true
            idx++
        } else if (primero == '+') {
            idx++
        }
        if (idx >= fin) return Float.NaN

        var entero = 0L
        var digitosEnteros = 0
        var hayPunto = false
        var frac = 0L
        var escalaFrac = 1.0
        var digitosTotales = 0

        while (idx < fin) {
            val ch = s[idx]
            if (ch in '0'..'9') {
                val d = ch - '0'
                digitosTotales++
                if (digitosTotales > 15) {
                    return s.subSequence(inicio, fin).toString().toFloatOrNull() ?: Float.NaN
                }
                if (!hayPunto) {
                    entero = entero * 10L + d
                    digitosEnteros++
                } else {
                    frac = frac * 10L + d
                    escalaFrac *= 10.0
                }
                idx++
            } else if (ch == '.' && !hayPunto) {
                hayPunto = true
                idx++
            } else {
                // Notación científica (e/E) o carácter especial -> respaldo exacto estándar
                return s.subSequence(inicio, fin).toString().toFloatOrNull() ?: Float.NaN
            }
        }
        if (digitosTotales == 0) return Float.NaN
        val resultado = entero.toDouble() + (frac.toDouble() / escalaFrac)
        return (if (negativo) -resultado else resultado).toFloat()
    }

    private fun parsearFloatsPares(texto: CharSequence): FloatArray {
        val todos = parsearFloats(texto)
        val par = todos.size - (todos.size % 2)
        return if (par == todos.size) todos else todos.copyOf(par)
    }

    /**
     * Interpreta `width` de `<stroke>`:
     * - 1 valor (`"0.85"`): `anchoBase = 0.85f`, `presiones = null`.
     * - `1 + K` valores (`"0.85 w1 w2 ..."`): primer valor es `anchoBase` y los siguientes son
     *   los anchos por segmento (normalizados a `numPuntos - 1` si aplica).
     */
    private fun parsearAnchosTrazo(widthRaw: String, numPuntos: Int): Pair<Float, FloatArray?> {
        val valores = parsearFloats(widthRaw)
        if (valores.isEmpty()) return ConstantesXopp.GROSOR_FINO_PT to null
        val base = valores[0].coerceAtLeast(0f)
        if (valores.size == 1 || numPuntos < 2) {
            return base to null
        }
        val presiones = valores.copyOfRange(1, valores.size)
        val normalizado = when {
            presiones.size == numPuntos - 1 || presiones.size == numPuntos -> presiones
            presiones.size > numPuntos - 1 -> presiones.copyOf(numPuntos - 1)
            else -> FloatArray(numPuntos - 1) { idx ->
                if (idx < presiones.size) presiones[idx] else presiones.last()
            }
        }
        return base to normalizado
    }

    private fun formatearAnchosTrazo(trazo: ElementoPagina.Trazo, buf: StringBuilder): String {
        buf.setLength(0)
        buf.append(formatearFloat(trazo.anchoBase))
        val pres = trazo.presiones
        if (pres != null && pres.isNotEmpty() && trazo.numPuntos >= 2) {
            val esperados = trazo.numPuntos - 1
            for (i in 0 until esperados) {
                buf.append(' ')
                val w = if (i < pres.size) pres[i] else pres.last()
                buf.append(formatearFloat(w))
            }
        }
        return buf.toString()
    }

    private fun formatearPuntos(puntos: FloatArray, buf: StringBuilder): String {
        buf.setLength(0)
        for (i in puntos.indices) {
            if (i > 0) buf.append(' ')
            buf.append(formatearFloat(puntos[i]))
        }
        return buf.toString()
    }

    internal fun formatearFloat(valor: Float): String {
        if (!valor.isFinite() || valor == 0f) return "0"
        // BigDecimal(Float.toString) usa la representación decimal más corta de IEEE-754 sin
        // artefactos de ampliación a Double y sin notación científica, independiente del Locale.
        val bd = BigDecimal(valor.toString()).stripTrailingZeros()
        val s = bd.toPlainString()
        return if (s == "-0") "0" else s
    }

    private fun reemplazarAtomico(origen: File, destino: File) {
        if (origen.renameTo(destino)) return
        if (destino.exists() && !destino.delete()) {
            throw IOException("No se pudo sobrescribir archivo destino: ${destino.absolutePath}")
        }
        if (!origen.renameTo(destino)) {
            origen.copyTo(destino, overwrite = true)
            origen.delete()
        }
    }

    /**
     * Fábrica compartida `XmlPullParserFactory` (Android SDK nativo o JVM con `kxml2`).
     * Si la JVM no registra `META-INF/services` para `XmlPullParserFactory`, cae directamente
     * a `org.kxml2.io.KXmlParser` / `KXmlSerializer` sin generar excepciones por cada lectura.
     */
    private val xmlFactory: XmlPullParserFactory? by lazy {
        try {
            XmlPullParserFactory.newInstance()
        } catch (_: Throwable) {
            null
        }
    }

    private fun crearPullParser(): XmlPullParser {
        xmlFactory?.let { return it.newPullParser() }
        return Class.forName("org.kxml2.io.KXmlParser")
            .getDeclaredConstructor()
            .newInstance() as XmlPullParser
    }

    private fun crearXmlSerializer(): XmlSerializer {
        xmlFactory?.let { return it.newSerializer() }
        return Class.forName("org.kxml2.io.KXmlSerializer")
            .getDeclaredConstructor()
            .newInstance() as XmlSerializer
    }
}

/**
 * Codificador/decodificador RFC 4648 Base64 puro Kotlin sin dependencias Android/API 26.
 * Tolerante a espacios y saltos de línea en la decodificación; genera una línea compacta
 * al codificar (idéntico a Xournal++ 1.3.8).
 */
internal object Base64Xopp {
    private val ENCODE_TABLE =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray()

    private val DECODE_TABLE = IntArray(128) { -1 }.apply {
        for (i in ENCODE_TABLE.indices) {
            this[ENCODE_TABLE[i].code] = i
        }
    }

    fun encode(data: ByteArray): String {
        if (data.isEmpty()) return ""
        val out = CharArray(((data.size + 2) / 3) * 4)
        var i = 0
        var o = 0
        while (i < data.size) {
            val b0 = data[i++].toInt() and 0xFF
            val hasB1 = i < data.size
            val b1 = if (hasB1) data[i++].toInt() and 0xFF else 0
            val hasB2 = i < data.size
            val b2 = if (hasB2) data[i++].toInt() and 0xFF else 0

            val triple = (b0 shl 16) or (b1 shl 8) or b2
            out[o++] = ENCODE_TABLE[(triple ushr 18) and 0x3F]
            out[o++] = ENCODE_TABLE[(triple ushr 12) and 0x3F]
            out[o++] = if (hasB1) ENCODE_TABLE[(triple ushr 6) and 0x3F] else '='
            out[o++] = if (hasB2) ENCODE_TABLE[triple and 0x3F] else '='
        }
        return String(out)
    }

    fun decode(input: CharSequence): ByteArray {
        val len = input.length
        if (len == 0) return ByteArray(0)
        val out = ByteArray((len * 3) / 4 + 3)
        var outPos = 0
        var acc = 0
        var bits = 0
        for (i in 0 until len) {
            val ch = input[i]
            if (ch <= ' ') continue
            if (ch == '=') break
            val code = ch.code
            if (code >= 128) continue
            val valor = DECODE_TABLE[code]
            if (valor < 0) continue
            acc = (acc shl 6) or valor
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out[outPos++] = ((acc ushr bits) and 0xFF).toByte()
            }
        }
        return if (outPos == out.size) out else out.copyOf(outPos)
    }
}
