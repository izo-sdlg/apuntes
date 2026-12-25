package com.conexion.apuntes;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Portapapeles compartido con las PC.
 *
 * De la PC a la tableta va solo: el servicio deja una peticion aparcada en la
 * PC y esta contesta en cuanto copias algo. De la tableta a la PC hace falta un
 * toque tuyo, y no es capricho: desde Android 10 ninguna app puede leer el
 * portapapeles si no tiene el foco de la pantalla. Por eso el envio lo hace una
 * ventana invisible que se abre un instante desde la notificacion.
 */
public final class Portapapeles {

    public static final String ACTIVO = "papel_activo";
    static final int ESPERA = 25;      // segundos que aguanta aparcada la peticion

    /** Lo ultimo que ha pasado por aqui, en cualquiera de los dos sentidos. Sin
     *  esto, tocar «Enviar» justo despues de recibir algo lo devolveria. */
    public static volatile String ultimoVisto = "";

    private Portapapeles() {
    }

    public static boolean activo(Context c) {
        return Envio.prefs(c).getBoolean(ACTIVO, false);
    }

    public static void activar(Context c, boolean valor) {
        Envio.prefs(c).edit().putBoolean(ACTIVO, valor).apply();
    }

    /** Las PC con direccion puesta, en orden de preferencia. */
    public static List<String> hosts(Context c) {
        List<String> lista = new ArrayList<>();
        for (String pc : new String[]{Envio.PC1, Envio.PC2}) {
            String host = Envio.direccion(c, pc);
            if (!host.isEmpty()) {
                lista.add(host);
            }
        }
        return lista;
    }

    // --- el portapapeles de aqui -------------------------------------------

    /** Solo funciona con la pantalla en primer plano; si no, devuelve "". */
    public static String leerDelSistema(Context c) {
        ClipboardManager cm =
                (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null || !cm.hasPrimaryClip()) {
            return "";
        }
        ClipData clip = cm.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) {
            return "";
        }
        CharSequence texto = clip.getItemAt(0).coerceToText(c);
        return texto == null ? "" : texto.toString();
    }

    public static void escribirEnElSistema(Context c, String texto) {
        ClipboardManager cm =
                (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("Apuntes", texto));
        }
    }

    // --- la PC --------------------------------------------------------------

    static final class Novedad {
        final int n;
        final String texto;
        final String origen;

        Novedad(int n, String texto, String origen) {
            this.n = n;
            this.texto = texto;
            this.origen = origen;
        }
    }

    private static HttpURLConnection abrir(Context c, String url) throws IOException {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        con.setConnectTimeout(6000);
        String clave = Envio.clave(c);
        if (!clave.isEmpty()) {
            con.setRequestProperty("X-Clave", clave);
        }
        return con;
    }

    /**
     * Espera a que en la PC haya algo mas nuevo que `desde`.
     *
     * Devuelve null si se agoto la espera sin novedades, que es lo normal y no
     * es un error: se vuelve a llamar y ya esta. Una peticion parada gasta
     * mucha menos bateria que preguntar cada segundo.
     */
    static Novedad traer(Context c, String host, int desde) throws IOException {
        HttpURLConnection con = abrir(c, "http://" + host
                + "/api/portapapeles?desde=" + desde + "&espera=" + ESPERA);
        try {
            con.setReadTimeout((ESPERA + 10) * 1000);
            int codigo = con.getResponseCode();
            if (codigo == HttpURLConnection.HTTP_NO_CONTENT) {
                return null;
            }
            if (codigo == HttpURLConnection.HTTP_UNAUTHORIZED) {
                throw new IOException("clave incorrecta");
            }
            if (codigo != HttpURLConnection.HTTP_OK) {
                throw new IOException("respondio " + codigo);
            }
            JSONObject o = new JSONObject(leerTodo(con.getInputStream()));
            return new Novedad(o.optInt("n"), o.optString("texto"),
                    o.optString("origen"));
        } catch (org.json.JSONException e) {
            throw new IOException("respuesta inesperada");
        } finally {
            con.disconnect();
        }
    }

    /** Manda el texto a todas las PC configuradas. Basta con que una conteste. */
    public static void enviar(Context c, String texto) throws IOException {
        List<String> hosts = hosts(c);
        if (hosts.isEmpty()) {
            throw new IOException("no hay ninguna PC configurada");
        }
        IOException ultimo = null;
        boolean alguna = false;
        for (String host : hosts) {
            try {
                enviarA(c, host, texto);
                alguna = true;
            } catch (IOException e) {
                ultimo = e;
            }
        }
        if (!alguna) {
            throw ultimo == null ? new IOException("sin respuesta") : ultimo;
        }
    }

    private static void enviarA(Context c, String host, String texto)
            throws IOException {
        byte[] datos = texto.getBytes(StandardCharsets.UTF_8);
        HttpURLConnection con = abrir(c, "http://" + host + "/api/portapapeles");
        try {
            con.setRequestMethod("POST");
            con.setDoOutput(true);
            con.setReadTimeout(15000);
            con.setFixedLengthStreamingMode(datos.length);
            con.setRequestProperty("Content-Type", "text/plain; charset=utf-8");
            try (OutputStream out = con.getOutputStream()) {
                out.write(datos);
            }
            int codigo = con.getResponseCode();
            if (codigo != HttpURLConnection.HTTP_OK) {
                throw new IOException("respondio " + codigo);
            }
        } finally {
            con.disconnect();
        }
    }

    private static String leerTodo(InputStream in) throws IOException {
        try (InputStream cerrable = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = cerrable.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return out.toString("UTF-8");
        }
    }
}
