package com.conexion.apuntes.motor

import com.conexion.apuntes.documento.Capa
import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.HerramientaTrazo
import com.conexion.apuntes.documento.Pagina
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class UtilAudioXoppTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun extraeAnclasYRespaldoXournalYResuelveArchivosConSeguridad() {
        val ancla = ElementoPagina.Trazo(
            tool = HerramientaTrazo.PEN,
            colorArgb = 0x00000000,
            anchoBase = 0.2f,
            puntos = floatArrayOf(80f, 110f, 80.5f, 110.5f),
            audioFn = "audio_1767200000000.m4a",
            audioTs = 0L,
        )
        val trazoXournal = ElementoPagina.Trazo(
            tool = HerramientaTrazo.PEN,
            colorArgb = 0xFF1D1F24.toInt(),
            anchoBase = 1.41f,
            puntos = floatArrayOf(120f, 200f, 180f, 210f),
            audioFn = "clase_xournal.m4a",
            audioTs = 12_500L,
        )
        assertTrue(UtilAudioXopp.esTrazoAnclaAudio(ancla))
        assertFalse(UtilAudioXopp.esTrazoAnclaAudio(trazoXournal))

        val doc = Documento(
            docId = "doc_audio_util",
            titulo = "Audio compartido",
            paginas = mutableListOf(
                Pagina(capas = mutableListOf(Capa(elementos = mutableListOf(ancla, trazoXournal)))),
            ),
        )

        val marcadores = UtilAudioXopp.extraerMarcadoresDeDocumento(doc)
        assertEquals(2, marcadores.size)
        assertEquals("audio_1767200000000.m4a", marcadores[0].archivo)
        assertEquals("clase_xournal.m4a", marcadores[1].archivo)
        assertEquals(12_500L, marcadores[1].tsMs)

        assertEquals(
            listOf("audio_1767200000000.m4a", "clase_xournal.m4a"),
            UtilAudioXopp.archivosAudioReferenciados(doc),
        )
        assertEquals("Audio 1", UtilAudioXopp.etiquetaLegibleArchivo("audio_1767200000000.m4a", 1))
        assertEquals("clase_xournal", UtilAudioXopp.etiquetaLegibleArchivo("clase_xournal.m4a", 2))
        assertEquals("1:05", UtilAudioXopp.formatearTiempoMs(65_000L))

        val dir = tempFolder.newFolder("audios")
        val f = File(dir, "audio_1767200000000.m4a").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        assertNotNull(UtilAudioXopp.resolverArchivoAudioEnCarpeta(dir, "audio_1767200000000.m4a"))
        assertEquals(f.name, UtilAudioXopp.resolverArchivoAudioEnCarpeta(dir, "AUDIO_1767200000000.M4A")?.name)
        assertNull(UtilAudioXopp.resolverArchivoAudioEnCarpeta(dir, "../secreto.m4a"))
    }
}
