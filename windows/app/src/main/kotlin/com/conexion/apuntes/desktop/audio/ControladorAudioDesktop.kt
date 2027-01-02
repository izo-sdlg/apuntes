package com.conexion.apuntes.desktop.audio

import com.conexion.apuntes.motor.UtilAudioXopp
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.Closeable
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.Locale

/** Estado actual de reproducción de audio en Apuntes Windows (`F5.A10` / `F5.A11`). */
data class EstadoReproduccionAudioDesktop(
    val archivo: String? = null,
    val reproduciendo: Boolean = false,
    val posicionMs: Long = 0L,
    val duracionMs: Long = 0L,
    val ultimoError: String? = null,
)

/**
 * Reproductor nativo de clips `.m4a` / `.mp3` / `.wav` para Apuntes Windows (`F5.A10` / `F5.A11`):
 * - Usa `System.Windows.Media.MediaPlayer` (`PresentationCore` / Windows Media Foundation,
 *   presente en todo Windows 10/11 sin dependencias externas) en un worker PowerShell STA
 *   oculto iniciado bajo demanda (0 coste si el usuario no reproduce audio).
 * - Lectura de comandos 100 % compatible con Windows PowerShell 5.1 mediante `StreamReader.ReadLineAsync()`
 *   dirigido desde `DispatcherTimer` en el propio hilo STA (sin `Task::Run` sobre ScriptBlocks) y
 *   estado en hashtable mutable (`$st`) inmune a problemas de ámbito en closures PowerShell.
 * - Transfiere rutas en UTF-8 Base64 para soportar tildes (`Cálculo II`), espacios y `·`.
 */
