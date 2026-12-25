package com.conexion.apuntes.datos

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path as AndroidPath
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.conexion.apuntes.Envio
import com.conexion.apuntes.documento.CodecXopp
import com.conexion.apuntes.documento.ConstantesXopp
import com.conexion.apuntes.documento.DimensionesPagina
import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.EstiloFondoSolido
import com.conexion.apuntes.documento.FondoPagina
import com.conexion.apuntes.documento.GeneradorIds
import com.conexion.apuntes.documento.JournalAutoguardado
import com.conexion.apuntes.documento.OrientacionPagina
import com.conexion.apuntes.documento.Pagina
import com.conexion.apuntes.documento.TamanoHojaPreset
import org.json.JSONArray
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Representación de una nota archivada en la PC (devuelta por `GET /api/buscar` de `conexion/servidor.py`).
 */
data class NotaRemotaPc(
    val idPc: Int,
    val hostPc: String,
    val ruta: String,
    val titulo: String,
    val materia: String,
    val fecha: String,
    val tipo: String,
    val kb: Int,
    val huella: String,
    val etiquetas: List<String>,
    val extracto: String,
)

data class ResultadoRemotoPc(
    val hostConectado: String?,
    val notas: List<NotaRemotaPc>,
)

/**
 * Repositorio unificado de Apuntes:
 * - Catálogo local SQLite + FTS5 ([BaseDatosApuntes]).
 * - Almacenamiento de cuadernos `.xopp` + `.xopp.bg.pdf` + `preview.png` + `journal.bin`.
 * - Consulta y descarga remota desde la PC en red local (`GET /api/buscar` y `GET /archivo/<id>`).
 */
class RepositorioApuntes(private val context: Context) {

    private val app: Context = context.applicationContext
    val bd: BaseDatosApuntes = BaseDatosApuntes.obtener(app)
    val journal: JournalAutoguardado = JournalAutoguardado.desdeContexto(app)

    private val carpetaCacheRemoto: File
        get() = File(app.filesDir, "cache_remoto").apply { mkdirs() }

    // --- Consultas locales ---

    fun buscarLocales(consulta: String = "", materiaFiltro: String = ""): List<RegistroCuaderno> =
        bd.buscar(consulta = consulta, materiaFiltro = materiaFiltro)

    fun listarLocales(): List<RegistroCuaderno> = bd.listarTodos()

    fun obtenerLocal(docId: String): RegistroCuaderno? = bd.obtener(docId)

    // --- Creación e importación de cuadernos ---

    fun crearCuaderno(
        titulo: String,
        materiaCorta: String,
        materiaNombre: String,
        dimensiones: DimensionesPagina = TamanoHojaPreset.A4.dimensiones(OrientacionPagina.VERTICAL),
        estiloPapel: EstiloFondoSolido = EstiloFondoSolido.GRAPH,
        configPapel: String? = null,
        colorPapelArgb: Int = ConstantesXopp.COLOR_PAPEL_BLANCO_ARGB,
    ): RegistroCuaderno {
        val ahoraMs = System.currentTimeMillis()
        val tituloLimpio = titulo.trim().ifEmpty { tituloPorDefecto(ahoraMs) }
        val docId = GeneradorIds.generarDocId()
        val rutas = journal.rutas(docId)
        rutas.asegurarDirectorio()

        val fondo = FondoPagina.Solido(
            colorArgb = colorPapelArgb,
            estilo = estiloPapel,
            config = configPapel,
        )
        val pagina = Pagina(
            width = dimensiones.anchoPt,
            height = dimensiones.altoPt,
            fondo = fondo,
        )
        val previewBytes = generarPreviewPlantillaPng(dimensiones, fondo)
        val documento = Documento(
            docId = docId,
            titulo = tituloLimpio,
            materiaCorta = materiaCorta,
            paginas = mutableListOf(pagina),
            pdfAdjunto = null,
            modificadoUtc = ahoraMs,
            previewPng = previewBytes,
        )

        CodecXopp.escribirArchivo(documento, rutas.archivoXopp)
        val archivoPreview = journal.guardarPreviewPng(docId, previewBytes)
        val hash = sha256Archivo(rutas.archivoXopp)

        val registro = RegistroCuaderno(
            docId = docId,
            titulo = tituloLimpio,
            materiaCorta = materiaCorta,
            materiaNombre = materiaNombre,
            fechaIso = fechaIsoDe(ahoraMs),
            paginas = 1,
            formato = ".xopp + PDF",
            tienePdfFondo = false,
            modificadoMs = ahoraMs,
            hashLocal = hash,
            estadoSync = EstadoSync.LOCAL,
            rutaPreview = archivoPreview.absolutePath,
            estiloPapel = estiloPapel.valorXopp,
            paginaActual = 1,
        )
        bd.guardar(registro)
        return registro
    }

