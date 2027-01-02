package com.conexion.apuntes;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.ProtocolException;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Subida y actualización directa en Google Drive (`PATCH` sin duplicados),
 * sin pasar por ninguna PC.
 *
 * El permiso pedido es `drive.file`: la app solo ve lo que ella misma crea.
 * Por eso escribe en su carpeta propia `"Apuntes-tableta"`, que las PCs vigilan
 * como segunda bandeja. Cada cuaderno guarda su `fileId` por `(doc_id, rol)` y
 * actualiza en sitio con `PATCH` + `appProperties` + micro-manifiesto `.conexion.json`.
 */
public final class Drive {

    static final String PREFS = "conexion";
    static final String CLAVE_ID = "drive_client_id";
    static final String CLAVE_SECRETO = "drive_client_secret";
    static final String CLAVE_REFRESCO = "drive_refresh";
    static final String CLAVE_ACCESO = "drive_access";
    static final String CLAVE_CADUCA = "drive_caduca";
    static final String CLAVE_CARPETA = "drive_carpeta_";
    static final String CLAVE_CONECTADO = "drive_conectado_en";
    static final String CLAVE_ALCANCE = "drive_scope";
    static final String CLAVE_ARCHIVO_DOC = "drive_file_";
    static final String CLAVE_META_DOC = "drive_meta_";

    /** Lo que dura un permiso emitido con el proyecto en modo Prueba. */
    public static final long DIAS_EN_PRUEBA = 7;

    static final String AUTORIZACION = "https://accounts.google.com/o/oauth2/v2/auth";
    static final String TOKEN = "https://oauth2.googleapis.com/token";
    static final String SUBIDA_DEFECTO = "https://www.googleapis.com/upload/drive/v3/files";
    static final String ARCHIVOS_DEFECTO = "https://www.googleapis.com/drive/v3/files";
    static volatile String SUBIDA = SUBIDA_DEFECTO;
    static volatile String ARCHIVOS = ARCHIVOS_DEFECTO;
    static final String ALCANCE = "https://www.googleapis.com/auth/drive";
    static final String CARPETA = "application/vnd.google-apps.folder";
    public static final String RAIZ = "Apuntes-tableta";
    public static final String CARPETA_APUNTES = "Apuntes";
    public static final String CARPETA_CLASES = "Clases";
    public static final String SUFIJO_MANIFIESTO = ".conexion.json";

    private Drive() {
    }

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // --- configuracion ----------------------------------------------------

    /** Guarda el cliente OAuth a partir del JSON que descarga el usuario. */
    public static void guardarCliente(Context c, String json) throws IOException {
        try {
            JSONObject raiz = new JSONObject(json.trim());
            JSONObject datos = raiz.optJSONObject("installed");
            if (datos == null) {
                datos = raiz.optJSONObject("web");
            }
            if (datos == null) {
                datos = raiz;
            }
            String id = datos.getString("client_id");
            String secreto = datos.getString("client_secret");
            prefs(c).edit()
                    .putString(CLAVE_ID, id)
                    .putString(CLAVE_SECRETO, secreto)
                    .apply();
        } catch (Exception e) {
            throw new IOException(
                    "Ese texto no parece el JSON del cliente OAuth. Pega el "
                            + "contenido completo del archivo que descargaste.");
        }
    }

    public static boolean configurado(Context c) {
        return !prefs(c).getString(CLAVE_ID, "").isEmpty();
    }

    public static boolean autorizado(Context c) {
        return !prefs(c).getString(CLAVE_REFRESCO, "").isEmpty();
    }

    /**
     * Indica si el token guardado fue autorizado con alcance `drive` completo para leer
     * `Apuntes/Clases/` creados desde la PC o la IdeaPad 5 (y no solo `drive.file`).
     */
    public static boolean tieneAccesoLecturaClases(Context c) {
        return autorizado(c) && ALCANCE.equals(prefs(c).getString(CLAVE_ALCANCE, ""));
    }

    public static void olvidar(Context c) {
        SharedPreferences.Editor e = prefs(c).edit();
        for (String clave : prefs(c).getAll().keySet()) {
            if (clave.startsWith("drive_")) {
                e.remove(clave);
            }
        }
        e.apply();
    }

    public static String fileIdGuardado(Context c, String docId, String rol) {
        if (docId == null || docId.isEmpty() || rol == null || rol.isEmpty()) {
            return "";
        }
        return prefs(c).getString(CLAVE_ARCHIVO_DOC + docId + "_" + rol, "");
    }

    public static void guardarFileId(Context c, String docId, String rol, String fileId) {
        if (docId == null || docId.isEmpty() || rol == null || rol.isEmpty()) {
            return;
        }
        prefs(c).edit().putString(CLAVE_ARCHIVO_DOC + docId + "_" + rol,
                fileId == null ? "" : fileId).apply();
    }

    private static String metaIdGuardado(Context c, String docId, String rol) {
        return prefs(c).getString(CLAVE_META_DOC + docId + "_" + rol, "");
    }

    private static void guardarMetaId(Context c, String docId, String rol, String fileId) {
        prefs(c).edit().putString(CLAVE_META_DOC + docId + "_" + rol,
                fileId == null ? "" : fileId).apply();
    }

    // --- autorizacion ------------------------------------------------------

    /**
     * Escucha en 127.0.0.1 a que el navegador del propio aparato devuelva el
     * código. Es el flujo de "aplicación instalada" de Google: no hace falta
     * registrar huellas de firma ni depender de librerías de Google Play.
     */
    public static final class Espera implements AutoCloseable {
        final ServerSocket servidor;
        final String estado;

        public Espera() throws IOException {
            servidor = new ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"));
            servidor.setSoTimeout(300_000);
            byte[] azar = new byte[16];
            new SecureRandom().nextBytes(azar);
            estado = android.util.Base64.encodeToString(
                    azar, android.util.Base64.URL_SAFE | android.util.Base64.NO_WRAP
                            | android.util.Base64.NO_PADDING);
        }

        public String redireccion() {
            return "http://127.0.0.1:" + servidor.getLocalPort();
        }

        public String url(Context c) {
            return AUTORIZACION
                    + "?client_id=" + codificar(prefs(c).getString(CLAVE_ID, ""))
                    + "&redirect_uri=" + codificar(redireccion())
                    + "&response_type=code"
                    + "&scope=" + codificar(ALCANCE)
                    + "&access_type=offline&prompt=consent"
                    + "&state=" + codificar(estado);
        }

        /** Bloquea hasta que llega el código. Devuelve null si algo no cuadra. */
        public String esperarCodigo() throws IOException {
            try (Socket cliente = servidor.accept()) {
                BufferedReader entrada = new BufferedReader(
                        new InputStreamReader(cliente.getInputStream(), StandardCharsets.UTF_8));
                String peticion = entrada.readLine();
                String codigo = null;
                if (peticion != null && peticion.startsWith("GET ")) {
                    String ruta = peticion.split(" ")[1];
                    Uri uri = Uri.parse("http://127.0.0.1" + ruta);
                    if (estado.equals(uri.getQueryParameter("state"))) {
                        codigo = uri.getQueryParameter("code");
                    }
                }
                String cuerpo = codigo != null
                        ? "<h2>Listo</h2><p>Vuelve a la app Apuntes.</p>"
                        : "<h2>No se pudo autorizar</h2><p>Int&eacute;ntalo otra vez.</p>";
                OutputStream salida = cliente.getOutputStream();
                salida.write(("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\n"
                        + "Content-Length: " + cuerpo.getBytes(StandardCharsets.UTF_8).length
                        + "\r\nConnection: close\r\n\r\n" + cuerpo)
                        .getBytes(StandardCharsets.UTF_8));
                salida.flush();
                return codigo;
            }
        }

        @Override
        public void close() {
            try {
                servidor.close();
            } catch (IOException ignorada) {
                // cerrar es lo ultimo que hacemos; da igual si ya estaba cerrado
            }
        }
    }

    public static void canjear(Context c, String codigo, String redireccion) throws IOException {
        JSONObject r = formulario(TOKEN,
                "code=" + codificar(codigo)
                        + "&client_id=" + codificar(prefs(c).getString(CLAVE_ID, ""))
                        + "&client_secret=" + codificar(prefs(c).getString(CLAVE_SECRETO, ""))
                        + "&redirect_uri=" + codificar(redireccion)
                        + "&grant_type=authorization_code");
        String refresco = r.optString("refresh_token", "");
        if (refresco.isEmpty()) {
            throw new IOException("Google no devolvió un permiso duradero. "
                    + "Revoca la app en myaccount.google.com/permissions y repite.");
        }
        String alcanceConcedido = r.optString("scope", "");
        String alcanceGuardar = (alcanceConcedido.isEmpty() || alcanceConcedido.contains(ALCANCE))
                ? ALCANCE
                : alcanceConcedido;
        prefs(c).edit()
                .putString(CLAVE_REFRESCO, refresco)
                .putString(CLAVE_ACCESO, r.optString("access_token", ""))
                .putLong(CLAVE_CADUCA, System.currentTimeMillis()
                        + r.optLong("expires_in", 3600) * 1000L)
                .putLong(CLAVE_CONECTADO, System.currentTimeMillis())
                .putString(CLAVE_ALCANCE, alcanceGuardar)
                .apply();
    }

