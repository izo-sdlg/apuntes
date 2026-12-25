package com.conexion.apuntes;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import java.io.IOException;

/**
 * Ventana sin ventana: se abre desde la notificacion, manda a la PC lo que
 * tengas copiado y se cierra sola.
 *
 * Todo este rodeo existe por una sola razon: desde Android 10 una app solo
 * puede leer el portapapeles mientras tiene el foco de la pantalla. Un servicio
 * de fondo lee siempre vacio. Asi que hay que aparecer, aunque sea invisible y
 * durante una decima de segundo.
 */
public class EnviarPortapapelesActivity extends Activity {

    private boolean hecho;

    @Override
    protected void onResume() {
        super.onResume();
        if (hecho) {
            return;
        }
        hecho = true;

        String texto = Portapapeles.leerDelSistema(this);
        Context app = getApplicationContext();
        Handler principal = new Handler(Looper.getMainLooper());

        if (texto.trim().isEmpty()) {
            avisar("No hay nada copiado");
        } else if (texto.equals(Portapapeles.ultimoVisto)) {
            avisar("Eso ya lo tiene la PC");
        } else {
            Portapapeles.ultimoVisto = texto;
            new Thread(() -> {
                String mensaje;
                try {
                    Portapapeles.enviar(app, texto);
                    mensaje = "Enviado: " + ServicioPortapapeles.resumen(texto);
                } catch (IOException e) {
                    mensaje = "No llego a la PC (" + e.getMessage() + ")";
                }
                String fijo = mensaje;
                principal.post(() ->
                        Toast.makeText(app, fijo, Toast.LENGTH_LONG).show());
            }).start();
        }

        finish();
        // Sin esto se ve el parpadeo de una ventana que se abre y se cierra.
        overridePendingTransition(0, 0);
    }

    private void avisar(String mensaje) {
        Toast.makeText(this, mensaje, Toast.LENGTH_SHORT).show();
    }
}