    /**
     * Importa un PDF desde un `Uri` (selector de archivos o `CompartirActivity`) creando
     * un cuaderno anotable con `doc.xopp.bg.pdf` (`domain="attach" filename="bg.pdf"`) y
     * tantas páginas como tenga el PDF.
     */
    @Throws(IOException::class)
    fun importarPdfDesdeUri(
        uri: Uri,
        tituloOpcional: String?,
        materiaCorta: String,
        materiaNombre: String,
    ): RegistroCuaderno {
        val nombreOrigen = nombreArchivoDesdeUri(uri)
        val tituloBase = tituloOpcional?.trim()?.takeIf { it.isNotEmpty() }
            ?: quitarExtension(nombreOrigen).ifBlank { tituloPorDefecto(System.currentTimeMillis()) }

        val temp = File(carpetaCacheRemoto, "imp_${System.currentTimeMillis()}.pdf")
        try {
            app.contentResolver.openInputStream(uri)?.use { entrada ->
                FileOutputStream(temp).use { salida -> entrada.copyTo(salida, 64 * 1024) }
            } ?: throw IOException("No se pudo abrir el PDF seleccionado")
            return importarPdfDesdeArchivo(temp, tituloBase, materiaCorta, materiaNombre)
        } finally {
            temp.delete()
        }
    }

