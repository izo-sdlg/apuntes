package com.conexion.apuntes.datos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ManifiestoActualizacionesTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun roundtripJsonPreservaWindowsYAndroidConCaracteresEspeciales() {
        val original = ManifiestoActualizaciones(
            version = 1,
            windows = PaqueteActualizacion(
                versionCode = 2,
                versionName = "1.0.2",
                archivo = "Apuntes-1.0.2.msi",
                archivoPortable = "Apuntes-1.0.2-Windows-Portable.zip",
                sha256 = "a".repeat(64),
                sha256Portable = "b".repeat(64),
                bytes = 76_894_676L,
                bytesPortable = 75_552_512L,
                notas = "Auto-actualizador y limpieza de materias.\nSegunda línea \"con comillas\".",
                publicadoUtc = 1798758000000L,
            ),
            android = PaqueteActualizacion(
                versionCode = 2,
                versionName = "1.0.2",
                archivo = "Apuntes-1.0.2-Android.apk",
                sha256 = "c".repeat(64),
                bytes = 19_400_120L,
                notas = "Descarga desde Drive + instalación directa.",
                publicadoUtc = 1798758000000L,
            ),
        )

        val json = ManifiestoActualizaciones.codificarJson(original)
        val leido = ManifiestoActualizaciones.decodificarJson(json)
        assertNotNull(leido)
        assertEquals(original, leido)
    }

    @Test
    fun deteccionVersionUsaVersionCodeYRespaldoSemVer() {
        val pkg = PaqueteActualizacion(
            versionCode = 3,
            versionName = "1.0.3",
            archivo = "Apuntes-1.0.3.msi",
        )
        assertTrue(ManifiestoActualizaciones.hayActualizacionDisponible(pkg, 2, "1.0.2"))
        assertFalse(ManifiestoActualizaciones.hayActualizacionDisponible(pkg, 3, "1.0.3"))
        assertFalse(ManifiestoActualizaciones.hayActualizacionDisponible(pkg, 4, "1.0.4"))
        // Mismo versionCode pero SemVer mayor
        assertTrue(ManifiestoActualizaciones.hayActualizacionDisponible(pkg, 3, "1.0.2"))
        assertTrue(ManifiestoActualizaciones.compararSemVer("1.0.10", "1.0.2") > 0)
        assertEquals(0, ManifiestoActualizaciones.compararSemVer("v1.0.2", "1.0.2"))
    }

    @Test
    fun verificacionSha256RechazaArchivosCorruptosOHashInvalido() {
        val archivo = tmp.newFile("prueba.bin")
        archivo.writeText("contenido real de prueba Papel Calmo", Charsets.UTF_8)

        val sha = ManifiestoActualizaciones.calcularSha256(archivo)
        assertEquals(64, sha.length)
        assertTrue(ManifiestoActualizaciones.verificarSha256(archivo, sha))
        assertTrue(ManifiestoActualizaciones.verificarSha256(archivo, sha.uppercase()))
        assertFalse(ManifiestoActualizaciones.verificarSha256(archivo, "0".repeat(64)))
        assertFalse(ManifiestoActualizaciones.verificarSha256(archivo, ""))
        assertFalse(ManifiestoActualizaciones.verificarSha256(archivo, "no-es-sha"))
    }

    @Test
    fun jsonInvalidoNoLanzaExcepcion() {
        assertNull(ManifiestoActualizaciones.decodificarJson(""))
        assertNull(ManifiestoActualizaciones.decodificarJson("{corrupto"))
        assertNull(ManifiestoActualizaciones.decodificarJson("{\"version\": 1}"))
    }
}
