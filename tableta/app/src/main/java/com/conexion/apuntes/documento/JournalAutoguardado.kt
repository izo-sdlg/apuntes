package com.conexion.apuntes.documento

import android.content.Context
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.zip.CRC32

/**
 * Rutas estándar de almacenamiento por cuaderno bajo `files/cuadernos/<doc_id>/`:
 * - `doc.xopp`: documento principal Xournal++ v4.
 * - `doc.xopp.bg.pdf`: PDF adjunto de fondo (si el cuaderno anota un PDF).
 * - `preview.png`: miniatura PNG de página 1 para Biblioteca e Isla Apple.
 * - `journal.bin`: registro binario append-only de autoguardado rápido (`< 2 ms` por acción).
 */
data class RutasCuaderno(val directorio: File) {
    val archivoXopp: File get() = File(directorio, NOMBRE_XOPP)
    val archivoBgPdf: File get() = File(directorio, NOMBRE_BG_PDF)
    val archivoPreview: File get() = File(directorio, NOMBRE_PREVIEW)
    val archivoJournal: File get() = File(directorio, NOMBRE_JOURNAL)

    fun asegurarDirectorio(): File {
        if (!directorio.exists() && !directorio.mkdirs() && !directorio.isDirectory) {
            throw IOException("No se pudo crear el directorio del cuaderno: ${directorio.absolutePath}")
        }
        return directorio
    }

    companion object {
        const val NOMBRE_XOPP = "doc.xopp"
        const val NOMBRE_BG_PDF = "doc.xopp.bg.pdf"
        const val NOMBRE_PREVIEW = "preview.png"
        const val NOMBRE_JOURNAL = "journal.bin"
    }
}

/**
 * Operaciones incrementales persistidas en `journal.bin` para evitar recomprimir el GZIP
 * en cada trazo o edición.
 */
sealed class OperacionJournal {
    abstract val timestampUtc: Long

    /** Estado base completo (útil antes de que exista `doc.xopp` o al reiniciar el journal). */
    data class SnapshotDocumento(
        val documento: Documento,
        override val timestampUtc: Long = documento.modificadoUtc,
    ) : OperacionJournal()

    data class ActualizarMetadatos(
        val titulo: String,
        val materiaCorta: String,
        val pdfAdjunto: String?,
        override val timestampUtc: Long = System.currentTimeMillis(),
    ) : OperacionJournal()

    data class AgregarPagina(
        val indice: Int,
        val pagina: Pagina,
        override val timestampUtc: Long = System.currentTimeMillis(),
    ) : OperacionJournal()

    data class EliminarPagina(
        val indice: Int,
        override val timestampUtc: Long = System.currentTimeMillis(),
    ) : OperacionJournal()

    data class ActualizarPagina(
        val indice: Int,
        val width: Float,
        val height: Float,
        val fondo: FondoPagina,
        override val timestampUtc: Long = System.currentTimeMillis(),
    ) : OperacionJournal()

    data class ReordenarPagina(
        val indiceOrigen: Int,
        val indiceDestino: Int,
        override val timestampUtc: Long = System.currentTimeMillis(),
    ) : OperacionJournal()

    data class AgregarCapa(
        val paginaIndice: Int,
        val capaIndice: Int,
        val nombre: String?,
        val visible: Boolean = true,
        override val timestampUtc: Long = System.currentTimeMillis(),
    ) : OperacionJournal()

    data class EliminarCapa(
        val paginaIndice: Int,
        val capaIndice: Int,
        override val timestampUtc: Long = System.currentTimeMillis(),
    ) : OperacionJournal()

    data class ActualizarCapa(
        val paginaIndice: Int,
        val capaIndice: Int,
        val nombre: String?,
        val visible: Boolean,
        override val timestampUtc: Long = System.currentTimeMillis(),
    ) : OperacionJournal()

    /** `indiceElemento = -1` inserta al final de la capa. */
    data class AgregarElemento(
        val paginaIndice: Int,
        val capaIndice: Int,
        val elemento: ElementoPagina,
        val indiceElemento: Int = -1,
        override val timestampUtc: Long = System.currentTimeMillis(),
    ) : OperacionJournal()

    data class EliminarElemento(
        val paginaIndice: Int,
        val capaIndice: Int,
        val elementoId: Long,
        override val timestampUtc: Long = System.currentTimeMillis(),
    ) : OperacionJournal()

    data class ReemplazarElemento(
        val paginaIndice: Int,
        val capaIndice: Int,
        val elementoId: Long,
        val nuevoElemento: ElementoPagina,
        override val timestampUtc: Long = System.currentTimeMillis(),
    ) : OperacionJournal()

    /** Reemplaza todos los elementos de una capa (p. ej. borrador `standard` o espacio vertical). */
    data class ReemplazarCapa(
        val paginaIndice: Int,
        val capaIndice: Int,
        val elementos: List<ElementoPagina>,
        override val timestampUtc: Long = System.currentTimeMillis(),
    ) : OperacionJournal()
}

data class ResultadoRecuperacion(
    val documento: Documento?,
    val registrosAplicados: Int,
    val registrosCorruptosOmitidos: Int,
    val ultimoTimestampUtc: Long,
)

/**
 * Motor de autoguardado incremental por cuaderno (`files/cuadernos/<doc_id>/journal.bin`).
 *
 * Formato binario con encabezado `"APJN"` + versión y registros enmarcados por
 * `[payloadLength: Int][crc32: Int][payload: ByteArray]`. Si la app se cierra bruscamente
 * a mitad de una escritura, la recuperación descarta únicamente el registro truncado/corrupto
 * final y conserva intactos todos los trazos anteriores.
 */