    /** Días transcurridos desde que se dio el permiso; -1 si no hay ninguno. */
    public static long diasConectado(Context c) {
        long desde = prefs(c).getLong(CLAVE_CONECTADO, 0);
        if (desde == 0 || !autorizado(c)) {
            return -1;
        }
        return (System.currentTimeMillis() - desde) / 86_400_000L;
    }

    static String token(Context c) throws IOException {
        SharedPreferences p = prefs(c);
        if (p.getLong(CLAVE_CADUCA, 0) > System.currentTimeMillis() + 60_000) {
            return p.getString(CLAVE_ACCESO, "");
        }
        String refresco = p.getString(CLAVE_REFRESCO, "");
        if (refresco.isEmpty()) {
            throw new IOException("Drive no está conectado");
        }
        JSONObject r;
        try {
            r = formulario(TOKEN,
                    "refresh_token=" + codificar(refresco)
                            + "&client_id=" + codificar(p.getString(CLAVE_ID, ""))
                            + "&client_secret=" + codificar(p.getString(CLAVE_SECRETO, ""))
                            + "&grant_type=refresh_token");
        } catch (IOException e) {
            String fallo = e.getMessage() == null ? "" : e.getMessage();
            if (fallo.contains("invalid_grant")) {
                p.edit().remove(CLAVE_REFRESCO).remove(CLAVE_ACCESO)
                        .remove(CLAVE_CADUCA).apply();
                throw new IOException("el permiso de Drive caducó; vuelve a "
                        + "pulsar «Conectar con Google»");
            }
            throw e;
        }
        String acceso = r.optString("access_token", "");
        p.edit().putString(CLAVE_ACCESO, acceso)
                .putLong(CLAVE_CADUCA, System.currentTimeMillis()
                        + r.optLong("expires_in", 3600) * 1000L)
                .apply();
        return acceso;
    }

    // --- carpetas ----------------------------------------------------------

    /** Id de la carpeta de una materia, creándola (y a su padre) si falta. */
    static String carpeta(Context c, String materiaCorta) throws IOException {
        String raiz = carpetaPorNombre(c, RAIZ, null);
        if (materiaCorta == null || materiaCorta.isEmpty()) {
            return raiz;
        }
        return carpetaPorNombre(c, materiaCorta, raiz);
    }

    private static String carpetaPorNombre(Context c, String nombre, String padre)
            throws IOException {
        String memoria = CLAVE_CARPETA + (padre == null ? "" : padre + "_") + nombre;
        String guardada = prefs(c).getString(memoria, "");
        if (!guardada.isEmpty()) {
            return guardada;
        }

        // Con drive.file esta busqueda solo alcanza a lo que creo esta app.
        String consulta = "name='" + nombre.replace("'", "\\'") + "'"
                + " and mimeType='" + CARPETA + "' and trashed=false"
                + (padre != null ? " and '" + padre + "' in parents" : "");
        JSONObject listado = json(peticion(c, "GET",
                ARCHIVOS + "?q=" + codificar(consulta) + "&fields="
                        + codificar("files(id)") + "&pageSize=1",
                null, null));
        JSONArray encontradas = listado.optJSONArray("files");

        String id;
        if (encontradas != null && encontradas.length() > 0) {
            id = encontradas.optJSONObject(0).optString("id");
        } else {
            JSONObject cuerpo = new JSONObject();
            try {
                cuerpo.put("name", nombre);
                cuerpo.put("mimeType", CARPETA);
                if (padre != null) {
                    cuerpo.put("parents", new JSONArray().put(padre));
                }
            } catch (Exception e) {
                throw new IOException("No pude preparar la carpeta");
            }
            byte[] respuesta = peticion(c, "POST", ARCHIVOS + "?fields=id",
                    cuerpo.toString().getBytes(StandardCharsets.UTF_8),
                    "application/json; charset=UTF-8");
            id = json(respuesta).optString("id");
        }
        prefs(c).edit().putString(memoria, id).apply();
        return id;
    }

    // --- subida clasica y actualizacion PATCH sin duplicados ---------------

    /** Subida clásica (compartir archivo suelto sin `doc_id`). */
    static void subir(Context c, File archivo, String nombre, String materiaCorta)
            throws IOException {
        String padre = carpeta(c, materiaCorta);
        byte[] datos = leerArchivoBytes(archivo);
        subirMultipartCrear(c, datos, nombre, padre, null, null, "application/octet-stream");
    }

    /**
     * Sube o actualiza un artefacto de cuaderno (`xopp`, `pdf`, `bgpdf`) en Google Drive
     * **sin crear duplicados**:
     * - Si existe [driveFileIdExistente] (o una coincidencia por `appProperties`) y sigue activo,
     *   actualiza contenido, nombre y carpeta de materia en sitio vía `PATCH`.
     * - Si no existe o devolvió `404` / está en papelera, crea un archivo nuevo vía `POST`
     *   con `appProperties: { doc_id, rol }`.
     * - Además sincroniza en sitio el micro-manifiesto `<nombre>.conexion.json` para que
     *   Windows (`ingesta.py`) identifique el `doc_id` al leer desde `Apuntes-tableta/`.
     *
     * @return el `fileId` vigente en Google Drive (el mismo si fue `PATCH` o el nuevo si fue `POST`).
     */
    public static String subirOActualizar(
            Context c,
            File archivo,
            String nombre,
            String materiaCorta,
            String docId,
            String rol,
            String driveFileIdExistente
    ) throws IOException {
        return subirOActualizar(
                c, archivo, nombre, materiaCorta, docId, rol,
                quitarExtensionesCuaderno(nombre), "", driveFileIdExistente);
    }

    public static String subirOActualizar(
            Context c,
            File archivo,
            String nombre,
            String materiaCorta,
            String docId,
            String rol,
            String titulo,
            String modificadoIso,
            String driveFileIdExistente
    ) throws IOException {
        String raizBuzonId = carpetaPorNombre(c, RAIZ, null);
        String carpetaDestino = (materiaCorta == null || materiaCorta.isEmpty())
                ? raizBuzonId
                : carpetaPorNombre(c, materiaCorta, raizBuzonId);
        byte[] bytesArchivo = leerArchivoBytes(archivo);
        String bearer = token(c);

        // Micro-manifiesto ligero <nombre>.conexion.json subido ANTES del archivo principal para que
        // ArchivadorBandejas siempre encuentre el doc_id al detectar el .xopp en Apuntes-tableta/ (`F5.A5`).
        if (docId != null && !docId.isEmpty() && rol != null && !rol.isEmpty()) {
            String rolMeta = "meta_" + rol;
            byte[] jsonManifiesto = construirManifiestoJson(
                    docId, rol, titulo, materiaCorta, modificadoIso, nombre);
            String metaIdPrevio = metaIdGuardado(c, docId, rol);
            if (metaIdPrevio.isEmpty()) {
                metaIdPrevio = buscarPorAppProperties(c, docId, rolMeta);
            }
            String metaIdValido = filtrarSiSigueEnBuzonConToken(
                    c, bearer, metaIdPrevio, raizBuzonId, carpetaDestino);
            String metaIdFinal = subirOActualizarBytesConToken(
                    bearer,
                    jsonManifiesto,
                    nombre + SUFIJO_MANIFIESTO,
                    carpetaDestino,
                    docId,
                    rolMeta,
                    metaIdValido,
                    "application/json; charset=UTF-8");
            guardarMetaId(c, docId, rol, metaIdFinal);
        }

        String idCandidato = (driveFileIdExistente != null && !driveFileIdExistente.isEmpty())
                ? driveFileIdExistente
                : fileIdGuardado(c, docId, rol);
        if (idCandidato.isEmpty() && docId != null && !docId.isEmpty() && rol != null && !rol.isEmpty()) {
            idCandidato = buscarPorAppProperties(c, docId, rol);
        }
        // F5.A5: Solo hacer PATCH si el fileId sigue dentro de Apuntes-tableta/ (aún no archivado).
        // Si Windows ya lo movió a Apuntes/Clases/, crear entrega nueva en el buzón sin sacarlo de Clases/.
        String idParaPatch = filtrarSiSigueEnBuzonConToken(
                c, bearer, idCandidato, raizBuzonId, carpetaDestino);

        String idFinal = subirOActualizarBytesConToken(
                bearer,
                bytesArchivo,
                nombre,
                carpetaDestino,
                docId,
                rol,
                idParaPatch,
                mimeParaRol(rol, nombre));
        guardarFileId(c, docId, rol, idFinal);

        return idFinal;
    }

