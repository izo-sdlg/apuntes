package com.conexion.apuntes;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import java.io.IOException;
import java.util.List;

/**
 * El que mantiene el enlace con la PC.
 *
 * Vive en primer plano con una notificacion fija, y no por gusto: Android mata
 * cualquier otra cosa que intente escuchar de fondo. Esa notificacion es
 * ademas el mando a distancia, porque lleva el boton de enviar, que es la unica
 * forma de que la tableta pueda leer su propio portapapeles.
 *
 * Escuchar no cuesta casi nada: la peticion se queda parada en la PC hasta que
 * haya algo, en vez de preguntar una y otra vez.
 */
public class ServicioPortapapeles extends Service {

    static final String CANAL = "portapapeles";
    static final int NOTIFICACION = 7787;
    static final String PARAR = "com.conexion.apuntes.PARAR";
    /** Lo ultimo que salio mal, para poder enseñarlo en los ajustes. Aqui no
     *  hay forma de mirar el registro de Android. */
    public static final String FALLO = "papel_fallo";

    private final Handler principal = new Handler(Looper.getMainLooper());
    private volatile boolean corriendo;
    private Thread hilo;

    public static void arrancar(Context c) {
        try {
            Intent i = new Intent(c, ServicioPortapapeles.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                c.startForegroundService(i);
            } else {
                c.startService(i);
            }
        } catch (Throwable e) {
            // Android tiene varias formas de negarse a arrancar un servicio en
            // primer plano, y todas acaban en excepcion. Mejor apagarlo y
            // contarlo que llevarse la aplicacion por delante.
            anotarFallo(c, "no arranco: " + e);
            Portapapeles.activar(c, false);
        }
    }

    public static void parar(Context c) {
        try {
            c.stopService(new Intent(c, ServicioPortapapeles.class));
        } catch (Throwable e) {
            anotarFallo(c, "no paro: " + e);
        }
    }

    static void anotarFallo(Context c, String texto) {
        Envio.prefs(c).edit().putString(FALLO, texto).apply();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int banderas, int id) {
        if (intent != null && PARAR.equals(intent.getAction())) {
            Portapapeles.activar(this, false);
            stopSelf();
            return START_NOT_STICKY;
        }
        crearCanal();
        if (!enPrimerPlano(construir("Escuchando a la PC"))) {
            Portapapeles.activar(this, false);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (hilo == null) {
            corriendo = true;
            hilo = new Thread(this::escuchar, "portapapeles");
            hilo.start();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        corriendo = false;
        if (hilo != null) {
            hilo.interrupt();
            hilo = null;
        }
        super.onDestroy();
    }

    // --- la escucha ---------------------------------------------------------

    private void escuchar() {
        String hostActual = "";
        int desde = 0;
        int cual = 0;
        long pausa = 3000;
        while (corriendo) {
            List<String> hosts = Portapapeles.hosts(this);
            if (hosts.isEmpty()) {
                notificar("Falta poner la direccion de la PC");
                dormir(20000);
                continue;
            }
            String host = hosts.get(cual % hosts.size());
            if (!host.equals(hostActual)) {
                // Otra PC lleva su propia cuenta: se empieza de cero con ella.
                hostActual = host;
                desde = 0;
            }
            try {
                Portapapeles.Novedad nueva = Portapapeles.traer(this, host, desde);
                pausa = 3000;
                if (nueva != null) {
                    desde = nueva.n;
                    recibir(nueva.texto);
                }
            } catch (IOException e) {
                if (!corriendo) {
                    return;
                }
                notificar("Sin conexion con la PC (" + e.getMessage() + ")");
                cual++;   // si hay otra PC, le toca a ella
                dormir(pausa);
                pausa = Math.min(pausa * 2, 60000);
            }
        }
    }

    private void recibir(String texto) {
        if (texto.isEmpty() || texto.equals(Portapapeles.ultimoVisto)) {
            return;
        }
        Portapapeles.ultimoVisto = texto;
        // Escribir el portapapeles si se puede desde aqui; leerlo, no. Pero
        // hace falta un hilo con Looper, y el de la escucha no lo tiene.
        principal.post(() -> {
            Portapapeles.escribirEnElSistema(this, texto);
            notificar("Listo para pegar: " + resumen(texto));
        });
    }

    private void dormir(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // --- la notificacion ----------------------------------------------------

    private void crearCanal() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm.getNotificationChannel(CANAL) == null) {
            NotificationChannel canal = new NotificationChannel(
                    CANAL, "Portapapeles compartido",
                    NotificationManager.IMPORTANCE_LOW);   // sin sonido
            canal.setDescription("Mantiene el enlace con la PC");
            canal.setShowBadge(false);
            nm.createNotificationChannel(canal);
        }
    }

    /**
     * Se pone en primer plano, que es la unica forma de que Android no lo mate.
     *
     * Desde Android 14 hay que declarar de que tipo es el servicio y tener un
     * permiso que lo respalde; si el fabricante no acepta el tipo que pedimos,
     * se prueba el siguiente en vez de morir. Devuelve si lo consiguio.
     */
    private boolean enPrimerPlano(Notification n) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            int[] tipos = {ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
                           ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC};
            String motivos = "";
            for (int tipo : tipos) {
                try {
                    startForeground(NOTIFICACION, n, tipo);
                    return true;
                } catch (Throwable e) {
                    motivos += e + "\n";
                }
            }
            anotarFallo(this, "primer plano rechazado:\n" + motivos);
            return false;
        }
        try {
            startForeground(NOTIFICACION, n);
            return true;
        } catch (Throwable e) {
            anotarFallo(this, "primer plano rechazado: " + e);
            return false;
        }
    }

    private int banderas() {
        // Desde Android 12 hay que decir si el intento es mutable. No lo es.
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                ? PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
                : PendingIntent.FLAG_UPDATE_CURRENT;
    }

    @SuppressWarnings("deprecation")   // addAction con icono: es lo que hay en minSdk 24
    private Notification construir(String linea) {
        PendingIntent enviar = PendingIntent.getActivity(this, 1,
                new Intent(this, EnviarPortapapelesActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                banderas());
        PendingIntent parar = PendingIntent.getService(this, 2,
                new Intent(this, ServicioPortapapeles.class).setAction(PARAR),
                banderas());
        PendingIntent abrir = PendingIntent.getActivity(this, 3,
                new Intent(this, MainActivity.class), banderas());

        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CANAL)
                : new Notification.Builder(this);
        return b.setContentTitle("Portapapeles con la PC")
                .setContentText(linea)
                .setStyle(new Notification.BigTextStyle().bigText(linea))
                .setSmallIcon(android.R.drawable.ic_menu_share)
                .setContentIntent(abrir)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(android.R.drawable.ic_menu_upload,
                        "Enviar lo copiado", enviar)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel,
                        "Parar", parar)
                .build();
    }

    private void notificar(String linea) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) {
            nm.notify(NOTIFICACION, construir(linea));
        }
    }

    public static String resumen(String texto) {
        String limpio = texto.replaceAll("\\s+", " ").trim();
        return limpio.length() <= 40 ? limpio : limpio.substring(0, 39) + "…";
    }
}