class JournalAutoguardado(
    private val directorioRaizCuadernos: File,
) {
    fun rutas(docId: String): RutasCuaderno {
        val seguro = GeneradorIds.validarDocId(docId)
        return RutasCuaderno(File(directorioRaizCuadernos, seguro))
    }

    fun existeJournal(docId: String): Boolean {
        val archivo = rutas(docId).archivoJournal
        return archivo.isFile && archivo.length() > TAMANO_CABECERA_BYTES
    }

    /** Abre una sesión persistente de escritura append-only para minimizar latencia en 120 Hz. */
    fun abrirSesion(docId: String): SesionJournal {
        val r = rutas(docId)
        r.asegurarDirectorio()
        return SesionJournal(r.archivoJournal)
    }

    /** Escribe una única operación incremental en `journal.bin`. */
    fun registrar(docId: String, operacion: OperacionJournal, forzarDisco: Boolean = false) {
        abrirSesion(docId).use { sesion ->
            sesion.registrar(operacion, forzarDisco)
        }
    }

    /**
     * Inicia (o reinicia atómicamente) `journal.bin` con un snapshot completo del documento.
     * Útil al crear un cuaderno nuevo o cuando todavía no se ha compilado `doc.xopp`.
     */
    fun inicializarConSnapshot(documento: Documento, forzarDisco: Boolean = false) {
        val r = rutas(documento.docId)
        r.asegurarDirectorio()
        val temporal = File(r.directorio, "${RutasCuaderno.NOMBRE_JOURNAL}.tmp")
        FileOutputStream(temporal, false).use { fos ->
            escribirCabecera(fos)
            escribirRegistroEnmarcado(fos, OperacionJournal.SnapshotDocumento(documento))
            fos.flush()
            if (forzarDisco) fos.fd.sync()
        }
        reemplazarArchivoAtomico(temporal, r.archivoJournal)
    }

    /**
     * Recupera el documento aplicando todas las operaciones válidas de `journal.bin`
     * sobre [documentoBase] (o partiendo del `SnapshotDocumento` contenido en el journal).
     *
     * Si [repararEnSitio] es `true` y existe un registro final truncado/corrupto tras un
     * cierre abrupto, el archivo se trunca exactamente al último byte válido para que futuras
     * escrituras append-only continúen limpiamente.
     */
    fun recuperar(
        docId: String,
        documentoBase: Documento? = null,
        repararEnSitio: Boolean = true,
    ): ResultadoRecuperacion {
        val archivo = rutas(docId).archivoJournal
        var actual = documentoBase?.copiarProfundo()
        if (!archivo.isFile || archivo.length() == 0L) {
            actual?.let { GeneradorIds.sincronizarMinimo(it.maxElementoId() + 1L) }
            return ResultadoRecuperacion(
                documento = actual,
                registrosAplicados = 0,
                registrosCorruptosOmitidos = 0,
                ultimoTimestampUtc = actual?.modificadoUtc ?: 0L,
            )
        }

        var aplicados = 0
        var corruptos = 0
        var ultimoTs = actual?.modificadoUtc ?: 0L
        var offsetValido = 0L

        BufferedInputStream(FileInputStream(archivo), 16 * 1024).use { bis ->
            val dis = DataInputStream(bis)
            val magic = ByteArray(4)
            var cabeceraValida = true
            try {
                dis.readFully(magic)
            } catch (_: EOFException) {
                cabeceraValida = false
            }
            if (cabeceraValida && !magic.contentEquals(MAGIC)) {
                cabeceraValida = false
            }
            val version = if (cabeceraValida) {
                try {
                    dis.readInt()
                } catch (_: EOFException) {
                    cabeceraValida = false
                    -1
                }
            } else {
                -1
            }
            if (!cabeceraValida || version != VERSION_FORMATO) {
                corruptos = 1
            } else {
                offsetValido = TAMANO_CABECERA_BYTES
                while (true) {
                    val longitud = try {
                        dis.readInt()
                    } catch (_: EOFException) {
                        break
                    }
                    if (longitud <= 0 || longitud > TAMANO_MAXIMO_REGISTRO_BYTES) {
                        corruptos++
                        break
                    }
                    val crcEsperado = try {
                        dis.readInt()
                    } catch (_: EOFException) {
                        corruptos++
                        break
                    }
                    val payload = ByteArray(longitud)
                    try {
                        dis.readFully(payload)
                    } catch (_: EOFException) {
                        corruptos++
                        break
                    }
                    val crcActual = calcularCrc32(payload)
                    if (crcActual != crcEsperado) {
                        corruptos++
                        break
                    }
                    val op = try {
                        decodificarOperacion(payload)
                    } catch (_: Exception) {
                        corruptos++
                        break
                    }
                    actual = aplicarOperacion(actual, op)
                    aplicados++
                    offsetValido += 8L + longitud.toLong()
                    if (op.timestampUtc > ultimoTs) ultimoTs = op.timestampUtc
                }
            }
        }

        if (corruptos > 0 && repararEnSitio) {
            if (offsetValido == 0L) {
                archivo.delete()
            } else {
                RandomAccessFile(archivo, "rw").use { raf ->
                    if (raf.length() > offsetValido) {
                        raf.setLength(offsetValido)
                    }
                }
            }
        }

        if (actual != null) {
            if (ultimoTs > actual.modificadoUtc) actual.modificadoUtc = ultimoTs
            GeneradorIds.sincronizarMinimo(actual.maxElementoId() + 1L)
        }
        return ResultadoRecuperacion(
            documento = actual,
            registrosAplicados = aplicados,
            registrosCorruptosOmitidos = corruptos,
            ultimoTimestampUtc = ultimoTs,
        )
    }

    /** Elimina `journal.bin` tras confirmar que `doc.xopp` quedó persistido atómicamente. */
    fun limpiarJournal(docId: String): Boolean {
        val archivo = rutas(docId).archivoJournal
        return !archivo.exists() || archivo.delete()
    }

    /**
     * Reescribe atómicamente `journal.bin` con únicamente [operaciones] (usado al compactar
     * cuando ocurrieron nuevas ediciones mientras `doc.xopp` se estaba compilando).
     */
    fun escribirOperacionesAtomico(
        docId: String,
        operaciones: List<OperacionJournal>,
        forzarDisco: Boolean = false,
    ) {
        if (operaciones.isEmpty()) {
            limpiarJournal(docId)
            return
        }
        val r = rutas(docId)
        r.asegurarDirectorio()
        val temporal = File(r.directorio, "${RutasCuaderno.NOMBRE_JOURNAL}.tmp")
        try {
            FileOutputStream(temporal, false).use { fos ->
                escribirCabecera(fos)
                escribirLoteEnmarcado(fos, operaciones)
                fos.flush()
                if (forzarDisco) fos.fd.sync()
            }
            reemplazarArchivoAtomico(temporal, r.archivoJournal)
        } catch (e: IOException) {
            temporal.delete()
            throw e
        }
    }

    /** Guarda `preview.png` de forma atómica en el directorio del cuaderno. */
    fun guardarPreviewPng(docId: String, pngBytes: ByteArray): File {
        val r = rutas(docId)
        r.asegurarDirectorio()
        val temporal = File(r.directorio, "${RutasCuaderno.NOMBRE_PREVIEW}.tmp")
        temporal.writeBytes(pngBytes)
        reemplazarArchivoAtomico(temporal, r.archivoPreview)
        return r.archivoPreview
    }

    fun leerPreviewPng(docId: String): ByteArray? {
        val archivo = rutas(docId).archivoPreview
        return if (archivo.isFile) archivo.readBytes() else null
    }

    /** Elimina la carpeta completa de un cuaderno (`doc.xopp`, `bg.pdf`, `preview.png`, `journal.bin`). */
    fun eliminarCuaderno(docId: String): Boolean {
        val dir = rutas(docId).directorio
        return !dir.exists() || dir.deleteRecursively()
    }

    /**
     * Sesión de escritura abierta sobre `journal.bin`.
     * Mantiene el descriptor abierto para lograr escrituras incrementales en sub-milisegundo.
     */
    class SesionJournal internal constructor(
        private val archivo: File,
    ) : Closeable {
        private val salida: FileOutputStream
        private val lock = Any()
        private var cerrada = false

        init {
            val necesitaCabecera = !archivo.exists() || archivo.length() == 0L
            salida = FileOutputStream(archivo, true)
            if (necesitaCabecera) {
                escribirCabecera(salida)
                salida.flush()
            }
        }

        fun registrar(operacion: OperacionJournal, forzarDisco: Boolean = false) {
            synchronized(lock) {
                check(!cerrada) { "La sesión de journal ya está cerrada" }
                escribirRegistroEnmarcado(salida, operacion)
                salida.flush()
                if (forzarDisco) {
                    salida.fd.sync()
                }
            }
        }

        /**
         * Escribe un lote de operaciones en una sola llamada `write()` + `flush()` al sistema
         * operativo para amortizar el costo de E/S en ráfagas rápidas (`< 2 ms` por trazo).
         */
        fun registrarLote(operaciones: List<OperacionJournal>, forzarDisco: Boolean = false) {
            if (operaciones.isEmpty()) return
            synchronized(lock) {
                check(!cerrada) { "La sesión de journal ya está cerrada" }
                escribirLoteEnmarcado(salida, operaciones)
                salida.flush()
                if (forzarDisco) {
                    salida.fd.sync()
                }
            }
        }

        fun sincronizarDisco() {
            synchronized(lock) {
                if (!cerrada) {
                    salida.flush()
                    salida.fd.sync()
                }
            }
        }

        override fun close() {
            synchronized(lock) {
                if (!cerrada) {
                    cerrada = true
                    try {
                        salida.flush()
                    } finally {
                        salida.close()
                    }
                }
            }
        }
    }

    companion object {
        private const val SUBDIR_CUADERNOS = "cuadernos"
        private val MAGIC = byteArrayOf('A'.code.toByte(), 'P'.code.toByte(), 'J'.code.toByte(), 'N'.code.toByte())
        private const val VERSION_FORMATO = 1
        private const val TAMANO_CABECERA_BYTES = 8L
        private const val TAMANO_MAXIMO_REGISTRO_BYTES = 64 * 1024 * 1024 // 64 MB por registro

        private const val OP_SNAPSHOT: Byte = 1
        private const val OP_METADATOS: Byte = 2
        private const val OP_AGREGAR_PAGINA: Byte = 3
        private const val OP_ELIMINAR_PAGINA: Byte = 4
        private const val OP_ACTUALIZAR_PAGINA: Byte = 5
        private const val OP_REORDENAR_PAGINA: Byte = 6
        private const val OP_AGREGAR_CAPA: Byte = 7
        private const val OP_ELIMINAR_CAPA: Byte = 8
        private const val OP_ACTUALIZAR_CAPA: Byte = 9
        private const val OP_AGREGAR_ELEMENTO: Byte = 10
        private const val OP_ELIMINAR_ELEMENTO: Byte = 11
        private const val OP_REEMPLAZAR_ELEMENTO: Byte = 12
        private const val OP_REEMPLAZAR_CAPA: Byte = 13

        private const val FONDO_SOLIDO: Byte = 1
        private const val FONDO_PDF: Byte = 2
        private const val FONDO_IMAGEN: Byte = 3

        private const val EL_TRAZO: Byte = 1
        private const val EL_IMAGEN: Byte = 2
        private const val EL_TEXTO: Byte = 3
        private const val EL_TEXIMAGE: Byte = 4

        fun desdeFilesDir(filesDir: File): JournalAutoguardado =
            JournalAutoguardado(File(filesDir, SUBDIR_CUADERNOS))

        fun desdeContexto(context: Context): JournalAutoguardado =
            desdeFilesDir(context.filesDir)

        private fun escribirCabecera(out: FileOutputStream) {
            val buf = ByteArrayOutputStream(8)
            DataOutputStream(buf).use { dos ->
                dos.write(MAGIC)
                dos.writeInt(VERSION_FORMATO)
            }
            out.write(buf.toByteArray())
        }

        private fun escribirRegistroEnmarcado(out: FileOutputStream, op: OperacionJournal) {
            val payload = codificarOperacion(op)
            val crc = calcularCrc32(payload)
            val marco = ByteArrayOutputStream(8 + payload.size)
            DataOutputStream(marco).use { dos ->
                dos.writeInt(payload.size)
                dos.writeInt(crc)
                dos.write(payload)
            }
            out.write(marco.toByteArray())
        }

        private fun escribirLoteEnmarcado(out: FileOutputStream, ops: List<OperacionJournal>) {
            val marco = ByteArrayOutputStream(ops.size * 256)
            DataOutputStream(marco).use { dos ->
                for (op in ops) {
                    val payload = codificarOperacion(op)
                    val crc = calcularCrc32(payload)
                    dos.writeInt(payload.size)
                    dos.writeInt(crc)
                    dos.write(payload)
                }
            }
            out.write(marco.toByteArray())
        }

        private fun calcularCrc32(bytes: ByteArray): Int {
            val crc = CRC32()
            crc.update(bytes)
            return crc.value.toInt()
        }

        private fun reemplazarArchivoAtomico(origen: File, destino: File) {
            if (origen.renameTo(destino)) return
            if (destino.exists() && !destino.delete()) {
                throw IOException("No se pudo reemplazar archivo existente: ${destino.absolutePath}")
            }
            if (!origen.renameTo(destino)) {
                origen.copyTo(destino, overwrite = true)
                origen.delete()
            }
        }

        private fun aplicarOperacion(actual: Documento?, op: OperacionJournal): Documento? {
            return when (op) {
                is OperacionJournal.SnapshotDocumento -> op.documento.copiarProfundo()

                is OperacionJournal.ActualizarMetadatos -> actual?.apply {
                    titulo = op.titulo
                    materiaCorta = op.materiaCorta
                    pdfAdjunto = op.pdfAdjunto
                    modificadoUtc = op.timestampUtc
                }

                is OperacionJournal.AgregarPagina -> actual?.apply {
                    val idx = op.indice.coerceIn(0, paginas.size)
                    paginas.add(idx, op.pagina.copiarProfundo())
                    modificadoUtc = op.timestampUtc
                }

                is OperacionJournal.EliminarPagina -> actual?.apply {
                    if (op.indice in paginas.indices) {
                        paginas.removeAt(op.indice)
                    }
                    modificadoUtc = op.timestampUtc
                }

                is OperacionJournal.ActualizarPagina -> actual?.apply {
                    val pagina = paginas.getOrNull(op.indice)
                    if (pagina != null) {
                        pagina.width = op.width
                        pagina.height = op.height
                        pagina.fondo = op.fondo.copiarProfundo()
                    }
                    modificadoUtc = op.timestampUtc
                }

                is OperacionJournal.ReordenarPagina -> actual?.apply {
                    if (op.indiceOrigen in paginas.indices) {
                        val movida = paginas.removeAt(op.indiceOrigen)
                        val destino = op.indiceDestino.coerceIn(0, paginas.size)
                        paginas.add(destino, movida)
                    }
                    modificadoUtc = op.timestampUtc
                }

                is OperacionJournal.AgregarCapa -> actual?.apply {
                    val pagina = paginas.getOrNull(op.paginaIndice)
                    if (pagina != null) {
                        val idx = op.capaIndice.coerceIn(0, pagina.capas.size)
                        pagina.capas.add(idx, Capa(nombre = op.nombre, visible = op.visible))
                    }
                    modificadoUtc = op.timestampUtc
                }

                is OperacionJournal.EliminarCapa -> actual?.apply {
                    val pagina = paginas.getOrNull(op.paginaIndice)
                    if (pagina != null && op.capaIndice in pagina.capas.indices) {
                        pagina.capas.removeAt(op.capaIndice)
                    }
                    modificadoUtc = op.timestampUtc
                }

                is OperacionJournal.ActualizarCapa -> actual?.apply {
                    val capa = paginas.getOrNull(op.paginaIndice)?.capas?.getOrNull(op.capaIndice)
                    if (capa != null) {
                        capa.nombre = op.nombre
                        capa.visible = op.visible
                    }
                    modificadoUtc = op.timestampUtc
                }

                is OperacionJournal.AgregarElemento -> actual?.apply {
                    val capa = paginas.getOrNull(op.paginaIndice)?.capas?.getOrNull(op.capaIndice)
                    if (capa != null) {
                        val copia = op.elemento.copiarProfundo()
                        if (op.indiceElemento < 0 || op.indiceElemento >= capa.elementos.size) {
                            capa.elementos.add(copia)
                        } else {
                            capa.elementos.add(op.indiceElemento, copia)
                        }
                    }
                    modificadoUtc = op.timestampUtc
                }

                is OperacionJournal.EliminarElemento -> actual?.apply {
                    val capa = paginas.getOrNull(op.paginaIndice)?.capas?.getOrNull(op.capaIndice)
                    if (capa != null) {
                        val idx = capa.elementos.indexOfFirst { it.id == op.elementoId }
                        if (idx >= 0) capa.elementos.removeAt(idx)
                    }
                    modificadoUtc = op.timestampUtc
                }

                is OperacionJournal.ReemplazarElemento -> actual?.apply {
                    val capa = paginas.getOrNull(op.paginaIndice)?.capas?.getOrNull(op.capaIndice)
                    if (capa != null) {
                        val idx = capa.elementos.indexOfFirst { it.id == op.elementoId }
                        if (idx >= 0) {
                            capa.elementos[idx] = op.nuevoElemento.copiarProfundo()
                        }
                    }
                    modificadoUtc = op.timestampUtc
                }

                is OperacionJournal.ReemplazarCapa -> actual?.apply {
                    val capa = paginas.getOrNull(op.paginaIndice)?.capas?.getOrNull(op.capaIndice)
                    if (capa != null) {
                        capa.elementos.clear()
                        op.elementos.forEach { capa.elementos.add(it.copiarProfundo()) }
                    }
                    modificadoUtc = op.timestampUtc
                }
            }
        }

        // --- Codificación binaria compacta ---

        private fun codificarOperacion(op: OperacionJournal): ByteArray {
            val baos = ByteArrayOutputStream(256)
            DataOutputStream(baos).use { dos ->
                when (op) {
                    is OperacionJournal.SnapshotDocumento -> {
                        dos.writeByte(OP_SNAPSHOT.toInt())
                        dos.writeLong(op.timestampUtc)
                        escribirDocumento(dos, op.documento)
                    }
                    is OperacionJournal.ActualizarMetadatos -> {
                        dos.writeByte(OP_METADATOS.toInt())
                        dos.writeLong(op.timestampUtc)
                        dos.writeUTF(op.titulo)
                        dos.writeUTF(op.materiaCorta)
                        escribirNullableUtf(dos, op.pdfAdjunto)
                    }
                    is OperacionJournal.AgregarPagina -> {
                        dos.writeByte(OP_AGREGAR_PAGINA.toInt())
                        dos.writeLong(op.timestampUtc)
                        dos.writeInt(op.indice)
                        escribirPagina(dos, op.pagina)
                    }
                    is OperacionJournal.EliminarPagina -> {
                        dos.writeByte(OP_ELIMINAR_PAGINA.toInt())
                        dos.writeLong(op.timestampUtc)
                        dos.writeInt(op.indice)
                    }
                    is OperacionJournal.ActualizarPagina -> {
                        dos.writeByte(OP_ACTUALIZAR_PAGINA.toInt())
                        dos.writeLong(op.timestampUtc)
                        dos.writeInt(op.indice)
                        dos.writeFloat(op.width)
                        dos.writeFloat(op.height)
                        escribirFondo(dos, op.fondo)
                    }
                    is OperacionJournal.ReordenarPagina -> {
                        dos.writeByte(OP_REORDENAR_PAGINA.toInt())
                        dos.writeLong(op.timestampUtc)
                        dos.writeInt(op.indiceOrigen)
                        dos.writeInt(op.indiceDestino)
                    }
                    is OperacionJournal.AgregarCapa -> {
                        dos.writeByte(OP_AGREGAR_CAPA.toInt())
                        dos.writeLong(op.timestampUtc)
                        dos.writeInt(op.paginaIndice)
                        dos.writeInt(op.capaIndice)
                        escribirNullableUtf(dos, op.nombre)
                        dos.writeBoolean(op.visible)
                    }
                    is OperacionJournal.EliminarCapa -> {
                        dos.writeByte(OP_ELIMINAR_CAPA.toInt())
                        dos.writeLong(op.timestampUtc)
                        dos.writeInt(op.paginaIndice)
                        dos.writeInt(op.capaIndice)
                    }
                    is OperacionJournal.ActualizarCapa -> {
                        dos.writeByte(OP_ACTUALIZAR_CAPA.toInt())
                        dos.writeLong(op.timestampUtc)
                        dos.writeInt(op.paginaIndice)
                        dos.writeInt(op.capaIndice)
                        escribirNullableUtf(dos, op.nombre)
                        dos.writeBoolean(op.visible)
                    }
                    is OperacionJournal.AgregarElemento -> {
                        dos.writeByte(OP_AGREGAR_ELEMENTO.toInt())
                        dos.writeLong(op.timestampUtc)
                        dos.writeInt(op.paginaIndice)
                        dos.writeInt(op.capaIndice)
                        dos.writeInt(op.indiceElemento)
                        escribirElemento(dos, op.elemento)
                    }
                    is OperacionJournal.EliminarElemento -> {
                        dos.writeByte(OP_ELIMINAR_ELEMENTO.toInt())
                        dos.writeLong(op.timestampUtc)
                        dos.writeInt(op.paginaIndice)
                        dos.writeInt(op.capaIndice)
                        dos.writeLong(op.elementoId)
                    }
                    is OperacionJournal.ReemplazarElemento -> {
                        dos.writeByte(OP_REEMPLAZAR_ELEMENTO.toInt())
                        dos.writeLong(op.timestampUtc)
                        dos.writeInt(op.paginaIndice)
                        dos.writeInt(op.capaIndice)
                        dos.writeLong(op.elementoId)
                        escribirElemento(dos, op.nuevoElemento)
                    }
                    is OperacionJournal.ReemplazarCapa -> {
                        dos.writeByte(OP_REEMPLAZAR_CAPA.toInt())
                        dos.writeLong(op.timestampUtc)
                        dos.writeInt(op.paginaIndice)
                        dos.writeInt(op.capaIndice)
                        dos.writeInt(op.elementos.size)
                        for (el in op.elementos) {
                            escribirElemento(dos, el)
                        }
                    }
                }
            }
            return baos.toByteArray()
        }

        private fun decodificarOperacion(payload: ByteArray): OperacionJournal {
            DataInputStream(ByteArrayInputStream(payload)).use { dis ->
                val opCode = dis.readByte()
                val ts = dis.readLong()
                return when (opCode) {
                    OP_SNAPSHOT -> OperacionJournal.SnapshotDocumento(leerDocumento(dis), ts)
                    OP_METADATOS -> OperacionJournal.ActualizarMetadatos(
                        titulo = dis.readUTF(),
                        materiaCorta = dis.readUTF(),
                        pdfAdjunto = leerNullableUtf(dis),
                        timestampUtc = ts,
                    )
                    OP_AGREGAR_PAGINA -> OperacionJournal.AgregarPagina(
                        indice = dis.readInt(),
                        pagina = leerPagina(dis),
                        timestampUtc = ts,
                    )
                    OP_ELIMINAR_PAGINA -> OperacionJournal.EliminarPagina(
                        indice = dis.readInt(),
                        timestampUtc = ts,
                    )
                    OP_ACTUALIZAR_PAGINA -> OperacionJournal.ActualizarPagina(
                        indice = dis.readInt(),
                        width = dis.readFloat(),
                        height = dis.readFloat(),
                        fondo = leerFondo(dis),
                        timestampUtc = ts,
                    )
                    OP_REORDENAR_PAGINA -> OperacionJournal.ReordenarPagina(
                        indiceOrigen = dis.readInt(),
                        indiceDestino = dis.readInt(),
                        timestampUtc = ts,
                    )
                    OP_AGREGAR_CAPA -> OperacionJournal.AgregarCapa(
                        paginaIndice = dis.readInt(),
                        capaIndice = dis.readInt(),
                        nombre = leerNullableUtf(dis),
                        visible = dis.readBoolean(),
                        timestampUtc = ts,
                    )
                    OP_ELIMINAR_CAPA -> OperacionJournal.EliminarCapa(
                        paginaIndice = dis.readInt(),
                        capaIndice = dis.readInt(),
                        timestampUtc = ts,
                    )
                    OP_ACTUALIZAR_CAPA -> OperacionJournal.ActualizarCapa(
                        paginaIndice = dis.readInt(),
                        capaIndice = dis.readInt(),
                        nombre = leerNullableUtf(dis),
                        visible = dis.readBoolean(),
                        timestampUtc = ts,
                    )
                    OP_AGREGAR_ELEMENTO -> OperacionJournal.AgregarElemento(
                        paginaIndice = dis.readInt(),
                        capaIndice = dis.readInt(),
                        indiceElemento = dis.readInt(),
                        elemento = leerElemento(dis),
                        timestampUtc = ts,
                    )
                    OP_ELIMINAR_ELEMENTO -> OperacionJournal.EliminarElemento(
                        paginaIndice = dis.readInt(),
                        capaIndice = dis.readInt(),
                        elementoId = dis.readLong(),
                        timestampUtc = ts,
                    )
                    OP_REEMPLAZAR_ELEMENTO -> OperacionJournal.ReemplazarElemento(
                        paginaIndice = dis.readInt(),
                        capaIndice = dis.readInt(),
                        elementoId = dis.readLong(),
                        nuevoElemento = leerElemento(dis),
                        timestampUtc = ts,
                    )
                    OP_REEMPLAZAR_CAPA -> {
                        val pIdx = dis.readInt()
                        val cIdx = dis.readInt()
                        val count = dis.readInt()
                        val elementos = ArrayList<ElementoPagina>(count)
                        repeat(count) { elementos.add(leerElemento(dis)) }
                        OperacionJournal.ReemplazarCapa(pIdx, cIdx, elementos, ts)
                    }
                    else -> throw IOException("Código de operación de journal desconocido: $opCode")
                }
            }
        }

        private fun escribirDocumento(dos: DataOutputStream, doc: Documento) {
            dos.writeUTF(doc.docId)
            dos.writeUTF(doc.titulo)
            dos.writeUTF(doc.materiaCorta)
            escribirNullableUtf(dos, doc.pdfAdjunto)
            dos.writeLong(doc.modificadoUtc)
            escribirNullableBytes(dos, doc.previewPng)
            dos.writeUTF(doc.creator)
            dos.writeInt(doc.paginas.size)
            for (pagina in doc.paginas) {
                escribirPagina(dos, pagina)
            }
        }

        private fun leerDocumento(dis: DataInputStream): Documento {
            val docId = dis.readUTF()
            val titulo = dis.readUTF()
            val materiaCorta = dis.readUTF()
            val pdfAdjunto = leerNullableUtf(dis)
            val modificadoUtc = dis.readLong()
            val previewPng = leerNullableBytes(dis)
            val creator = dis.readUTF()
            val numPaginas = dis.readInt()
            val paginas = ArrayList<Pagina>(numPaginas)
            repeat(numPaginas) { paginas.add(leerPagina(dis)) }
            return Documento(
                docId = docId,
                titulo = titulo,
                materiaCorta = materiaCorta,
                paginas = paginas,
                pdfAdjunto = pdfAdjunto,
                modificadoUtc = modificadoUtc,
                previewPng = previewPng,
                creator = creator,
            )
        }

        private fun escribirPagina(dos: DataOutputStream, pagina: Pagina) {
            dos.writeFloat(pagina.width)
            dos.writeFloat(pagina.height)
            escribirFondo(dos, pagina.fondo)
            dos.writeInt(pagina.capas.size)
            for (capa in pagina.capas) {
                escribirNullableUtf(dos, capa.nombre)
                dos.writeBoolean(capa.visible)
                dos.writeInt(capa.elementos.size)
                for (el in capa.elementos) {
                    escribirElemento(dos, el)
                }
            }
        }

        private fun leerPagina(dis: DataInputStream): Pagina {
            val width = dis.readFloat()
            val height = dis.readFloat()
            val fondo = leerFondo(dis)
            val numCapas = dis.readInt()
            val capas = ArrayList<Capa>(numCapas)
            repeat(numCapas) {
                val nombre = leerNullableUtf(dis)
                val visible = dis.readBoolean()
                val numEl = dis.readInt()
                val elementos = ArrayList<ElementoPagina>(numEl)
                repeat(numEl) { elementos.add(leerElemento(dis)) }
                capas.add(Capa(nombre = nombre, visible = visible, elementos = elementos))
            }
            return Pagina(width = width, height = height, fondo = fondo, capas = capas)
        }

        private fun escribirFondo(dos: DataOutputStream, fondo: FondoPagina) {
            when (fondo) {
                is FondoPagina.Solido -> {
                    dos.writeByte(FONDO_SOLIDO.toInt())
                    dos.writeInt(fondo.colorArgb)
                    dos.writeUTF(fondo.estilo.valorXopp)
                    escribirNullableUtf(dos, fondo.config)
                }
                is FondoPagina.Pdf -> {
                    dos.writeByte(FONDO_PDF.toInt())
                    dos.writeUTF(fondo.domain)
                    escribirNullableUtf(dos, fondo.filename)
                    dos.writeInt(fondo.pageNo)
                }
                is FondoPagina.Imagen -> {
                    dos.writeByte(FONDO_IMAGEN.toInt())
                    dos.writeUTF(fondo.domain)
                    dos.writeUTF(fondo.filename)
                }
            }
        }

        private fun leerFondo(dis: DataInputStream): FondoPagina {
            return when (val tipo = dis.readByte()) {
                FONDO_SOLIDO -> FondoPagina.Solido(
                    colorArgb = dis.readInt(),
                    estilo = EstiloFondoSolido.desdeXopp(dis.readUTF()),
                    config = leerNullableUtf(dis),
                )
                FONDO_PDF -> FondoPagina.Pdf(
                    domain = dis.readUTF(),
                    filename = leerNullableUtf(dis),
                    pageNo = dis.readInt(),
                )
                FONDO_IMAGEN -> FondoPagina.Imagen(
                    domain = dis.readUTF(),
                    filename = dis.readUTF(),
                )
                else -> throw IOException("Tipo de fondo desconocido en journal: $tipo")
            }
        }

        private fun escribirElemento(dos: DataOutputStream, el: ElementoPagina) {
            when (el) {
                is ElementoPagina.Trazo -> {
                    dos.writeByte(EL_TRAZO.toInt())
                    dos.writeLong(el.id)
                    dos.writeUTF(el.tool.valorXopp)
                    dos.writeInt(el.colorArgb)
                    dos.writeFloat(el.anchoBase)
                    escribirNullableFloatArray(dos, el.presiones)
                    escribirFloatArray(dos, el.puntos)
                    escribirNullableUtf(dos, el.estiloLinea.valorXopp)
                    dos.writeUTF(el.capStyle.valorXopp)
                    dos.writeInt(el.rellenoAlpha ?: -1)
                    escribirNullableUtf(dos, el.audioFn)
                    dos.writeBoolean(el.audioTs != null)
                    if (el.audioTs != null) dos.writeLong(el.audioTs)
                    escribirNullableUtf(dos, el.patronLineaPersonalizado)
                }
                is ElementoPagina.Imagen -> {
                    dos.writeByte(EL_IMAGEN.toInt())
                    dos.writeLong(el.id)
                    dos.writeFloat(el.left)
                    dos.writeFloat(el.top)
                    dos.writeFloat(el.right)
                    dos.writeFloat(el.bottom)
                    escribirBytes(dos, el.pngBytes)
                }
                is ElementoPagina.Texto -> {
                    dos.writeByte(EL_TEXTO.toInt())
                    dos.writeLong(el.id)
                    dos.writeFloat(el.x)
                    dos.writeFloat(el.y)
                    dos.writeUTF(el.font)
                    dos.writeFloat(el.size)
                    dos.writeInt(el.colorArgb)
                    escribirStringLargo(dos, el.contenido)
                }
                is ElementoPagina.TexImage -> {
                    dos.writeByte(EL_TEXIMAGE.toInt())
                    dos.writeLong(el.id)
                    dos.writeFloat(el.left)
                    dos.writeFloat(el.top)
                    dos.writeFloat(el.right)
                    dos.writeFloat(el.bottom)
                    escribirStringLargo(dos, el.latexText)
                    escribirBytes(dos, el.previewBytes)
                }
            }
        }

        private fun leerElemento(dis: DataInputStream): ElementoPagina {
            return when (val tipo = dis.readByte()) {
                EL_TRAZO -> {
                    val id = dis.readLong()
                    val tool = HerramientaTrazo.desdeXopp(dis.readUTF())
                    val colorArgb = dis.readInt()
                    val anchoBase = dis.readFloat()
                    val presiones = leerNullableFloatArray(dis)
                    val puntos = leerFloatArray(dis)
                    val estiloLinea = EstiloLinea.desdeXopp(leerNullableUtf(dis))
                    val capStyle = EstiloExtremo.desdeXopp(dis.readUTF())
                    val rellenoRaw = dis.readInt()
                    val rellenoAlpha = if (rellenoRaw in 0..255) rellenoRaw else null
                    val audioFn = leerNullableUtf(dis)
                    val tieneAudioTs = dis.readBoolean()
                    val audioTs = if (tieneAudioTs) dis.readLong() else null
                    val patronPersonalizado = leerNullableUtf(dis)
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
                        patronLineaPersonalizado = patronPersonalizado,
                        id = id,
                    )
                }
                EL_IMAGEN -> ElementoPagina.Imagen(
                    id = dis.readLong(),
                    left = dis.readFloat(),
                    top = dis.readFloat(),
                    right = dis.readFloat(),
                    bottom = dis.readFloat(),
                    pngBytes = leerBytes(dis),
                )
                EL_TEXTO -> ElementoPagina.Texto(
                    id = dis.readLong(),
                    x = dis.readFloat(),
                    y = dis.readFloat(),
                    font = dis.readUTF(),
                    size = dis.readFloat(),
                    colorArgb = dis.readInt(),
                    contenido = leerStringLargo(dis),
                )
                EL_TEXIMAGE -> ElementoPagina.TexImage(
                    id = dis.readLong(),
                    left = dis.readFloat(),
                    top = dis.readFloat(),
                    right = dis.readFloat(),
                    bottom = dis.readFloat(),
                    latexText = leerStringLargo(dis),
                    previewBytes = leerBytes(dis),
                )
                else -> throw IOException("Tipo de elemento desconocido en journal: $tipo")
            }
        }

        private fun escribirNullableUtf(dos: DataOutputStream, valor: String?) {
            if (valor == null) {
                dos.writeBoolean(false)
            } else {
                dos.writeBoolean(true)
                dos.writeUTF(valor)
            }
        }

        private fun leerNullableUtf(dis: DataInputStream): String? =
            if (dis.readBoolean()) dis.readUTF() else null

        /** Evita el límite de 65 KB de `DataOutputStream.writeUTF` en textos/LaTeX largos. */
        private fun escribirStringLargo(dos: DataOutputStream, valor: String) {
            val bytes = valor.toByteArray(Charsets.UTF_8)
            escribirBytes(dos, bytes)
        }

        private fun leerStringLargo(dis: DataInputStream): String =
            String(leerBytes(dis), Charsets.UTF_8)

        private fun escribirBytes(dos: DataOutputStream, bytes: ByteArray) {
            dos.writeInt(bytes.size)
            dos.write(bytes)
        }

        private fun leerBytes(dis: DataInputStream): ByteArray {
            val len = dis.readInt()
            if (len < 0 || len > TAMANO_MAXIMO_REGISTRO_BYTES) {
                throw IOException("Longitud de arreglo de bytes inválida: $len")
            }
            val arr = ByteArray(len)
            dis.readFully(arr)
            return arr
        }

        private fun escribirNullableBytes(dos: DataOutputStream, bytes: ByteArray?) {
            if (bytes == null) {
                dos.writeInt(-1)
            } else {
                escribirBytes(dos, bytes)
            }
        }

        private fun leerNullableBytes(dis: DataInputStream): ByteArray? {
            val len = dis.readInt()
            if (len < 0) return null
            if (len > TAMANO_MAXIMO_REGISTRO_BYTES) {
                throw IOException("Longitud de bytes nullable inválida: $len")
            }
            val arr = ByteArray(len)
            dis.readFully(arr)
            return arr
        }

        private fun escribirFloatArray(dos: DataOutputStream, arr: FloatArray) {
            dos.writeInt(arr.size)
            for (v in arr) dos.writeFloat(v)
        }

        private fun leerFloatArray(dis: DataInputStream): FloatArray {
            val len = dis.readInt()
            if (len < 0 || len > TAMANO_MAXIMO_REGISTRO_BYTES / 4) {
                throw IOException("Longitud de FloatArray inválida: $len")
            }
            val arr = FloatArray(len)
            for (i in 0 until len) arr[i] = dis.readFloat()
            return arr
        }

        private fun escribirNullableFloatArray(dos: DataOutputStream, arr: FloatArray?) {
            if (arr == null) {
                dos.writeInt(-1)
            } else {
                escribirFloatArray(dos, arr)
            }
        }

        private fun leerNullableFloatArray(dis: DataInputStream): FloatArray? {
            val len = dis.readInt()
            if (len < 0) return null
            if (len > TAMANO_MAXIMO_REGISTRO_BYTES / 4) {
                throw IOException("Longitud de FloatArray nullable inválida: $len")
            }
            val arr = FloatArray(len)
            for (i in 0 until len) arr[i] = dis.readFloat()
            return arr
        }
    }
}