    /**
     * Comprueba si `(docId, rol)` sigue presente dentro del buzón `Apuntes-tableta/` esperando a
     * ser archivado por Windows hacia `Apuntes/Clases/` (`F5.A11`).
     *
     * @return `Boolean.TRUE` si sigue en el buzón, `Boolean.FALSE` si ya no está en el buzón,
     *         o `null` si no pudo verificarse por red/autenticación.
     */
    public static Boolean existeEnBuzon(Context c, String docId, String rol) {
        if (c == null || !autorizado(c) || docId == null || docId.isEmpty()
                || rol == null || rol.isEmpty()) {
            return null;
        }
        try {
            String raizBuzonId = carpetaPorNombre(c, RAIZ, null);
            String bearer = token(c);
            String candidato = fileIdGuardado(c, docId, rol);
            if (candidato.isEmpty()) {
                candidato = buscarPorAppProperties(c, docId, rol);
            }
            if (candidato.isEmpty()) {
                return Boolean.FALSE;
            }
            return !filtrarSiSigueEnBuzonConToken(c, bearer, candidato, raizBuzonId, "").isEmpty();
        } catch (Exception ignorada) {
            return null;
        }
    }

    /**
     * Comprueba si [fileId] sigue vivo dentro del buzón `Apuntes-tableta/` (ya sea en su raíz,
     * en [carpetaDestinoId] o en otra subcarpeta de materia conocida del buzón). Si ya fue archivado
     * por Windows hacia `Apuntes/Clases/`, devuelve `""` para no sacarlo de `Clases/` con `removeParents`.
     */
    static String filtrarSiSigueEnBuzonConToken(
            Context c,
            String bearerToken,
            String fileId,
            String raizBuzonId,
            String carpetaDestinoId
    ) throws IOException {
        if (fileId == null || fileId.isEmpty()) {
            return "";
        }
        EstadoArchivoDrive estado = consultarEstadoArchivoConToken(bearerToken, fileId);
        if (estado == null || estado.enPapelera || estado.padres.isEmpty()) {
            return "";
        }
        if (carpetaDestinoId != null && !carpetaDestinoId.isEmpty()
                && estado.padres.contains(carpetaDestinoId)) {
            return fileId;
        }
        if (raizBuzonId != null && !raizBuzonId.isEmpty()) {
            if (estado.padres.contains(raizBuzonId)) {
                return fileId;
            }
            if (c != null) {
                String prefijoSub = CLAVE_CARPETA + raizBuzonId + "_";
                Map<String, ?> todas = prefs(c).getAll();
                for (Map.Entry<String, ?> entry : todas.entrySet()) {
                    if (entry.getKey().startsWith(prefijoSub) && entry.getValue() instanceof String) {
                        if (estado.padres.contains(entry.getValue())) {
                            return fileId;
                        }
                    }
                }
            }
        }
        return "";
    }

    /**
     * Núcleo puro de `PATCH` vs `POST` reutilizable (incluyendo pruebas unitarias con HTTP mock).
     */
    static String subirOActualizarBytes(
            Context c,
            byte[] contenido,
            String nombre,
            String carpetaDestino,
            String docId,
            String rol,
            String fileIdExistente,
            String mimeContenido
    ) throws IOException {
        return subirOActualizarBytesConToken(
                token(c),
                contenido,
                nombre,
                carpetaDestino,
                docId,
                rol,
                fileIdExistente,
                mimeContenido);
    }

    static String subirOActualizarBytesConToken(
            String bearerToken,
            byte[] contenido,
            String nombre,
            String carpetaDestino,
            String docId,
            String rol,
            String fileIdExistente,
            String mimeContenido
    ) throws IOException {
        if (fileIdExistente != null && !fileIdExistente.isEmpty()) {
            EstadoArchivoDrive estado = consultarEstadoArchivoConToken(bearerToken, fileIdExistente);
            if (estado != null && !estado.enPapelera) {
                try {
                    return subirMultipartPatchConToken(
                            bearerToken,
                            fileIdExistente,
                            contenido,
                            nombre,
                            carpetaDestino,
                            estado.padres,
                            docId,
                            rol,
                            mimeContenido);
                } catch (HttpStatusException e) {
                    if (e.codigo != 404) {
                        throw e;
                    }
                    // 404 entre consulta y PATCH: crear archivo nuevo debajo.
                }
            }
        }
        return subirMultipartCrearConToken(
                bearerToken, contenido, nombre, carpetaDestino, docId, rol, mimeContenido);
    }

    private static final class EstadoArchivoDrive {
        final boolean enPapelera;
        final List<String> padres;

        EstadoArchivoDrive(boolean enPapelera, List<String> padres) {
            this.enPapelera = enPapelera;
            this.padres = padres;
        }
    }

    private static EstadoArchivoDrive consultarEstadoArchivoConToken(
            String bearerToken, String fileId) throws IOException {
        try {
            byte[] resp = peticionConToken(bearerToken, "GET",
                    ARCHIVOS + "/" + codificar(fileId) + "?fields=" + codificar("id,trashed,parents"),
                    null, null);
            JSONObject obj = json(resp);
            boolean trashed = obj.optBoolean("trashed", false);
            List<String> padres = new ArrayList<>();
            JSONArray arr = obj.optJSONArray("parents");
            for (int i = 0; arr != null && i < arr.length(); i++) {
                String p = arr.optString(i);
                if (!p.isEmpty()) {
                    padres.add(p);
                }
            }
            return new EstadoArchivoDrive(trashed, padres);
        } catch (HttpStatusException e) {
            if (e.codigo == 404) {
                return null;
            }
            throw e;
        }
    }

    private static String buscarPorAppProperties(Context c, String docId, String rol) {
        try {
            String q = "appProperties has { key='doc_id' and value='" + escaparConsulta(docId) + "' }"
                    + " and appProperties has { key='rol' and value='" + escaparConsulta(rol) + "' }"
                    + " and trashed=false";
            JSONObject listado = json(peticion(c, "GET",
                    ARCHIVOS + "?q=" + codificar(q) + "&fields="
                            + codificar("files(id)") + "&pageSize=1",
                    null, null));
            JSONArray files = listado.optJSONArray("files");
            if (files != null && files.length() > 0) {
                return files.optJSONObject(0).optString("id", "");
            }
        } catch (Exception ignorada) {
            // Si la búsqueda opcional falla, procedemos a crear normalmente.
        }
        return "";
    }

    private static String subirMultipartCrear(
            Context c,
            byte[] contenido,
            String nombre,
            String padre,
            String docId,
            String rol,
            String mimeContenido
    ) throws IOException {
        return subirMultipartCrearConToken(
                token(c), contenido, nombre, padre, docId, rol, mimeContenido);
    }

    private static String subirMultipartCrearConToken(
            String bearerToken,
            byte[] contenido,
            String nombre,
            String padre,
            String docId,
            String rol,
            String mimeContenido
    ) throws IOException {
        JSONObject metadatos = new JSONObject();
        try {
            metadatos.put("name", nombre);
            if (padre != null && !padre.isEmpty()) {
                metadatos.put("parents", new JSONArray().put(padre));
            }
            agregarAppProperties(metadatos, docId, rol);
        } catch (Exception e) {
            throw new IOException("No pude preparar los metadatos de subida");
        }
        String frontera = "conexion" + System.nanoTime();
        byte[] cuerpo = construirCuerpoMultipart(frontera, metadatos, contenido, mimeContenido);
        byte[] resp = peticionConToken(bearerToken, "POST", SUBIDA + "?uploadType=multipart&fields=id",
                cuerpo, "multipart/related; boundary=" + frontera);
        return json(resp).optString("id", "");
    }

    private static String subirMultipartPatchConToken(
            String bearerToken,
            String fileId,
            byte[] contenido,
            String nombre,
            String carpetaDestino,
            List<String> padresActuales,
            String docId,
            String rol,
            String mimeContenido
    ) throws IOException {
        JSONObject metadatos = new JSONObject();
        try {
            metadatos.put("name", nombre);
            agregarAppProperties(metadatos, docId, rol);
        } catch (Exception e) {
            throw new IOException("No pude preparar los metadatos de actualización");
        }

        StringBuilder url = new StringBuilder(SUBIDA)
                .append('/').append(codificar(fileId))
                .append("?uploadType=multipart&fields=id");

        if (carpetaDestino != null && !carpetaDestino.isEmpty()) {
            boolean yaEstaEnDestino = padresActuales.contains(carpetaDestino);
            if (!yaEstaEnDestino) {
                url.append("&addParents=").append(codificar(carpetaDestino));
            }
            List<String> quitar = new ArrayList<>();
            for (String p : padresActuales) {
                if (!p.equals(carpetaDestino)) {
                    quitar.add(p);
                }
            }
            if (!quitar.isEmpty()) {
                url.append("&removeParents=").append(codificar(unirComas(quitar)));
            }
        }

        String frontera = "conexion" + System.nanoTime();
        byte[] cuerpo = construirCuerpoMultipart(frontera, metadatos, contenido, mimeContenido);
        byte[] resp = peticionConToken(bearerToken, "PATCH", url.toString(),
                cuerpo, "multipart/related; boundary=" + frontera);
        String idDevuelto = json(resp).optString("id", "");
        return idDevuelto.isEmpty() ? fileId : idDevuelto;
    }

