package com.conexion.apuntes;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Cola de salida con varios destinos.
 *
 * Todo lo compartido se copia primero a una carpeta propia y se anota a qué
 * destinos falta por llegar. Cada intento tacha los que consigue. Así la
 * captura nunca depende de la red, y un apunte puede acabar en la PC de casa,
 * en la segunda PC y en Drive sin mandarlo tres veces a mano.
 */
public final class Envio {

    public static final String PREFS = "conexion";
    public static final String PC1 = "pc1";
    public static final String PC2 = "pc2";
    public static final String DRIVE = "drive";
    public static final String CLAVE_MATERIAS = "materias";
    public static final String CLAVE_PC = "clave";

    /** Se usan mientras no hayamos podido preguntarle a una PC. */
    public static final String[][] MATERIAS_POR_DEFECTO = {
            {"Arquitectura de Computadores", "arqui"},
            {"Cálculo II", "calc"},
            {"Estadística y Probabilidad", "estad"},
            {"Estructuras Discretas", "discretas"},
            {"Modelamiento e Integración de Sistemas", "modelado"},
            {"Sistemas Organizacionales", "sisorg"},
    };

    private Envio() {
    }

    // --- ajustes ----------------------------------------------------------

    public static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static String direccion(Context c, String cual) {
        return prefs(c).getString(cual, "").trim();
    }

    public static void guardarDireccion(Context c, String cual, String valor) {
        String limpio = valor.trim().replaceFirst("^https?://", "").replaceAll("/+$", "");
        if (!limpio.isEmpty() && !limpio.contains(":")) {
            limpio = limpio + ":8787";
        }
        prefs(c).edit().putString(cual, limpio).apply();
    }

    /** La misma para las dos PC: es la que trae escrita conexion.toml. */
    public static String clave(Context c) {
        return prefs(c).getString(CLAVE_PC, "").trim();
    }

    public static void guardarClave(Context c, String valor) {
        prefs(c).edit().putString(CLAVE_PC, valor.trim()).apply();
    }

    public static String nombreDestino(String id) {
        if (PC1.equals(id)) return "PC principal";
        if (PC2.equals(id)) return "PC secundaria";
        return "Google Drive";
    }

    /** Destinos configurados ahora mismo. Si no hay ninguno, no hay envío. */
    public static List<String> destinos(Context c) {
        List<String> lista = new ArrayList<>();
        if (!direccion(c, PC1).isEmpty()) lista.add(PC1);
        if (!direccion(c, PC2).isEmpty()) lista.add(PC2);
        if (Drive.autorizado(c)) lista.add(DRIVE);
        return lista;
    }

    // --- cola -------------------------------------------------------------

    static File cola(Context c) {
        File f = new File(c.getFilesDir(), "cola");
        f.mkdirs();
        return f;
    }

    static File[] fichas(Context c) {
        File[] f = cola(c).listFiles((dir, nombre) -> nombre.endsWith(".json"));
        return f == null ? new File[0] : f;
    }

    public static int pendientes(Context c) {
        return fichas(c).length;
    }

    /** Cuántos envíos quedan por hacer, sumando todos los destinos. */
    public static int entregasPendientes(Context c) {
        int total = 0;
        for (File ficha : fichas(c)) {
            try {
                total += leerFicha(ficha).getJSONArray("pendientes").length();
            } catch (Exception ignorada) {
                total += 1;
            }
        }
        return total;
    }

