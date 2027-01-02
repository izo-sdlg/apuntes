package com.conexion.apuntes;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import com.conexion.apuntes.datos.BaseDatosApuntes;
import com.conexion.apuntes.datos.EstadoSync;
import com.conexion.apuntes.datos.GestorMaterias;
import com.conexion.apuntes.datos.RegistroCuaderno;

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
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Cola de salida con varios destinos (`pc1`, `pc2`, `drive`).
 *
 * Soporta tanto el envío clásico de archivos compartidos (`encolar`) como el
 * envío de lotes de cuadernos por `doc_id` (`encolarCuaderno`) con roles
 * `xopp`, `pdf` y `bgpdf` para actualización sin duplicados en PC (`X-Doc-Id`,
 * `X-Rol`, `X-Modificado`) y en Google Drive (`PATCH` in-place por `fileId`).
 */
public final class Envio {

    public static final String PREFS = "conexion";
    public static final String PC1 = "pc1";
    public static final String PC2 = "pc2";
    public static final String DRIVE = "drive";
    public static final String CLAVE_MATERIAS = "materias";
    public static final String CLAVE_PC = "clave";

    public static final String ROL_XOPP = "xopp";
    public static final String ROL_PDF = "pdf";
    public static final String ROL_BGPDF = "bgpdf";
    public static final String ROL_AUDIO = "audio";

    /** Protege mutaciones de archivos en `files/cola/` frente a accesos concurrentes. */
    private static final Object LOCK_COLA = new Object();
    /** Serializa `enviarPendientes` para evitar subidas duplicadas simultáneas. */
    private static final Object LOCK_ENVIO = new Object();
    /** Nombre de ficha actualmente en tránsito de red (no borrar mientras se lee su `.dat`). */
    private static volatile String fichaEnCurso = null;
    /** Observadores ligeros notificados al encolar o entregar lotes (p. ej. BibliotecaViewModel). */
    private static final CopyOnWriteArrayList<Runnable> OBSERVADORES_COLA = new CopyOnWriteArrayList<>();

    public static void registrarObservadorCola(Runnable observador) {
        if (observador != null && !OBSERVADORES_COLA.contains(observador)) {
            OBSERVADORES_COLA.add(observador);
        }
    }

    public static void quitarObservadorCola(Runnable observador) {
        if (observador != null) {
            OBSERVADORES_COLA.remove(observador);
        }
    }