    private static void agregarAppProperties(JSONObject metadatos, String docId, String rol)
            throws org.json.JSONException {
        if ((docId != null && !docId.isEmpty()) || (rol != null && !rol.isEmpty())) {
            JSONObject props = new JSONObject();
            if (docId != null && !docId.isEmpty()) props.put("doc_id", docId);
            if (rol != null && !rol.isEmpty()) props.put("rol", rol);
            metadatos.put("appProperties", props);
        }
    }

    private static byte[] construirCuerpoMultipart(
            String frontera,
            JSONObject metadatos,
            byte[] contenido,
            String mimeContenido
    ) throws IOException {
        ByteArrayOutputStream cuerpo = new ByteArrayOutputStream(contenido.length + 512);
        cuerpo.write(("--" + frontera + "\r\n"
                + "Content-Type: application/json; charset=UTF-8\r\n\r\n"
                + metadatos + "\r\n"
                + "--" + frontera + "\r\n"
                + "Content-Type: " + mimeContenido + "\r\n\r\n")
                .getBytes(StandardCharsets.UTF_8));
        cuerpo.write(contenido);
        cuerpo.write(("\r\n--" + frontera + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return cuerpo.toByteArray();
    }

    /** Construye el micro-manifiesto `.conexion.json` consumido y limpiado por `ingesta.py`. */
    public static byte[] construirManifiestoJson(
            String docId,
            String rol,
            String titulo,
            String materiaCorta,
            String modificadoIso,
            String nombreArchivo
    ) throws IOException {
        try {
            JSONObject obj = new JSONObject();
            obj.put("doc_id", docId == null ? "" : docId);
            obj.put("rol", rol == null ? "" : rol);
            obj.put("titulo", titulo == null ? "" : titulo);
            obj.put("materia", materiaCorta == null ? "" : materiaCorta);
            obj.put("modificado", modificadoIso == null ? "" : modificadoIso);
            obj.put("archivo", nombreArchivo == null ? "" : nombreArchivo);
            return obj.toString().getBytes(StandardCharsets.UTF_8);
        } catch (org.json.JSONException e) {
            throw new IOException("No pude construir el manifiesto de sincronización", e);
        }
    }

    private static String mimeParaRol(String rol, String nombre) {
        if (Envio.ROL_PDF.equals(rol) || Envio.ROL_BGPDF.equals(rol)
                || (nombre != null && nombre.toLowerCase(Locale.ROOT).endsWith(".pdf"))) {
            return "application/pdf";
        }
        if (Envio.ROL_XOPP.equals(rol)
                || (nombre != null && nombre.toLowerCase(Locale.ROOT).endsWith(".xopp"))) {
            return "application/x-xopp";
        }
        if ((rol != null && (Envio.ROL_AUDIO.equals(rol) || rol.startsWith(Envio.ROL_AUDIO + ":")))
                || esAudioPorNombre(nombre)) {
            String low = nombre == null ? "" : nombre.toLowerCase(Locale.ROOT);
            if (low.endsWith(".mp3")) return "audio/mpeg";
            if (low.endsWith(".wav")) return "audio/wav";
            if (low.endsWith(".ogg") || low.endsWith(".opus")) return "audio/ogg";
            if (low.endsWith(".aac")) return "audio/aac";
            return "audio/mp4";
        }
        return "application/octet-stream";
    }

    private static boolean esAudioPorNombre(String nombre) {
        if (nombre == null) return false;
        String low = nombre.toLowerCase(Locale.ROOT);
        return low.endsWith(".m4a")
                || low.endsWith(".mp3")
                || low.endsWith(".wav")
                || low.endsWith(".aac")
                || low.endsWith(".ogg")
                || low.endsWith(".opus");
    }

    private static String quitarExtensionesCuaderno(String nombre) {
        if (nombre == null) return "";
        String lower = nombre.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".xopp.bg.pdf")) return nombre.substring(0, nombre.length() - 12);
        if (lower.endsWith(".xopp")) return nombre.substring(0, nombre.length() - 5);
        if (lower.endsWith(".pdf")) return nombre.substring(0, nombre.length() - 4);
        return nombre;
    }

    private static String escaparConsulta(String valor) {
        return valor.replace("\\", "\\\\").replace("'", "\\'");
    }

