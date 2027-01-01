package com.conexion.apuntes.desktop.datos

import com.conexion.apuntes.datos.ManifiestoActualizaciones
import com.conexion.apuntes.datos.PaqueteActualizacion
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.Properties
import java.util.zip.ZipInputStream

/** Versión compilada de la aplicación Windows (`version_app.properties`). */
data class VersionAppDesktop(
    val versionCode: Int,
    val versionName: String,
)

/**
 * Auto-actualizador Windows (`F3.A9`) vía Google Drive (`Mi unidad\Apuntes\app\actualizaciones.json`):
 * - Lee el manifiesto compartido sin requerir tokens externos.
 * - Copia el paquete a `%LOCALAPPDATA%\Apuntes\actualizaciones\` y valida `SHA-256` estrictamente.
 * - Detecta automáticamente instalación MSI (`perUserInstall`) vs Portable (`%LOCALAPPDATA%\Apuntes\app`
 *   o carpeta con `LEEME_PORTABLE.txt`), aplica la actualización en segundo plano y relanza `Apuntes.exe`.
 */
object ActualizadorDesktop {

    val versionActual: VersionAppDesktop by lazy { cargarVersionEmpaquetada() }

    private fun cargarVersionEmpaquetada(): VersionAppDesktop {
        val desdeProps = try {
            val stream = ActualizadorDesktop::class.java.classLoader
                ?.getResourceAsStream("version_app.properties")
            if (stream != null) {
                val props = Properties()
                stream.use { props.load(it) }
                val code = props.getProperty("versionCode")?.trim()?.toIntOrNull() ?: 4
                val name = props.getProperty("versionName")?.trim()?.takeIf { it.isNotBlank() } ?: "1.1.1"
                VersionAppDesktop(code, name)
            } else {
                VersionAppDesktop(4, "1.1.1")
            }
        } catch (_: Throwable) {
            VersionAppDesktop(4, "1.1.1")
        }
        return reconciliarVersionConJpackage(desdeProps, System.getProperty("jpackage.app-version"))
    }

    /**
     * Si el paquete `jpackage` reporta `-Djpackage.app-version=X.Y.Z` más reciente que
     * `version_app.properties`, evita anunciar falsamente la misma versión ya instalada (`F5.A6`).
     */
    internal fun reconciliarVersionConJpackage(
        desdeProps: VersionAppDesktop,
        jpackageAppVersion: String?,
    ): VersionAppDesktop {
        val jp = jpackageAppVersion?.trim()?.takeIf { it.isNotEmpty() } ?: return desdeProps
        return if (ManifiestoActualizaciones.compararSemVer(jp, desdeProps.versionName) > 0) {
            desdeProps.copy(
                versionCode = maxOf(desdeProps.versionCode + 1, 3),
                versionName = jp,
            )
        } else {
            desdeProps
        }
    }

    fun archivoManifiesto(carpetaRaizApuntes: File): File =
        File(File(carpetaRaizApuntes, ManifiestoActualizaciones.CARPETA_APP), ManifiestoActualizaciones.ARCHIVO_MANIFIESTO)

    /**
     * Comprueba si el binario objetivo (`.msi` o `.zip` portable) ya aparece en `Apuntes/app/`
     * dentro de Google Drive (evita anunciar la actualización mientras la otra PC aún está
     * subiendo los ~73 MB del instalador después de haber subido `actualizaciones.json` de 1 KB).
     */
    fun binarioDisponibleEnDrive(
        carpetaRaizApuntes: File,
        paquete: PaqueteActualizacion,
        dirDatosApp: File? = null,
    ): Boolean {
        val dirAppDrive = File(carpetaRaizApuntes, ManifiestoActualizaciones.CARPETA_APP)
        // Refrescar caché de directorio del sistema de archivos virtual de Google Drive
        val entradas = try {
            dirAppDrive.listFiles()
        } catch (_: Throwable) {
            null
        }
        val exeActual = detectarEjecutableActual()
        val preferirPortable = dirDatosApp != null &&
            esInstalacionPortable(exeActual, dirDatosApp) &&
            paquete.archivoPortable.isNotBlank()

        val nombreObjetivo = if (preferirPortable) paquete.archivoPortable else paquete.archivo
        if (nombreObjetivo.isBlank()) return false
        val esperadoBytes = if (preferirPortable) paquete.bytesPortable else paquete.bytes

        val encontrado = entradas?.firstOrNull { it.name.equals(nombreObjetivo, ignoreCase = true) }
            ?: File(dirAppDrive, nombreObjetivo)
        if (!encontrado.isFile) return false
        val len = encontrado.length()
        // En Google Drive Stream, un placeholder en nube puede reportar el tamaño real o 0 antes de leerse;
        // si reporta un tamaño intermedio estrictamente menor al esperado, todavía se está escribiendo/subiendo.
        if (esperadoBytes > 0L && len > 0L && len < esperadoBytes) return false
        return true
    }

