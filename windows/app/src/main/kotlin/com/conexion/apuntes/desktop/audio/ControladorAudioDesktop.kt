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

/** Estado actual de reproducción de audio en Apuntes Windows (`F5.A10`). */
data class EstadoReproduccionAudioDesktop(
    val archivo: String? = null,
    val reproduciendo: Boolean = false,
    val posicionMs: Long = 0L,
    val duracionMs: Long = 0L,
)

/**
 * Reproductor nativo de clips `.m4a` / `.mp3` / `.wav` para Apuntes Windows (`F5.A10`):
 * - Usa `System.Windows.Media.MediaPlayer` (`PresentationCore` / Windows Media Foundation,
 *   presente en todo Windows 10/11 sin dependencias externas) en un worker PowerShell STA
 *   oculto iniciado bajo demanda (0 coste si el usuario no reproduce audio).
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
    ): Boolean {
        val archivo = UtilAudioXopp.resolverArchivoAudioEnCarpeta(carpetaXopp, nombreArchivo) ?: return false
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
            )
        }
        notificarEstado(estadoActual)
        return true
    }

    fun pausarOReanudar(): Boolean {
        val nuevoEstado: EstadoReproduccionAudioDesktop
        synchronized(lock) {
            if (cerrado || estadoActual.archivo == null) return false
            val cmd = if (estadoActual.reproduciendo) "PAUSE" else "RESUME"
            if (!enviarComandoLocked(cmd)) return false
            estadoActual = estadoActual.copy(reproduciendo = !estadoActual.reproduciendo)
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
                    val partes = linea.trim().split(' ')
                    if (partes.isEmpty()) continue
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
            Add-Type -AssemblyName PresentationCore
            Add-Type -AssemblyName WindowsBase
            ${'$'}queue = [System.Collections.Concurrent.ConcurrentQueue[string]]::new()
            ${'$'}eofFlag = [ref]${'$'}false
            ${'$'}readerTask = [System.Threading.Tasks.Task]::Run([Action]{
                try {
                    while (${'$'}null -ne (${'$'}line = [Console]::In.ReadLine())) {
                        ${'$'}queue.Enqueue(${'$'}line)
                    }
                } catch {}
                ${'$'}queue.Enqueue('QUIT')
            })

            ${'$'}player = [System.Windows.Media.MediaPlayer]::new()
            ${'$'}playing = ${'$'}false
            ${'$'}pendingSeekMs = -1L
            ${'$'}currentPath = ''
            ${'$'}lastEmitTick = [Environment]::TickCount

            ${'$'}player.Add_MediaOpened({
                if (${'$'}pendingSeekMs -ge 0) {
                    try { ${'$'}player.Position = [TimeSpan]::FromMilliseconds(${'$'}pendingSeekMs) } catch {}
                    ${'$'}pendingSeekMs = -1L
                }
                ${'$'}dur = if (${'$'}player.NaturalDuration.HasTimeSpan) { [long]${'$'}player.NaturalDuration.TimeSpan.TotalMilliseconds } else { 0L }
                ${'$'}pos = [long]${'$'}player.Position.TotalMilliseconds
                [Console]::Out.WriteLine("STATE $(if (${'$'}playing) { 1 } else { 0 }) ${'$'}pos ${'$'}dur")
                [Console]::Out.Flush()
            })

            ${'$'}player.Add_MediaEnded({
                ${'$'}playing = ${'$'}false
                ${'$'}dur = if (${'$'}player.NaturalDuration.HasTimeSpan) { [long]${'$'}player.NaturalDuration.TimeSpan.TotalMilliseconds } else { 0L }
                [Console]::Out.WriteLine("ENDED ${'$'}dur")
                [Console]::Out.Flush()
            })

            ${'$'}dispatcher = [System.Windows.Threading.Dispatcher]::CurrentDispatcher
            ${'$'}timer = [System.Windows.Threading.DispatcherTimer]::new()
            ${'$'}timer.Interval = [TimeSpan]::FromMilliseconds(40)
            ${'$'}timer.Add_Tick({
                ${'$'}cmd = ${'$'}null
                while (${'$'}queue.TryDequeue([ref]${'$'}cmd)) {
                    if ([string]::IsNullOrWhiteSpace(${'$'}cmd)) { continue }
                    ${'$'}parts = ${'$'}cmd.Trim().Split(' ', 3)
                    ${'$'}op = ${'$'}parts[0]
                    if (${'$'}op -eq 'QUIT') {
                        try { ${'$'}player.Stop(); ${'$'}player.Close() } catch {}
                        ${'$'}timer.Stop()
                        ${'$'}dispatcher.BeginInvokeShutdown([System.Windows.Threading.DispatcherPriority]::Background) | Out-Null
                        return
                    } elseif (${'$'}op -eq 'PLAY' -and ${'$'}parts.Length -ge 3) {
                        ${'$'}ts = 0L
                        [long]::TryParse(${'$'}parts[1], [ref]${'$'}ts) | Out-Null
                        ${'$'}path = [System.Text.Encoding]::UTF8.GetString([Convert]::FromBase64String(${'$'}parts[2]))
                        try {
                            if (${'$'}currentPath -ne ${'$'}path) {
                                ${'$'}player.Open([Uri]::new(${'$'}path))
                                ${'$'}currentPath = ${'$'}path
                                ${'$'}pendingSeekMs = ${'$'}ts
                            } else {
                                ${'$'}player.Position = [TimeSpan]::FromMilliseconds(${'$'}ts)
                                ${'$'}pendingSeekMs = -1L
                            }
                            ${'$'}player.Play()
                            ${'$'}playing = ${'$'}true
                            ${'$'}dur = if (${'$'}player.NaturalDuration.HasTimeSpan) { [long]${'$'}player.NaturalDuration.TimeSpan.TotalMilliseconds } else { 0L }
                            [Console]::Out.WriteLine("STATE 1 ${'$'}ts ${'$'}dur")
                            [Console]::Out.Flush()
                        } catch {
                            ${'$'}playing = ${'$'}false
                            [Console]::Out.WriteLine("STATE 0 0 0")
                            [Console]::Out.Flush()
                        }
                    } elseif (${'$'}op -eq 'PAUSE') {
                        try { ${'$'}player.Pause() } catch {}
                        ${'$'}playing = ${'$'}false
                        ${'$'}dur = if (${'$'}player.NaturalDuration.HasTimeSpan) { [long]${'$'}player.NaturalDuration.TimeSpan.TotalMilliseconds } else { 0L }
                        ${'$'}pos = [long]${'$'}player.Position.TotalMilliseconds
                        [Console]::Out.WriteLine("STATE 0 ${'$'}pos ${'$'}dur")
                        [Console]::Out.Flush()
                    } elseif (${'$'}op -eq 'RESUME') {
                        try { ${'$'}player.Play(); ${'$'}playing = ${'$'}true } catch {}
                        ${'$'}dur = if (${'$'}player.NaturalDuration.HasTimeSpan) { [long]${'$'}player.NaturalDuration.TimeSpan.TotalMilliseconds } else { 0L }
                        ${'$'}pos = [long]${'$'}player.Position.TotalMilliseconds
                        [Console]::Out.WriteLine("STATE 1 ${'$'}pos ${'$'}dur")
                        [Console]::Out.Flush()
                    } elseif (${'$'}op -eq 'STOP') {
                        try { ${'$'}player.Stop(); ${'$'}player.Close() } catch {}
                        ${'$'}playing = ${'$'}false
                        ${'$'}currentPath = ''
                        [Console]::Out.WriteLine("STATE 0 0 0")
                        [Console]::Out.Flush()
                    }
                }
                if (${'$'}playing) {
                    ${'$'}nowTick = [Environment]::TickCount
                    if ((${'$'}nowTick - ${'$'}lastEmitTick) -ge 250) {
                        ${'$'}lastEmitTick = ${'$'}nowTick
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