    private static String unirComas(List<String> items) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(items.get(i));
        }
        return sb.toString();
    }

    private static byte[] leerArchivoBytes(File archivo) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream((int) Math.min(archivo.length(), 1 << 20));
        try (InputStream in = new FileInputStream(archivo)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
        }
        return out.toByteArray();
    }

    // --- lectura y descarga desde Apuntes/Clases/ en Google Drive ----------

    /** Apunte detectado en `Apuntes/Clases/<Materia>/<mes>/` de Google Drive. */
    public static final class ArchivoRemotoDrive {
        public final String fileId;
        public final String nombre;
        public final String titulo;
        public final String materia;
        public final String rutaRelativa;
        public final String tipo;
        public final long bytes;
        public final String modificadoIso;
        public final String md5;
        public final String docId;
        public final String bgPdfFileId;
        public final String pdfFileId;
        public final String thumbnailLink;
        /** Mapa `nombreArchivo -> driveFileId` de clips `.m4a` presentes en la misma carpeta (`F5.A10`). */
        public final Map<String, String> audioFileIds;

        public ArchivoRemotoDrive(
                String fileId,
                String nombre,
                String titulo,
                String materia,
                String rutaRelativa,
                String tipo,
                long bytes,
                String modificadoIso,
                String md5,
                String docId,
                String bgPdfFileId,
                String pdfFileId,
                String thumbnailLink
        ) {
            this(fileId, nombre, titulo, materia, rutaRelativa, tipo, bytes, modificadoIso,
                    md5, docId, bgPdfFileId, pdfFileId, thumbnailLink, null);
        }

        public ArchivoRemotoDrive(
                String fileId,
                String nombre,
                String titulo,
                String materia,
                String rutaRelativa,
                String tipo,
                long bytes,
                String modificadoIso,
                String md5,
                String docId,
                String bgPdfFileId,
                String pdfFileId,
                String thumbnailLink,
                Map<String, String> audioFileIds
        ) {
            this.fileId = fileId;
            this.nombre = nombre;
            this.titulo = titulo;
            this.materia = materia;
            this.rutaRelativa = rutaRelativa;
            this.tipo = tipo;
            this.bytes = bytes;
            this.modificadoIso = modificadoIso;
            this.md5 = md5;
            this.docId = docId;
            this.bgPdfFileId = bgPdfFileId;
            this.pdfFileId = pdfFileId;
            this.thumbnailLink = thumbnailLink == null ? "" : thumbnailLink;
            this.audioFileIds = audioFileIds == null
                    ? java.util.Collections.emptyMap()
                    : java.util.Collections.unmodifiableMap(new LinkedHashMap<>(audioFileIds));
        }
    }

    private static final class EntradaCrudaDrive {
        final String id;
        final String name;
        final String mimeType;
        final long size;
        final String modifiedTime;
        final String md5Checksum;
        final List<String> parents;
        final String docId;
        final String thumbnailLink;

        EntradaCrudaDrive(
                String id,
                String name,
                String mimeType,
                long size,
                String modifiedTime,
                String md5Checksum,
                List<String> parents,
                String docId,
                String thumbnailLink
        ) {
            this.id = id;
            this.name = name;
            this.mimeType = mimeType;
            this.size = size;
            this.modifiedTime = modifiedTime;
            this.md5Checksum = md5Checksum;
            this.parents = parents;
            this.docId = docId;
            this.thumbnailLink = thumbnailLink == null ? "" : thumbnailLink;
        }

        boolean esCarpeta() {
            return CARPETA.equals(mimeType);
        }
    }

    private static final class CandidatoArchivoClases {
        final EntradaCrudaDrive entrada;
        final String materia;
        final String carpetaPadreId;
        final String subcarpeta;

        CandidatoArchivoClases(
                EntradaCrudaDrive entrada,
                String materia,
                String carpetaPadreId,
                String subcarpeta
        ) {
            this.entrada = entrada;
            this.materia = materia;
            this.carpetaPadreId = carpetaPadreId;
            this.subcarpeta = subcarpeta;
        }
    }

    /**
     * Lista los apuntes archivados por Windows en `Mi unidad/Apuntes/Clases/<Materia>/<mes>/`,
     * emparejando `.xopp` + `.pdf` + `.xopp.bg.pdf` para no generar tarjetas duplicadas.
     */
    public static List<ArchivoRemotoDrive> listarApuntesClases(Context c) throws IOException {
        if (!autorizado(c)) {
            return Collections.emptyList();
        }
        return listarApuntesClasesConToken(token(c));
    }

    /** Variante pura testable en JVM con servidor HTTP mock. */
    static List<ArchivoRemotoDrive> listarApuntesClasesConToken(String bearerToken)
            throws IOException {
        List<String> candidatasApuntes = new ArrayList<>();
        candidatasApuntes.addAll(buscarCarpetasPorNombreConToken(bearerToken, CARPETA_APUNTES, "root"));
        for (String id : buscarCarpetasPorNombreConToken(bearerToken, CARPETA_APUNTES, null)) {
            if (!candidatasApuntes.contains(id)) {
                candidatasApuntes.add(id);
            }
        }
        if (candidatasApuntes.isEmpty()) {
            return Collections.emptyList();
        }

        String clasesId = "";
        for (String apuntesId : candidatasApuntes) {
            List<String> hijasClases = buscarCarpetasPorNombreConToken(bearerToken, CARPETA_CLASES, apuntesId);
            if (!hijasClases.isEmpty()) {
                clasesId = hijasClases.get(0);
                break;
            }
        }
        if (clasesId.isEmpty()) {
            return Collections.emptyList();
        }

        List<EntradaCrudaDrive> hijosClases = listarPorConsultaConToken(
                bearerToken, "'" + escaparConsulta(clasesId) + "' in parents and trashed=false");

        Map<String, String> materiaPorCarpetaId = new LinkedHashMap<>();
        List<CandidatoArchivoClases> candidatos = new ArrayList<>();

        for (EntradaCrudaDrive item : hijosClases) {
            if (esNombreOcultoOInterno(item.name)) {
                continue;
            }
            if (item.esCarpeta()) {
                materiaPorCarpetaId.put(item.id, item.name.trim());
            } else {
                candidatos.add(new CandidatoArchivoClases(item, "Sin clasificar", clasesId, ""));
            }
        }

        // Nivel 2: hijos directos de cada <Materia> (subcarpetas YYYY-MM o archivos sueltos)
        Map<String, String[]> subcarpetaInfo = new LinkedHashMap<>();
        if (!materiaPorCarpetaId.isEmpty()) {
            List<EntradaCrudaDrive> hijosMaterias = listarHijosDeCarpetasConToken(
                    bearerToken, new ArrayList<>(materiaPorCarpetaId.keySet()), false);
            for (EntradaCrudaDrive item : hijosMaterias) {
                if (esNombreOcultoOInterno(item.name)) {
                    continue;
                }
                String padreMateriaId = primerPadreEnMapa(item.parents, materiaPorCarpetaId);
                if (padreMateriaId == null) {
                    continue;
                }
                String nombreMateria = materiaPorCarpetaId.get(padreMateriaId);
                if (item.esCarpeta()) {
                    subcarpetaInfo.put(item.id, new String[]{nombreMateria, item.name.trim()});
                } else {
                    candidatos.add(new CandidatoArchivoClases(
                            item, nombreMateria, padreMateriaId, ""));
                }
            }
        }

        // Nivel 3: archivos dentro de cada subcarpeta de mes (YYYY-MM)
        if (!subcarpetaInfo.isEmpty()) {
            List<EntradaCrudaDrive> archivosMes = listarHijosDeCarpetasConToken(
                    bearerToken, new ArrayList<>(subcarpetaInfo.keySet()), true);
            for (EntradaCrudaDrive item : archivosMes) {
                if (item.esCarpeta() || esNombreOcultoOInterno(item.name)) {
                    continue;
                }
                String padreSubId = primerPadreEnMapa(item.parents, subcarpetaInfo);
                if (padreSubId == null) {
                    continue;
                }
                String[] info = subcarpetaInfo.get(padreSubId);
                candidatos.add(new CandidatoArchivoClases(item, info[0], padreSubId, info[1]));
            }
        }

        return agruparCandidatosClases(candidatos);
    }

    // --- Sincronización de manifiestos (`materias.json` / `eliminados.json`) y papelera en Drive ---

    private static String encontrarOCrearCarpetaApuntesConToken(
            String bearerToken, boolean crearSiNoExiste) throws IOException {
        List<String> candidatas = new ArrayList<>();
        candidatas.addAll(buscarCarpetasPorNombreConToken(bearerToken, CARPETA_APUNTES, "root"));
        for (String id : buscarCarpetasPorNombreConToken(bearerToken, CARPETA_APUNTES, null)) {
            if (!candidatas.contains(id)) {
                candidatas.add(id);
            }
        }
        for (String apuntesId : candidatas) {
            if (!buscarCarpetasPorNombreConToken(bearerToken, CARPETA_CLASES, apuntesId).isEmpty()) {
                return apuntesId;
            }
        }
        if (!candidatas.isEmpty()) {
            return candidatas.get(0);
        }
        if (!crearSiNoExiste) {
            return "";
        }
        JSONObject meta = new JSONObject();
        try {
            meta.put("name", CARPETA_APUNTES);
            meta.put("mimeType", CARPETA);
            meta.put("parents", new JSONArray().put("root"));
        } catch (Exception e) {
            throw new IOException("No pude preparar carpeta Apuntes");
        }
        byte[] resp = peticionConToken(
                bearerToken,
                "POST",
                ARCHIVOS + "?fields=id",
                meta.toString().getBytes(StandardCharsets.UTF_8),
                "application/json; charset=UTF-8");
        return json(resp).optString("id", "");
    }

    private static String buscarArchivoPorNombreEnCarpetaConToken(
            String bearerToken, String nombreArchivo, String carpetaId) throws IOException {
        if (carpetaId == null || carpetaId.isEmpty()) return "";
        String q = "name='" + escaparConsulta(nombreArchivo) + "'"
                + " and '" + escaparConsulta(carpetaId) + "' in parents"
                + " and mimeType != '" + CARPETA + "'"
                + " and trashed=false";
        String url = ARCHIVOS + "?q=" + codificar(q)
                + "&fields=" + codificar("files(id,modifiedTime)")
                + "&orderBy=" + codificar("modifiedTime desc")
                + "&pageSize=1";
        JSONObject obj = json(peticionConToken(bearerToken, "GET", url, null, null));
        JSONArray arr = obj.optJSONArray("files");
        if (arr != null && arr.length() > 0) {
            return arr.optJSONObject(0).optString("id", "");
        }
        return "";
    }

    /** Callback de progreso para descargas grandes desde Drive (ej. actualizaciones `.apk`). */
    public interface ProgresoDescarga {
        void onProgreso(long descargados, long total);
    }

    private static String buscarSubcarpetaEnApuntesConToken(
            String bearerToken, String nombreSubcarpeta) throws IOException {
        if (nombreSubcarpeta == null || nombreSubcarpeta.trim().isEmpty()) {
            return "";
        }
        String apuntesId = encontrarOCrearCarpetaApuntesConToken(bearerToken, false);
        if (apuntesId.isEmpty()) {
            return "";
        }
        List<String> sub = buscarCarpetasPorNombreConToken(bearerToken, nombreSubcarpeta.trim(), apuntesId);
        return sub.isEmpty() ? "" : sub.get(0);
    }

    /** Lee un archivo de texto UTF-8 dentro de `Mi unidad/Apuntes/<subcarpeta>/` (ej. `app/actualizaciones.json`). */
    public static String leerTextoEnSubcarpetaApuntes(
            Context c, String subcarpeta, String nombreArchivo) throws IOException {
        if (!autorizado(c) || nombreArchivo == null || nombreArchivo.trim().isEmpty()) {
            return null;
        }
        String bearer = token(c);
        String subId = buscarSubcarpetaEnApuntesConToken(bearer, subcarpeta);
        if (subId.isEmpty()) {
            return null;
        }
        String fileId = buscarArchivoPorNombreEnCarpetaConToken(bearer, nombreArchivo.trim(), subId);
        if (fileId.isEmpty()) {
            return null;
        }
        byte[] bytes = peticionConToken(
                bearer, "GET", ARCHIVOS + "/" + codificar(fileId) + "?alt=media", null, null);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    /**
     * Descarga atómicamente un archivo ubicado en `Mi unidad/Apuntes/<subcarpeta>/<nombreArchivo>`
     * reportando progreso en bloques de 64 KB.
     */
    public static boolean descargarArchivoEnSubcarpetaApuntes(
            Context c,
            String subcarpeta,
            String nombreArchivo,
            File destino,
            long tamanoEsperado,
            ProgresoDescarga progreso) throws IOException {
        if (!autorizado(c) || nombreArchivo == null || nombreArchivo.trim().isEmpty() || destino == null) {
            return false;
        }
        String bearer = token(c);
        String subId = buscarSubcarpetaEnApuntesConToken(bearer, subcarpeta);
        if (subId.isEmpty()) {
            return false;
        }
        String fileId = buscarArchivoPorNombreEnCarpetaConToken(bearer, nombreArchivo.trim(), subId);
        if (fileId.isEmpty()) {
            return false;
        }
        File padre = destino.getParentFile();
        if (padre != null) {
            padre.mkdirs();
        }
        File temporal = new File(padre, destino.getName() + ".part");
        HttpURLConnection con = null;
        try {
            URL url = new URL(ARCHIVOS + "/" + codificar(fileId) + "?alt=media");
            con = (HttpURLConnection) url.openConnection();
            con.setRequestMethod("GET");
            con.setConnectTimeout(15_000);
            con.setReadTimeout(60_000);
            con.setRequestProperty("Authorization", "Bearer " + bearer);
            int codigo = con.getResponseCode();
            if (codigo < 200 || codigo >= 300) {
                throw new IOException("Google Drive respondió HTTP " + codigo + " al descargar " + nombreArchivo);
            }
            long total = con.getContentLengthLong();
            if (total <= 0L) {
                total = tamanoEsperado;
            }
            long leidos = 0L;
            long ultimoAviso = 0L;
            try (InputStream in = con.getInputStream();
                 OutputStream out = new FileOutputStream(temporal)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    leidos += n;
                    if (progreso != null && (leidos - ultimoAviso >= 256 * 1024 || (total > 0L && leidos >= total))) {
                        ultimoAviso = leidos;
                        progreso.onProgreso(leidos, total);
                    }
                }
            }
            if (leidos <= 0L) {
                temporal.delete();
                return false;
            }
            if (progreso != null) {
                progreso.onProgreso(leidos, total > 0L ? total : leidos);
            }
            if (destino.exists()) {
                destino.delete();
            }
            if (!temporal.renameTo(destino)) {
                try (InputStream in = new FileInputStream(temporal);
                     OutputStream out = new FileOutputStream(destino)) {
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                    }
                }
                temporal.delete();
            }
            return true;
        } catch (IOException e) {
            temporal.delete();
            throw e;
        } finally {
            if (con != null) {
                con.disconnect();
            }
        }
    }

    /** Lee un archivo de texto UTF-8 (ej. `materias.json` o `eliminados.json`) dentro de `Mi unidad/Apuntes/`. */
    public static String leerTextoEnCarpetaApuntes(Context c, String nombreArchivo) throws IOException {
        if (!autorizado(c) || nombreArchivo == null || nombreArchivo.trim().isEmpty()) {
            return null;
        }
        String bearer = token(c);
        String apuntesId = encontrarOCrearCarpetaApuntesConToken(bearer, false);
        if (apuntesId.isEmpty()) {
            return null;
        }
        String fileId = buscarArchivoPorNombreEnCarpetaConToken(bearer, nombreArchivo.trim(), apuntesId);
        if (fileId.isEmpty()) {
            return null;
        }
        byte[] bytes = peticionConToken(bearer, "GET", ARCHIVOS + "/" + codificar(fileId) + "?alt=media", null, null);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    /** Escribe o actualiza en sitio (`PATCH` si existe, `POST` si no) un JSON dentro de `Mi unidad/Apuntes/`. */
    public static boolean escribirTextoEnCarpetaApuntes(
            Context c, String nombreArchivo, String contenidoJson) throws IOException {
        if (!autorizado(c) || nombreArchivo == null || nombreArchivo.trim().isEmpty() || contenidoJson == null) {
            return false;
        }
        String bearer = token(c);
        String apuntesId = encontrarOCrearCarpetaApuntesConToken(bearer, true);
        if (apuntesId.isEmpty()) {
            return false;
        }
        String fileId = buscarArchivoPorNombreEnCarpetaConToken(bearer, nombreArchivo.trim(), apuntesId);
        String idFinal = subirOActualizarBytesConToken(
                bearer,
                contenidoJson.getBytes(StandardCharsets.UTF_8),
                nombreArchivo.trim(),
                apuntesId,
                "",
                "",
                fileId,
                "application/json; charset=UTF-8");
        return idFinal != null && !idFinal.isEmpty();
    }

    /** Envía un archivo de Google Drive a la papelera (`trashed = true`, seguro y sin error si ya no existe). */
    public static boolean enviarAPapelera(Context c, String fileId) throws IOException {
        if (!autorizado(c) || fileId == null || fileId.trim().isEmpty()) {
            return false;
        }
        return enviarAPapeleraConToken(token(c), fileId.trim());
    }

    static boolean enviarAPapeleraConToken(String bearerToken, String fileId) throws IOException {
        try {
            byte[] cuerpo = "{\"trashed\":true}".getBytes(StandardCharsets.UTF_8);
            peticionConToken(
                    bearerToken,
                    "PATCH",
                    ARCHIVOS + "/" + codificar(fileId) + "?fields=id,trashed",
                    cuerpo,
                    "application/json; charset=UTF-8");
            return true;
        } catch (HttpStatusException e) {
            if (e.codigo == 404) {
                return true;
            }
            throw e;
        }
    }

    /** Envía a papelera cualquier copia pendiente de un cuaderno en `Apuntes-tableta/` (por `doc_id` o nombre). */
    public static int eliminarEnBuzonPorDocONombre(Context c, String docId, String tituloBase) {
        if (!autorizado(c)) return 0;
        int borrados = 0;
        try {
            String bearer = token(c);
            if (docId != null && !docId.trim().isEmpty()) {
                String q = "appProperties has { key='doc_id' and value='" + escaparConsulta(docId.trim()) + "' } and trashed=false";
                for (EntradaCrudaDrive item : listarPorConsultaConToken(bearer, q)) {
                    try {
                        if (enviarAPapeleraConToken(bearer, item.id)) borrados++;
                    } catch (IOException ignorada) {
                    }
                }
            }
            List<String> buzones = buscarCarpetasPorNombreConToken(bearer, RAIZ, "root");
            if (!buzones.isEmpty() && tituloBase != null && !tituloBase.trim().isEmpty()) {
                String titNorm = com.conexion.apuntes.datos.ManifiestoSincronizacionDrive.INSTANCE
                        .normalizarTituloNota(tituloBase);
                List<EntradaCrudaDrive> hijos = listarHijosDeCarpetasConToken(bearer, buzones, false);
                List<String> subCarpetas = new ArrayList<>();
                List<EntradaCrudaDrive> candidatos = new ArrayList<>();
                for (EntradaCrudaDrive e : hijos) {
                    if (e.esCarpeta()) subCarpetas.add(e.id);
                    else candidatos.add(e);
                }
                if (!subCarpetas.isEmpty()) {
                    candidatos.addAll(listarHijosDeCarpetasConToken(bearer, subCarpetas, true));
                }
                for (EntradaCrudaDrive cand : candidatos) {
                    String nNorm = com.conexion.apuntes.datos.ManifiestoSincronizacionDrive.INSTANCE
                            .normalizarTituloNota(cand.name);
                    if (!titNorm.isEmpty() && titNorm.equals(nNorm)) {
                        try {
                            if (enviarAPapeleraConToken(bearer, cand.id)) borrados++;
                        } catch (IOException ignorada) {
                        }
                    }
                }
            }
        } catch (IOException ignorada) {
        }
        return borrados;
    }

    /** Lista los títulos normalizados actualmente en espera en el buzón `Apuntes-tableta/`. */
    public static java.util.Set<String> listarNombresEnBuzonTableta(Context c) {
        java.util.Set<String> nombres = new java.util.HashSet<>();
        if (!autorizado(c)) return nombres;
        try {
            String bearer = token(c);
            List<String> buzones = buscarCarpetasPorNombreConToken(bearer, RAIZ, "root");
            if (buzones.isEmpty()) return nombres;
            List<EntradaCrudaDrive> hijos = listarHijosDeCarpetasConToken(bearer, buzones, false);
            List<String> subCarpetas = new ArrayList<>();
            for (EntradaCrudaDrive e : hijos) {
                if (e.esCarpeta()) {
                    subCarpetas.add(e.id);
                } else if (!esNombreOcultoOInterno(e.name) && !esAudioPorNombre(e.name)) {
                    String n = com.conexion.apuntes.datos.ManifiestoSincronizacionDrive.INSTANCE
                            .normalizarTituloNota(e.name);
                    if (!n.isEmpty()) nombres.add(n);
                    if (!e.docId.isEmpty()) nombres.add("id:" + e.docId.toLowerCase(Locale.ROOT));
                }
            }
            if (!subCarpetas.isEmpty()) {
                for (EntradaCrudaDrive e : listarHijosDeCarpetasConToken(bearer, subCarpetas, true)) {
                    if (esNombreOcultoOInterno(e.name) || esAudioPorNombre(e.name)) continue;
                    String n = com.conexion.apuntes.datos.ManifiestoSincronizacionDrive.INSTANCE
                            .normalizarTituloNota(e.name);
                    if (!n.isEmpty()) nombres.add(n);
                    if (!e.docId.isEmpty()) nombres.add("id:" + e.docId.toLowerCase(Locale.ROOT));
                }
            }
        } catch (IOException ignorada) {
        }
        return nombres;
    }

    /** Descarga un archivo de Google Drive al disco de forma atómica (`.part` → destino). */
    public static void descargarArchivo(Context c, String fileId, File destino) throws IOException {
        descargarArchivoConToken(token(c), fileId, destino);
    }

    /**
     * Descarga la miniatura oficial (`thumbnailLink`) generada por Google Drive (mejorando tamaño
     * `=s220` → `=s480` para tarjetas nítidas 3:2) y la guarda atómicamente en [destino].
     */
    public static boolean descargarThumbnail(Context c, String thumbnailLink, File destino) {
        if (thumbnailLink == null || thumbnailLink.trim().isEmpty()) {
            return false;
        }
        String bearer = "";
        try {
            bearer = token(c);
        } catch (IOException ignorada) {
            // Intentar descarga directa si la URL ya viene firmada por Google.
        }
        return descargarThumbnailConToken(bearer, thumbnailLink, destino);
    }

    static boolean descargarThumbnailConToken(String bearerToken, String thumbnailLink, File destino) {
        if (thumbnailLink == null || thumbnailLink.trim().isEmpty()) {
            return false;
        }
        String urlMejorada = thumbnailLink.trim().replaceAll("=s\\d+$", "=s480");
        if (descargarUrlBinaria(urlMejorada, bearerToken, destino)) {
            return true;
        }
        if (bearerToken != null && !bearerToken.isEmpty()) {
            if (descargarUrlBinaria(urlMejorada, "", destino)) {
                return true;
            }
        }
        if (!urlMejorada.equals(thumbnailLink.trim())) {
            return descargarUrlBinaria(thumbnailLink.trim(), bearerToken, destino)
                    || descargarUrlBinaria(thumbnailLink.trim(), "", destino);
        }
        return false;
    }

    private static boolean descargarUrlBinaria(String url, String bearerToken, File destino) {
        File padre = destino.getParentFile();
        if (padre != null) {
            padre.mkdirs();
        }
        File temporal = new File(padre, destino.getName() + ".part");
        HttpURLConnection con = null;
        try {
            con = (HttpURLConnection) new URL(url).openConnection();
            con.setRequestMethod("GET");
            con.setConnectTimeout(8_000);
            con.setReadTimeout(15_000);
            con.setInstanceFollowRedirects(true);
            if (bearerToken != null && !bearerToken.isEmpty()) {
                con.setRequestProperty("Authorization", "Bearer " + bearerToken);
            }
            int codigo = con.getResponseCode();
            if (codigo < 200 || codigo >= 300) {
                return false;
            }
            long total = 0L;
            try (InputStream in = con.getInputStream();
                 OutputStream out = new FileOutputStream(temporal)) {
                byte[] buf = new byte[16 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    total += n;
                }
            }
            if (total <= 0L) {
                temporal.delete();
                return false;
            }
            if (destino.exists()) {
                destino.delete();
            }
            if (!temporal.renameTo(destino)) {
                try (InputStream in = new FileInputStream(temporal);
                     OutputStream out = new FileOutputStream(destino)) {
                    byte[] buf = new byte[16 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                    }
                }
                temporal.delete();
            }
            return destino.isFile() && destino.length() > 0L;
        } catch (IOException ignorada) {
            temporal.delete();
            return false;
        } finally {
            if (con != null) {
                con.disconnect();
            }
        }
    }

    static void descargarArchivoConToken(String bearerToken, String fileId, File destino)
            throws IOException {
        if (fileId == null || fileId.trim().isEmpty()) {
            throw new IOException("Falta el identificador del archivo en Google Drive");
        }
        File padre = destino.getParentFile();
        if (padre != null) {
            padre.mkdirs();
        }
        File temporal = new File(padre, destino.getName() + ".part");
        String url = ARCHIVOS + "/" + codificar(fileId) + "?alt=media";
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        try {
            con.setRequestMethod("GET");
            con.setConnectTimeout(15_000);
            con.setReadTimeout(120_000);
            if (bearerToken != null && !bearerToken.isEmpty()) {
                con.setRequestProperty("Authorization", "Bearer " + bearerToken);
            }
            int codigo = con.getResponseCode();
            if (codigo < 200 || codigo >= 300) {
                throw new HttpStatusException(codigo, mensaje(con));
            }
            try (InputStream in = con.getInputStream();
                 OutputStream out = new FileOutputStream(temporal)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
            }
            if (destino.exists() && !destino.delete()) {
                // Sobreescritura de respaldo abajo
            }
            if (!temporal.renameTo(destino)) {
                try (InputStream in = new FileInputStream(temporal);
                     OutputStream out = new FileOutputStream(destino)) {
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                    }
                }
                temporal.delete();
            }
        } catch (IOException e) {
            temporal.delete();
            throw e;
        } finally {
            con.disconnect();
        }
    }

    private static List<String> buscarCarpetasPorNombreConToken(
            String bearerToken, String nombre, String padreId) throws IOException {
        StringBuilder q = new StringBuilder();
        q.append("name='").append(escaparConsulta(nombre)).append("'")
                .append(" and mimeType='").append(CARPETA).append("'")
                .append(" and trashed=false");
        if (padreId != null && !padreId.isEmpty()) {
            q.append(" and '").append(escaparConsulta(padreId)).append("' in parents");
        }
        String url = ARCHIVOS + "?q=" + codificar(q.toString())
                + "&fields=" + codificar("files(id,name)")
                + "&pageSize=20";
        JSONObject listado = json(peticionConToken(bearerToken, "GET", url, null, null));
        JSONArray files = listado.optJSONArray("files");
        List<String> ids = new ArrayList<>();
        for (int i = 0; files != null && i < files.length(); i++) {
            String id = files.optJSONObject(i).optString("id", "");
            if (!id.isEmpty()) {
                ids.add(id);
            }
        }
        return ids;
    }

    private static List<EntradaCrudaDrive> listarHijosDeCarpetasConToken(
            String bearerToken, List<String> carpetaIds, boolean soloArchivos) throws IOException {
        List<EntradaCrudaDrive> acumulados = new ArrayList<>();
        final int tamLote = 15;
        for (int inicio = 0; inicio < carpetaIds.size(); inicio += tamLote) {
            int fin = Math.min(inicio + tamLote, carpetaIds.size());
            StringBuilder q = new StringBuilder("(");
            for (int i = inicio; i < fin; i++) {
                if (i > inicio) q.append(" or ");
                q.append("'").append(escaparConsulta(carpetaIds.get(i))).append("' in parents");
            }
            q.append(") and trashed=false");
            if (soloArchivos) {
                q.append(" and mimeType != '").append(CARPETA).append("'");
            }
            acumulados.addAll(listarPorConsultaConToken(bearerToken, q.toString()));
        }
        return acumulados;
    }

    private static List<EntradaCrudaDrive> listarPorConsultaConToken(
            String bearerToken, String consulta) throws IOException {
        List<EntradaCrudaDrive> resultado = new ArrayList<>();
        String pageToken = "";
        String fields = "nextPageToken,files(id,name,mimeType,size,modifiedTime,md5Checksum,parents,appProperties,thumbnailLink)";
        int paginas = 0;
        do {
            StringBuilder url = new StringBuilder(ARCHIVOS)
                    .append("?q=").append(codificar(consulta))
                    .append("&fields=").append(codificar(fields))
                    .append("&pageSize=200");
            if (!pageToken.isEmpty()) {
                url.append("&pageToken=").append(codificar(pageToken));
            }
            JSONObject obj = json(peticionConToken(bearerToken, "GET", url.toString(), null, null));
            JSONArray arr = obj.optJSONArray("files");
            for (int i = 0; arr != null && i < arr.length(); i++) {
                JSONObject f = arr.optJSONObject(i);
                if (f == null) continue;
                String id = f.optString("id", "");
                String name = f.optString("name", "");
                if (id.isEmpty() || name.isEmpty()) continue;
                List<String> parents = new ArrayList<>();
                JSONArray pArr = f.optJSONArray("parents");
                for (int p = 0; pArr != null && p < pArr.length(); p++) {
                    String pid = pArr.optString(p, "");
                    if (!pid.isEmpty()) parents.add(pid);
                }
                JSONObject props = f.optJSONObject("appProperties");
                String docId = props != null ? props.optString("doc_id", "") : "";
                long size = 0L;
                try {
                    String sizeStr = f.optString("size", "0");
                    if (!sizeStr.isEmpty()) size = Long.parseLong(sizeStr);
                } catch (NumberFormatException ignorada) {
                    size = 0L;
                }
                resultado.add(new EntradaCrudaDrive(
                        id,
                        name,
                        f.optString("mimeType", ""),
                        size,
                        f.optString("modifiedTime", ""),
                        f.optString("md5Checksum", ""),
                        parents,
                        docId,
                        f.optString("thumbnailLink", "")));
            }
            pageToken = obj.optString("nextPageToken", "");
            paginas++;
        } while (!pageToken.isEmpty() && paginas < 25);
        return resultado;
    }

    private static <T> String primerPadreEnMapa(List<String> parents, Map<String, T> mapa) {
        for (String p : parents) {
            if (mapa.containsKey(p)) {
                return p;
            }
        }
        return null;
    }

    private static boolean esNombreOcultoOInterno(String nombre) {
        if (nombre == null) return true;
        String n = nombre.trim();
        if (n.isEmpty() || n.startsWith(".") || n.startsWith("_")) return true;
        String lower = n.toLowerCase(Locale.ROOT);
        return lower.endsWith(SUFIJO_MANIFIESTO)
                || lower.endsWith(".tmp")
                || lower.endsWith(".part")
                || lower.endsWith(".autosave")
                || lower.endsWith(".bak")
                || lower.endsWith(".sqlite3")
                || lower.endsWith(".db");
    }

    private static List<ArchivoRemotoDrive> agruparCandidatosClases(
            List<CandidatoArchivoClases> candidatos) {
        class Grupo {
            String tituloBase = "";
            String materia = "";
            String subcarpeta = "";
            String carpetaPadreId = "";
            EntradaCrudaDrive xopp;
            EntradaCrudaDrive pdf;
            EntradaCrudaDrive bgpdf;
            EntradaCrudaDrive imagen;
        }

        Map<String, Grupo> grupos = new LinkedHashMap<>();
        Map<String, Map<String, String>> audiosPorCarpeta = new HashMap<>();
        for (CandidatoArchivoClases cand : candidatos) {
            String nombre = cand.entrada.name.trim();
            String lower = nombre.toLowerCase(Locale.ROOT);
            if (esAudioPorNombre(lower)) {
                Map<String, String> mapaAudios = audiosPorCarpeta.get(cand.carpetaPadreId);
                if (mapaAudios == null) {
                    mapaAudios = new LinkedHashMap<>();
                    audiosPorCarpeta.put(cand.carpetaPadreId, mapaAudios);
                }
                mapaAudios.put(nombre, cand.entrada.id);
                continue;
            }
            String rol;
            String base;
            if (lower.endsWith(".xopp.bg.pdf")) {
                rol = "bgpdf";
                base = nombre.substring(0, nombre.length() - 12);
            } else if (lower.endsWith(".xopp")) {
                rol = "xopp";
                base = nombre.substring(0, nombre.length() - 5);
            } else if (lower.endsWith(".pdf")) {
                rol = "pdf";
                base = nombre.substring(0, nombre.length() - 4);
            } else if (lower.endsWith(".png") || lower.endsWith(".jpg")
                    || lower.endsWith(".jpeg") || lower.endsWith(".webp")
                    || lower.endsWith(".bmp")) {
                rol = "imagen";
                int punto = nombre.lastIndexOf('.');
                base = punto > 0 ? nombre.substring(0, punto) : nombre;
            } else {
                continue;
            }
            if (base.trim().isEmpty()) {
                continue;
            }

            String clave = cand.carpetaPadreId + "|" + base.trim().toLowerCase(Locale.ROOT);
            Grupo g = grupos.get(clave);
            if (g == null) {
                g = new Grupo();
                g.tituloBase = base.trim();
                g.materia = cand.materia;
                g.subcarpeta = cand.subcarpeta;
                g.carpetaPadreId = cand.carpetaPadreId;
                grupos.put(clave, g);
            }
            if ("xopp".equals(rol) && (g.xopp == null
                    || cand.entrada.modifiedTime.compareTo(g.xopp.modifiedTime) > 0)) {
                g.xopp = cand.entrada;
            } else if ("pdf".equals(rol) && (g.pdf == null
                    || cand.entrada.modifiedTime.compareTo(g.pdf.modifiedTime) > 0)) {
                g.pdf = cand.entrada;
            } else if ("bgpdf".equals(rol) && (g.bgpdf == null
                    || cand.entrada.modifiedTime.compareTo(g.bgpdf.modifiedTime) > 0)) {
                g.bgpdf = cand.entrada;
            } else if ("imagen".equals(rol) && (g.imagen == null
                    || cand.entrada.modifiedTime.compareTo(g.imagen.modifiedTime) > 0)) {
                g.imagen = cand.entrada;
            }
        }

        List<ArchivoRemotoDrive> salida = new ArrayList<>();
        for (Grupo g : grupos.values()) {
            EntradaCrudaDrive principal;
            String tipo;
            if (g.xopp != null) {
                principal = g.xopp;
                tipo = "xopp";
            } else if (g.pdf != null) {
                principal = g.pdf;
                tipo = "pdf";
            } else if (g.imagen != null) {
                principal = g.imagen;
                tipo = "imagen";
            } else {
                continue;
            }

            String rutaRel = CARPETA_CLASES + "/" + g.materia
                    + (g.subcarpeta.isEmpty() ? "" : "/" + g.subcarpeta)
                    + "/" + principal.name;
            String docId = !principal.docId.isEmpty()
                    ? principal.docId
                    : (g.pdf != null ? g.pdf.docId : "");
            String bgId = g.bgpdf != null ? g.bgpdf.id : "";
            String pdfId = g.pdf != null ? g.pdf.id : "";
            String thumbLink = !principal.thumbnailLink.isEmpty()
                    ? principal.thumbnailLink
                    : (g.pdf != null ? g.pdf.thumbnailLink : "");
            salida.add(new ArchivoRemotoDrive(
                    principal.id,
                    principal.name,
                    g.tituloBase,
                    g.materia,
                    rutaRel,
                    tipo,
                    principal.size,
                    principal.modifiedTime,
                    principal.md5Checksum,
                    docId,
                    bgId,
                    pdfId,
                    thumbLink,
                    audiosPorCarpeta.get(g.carpetaPadreId)));
        }

        salida.sort((a, b) -> b.modificadoIso.compareTo(a.modificadoIso));
        return salida;
    }

    // --- utilidades HTTP ---------------------------------------------------

    static final class HttpStatusException extends IOException {
        final int codigo;

        HttpStatusException(int codigo, String mensaje) {
            super(mensaje);
            this.codigo = codigo;
        }
    }

    static String codificar(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    private static JSONObject formulario(String url, String cuerpo) throws IOException {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        try {
            con.setRequestMethod("POST");
            con.setDoOutput(true);
            con.setConnectTimeout(15_000);
            con.setReadTimeout(30_000);
            con.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            con.getOutputStream().write(cuerpo.getBytes(StandardCharsets.UTF_8));
            if (con.getResponseCode() != 200) {
                throw new HttpStatusException(con.getResponseCode(), mensaje(con));
            }
            return new JSONObject(new String(leer(con.getInputStream()),
                    StandardCharsets.UTF_8));
        } catch (org.json.JSONException e) {
            throw new IOException("Respuesta inesperada de Google");
        } finally {
            con.disconnect();
        }
    }

    private static byte[] peticion(Context c, String metodo, String url,
                                   byte[] cuerpo, String tipo) throws IOException {
        return peticionConToken(token(c), metodo, url, cuerpo, tipo);
    }

    static byte[] peticionConToken(String bearerToken, String metodo, String url,
                                   byte[] cuerpo, String tipo) throws IOException {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        try {
            try {
                con.setRequestMethod(metodo);
            } catch (ProtocolException e) {
                if ("PATCH".equals(metodo)) {
                    // Respaldo estándar de Google APIs para JVMs que no aceptan PATCH directo.
                    con.setRequestMethod("POST");
                    con.setRequestProperty("X-HTTP-Method-Override", "PATCH");
                } else {
                    throw e;
                }
            }
            con.setConnectTimeout(15_000);
            con.setReadTimeout((cuerpo != null && cuerpo.length > 64 * 1024) ? 180_000 : 120_000);
            if (bearerToken != null && !bearerToken.isEmpty()) {
                con.setRequestProperty("Authorization", "Bearer " + bearerToken);
            }
            if (cuerpo != null) {
                con.setDoOutput(true);
                con.setFixedLengthStreamingMode(cuerpo.length);
                con.setRequestProperty("Content-Type", tipo);
                try (OutputStream out = con.getOutputStream()) {
                    int offset = 0;
                    while (offset < cuerpo.length) {
                        int chunk = Math.min(32 * 1024, cuerpo.length - offset);
                        out.write(cuerpo, offset, chunk);
                        offset += chunk;
                    }
                    out.flush();
                }
            }
            int codigo = con.getResponseCode();
            if (codigo < 200 || codigo >= 300) {
                throw new HttpStatusException(codigo, mensaje(con));
            }
            return leer(con.getInputStream());
        } finally {
            con.disconnect();
        }
    }

    /** Envuelve el JSON de Google: si viene mal, es un fallo de red como otro. */
    private static JSONObject json(byte[] datos) throws IOException {
        try {
            return new JSONObject(new String(datos, StandardCharsets.UTF_8));
        } catch (org.json.JSONException e) {
            throw new IOException("Respuesta inesperada de Google");
        }
    }

    private static byte[] leer(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16 * 1024];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }


    private static String mensaje(HttpURLConnection con) {
        int codigo;
        try {
            codigo = con.getResponseCode();
        } catch (IOException e) {
            return "Google no respondió";
        }
        try (InputStream error = con.getErrorStream()) {
            if (error != null) {
                JSONObject json = new JSONObject(
                        new String(leer(error), StandardCharsets.UTF_8));
                String detalle = json.optJSONObject("error") != null
                        ? json.optJSONObject("error").optString("message")
                        : json.optString("error_description", json.optString("error"));
                if (!detalle.isEmpty()) {
                    return String.format(Locale.US, "Google respondió %d: %s",
                            codigo, detalle);
                }
            }
        } catch (Exception ignorada) {
            // el cuerpo del error puede no ser JSON; con el codigo basta
        }
        return "Google respondió " + codigo;
    }
}