    /**
     * Consulta `Apuntes/app/actualizaciones.json` y devuelve el [PaqueteActualizacion] de Windows
     * únicamente si es estrictamente más reciente que [actual] (y opcionalmente si el binario ya
     * terminó de sincronizarse en Google Drive).
     */
    fun buscarActualizacion(
        carpetaRaizApuntes: File,
        actual: VersionAppDesktop = versionActual,
        exigirBinarioEnDrive: Boolean = true,
        dirDatosApp: File? = null,
    ): PaqueteActualizacion? {
        val archivo = archivoManifiesto(carpetaRaizApuntes)
        if (!archivo.isFile) return null
        val json = try {
            archivo.readText(StandardCharsets.UTF_8)
        } catch (_: Throwable) {
            return null
        }
        val man = ManifiestoActualizaciones.decodificarJson(json) ?: return null
        val pkg = man.windows ?: return null
        if (!ManifiestoActualizaciones.hayActualizacionDisponible(pkg, actual.versionCode, actual.versionName)) {
            return null
        }
        if (exigirBinarioEnDrive && !binarioDisponibleEnDrive(carpetaRaizApuntes, pkg, dirDatosApp)) {
            return null
        }
        return pkg
    }

    /** Detecta el ejecutable `Apuntes.exe` actual si no se está corriendo desde `java.exe` en desarrollo. */
    fun detectarEjecutableActual(): File? {
        return try {
            val cmd = ProcessHandle.current().info().command().orElse(null) ?: return null
            val f = File(cmd)
            if (f.isFile && f.name.equals("Apuntes.exe", ignoreCase = true)) f else null
        } catch (_: Throwable) {
            null
        }
    }

    /** Determina si la instalación actual es Portable / `-InstalarLocal` (vs MSI instalado). */
    fun esInstalacionPortable(exeActual: File?, dirDatosApp: File): Boolean {
        if (exeActual == null) return false
        val dirExe = exeActual.parentFile ?: return false
        if (File(dirExe, "LEEME_PORTABLE.txt").isFile) return true
        val dirInstalarLocal = File(dirDatosApp, "app")
        return try {
            dirExe.canonicalFile == dirInstalarLocal.canonicalFile
        } catch (_: Throwable) {
            dirExe.absolutePath.equals(dirInstalarLocal.absolutePath, ignoreCase = true)
        }
    }