    static String nombreDe(Context c, Uri uri) {
        String nombre = null;
        try (Cursor cur = c.getContentResolver().query(uri, null, null, null, null)) {
            if (cur != null && cur.moveToFirst()) {
                int col = cur.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (col >= 0) {
                    nombre = cur.getString(col);
                }
            }
        } catch (Exception ignorada) {
            // Algunos proveedores no soportan query(); seguimos con el plan B.
        }
        if (nombre == null || nombre.trim().isEmpty()) {
            String ext = extensionDe(c.getContentResolver().getType(uri));
            nombre = "Nota " + new SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.US)
                    .format(new Date()) + ext;
        }
        return nombre.replace('/', '-').replace('\\', '-');
    }

    private static String extensionDe(String mime) {
        if (mime == null) return ".bin";
        if (mime.contains("pdf")) return ".pdf";
        if (mime.startsWith("image/")) return "." + mime.substring(6).split("\\+")[0];
        if (mime.startsWith("text/")) return ".txt";
        return ".bin";
    }

    private static JSONObject leerFicha(File ficha) throws IOException {
        try (InputStream in = new FileInputStream(ficha)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return new JSONObject(out.toString("UTF-8"));
        } catch (org.json.JSONException e) {
            throw new IOException("ficha ilegible");
        }
    }

    private static void escribirFicha(File ficha, JSONObject datos) throws IOException {
        try (OutputStream out = new FileOutputStream(ficha)) {
            out.write(datos.toString().getBytes(StandardCharsets.UTF_8));
        }
    }

    /** Copia lo compartido y anota a qué destinos tiene que llegar. */
    static void encolar(Context c, Uri uri, String materiaCorta) throws IOException {
        List<String> destinos = destinos(c);
        if (destinos.isEmpty()) {
            throw new IOException("No hay ningún destino configurado todavía");
        }
        String id = System.currentTimeMillis() + "-" + Math.abs(uri.hashCode() % 100000);
        File datos = new File(cola(c), id + ".dat");
        try (InputStream in = c.getContentResolver().openInputStream(uri);
             OutputStream out = new FileOutputStream(datos)) {
            if (in == null) {
                throw new IOException("No se pudo leer lo compartido");
            }
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
        }

        JSONObject ficha = new JSONObject();
        try {
            ficha.put("archivo", datos.getName());
            ficha.put("nombre", nombreDe(c, uri));
            ficha.put("materia", materiaCorta == null ? "" : materiaCorta);
            ficha.put("pendientes", new JSONArray(destinos));
        } catch (org.json.JSONException e) {
            throw new IOException("No pude anotar el envío");
        }
        escribirFicha(new File(cola(c), id + ".json"), ficha);
    }

    // --- envio ------------------------------------------------------------

    public static final class Resultado {
        public int completados;
        public int entregas;
        public int pendientes;
        public String ultimoError;
        /** Nombres de destino, para poder decir exactamente adonde llego y adonde no. */
        public final java.util.LinkedHashSet<String> entregados = new java.util.LinkedHashSet<>();
        public final java.util.LinkedHashSet<String> falta = new java.util.LinkedHashSet<>();

        private static String lista(java.util.Collection<String> nombres) {
            return android.text.TextUtils.join(", ", nombres);
        }

        public String resumen() {
            if (entregados.isEmpty() && falta.isEmpty()) {
                return "Nada pendiente.";
            }
            if (falta.isEmpty()) {
                return "Enviado a " + lista(entregados) + ".";
            }
            if (entregados.isEmpty()) {
                return "NO enviado. En cola para " + lista(falta) + "."
                        + (ultimoError != null ? "\n" + ultimoError : "");
            }
            return "Enviado a " + lista(entregados) + ".\nFalta " + lista(falta)
                    + ": queda en cola.";
        }
    }

    /** Intenta llevar todo lo pendiente a todos sus destinos. */
    public static Resultado enviarPendientes(Context c) {
        Resultado r = new Resultado();
        for (File ficha : fichas(c)) {
            JSONObject datos;
            try {
                datos = leerFicha(ficha);
            } catch (IOException e) {
                ficha.delete();
                continue;
            }
            File archivo = new File(cola(c), datos.optString("archivo"));
            if (!archivo.isFile()) {
                ficha.delete();
                continue;
            }
            String nombre = datos.optString("nombre", archivo.getName());
            String materia = datos.optString("materia", "");

            JSONArray quedan = datos.optJSONArray("pendientes");
            JSONArray siguen = new JSONArray();
            for (int i = 0; quedan != null && i < quedan.length(); i++) {
                String destino = quedan.optString(i);
                try {
                    entregar(c, destino, archivo, nombre, materia);
                    r.entregas++;
                    r.entregados.add(nombreDestino(destino));
                } catch (IOException e) {
                    siguen.put(destino);
                    r.falta.add(nombreDestino(destino));
                    r.ultimoError = nombreDestino(destino) + ": " + e.getMessage();
                }
            }

            if (siguen.length() == 0) {
                archivo.delete();
                ficha.delete();
                r.completados++;
            } else {
                try {
                    datos.put("pendientes", siguen);
                    escribirFicha(ficha, datos);
                } catch (Exception ignorada) {
                    // si no podemos reescribir la ficha, se reintenta entera
                }
                r.pendientes += siguen.length();
            }
        }
        return r;
    }

    private static void entregar(Context c, String destino, File archivo,
                                 String nombre, String materia) throws IOException {
        if (DRIVE.equals(destino)) {
            Drive.subir(c, archivo, nombre, materia);
            return;
        }
        String host = direccion(c, destino);
        if (host.isEmpty()) {
            throw new IOException("sin dirección configurada");
        }
        subirAPc(c, host, archivo, nombre, materia);
    }

    private static void subirAPc(Context c, String host, File archivo, String nombre,
                                 String materia) throws IOException {
        HttpURLConnection con =
                (HttpURLConnection) new URL("http://" + host + "/api/subir").openConnection();
        try {
            con.setRequestMethod("POST");
            ponerClave(c, con);
            con.setDoOutput(true);
            con.setConnectTimeout(6000);
            con.setReadTimeout(60000);
            con.setFixedLengthStreamingMode(archivo.length());
            con.setRequestProperty("X-Nombre", codificar(nombre));
            con.setRequestProperty("X-Materia", codificar(materia));
            try (InputStream in = new FileInputStream(archivo);
                 OutputStream out = con.getOutputStream()) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
            }
            if (con.getResponseCode() != 200) {
                throw new IOException("respondió " + con.getResponseCode());
            }
        } finally {
            con.disconnect();
        }
    }

    static String codificar(String s) {
        try {
            // URLEncoder usa '+' para el espacio; el servidor espera %20.
            return URLEncoder.encode(s, "UTF-8").replace("+", "%20");
        } catch (Exception e) {
            return "";
        }
    }

    // --- consultas a una PC ------------------------------------------------

    /** Si la PC tiene clave, sin esta cabecera responde 401 y no deja subir. */
    private static void ponerClave(Context c, HttpURLConnection con) {
        String clave = clave(c);
        if (!clave.isEmpty()) {
            con.setRequestProperty("X-Clave", clave);
        }
    }

    private static String pedir(Context c, String host, String ruta) throws IOException {
        if (host.isEmpty()) {
            throw new IOException("falta la dirección");
        }
        HttpURLConnection con =
                (HttpURLConnection) new URL("http://" + host + ruta).openConnection();
        try {
            ponerClave(c, con);
            con.setConnectTimeout(5000);
            con.setReadTimeout(10000);
            if (con.getResponseCode() != 200) {
                throw new IOException("respondió " + con.getResponseCode());
            }
            try (InputStream in = con.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
                return out.toString("UTF-8");
            }
        } finally {
            con.disconnect();
        }
    }

    /** Comprueba una PC y devuelve cuántos apuntes tiene indexados. */
    public static int comprobar(Context c, String cual) throws IOException {
        try {
            return new JSONObject(pedir(c, direccion(c, cual), "/api/estado")).getInt("total");
        } catch (org.json.JSONException e) {
            throw new IOException("respuesta inesperada");
        }
    }

    /** Materias: se preguntan a la PC que conteste; si ninguna, las guardadas. */
    public static List<String[]> materias(Context c) {
        List<String[]> lista = new ArrayList<>();
        for (String pc : new String[]{PC1, PC2}) {
            try {
                String json = pedir(c, direccion(c, pc), "/api/materias");
                JSONArray arr = new JSONArray(json);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    lista.add(new String[]{o.getString("nombre"), o.getString("corto")});
                }
                if (!lista.isEmpty()) {
                    prefs(c).edit().putString(CLAVE_MATERIAS, json).apply();
                    return lista;
                }
            } catch (Exception sinRed) {
                // Esa PC no esta; probamos con la siguiente.
            }
        }
        try {
            JSONArray arr = new JSONArray(prefs(c).getString(CLAVE_MATERIAS, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                lista.add(new String[]{o.getString("nombre"), o.getString("corto")});
            }
        } catch (Exception ignorada) {
            // Ni eso: quedan las de fabrica.
        }
        if (lista.isEmpty()) {
            lista.addAll(Arrays.asList(MATERIAS_POR_DEFECTO));
        }
        return lista;
    }
}
