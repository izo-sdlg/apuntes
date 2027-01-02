package com.conexion.apuntes.datos

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.conexion.apuntes.Drive
import com.conexion.apuntes.Envio
import com.conexion.apuntes.documento.CodecXopp
import com.conexion.apuntes.documento.ConstantesXopp
import com.conexion.apuntes.documento.DimensionesPagina
import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.EscritorJournalDebounced
import com.conexion.apuntes.documento.EstiloFondoSolido
import com.conexion.apuntes.documento.ExportadorPdf
import com.conexion.apuntes.documento.FondoPagina
import com.conexion.apuntes.documento.GeneradorIds
import com.conexion.apuntes.documento.JournalAutoguardado
import com.conexion.apuntes.documento.desdeContexto
import com.conexion.apuntes.documento.OrientacionPagina
import com.conexion.apuntes.documento.Pagina
import com.conexion.apuntes.documento.TamanoHojaPreset
import com.conexion.apuntes.motor.RenderizadorPreview
import com.conexion.apuntes.motor.UtilAudioXopp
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

enum class OrigenNotaRemota { PC_WIFI, GOOGLE_DRIVE }

/**
 * Representación de una nota remota disponible desde la PC (`GET /api/buscar`) o desde
 * Google Drive (`Apuntes/Clases/<Materia>/<mes>/`).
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
    val origen: OrigenNotaRemota = OrigenNotaRemota.PC_WIFI,
    val driveFileId: String = "",
    val driveBgPdfFileId: String = "",
    val drivePdfFileId: String = "",
    val docIdRemoto: String = "",
    val driveThumbnailLink: String = "",
    val driveAudioFileIds: Map<String, String> = emptyMap(),
)

data class ResultadoRemotoPc(
    val hostConectado: String?,
    val notas: List<NotaRemotaPc>,
)

/** Resultado de compilar en segundo plano `doc.xopp` + `preview.png` y actualizar SQLite (`F3.8`). */
data class ResultadoCompilacionCuaderno(
    val docId: String,
    val archivoXopp: File,
    val archivoPreview: File?,
    val hashLocal: String,
    val modificadoMs: Long,
    val paginas: Int,
    val estiloPapel: String,
    val tienePdfFondo: Boolean,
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

    private val carpetaCachePreviewsDrive: File
        get() = File(app.filesDir, "cache_previews_drive").apply { mkdirs() }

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
        archivoBgPdfOpcional: File? = null,
        docIdOpcional: String? = null,
        driveXoppId: String = "",
        drivePdfId: String = "",
        driveBgId: String = "",
        estadoInicialSync: String = EstadoSync.LOCAL,
    ): RegistroCuaderno {
        val ahoraMs = System.currentTimeMillis()
        val docIdLimpio = docIdOpcional?.trim()?.takeIf {
            it.isNotEmpty() && bd.obtener(it) == null
        }
        val docId = docIdLimpio ?: GeneradorIds.generarDocId()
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
        if (archivoBgPdfOpcional != null && archivoBgPdfOpcional.isFile && archivoBgPdfOpcional.length() > 0L) {
            archivoBgPdfOpcional.copyTo(rutas.archivoBgPdf, overwrite = true)
        }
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
            estadoSync = estadoInicialSync,
            driveXoppId = driveXoppId,
            drivePdfId = drivePdfId,
            driveBgId = driveBgId,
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
                        estadoSync = if (reg?.estadoSync == EstadoSync.SINCRONIZADO) EstadoSync.LOCAL else (reg?.estadoSync ?: EstadoSync.LOCAL),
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
            bd.actualizarEstadoSync(docId, EstadoSync.LOCAL)
        }
        return ok
    }

    fun eliminarCuaderno(docId: String): Boolean {
        Envio.cancelarPendientesDeDoc(app, docId)
        val borradoBd = bd.eliminar(docId)
        journal.eliminarCuaderno(docId)
        return borradoBd
    }

    /**
     * Elimina un cuaderno local Y propaga la baja a Google Drive:
     * 1. Cancela cualquier entrega pendiente en cola `Envio` para este `docId`.
     * 2. Envía a la papelera de Drive los archivos conocidos (`Clases/` y `Apuntes-tableta/`).
     * 3. Registra la baja en `Apuntes/eliminados.json` para propagarla a PC y Laptop.
     * 4. Borra el registro local en SQLite y disco.
     */
    fun eliminarCuadernoConDrive(
        docId: String,
        notasDriveConocidas: List<NotaRemotaPc> = emptyList(),
    ): Boolean {
        val reg = bd.obtener(docId)
        Envio.cancelarPendientesDeDoc(app, docId)
        val borradoBd = bd.eliminar(docId)
        journal.eliminarCuaderno(docId)

        if (reg != null && Drive.autorizado(app)) {
            val idsPapelera = LinkedHashSet<String>()
            listOf(
                reg.driveXoppId,
                reg.drivePdfId,
                reg.driveBgId,
                Drive.fileIdGuardado(app, docId, Envio.ROL_XOPP),
                Drive.fileIdGuardado(app, docId, Envio.ROL_PDF),
                Drive.fileIdGuardado(app, docId, Envio.ROL_BGPDF),
            ).filter { it.isNotBlank() }.forEach { idsPapelera.add(it) }

            // Buscar pareja en `Apuntes/Clases/` (ya listada o consultando Drive si hace falta)
            val listaClases = notasDriveConocidas.ifEmpty {
                try { consultarNotasDrive().orEmpty() } catch (_: Throwable) { emptyList() }
            }
            val pareja = buscarParejaDriveParaLocal(reg, listaClases)
            if (pareja != null) {
                listOf(pareja.driveFileId, pareja.drivePdfFileId, pareja.driveBgPdfFileId)
                    .filter { it.isNotBlank() }
                    .forEach { idsPapelera.add(it) }
            }

            for (fid in idsPapelera) {
                try {
                    Drive.enviarAPapelera(app, fid)
                } catch (_: Throwable) {
                }
            }
            Drive.eliminarEnBuzonPorDocONombre(app, docId, reg.titulo)

            registrarBajasEnDrive(
                listOf(
                    ManifiestoSincronizacionDrive.crearRegistroBaja(
                        docId = reg.docId,
                        titulo = reg.titulo,
                        nombreArchivo = "${reg.titulo}.xopp",
                        materia = reg.materiaNombre.ifBlank { reg.materiaCorta },
                        eliminadoUtc = System.currentTimeMillis(),
                    ),
                ),
            )
        }
        return borradoBd
    }

    /** Elimina un apunte remoto de Google Drive (`Apuntes/Clases/`) enviándolo a papelera + `eliminados.json`. */
    fun eliminarNotaRemotaDrive(nota: NotaRemotaPc): Boolean {
        if (nota.origen != OrigenNotaRemota.GOOGLE_DRIVE || !Drive.autorizado(app)) return false
        var ok = false
        val ids = listOf(nota.driveFileId, nota.drivePdfFileId, nota.driveBgPdfFileId)
            .filter { it.isNotBlank() }
            .distinct()
        for (fid in ids) {
            try {
                if (Drive.enviarAPapelera(app, fid)) ok = true
            } catch (_: Throwable) {
            }
        }
        if (nota.docIdRemoto.isNotBlank()) {
            Drive.eliminarEnBuzonPorDocONombre(app, nota.docIdRemoto, nota.titulo)
        }
        registrarBajasEnDrive(
            listOf(
                ManifiestoSincronizacionDrive.crearRegistroBaja(
                    docId = nota.docIdRemoto,
                    titulo = nota.titulo,
                    nombreArchivo = nota.ruta.substringAfterLast('/'),
                    materia = nota.materia,
                    eliminadoUtc = System.currentTimeMillis(),
                ),
            ),
        )
        return ok
    }

    /**
     * Sincroniza `Apuntes/materias.json` con Google Drive:
     * - Si el manifiesto remoto es más reciente que el local, aplica materias + ocultas (ocultando
     *   incluso materias de fábrica que se borraron en PC o Laptop).
     * - Si aún no existe en Drive y la tableta tiene cambios locales, lo publica.
     */
    fun sincronizarMateriasConDrive(baseActual: List<Pair<String, String>> = emptyList()): Boolean {
        if (!Drive.tieneAccesoLecturaClases(app)) return false
        return try {
            val texto = Drive.leerTextoEnCarpetaApuntes(app, ManifiestoSincronizacionDrive.ARCHIVO_MATERIAS)
            if (texto.isNullOrBlank()) {
                if (GestorMaterias.leerSyncUtc(app) > 0L) {
                    publicarMateriasEnDrive(baseActual)
                }
                false
            } else {
                val remoto = ManifiestoSincronizacionDrive.decodificarMateriasJson(texto) ?: return false
                val aplico = GestorMaterias.aplicarManifiestoDesdeDrive(app, remoto)
                migrarCuadernosDeMateriasOcultas()
                aplico
            }
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Reasigna automáticamente a «Sin clasificar» cualquier cuaderno local cuya materia fue eliminada/ocultada
     * (`materias.json`) o provenga de una colisión de Drive (`Calc (1)`), sin borrar jamás apuntes (`F5.A9`).
     */
    fun migrarCuadernosDeMateriasOcultas(): Int {
        var migrados = 0
        for (reg in bd.listarTodos()) {
            val esReservada = GestorMaterias.esNombreReservado(reg.materiaNombre) && reg.materiaCorta.isBlank()
            if (esReservada) continue
            val oculta = GestorMaterias.estaOculta(app, reg.materiaNombre, reg.materiaCorta) ||
                ManifiestoSincronizacionDrive.esNombreColisionDrive(reg.materiaNombre) ||
                ManifiestoSincronizacionDrive.esNombreColisionDrive(reg.materiaCorta)
            if (oculta) {
                bd.cambiarMateria(reg.docId, "", "Sin clasificar")
                migrados++
            }
        }
        return migrados
    }

    /** Publica las materias y materias ocultas actuales en `Apuntes/materias.json` de Google Drive. */
    fun publicarMateriasEnDrive(baseActual: List<Pair<String, String>> = emptyList()): Boolean {
        if (!Drive.tieneAccesoLecturaClases(app)) return false
        return try {
            val man = GestorMaterias.exportarManifiesto(app, baseActual)
            val json = ManifiestoSincronizacionDrive.codificarMateriasJson(man)
            Drive.escribirTextoEnCarpetaApuntes(app, ManifiestoSincronizacionDrive.ARCHIVO_MATERIAS, json)
        } catch (_: Throwable) {
            false
        }
    }

    private fun registrarBajasEnDrive(nuevas: List<RegistroBajaNota>) {
        if (nuevas.isEmpty() || !Drive.tieneAccesoLecturaClases(app)) return
        try {
            val previoTxt = Drive.leerTextoEnCarpetaApuntes(app, ManifiestoSincronizacionDrive.ARCHIVO_ELIMINADOS)
            val actual = if (!previoTxt.isNullOrBlank()) {
                ManifiestoSincronizacionDrive.decodificarEliminadosJson(previoTxt) ?: ManifiestoEliminadosDrive()
            } else {
                ManifiestoEliminadosDrive()
            }
            val actualizado = ManifiestoSincronizacionDrive.registrarBajas(actual, nuevas)
            Drive.escribirTextoEnCarpetaApuntes(
                app,
                ManifiestoSincronizacionDrive.ARCHIVO_ELIMINADOS,
                ManifiestoSincronizacionDrive.codificarEliminadosJson(actualizado),
            )
        } catch (_: Throwable) {
        }
    }

    /**
     * Propaga bajas desde PC/Laptop/Drive hacia la tableta:
     * 1. Aplica `Apuntes/eliminados.json` (tombstones más recientes que la última edición local).
     * 2. Reconcilia cuadernos previamente sincronizados (`estadoSync == SINCRONIZADO` o `driveXoppId`
     *    no vacío, sin cola pendiente ni `journal.bin`) que ya desaparecieron tanto de `Apuntes/Clases/`
     *    como de `Apuntes-tableta/` (purgando notas borradas en PC/Laptop sin tocar borradores `Local`).
     *
     * @return lista de `docId` eliminados localmente (para cerrar pestañas abiertas en el Editor).
     */
    fun sincronizarBajasDesdeDrive(notasDrive: List<NotaRemotaPc>): List<String> {
        if (!Drive.tieneAccesoLecturaClases(app)) return emptyList()
        val locales = bd.listarTodos()
        if (locales.isEmpty()) return emptyList()

        val bajas = try {
            val txt = Drive.leerTextoEnCarpetaApuntes(app, ManifiestoSincronizacionDrive.ARCHIVO_ELIMINADOS)
            if (!txt.isNullOrBlank()) {
                ManifiestoSincronizacionDrive.decodificarEliminadosJson(txt)?.bajas.orEmpty()
            } else {
                emptyList()
            }
        } catch (_: Throwable) {
            emptyList()
        }

        // Consultar buzón Apuntes-tableta/ una sola vez para proteger apuntes recién subidos aún sin archivar
        var nombresEnBuzon: Set<String>? = null
        fun obtenerBuzon(): Set<String> {
            val existente = nombresEnBuzon
            if (existente != null) return existente
            val cargado = Drive.listarNombresEnBuzonTableta(app)
            nombresEnBuzon = cargado
            return cargado
        }

        val eliminados = ArrayList<String>()
        for (reg in locales) {
            val pendientes = Envio.destinosPendientesDeDoc(app, reg.docId)
            val tienePendienteDrive = Envio.DRIVE in pendientes
            val tieneJournal = journal.existeJournal(reg.docId)
            if (tienePendienteDrive || tieneJournal) continue

            // Caso A: baja explícita registrada en Apuntes/eliminados.json
            val baja = ManifiestoSincronizacionDrive.buscarBajaAplicable(
                bajas = bajas,
                docId = reg.docId,
                titulo = reg.titulo,
                materia = reg.materiaNombre.ifBlank { reg.materiaCorta },
                modificadoLocalMs = reg.modificadoMs,
            )
            if (baja != null) {
                bd.eliminar(reg.docId)
                journal.eliminarCuaderno(reg.docId)
                eliminados.add(reg.docId)
                continue
            }

            // Caso B: cuaderno ya sincronizado anteriormente con Drive que desapareció de Clases/ y Apuntes-tableta/
            val fueSincronizadoDrive = reg.estadoSync == EstadoSync.SINCRONIZADO ||
                reg.driveXoppId.isNotBlank() ||
                Drive.fileIdGuardado(app, reg.docId, Envio.ROL_XOPP).isNotBlank()
            if (!fueSincronizadoDrive) continue

            val sigueEnClases = buscarParejaDriveParaLocal(reg, notasDrive) != null
            if (sigueEnClases) continue

            val buzon = obtenerBuzon()
            val titNorm = ManifiestoSincronizacionDrive.normalizarTituloNota(reg.titulo)
            val idClave = "id:${reg.docId.lowercase(Locale.ROOT)}"
            val sigueEnBuzon = idClave in buzon || (titNorm.isNotEmpty() && titNorm in buzon)
            if (!sigueEnBuzon) {
                bd.eliminar(reg.docId)
                journal.eliminarCuaderno(reg.docId)
                eliminados.add(reg.docId)
            }
        }
        return eliminados
    }

    /**
     * Compila atómicamente [snapshotDocumento] a `doc.xopp` + `preview.png` real de página 1,
     * embebe `<preview>` en el `.xopp` para Windows/Xournal++, actualiza [BaseDatosApuntes] y
     * compacta el `journal.bin` hasta [generacionSnapshot] (sin perder ni duplicar trazos
     * concurrentes).
     */
    @Throws(IOException::class)
    fun compilarCuadernoDesdeSnapshot(
        snapshotDocumento: Documento,
        paginaActual: Int = 1,
        escritorJournal: EscritorJournalDebounced? = null,
        generacionSnapshot: Long = 0L,
        marcarLocalSiEstabaSincronizado: Boolean = true,
    ): ResultadoCompilacionCuaderno {
        val docId = snapshotDocumento.docId
        val rutas = journal.rutas(docId)
        rutas.asegurarDirectorio()

        val bgPdf = rutas.archivoBgPdf.takeIf { it.isFile }
        val previewReal = RenderizadorPreview.renderizarDocumentoPng(
            documento = snapshotDocumento,
            archivoXopp = rutas.archivoXopp,
            archivoBgPdf = bgPdf,
        )
        val previewFinal = previewReal
            ?: snapshotDocumento.previewPng
            ?: journal.leerPreviewPng(docId)

        if (previewFinal != null && previewFinal.isNotEmpty()) {
            snapshotDocumento.previewPng = previewFinal
        }

        val ahoraMs = max(System.currentTimeMillis(), snapshotDocumento.modificadoUtc)
        snapshotDocumento.modificadoUtc = ahoraMs

        CodecXopp.escribirArchivo(snapshotDocumento, rutas.archivoXopp)
        val archivoPreview = if (previewFinal != null && previewFinal.isNotEmpty()) {
            journal.guardarPreviewPng(docId, previewFinal)
        } else {
            rutas.archivoPreview.takeIf { it.isFile }
        }

        if (escritorJournal != null) {
            escritorJournal.confirmarCompilacionHasta(docId, generacionSnapshot)
        } else {
            journal.limpiarJournal(docId)
        }

        val hash = sha256Archivo(rutas.archivoXopp)
        val tienePdf = snapshotDocumento.paginas.any { it.fondo is FondoPagina.Pdf }
        val estilo = when (val f = snapshotDocumento.paginas.firstOrNull()?.fondo) {
            is FondoPagina.Solido -> f.estilo.valorXopp
            is FondoPagina.Pdf -> "pdf"
            else -> "plain"
        }
        val totalPaginas = snapshotDocumento.cantidadPaginas.coerceAtLeast(1)

        bd.actualizarTrasCompilacion(
            docId = docId,
            paginas = totalPaginas,
            paginaActual = paginaActual.coerceIn(1, totalPaginas),
            estiloPapel = estilo,
            tienePdfFondo = tienePdf,
            modificadoMs = ahoraMs,
            hashLocal = hash,
            rutaPreview = archivoPreview?.absolutePath.orEmpty(),
            marcarLocalSiEstabaSincronizado = marcarLocalSiEstabaSincronizado,
        )

        return ResultadoCompilacionCuaderno(
            docId = docId,
            archivoXopp = rutas.archivoXopp,
            archivoPreview = archivoPreview,
            hashLocal = hash,
            modificadoMs = ahoraMs,
            paginas = totalPaginas,
            estiloPapel = estilo,
            tienePdfFondo = tienePdf,
        )
    }

    /**
     * Compila el cuaderno desde [snapshotDocumento] (`doc.xopp` + `preview.png` real), exporta
     * el `.pdf` vectorial (`doc.pdf`) y dispara el lote dual (`.xopp` + `.pdf` + opcional
     * `.xopp.bg.pdf`) por `doc_id` hacia PC1, PC2 y Google Drive (`F3.8`).
     */
    @Throws(IOException::class)
    fun sincronizarCuadernoDesdeSnapshot(
        snapshotDocumento: Documento,
        paginaActual: Int = 1,
        escritorJournal: EscritorJournalDebounced? = null,
        generacionSnapshot: Long = 0L,
    ): Pair<ResultadoCompilacionCuaderno, Envio.Resultado> {
        val compilado = compilarCuadernoDesdeSnapshot(
            snapshotDocumento = snapshotDocumento,
            paginaActual = paginaActual,
            escritorJournal = escritorJournal,
            generacionSnapshot = generacionSnapshot,
            marcarLocalSiEstabaSincronizado = false,
        )
        val reg = bd.obtener(compilado.docId)
        val rutas = journal.rutas(compilado.docId)
        val bgPdf = rutas.archivoBgPdf.takeIf { it.isFile }

        val tituloEnvio = reg?.titulo?.takeIf { it.isNotBlank() } ?: snapshotDocumento.titulo
        val materiaEnvio = resolverMateriaEnvio(reg, snapshotDocumento.materiaCorta)

        // Sincronizar únicamente el `.xopp` nativo (y `.xopp.bg.pdf` si anota un PDF de fondo),
        // sin generar ni subir un `.pdf` espejo duplicado.
        val ahoraIso = Envio.ahoraIsoUtc()
        Envio.encolarCuaderno(
            app,
            compilado.docId,
            tituloEnvio,
            materiaEnvio,
            ahoraIso,
            rutas.archivoXopp,
            null,
            bgPdf,
        )
        val audiosRef = UtilAudioXopp.archivosAudioReferenciados(snapshotDocumento)
            .mapNotNull { nombreAudio -> UtilAudioXopp.resolverArchivoAudioEnCarpeta(rutas.directorio, nombreAudio) }
        if (audiosRef.isNotEmpty()) {
            Envio.encolarAudiosCuaderno(
                app,
                compilado.docId,
                tituloEnvio,
                materiaEnvio,
                ahoraIso,
                audiosRef,
            )
        }
        val resultadoEnvio = Envio.enviarPendientes(app)
        if (Drive.autorizado(app) && Envio.DRIVE !in Envio.destinosPendientesDeDoc(app, compilado.docId)) {
            SincronizadorBidireccional.guardarHashBaseDriveGlobal(app, compilado.docId, md5Archivo(rutas.archivoXopp))
        }
        return compilado to resultadoEnvio
    }

    /**
     * Encola el `.xopp` (y opcional `.xopp.bg.pdf` si anota un PDF) por `doc_id` para PC y Drive,
     * disparando inmediatamente `Envio.enviarPendientes(app)` sin crear `.pdf` espejo duplicado.
     *
     * Si existen trazos recuperables en `journal.bin`, los compila primero en `doc.xopp` +
     * `preview.png` para no enviar una versión atrasada desde Biblioteca.
     */
    @Throws(IOException::class)
    fun sincronizarCuaderno(docId: String): Envio.Resultado {
        val reg = bd.obtener(docId)
            ?: throw IOException("No se encontró el cuaderno en el catálogo local")
        val rutas = journal.rutas(docId)
        if (!rutas.archivoXopp.isFile && !journal.existeJournal(docId)) {
            throw IOException("Falta el archivo doc.xopp del cuaderno")
        }

        val docBase = if (rutas.archivoXopp.isFile) {
            CodecXopp.leerArchivo(
                archivo = rutas.archivoXopp,
                docId = docId,
                tituloPorDefecto = reg.titulo,
                materiaCorta = reg.materiaCorta,
            )
        } else {
            Documento(docId = docId, titulo = reg.titulo, materiaCorta = reg.materiaCorta)
        }

        var docEfectivo = docBase
        if (journal.existeJournal(docId)) {
            val rec = journal.recuperar(docId, docBase, repararEnSitio = true).documento ?: docBase
            docEfectivo = rec
            compilarCuadernoDesdeSnapshot(
                snapshotDocumento = rec,
                paginaActual = reg.paginaActual,
                escritorJournal = null,
                generacionSnapshot = 0L,
                marcarLocalSiEstabaSincronizado = false,
            )
        }

        val bgPdf = rutas.archivoBgPdf.takeIf { it.isFile }
        val materiaEnvio = resolverMateriaEnvio(reg, reg.materiaCorta)

        val ahoraIso = Envio.ahoraIsoUtc()
        Envio.encolarCuaderno(
            app,
            reg.docId,
            reg.titulo,
            materiaEnvio,
            ahoraIso,
            rutas.archivoXopp,
            null,
            bgPdf,
        )
        val audiosRef = UtilAudioXopp.archivosAudioReferenciados(docEfectivo)
            .mapNotNull { nombreAudio -> UtilAudioXopp.resolverArchivoAudioEnCarpeta(rutas.directorio, nombreAudio) }
        if (audiosRef.isNotEmpty()) {
            Envio.encolarAudiosCuaderno(
                app,
                reg.docId,
                reg.titulo,
                materiaEnvio,
                ahoraIso,
                audiosRef,
            )
        }
        val resultadoEnvio = Envio.enviarPendientes(app)
        if (Drive.autorizado(app) && Envio.DRIVE !in Envio.destinosPendientesDeDoc(app, reg.docId)) {
            SincronizadorBidireccional.guardarHashBaseDriveGlobal(app, reg.docId, md5Archivo(rutas.archivoXopp))
        }
        return resultadoEnvio
    }

    // --- Integración remota con Google Drive (Apuntes/Clases/) y PC (:8787) ---

    /**
     * Lista los apuntes archivados por Windows en `Mi unidad/Apuntes/Clases/<Materia>/<mes>/`
     * directamente desde Google Drive (sin requerir misma red Wi-Fi con la PC).
     * Devuelve `null` si hubo error de red/autenticación (para conservar caché previa en UI).
     */
    fun consultarNotasDrive(): List<NotaRemotaPc>? {
        if (!Drive.tieneAccesoLecturaClases(app)) return emptyList()
        return try {
            val lista = Drive.listarApuntesClases(app).map { a ->
                NotaRemotaPc(
                    idPc = 0,
                    hostPc = "Google Drive",
                    ruta = a.rutaRelativa,
                    titulo = a.titulo.ifBlank { a.nombre },
                    materia = a.materia.ifBlank { "Sin clasificar" },
                    fecha = a.modificadoIso,
                    tipo = a.tipo,
                    kb = ((a.bytes + 1023L) / 1024L).toInt().coerceAtLeast(1),
                    huella = a.md5,
                    etiquetas = emptyList(),
                    extracto = "",
                    origen = OrigenNotaRemota.GOOGLE_DRIVE,
                    driveFileId = a.fileId,
                    driveBgPdfFileId = a.bgPdfFileId,
                    drivePdfFileId = a.pdfFileId,
                    docIdRemoto = a.docId,
                    driveThumbnailLink = a.thumbnailLink,
                    driveAudioFileIds = a.audioFileIds,
                )
            }
            try {
                android.util.Log.i("ApuntesDrive", "Apuntes/Clases listado OK: ${lista.size} apuntes")
            } catch (_: Throwable) {
            }
            lista
        } catch (e: Exception) {
            try {
                android.util.Log.w("ApuntesDrive", "Error listando Apuntes/Clases: ${e.message}")
            } catch (_: Throwable) {
            }
            null
        }
    }

    /**
     * Sincronización puntual de un cuaderno al abrirlo en el Editor: consulta `Apuntes/Clases/`
     * y descarga al instante cualquier edición más reciente hecha en PC/Laptop antes de trazar,
     * además de reconciliar clips `.m4a` faltantes en cualquier sentido (`F5.A11`).
     */
    fun sincronizarCuadernoDesdeDriveSiMasReciente(docId: String): Boolean {
        if (!Drive.tieneAccesoLecturaClases(app)) return false
        val reg = bd.obtener(docId) ?: return false
        if (Envio.DRIVE in Envio.destinosPendientesDeDoc(app, docId) || journal.existeJournal(docId)) {
            return false
        }
        val notasDrive = consultarNotasDrive() ?: return false
        val actualizadoDoc = sincronizarActualizacionesDesdeDrive(notasDrive, soloDocId = docId) > 0
        val pareja = buscarParejaDriveParaLocal(reg, notasDrive)
        var descAudio = 0
        if (pareja != null) {
            descAudio = reconciliarAudiosLocalesConDrive(reg, pareja).second
        }
        return actualizadoDoc || descAudio > 0
    }

    /**
     * Resuelve la subcarpeta de materia segura para subir a Drive / PC (`F5.A11`):
     * jamás filtra `"General"` ni materias ocultas/colisión cuando el cuaderno está en `Sin clasificar`.
     */
    fun resolverMateriaEnvio(reg: RegistroCuaderno?, fallbackMateriaCorta: String): String {
        val materiaNombre = reg?.materiaNombre.orEmpty()
        val materiaCruda = if (reg != null) {
            if (reg.materiaCorta.isBlank() &&
                (materiaNombre.isBlank() || GestorMaterias.esNombreReservado(materiaNombre))
            ) {
                ""
            } else {
                reg.materiaCorta
            }
        } else {
            fallbackMateriaCorta
        }
        if (materiaCruda.isBlank() ||
            materiaCruda.equals("General", ignoreCase = true) ||
            GestorMaterias.esNombreReservado(materiaCruda) ||
            GestorMaterias.estaOculta(app, materiaNombre, materiaCruda) ||
            ManifiestoSincronizacionDrive.esNombreColisionDrive(materiaCruda) ||
            ManifiestoSincronizacionDrive.esNombreColisionDrive(materiaNombre)
        ) {
            return ""
        }
        return materiaCruda
    }

    /**
     * Reconcilia los clips de audio `.m4a` referenciados en el `.xopp` local de [reg] contra los
     * archivos realmente presentes en la carpeta de [pareja] en Google Drive (`F5.A11`):
     * - Si un `.m4a` existe en Drive pero falta en la tableta -> lo descarga atómicamente.
     * - Si un `.m4a` existe en la tableta pero falta en `Apuntes/Clases/` de Drive -> fuerza su
     *   encolado y subida (respetando un cooldown de 60 s mientras Windows lo archiva).
     *
     * @return par `(subidos, descargados)`.
     */
    fun reconciliarAudiosLocalesConDrive(
        reg: RegistroCuaderno,
        pareja: NotaRemotaPc,
    ): Pair<Int, Int> {
        if (!Drive.autorizado(app) || pareja.origen != OrigenNotaRemota.GOOGLE_DRIVE) return 0 to 0
        val rutas = journal.rutas(reg.docId)
        if (!rutas.archivoXopp.isFile) return 0 to 0
        val requeridos = UtilAudioXopp.extraerNombresAudioDeXopp(rutas.archivoXopp)
        if (requeridos.isEmpty()) return 0 to 0

        val ahoraMs = System.currentTimeMillis()
        val prefs = Envio.prefs(app)
        val faltantesEnDrive = ArrayList<File>()
        var descargados = 0

        for (nombreAudio in requeridos) {
            val fidEnDrive = pareja.driveAudioFileIds[nombreAudio]
                ?: pareja.driveAudioFileIds.entries
                    .firstOrNull { it.key.equals(nombreAudio, ignoreCase = true) }
                    ?.value
            val localFile = UtilAudioXopp.resolverArchivoAudioEnCarpeta(rutas.directorio, nombreAudio)

            if (localFile == null && !fidEnDrive.isNullOrBlank()) {
                val destino = File(rutas.directorio, nombreAudio)
                try {
                    rutas.asegurarDirectorio()
                    Drive.descargarArchivo(app, fidEnDrive, destino)
                    if (destino.isFile && destino.length() > 0L) {
                        descargados++
                    }
                } catch (_: Throwable) {
                    destino.delete()
                }
            } else if (localFile != null && fidEnDrive.isNullOrBlank()) {
                if (Envio.tieneAudioPendienteEnCola(app, reg.docId, nombreAudio)) {
                    continue
                }
                val claveCooldown = PREF_AUDIO_REINTENTO_DRIVE + reg.docId + "_" + nombreAudio
                val ultimoIntento = prefs.getLong(claveCooldown, 0L)
                val yaSubido = Envio.yaFueSubidoAudio(app, reg.docId, nombreAudio, localFile.length())
                if (!yaSubido) {
                    if ((ahoraMs - ultimoIntento) >= COOLDOWN_REINTENTO_AUDIO_MS) {
                        faltantesEnDrive.add(localFile)
                    }
                } else if ((ahoraMs - ultimoIntento) >= COOLDOWN_VERIFICAR_BUZON_AUDIO_MS) {
                    val rolAudio = "${Envio.ROL_AUDIO}:$nombreAudio"
                    val enBuzon = Drive.existeEnBuzon(app, reg.docId, rolAudio)
                    if (enBuzon == false) {
                        faltantesEnDrive.add(localFile)
                    } else if (enBuzon == true) {
                        prefs.edit().putLong(claveCooldown, System.currentTimeMillis()).apply()
                    }
                }
            }
        }

        var subidos = 0
        if (faltantesEnDrive.isNotEmpty()) {
            try {
                val materiaEnvio = resolverMateriaEnvio(reg, reg.materiaCorta)
                val encolados = Envio.encolarAudiosCuaderno(
                    app,
                    reg.docId,
                    reg.titulo,
                    materiaEnvio,
                    Envio.ahoraIsoUtc(),
                    faltantesEnDrive,
                    true,
                )
                if (encolados > 0) {
                    val res = Envio.enviarPendientes(app)
                    val finMs = System.currentTimeMillis()
                    val ed = prefs.edit()
                    for (f in faltantesEnDrive) {
                        ed.putLong(PREF_AUDIO_REINTENTO_DRIVE + reg.docId + "_" + f.name, finMs)
                    }
                    ed.apply()
                    if (res.entregas > 0 || res.completados > 0) {
                        subidos = encolados
                    }
                }
            } catch (_: Throwable) {
            }
        }
        return subidos to descargados
    }

    /**
     * Sincronización bidireccional PC/Drive → Tablet:
     * Para cada cuaderno local ya existente en SQLite que NO tenga cambios locales sin subir
     * (cola Drive vacía y sin `journal.bin` pendiente), comprueba si `Apuntes/Clases/` en Drive
     * tiene una versión `.xopp` más reciente y con MD5 distinto; si es así, la descarga de forma
     * atómica, regenera su miniatura y actualiza SQLite para reflejar al instante los cambios de PC.
     */
    fun sincronizarActualizacionesDesdeDrive(
        notasDrive: List<NotaRemotaPc>,
        soloDocId: String? = null,
    ): Int {
        if (notasDrive.isEmpty()) return 0
        val locales = if (soloDocId != null) {
            listOfNotNull(bd.obtener(soloDocId))
        } else {
            bd.listarTodos()
        }
        if (locales.isEmpty()) return 0

        var actualizados = 0
        for (reg in locales) {
            val pareja = buscarParejaDriveParaLocal(reg, notasDrive) ?: continue
            val pendientes = Envio.destinosPendientesDeDoc(app, reg.docId)
            val tienePendienteDrive = Envio.DRIVE in pendientes
            val tieneJournal = journal.existeJournal(reg.docId)
            val rutas = journal.rutas(reg.docId)
            val md5Local = md5Archivo(rutas.archivoXopp)

            if (!debeActualizarLocalDesdeDrive(reg, md5Local, pareja, tienePendienteDrive, tieneJournal)) {
                continue
            }

            val tempXopp = File(carpetaCacheRemoto, "sync_drv_${reg.docId.take(16)}.xopp.part")
            val tempBg = File(carpetaCacheRemoto, "sync_drv_bg_${reg.docId.take(16)}.pdf.part")
            try {
                Drive.descargarArchivo(app, pareja.driveFileId, tempXopp)
                if (!tempXopp.isFile || tempXopp.length() == 0L) continue

                // Validar integridad completa antes de reemplazar el archivo local
                val doc = CodecXopp.leerArchivo(
                    archivo = tempXopp,
                    docId = reg.docId,
                    tituloPorDefecto = reg.titulo,
                    materiaCorta = reg.materiaCorta,
                )

                var bgPdfFinal: File? = rutas.archivoBgPdf.takeIf { it.isFile && it.length() > 0L }
                if (pareja.driveBgPdfFileId.isNotBlank() &&
                    (bgPdfFinal == null || pareja.driveBgPdfFileId != reg.driveBgId)
                ) {
                    try {
                        Drive.descargarArchivo(app, pareja.driveBgPdfFileId, tempBg)
                        if (tempBg.isFile && tempBg.length() > 0L) {
                            rutas.asegurarDirectorio()
                            if (rutas.archivoBgPdf.exists()) rutas.archivoBgPdf.delete()
                            if (!tempBg.renameTo(rutas.archivoBgPdf)) {
                                tempBg.copyTo(rutas.archivoBgPdf, overwrite = true)
                                tempBg.delete()
                            }
                            bgPdfFinal = rutas.archivoBgPdf
                        }
                    } catch (_: Throwable) {
                        tempBg.delete()
                    }
                }

                // Reemplazo atómico del .xopp local
                rutas.asegurarDirectorio()
                if (rutas.archivoXopp.exists()) rutas.archivoXopp.delete()
                if (!tempXopp.renameTo(rutas.archivoXopp)) {
                    tempXopp.copyTo(rutas.archivoXopp, overwrite = true)
                    tempXopp.delete()
                }
                journal.limpiarJournal(reg.docId)
                descargarAudiosFaltantesDesdeDrive(doc, rutas.directorio, pareja.driveAudioFileIds)

                // Regenerar miniatura real PNG para la Biblioteca
                val previewBytes = doc.previewPng
                    ?: RenderizadorPreview.renderizarDocumentoPng(doc, rutas.archivoXopp, bgPdfFinal)
                val rutaPreviewNueva = if (previewBytes != null && previewBytes.isNotEmpty()) {
                    journal.guardarPreviewPng(reg.docId, previewBytes).absolutePath
                } else {
                    reg.rutaPreview
                }

                val remotoMs = parsearIsoUtcMs(pareja.fecha).takeIf { it > 0L } ?: System.currentTimeMillis()
                val tienePdf = doc.paginas.any { it.fondo is FondoPagina.Pdf } || bgPdfFinal != null
                val estilo = (doc.paginas.firstOrNull()?.fondo as? FondoPagina.Solido)?.estilo?.valorXopp
                    ?: if (tienePdf) "pdf" else reg.estiloPapel
                val actualizado = reg.copy(
                    paginas = doc.cantidadPaginas.coerceAtLeast(1),
                    tienePdfFondo = tienePdf,
                    formato = if (tienePdf) "PDF + .xopp" else ".xopp + PDF",
                    modificadoMs = remotoMs,
                    hashLocal = sha256Archivo(rutas.archivoXopp),
                    driveXoppId = pareja.driveFileId,
                    drivePdfId = pareja.drivePdfFileId.ifBlank { reg.drivePdfId },
                    driveBgId = pareja.driveBgPdfFileId.ifBlank { reg.driveBgId },
                    estadoSync = EstadoSync.SINCRONIZADO,
                    rutaPreview = rutaPreviewNueva,
                    estiloPapel = estilo,
                    paginaActual = reg.paginaActual.coerceIn(1, doc.cantidadPaginas.coerceAtLeast(1)),
                )
                bd.guardar(actualizado)
                actualizados++
                try {
                    android.util.Log.i(
                        "ApuntesDrive",
                        "Actualizado cuaderno local '${reg.titulo}' desde Drive (${pareja.fecha})",
                    )
                } catch (_: Throwable) {
                }
            } catch (e: Throwable) {
                try {
                    android.util.Log.w(
                        "ApuntesDrive",
                        "No se pudo actualizar '${reg.titulo}' desde Drive: ${e.message}",
                    )
                } catch (_: Throwable) {
                }
            } finally {
                tempXopp.delete()
                tempBg.delete()
            }
        }
        return actualizados
    }

    /** Descarga clips `.m4a` referenciados en [doc] que aún no existan en [directorioCuaderno] (`F5.A10`). */
    private fun descargarAudiosFaltantesDesdeDrive(
        doc: Documento,
        directorioCuaderno: File,
        audioFileIds: Map<String, String>,
    ) {
        if (audioFileIds.isEmpty()) return
        val requeridos = UtilAudioXopp.archivosAudioReferenciados(doc)
        if (requeridos.isEmpty()) return
        directorioCuaderno.mkdirs()
        for (nombre in requeridos) {
            val destino = File(directorioCuaderno, nombre)
            if (destino.isFile && destino.length() > 0L) continue
            val fid = audioFileIds[nombre]
                ?: audioFileIds.entries.firstOrNull { it.key.equals(nombre, ignoreCase = true) }?.value
                ?: continue
            try {
                Drive.descargarArchivo(app, fid, destino)
            } catch (_: Throwable) {
                destino.delete()
            }
        }
    }

    /** Devuelve la ruta de miniatura cacheada localmente para una nota de Drive, o `""` si aún no existe. */
    fun rutaPreviewDriveCacheada(nota: NotaRemotaPc): String {
        if (nota.origen != OrigenNotaRemota.GOOGLE_DRIVE || nota.driveFileId.isBlank()) return ""
        val f = archivoPreviewDrive(nota)
        return if (f.isFile && f.length() > 0L) f.absolutePath else ""
    }

    /**
     * Garantiza una miniatura real local (PNG/JPEG) para una nota de Google Drive:
     * - Si Google Drive expone `thumbnailLink` (PDFs, imágenes o `.xopp` con `.pdf` emparejado),
     *   descarga la miniatura oficial (`=s480`, ~15–25 KB).
     * - Si es `.xopp` sin `thumbnailLink` (y pesa <= 8 MB), descarga temporalmente el `.xopp`
     *   y extrae su `<preview>` PNG embebido (o renderiza la página 1 con [RenderizadorPreview]).
     */
    fun asegurarPreviewDrive(nota: NotaRemotaPc): String? {
        if (nota.origen != OrigenNotaRemota.GOOGLE_DRIVE || nota.driveFileId.isBlank()) return null
        val destino = archivoPreviewDrive(nota)
        if (destino.isFile && destino.length() > 0L) return destino.absolutePath

        // 1. Miniatura oficial de Google Drive (rápida y ligera para PDF, imagen o .xopp+.pdf)
        if (nota.driveThumbnailLink.isNotBlank()) {
            if (Drive.descargarThumbnail(app, nota.driveThumbnailLink, destino)) {
                return destino.absolutePath
            }
        }

        // 2. Cuaderno .xopp puro sin thumbnailLink: extraer <preview> PNG del .xopp (<= 8 MB)
        if (nota.tipo.equals("xopp", ignoreCase = true) && nota.kb <= 8 * 1024) {
            val tempXopp = File(carpetaCacheRemoto, "prev_${nota.driveFileId.take(16)}.xopp")
            try {
                Drive.descargarArchivo(app, nota.driveFileId, tempXopp)
                if (!tempXopp.isFile || tempXopp.length() == 0L) return null
                val previewDirecto = extraerPreviewPngDeXopp(tempXopp)
                val bytesPng = if (previewDirecto != null && previewDirecto.isNotEmpty()) {
                    previewDirecto
                } else {
                    val doc = CodecXopp.leerArchivo(
                        archivo = tempXopp,
                        docId = nota.docIdRemoto.ifBlank { nota.driveFileId },
                        tituloPorDefecto = nota.titulo,
                        materiaCorta = nota.materia,
                    )
                    doc.previewPng ?: RenderizadorPreview.renderizarDocumentoPng(doc, tempXopp, null)
                }
                if (bytesPng != null && bytesPng.isNotEmpty()) {
                    val tmpOut = File(destino.parentFile, "${destino.name}.part")
                    FileOutputStream(tmpOut).use { it.write(bytesPng) }
                    if (destino.exists()) destino.delete()
                    if (!tmpOut.renameTo(destino)) {
                        tmpOut.copyTo(destino, overwrite = true)
                        tmpOut.delete()
                    }
                    if (destino.isFile && destino.length() > 0L) {
                        return destino.absolutePath
                    }
                }
            } catch (_: Throwable) {
                // Sin miniatura disponible: conservar respaldo vectorial sin fallar.
            } finally {
                tempXopp.delete()
            }
        }
        return null
    }

    private fun archivoPreviewDrive(nota: NotaRemotaPc): File {
        val idLimpio = nota.driveFileId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val verBase = nota.huella.ifBlank { nota.fecha }.replace(Regex("[^a-zA-Z0-9_-]"), "").take(20)
        return File(carpetaCachePreviewsDrive, "${idLimpio}_${verBase.ifBlank { "v1" }}.png")
    }

    private fun extraerPreviewPngDeXopp(archivoXopp: File): ByteArray? {
        return try {
            val textoInicio = java.util.zip.GZIPInputStream(FileInputStream(archivoXopp)).use { gz ->
                val buf = ByteArray(256 * 1024)
                val baos = ByteArrayOutputStream()
                var total = 0
                while (total < 1024 * 1024) {
                    val n = gz.read(buf, 0, min(buf.size, 1024 * 1024 - total))
                    if (n <= 0) break
                    baos.write(buf, 0, n)
                    total += n
                    val parcial = baos.toString("UTF-8")
                    if (parcial.contains("</preview>") || parcial.contains("<page ")) {
                        return@use parcial
                    }
                }
                baos.toString("UTF-8")
            }
            val ini = textoInicio.indexOf("<preview>")
            if (ini < 0) return null
            val fin = textoInicio.indexOf("</preview>", ini + 9)
            if (fin < 0) return null
            val b64 = textoInicio.substring(ini + 9, fin).trim()
            if (b64.isEmpty()) null else android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
        } catch (_: Throwable) {
            null
        }
    }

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
        if (nota.origen == OrigenNotaRemota.GOOGLE_DRIVE) {
            val nombreOrig = nota.ruta.substringAfterLast('/').substringAfterLast('\\')
                .ifBlank { "${nota.titulo}.${nota.tipo}" }
            val prefijo = nota.driveFileId.take(12).replace(Regex("[^a-zA-Z0-9_-]"), "_")
            val nombreSeguro = "drv_${prefijo}_" + nombreOrig.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val destino = File(carpetaCacheRemoto, nombreSeguro)
            Drive.descargarArchivo(app, nota.driveFileId, destino)
            return destino
        }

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
            ext == "xopp" || nota.tipo.equals("xopp", ignoreCase = true) -> {
                var bgDescargado: File? = null
                if (nota.origen == OrigenNotaRemota.GOOGLE_DRIVE && nota.driveBgPdfFileId.isNotBlank()) {
                    val tempBg = File(carpetaCacheRemoto, "drv_bg_${nota.driveBgPdfFileId.take(12)}.pdf")
                    try {
                        Drive.descargarArchivo(app, nota.driveBgPdfFileId, tempBg)
                        if (tempBg.isFile && tempBg.length() > 0L) {
                            bgDescargado = tempBg
                        }
                    } catch (_: Exception) {
                        tempBg.delete()
                    }
                }
                try {
                    val regImportado = importarXoppDesdeArchivo(
                        archivoXopp = descargado,
                        tituloOpcional = nota.titulo,
                        materiaCorta = materiaCorta,
                        materiaNombre = materiaNombre,
                        archivoBgPdfOpcional = bgDescargado,
                        docIdOpcional = nota.docIdRemoto.takeIf { it.isNotBlank() },
                        driveXoppId = if (nota.origen == OrigenNotaRemota.GOOGLE_DRIVE) nota.driveFileId else "",
                        drivePdfId = if (nota.origen == OrigenNotaRemota.GOOGLE_DRIVE) nota.drivePdfFileId else "",
                        driveBgId = if (nota.origen == OrigenNotaRemota.GOOGLE_DRIVE) nota.driveBgPdfFileId else "",
                        estadoInicialSync = if (nota.origen == OrigenNotaRemota.GOOGLE_DRIVE) {
                            EstadoSync.SINCRONIZADO
                        } else {
                            EstadoSync.LOCAL
                        },
                    )
                    if (nota.origen == OrigenNotaRemota.GOOGLE_DRIVE && nota.driveAudioFileIds.isNotEmpty()) {
                        try {
                            val rutasImp = journal.rutas(regImportado.docId)
                            val docImp = CodecXopp.leerArchivo(rutasImp.archivoXopp, regImportado.docId)
                            descargarAudiosFaltantesDesdeDrive(docImp, rutasImp.directorio, nota.driveAudioFileIds)
                        } catch (_: Throwable) {
                        }
                    }
                    regImportado
                } finally {
                    bgDescargado?.delete()
                }
            }
            ext in setOf("png", "jpg", "jpeg", "webp", "bmp") || nota.tipo.equals("imagen", ignoreCase = true) ->
                importarImagenDesdeArchivo(descargado, nota.titulo, materiaCorta, materiaNombre)
            else -> throw IOException("Formato .$ext solo disponible para lectura (usa Descargar y abrir)")
        }
    }

    // --- Utilidades internas ---

    private fun peticionGetTexto(host: String, ruta: String, clave: String): String {
        val con = (URL("http://$host$ruta").openConnection() as HttpURLConnection).apply {
            connectTimeout = 1500
            readTimeout = 4500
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
        private const val PREF_AUDIO_REINTENTO_DRIVE = "audio_reintento_drive_"
        private const val COOLDOWN_REINTENTO_AUDIO_MS = 120_000L
        private const val COOLDOWN_VERIFICAR_BUZON_AUDIO_MS = 15 * 60_000L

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

        fun md5Archivo(archivo: File): String {
            if (!archivo.isFile) return ""
            val md = MessageDigest.getInstance("MD5")
            FileInputStream(archivo).use { fis ->
                val buf = ByteArray(32 * 1024)
                var n: Int
                while (fis.read(buf).also { n = it } > 0) {
                    md.update(buf, 0, n)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }

        /** Parsea un timestamp ISO-8601 UTC de Google Drive (p. ej. `2026-12-31T20:04:15.123Z`) a milisegundos epoch. */
        fun parsearIsoUtcMs(iso: String): Long {
            val limpio = iso.trim()
            if (limpio.isEmpty()) return 0L
            // Quitar fracción de segundos variable y sufijo Z / offset para compatibilidad desde API 24
            val regex = Regex("^(\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2})(?:\\.(\\d+))?(Z|[+-]\\d{2}:?\\d{2})?$")
            val m = regex.matchEntire(limpio) ?: return 0L
            val base = m.groupValues[1]
            val frac = m.groupValues[2]
            val zona = m.groupValues[3]
            val msFrac = if (frac.isNotEmpty()) {
                frac.padEnd(3, '0').take(3).toLongOrNull() ?: 0L
            } else {
                0L
            }
            return try {
                val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                val epochBase = sdf.parse(base)?.time ?: return 0L
                val offsetMs = if (zona.isNotEmpty() && zona != "Z") {
                    val signo = if (zona.startsWith("-")) -1 else 1
                    val dig = zona.substring(1).replace(":", "")
                    val hh = dig.take(2).toLongOrNull() ?: 0L
                    val mm = dig.drop(2).take(2).toLongOrNull() ?: 0L
                    signo * (hh * 3_600_000L + mm * 60_000L)
                } else {
                    0L
                }
                epochBase - offsetMs + msFrac
            } catch (_: Throwable) {
                0L
            }
        }

        private fun quitarPrefijoFechaTitulo(titulo: String): String {
            val limpio = titulo.trim().replace(Regex("^\\d{4}-\\d{2}-\\d{2}[ _-]+"), "").trim()
            return limpio.ifBlank { titulo.trim() }
        }

        private fun normalizarTituloParaEmparejar(titulo: String): String {
            val sinFecha = quitarPrefijoFechaTitulo(titulo)
            val sinProhibidos = sinFecha.replace(Regex("[<>:\"/\\\\|?*\\x00-\\x1F]"), " ")
            return BaseDatosApuntes.normalizarSinAcentos(sinProhibidos)
                .replace(Regex("\\s+"), " ")
                .trim()
        }

        /**
         * Empareja un cuaderno local con su archivo `.xopp` correspondiente en `Apuntes/Clases/` de Drive
         * por `docId`, `driveFileId` o `(materia, título sin prefijo YYYY-MM-DD_)`.
         */
        fun buscarParejaDriveParaLocal(
            reg: RegistroCuaderno,
            notasDrive: List<NotaRemotaPc>,
        ): NotaRemotaPc? {
            val xopps = notasDrive.filter {
                it.origen == OrigenNotaRemota.GOOGLE_DRIVE &&
                    it.tipo.equals("xopp", ignoreCase = true) &&
                    it.driveFileId.isNotBlank()
            }
            if (xopps.isEmpty()) return null

            if (reg.docId.isNotBlank()) {
                xopps.filter { it.docIdRemoto == reg.docId }
                    .maxByOrNull { parsearIsoUtcMs(it.fecha) }
                    ?.let { return it }
            }
            if (reg.driveXoppId.isNotBlank()) {
                xopps.firstOrNull { it.driveFileId == reg.driveXoppId }?.let { return it }
            }

            val tituloLocal = normalizarTituloParaEmparejar(reg.titulo)
            if (tituloLocal.isBlank()) return null
            val matNombreLocal = BaseDatosApuntes.normalizarSinAcentos(reg.materiaNombre)
            val matCortaLocal = BaseDatosApuntes.normalizarSinAcentos(reg.materiaCorta)

            val porMateriaYTitulo = xopps.filter { n ->
                val tRem = normalizarTituloParaEmparejar(n.titulo)
                if (tRem != tituloLocal) return@filter false
                val mRem = BaseDatosApuntes.normalizarSinAcentos(n.materia)
                materiasEquivalentes(mRem, matNombreLocal) || materiasEquivalentes(mRem, matCortaLocal)
            }
            if (porMateriaYTitulo.isNotEmpty()) {
                return porMateriaYTitulo.maxByOrNull { parsearIsoUtcMs(it.fecha) }
            }

            // Respaldo seguro: si hay un único .xopp con el mismo título exacto (p.ej. materia renombrada)
            val porTituloUnico = xopps.filter { n ->
                normalizarTituloParaEmparejar(n.titulo) == tituloLocal
            }
            return if (porTituloUnico.size == 1) porTituloUnico.first() else null
        }

        private fun materiasEquivalentes(a: String, b: String): Boolean {
            if (a.isBlank() || b.isBlank()) return false
            if (a == b) return true
            if (a.length >= 4 && b.startsWith(a)) return true
            if (b.length >= 4 && a.startsWith(b)) return true
            val p1 = a.substringBefore(' ')
            val p2 = b.substringBefore(' ')
            return p1.length >= 4 && p2.length >= 4 && (p1 == p2 || p1.startsWith(p2) || p2.startsWith(p1))
        }

        /**
         * Decide de forma segura si un cuaderno local debe actualizarse desde Google Drive:
         * nunca sobreescribe cambios locales pendientes en cola o `journal.bin`, ignora copias
         * con el mismo MD5 y solo actualiza cuando Drive es más reciente (`> 2 s`).
         */
        fun debeActualizarLocalDesdeDrive(
            reg: RegistroCuaderno,
            md5Local: String,
            notaDrive: NotaRemotaPc,
            tienePendienteDrive: Boolean,
            tieneJournalPendiente: Boolean,
        ): Boolean {
            if (tienePendienteDrive || tieneJournalPendiente) return false
            if (notaDrive.origen != OrigenNotaRemota.GOOGLE_DRIVE) return false
            if (notaDrive.driveFileId.isBlank() || !notaDrive.tipo.equals("xopp", ignoreCase = true)) return false
            if (notaDrive.huella.isNotBlank() && md5Local.isNotBlank() &&
                notaDrive.huella.equals(md5Local, ignoreCase = true)
            ) {
                return false
            }
            val remotoMs = parsearIsoUtcMs(notaDrive.fecha)
            if (remotoMs <= 0L) return false
            return remotoMs > reg.modificadoMs + 2_000L
        }
    }
}