    /**
     * Prepara, verifica (`SHA-256`) y lanza la actualización desatendida de Windows.
     * Solo invoca [onSolicitarCierre] cuando el script auxiliar ya se lanzó correctamente.
     */
    @Throws(IOException::class)
    fun prepararYLanzarActualizacion(
        carpetaRaizApuntes: File,
        paquete: PaqueteActualizacion,
        dirDatosApp: File,
        onProgreso: (String) -> Unit,
        onSolicitarCierre: () -> Unit,
    ) {
        val dirAppDrive = File(carpetaRaizApuntes, ManifiestoActualizaciones.CARPETA_APP)
        val exeActual = detectarEjecutableActual()
        // Nunca desviar una instalación Portable hacia la rama MSI si Google Drive aún no refresca
        // el listado virtual de la carpeta (`F5.A6`): verificar con reintento de listado.
        val esPortable = esInstalacionPortable(exeActual, dirDatosApp)
        val preferirPortable = esPortable &&
            paquete.archivoPortable.isNotBlank() &&
            (localizarArchivoEnDriveConReintento(dirAppDrive, paquete.archivoPortable) != null)
        if (esPortable && paquete.archivoPortable.isNotBlank() && !preferirPortable) {
            throw IOException(
                "Google Drive aún está sincronizando ${paquete.archivoPortable} en Apuntes/app. Espera unos segundos y reintenta.",
            )
        }

        val dirTrabajo = File(dirDatosApp, "actualizaciones").apply { mkdirs() }
        // Limpiar descargas previas sin tocar nada fuera de `actualizaciones/`
        dirTrabajo.listFiles()?.forEach { viejo ->
            try {
                if (viejo.isDirectory) viejo.deleteRecursively() else viejo.delete()
            } catch (_: Throwable) {
            }
        }

        val pidActual = ProcessHandle.current().pid()

        if (preferirPortable && exeActual != null) {
            val origenZip = localizarArchivoEnDriveConReintento(dirAppDrive, paquete.archivoPortable)
                ?: throw IOException(
                    "Google Drive aún está subiendo o sincronizando ${paquete.archivoPortable} en Apuntes/app. Espera a que termine la sincronización de Drive y reintenta.",
                )
            val copiaZip = File(dirTrabajo, paquete.archivoPortable)
            copiarConProgreso(origenZip, copiaZip, totalEsperadoBytes = paquete.bytesPortable) { pct ->
                onProgreso("Descargando paquete (${pct}%)…")
            }
            if (copiaZip.length() <= 0L) {
                copiaZip.delete()
                throw IOException("Google Drive devolvió 0 bytes para ${paquete.archivoPortable}. Reintenta cuando Drive termine de sincronizar.")
            }

            if (paquete.sha256Portable.isNotBlank()) {
                onProgreso("Verificando integridad SHA-256…")
                if (!ManifiestoActualizaciones.verificarSha256(copiaZip, paquete.sha256Portable)) {
                    copiaZip.delete()
                    throw IOException("Google Drive aún está sincronizando el archivo (SHA-256 incompleto). Reintenta en unos segundos.")
                }
            }

            onProgreso("Preparando archivos nuevos…")
            val dirExtraido = File(dirTrabajo, "extraido")
            descomprimirZipSeguro(copiaZip, dirExtraido)
            val raizNueva = localizarRaizPortableExtraida(dirExtraido)
                ?: throw IOException("El paquete portable no contiene Apuntes.exe.")

            val script = File(dirTrabajo, "aplicar_actualizacion.ps1")
            escribirScriptPortable(
                script = script,
                pidActual = pidActual,
                dirOrigenNuevo = raizNueva,
                dirDestinoExe = exeActual.parentFile,
                rutaExeRelanzar = exeActual,
                dirLimpieza = dirTrabajo,
            )

            onProgreso("Reiniciando para completar la actualización…")
            lanzarScriptPowerShellOculto(script)
            onSolicitarCierre()
        } else {
            val nombreMsi = paquete.archivo
            if (nombreMsi.isBlank()) {
                throw IOException("El manifiesto no incluye instalador MSI.")
            }
            val origenMsi = localizarArchivoEnDriveConReintento(dirAppDrive, nombreMsi)
                ?: throw IOException(
                    "Google Drive aún está subiendo o sincronizando $nombreMsi en Apuntes/app. Espera a que termine la sincronización de Drive y reintenta.",
                )
            val copiaMsi = File(dirTrabajo, nombreMsi)
            copiarConProgreso(origenMsi, copiaMsi, totalEsperadoBytes = paquete.bytes) { pct ->
                onProgreso("Descargando instalador (${pct}%)…")
            }
            if (copiaMsi.length() <= 0L) {
                copiaMsi.delete()
                throw IOException("Google Drive devolvió 0 bytes para $nombreMsi. Reintenta cuando Drive termine de sincronizar.")
            }

            if (paquete.sha256.isNotBlank()) {
                onProgreso("Verificando integridad SHA-256…")
                if (!ManifiestoActualizaciones.verificarSha256(copiaMsi, paquete.sha256)) {
                    copiaMsi.delete()
                    throw IOException("Google Drive aún está sincronizando el instalador (SHA-256 incompleto). Reintenta en unos segundos.")
                }
            }

            val script = File(dirTrabajo, "aplicar_actualizacion.ps1")
            escribirScriptMsi(
                script = script,
                pidActual = pidActual,
                archivoMsi = copiaMsi,
                rutaExeActual = exeActual,
                dirLimpieza = dirTrabajo,
            )

            onProgreso("Instalando v${paquete.versionName} y reiniciando…")
            lanzarScriptPowerShellOculto(script)
            onSolicitarCierre()
        }
    }

    private fun localizarArchivoEnDriveConReintento(dirAppDrive: File, nombreArchivo: String): File? {
        for (intento in 0 until 3) {
            val listado = try {
                dirAppDrive.listFiles()
            } catch (_: Throwable) {
                null
            }
            val hallado = listado?.firstOrNull { it.name.equals(nombreArchivo, ignoreCase = true) }
                ?: File(dirAppDrive, nombreArchivo)
            if (hallado.isFile) return hallado
            if (intento < 2) {
                try {
                    Thread.sleep(1_200L)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    break
                }
            }
        }
        return null
    }

