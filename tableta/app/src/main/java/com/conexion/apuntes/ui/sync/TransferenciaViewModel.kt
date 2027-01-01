package com.conexion.apuntes.ui.sync

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.conexion.apuntes.Drive
import com.conexion.apuntes.Envio
import com.conexion.apuntes.Portapapeles
import com.conexion.apuntes.ServicioPortapapeles
import com.conexion.apuntes.datos.RepositorioApuntes
import com.conexion.apuntes.datos.SincronizadorBidireccional
import com.conexion.apuntes.datos.ActualizadorAndroid
import com.conexion.apuntes.datos.PaqueteActualizacion
import com.conexion.apuntes.motor.AccionBotonLapiz
import com.conexion.apuntes.ui.tema.ModoTema
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Locale

enum class EstadoBadgeDestino { OK, COLA, INACTIVO, ALERTA }

data class EstadoPcUi(
    val id: String,
    val titulo: String,
    val direccion: String,
    val subtitulo: String,
    val etiquetaBadge: String,
    val tipoBadge: EstadoBadgeDestino,
    val probando: Boolean = false,
)

data class EstadoTransferenciaUi(
    val pc1: EstadoPcUi = EstadoPcUi(
        id = Envio.PC1,
        titulo = "PC principal",
        direccion = "",
        subtitulo = "Toca para configurar dirección y clave",
        etiquetaBadge = "Sin usar",
        tipoBadge = EstadoBadgeDestino.INACTIVO,
    ),
    val pc2: EstadoPcUi = EstadoPcUi(
        id = Envio.PC2,
        titulo = "PC secundaria",
        direccion = "",
        subtitulo = "Déjala en blanco si no la usas",
        etiquetaBadge = "Sin usar",
        tipoBadge = EstadoBadgeDestino.INACTIVO,
    ),
    val claveConfigurada: Boolean = false,
    val claveActual: String = "",
    val driveConfigurado: Boolean = false,
    val driveAutorizado: Boolean = false,
    val driveSubtitulo: String = "Sin configurar · Pega el JSON OAuth",
    val driveBadge: String = "Sin configurar",
    val driveTipoBadge: EstadoBadgeDestino = EstadoBadgeDestino.INACTIVO,
    val driveMensaje: String = "",
    val driveConectando: Boolean = false,
    val portapapelesActivo: Boolean = false,
    val ultimoPortapapeles: String = "",
    val fichasPendientes: Int = 0,
    val entregasPendientes: Int = 0,
    val sincronizando: Boolean = false,
    val mensajeEstado: String = "",
    val sugerenciaRed: String = "no disponible",
    val ultimoFallo: String = "",
    val puntaQuietaMs: Int = 460,
    val touchDrawing: Boolean = false,
    val accionBotonLapiz: AccionBotonLapiz = AccionBotonLapiz.ALTERNAR_BORRADOR,
    val modoTema: ModoTema = ModoTema.PAPEL_CALIDO,
    val versionInstalada: String = "",
    val actualizacionDisponible: PaqueteActualizacion? = null,
    val buscandoActualizacion: Boolean = false,
    val descargandoActualizacion: Boolean = false,
    val progresoActualizacion: Float = 0f,
    val textoProgresoActualizacion: String = "",
    val apkActualizacionListo: Boolean = false,
)

class TransferenciaViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        const val PREF_PUNTA_QUIETA_MS = "punta_quieta_ms"
        const val PREF_TOUCH_DRAWING = "touch_drawing_habilitado"
        const val PREF_ACCION_BOTON_LAPIZ = "accion_boton_lapiz"
        const val PREF_MODO_TEMA = "modo_tema_papel_calmo"
    }

    private val app: Context get() = getApplication<Application>().applicationContext

    private val _ui = MutableStateFlow(EstadoTransferenciaUi())
    val ui: StateFlow<EstadoTransferenciaUi> = _ui.asStateFlow()

    private val observadorCola = Runnable { refrescar() }

    init {
        Envio.registrarObservadorCola(observadorCola)
        refrescar()
        comprobarPcsSilencioso()
        buscarActualizacion(manual = false)
    }

    override fun onCleared() {
        Envio.quitarObservadorCola(observadorCola)
        super.onCleared()
    }

    fun refrescar() {
        val prefs = Envio.prefs(app)
        val dir1 = Envio.direccion(app, Envio.PC1)
        val dir2 = Envio.direccion(app, Envio.PC2)
        val clave = Envio.clave(app)
        val fichas = Envio.pendientes(app)
        val entregas = Envio.entregasPendientes(app)
        val papelActivo = Portapapeles.activo(app)
        val ultimoTexto = Portapapeles.ultimoVisto
        val fallo = prefs.getString(ServicioPortapapeles.FALLO, "") ?: ""
        val holdMs = prefs.getInt(PREF_PUNTA_QUIETA_MS, 460)
        val dibujoDedo = prefs.getBoolean(PREF_TOUCH_DRAWING, false)
        val accionBoton = AccionBotonLapiz.desdeCodigo(
            prefs.getString(PREF_ACCION_BOTON_LAPIZ, AccionBotonLapiz.ALTERNAR_BORRADOR.codigo),
        )
        val tema = ModoTema.desdeCodigo(prefs.getString(PREF_MODO_TEMA, ModoTema.PAPEL_CALIDO.codigo))

        val driveConf = Drive.configurado(app)
        val versionActual = ActualizadorAndroid.versionInstalada(app).versionName
        val driveAuth = Drive.autorizado(app)
        val driveLecturaClases = Drive.tieneAccesoLecturaClases(app)
        val diasDrive = Drive.diasConectado(app)
        val (driveSub, driveBadge, driveTipo) = when {
            !driveConf -> Triple(
                "Sin configurar · Pega el JSON OAuth de Google Cloud",
                "Sin configurar",
                EstadoBadgeDestino.INACTIVO,
            )
            !driveAuth -> Triple(
                "Cliente guardado · Falta conectar con Google",
                "Falta conectar",
                EstadoBadgeDestino.ALERTA,
            )
            !driveLecturaClases -> Triple(
                "Reconecta con Google para ver tus apuntes de PC (Apuntes/Clases)",
                "Reconectar",
                EstadoBadgeDestino.ALERTA,
            )
            diasDrive >= Drive.DIAS_EN_PRUEBA - 1 -> Triple(
                "Conectado hace $diasDrive días · Conviene reconectar",
                "Reconectar",
                EstadoBadgeDestino.ALERTA,
            )
            else -> Triple(
                "Apuntes/Clases + ${Drive.RAIZ} · Sin duplicados",
                "Activo",
                EstadoBadgeDestino.OK,
            )
        }

        _ui.update { actual ->
            val pc1Base = if (dir1.isEmpty()) {
                actual.pc1.copy(
                    direccion = "",
                    subtitulo = "Toca para poner la IP de tu PC principal",
                    etiquetaBadge = "Sin usar",
                    tipoBadge = EstadoBadgeDestino.INACTIVO,
                )
            } else if (actual.pc1.direccion != dir1 || actual.pc1.tipoBadge == EstadoBadgeDestino.INACTIVO) {
                actual.pc1.copy(
                    direccion = dir1,
                    subtitulo = if (fichas > 0) "Actualiza por doc_id · $fichas en cola"
                    else "Actualiza por doc_id · Toca para comprobar",
                    etiquetaBadge = if (fichas > 0) "En cola" else "Configurada",
                    tipoBadge = if (fichas > 0) EstadoBadgeDestino.COLA else EstadoBadgeDestino.OK,
                )
            } else {
                actual.pc1.copy(direccion = dir1)
            }

            val pc2Base = if (dir2.isEmpty()) {
                actual.pc2.copy(
                    direccion = "",
                    subtitulo = "Déjala en blanco si no la usas",
                    etiquetaBadge = "Sin usar",
                    tipoBadge = EstadoBadgeDestino.INACTIVO,
                )
            } else if (actual.pc2.direccion != dir2 || actual.pc2.tipoBadge == EstadoBadgeDestino.INACTIVO) {
                actual.pc2.copy(
                    direccion = dir2,
                    subtitulo = if (fichas > 0) "$fichas entrega(s) en cola automática"
                    else "Configurada · Toca para comprobar",
                    etiquetaBadge = if (fichas > 0) "En cola" else "Configurada",
                    tipoBadge = if (fichas > 0) EstadoBadgeDestino.COLA else EstadoBadgeDestino.OK,
                )
            } else {
                actual.pc2.copy(direccion = dir2)
            }

            actual.copy(
                pc1 = pc1Base,
                pc2 = pc2Base,
                claveConfigurada = clave.isNotEmpty(),
                claveActual = clave,
                driveConfigurado = driveConf,
                driveAutorizado = driveAuth,
                driveSubtitulo = driveSub,
                driveBadge = driveBadge,
                driveTipoBadge = driveTipo,
                portapapelesActivo = papelActivo,
                ultimoPortapapeles = ultimoTexto,
                fichasPendientes = fichas,
                entregasPendientes = entregas,
                sugerenciaRed = sugerenciaRed(),
                ultimoFallo = fallo,
                puntaQuietaMs = holdMs,
                touchDrawing = dibujoDedo,
                accionBotonLapiz = accionBoton,
                modoTema = tema,
                versionInstalada = versionActual,
            )
        }
    }

    fun comprobarPcsSilencioso() {
        val dir1 = Envio.direccion(app, Envio.PC1)
        val dir2 = Envio.direccion(app, Envio.PC2)
        if (dir1.isNotEmpty()) probarPc(Envio.PC1, dir1, guardar = false)
        if (dir2.isNotEmpty()) probarPc(Envio.PC2, dir2, guardar = false)
    }

    fun guardarYProbarPc(cual: String, direccion: String, clave: String?) {
        if (clave != null) {
            Envio.guardarClave(app, clave)
        }
        Envio.guardarDireccion(app, cual, direccion)
        val limpia = Envio.direccion(app, cual)
        refrescar()
        if (limpia.isEmpty()) {
            _ui.update { it.copy(mensajeEstado = "${Envio.nombreDestino(cual)} desactivada.") }
            return
        }
        probarPc(cual, limpia, guardar = false)
    }

    private fun probarPc(cual: String, direccion: String, guardar: Boolean) {
        if (guardar) Envio.guardarDireccion(app, cual, direccion)
        actualizarPc(cual) {
            it.copy(
                direccion = direccion,
                subtitulo = "Probando conexión…",
                probando = true,
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val total = Envio.comprobar(app, cual)
                Envio.materias(app)
                actualizarPc(cual) {
                    it.copy(
                        direccion = direccion,
                        subtitulo = "Actualiza por doc_id · $total apuntes indexados",
                        etiquetaBadge = "Conectada",
                        tipoBadge = EstadoBadgeDestino.OK,
                        probando = false,
                    )
                }
            } catch (e: IOException) {
                val pendientes = Envio.pendientes(app)
                val detalle = e.message ?: "sin respuesta"
                actualizarPc(cual) {
                    it.copy(
                        direccion = direccion,
                        subtitulo = if (pendientes > 0) {
                            "Sin conexión ($detalle) — $pendientes en cola automática"
                        } else {
                            "Sin respuesta ($detalle)"
                        },
                        etiquetaBadge = if (pendientes > 0) "En cola" else "Sin conexión",
                        tipoBadge = EstadoBadgeDestino.COLA,
                        probando = false,
                    )
                }
            }
        }
    }

    private fun actualizarPc(cual: String, transform: (EstadoPcUi) -> EstadoPcUi) {
        _ui.update {
            if (cual == Envio.PC1) it.copy(pc1 = transform(it.pc1))
            else it.copy(pc2 = transform(it.pc2))
        }
    }

    fun guardarClave(clave: String) {
        Envio.guardarClave(app, clave)
        _ui.update { it.copy(mensajeEstado = "Clave de las PC guardada.") }
        refrescar()
    }

    fun guardarClienteDrive(json: String) {
        try {
            Drive.guardarCliente(app, json)
            _ui.update { it.copy(driveMensaje = "Cliente OAuth guardado. Ahora pulsa Conectar con Google.") }
        } catch (e: IOException) {
            _ui.update { it.copy(driveMensaje = e.message ?: "JSON inválido.") }
        }
        refrescar()
    }

    fun conectarDrive(abrirNavegador: (String) -> Unit) {
        if (!Drive.configurado(app)) {
            _ui.update { it.copy(driveMensaje = "Primero pega y guarda el cliente OAuth.") }
            return
        }
        _ui.update { it.copy(driveConectando = true, driveMensaje = "Abriendo navegador para autorizar…") }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                Drive.Espera().use { espera ->
                    val url = espera.url(app)
                    withContext(Dispatchers.Main) {
                        abrirNavegador(url)
                    }
                    val codigo = espera.esperarCodigo()
                        ?: throw IOException("No llegó el código de autorización")
                    Drive.canjear(app, codigo, espera.redireccion())
                    Envio.agregarDriveAPendientesSiFalta(app)
                    val resumenEnvio = if (Envio.pendientes(app) > 0) {
                        Envio.enviarPendientes(app).resumen()
                    } else {
                        ""
                    }
                    val mensajeFinal = if (resumenEnvio.isNotBlank()) {
                        "Google Drive conectado · $resumenEnvio"
                    } else {
                        "Google Drive conectado correctamente (lectura de Apuntes/Clases activa)."
                    }
                    _ui.update {
                        it.copy(
                            driveConectando = false,
                            driveMensaje = mensajeFinal,
                            mensajeEstado = mensajeFinal,
                        )
                    }
                    refrescar()
                }
            } catch (e: Exception) {
                _ui.update {
                    it.copy(
                        driveConectando = false,
                        driveMensaje = "No se pudo conectar: ${e.message ?: e}",
                    )
                }
            }
        }
    }

    fun desconectarDrive() {
        Drive.olvidar(app)
        _ui.update { it.copy(driveMensaje = "Google Drive desconectado.", mensajeEstado = "Drive desconectado.") }
        refrescar()
    }

    fun sincronizarAhora() {
        if (_ui.value.sincronizando) return
        _ui.update { it.copy(sincronizando = true, mensajeEstado = "Sincronizando con Drive…") }
        viewModelScope.launch(Dispatchers.IO) {
            val res = Envio.enviarPendientes(app)
            val repo = RepositorioApuntes(app)
            val sync = SincronizadorBidireccional(app, repo)
            val partes = ArrayList<String>()
            val rEnvio = res.resumen()
            if (rEnvio.isNotBlank() && rEnvio != "Nada pendiente.") partes += rEnvio

            // 1. Canal principal rápido: Google Drive (materias + bajas + bidireccional sin bloquear por LAN)
            if (Drive.tieneAccesoLecturaClases(app)) {
                try {
                    repo.sincronizarMateriasConDrive()
                } catch (_: Throwable) {
                }
                val notasDrive = try {
                    repo.consultarNotasDrive()
                } catch (_: Throwable) {
                    null
                }
                if (notasDrive != null) {
                    val bajas = try {
                        repo.sincronizarBajasDesdeDrive(notasDrive)
                    } catch (_: Throwable) {
                        emptyList()
                    }
                    val resDrive = sync.sincronizarConDrive(notasDrive)
                    if (resDrive.descargados > 0 || resDrive.conflictosResguardados > 0) {
                        partes += "Drive: ${resDrive.resumen()}"
                    } else if (resDrive.reconciliados > 0 && partes.isEmpty()) {
                        partes += "Drive al día"
                    }
                    if (bajas.isNotEmpty()) {
                        partes += if (bajas.size == 1) "1 baja aplicada" else "${bajas.size} bajas aplicadas"
                    }
                }
            }

            // 2. Canal LAN opcional (:8787) sin doble sondeo ni espera si no hay PC configurada
            val hostsLan = listOf(Envio.direccion(app, Envio.PC1), Envio.direccion(app, Envio.PC2))
                .filter { it.isNotBlank() }
            for (hostLan in hostsLan) {
                val resLan = sync.sincronizarConPcLan(hostLan)
                if (resLan.descargados > 0 || resLan.conflictosResguardados > 0) {
                    partes += "PC: ${resLan.resumen()}"
                    break
                }
            }

            comprobarPcsSilencioso()
            _ui.update {
                it.copy(
                    sincronizando = false,
                    mensajeEstado = if (partes.isEmpty()) "Todo al día" else partes.joinToString(" · "),
                )
            }
            refrescar()
        }
    }

    fun alternarPortapapeles(pedirPermisoNotificaciones: () -> Unit) {
        if (Portapapeles.activo(app)) {
            Portapapeles.activar(app, false)
            ServicioPortapapeles.parar(app)
            _ui.update { it.copy(mensajeEstado = "Portapapeles compartido desactivado.") }
            refrescar()
            return
        }
        if (Portapapeles.hosts(app).isEmpty()) {
            _ui.update { it.copy(mensajeEstado = "Configura primero la dirección de una PC.") }
            return
        }
        if (Envio.clave(app).isEmpty()) {
            _ui.update { it.copy(mensajeEstado = "Falta la clave de las PC para activar el portapapeles.") }
            return
        }
        pedirPermisoNotificaciones()
        Portapapeles.activar(app, true)
        ServicioPortapapeles.arrancar(app)
        _ui.update { it.copy(mensajeEstado = "Portapapeles compartido escuchando a la PC.") }
        refrescar()
    }

    fun enviarLoCopiado(contextoActividad: Context) {
        val texto = Portapapeles.leerDelSistema(contextoActividad)
        if (texto.trim().isEmpty()) {
            _ui.update { it.copy(mensajeEstado = "No hay texto copiado en el portapapeles.") }
            return
        }
        Portapapeles.ultimoVisto = texto
        _ui.update { it.copy(ultimoPortapapeles = texto, mensajeEstado = "Enviando texto a la PC…") }
        viewModelScope.launch(Dispatchers.IO) {
            val aviso = try {
                Portapapeles.enviar(app, texto)
                "Enviado a PC: ${ServicioPortapapeles.resumen(texto)}"
            } catch (e: IOException) {
                "No llegó a la PC (${e.message})"
            }
            _ui.update { it.copy(mensajeEstado = aviso) }
        }
    }

    fun copiarUltimoFallo() {
        val fallo = _ui.value.ultimoFallo
        if (fallo.isNotEmpty()) {
            Portapapeles.escribirEnElSistema(app, fallo)
            _ui.update { it.copy(mensajeEstado = "Registro de fallo copiado al portapapeles.") }
        }
    }

    fun borrarUltimoFallo() {
        Envio.prefs(app).edit().remove(ServicioPortapapeles.FALLO).apply()
        refrescar()
    }

    fun guardarPuntaQuietaMs(ms: Int) {
        Envio.prefs(app).edit().putInt(PREF_PUNTA_QUIETA_MS, ms).apply()
        _ui.update { it.copy(puntaQuietaMs = ms) }
    }

    fun guardarTouchDrawing(habilitado: Boolean) {
        Envio.prefs(app).edit().putBoolean(PREF_TOUCH_DRAWING, habilitado).apply()
        _ui.update { it.copy(touchDrawing = habilitado) }
    }

    fun guardarAccionBotonLapiz(accion: AccionBotonLapiz) {
        Envio.prefs(app).edit().putString(PREF_ACCION_BOTON_LAPIZ, accion.codigo).apply()
        _ui.update { it.copy(accionBotonLapiz = accion) }
    }

    fun guardarModoTema(modo: ModoTema) {
        Envio.prefs(app).edit().putString(PREF_MODO_TEMA, modo.codigo).apply()
        _ui.update { it.copy(modoTema = modo) }
    }

    fun limpiarMensaje() {
        _ui.update { it.copy(mensajeEstado = "") }
    }

    fun buscarActualizacion(manual: Boolean) {
        if (_ui.value.descargandoActualizacion) return
        val versionActual = ActualizadorAndroid.versionInstalada(app).versionName
        _ui.update { it.copy(versionInstalada = versionActual, buscandoActualizacion = true) }
        viewModelScope.launch {
            val pkg = withContext(Dispatchers.IO) {
                ActualizadorAndroid.buscarActualizacion(app)
            }
            val listo = pkg != null && ActualizadorAndroid.apkVerificadoEnCache(app, pkg) != null
            _ui.update { st ->
                st.copy(
                    versionInstalada = versionActual,
                    actualizacionDisponible = pkg,
                    buscandoActualizacion = false,
                    apkActualizacionListo = listo,
                    mensajeEstado = when {
                        !manual -> st.mensajeEstado
                        pkg != null -> "Actualización v${pkg.versionName} disponible en Drive."
                        !Drive.tieneAccesoLecturaClases(app) -> "Conecta Google Drive para buscar actualizaciones."
                        else -> "Ya tienes la última versión (v$versionActual)."
                    },
                )
            }
        }
    }

    fun descargarEInstalarActualizacion(onLanzarIntent: (Intent) -> Unit) {
        val pkg = _ui.value.actualizacionDisponible ?: return
        if (_ui.value.descargandoActualizacion) return
        viewModelScope.launch {
            _ui.update {
                it.copy(
                    descargandoActualizacion = true,
                    progresoActualizacion = 0f,
                    textoProgresoActualizacion = "Descargando v${pkg.versionName}…",
                )
            }
            try {
                val apk = withContext(Dispatchers.IO) {
                    ActualizadorAndroid.descargarYVerificarApk(app, pkg) { pct, msg ->
                        _ui.update {
                            it.copy(
                                progresoActualizacion = pct,
                                textoProgresoActualizacion = msg,
                            )
                        }
                    }
                }
                val requierePermiso = ActualizadorAndroid.necesitaPermisoFuentesDesconocidas(app)
                _ui.update {
                    it.copy(
                        descargandoActualizacion = false,
                        progresoActualizacion = 1f,
                        apkActualizacionListo = true,
                        textoProgresoActualizacion = if (requierePermiso) {
                            "Activa «Permitir desde esta fuente» y toca «Instalar»"
                        } else {
                            ""
                        },
                        mensajeEstado = if (requierePermiso) {
                            "Activa «Permitir desde esta fuente» para Apuntes, vuelve atrás y toca «Instalar»."
                        } else {
                            it.mensajeEstado
                        },
                    )
                }
                val intent = if (requierePermiso) {
                    ActualizadorAndroid.crearIntentPermisoFuentesDesconocidas(app)
                } else {
                    ActualizadorAndroid.crearIntentInstalarApk(app, apk)
                }
                onLanzarIntent(intent)
            } catch (e: Exception) {
                val msg = e.message ?: "No se pudo descargar la actualización."
                _ui.update {
                    it.copy(
                        descargandoActualizacion = false,
                        textoProgresoActualizacion = "",
                        mensajeEstado = msg,
                    )
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun sugerenciaRed(): String {
        return try {
            val wifi = app.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val ip = wifi.connectionInfo.ipAddress
            if (ip != 0) {
                String.format(
                    Locale.US,
                    "%d.%d.%d.x:8787",
                    ip and 0xff,
                    (ip shr 8) and 0xff,
                    (ip shr 16) and 0xff,
                )
            } else {
                "no disponible"
            }
        } catch (_: Exception) {
            "no disponible"
        }
    }
}