    @Throws(IOException::class)
    fun importarPdfDesdeArchivo(
        archivoPdf: File,
        titulo: String,
        materiaCorta: String,
        materiaNombre: String,
    ): RegistroCuaderno {
        if (!archivoPdf.isFile || archivoPdf.length() == 0L) {
            throw IOException("Archivo PDF vacío o inexistente")
        }
        val ahoraMs = System.currentTimeMillis()
        val docId = GeneradorIds.generarDocId()
        val rutas = journal.rutas(docId)
        rutas.asegurarDirectorio()

        // Copiar el PDF base junto al .xopp como doc.xopp.bg.pdf
        archivoPdf.copyTo(rutas.archivoBgPdf, overwrite = true)

        val paginas = ArrayList<Pagina>()
        var previewBytes: ByteArray? = null

        try {
            ParcelFileDescriptor.open(rutas.archivoBgPdf, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val total = renderer.pageCount.coerceAtLeast(1)
                    for (i in 0 until total) {
                        renderer.openPage(i).use { page ->
                            val wPt = page.width.toFloat().coerceAtLeast(72f)
                            val hPt = page.height.toFloat().coerceAtLeast(72f)
                            paginas.add(
                                Pagina(
                                    width = wPt,
                                    height = hPt,
                                    fondo = FondoPagina.Pdf(
                                        domain = "attach",
                                        filename = CodecXopp.FILENAME_PDF_ATTACH,
                                        pageNo = i + 1,
                                    ),
                                )
                            )
                            if (i == 0) {
                                previewBytes = renderizarPreviewPdfPagina(page)
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            rutas.directorio.deleteRecursively()
            throw IOException("No se pudo leer el PDF: ${e.message}", e)
        }

        val tituloLimpio = titulo.trim().ifEmpty { tituloPorDefecto(ahoraMs) }
        val previewFinal = previewBytes ?: generarPreviewPlantillaPng(
            TamanoHojaPreset.A4.dimensiones(),
            FondoPagina.Solido(estilo = EstiloFondoSolido.PLAIN),
        )
        val documento = Documento(
            docId = docId,
            titulo = tituloLimpio,
            materiaCorta = materiaCorta,
            paginas = paginas,
            pdfAdjunto = CodecXopp.FILENAME_PDF_ATTACH,
            modificadoUtc = ahoraMs,
            previewPng = previewFinal,
        )

        CodecXopp.escribirArchivo(documento, rutas.archivoXopp)
        val archivoPreview = journal.guardarPreviewPng(docId, previewFinal)
        val hash = sha256Archivo(rutas.archivoXopp)

        val registro = RegistroCuaderno(
            docId = docId,
            titulo = tituloLimpio,
            materiaCorta = materiaCorta,
            materiaNombre = materiaNombre,
            fechaIso = fechaIsoDe(ahoraMs),
            paginas = paginas.size,
            formato = "PDF anotado",
            tienePdfFondo = true,
            modificadoMs = ahoraMs,
            hashLocal = hash,
            estadoSync = EstadoSync.LOCAL,
            rutaPreview = archivoPreview.absolutePath,
            estiloPapel = "pdf",
            paginaActual = 1,
        )
        bd.guardar(registro)
        return registro
    }

    /**
     * Importa una imagen desde `Uri` o `File` dentro de una hoja nueva A4 (o proporcional) como `<image>`.
     */
    @Throws(IOException::class)
    fun importarImagenDesdeUri(
        uri: Uri,
        tituloOpcional: String?,
        materiaCorta: String,
        materiaNombre: String,
    ): RegistroCuaderno = importarImagenesDesdeUris(
        uris = listOf(uri),
        tituloOpcional = tituloOpcional,
        materiaCorta = materiaCorta,
        materiaNombre = materiaNombre,
    )

    @Throws(IOException::class)
    fun importarImagenesDesdeUris(
        uris: List<Uri>,
        tituloOpcional: String?,
        materiaCorta: String,
        materiaNombre: String,
    ): RegistroCuaderno {
        if (uris.isEmpty()) throw IOException("No se recibió ninguna imagen")
        val primera = uris.first()
        val nombreOrigen = nombreArchivoDesdeUri(primera)
        val tituloBase = tituloOpcional?.trim()?.takeIf { it.isNotEmpty() }
            ?: quitarExtension(nombreOrigen).ifBlank { tituloPorDefecto(System.currentTimeMillis()) }

        val ahoraMs = System.currentTimeMillis()
        val docId = GeneradorIds.generarDocId()
        val rutas = journal.rutas(docId)
        rutas.asegurarDirectorio()

        val paginas = ArrayList<Pagina>(uris.size)
        var previewBytes: ByteArray? = null

        try {
            for ((idx, uri) in uris.withIndex()) {
                val temp = File(carpetaCacheRemoto, "imp_img_${ahoraMs}_$idx")
                try {
                    app.contentResolver.openInputStream(uri)?.use { entrada ->
                        FileOutputStream(temp).use { salida -> entrada.copyTo(salida, 64 * 1024) }
                    } ?: throw IOException("No se pudo abrir la imagen compartida")

                    val bmp = BitmapFactory.decodeFile(temp.absolutePath)
                        ?: throw IOException("No se pudo decodificar la imagen")
                    try {
                        val baosPng = ByteArrayOutputStream()
                        bmp.compress(Bitmap.CompressFormat.PNG, 100, baosPng)
                        val pngBytes = baosPng.toByteArray()

                        val esHorizontal = bmp.width > bmp.height
                        val dim = TamanoHojaPreset.A4.dimensiones(
                            if (esHorizontal) OrientacionPagina.HORIZONTAL else OrientacionPagina.VERTICAL
                        )
                        val margen = 36f
                        val dispW = dim.anchoPt - margen * 2f
                        val dispH = dim.altoPt - margen * 2f
                        val escala = min(dispW / bmp.width.toFloat(), dispH / bmp.height.toFloat())
                        val drawW = bmp.width * escala
                        val drawH = bmp.height * escala
                        val left = (dim.anchoPt - drawW) / 2f
                        val top = (dim.altoPt - drawH) / 2f

                        val pagina = Pagina(
                            width = dim.anchoPt,
                            height = dim.altoPt,
                            fondo = FondoPagina.Solido(estilo = EstiloFondoSolido.PLAIN),
                        ).apply {
                            capas[0].elementos.add(
                                ElementoPagina.Imagen(
                                    left = left,
                                    top = top,
                                    right = left + drawW,
                                    bottom = top + drawH,
                                    pngBytes = pngBytes,
                                )
                            )
                        }
                        paginas.add(pagina)
                        if (previewBytes == null) {
                            previewBytes = escalarBitmapAPng(bmp, 360, 240)
                        }
                    } finally {
                        bmp.recycle()
                    }
                } finally {
                    temp.delete()
                }
            }
        } catch (e: IOException) {
            rutas.directorio.deleteRecursively()
            throw e
        }

        val tituloLimpio = tituloBase.trim().ifEmpty { tituloPorDefecto(ahoraMs) }
        val previewFinal = previewBytes ?: generarPreviewPlantillaPng(
            TamanoHojaPreset.A4.dimensiones(),
            FondoPagina.Solido(estilo = EstiloFondoSolido.PLAIN),
        )
        val documento = Documento(
            docId = docId,
            titulo = tituloLimpio,
            materiaCorta = materiaCorta,
            paginas = paginas,
            pdfAdjunto = null,
            modificadoUtc = ahoraMs,
            previewPng = previewFinal,
        )
        CodecXopp.escribirArchivo(documento, rutas.archivoXopp)
        val archivoPreview = journal.guardarPreviewPng(docId, previewFinal)
        val registro = RegistroCuaderno(
            docId = docId,
            titulo = tituloLimpio,
            materiaCorta = materiaCorta,
            materiaNombre = materiaNombre,
            fechaIso = fechaIsoDe(ahoraMs),
            paginas = paginas.size,
            formato = ".xopp + PDF",
            tienePdfFondo = false,
            modificadoMs = ahoraMs,
            hashLocal = sha256Archivo(rutas.archivoXopp),
            estadoSync = EstadoSync.LOCAL,
            rutaPreview = archivoPreview.absolutePath,
            estiloPapel = EstiloFondoSolido.PLAIN.valorXopp,
            paginaActual = 1,
        )
        bd.guardar(registro)
        return registro
    }

    fun importarTextoComoCuaderno(
        texto: String,
        tituloOpcional: String?,
        materiaCorta: String,
        materiaNombre: String,
    ): RegistroCuaderno {
        val ahoraMs = System.currentTimeMillis()
        val tituloLimpio = tituloOpcional?.trim()?.takeIf { it.isNotEmpty() }
            ?: texto.lineSequence().firstOrNull { it.isNotBlank() }?.trim()?.take(48)
            ?: tituloPorDefecto(ahoraMs)
        val docId = GeneradorIds.generarDocId()
        val rutas = journal.rutas(docId)
        rutas.asegurarDirectorio()

        val dim = TamanoHojaPreset.A4.dimensiones(OrientacionPagina.VERTICAL)
        val fondo = FondoPagina.Solido(estilo = EstiloFondoSolido.LINED)
        val pagina = Pagina(width = dim.anchoPt, height = dim.altoPt, fondo = fondo).apply {
            capas[0].elementos.add(
                ElementoPagina.Texto(
                    x = 72f,
                    y = 72f,
                    font = "Sans",
                    size = 12f,
                    colorArgb = ConstantesXopp.COLOR_TINTA_NEGRA_ARGB,
                    contenido = texto,
                )
            )
        }
        val previewBytes = generarPreviewPlantillaPng(dim, fondo)
        val doc = Documento(
            docId = docId,
            titulo = tituloLimpio,
            materiaCorta = materiaCorta,
            paginas = mutableListOf(pagina),
            modificadoUtc = ahoraMs,
            previewPng = previewBytes,
        )
        CodecXopp.escribirArchivo(doc, rutas.archivoXopp)
        val archivoPreview = journal.guardarPreviewPng(docId, previewBytes)
        val registro = RegistroCuaderno(
            docId = docId,
            titulo = tituloLimpio,
            materiaCorta = materiaCorta,
            materiaNombre = materiaNombre,
            fechaIso = fechaIsoDe(ahoraMs),
            paginas = 1,
            formato = ".xopp + PDF",
            tienePdfFondo = false,
            modificadoMs = ahoraMs,
            hashLocal = sha256Archivo(rutas.archivoXopp),
            estadoSync = EstadoSync.LOCAL,
            rutaPreview = archivoPreview.absolutePath,
            estiloPapel = EstiloFondoSolido.LINED.valorXopp,
            paginaActual = 1,
        )
        bd.guardar(registro)
        return registro
    }

    @Throws(IOException::class)
    fun importarImagenDesdeArchivo(
        archivoImg: File,
        titulo: String,
        materiaCorta: String,
        materiaNombre: String,
    ): RegistroCuaderno {
        val bmp = BitmapFactory.decodeFile(archivoImg.absolutePath)
            ?: throw IOException("No se pudo decodificar la imagen")
        try {
            val baosPng = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.PNG, 100, baosPng)
            val pngBytes = baosPng.toByteArray()

            val esHorizontal = bmp.width > bmp.height
            val dim = TamanoHojaPreset.A4.dimensiones(
                if (esHorizontal) OrientacionPagina.HORIZONTAL else OrientacionPagina.VERTICAL
            )
            val margen = 36f
            val dispW = dim.anchoPt - margen * 2f
            val dispH = dim.altoPt - margen * 2f
            val escala = min(dispW / bmp.width.toFloat(), dispH / bmp.height.toFloat())
            val drawW = bmp.width * escala
            val drawH = bmp.height * escala
            val left = (dim.anchoPt - drawW) / 2f
            val top = (dim.altoPt - drawH) / 2f

            val ahoraMs = System.currentTimeMillis()
            val docId = GeneradorIds.generarDocId()
            val rutas = journal.rutas(docId)
            rutas.asegurarDirectorio()

            val pagina = Pagina(
                width = dim.anchoPt,
                height = dim.altoPt,
                fondo = FondoPagina.Solido(estilo = EstiloFondoSolido.PLAIN),
            ).apply {
                capas[0].elementos.add(
                    ElementoPagina.Imagen(
                        left = left,
                        top = top,
                        right = left + drawW,
                        bottom = top + drawH,
                        pngBytes = pngBytes,
                    )
                )
            }
            val previewBytes = escalarBitmapAPng(bmp, 360, 240)
            val tituloLimpio = titulo.trim().ifEmpty { tituloPorDefecto(ahoraMs) }
            val documento = Documento(
                docId = docId,
                titulo = tituloLimpio,
                materiaCorta = materiaCorta,
                paginas = mutableListOf(pagina),
                pdfAdjunto = null,
                modificadoUtc = ahoraMs,
                previewPng = previewBytes,
            )

            CodecXopp.escribirArchivo(documento, rutas.archivoXopp)
            val archivoPreview = journal.guardarPreviewPng(docId, previewBytes)
            val hash = sha256Archivo(rutas.archivoXopp)

            val registro = RegistroCuaderno(
                docId = docId,
                titulo = tituloLimpio,
                materiaCorta = materiaCorta,
                materiaNombre = materiaNombre,
                fechaIso = fechaIsoDe(ahoraMs),
                paginas = 1,
                formato = ".xopp + PDF",
                tienePdfFondo = false,
                modificadoMs = ahoraMs,
                hashLocal = hash,
                estadoSync = EstadoSync.LOCAL,
                rutaPreview = archivoPreview.absolutePath,
                estiloPapel = EstiloFondoSolido.PLAIN.valorXopp,
                paginaActual = 1,
            )
            bd.guardar(registro)
            return registro
        } finally {
            bmp.recycle()
        }
    }

    @Throws(IOException::class)
    fun importarXoppDesdeArchivo(
        archivoXopp: File,
        tituloOpcional: String?,
        materiaCorta: String,
        materiaNombre: String,
    ): RegistroCuaderno {
        val ahoraMs = System.currentTimeMillis()
        val docId = GeneradorIds.generarDocId()
        val tituloPorDefecto = tituloOpcional?.trim()?.takeIf { it.isNotEmpty() }
            ?: archivoXopp.nameWithoutExtension.ifBlank { tituloPorDefecto(ahoraMs) }
        val doc = CodecXopp.leerArchivo(
            archivo = archivoXopp,
            docId = docId,
            tituloPorDefecto = tituloPorDefecto,
            materiaCorta = materiaCorta,
        )
        val rutas = journal.rutas(docId)
        rutas.asegurarDirectorio()
        CodecXopp.escribirArchivo(doc, rutas.archivoXopp)

        val previewBytes = doc.previewPng ?: generarPreviewPlantillaPng(
            doc.paginas.firstOrNull()?.dimensiones ?: TamanoHojaPreset.A4.dimensiones(),
            (doc.paginas.firstOrNull()?.fondo as? FondoPagina.Solido) ?: FondoPagina.Solido(),
        )
        val archivoPreview = journal.guardarPreviewPng(docId, previewBytes)
        val tienePdf = doc.paginas.any { it.fondo is FondoPagina.Pdf }
        val estilo = when (val f = doc.paginas.firstOrNull()?.fondo) {
            is FondoPagina.Solido -> f.estilo.valorXopp
            is FondoPagina.Pdf -> "pdf"
            else -> "plain"
        }

        val registro = RegistroCuaderno(
            docId = docId,
            titulo = doc.titulo,
            materiaCorta = materiaCorta,
            materiaNombre = materiaNombre,
            fechaIso = fechaIsoDe(ahoraMs),
            paginas = doc.cantidadPaginas,
            formato = if (tienePdf) "PDF anotado" else ".xopp + PDF",
            tienePdfFondo = tienePdf,
            modificadoMs = ahoraMs,
            hashLocal = sha256Archivo(rutas.archivoXopp),
            estadoSync = EstadoSync.LOCAL,
            rutaPreview = archivoPreview.absolutePath,
            estiloPapel = estilo,
            paginaActual = 1,
        )
        bd.guardar(registro)
        return registro
    }

    // --- Edición y mantenimiento de catálogo local ---

    fun renombrarCuaderno(docId: String, nuevoTitulo: String): Boolean {
        val limpio = nuevoTitulo.trim()
        if (limpio.isEmpty()) return false
        val ahoraMs = System.currentTimeMillis()
        val ok = bd.renombrar(docId, limpio, ahoraMs)
        if (ok) {
            val rutas = journal.rutas(docId)
            if (rutas.archivoXopp.isFile) {
                try {
                    val reg = bd.obtener(docId)
                    val doc = CodecXopp.leerArchivo(
                        archivo = rutas.archivoXopp,
                        docId = docId,
                        tituloPorDefecto = limpio,
                        materiaCorta = reg?.materiaCorta ?: "General",
                    )
                    doc.titulo = limpio
                    doc.modificadoUtc = ahoraMs
                    CodecXopp.escribirArchivo(doc, rutas.archivoXopp)
                    bd.actualizarEstadoSync(
                        docId = docId,
                        estadoSync = if (reg?.estadoSync == EstadoSync.SINCRONIZADO) EstadoSync.EN_COLA else (reg?.estadoSync ?: EstadoSync.LOCAL),
                        hashLocal = sha256Archivo(rutas.archivoXopp),
                    )
                } catch (_: Exception) {
                    // El título ya quedó actualizado en SQLite.
                }
            }
        }
        return ok
    }

    fun cambiarMateriaCuaderno(docId: String, materiaCorta: String, materiaNombre: String): Boolean {
        val actual = bd.obtener(docId) ?: return false
        val ok = bd.cambiarMateria(docId, materiaCorta, materiaNombre)
        if (ok && actual.estadoSync == EstadoSync.SINCRONIZADO) {
            bd.actualizarEstadoSync(docId, EstadoSync.EN_COLA)
        }
        return ok
    }

    fun eliminarCuaderno(docId: String): Boolean {
        val borradoBd = bd.eliminar(docId)
        journal.eliminarCuaderno(docId)
        return borradoBd
    }

    /**
     * Genera/actualiza el `.pdf` de lectura del cuaderno (`doc.pdf`) y encola el lote
     * completo (`.xopp` + `.pdf` + opcional `.xopp.bg.pdf`) por `doc_id` para PC y Drive,
     * disparando inmediatamente `Envio.enviarPendientes(app)`.
     */
    @Throws(IOException::class)
    fun sincronizarCuaderno(docId: String): Envio.Resultado {
        val reg = bd.obtener(docId)
            ?: throw IOException("No se encontró el cuaderno en el catálogo local")
        val rutas = journal.rutas(docId)
        if (!rutas.archivoXopp.isFile) {
            throw IOException("Falta el archivo doc.xopp del cuaderno")
        }
        val archivoPdf = File(rutas.directorio, "doc.pdf")
        generarPdfBasico(rutas.archivoXopp, rutas.archivoBgPdf, archivoPdf)

        val bgParaEnviar = if (rutas.archivoBgPdf.isFile) rutas.archivoBgPdf else null
        Envio.encolarCuaderno(
            app,
            reg.docId,
            reg.titulo,
            reg.materiaCorta,
            Envio.ahoraIsoUtc(),
            rutas.archivoXopp,
            archivoPdf,
            bgParaEnviar,
        )
        return Envio.enviarPendientes(app)
    }

    /**
     * Exportación PDF base (Fase 2) usando `android.graphics.pdf.PdfDocument` para cuadernos
     * sin PDF base (y copia del PDF base en PDFs anotados hasta el overlay vectorial PDFBox de F3.7).
     */
    @Throws(IOException::class)
    private fun generarPdfBasico(archivoXopp: File, archivoBgPdf: File, salidaPdf: File) {
        if (archivoBgPdf.isFile && archivoBgPdf.length() > 0L) {
            archivoBgPdf.copyTo(salidaPdf, overwrite = true)
            return
        }
        val doc = CodecXopp.leerArchivo(archivoXopp)
        val pdf = PdfDocument()
        try {
            val paintFondo = Paint(Paint.ANTI_ALIAS_FLAG)
            val paintLinea = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFE4E0D8.toInt()
                strokeWidth = 0.7f
            }
            val paintTrazo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            val paintTexto = Paint(Paint.ANTI_ALIAS_FLAG)

            for ((idx, pagina) in doc.paginas.withIndex()) {
                val w = max(72, pagina.width.roundToInt())
                val h = max(72, pagina.height.roundToInt())
                val info = PdfDocument.PageInfo.Builder(w, h, idx + 1).create()
                val page = pdf.startPage(info)
                val canvas = page.canvas

                when (val fondo = pagina.fondo) {
                    is FondoPagina.Solido -> {
                        paintFondo.color = fondo.colorArgb
                        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paintFondo)
                        dibujarPlantillaPdf(canvas, w.toFloat(), h.toFloat(), fondo, paintLinea)
                    }
                    else -> {
                        canvas.drawColor(ConstantesXopp.COLOR_PAPEL_BLANCO_ARGB)
                    }
                }

                for (capa in pagina.capas) {
                    if (!capa.visible) continue
                    for (el in capa.elementos) {
                        when (el) {
                            is ElementoPagina.Trazo -> {
                                if (el.numPuntos >= 2) {
                                    paintTrazo.color = el.colorArgb
                                    paintTrazo.strokeWidth = el.anchoBase.coerceAtLeast(0.3f)
                                    val path = AndroidPath()
                                    path.moveTo(el.x(0), el.y(0))
                                    for (p in 1 until el.numPuntos) {
                                        path.lineTo(el.x(p), el.y(p))
                                    }
                                    canvas.drawPath(path, paintTrazo)
                                }
                            }
                            is ElementoPagina.Imagen -> {
                                val bmp = BitmapFactory.decodeByteArray(el.pngBytes, 0, el.pngBytes.size)
                                if (bmp != null) {
                                    try {
                                        canvas.drawBitmap(bmp, null, RectF(el.left, el.top, el.right, el.bottom), null)
                                    } finally {
                                        bmp.recycle()
                                    }
                                }
                            }
                            is ElementoPagina.Texto -> {
                                paintTexto.color = el.colorArgb
                                paintTexto.textSize = el.size
                                var y = el.y + el.size
                                for (linea in el.contenido.split('\n')) {
                                    canvas.drawText(linea, el.x, y, paintTexto)
                                    y += el.size * 1.3f
                                }
                            }
                            is ElementoPagina.TexImage -> {
                                if (el.previewBytes.isNotEmpty()) {
                                    val bmp = BitmapFactory.decodeByteArray(el.previewBytes, 0, el.previewBytes.size)
                                    if (bmp != null) {
                                        try {
                                            canvas.drawBitmap(bmp, null, RectF(el.left, el.top, el.right, el.bottom), null)
                                        } finally {
                                            bmp.recycle()
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                pdf.finishPage(page)
            }

            val tmp = File(salidaPdf.parentFile ?: app.cacheDir, "${salidaPdf.name}.tmp")
            FileOutputStream(tmp).use { pdf.writeTo(it) }
            if (!tmp.renameTo(salidaPdf)) {
                tmp.copyTo(salidaPdf, overwrite = true)
                tmp.delete()
            }
        } finally {
            pdf.close()
        }
    }

    private fun dibujarPlantillaPdf(
        canvas: Canvas,
        w: Float,
        h: Float,
        fondo: FondoPagina.Solido,
        paintLinea: Paint,
    ) {
        val paso = 14.17f // 5 mm en puntos PostScript (estándar Xournal++)
        when (fondo.estilo) {
            EstiloFondoSolido.GRAPH, EstiloFondoSolido.ISOGRAPH -> {
                var x = paso
                while (x < w) {
                    canvas.drawLine(x, 0f, x, h, paintLinea)
                    x += paso
                }
                var y = paso
                while (y < h) {
                    canvas.drawLine(0f, y, w, y, paintLinea)
                    y += paso
                }
            }
            EstiloFondoSolido.RULED, EstiloFondoSolido.LINED, EstiloFondoSolido.STAVES -> {
                var y = 72f
                while (y < h - 24f) {
                    canvas.drawLine(0f, y, w, y, paintLinea)
                    y += 24f
                }
                if (fondo.estilo == EstiloFondoSolido.LINED) {
                    val pMargen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = 0xFFE5B5B5.toInt()
                        strokeWidth = 0.9f
                    }
                    val xMargen = if (fondo.config?.contains("m1=-") == true) w - 72f else 72f
                    canvas.drawLine(xMargen, 0f, xMargen, h, pMargen)
                }
            }
            EstiloFondoSolido.DOTTED, EstiloFondoSolido.ISODOTTED -> {
                val pPunto = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFFCBC6BC.toInt()
                    style = Paint.Style.FILL
                }
                var y = paso
                while (y < h) {
                    var x = paso
                    while (x < w) {
                        canvas.drawCircle(x, y, 0.7f, pPunto)
                        x += paso
                    }
                    y += paso
                }
            }
            EstiloFondoSolido.PLAIN -> Unit
        }
    }

    // --- Integración remota con PC (GET /api/buscar y GET /archivo/<id>) ---

    fun consultarNotasRemotas(
        consulta: String = "",
        materiaNombre: String = "",
    ): ResultadoRemotoPc {
        val hosts = listOf(Envio.direccion(app, Envio.PC1), Envio.direccion(app, Envio.PC2))
            .filter { it.isNotBlank() }
        if (hosts.isEmpty()) return ResultadoRemotoPc(null, emptyList())

        val clave = Envio.clave(app)
        val params = ArrayList<String>()
        if (consulta.isNotBlank()) {
            params.add("q=" + URLEncoder.encode(consulta.trim(), "UTF-8"))
        }
        if (materiaNombre.isNotBlank() && !materiaNombre.equals("Todas", ignoreCase = true)) {
            params.add("materia=" + URLEncoder.encode(materiaNombre.trim(), "UTF-8"))
        }
        val query = if (params.isEmpty()) "" else "?" + params.joinToString("&")

        for (host in hosts) {
            try {
                val jsonTexto = peticionGetTexto(host, "/api/buscar$query", clave)
                val notas = parsearNotasRemotasJson(jsonTexto, host)
                return ResultadoRemotoPc(hostConectado = host, notas = notas)
            } catch (_: Exception) {
                // Probar siguiente PC configurada
            }
        }
        return ResultadoRemotoPc(null, emptyList())
    }

    @Throws(IOException::class)
    fun descargarArchivoRemoto(nota: NotaRemotaPc): File {
        val clave = Envio.clave(app)
        val nombreOrig = nota.ruta.substringAfterLast('/').substringAfterLast('\\')
            .ifBlank { "${nota.titulo}.${nota.tipo}" }
        val nombreSeguro = "${nota.idPc}_" + nombreOrig.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val destino = File(carpetaCacheRemoto, nombreSeguro)
        val temporal = File(carpetaCacheRemoto, "$nombreSeguro.part")

        val url = URL("http://${nota.hostPc}/archivo/${nota.idPc}")
        val con = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 5000
            readTimeout = 30000
            if (clave.isNotBlank()) setRequestProperty("X-Clave", clave)
        }
        try {
            val code = con.responseCode
            if (code != 200) {
                throw IOException("La PC respondió HTTP $code al descargar el archivo")
            }
            con.inputStream.use { entrada ->
                FileOutputStream(temporal).use { salida ->
                    entrada.copyTo(salida, 64 * 1024)
                }
            }
            if (!temporal.renameTo(destino)) {
                temporal.copyTo(destino, overwrite = true)
                temporal.delete()
            }
            return destino
        } catch (e: IOException) {
            temporal.delete()
            throw e
        } finally {
            con.disconnect()
        }
    }

    @Throws(IOException::class)
    fun importarNotaRemotaParaAnotar(
        nota: NotaRemotaPc,
        materiaCorta: String,
        materiaNombre: String,
    ): RegistroCuaderno {
        val descargado = descargarArchivoRemoto(nota)
        val ext = descargado.extension.lowercase(Locale.ROOT)
        return when {
            ext == "pdf" || nota.tipo.equals("pdf", ignoreCase = true) ->
                importarPdfDesdeArchivo(descargado, nota.titulo, materiaCorta, materiaNombre)
            ext == "xopp" || nota.tipo.equals("xopp", ignoreCase = true) ->
                importarXoppDesdeArchivo(descargado, nota.titulo, materiaCorta, materiaNombre)
            ext in setOf("png", "jpg", "jpeg", "webp", "bmp") || nota.tipo.equals("imagen", ignoreCase = true) ->
                importarImagenDesdeArchivo(descargado, nota.titulo, materiaCorta, materiaNombre)
            else -> throw IOException("Formato .$ext solo disponible para lectura (usa Descargar y abrir)")
        }
    }

    // --- Utilidades internas ---

    private fun peticionGetTexto(host: String, ruta: String, clave: String): String {
        val con = (URL("http://$host$ruta").openConnection() as HttpURLConnection).apply {
            connectTimeout = 3500
            readTimeout = 8000
            if (clave.isNotBlank()) setRequestProperty("X-Clave", clave)
        }
        try {
            if (con.responseCode != 200) {
                throw IOException("HTTP ${con.responseCode}")
            }
            return con.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            con.disconnect()
        }
    }

    private fun nombreArchivoDesdeUri(uri: Uri): String {
        try {
            app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val nombre = c.getString(0)
                    if (!nombre.isNullOrBlank()) return nombre
                }
            }
        } catch (_: Exception) {
            // Ignorar proveedores sin OpenableColumns
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "Documento"
    }

    private fun quitarExtension(nombre: String): String {
        val idx = nombre.lastIndexOf('.')
        return if (idx > 0) nombre.substring(0, idx) else nombre
    }

    private fun renderizarPreviewPdfPagina(page: PdfRenderer.Page): ByteArray {
        val maxW = 360f
        val maxH = 240f
        val escala = min(maxW / page.width.toFloat(), maxH / page.height.toFloat()).coerceAtLeast(0.1f)
        val w = max(64, (page.width * escala).roundToInt())
        val h = max(64, (page.height * escala).roundToInt())
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        try {
            bmp.eraseColor(0xFFFAF8F4.toInt())
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            val baos = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.PNG, 92, baos)
            return baos.toByteArray()
        } finally {
            bmp.recycle()
        }
    }

    private fun generarPreviewPlantillaPng(
        dim: DimensionesPagina,
        fondo: FondoPagina.Solido,
    ): ByteArray {
        val w = 360
        val h = 240
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bmp)
            val colorFondo = if (fondo.colorArgb == ConstantesXopp.COLOR_PAPEL_BLANCO_ARGB) {
                0xFFFAF8F4.toInt()
            } else {
                fondo.colorArgb
            }
            canvas.drawColor(colorFondo)

            val pLinea = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFE4E0D8.toInt()
                strokeWidth = 1.2f
            }
            val paso = if (dim.esHorizontal) 18f else 20f
            when (fondo.estilo) {
                EstiloFondoSolido.GRAPH, EstiloFondoSolido.ISOGRAPH -> {
                    var x = paso
                    while (x < w) {
                        canvas.drawLine(x, 0f, x, h.toFloat(), pLinea)
                        x += paso
                    }
                    var y = paso
                    while (y < h) {
                        canvas.drawLine(0f, y, w.toFloat(), y, pLinea)
                        y += paso
                    }
                }
                EstiloFondoSolido.RULED, EstiloFondoSolido.LINED, EstiloFondoSolido.STAVES -> {
                    var y = 26f
                    while (y < h) {
                        canvas.drawLine(0f, y, w.toFloat(), y, pLinea)
                        y += 22f
                    }
                    if (fondo.estilo == EstiloFondoSolido.LINED) {
                        val pMargen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = 0xFFE5B5B5.toInt()
                            strokeWidth = 1.6f
                        }
                        val xMargen = if (fondo.config?.contains("m1=-") == true) w - 52f else 52f
                        canvas.drawLine(xMargen, 0f, xMargen, h.toFloat(), pMargen)
                    }
                }
                EstiloFondoSolido.DOTTED, EstiloFondoSolido.ISODOTTED -> {
                    val pPunto = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = 0xFFCBC6BC.toInt()
                        style = Paint.Style.FILL
                    }
                    var y = paso
                    while (y < h) {
                        var x = paso
                        while (x < w) {
                            canvas.drawCircle(x, y, 1.5f, pPunto)
                            x += paso
                        }
                        y += paso
                    }
                }
                EstiloFondoSolido.PLAIN -> Unit
            }
            val baos = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.PNG, 90, baos)
            return baos.toByteArray()
        } finally {
            bmp.recycle()
        }
    }

    private fun escalarBitmapAPng(bmp: Bitmap, maxW: Int, maxH: Int): ByteArray {
        val escala = min(maxW.toFloat() / bmp.width, maxH.toFloat() / bmp.height).coerceAtMost(1f)
        val w = max(1, (bmp.width * escala).roundToInt())
        val h = max(1, (bmp.height * escala).roundToInt())
        val escalado = Bitmap.createScaledBitmap(bmp, w, h, true)
        try {
            val baos = ByteArrayOutputStream()
            escalado.compress(Bitmap.CompressFormat.PNG, 90, baos)
            return baos.toByteArray()
        } finally {
            if (escalado !== bmp) escalado.recycle()
        }
    }

    companion object {
        fun parsearNotasRemotasJson(jsonTexto: String, hostPc: String): List<NotaRemotaPc> {
            val arr = JSONArray(jsonTexto)
            val lista = ArrayList<NotaRemotaPc>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val etiqArr = o.optJSONArray("etiquetas")
                val etiqs = ArrayList<String>()
                if (etiqArr != null) {
                    for (j in 0 until etiqArr.length()) {
                        val s = etiqArr.optString(j)
                        if (s.isNotBlank()) etiqs.add(s)
                    }
                }
                lista.add(
                    NotaRemotaPc(
                        idPc = o.optInt("id"),
                        hostPc = hostPc,
                        ruta = o.optString("ruta"),
                        titulo = o.optString("titulo").ifBlank { "Sin título" },
                        materia = o.optString("materia").ifBlank { "Sin clasificar" },
                        fecha = o.optString("fecha"),
                        tipo = o.optString("tipo").ifBlank { "pdf" },
                        kb = o.optInt("kb"),
                        huella = o.optString("huella"),
                        etiquetas = etiqs,
                        extracto = o.optString("extracto"),
                    )
                )
            }
            return lista
        }

        fun fechaIsoDe(ms: Long): String {
            val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply {
                timeZone = TimeZone.getDefault()
            }
            return sdf.format(Date(ms))
        }

        fun tituloPorDefecto(ms: Long): String {
            val sdf = SimpleDateFormat("d MMM · HH:mm", Locale.forLanguageTag("es")).apply {
                timeZone = TimeZone.getDefault()
            }
            return "Apunte ${sdf.format(Date(ms))}"
        }

        fun sha256Archivo(archivo: File): String {
            if (!archivo.isFile) return ""
            val md = MessageDigest.getInstance("SHA-256")
            FileInputStream(archivo).use { fis ->
                val buf = ByteArray(32 * 1024)
                var n: Int
                while (fis.read(buf).also { n = it } > 0) {
                    md.update(buf, 0, n)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