    internal fun copiarConProgreso(
        origen: File,
        destino: File,
        totalEsperadoBytes: Long = 0L,
        onPorcentaje: (Int) -> Unit,
    ) {
        val total = maxOf(origen.length(), totalEsperadoBytes, 1L)
        val buf = ByteArray(64 * 1024)
        var copiados = 0L
        var ultimoPct = -1
        FileInputStream(origen).use { fis ->
            FileOutputStream(destino).use { fos ->
                while (true) {
                    val n = fis.read(buf)
                    if (n <= 0) break
                    fos.write(buf, 0, n)
                    copiados += n
                    val pct = ((copiados * 100L) / total).toInt().coerceIn(0, 100)
                    if (pct != ultimoPct && (pct - ultimoPct >= 5 || pct == 100)) {
                        ultimoPct = pct
                        onPorcentaje(pct)
                    }
                }
            }
        }
    }

    private fun descomprimirZipSeguro(archivoZip: File, destino: File) {
        val canonDestino = destino.canonicalFile
        destino.mkdirs()
        ZipInputStream(FileInputStream(archivoZip)).use { zis ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val entry = zis.nextEntry ?: break
                val salida = File(destino, entry.name).canonicalFile
                if (!salida.path.startsWith(canonDestino.path + File.separator) && salida != canonDestino) {
                    throw IOException("Entrada ZIP fuera del directorio destino: ${entry.name}")
                }
                if (entry.isDirectory) {
                    salida.mkdirs()
                } else {
                    salida.parentFile?.mkdirs()
                    FileOutputStream(salida).use { fos ->
                        while (true) {
                            val n = zis.read(buf)
                            if (n <= 0) break
                            fos.write(buf, 0, n)
                        }
                    }
                }
                zis.closeEntry()
            }
        }
    }

    private fun localizarRaizPortableExtraida(dirExtraido: File): File? {
        if (File(dirExtraido, "Apuntes.exe").isFile) return dirExtraido
        return dirExtraido.listFiles()
            ?.firstOrNull { it.isDirectory && File(it, "Apuntes.exe").isFile }
    }

    private fun escaparPs(texto: String): String = texto.replace("'", "''")

    internal fun escribirScriptMsi(
        script: File,
        pidActual: Long,
        archivoMsi: File,
        rutaExeActual: File?,
        dirLimpieza: File,
    ) {
        val msiPs = escaparPs(archivoMsi.absolutePath)
        val exePs = escaparPs(rutaExeActual?.absolutePath.orEmpty())
        val workPs = escaparPs(File(System.getProperty("user.dir") ?: ".").absolutePath)
        val limpPs = escaparPs(dirLimpieza.absolutePath)

        val contenido = """
            ${'$'}ErrorActionPreference = 'SilentlyContinue'
            ${'$'}pidAnterior = $pidActual
            for (${'$'}i = 0; ${'$'}i -lt 40; ${'$'}i++) {
                if (-not (Get-Process -Id ${'$'}pidAnterior -ErrorAction SilentlyContinue)) { break }
                Start-Sleep -Milliseconds 300
            }
            Start-Sleep -Milliseconds 400

            ${'$'}msi = '$msiPs'
            ${'$'}logMsi = Join-Path '$limpPs' 'msi_install.log'
            ${'$'}p = Start-Process -FilePath 'msiexec.exe' -ArgumentList @('/i', "`"${'$'}msi`"", '/passive', '/norestart', '/l*v', "`"${'$'}logMsi`"") -Wait -PassThru
            ${'$'}msiOk = (${'$'}p -and (${'$'}p.ExitCode -eq 0 -or ${'$'}p.ExitCode -eq 3010))

            # Priorizar el ejecutable recien instalado por el MSI (acceso directo o rutas MSI estandar)
            # en lugar de relanzar un ejecutable portable antiguo en otra carpeta (`F5.A6`).
            ${'$'}exe = ''
            if (${'$'}msiOk) {
                ${'$'}lnk = Get-ChildItem (Join-Path ${'$'}env:APPDATA 'Microsoft\Windows\Start Menu\Programs') -Recurse -Filter 'Apuntes.lnk' -ErrorAction SilentlyContinue |
                    Sort-Object LastWriteTime -Descending | Select-Object -First 1
                if (${'$'}lnk) {
                    ${'$'}sh = New-Object -ComObject WScript.Shell
                    ${'$'}candLnk = ${'$'}sh.CreateShortcut(${'$'}lnk.FullName).TargetPath
                    if (${'$'}candLnk -and (Test-Path ${'$'}candLnk)) { ${'$'}exe = ${'$'}candLnk }
                }
                if (-not ${'$'}exe) {
                    ${'$'}candidatos = @(
                        (Join-Path ${'$'}env:LOCALAPPDATA 'Apuntes\Apuntes.exe'),
                        (Join-Path ${'$'}env:LOCALAPPDATA 'Programs\Apuntes\Apuntes.exe'),
                        (Join-Path ${'$'}env:ProgramFiles 'Apuntes\Apuntes.exe')
                    ) | Where-Object { Test-Path ${'$'}_ } |
                        Sort-Object { (Get-Item ${'$'}_).LastWriteTime } -Descending
                    ${'$'}exe = ${'$'}candidatos | Select-Object -First 1
                }
            }
            if (-not (${'$'}exe -and (Test-Path ${'$'}exe))) {
                ${'$'}exe = '$exePs'
            }
            if (${'$'}exe -and (Test-Path ${'$'}exe)) {
                ${'$'}dirExe = Split-Path -Parent ${'$'}exe
                if (${'$'}dirExe -and (Test-Path ${'$'}dirExe)) {
                    Start-Process -FilePath ${'$'}exe -WorkingDirectory ${'$'}dirExe
                } else {
                    ${'$'}wd = '$workPs'
                    if (${'$'}wd -and (Test-Path ${'$'}wd)) {
                        Start-Process -FilePath ${'$'}exe -WorkingDirectory ${'$'}wd
                    } else {
                        Start-Process -FilePath ${'$'}exe
                    }
                }
            }
            Start-Sleep -Seconds 2
            Remove-Item -LiteralPath ${'$'}msi -Force -ErrorAction SilentlyContinue
            Remove-Item -LiteralPath '$limpPs\aplicar_actualizacion.ps1' -Force -ErrorAction SilentlyContinue
        """.trimIndent() + "\r\n"

        script.writeText(contenido, StandardCharsets.UTF_8)
    }

    private fun escribirScriptPortable(
        script: File,
        pidActual: Long,
        dirOrigenNuevo: File,
        dirDestinoExe: File,
        rutaExeRelanzar: File,
        dirLimpieza: File,
    ) {
        val origPs = escaparPs(dirOrigenNuevo.absolutePath)
        val destPs = escaparPs(dirDestinoExe.absolutePath)
        val exePs = escaparPs(rutaExeRelanzar.absolutePath)
        val workPs = escaparPs(File(System.getProperty("user.dir") ?: ".").absolutePath)
        val limpPs = escaparPs(dirLimpieza.absolutePath)

        val contenido = """
            ${'$'}ErrorActionPreference = 'SilentlyContinue'
            ${'$'}pidAnterior = $pidActual
            for (${'$'}i = 0; ${'$'}i -lt 40; ${'$'}i++) {
                if (-not (Get-Process -Id ${'$'}pidAnterior -ErrorAction SilentlyContinue)) { break }
                Start-Sleep -Milliseconds 300
            }
            Start-Sleep -Milliseconds 400

            ${'$'}origen = '$origPs'
            ${'$'}destino = '$destPs'
            foreach (${'$'}sub in @('app', 'runtime', 'Apuntes.exe', 'Apuntes.ico', 'LEEME_PORTABLE.txt')) {
                ${'$'}t = Join-Path ${'$'}destino ${'$'}sub
                if (Test-Path ${'$'}t) { Remove-Item -LiteralPath ${'$'}t -Recurse -Force -ErrorAction SilentlyContinue }
            }
            Copy-Item -Path (Join-Path ${'$'}origen '*') -Destination ${'$'}destino -Recurse -Force

            ${'$'}exe = '$exePs'
            if (Test-Path ${'$'}exe) {
                ${'$'}wd = '$workPs'
                if (${'$'}wd -and (Test-Path ${'$'}wd)) {
                    Start-Process -FilePath ${'$'}exe -WorkingDirectory ${'$'}wd
                } else {
                    Start-Process -FilePath ${'$'}exe
                }
            }
            Start-Sleep -Seconds 2
            Remove-Item -LiteralPath '$limpPs' -Recurse -Force -ErrorAction SilentlyContinue
        """.trimIndent() + "\r\n"

        script.writeText(contenido, StandardCharsets.UTF_8)
    }

    private fun lanzarScriptPowerShellOculto(script: File) {
        ProcessBuilder(
            "powershell.exe",
            "-NoProfile",
            "-ExecutionPolicy",
            "Bypass",
            "-WindowStyle",
            "Hidden",
            "-File",
            script.absolutePath,
        )
            .redirectErrorStream(true)
            .start()
    }
}