class ControladorAudioDesktop(
    private val onEstadoCambiado: (EstadoReproduccionAudioDesktop) -> Unit = {},
) : Closeable {

    private val lock = Any()
    private var proceso: Process? = null
    private var writer: BufferedWriter? = null
    private var hiloLectura: Thread? = null
    private var cerrado = false

    @Volatile
    private var estadoActual = EstadoReproduccionAudioDesktop()

    @Volatile
    private var rutaActual: String? = null

    fun estado(): EstadoReproduccionAudioDesktop = estadoActual

    fun reproducirDesde(
        carpetaXopp: File?,
        nombreArchivo: String,
        tsMs: Long = 0L,
        carpetaRespaldoArbol: File? = null,
    ): Boolean {
        val archivo = UtilAudioXopp.resolverArchivoAudioEnCarpeta(carpetaXopp, nombreArchivo)
            ?: UtilAudioXopp.buscarArchivoAudioEnArbol(carpetaRespaldoArbol, nombreArchivo)
            ?: return false
        return reproducirArchivo(archivo, tsMs)
    }

    fun reproducirArchivo(
        archivo: File,
        tsMs: Long = 0L,
    ): Boolean {
        if (!archivo.isFile || archivo.length() <= 0L) return false
        synchronized(lock) {
            if (cerrado) return false
            if (!esWindows()) return false
            if (!asegurarWorkerLocked()) return false

            val rutaCanon = try {
                archivo.canonicalPath
            } catch (_: Throwable) {
                archivo.absolutePath
            }
            val tsSeguro = tsMs.coerceAtLeast(0L)
            val b64Ruta = Base64.getEncoder().encodeToString(rutaCanon.toByteArray(StandardCharsets.UTF_8))
            if (!enviarComandoLocked("PLAY $tsSeguro $b64Ruta")) {
                return false
            }
            rutaActual = rutaCanon
            estadoActual = estadoActual.copy(
                archivo = archivo.name,
                reproduciendo = true,
                posicionMs = tsSeguro,
                ultimoError = null,
            )
        }
        notificarEstado(estadoActual)
        return true
    }

    fun pausarOReanudar(): Boolean {
        val nuevoEstado: EstadoReproduccionAudioDesktop
        synchronized(lock) {
            if (cerrado || estadoActual.archivo == null) return false
            val reanudando = !estadoActual.reproduciendo
            val cmd = if (reanudando) "RESUME" else "PAUSE"
            if (!enviarComandoLocked(cmd)) return false
            val rebobinar = reanudando &&
                estadoActual.duracionMs > 0L &&
                estadoActual.posicionMs >= estadoActual.duracionMs - 150L
            estadoActual = estadoActual.copy(
                reproduciendo = reanudando,
                posicionMs = if (rebobinar) 0L else estadoActual.posicionMs,
                ultimoError = null,
            )
            nuevoEstado = estadoActual
        }
        notificarEstado(nuevoEstado)
        return true
    }

    fun detener() {
        val habia: Boolean
        synchronized(lock) {
            habia = estadoActual.archivo != null || estadoActual.reproduciendo
            if (proceso?.isAlive == true) {
                enviarComandoLocked("STOP")
            }
            rutaActual = null
            estadoActual = EstadoReproduccionAudioDesktop()
        }
        if (habia) {
            notificarEstado(estadoActual)
        }
    }

    override fun close() {
        val p: Process?
        synchronized(lock) {
            cerrado = true
            try {
                writer?.write("QUIT\n")
                writer?.flush()
            } catch (_: Throwable) {
            }
            try {
                writer?.close()
            } catch (_: Throwable) {
            }
            writer = null
            p = proceso
            proceso = null
            rutaActual = null
            estadoActual = EstadoReproduccionAudioDesktop()
        }
        if (p != null) {
            try {
                p.destroy()
            } catch (_: Throwable) {
            }
        }
    }

    private fun asegurarWorkerLocked(): Boolean {
        if (proceso?.isAlive == true && writer != null) return true
        detenerProcesoInternoLocked()

        return try {
            val scriptB64 = Base64.getEncoder().encodeToString(
                SCRIPT_WORKER_PS.toByteArray(StandardCharsets.UTF_16LE),
            )
            val pb = ProcessBuilder(
                "powershell.exe",
                "-NoProfile",
                "-NonInteractive",
                "-WindowStyle",
                "Hidden",
                "-STA",
                "-InputFormat",
                "None",
                "-EncodedCommand",
                scriptB64,
            )
            pb.redirectErrorStream(true)
            val proc = pb.start()
            proceso = proc
            writer = BufferedWriter(OutputStreamWriter(proc.outputStream, StandardCharsets.UTF_8))

            val lector = Thread(
                { leerEventosWorker(proc) },
                "apuntes-audio-win-reader",
            ).apply { isDaemon = true }
            hiloLectura = lector
            lector.start()
            true
        } catch (_: Throwable) {
            detenerProcesoInternoLocked()
            false
        }
    }

    private fun enviarComandoLocked(linea: String): Boolean {
        val w = writer ?: return false
        return try {
            w.write(linea)
            w.write("\n")
            w.flush()
            true
        } catch (_: Throwable) {
            detenerProcesoInternoLocked()
            false
        }
    }

    private fun leerEventosWorker(proc: Process) {
        try {
            BufferedReader(InputStreamReader(proc.inputStream, StandardCharsets.UTF_8)).use { br ->
                while (true) {
                    val linea = br.readLine() ?: break
                    val limpia = linea.trim()
                    if (limpia.isEmpty()) continue
                    if (limpia.startsWith("ERROR ")) {
                        val msg = limpia.removePrefix("ERROR ").trim().ifEmpty { "Error de reproducción" }
                        val actualizado = synchronized(lock) {
                            estadoActual = estadoActual.copy(
                                reproduciendo = false,
                                ultimoError = msg,
                            )
                            estadoActual
                        }
                        notificarEstado(actualizado)
                        continue
                    }
                    val partes = limpia.split(' ')
                    when (partes[0]) {
                        "STATE" -> {
                            val rep = partes.getOrNull(1) == "1"
                            val pos = partes.getOrNull(2)?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                            val dur = partes.getOrNull(3)?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                            val actualizado = synchronized(lock) {
                                if (estadoActual.archivo == null) {
                                    null
                                } else {
                                    estadoActual = estadoActual.copy(
                                        reproduciendo = rep,
                                        posicionMs = pos,
                                        duracionMs = if (dur > 0L) dur else estadoActual.duracionMs,
                                        ultimoError = null,
                                    )
                                    estadoActual
                                }
                            }
                            if (actualizado != null) notificarEstado(actualizado)
                        }
                        "ENDED" -> {
                            val dur = partes.getOrNull(1)?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                            val actualizado = synchronized(lock) {
                                if (estadoActual.archivo == null) {
                                    null
                                } else {
                                    val durFinal = if (dur > 0L) dur else estadoActual.duracionMs
                                    estadoActual = estadoActual.copy(
                                        reproduciendo = false,
                                        posicionMs = durFinal,
                                        duracionMs = durFinal,
                                        ultimoError = null,
                                    )
                                    estadoActual
                                }
                            }
                            if (actualizado != null) notificarEstado(actualizado)
                        }
                    }
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun detenerProcesoInternoLocked() {
        try {
            writer?.close()
        } catch (_: Throwable) {
        }
        writer = null
        try {
            proceso?.destroyForcibly()
        } catch (_: Throwable) {
        }
        proceso = null
    }

    private fun notificarEstado(estado: EstadoReproduccionAudioDesktop) {
        try {
            onEstadoCambiado(estado)
        } catch (_: Throwable) {
        }
    }

    companion object {
        private fun esWindows(): Boolean =
            System.getProperty("os.name").orEmpty().lowercase(Locale.ROOT).contains("win")

        internal val SCRIPT_WORKER_PS = """
            ${'$'}ProgressPreference = 'SilentlyContinue'
            Add-Type -AssemblyName PresentationCore
            Add-Type -AssemblyName WindowsBase

            ${'$'}stdin = [Console]::OpenStandardInput()
            ${'$'}sr = [System.IO.StreamReader]::new(${'$'}stdin, [System.Text.Encoding]::UTF8)

            ${'$'}player = [System.Windows.Media.MediaPlayer]::new()
            ${'$'}player.Volume = 1.0
            ${'$'}st = @{
                playing = ${'$'}false
                ended = ${'$'}false
                pendingSeekMs = -1L
                currentPath = ''
                lastEmitTick = [Environment]::TickCount
                readTask = ${'$'}sr.ReadLineAsync()
            }

            ${'$'}player.Add_MediaOpened({
                if (${'$'}st.pendingSeekMs -ge 0) {
                    try { ${'$'}player.Position = [TimeSpan]::FromMilliseconds(${'$'}st.pendingSeekMs) } catch {}
                    ${'$'}st.pendingSeekMs = -1L
                }
                ${'$'}dur = if (${'$'}player.NaturalDuration.HasTimeSpan) { [long]${'$'}player.NaturalDuration.TimeSpan.TotalMilliseconds } else { 0L }
                ${'$'}pos = [long]${'$'}player.Position.TotalMilliseconds
                ${'$'}fl = if (${'$'}st.playing) { 1 } else { 0 }
                [Console]::Out.WriteLine("STATE ${'$'}fl ${'$'}pos ${'$'}dur")
                [Console]::Out.Flush()
            })

            ${'$'}player.Add_MediaEnded({
                ${'$'}st.playing = ${'$'}false
                ${'$'}st.ended = ${'$'}true
                ${'$'}dur = if (${'$'}player.NaturalDuration.HasTimeSpan) { [long]${'$'}player.NaturalDuration.TimeSpan.TotalMilliseconds } else { 0L }
                [Console]::Out.WriteLine("ENDED ${'$'}dur")
                [Console]::Out.Flush()
            })

            ${'$'}player.Add_MediaFailed({
                param(${'$'}s, ${'$'}e)
                ${'$'}st.playing = ${'$'}false
                ${'$'}st.ended = ${'$'}false
                ${'$'}msg = if (${'$'}e -and ${'$'}e.ErrorException) { ${'$'}e.ErrorException.Message } else { 'MediaFailed' }
                [Console]::Out.WriteLine("ERROR ${'$'}msg")
                [Console]::Out.Flush()
            })

            ${'$'}dispatcher = [System.Windows.Threading.Dispatcher]::CurrentDispatcher
            ${'$'}timer = [System.Windows.Threading.DispatcherTimer]::new()
            ${'$'}timer.Interval = [TimeSpan]::FromMilliseconds(35)
            ${'$'}timer.Add_Tick({
                while (${'$'}null -ne ${'$'}st.readTask -and ${'$'}st.readTask.IsCompleted) {
                    ${'$'}cmd = ${'$'}null
                    try { ${'$'}cmd = ${'$'}st.readTask.GetAwaiter().GetResult() } catch { ${'$'}cmd = ${'$'}null }
                    if (${'$'}null -eq ${'$'}cmd) {
                        ${'$'}st.readTask = ${'$'}null
                        try { ${'$'}player.Stop(); ${'$'}player.Close() } catch {}
                        ${'$'}timer.Stop()
                        ${'$'}dispatcher.BeginInvokeShutdown([System.Windows.Threading.DispatcherPriority]::Background) | Out-Null
                        return
                    }
                    ${'$'}st.readTask = ${'$'}sr.ReadLineAsync()
                    if ([string]::IsNullOrWhiteSpace(${'$'}cmd)) { continue }
                    ${'$'}parts = ${'$'}cmd.Trim().Split([char[]]@(' '), 3)
                    ${'$'}op = ${'$'}parts[0]
                    if (${'$'}op -eq 'QUIT') {
                        ${'$'}st.readTask = ${'$'}null
                        try { ${'$'}player.Stop(); ${'$'}player.Close() } catch {}
                        ${'$'}timer.Stop()
                        ${'$'}dispatcher.BeginInvokeShutdown([System.Windows.Threading.DispatcherPriority]::Background) | Out-Null
                        return
                    } elseif (${'$'}op -eq 'PLAY' -and ${'$'}parts.Length -ge 3) {
                        ${'$'}ts = 0L
                        [long]::TryParse(${'$'}parts[1], [ref]${'$'}ts) | Out-Null
                        ${'$'}path = [System.Text.Encoding]::UTF8.GetString([Convert]::FromBase64String(${'$'}parts[2]))
                        try {
                            if (${'$'}st.currentPath -ne ${'$'}path) {
                                ${'$'}player.Open([Uri]::new(${'$'}path))
                                ${'$'}st.currentPath = ${'$'}path
                                ${'$'}st.pendingSeekMs = ${'$'}ts
                            } else {
                                ${'$'}player.Position = [TimeSpan]::FromMilliseconds(${'$'}ts)
                                ${'$'}st.pendingSeekMs = -1L
                            }
                            ${'$'}player.Play()
                            ${'$'}st.playing = ${'$'}true
                            ${'$'}st.ended = ${'$'}false
                            ${'$'}st.lastEmitTick = [Environment]::TickCount
                            ${'$'}dur = if (${'$'}player.NaturalDuration.HasTimeSpan) { [long]${'$'}player.NaturalDuration.TimeSpan.TotalMilliseconds } else { 0L }
                            [Console]::Out.WriteLine("STATE 1 ${'$'}ts ${'$'}dur")
                            [Console]::Out.Flush()
                        } catch {
                            ${'$'}st.playing = ${'$'}false
                            ${'$'}errMsg = if (${'$'}_ -and ${'$'}_.Exception) { ${'$'}_.Exception.Message } else { 'Error al abrir audio' }
                            [Console]::Out.WriteLine("ERROR ${'$'}errMsg")
                            [Console]::Out.Flush()
                        }
                    } elseif (${'$'}op -eq 'PAUSE') {
                        try { ${'$'}player.Pause() } catch {}
                        ${'$'}st.playing = ${'$'}false
                        ${'$'}dur = if (${'$'}player.NaturalDuration.HasTimeSpan) { [long]${'$'}player.NaturalDuration.TimeSpan.TotalMilliseconds } else { 0L }
                        ${'$'}pos = [long]${'$'}player.Position.TotalMilliseconds
                        [Console]::Out.WriteLine("STATE 0 ${'$'}pos ${'$'}dur")
                        [Console]::Out.Flush()
                    } elseif (${'$'}op -eq 'RESUME') {
                        try {
                            ${'$'}durNow = if (${'$'}player.NaturalDuration.HasTimeSpan) { [long]${'$'}player.NaturalDuration.TimeSpan.TotalMilliseconds } else { 0L }
                            ${'$'}posNow = [long]${'$'}player.Position.TotalMilliseconds
                            if (${'$'}st.ended -or (${'$'}durNow -gt 0 -and ${'$'}posNow -ge (${'$'}durNow - 120))) {
                                ${'$'}player.Position = [TimeSpan]::Zero
                            }
                            ${'$'}player.Play()
                            ${'$'}st.playing = ${'$'}true
                            ${'$'}st.ended = ${'$'}false
                            ${'$'}st.lastEmitTick = [Environment]::TickCount
                        } catch {}
                        ${'$'}dur = if (${'$'}player.NaturalDuration.HasTimeSpan) { [long]${'$'}player.NaturalDuration.TimeSpan.TotalMilliseconds } else { 0L }
                        ${'$'}pos = [long]${'$'}player.Position.TotalMilliseconds
                        [Console]::Out.WriteLine("STATE 1 ${'$'}pos ${'$'}dur")
                        [Console]::Out.Flush()
                    } elseif (${'$'}op -eq 'STOP') {
                        try { ${'$'}player.Stop(); ${'$'}player.Close() } catch {}
                        ${'$'}st.playing = ${'$'}false
                        ${'$'}st.ended = ${'$'}false
                        ${'$'}st.currentPath = ''
                        [Console]::Out.WriteLine("STATE 0 0 0")
                        [Console]::Out.Flush()
                    }
                }
                if (${'$'}st.playing) {
                    ${'$'}nowTick = [Environment]::TickCount
                    if ((${'$'}nowTick - ${'$'}st.lastEmitTick) -ge 200) {
                        ${'$'}st.lastEmitTick = ${'$'}nowTick
                        ${'$'}dur = if (${'$'}player.NaturalDuration.HasTimeSpan) { [long]${'$'}player.NaturalDuration.TimeSpan.TotalMilliseconds } else { 0L }
                        ${'$'}pos = [long]${'$'}player.Position.TotalMilliseconds
                        [Console]::Out.WriteLine("STATE 1 ${'$'}pos ${'$'}dur")
                        [Console]::Out.Flush()
                    }
                }
            })
            ${'$'}timer.Start()
            [System.Windows.Threading.Dispatcher]::Run()
        """.trimIndent()
    }
}
