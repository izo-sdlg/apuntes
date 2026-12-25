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
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Locale;

/**
 * Subida directa a Google Drive, sin pasar por ninguna PC.
 *
 * El permiso pedido es `drive.file`: la app solo ve lo que ella misma crea.
 * Por eso no escribe en la carpeta Apuntes que ya existe (no puede verla) sino
 * en una propia, "Apuntes-tableta", que las PCs vigilan como segunda bandeja.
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

    /** Lo que dura un permiso emitido con el proyecto en modo Prueba. */
    public static final long DIAS_EN_PRUEBA = 7;

    static final String AUTORIZACION = "https://accounts.google.com/o/oauth2/v2/auth";
    static final String TOKEN = "https://oauth2.googleapis.com/token";
    static final String SUBIDA = "https://www.googleapis.com/upload/drive/v3/files";
    static final String ARCHIVOS = "https://www.googleapis.com/drive/v3/files";
    static final String ALCANCE = "https://www.googleapis.com/auth/drive.file";
    static final String CARPETA = "application/vnd.google-apps.folder";
    public static final String RAIZ = "Apuntes-tableta";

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

    public static void olvidar(Context c) {
        SharedPreferences.Editor e = prefs(c).edit();
        for (String clave : prefs(c).getAll().keySet()) {
            if (clave.startsWith("drive_")) {
                e.remove(clave);
            }
        }
        e.apply();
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
        prefs(c).edit()
                .putString(CLAVE_REFRESCO, refresco)
                .putString(CLAVE_ACCESO, r.optString("access_token", ""))
                .putLong(CLAVE_CADUCA, System.currentTimeMillis()
                        + r.optLong("expires_in", 3600) * 1000L)
                .putLong(CLAVE_CONECTADO, System.currentTimeMillis())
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
                // Google ha invalidado el permiso: pasa si el proyecto sigue en
                // modo Prueba (caduca a los 7 dias), si se revoco a mano, o
                // tras cambiar la contrasena. Se olvida para que la pantalla
                // pida reconectar en vez de fallar en silencio cada vez.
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

    // --- subida ------------------------------------------------------------

    static void subir(Context c, File archivo, String nombre, String materiaCorta)
            throws IOException {
        String padre = carpeta(c, materiaCorta);
        String frontera = "conexion" + System.nanoTime();

        JSONObject metadatos = new JSONObject();
        try {
            metadatos.put("name", nombre);
            metadatos.put("parents", new JSONArray().put(padre));
        } catch (Exception e) {
            throw new IOException("No pude preparar la subida");
        }

        ByteArrayOutputStream cuerpo = new ByteArrayOutputStream();
        cuerpo.write(("--" + frontera + "\r\n"
                + "Content-Type: application/json; charset=UTF-8\r\n\r\n"
                + metadatos + "\r\n"
                + "--" + frontera + "\r\n"
                + "Content-Type: application/octet-stream\r\n\r\n")
                .getBytes(StandardCharsets.UTF_8));
        try (InputStream in = new FileInputStream(archivo)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                cuerpo.write(buf, 0, n);
            }
        }
        cuerpo.write(("\r\n--" + frontera + "--\r\n").getBytes(StandardCharsets.UTF_8));

        peticion(c, "POST", SUBIDA + "?uploadType=multipart&fields=id",
                cuerpo.toByteArray(), "multipart/related; boundary=" + frontera);
    }

    // --- utilidades HTTP ---------------------------------------------------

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
                throw new IOException(mensaje(con));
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
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        try {
            con.setRequestMethod(metodo);
            con.setConnectTimeout(15_000);
            con.setReadTimeout(120_000);
            con.setRequestProperty("Authorization", "Bearer " + token(c));
            if (cuerpo != null) {
                con.setDoOutput(true);
                con.setFixedLengthStreamingMode(cuerpo.length);
                con.setRequestProperty("Content-Type", tipo);
                con.getOutputStream().write(cuerpo);
            }
            int codigo = con.getResponseCode();
            if (codigo < 200 || codigo >= 300) {
                throw new IOException(mensaje(con));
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
