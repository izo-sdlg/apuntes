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

    @Test
    fun f5A11ReconoceAnclaAndroidYEscaneaNombresEnXoppYArbol() {
        // Formato exacto emitido por RelojAudioSincronizado.crearTrazoAnclaAudio en Android
        val anclaAndroid1 = ElementoPagina.Trazo(
            tool = HerramientaTrazo.PEN,
            colorArgb = 0xFF007AFF.toInt(),
            anchoBase = 2.26f,
            puntos = floatArrayOf(327.86f, 191.91f, 327.96f, 192.01f),
            audioFn = "audio_1798804121729.m4a",
            audioTs = 0L,
        )
        val anclaAndroid2 = ElementoPagina.Trazo(
            tool = HerramientaTrazo.PEN,
            colorArgb = 0xFF007AFF.toInt(),
            anchoBase = 2.26f,
            puntos = floatArrayOf(120f, 340f, 120.1f, 340.1f),
            audioFn = "audio_1798804121729.m4a",
            audioTs = 0L,
        )
        assertTrue(UtilAudioXopp.esTrazoAnclaAudio(anclaAndroid1))
        assertTrue(UtilAudioXopp.esTrazoAnclaAudio(anclaAndroid2))

        val doc = Documento(
            docId = "doc_f5a11",
            titulo = "Apunte 31 dic",
            paginas = mutableListOf(
                Pagina(capas = mutableListOf(Capa(elementos = mutableListOf(anclaAndroid1, anclaAndroid2)))),
            ),
        )
        assertEquals(2, UtilAudioXopp.extraerMarcadoresDeDocumento(doc).size)

        val dirRaiz = tempFolder.newFolder("clases_f5a11")
        val subCalc = File(dirRaiz, "Calc/2027-01").apply { mkdirs() }
        val xopp = File(subCalc, "2027-01-01_Apunte.xopp")
        com.conexion.apuntes.documento.CodecXopp.escribirArchivo(doc, xopp)

        assertEquals(listOf("audio_1798804121729.m4a"), UtilAudioXopp.extraerNombresAudioDeXopp(xopp))
        assertTrue(UtilAudioXopp.xoppReferenciaAudio(xopp, "audio_1798804121729.m4a"))
        assertFalse(UtilAudioXopp.xoppReferenciaAudio(xopp, "otro.m4a"))

        val m4a = File(subCalc, "audio_1798804121729.m4a").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        val hallado = UtilAudioXopp.buscarArchivoAudioEnArbol(dirRaiz, "audio_1798804121729.m4a")
        assertNotNull(hallado)
        assertEquals(m4a.canonicalFile, hallado!!.canonicalFile)
    }

    @Test
    fun f5A12PulsoResalteAudioArrancaYTerminaEnCeroConTresPulsosSuaves() {
        assertEquals(0f, UtilAudioXopp.intensidadPulsoResalte(-10L), 0.0001f)
        assertEquals(0f, UtilAudioXopp.intensidadPulsoResalte(0L), 0.0001f)
        val pico1 = UtilAudioXopp.intensidadPulsoResalte(UtilAudioXopp.DURACION_RESALTE_AUDIO_MS / 6L)
        assertTrue("El primer pulso debe alcanzar pico cercano a 1f ($pico1)", pico1 > 0.95f)
        val valle1 = UtilAudioXopp.intensidadPulsoResalte(UtilAudioXopp.DURACION_RESALTE_AUDIO_MS / 3L)
        assertTrue("Entre pulsos debe volver suavemente a 0 ($valle1)", valle1 < 0.05f)
        val pico3 = UtilAudioXopp.intensidadPulsoResalte((UtilAudioXopp.DURACION_RESALTE_AUDIO_MS * 5L) / 6L)
        assertTrue("El tercer pulso debe atenuarse sutilmente ($pico3)", pico3 in 0.4f..0.75f)
        assertEquals(0f, UtilAudioXopp.intensidadPulsoResalte(UtilAudioXopp.DURACION_RESALTE_AUDIO_MS), 0.0001f)
        assertEquals(0f, UtilAudioXopp.intensidadPulsoResalte(UtilAudioXopp.DURACION_RESALTE_AUDIO_MS + 500L), 0.0001f)
    }
}
