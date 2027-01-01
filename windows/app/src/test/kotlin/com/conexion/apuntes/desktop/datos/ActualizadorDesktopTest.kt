package com.conexion.apuntes.desktop.datos

import com.conexion.apuntes.datos.ManifiestoActualizaciones
import com.conexion.apuntes.datos.PaqueteActualizacion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ActualizadorDesktopTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun noAnunciaActualizacionMientrasDriveAunNoSincronizaElMsi() {
        val raiz = tempFolder.newFolder("Apuntes")
        val dirApp = File(raiz, ManifiestoActualizaciones.CARPETA_APP).apply { mkdirs() }
        val manifiesto = File(dirApp, ManifiestoActualizaciones.ARCHIVO_MANIFIESTO)
        manifiesto.writeText(
            """
            {
              "version": 1,
              "windows": {
                "versionCode": 3,
                "versionName": "1.1.0",
                "archivo": "Apuntes-1.1.0.msi",
                "bytes": 1024
              }
            }
            """.trimIndent(),
        )
        val actual = VersionAppDesktop(2, "1.0.2")

        // Sin .msi todavía en Drive -> no debe mostrar el aviso prematuro
        assertNull(ActualizadorDesktop.buscarActualizacion(raiz, actual = actual, exigirBinarioEnDrive = true))
        // Consulta sin exigir binario sí detecta que está anunciada
        assertNotNull(ActualizadorDesktop.buscarActualizacion(raiz, actual = actual, exigirBinarioEnDrive = false))

        // Con .msi parcial (500 < 1024 bytes) -> sigue esperando
        val msi = File(dirApp, "Apuntes-1.1.0.msi")
        msi.writeBytes(ByteArray(500) { 1 })
        assertNull(ActualizadorDesktop.buscarActualizacion(raiz, actual = actual, exigirBinarioEnDrive = true))

        // Con .msi completo -> ya aparece lista
        msi.writeBytes(ByteArray(1024) { 2 })
        val lista: PaqueteActualizacion? = ActualizadorDesktop.buscarActualizacion(raiz, actual = actual, exigirBinarioEnDrive = true)
        assertNotNull(lista)
        assertEquals("1.1.0", lista!!.versionName)
    }

    @Test
    fun copiarConProgresoUsaTotalEsperadoCuandoStreamInicialReportaTamano() {
        val origen = tempFolder.newFile("orig.bin").apply { writeBytes(ByteArray(256) { it.toByte() }) }
        val destino = File(tempFolder.root, "dest.bin")
        val porcentajes = ArrayList<Int>()
        ActualizadorDesktop.copiarConProgreso(origen, destino, totalEsperadoBytes = 256L) {
            porcentajes.add(it)
        }
        assertEquals(256L, destino.length())
        assertTrue(porcentajes.contains(100))
    }

    @Test
    fun f5A6MismaVersionNoMuestraBannerYReconciliaJpackageYScriptMsi() {
        val raiz = tempFolder.newFolder("Apuntes_same_ver")
        val dirApp = File(raiz, ManifiestoActualizaciones.CARPETA_APP).apply { mkdirs() }
        File(dirApp, ManifiestoActualizaciones.ARCHIVO_MANIFIESTO).writeText(
            """
            {
              "version": 1,
              "windows": {
                "versionCode": 3,
                "versionName": "1.1.0",
                "archivo": "Apuntes-1.1.0.msi",
                "bytes": 16
              }
            }
            """.trimIndent(),
        )
        File(dirApp, "Apuntes-1.1.0.msi").writeBytes(ByteArray(16) { 7 })

        // Ya instalada v1.1.0 (code 3) -> NO debe anunciar actualización disponible
        val misma = ActualizadorDesktop.buscarActualizacion(
            raiz,
            actual = VersionAppDesktop(3, "1.1.0"),
            exigirBinarioEnDrive = true,
        )
        assertNull("Ya estando en v1.1.0 no debe anunciar v1.1.0 como disponible", misma)

        // Si version.properties estuviera desfasado (1.0.2) pero jpackage.app-version es 1.1.0 -> reconcilia
        val reconciliada = ActualizadorDesktop.reconciliarVersionConJpackage(
            VersionAppDesktop(2, "1.0.2"),
            "1.1.0",
        )
        assertEquals("1.1.0", reconciliada.versionName)
        assertTrue(reconciliada.versionCode >= 3)
        assertNull(ActualizadorDesktop.buscarActualizacion(raiz, actual = reconciliada, exigirBinarioEnDrive = true))

        // Script MSI incluye log de diagnóstico, validación de ExitCode y búsqueda de instalación MSI nueva
        val dirTemp = tempFolder.newFolder("msi_script_test")
        val script = File(dirTemp, "aplicar_actualizacion.ps1")
        ActualizadorDesktop.escribirScriptMsi(
            script = script,
            pidActual = 1234L,
            archivoMsi = File(dirApp, "Apuntes-1.1.0.msi"),
            rutaExeActual = File("C:\\Program Files\\Apuntes\\Apuntes.exe"),
            dirLimpieza = dirTemp,
        )
        val contenido = script.readText()
        assertTrue(contenido.contains("/l*v"))
        assertTrue(contenido.contains("ExitCode"))
        assertTrue(contenido.contains("Apuntes.lnk"))
    }
}