/** Métricas observables del escritor debounced para pruebas y diagnóstico de latencia. */
data class MetricasEscritorJournal(
    val totalOperacionesEscritas: Long,
    val totalVolcadosDisco: Long,
    val duracionTotalEscrituraNs: Long,
    val ultimoVolcadoNs: Long,
) {
    val promedioMsPorOperacion: Double
        get() = if (totalOperacionesEscritas <= 0L) 0.0
        else (duracionTotalEscrituraNs / 1_000_000.0) / totalOperacionesEscritas.toDouble()
}

/**
 * Escritor incremental debounced y serializado para `journal.bin` (`F3.8`).
 *
 * Garantías de ingeniería:
 * 1. **Latencia UI `< 0.05 ms` y escritura en disco `< 2 ms`/trazo:** [encolar] nunca bloquea
 *    el hilo principal; agrupa ráfagas cortas (`debounceMs`) y escribe en un único `write()+flush()`
 *    sobre una [JournalAutoguardado.SesionJournal] abierta persistente por `docId`.
 * 2. **Cero corrupción por concurrencia:** toda E/S de `journal.bin` corre en un único hilo
 *    dedicado (`Apuntes-JournalWriter`) sin solapamiento entre trazos rápidos ni compactaciones.
 * 3. **Compactación tipo WAL sin pérdida ni duplicación:** [confirmarCompilacionHasta] elimina
 *    `journal.bin` si no hubo ediciones posteriores a la instantánea compilada en `doc.xopp`, o
 *    reescribe atómicamente `journal.bin` conservando únicamente las operaciones con generación
 *    estrictamente posterior.
 */