    private static void notificarObservadoresCola() {
        for (Runnable r : OBSERVADORES_COLA) {
            try {
                r.run();
            } catch (Throwable ignorada) {
                // Un observador defectuoso no debe interrumpir el envío.
            }
        }
    }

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
        if (f == null) return new File[0];
        // Orden determinista: bgpdf antes que xopp y pdf cuando comparten lote.
        Arrays.sort(f, (a, b) -> a.getName().compareTo(b.getName()));
        return f;
    }

    public static int pendientes(Context c) {
        return fichas(c).length;
    }

    /** Cuántos envíos quedan por hacer, sumando todos los destinos. */
    public static int entregasPendientes(Context c) {
        synchronized (LOCK_COLA) {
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
    }

    /** Cuántas entregas siguen pendientes en cola para un `doc_id` concreto. */
    public static int pendientesDeDoc(Context c, String docId) {
        if (docId == null || docId.trim().isEmpty()) return 0;
        synchronized (LOCK_COLA) {
            int total = 0;
            for (File ficha : fichas(c)) {
                try {
                    JSONObject d = leerFicha(ficha);
                    if (docId.equals(d.optString("doc_id"))) {
                        JSONArray p = d.optJSONArray("pendientes");
                        total += (p != null ? p.length() : 0);
                    }
                } catch (Exception ignorada) {
                    // Ignorar fichas ilegibles en consulta de estado.
                }
            }
            return total;
        }
    }

    /** Conjunto exacto de destinos (`pc1`, `pc2`, `drive`) aún pendientes en cola para un `doc_id`. */
    public static Set<String> destinosPendientesDeDoc(Context c, String docId) {
        Set<String> destinos = new HashSet<>();
        if (docId == null || docId.trim().isEmpty()) return destinos;
        synchronized (LOCK_COLA) {
            for (File ficha : fichas(c)) {
                try {
                    JSONObject d = leerFicha(ficha);
                    if (docId.equals(d.optString("doc_id"))) {
                        JSONArray p = d.optJSONArray("pendientes");
                        for (int i = 0; p != null && i < p.length(); i++) {
                            String dest = p.optString(i, "").trim();
                            if (!dest.isEmpty()) {
                                destinos.add(dest);
                            }
                        }
                    }
                } catch (Exception ignorada) {
                    // Ignorar fichas ilegibles en consulta de estado.
                }
            }
        }
        return destinos;
    }

    /**
     * Tras reconectar Google Drive, asegura que cualquier ficha encolada mientras Drive estuvo
     * desconectado/caducado (y que todavía no se haya entregado a Drive) incluya el destino `drive`.
     */
    public static int agregarDriveAPendientesSiFalta(Context c) {
        if (!Drive.autorizado(c)) return 0;
        int actualizadas = 0;
        synchronized (LOCK_COLA) {
            String enCurso = fichaEnCurso;
            for (File ficha : fichas(c)) {
                if (enCurso != null && enCurso.equals(ficha.getName())) {
                    continue;
                }
                try {
                    JSONObject d = leerFicha(ficha);
                    if (d.optBoolean("drive_entregado", false)) {
                        continue;
                    }
                    JSONArray p = d.optJSONArray("pendientes");
                    if (p == null) {
                        p = new JSONArray();
                    }
                    boolean yaTieneDrive = false;
                    for (int i = 0; i < p.length(); i++) {
                        if (DRIVE.equals(p.optString(i))) {
                            yaTieneDrive = true;
                            break;
                        }
                    }
                    if (!yaTieneDrive) {
                        p.put(DRIVE);
                        d.put("pendientes", p);
                        escribirFicha(ficha, d);
                        actualizadas++;
                    }
                } catch (Exception ignorada) {
                    // Continuar con el resto de fichas.
                }
            }
        }
        if (actualizadas > 0) {
            notificarObservadoresCola();
        }
        return actualizadas;
    }

    /** Cuántas entregas siguen pendientes en cola para un destino concreto (`pc1`, `pc2`, `drive`). */
    public static int pendientesPorDestino(Context c, String destino) {
        if (destino == null || destino.trim().isEmpty()) return 0;
        synchronized (LOCK_COLA) {
            int total = 0;
            for (File ficha : fichas(c)) {
                try {
                    JSONArray p = leerFicha(ficha).optJSONArray("pendientes");
                    for (int i = 0; p != null && i < p.length(); i++) {
                        if (destino.equals(p.optString(i))) {
                            total++;
                            break;
                        }
                    }
                } catch (Exception ignorada) {
                    // Ignorar fichas ilegibles en consulta de estado.
                }
            }
            return total;
        }
    }

    /**
     * Cancela y borra de la cola local cualquier entrega pendiente del cuaderno [docId]
     * (evita que un cuaderno recién eliminado vuelva a subirse a PC o Drive).
     */
    public static int cancelarPendientesDeDoc(Context c, String docId) {
        if (docId == null || docId.trim().isEmpty()) return 0;
        String objetivo = docId.trim();
        int borradas = 0;
        synchronized (LOCK_COLA) {
            for (File ficha : fichas(c)) {
                if (ficha.getName().equals(fichaEnCurso)) continue;
                try {
                    JSONObject datos = leerFicha(ficha);
                    if (objetivo.equals(datos.optString("doc_id", "").trim())) {
                        String nombreDat = datos.optString("archivo", "");
                        if (!nombreDat.isEmpty()) {
                            new File(cola(c), nombreDat).delete();
                        }
                        if (ficha.delete()) {
                            borradas++;
                        }
                    }
                } catch (Exception ignorada) {
                    // Ignorar fichas corruptas.
                }
            }
        }
        if (borradas > 0) {
            notificarObservadoresCola();
        }
        return borradas;
    }

    public static String nombreDe(Context c, Uri uri) {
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

    private static void copiarArchivo(File origen, File destino) throws IOException {
        try (InputStream in = new FileInputStream(origen);
             OutputStream out = new FileOutputStream(destino)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
        }
    }

    /** Copia lo compartido y anota a qué destinos tiene que llegar. */
    public static void encolar(Context c, Uri uri, String materiaCorta) throws IOException {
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
        synchronized (LOCK_COLA) {
            escribirFicha(new File(cola(c), id + ".json"), ficha);
        }
    }

    /**
     * Encola un lote completo de un cuaderno (`.xopp`, `.pdf` y opcional `.xopp.bg.pdf`)
     * etiquetado con `doc_id`, `rol` y `modificado` para actualización en sitio sin duplicados
     * tanto en PC (`X-Doc-Id`, `X-Rol`, `X-Modificado`) como en Google Drive (`PATCH`).
     *
     * Si ya había una versión anterior del mismo `(doc_id, rol)` pendiente en cola,
     * se reemplaza en sitio para evitar envíos redundantes.
     *
     * @return cantidad de artefactos encolados (1 a 3).
     */
    public static int encolarCuaderno(
            Context c,
            String docId,
            String nombreBase,
            String materiaCorta,
            String modificadoIso,
            File archivoXopp,
            File archivoPdf,
            File archivoBgPdf
    ) throws IOException {
        List<String> destinos = destinos(c);
        if (destinos.isEmpty()) {
            throw new IOException("No hay ningún destino configurado todavía");
        }
        if (docId == null || docId.trim().isEmpty()) {
            throw new IOException("Falta doc_id para encolar el cuaderno");
        }
        String baseLimpia = limpiarNombreBase(nombreBase);
        String fechaIso = (modificadoIso == null || modificadoIso.trim().isEmpty())
                ? ahoraIsoUtc()
                : modificadoIso.trim();
        String materia = materiaCorta == null ? "" : materiaCorta.trim();

        int encolados = 0;
        long sello = System.currentTimeMillis();
        // Orden de envío: 1) bgpdf, 2) xopp, 3) pdf (así bg.pdf ya está junto al .xopp al llegar)
        if (archivoBgPdf != null && archivoBgPdf.isFile()) {
            encolarArtefactoCuaderno(c, docId, ROL_BGPDF, baseLimpia,
                    baseLimpia + ".xopp.bg.pdf", materia, fechaIso, archivoBgPdf,
                    destinos, sello + "-1-" + docId + "-bgpdf");
            encolados++;
        }
        if (archivoXopp != null && archivoXopp.isFile()) {
            encolarArtefactoCuaderno(c, docId, ROL_XOPP, baseLimpia,
                    baseLimpia + ".xopp", materia, fechaIso, archivoXopp,
                    destinos, sello + "-2-" + docId + "-xopp");
            encolados++;
        }
        if (archivoPdf != null && archivoPdf.isFile()) {
            encolarArtefactoCuaderno(c, docId, ROL_PDF, baseLimpia,
                    baseLimpia + ".pdf", materia, fechaIso, archivoPdf,
                    destinos, sello + "-3-" + docId + "-pdf");
            encolados++;
        }

        if (encolados == 0) {
            throw new IOException("No se proporcionó ningún archivo válido del cuaderno");
        }

        try {
            BaseDatosApuntes.Companion.obtener(c)
                    .actualizarEstadoSync(docId, EstadoSync.EN_COLA, null);
        } catch (Exception ignorada) {
            // Si la BD no tiene aún el doc_id (p. ej. prueba directa), no bloqueamos la cola.
        }
        notificarObservadoresCola();
        return encolados;
    }

    private static String claveAudioSubido(String docId, String nombreAudio, long bytes) {
        return "audio_subido_" + docId + "_" + nombreAudio + "_" + bytes;
    }

    /** Indica si este clip `.m4a` exacto ya fue entregado con éxito a Drive (`F5.A11`). */
    public static boolean yaFueSubidoAudio(Context c, String docId, String nombreAudio, long bytes) {
        if (c == null || docId == null || docId.trim().isEmpty()
                || nombreAudio == null || nombreAudio.trim().isEmpty() || bytes <= 0L) {
            return false;
        }
        return prefs(c).getBoolean(claveAudioSubido(docId, nombreAudio.trim(), bytes), false);
    }

    /** Indica si ya existe una ficha pendiente en cola local para este clip `.m4a` (`F5.A11`). */
    public static boolean tieneAudioPendienteEnCola(Context c, String docId, String nombreAudio) {
        if (c == null || docId == null || docId.trim().isEmpty()
                || nombreAudio == null || nombreAudio.trim().isEmpty()) {
            return false;
        }
        String rolEsperado = ROL_AUDIO + ":" + nombreAudio.trim();
        synchronized (LOCK_COLA) {
            for (File ficha : fichas(c)) {
                try {
                    JSONObject d = leerFicha(ficha);
                    if (docId.equals(d.optString("doc_id")) && rolEsperado.equals(d.optString("rol"))) {
                        return true;
                    }
                } catch (Exception ignorada) {
                    // Ignorar ficha ilegible.
                }
            }
        }
        return false;
    }

    /** Limpia marcas previas de audio ya subido para forzar re-subida si falta en Drive (`F5.A11`). */
    public static void limpiarMarcaAudioSubido(Context c, String docId, String nombreAudio) {
        if (c == null || docId == null || docId.trim().isEmpty()
                || nombreAudio == null || nombreAudio.trim().isEmpty()) {
            return;
        }
        String prefijo = "audio_subido_" + docId + "_" + nombreAudio.trim() + "_";
        SharedPreferences p = prefs(c);
        SharedPreferences.Editor ed = p.edit();
        boolean cambio = false;
        for (String k : p.getAll().keySet()) {
            if (k.startsWith(prefijo)) {
                ed.remove(k);
                cambio = true;
            }
        }
        if (cambio) {
            ed.apply();
        }
    }

    /**
     * Encola los archivos de audio (`.m4a`, etc.) referenciados por el cuaderno [docId] que aún
     * no han sido entregados a los destinos configurados (`F5.A10`). Se envían después del `.xopp`
     * preservando exactamente su nombre de archivo original (`fn` de Xournal++ 1.3.8).
     */
    public static int encolarAudiosCuaderno(
            Context c,
            String docId,
            String nombreBase,
            String materiaCorta,
            String modificadoIso,
            List<File> archivosAudio
    ) throws IOException {
        return encolarAudiosCuaderno(
                c, docId, nombreBase, materiaCorta, modificadoIso, archivosAudio, false);
    }

    public static int encolarAudiosCuaderno(
            Context c,
            String docId,
            String nombreBase,
            String materiaCorta,
            String modificadoIso,
            List<File> archivosAudio,
            boolean forzarReenvio
    ) throws IOException {
        if (archivosAudio == null || archivosAudio.isEmpty()) return 0;
        List<String> destinos = destinos(c);
        if (destinos.isEmpty() || docId == null || docId.trim().isEmpty()) return 0;

        String baseLimpia = limpiarNombreBase(nombreBase);
        String fechaIso = (modificadoIso == null || modificadoIso.trim().isEmpty())
                ? ahoraIsoUtc()
                : modificadoIso.trim();
        String materia = materiaCorta == null ? "" : materiaCorta.trim();
        SharedPreferences p = prefs(c);

        int encolados = 0;
        long sello = System.currentTimeMillis();
        for (File audio : archivosAudio) {
            if (audio == null || !audio.isFile() || audio.length() <= 0L) continue;
            String nombreAudio = audio.getName().trim();
            if (nombreAudio.isEmpty()) continue;
            if (!forzarReenvio && p.getBoolean(claveAudioSubido(docId, nombreAudio, audio.length()), false)) {
                continue;
            }
            if (forzarReenvio) {
                limpiarMarcaAudioSubido(c, docId, nombreAudio);
            }
            String rolAudio = ROL_AUDIO + ":" + nombreAudio;
            String sufijoId = nombreAudio.replaceAll("[^a-zA-Z0-9._-]", "_");
            encolarArtefactoCuaderno(
                    c,
                    docId,
                    rolAudio,
                    baseLimpia,
                    nombreAudio,
                    materia,
                    fechaIso,
                    audio,
                    destinos,
                    sello + "-4-" + docId + "-audio-" + sufijoId);
            encolados++;
        }
        if (encolados > 0) {
            notificarObservadoresCola();
        }
        return encolados;
    }

    private static void encolarArtefactoCuaderno(
            Context c,
            String docId,
            String rol,
            String titulo,
            String nombreArchivo,
            String materia,
            String modificadoIso,
            File origen,
            List<String> destinos,
            String idFicha
    ) throws IOException {
        synchronized (LOCK_COLA) {
            // Reemplazar ficha previa pendiente del mismo (doc_id, rol) si no está en tránsito ahora
            String enCurso = fichaEnCurso;
            for (File vieja : fichas(c)) {
                if (enCurso != null && enCurso.equals(vieja.getName())) {
                    continue;
                }
                try {
                    JSONObject d = leerFicha(vieja);
                    if (docId.equals(d.optString("doc_id")) && rol.equals(d.optString("rol"))) {
                        File viejoDat = new File(cola(c), d.optString("archivo"));
                        viejoDat.delete();
                        vieja.delete();
                    }
                } catch (Exception ignorada) {
                    // Ficha ilegible: se limpiará en el siguiente envío.
                }
            }

            File datos = new File(cola(c), idFicha + ".dat");
            copiarArchivo(origen, datos);

            JSONObject ficha = new JSONObject();
            try {
                ficha.put("archivo", datos.getName());
                ficha.put("nombre", nombreArchivo);
                ficha.put("titulo", titulo);
                ficha.put("materia", materia);
                ficha.put("doc_id", docId);
                ficha.put("rol", rol);
                ficha.put("modificado", modificadoIso);
                ficha.put("pendientes", new JSONArray(destinos));
            } catch (org.json.JSONException e) {
                datos.delete();
                throw new IOException("No pude anotar el lote del cuaderno");
            }
            escribirFicha(new File(cola(c), idFicha + ".json"), ficha);
        }
    }

    static String limpiarNombreBase(String nombreBase) {
        String s = nombreBase == null ? "" : nombreBase.trim();
        s = s.replaceAll("[<>:\"/\\\\|?*\\x00-\\x1F]", " ")
                .replaceAll("\\s{2,}", " ")
                .trim();
        String lower = s.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".xopp.bg.pdf")) s = s.substring(0, s.length() - 12);
        else if (lower.endsWith(".xopp")) s = s.substring(0, s.length() - 5);
        else if (lower.endsWith(".pdf")) s = s.substring(0, s.length() - 4);
        s = s.replaceAll("^[. ]+|[. ]+$", "");
        if (s.isEmpty()) {
            s = "Nota " + new SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.US).format(new Date());
        }
        return s.length() > 90 ? s.substring(0, 90).trim() : s;
    }

    public static String ahoraIsoUtc() {
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
        return sdf.format(new Date());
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

    /** Intenta llevar todo lo pendiente a todos sus destinos (serializado para evitar duplicados). */
    public static Resultado enviarPendientes(Context c) {
        synchronized (LOCK_ENVIO) {
            Resultado r = new Resultado();
            Set<String> docsTocados = new HashSet<>();
            Set<String> docsEntregadosADrive = new HashSet<>();
            Set<String> pcsInalcanzables = new HashSet<>();

            File[] listaFichas;
            synchronized (LOCK_COLA) {
                listaFichas = fichas(c);
            }

            // Priorizar fichas que todavía tienen pendiente `drive` (subida rápida en cualquier red)
            // delante de fichas antiguas que solo tienen destinos LAN pendientes.
            List<File> ordenadas = new ArrayList<>(Arrays.asList(listaFichas));
            ordenadas.sort((a, b) -> {
                boolean aDrive = fichaTieneDestinoPendiente(a, DRIVE);
                boolean bDrive = fichaTieneDestinoPendiente(b, DRIVE);
                if (aDrive != bDrive) return aDrive ? -1 : 1;
                return a.getName().compareTo(b.getName());
            });

            for (File ficha : ordenadas) {
                JSONObject datos;
                File archivo;
                synchronized (LOCK_COLA) {
                    if (!ficha.isFile()) continue;
                    try {
                        datos = leerFicha(ficha);
                    } catch (IOException e) {
                        ficha.delete();
                        continue;
                    }
                    archivo = new File(cola(c), datos.optString("archivo"));
                    if (!archivo.isFile()) {
                        ficha.delete();
                        continue;
                    }
                    fichaEnCurso = ficha.getName();
                }

                try {
                    String nombre = datos.optString("nombre", archivo.getName());
                    String titulo = datos.optString("titulo", "");
                    String materia = datos.optString("materia", "");
                    String docId = datos.optString("doc_id", "");
                    String rol = datos.optString("rol", "");
                    String modificado = datos.optString("modificado", "");
                    if (!docId.isEmpty()) {
                        docsTocados.add(docId);
                    }

                    // Ordenar destinos de la ficha: intentar DRIVE primero, luego PCs locales.
                    JSONArray quedan = datos.optJSONArray("pendientes");
                    List<String> destinosOrdenados = new ArrayList<>();
                    if (quedan != null) {
                        for (int i = 0; i < quedan.length(); i++) {
                            String d = quedan.optString(i);
                            if (DRIVE.equals(d)) destinosOrdenados.add(d);
                        }
                        for (int i = 0; i < quedan.length(); i++) {
                            String d = quedan.optString(i);
                            if (!DRIVE.equals(d) && !d.isEmpty()) destinosOrdenados.add(d);
                        }
                    }

                    JSONArray siguen = new JSONArray();
                    boolean driveEntregadoEnEstaFicha = datos.optBoolean("drive_entregado", false);
                    for (String destino : destinosOrdenados) {
                        if (!DRIVE.equals(destino) && pcsInalcanzables.contains(destino)) {
                            siguen.put(destino);
                            r.falta.add(nombreDestino(destino));
                            continue;
                        }
                        try {
                            entregar(c, destino, archivo, nombre, materia, docId, rol, titulo, modificado);
                            r.entregas++;
                            r.entregados.add(nombreDestino(destino));
                            try {
                                android.util.Log.i("ApuntesDrive", "Entregado " + nombre + " (" + rol + ", " + archivo.length() + " B) -> " + destino);
                            } catch (Throwable ignorada) {
                            }
                            if (DRIVE.equals(destino)) {
                                driveEntregadoEnEstaFicha = true;
                                if (!docId.isEmpty()) {
                                    docsEntregadosADrive.add(docId);
                                }
                            }
                        } catch (IOException e) {
                            try {
                                android.util.Log.w("ApuntesDrive", "Fallo entrega " + nombre + " (" + rol + ") -> " + destino + ": " + e.getMessage());
                            } catch (Throwable ignorada) {
                            }
                            if (!DRIVE.equals(destino)) {
                                // Cortocircuito: si la PC local no responde en esta red, no repetir
                                // el timeout por cada archivo pendiente del mismo barrido.
                                pcsInalcanzables.add(destino);
                            }
                            siguen.put(destino);
                            r.falta.add(nombreDestino(destino));
                            r.ultimoError = nombreDestino(destino) + ": " + e.getMessage();
                        }
                    }

                    // Si Google Drive ya recibió esta ficha (`drive_entregado == true`) y solo quedan
                    // PCs locales inalcanzables (otra red), dar la ficha por completada y limpiar cola:
                    // Google Drive para escritorio + ArchivadorBandejas ya entregan el archivo a las PCs.
                    boolean soloFaltanPcsTrasDrive = driveEntregadoEnEstaFicha && siguen.length() > 0;
                    if (soloFaltanPcsTrasDrive) {
                        for (int i = 0; i < siguen.length(); i++) {
                            if (DRIVE.equals(siguen.optString(i))) {
                                soloFaltanPcsTrasDrive = false;
                                break;
                            }
                        }
                    }

                    synchronized (LOCK_COLA) {
                        if (siguen.length() == 0 || soloFaltanPcsTrasDrive) {
                            long tamanoEntregado = archivo.length();
                            archivo.delete();
                            ficha.delete();
                            r.completados++;
                            if (!docId.isEmpty() && rol.startsWith(ROL_AUDIO + ":") && tamanoEntregado > 0L) {
                                prefs(c).edit()
                                        .putBoolean(claveAudioSubido(docId, nombre, tamanoEntregado), true)
                                        .apply();
                            }
                            if (soloFaltanPcsTrasDrive) {
                                // Si Drive completó la entrega, no reportar PCs fuera de red como fallo bloqueante.
                                r.falta.remove(nombreDestino(PC1));
                                r.falta.remove(nombreDestino(PC2));
                            }
                        } else {
                            try {
                                datos.put("pendientes", siguen);
                                if (driveEntregadoEnEstaFicha) {
                                    datos.put("drive_entregado", true);
                                }
                                escribirFicha(ficha, datos);
                            } catch (Exception ignorada) {
                                // si no podemos reescribir la ficha, se reintenta entera
                            }
                            r.pendientes += siguen.length();
                        }
                    }
                } finally {
                    fichaEnCurso = null;
                }
            }

            // Actualizar estado en BaseDatosApuntes:
            // - Si no quedan destinos pendientes -> SINCRONIZADO.
            // - Si Drive ya entregó todo el cuaderno -> SINCRONIZADO.
            // - En otro caso -> EN_COLA.
            boolean driveAutorizado = Drive.autorizado(c);
            for (String docId : docsTocados) {
                try {
                    Set<String> pendDoc = destinosPendientesDeDoc(c, docId);
                    boolean sincronizadoPorDrive = driveAutorizado
                            && !pendDoc.contains(DRIVE)
                            && (docsEntregadosADrive.contains(docId) || tieneDriveIdEnCatalogo(c, docId));
                    String nuevoEstado = (pendDoc.isEmpty() || sincronizadoPorDrive)
                            ? EstadoSync.SINCRONIZADO
                            : EstadoSync.EN_COLA;
                    BaseDatosApuntes.Companion.obtener(c)
                            .actualizarEstadoSync(docId, nuevoEstado, null);
                } catch (Exception ignorada) {
                    // Sin impacto sobre el resultado del envío.
                }
            }
            if (!docsTocados.isEmpty() || r.entregas > 0 || r.completados > 0) {
                notificarObservadoresCola();
            }
            return r;
        }
    }

    private static boolean fichaTieneDestinoPendiente(File ficha, String destino) {
        try {
            JSONArray p = leerFicha(ficha).optJSONArray("pendientes");
            for (int i = 0; p != null && i < p.length(); i++) {
                if (destino.equals(p.optString(i))) return true;
            }
        } catch (Exception ignorada) {
            // Ficha ilegible
        }
        return false;
    }

    private static boolean tieneDriveIdEnCatalogo(Context c, String docId) {
        try {
            RegistroCuaderno reg = BaseDatosApuntes.Companion.obtener(c).obtener(docId);
            if (reg != null && (!reg.getDriveXoppId().isEmpty() || !reg.getDrivePdfId().isEmpty())) {
                return true;
            }
        } catch (Exception ignorada) {
            // Respaldo en SharedPreferences
        }
        return !Drive.fileIdGuardado(c, docId, ROL_XOPP).isEmpty()
                || !Drive.fileIdGuardado(c, docId, ROL_PDF).isEmpty();
    }

    private static void entregar(
            Context c,
            String destino,
            File archivo,
            String nombre,
            String materia,
            String docId,
            String rol,
            String titulo,
            String modificado
    ) throws IOException {
        if (DRIVE.equals(destino)) {
            if (docId != null && !docId.isEmpty() && rol != null && !rol.isEmpty()) {
                String existente = leerDriveIdDeCatalogo(c, docId, rol);
                String nuevoId = Drive.subirOActualizar(
                        c, archivo, nombre, materia, docId, rol, titulo, modificado, existente);
                guardarDriveIdEnCatalogo(c, docId, rol, nuevoId);
            } else {
                Drive.subir(c, archivo, nombre, materia);
            }
            return;
        }
        String host = direccion(c, destino);
        if (host.isEmpty()) {
            throw new IOException("sin dirección configurada");
        }
        subirAPc(c, host, archivo, nombre, materia, docId, rol, modificado, titulo);
    }

    private static String leerDriveIdDeCatalogo(Context c, String docId, String rol) {
        try {
            RegistroCuaderno reg = BaseDatosApuntes.Companion.obtener(c).obtener(docId);
            if (reg != null) {
                if (ROL_XOPP.equals(rol) && !reg.getDriveXoppId().isEmpty()) return reg.getDriveXoppId();
                if (ROL_PDF.equals(rol) && !reg.getDrivePdfId().isEmpty()) return reg.getDrivePdfId();
                if (ROL_BGPDF.equals(rol) && !reg.getDriveBgId().isEmpty()) return reg.getDriveBgId();
            }
        } catch (Exception ignorada) {
            // Respaldo en SharedPreferences gestionado por Drive.java
        }
        return Drive.fileIdGuardado(c, docId, rol);
    }

    private static void guardarDriveIdEnCatalogo(Context c, String docId, String rol, String fileId) {
        if (fileId == null || fileId.isEmpty()) return;
        try {
            BaseDatosApuntes bd = BaseDatosApuntes.Companion.obtener(c);
            if (ROL_XOPP.equals(rol)) {
                bd.actualizarDriveIds(docId, fileId, null, null);
            } else if (ROL_PDF.equals(rol)) {
                bd.actualizarDriveIds(docId, null, fileId, null);
            } else if (ROL_BGPDF.equals(rol)) {
                bd.actualizarDriveIds(docId, null, null, fileId);
            }
        } catch (Exception ignorada) {
            // Drive.guardarFileId ya guardó el respaldo en preferencias.
        }
    }

    static void subirAPc(
            Context c,
            String host,
            File archivo,
            String nombre,
            String materia,
            String docId,
            String rol,
            String modificado,
            String titulo
    ) throws IOException {
        subirAPcConClave(clave(c), host, archivo, nombre, materia, docId, rol, modificado, titulo);
    }

    /** Variante pura sin dependencias de Context para pruebas unitarias JVM. */
    public static void subirAPcConClave(
            String clavePc,
            String host,
            File archivo,
            String nombre,
            String materia,
            String docId,
            String rol,
            String modificado
    ) throws IOException {
        subirAPcConClave(clavePc, host, archivo, nombre, materia, docId, rol, modificado, null);
    }

    /** Variante pura con cabecera opcional `X-Titulo` (imprescindible para clips `.m4a`, `F5.A11`). */
    public static void subirAPcConClave(
            String clavePc,
            String host,
            File archivo,
            String nombre,
            String materia,
            String docId,
            String rol,
            String modificado,
            String titulo
    ) throws IOException {
        HttpURLConnection con =
                (HttpURLConnection) new URL("http://" + host + "/api/subir").openConnection();
        try {
            con.setRequestMethod("POST");
            if (clavePc != null && !clavePc.isEmpty()) {
                con.setRequestProperty("X-Clave", clavePc);
            }
            con.setDoOutput(true);
            con.setConnectTimeout(1500);
            con.setReadTimeout(30000);
            con.setFixedLengthStreamingMode(archivo.length());
            con.setRequestProperty("X-Nombre", codificar(nombre));
            con.setRequestProperty("X-Materia", codificar(materia));
            if (docId != null && !docId.isEmpty()) {
                con.setRequestProperty("X-Doc-Id", codificar(docId));
            }
            if (rol != null && !rol.isEmpty()) {
                con.setRequestProperty("X-Rol", codificar(rol));
            }
            if (modificado != null && !modificado.isEmpty()) {
                con.setRequestProperty("X-Modificado", codificar(modificado));
            }
            if (titulo != null && !titulo.isEmpty()) {
                con.setRequestProperty("X-Titulo", codificar(titulo));
            }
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
        if (s == null) return "";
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
            con.setConnectTimeout(1500);
            con.setReadTimeout(5000);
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

    /** Materias: se preguntan a la PC que conteste; si ninguna, las guardadas, combinando locales y ocultas. */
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
                    return GestorMaterias.combinarParaEnvio(c, lista);
                }
            } catch (Exception sinRed) {
                // Esa PC no esta; probamos con la siguiente.
            }
        }
        return materiasEnCache(c);
    }

    /** Lectura instantánea sin red de materias (caché/fábrica + creadas/eliminadas localmente). */
    public static List<String[]> materiasEnCache(Context c) {
        List<String[]> lista = new ArrayList<>();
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
        return GestorMaterias.combinarParaEnvio(c, lista);
    }
}