class EscritorJournalDebounced(
    private val journal: JournalAutoguardado,
    private val debounceMs: Long = DEBOUNCE_DEFECTO_MS,
    private val maxEsperaMs: Long = MAX_ESPERA_DEFECTO_MS,
    private val umbralLoteInmediato: Int = UMBRAL_LOTE_INMEDIATO_DEFECTO,
) : Closeable {

    private data class RegistroEncolado(
        val generacion: Long,
        val operacion: OperacionJournal,
    )

    private class EstadoDoc {
        var generacion: Long = 0L
        var tuvoRecuperacionPendiente: Boolean = false
        var primerPendienteMs: Long = 0L
        val colaPendiente = ArrayList<RegistroEncolado>()
        val opsDesdeCompilacion = ArrayList<RegistroEncolado>()
        var tareaDebounce: ScheduledFuture<*>? = null
    }

    private val lock = Any()
    private val estados = HashMap<String, EstadoDoc>()
    // Manipulado exclusivamente en el hilo `executor`
    private val sesionesAbiertas = HashMap<String, JournalAutoguardado.SesionJournal>()

    @Volatile
    private var cerrado = false

    private var totalOpsEscritas = 0L
    private var totalVolcados = 0L
    private var totalEscrituraNs = 0L
    private var ultimoVolcadoNs = 0L

    private val executor: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "Apuntes-JournalWriter").apply {
            isDaemon = true
        }
    }

    /** Encola una operación incremental sin bloquear y devuelve su generación monotónica. */
    fun encolar(docId: String, operacion: OperacionJournal): Long =
        encolar(docId, listOf(operacion))

    /** Encola una o más operaciones incrementales con debounce coalescido. */
    fun encolar(docId: String, operaciones: List<OperacionJournal>): Long {
        if (operaciones.isEmpty()) return generacionActual(docId)
        val ahoraMs = System.currentTimeMillis()
        var dispararInmediato = false
        val genFinal: Long

        synchronized(lock) {
            if (cerrado) return estados[docId]?.generacion ?: 0L
            val st = estados.getOrPut(docId) { EstadoDoc() }
            if (st.colaPendiente.isEmpty()) {
                st.primerPendienteMs = ahoraMs
            }
            for (op in operaciones) {
                st.generacion++
                val reg = RegistroEncolado(st.generacion, op)
                st.colaPendiente.add(reg)
                st.opsDesdeCompilacion.add(reg)
            }
            genFinal = st.generacion

            val excedioLote = st.colaPendiente.size >= umbralLoteInmediato
            val excedioEspera = (ahoraMs - st.primerPendienteMs) >= maxEsperaMs
            if (excedioLote || excedioEspera || debounceMs <= 0L) {
                st.tareaDebounce?.cancel(false)
                st.tareaDebounce = null
                dispararInmediato = true
            } else {
                st.tareaDebounce?.cancel(false)
                st.tareaDebounce = executor.schedule(
                    { volcarEnHiloEscritor(docId, forzarDisco = false) },
                    debounceMs,
                    TimeUnit.MILLISECONDS,
                )
            }
        }

        if (dispararInmediato) {
            try {
                executor.execute { volcarEnHiloEscritor(docId, forzarDisco = false) }
            } catch (_: Exception) {
                // El escritor fue cerrado concurrentemente.
            }
        }
        return genFinal
    }

    /** Marca que [docId] se abrió recuperando trazos desde `journal.bin` y requiere compactarse en pausa/salida. */
    fun marcarRecuperadoDesdeJournal(docId: String) {
        synchronized(lock) {
            estados.getOrPut(docId) { EstadoDoc() }.tuvoRecuperacionPendiente = true
        }
    }

    fun generacionActual(docId: String): Long = synchronized(lock) {
        estados[docId]?.generacion ?: 0L
    }

    fun operacionesSinCompilar(docId: String): Int = synchronized(lock) {
        estados[docId]?.opsDesdeCompilacion?.size ?: 0
    }

    fun requiereCompilacion(docId: String): Boolean = synchronized(lock) {
        val st = estados[docId] ?: return@synchronized false
        st.tuvoRecuperacionPendiente || st.opsDesdeCompilacion.isNotEmpty()
    }

    fun metricas(): MetricasEscritorJournal = synchronized(lock) {
        MetricasEscritorJournal(
            totalOperacionesEscritas = totalOpsEscritas,
            totalVolcadosDisco = totalVolcados,
            duracionTotalEscrituraNs = totalEscrituraNs,
            ultimoVolcadoNs = ultimoVolcadoNs,
        )
    }

    /**
     * Vacía inmediatamente a `journal.bin` cualquier operación pendiente en el búfer de debounce
     * de [docId] y espera su finalización (típ. `< 2 ms`). Ideal para `onPause`, cambio de pestaña
     * y antes de compilar `doc.xopp`.
     */
    fun vaciarSincrono(docId: String, forzarDisco: Boolean = false) {
        if (cerrado) return
        try {
            executor.submit(
                Callable {
                    volcarEnHiloEscritor(docId, forzarDisco)
                },
            ).get(TIMEOUT_VACIADO_MS, TimeUnit.MILLISECONDS)
        } catch (_: Exception) {
            // Best-effort en caso de interrupción o cierre del proceso.
        }
    }

    /** Vacía a disco todos los documentos con operaciones pendientes en el búfer de debounce. */
    fun vaciarTodosSincrono(forzarDisco: Boolean = false) {
        if (cerrado) return
        val ids = synchronized(lock) { estados.keys.toList() }
        if (ids.isEmpty()) return
        try {
            executor.submit(
                Callable {
                    for (id in ids) {
                        volcarEnHiloEscritor(id, forzarDisco)
                    }
                },
            ).get(TIMEOUT_VACIADO_MS, TimeUnit.MILLISECONDS)
        } catch (_: Exception) {
            // Best-effort.
        }
    }

    /**
     * Completa el checkpoint tras escribir atómicamente `doc.xopp` hasta [generacionCompilada].
     *
     * Si no llegaron operaciones posteriores a [generacionCompilada], borra `journal.bin`.
     * Si llegaron nuevas ediciones mientras `doc.xopp` se estaba comprimiendo, reescribe
     * `journal.bin` atómicamente conservando únicamente el delta estrictamente posterior.
     */
    fun confirmarCompilacionHasta(docId: String, generacionCompilada: Long) {
        if (cerrado) return
        try {
            executor.submit(
                Callable {
                    compactarEnHiloEscritor(docId, generacionCompilada)
                },
            ).get(TIMEOUT_VACIADO_MS, TimeUnit.MILLISECONDS)
        } catch (_: Exception) {
            // Si falla la compactación, el journal queda íntegro como respaldo.
        }
    }

    /** Cierra el descriptor de `journal.bin` de [docId] tras vaciar cualquier operación pendiente. */
    fun cerrarSesion(docId: String) {
        if (cerrado) return
        try {
            executor.submit(
                Callable {
                    volcarEnHiloEscritor(docId, forzarDisco = false)
                    cerrarSesionEnHiloEscritor(docId)
                },
            ).get(TIMEOUT_VACIADO_MS, TimeUnit.MILLISECONDS)
        } catch (_: Exception) {
        }
    }

    override fun close() {
        val ids: List<String>
        synchronized(lock) {
            if (cerrado) return
            cerrado = true
            ids = estados.keys.toList()
            for (st in estados.values) {
                st.tareaDebounce?.cancel(false)
                st.tareaDebounce = null
            }
        }
        try {
            executor.submit(
                Callable {
                    for (id in ids) {
                        volcarEnHiloEscritor(id, forzarDisco = false)
                        cerrarSesionEnHiloEscritor(id)
                    }
                },
            ).get(TIMEOUT_VACIADO_MS, TimeUnit.MILLISECONDS)
        } catch (_: Exception) {
        } finally {
            executor.shutdown()
        }
    }

    private fun volcarEnHiloEscritor(docId: String, forzarDisco: Boolean) {
        val lote: List<OperacionJournal>
        synchronized(lock) {
            val st = estados[docId] ?: return
            st.tareaDebounce?.cancel(false)
            st.tareaDebounce = null
            if (st.colaPendiente.isEmpty()) {
                lote = emptyList()
            } else {
                lote = st.colaPendiente.mapTo(ArrayList(st.colaPendiente.size)) { it.operacion }
                st.colaPendiente.clear()
                st.primerPendienteMs = 0L
            }
        }

        if (lote.isEmpty()) {
            if (forzarDisco) {
                try {
                    sesionesAbiertas[docId]?.sincronizarDisco()
                } catch (_: Exception) {
                }
            }
            return
        }

        val inicioNs = System.nanoTime()
        try {
            val sesion = sesionesAbiertas.getOrPut(docId) { journal.abrirSesion(docId) }
            sesion.registrarLote(lote, forzarDisco = forzarDisco)
            val durNs = System.nanoTime() - inicioNs
            synchronized(lock) {
                totalOpsEscritas += lote.size.toLong()
                totalVolcados += 1L
                totalEscrituraNs += durNs
                ultimoVolcadoNs = durNs
            }
        } catch (_: Exception) {
            // Cerrar y reintentar una vez con sesión limpia si el descriptor fue invalidado.
            cerrarSesionEnHiloEscritor(docId)
            try {
                val nueva = journal.abrirSesion(docId)
                sesionesAbiertas[docId] = nueva
                nueva.registrarLote(lote, forzarDisco = forzarDisco)
                val durNs = System.nanoTime() - inicioNs
                synchronized(lock) {
                    totalOpsEscritas += lote.size.toLong()
                    totalVolcados += 1L
                    totalEscrituraNs += durNs
                    ultimoVolcadoNs = durNs
                }
            } catch (_: Exception) {
                // No crashear el editor por un error transitorio de E/S.
            }
        }
    }

    private fun compactarEnHiloEscritor(docId: String, generacionCompilada: Long) {
        cerrarSesionEnHiloEscritor(docId)

        val opsPosteriores: List<OperacionJournal>
        synchronized(lock) {
            val st = estados.getOrPut(docId) { EstadoDoc() }
            st.tareaDebounce?.cancel(false)
            st.tareaDebounce = null
            st.colaPendiente.clear()
            st.primerPendienteMs = 0L

            val restantes = st.opsDesdeCompilacion.filter { it.generacion > generacionCompilada }
            st.opsDesdeCompilacion.clear()
            st.opsDesdeCompilacion.addAll(restantes)
            st.tuvoRecuperacionPendiente = false
            opsPosteriores = restantes.mapTo(ArrayList(restantes.size)) { it.operacion }
        }

        try {
            if (opsPosteriores.isEmpty()) {
                journal.limpiarJournal(docId)
            } else {
                journal.escribirOperacionesAtomico(docId, opsPosteriores, forzarDisco = false)
            }
        } catch (_: Exception) {
            // Si falla la limpieza, mantener el archivo actual sin corromper `doc.xopp`.
        }
    }

    private fun cerrarSesionEnHiloEscritor(docId: String) {
        val sesion = sesionesAbiertas.remove(docId) ?: return
        try {
            sesion.close()
        } catch (_: Exception) {
        }
    }

    companion object {
        const val DEBOUNCE_DEFECTO_MS = 80L
        const val MAX_ESPERA_DEFECTO_MS = 250L
        const val UMBRAL_LOTE_INMEDIATO_DEFECTO = 8
        private const val TIMEOUT_VACIADO_MS = 2_000L
    }
}
