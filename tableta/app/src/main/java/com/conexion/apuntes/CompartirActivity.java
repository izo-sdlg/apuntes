package com.conexion.apuntes;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * Lo que aparece al compartir una nota desde Notas de Honor.
 *
 * Un solo toque: eliges materia y se va. Si el PC no contesta, queda en la cola
 * y se reintenta luego, asi que compartir nunca falla.
 */
public class CompartirActivity extends Activity {

    private final List<Uri> recibidos = new ArrayList<>();
    private LinearLayout raiz;

    @Override
    protected void onCreate(Bundle estado) {
        super.onCreate(estado);
        setTitle("Enviar a Apuntes");
        recogerCompartidos(getIntent());

        if (recibidos.isEmpty()) {
            Toast.makeText(this, "No llegó ningún archivo", Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        ScrollView marco = new ScrollView(this);
        raiz = new LinearLayout(this);
        raiz.setOrientation(LinearLayout.VERTICAL);
        int p = dp(20);
        raiz.setPadding(p, p, p, p);
        marco.addView(raiz);
        setContentView(marco);

        raiz.addView(texto(resumen(), 15, true));
        raiz.addView(destinosALaVista());
        raiz.addView(texto("¿De qué materia?", 13, false));

        for (String[] materia : Envio.materias(this)) {
            raiz.addView(botonMateria(materia[0], materia[1]));
        }
        raiz.addView(botonMateria("Sin clasificar", ""));
    }

    private void recogerCompartidos(Intent intent) {
        if (intent == null) {
            return;
        }
        String accion = intent.getAction();
        if (Intent.ACTION_SEND.equals(accion)) {
            Uri uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (uri != null) {
                recibidos.add(uri);
            }
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(accion)) {
            ArrayList<Uri> lista = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (lista != null) {
                recibidos.addAll(lista);
            }
        }
    }

    private String resumen() {
        if (recibidos.size() == 1) {
            return Envio.nombreDe(this, recibidos.get(0));
        }
        return recibidos.size() + " archivos";
    }

    /**
     * Deja a la vista adónde va a ir el apunte antes de tocar nada.
     *
     * Sin esto es fácil dar por subido a Drive algo que en realidad solo se ha
     * encolado para las PCs, y solo se descubre días después.
     */
    private TextView destinosALaVista() {
        List<String> destinos = Envio.destinos(this);
        if (destinos.isEmpty()) {
            TextView aviso = texto("Sin destinos configurados: abre Apuntes y "
                    + "pon al menos una PC o conecta Drive.", 12, false);
            aviso.setTextColor(Color.parseColor("#c0392b"));
            return aviso;
        }
        List<String> nombres = new ArrayList<>();
        for (String d : destinos) {
            nombres.add(Envio.nombreDestino(d));
        }
        String linea = "Irá a: " + android.text.TextUtils.join(" · ", nombres);
        if (!destinos.contains(Envio.DRIVE)) {
            linea += "\nDrive NO está conectado: fuera de casa se quedará en cola.";
        }
        return texto(linea, 12, false);
    }

    private void enviar(String materiaCorta, String materiaNombre) {
        for (int i = 0; i < raiz.getChildCount(); i++) {
            raiz.getChildAt(i).setEnabled(false);
        }
        Toast.makeText(this, "Enviando a " + materiaNombre + "…", Toast.LENGTH_SHORT).show();

        new Thread(() -> {
            int encolados = 0;
            String fallo = null;
            for (Uri uri : recibidos) {
                try {
                    Envio.encolar(this, uri, materiaCorta);
                    encolados++;
                } catch (Exception e) {
                    fallo = e.getMessage();
                }
            }

            String aviso;
            if (encolados == 0) {
                aviso = "No se pudo guardar: " + fallo;
            } else {
                // El resumen nombra los destinos alcanzados y los que faltan:
                // "Guardado" a secas se lee como "subido" y no lo es.
                aviso = materiaNombre + "\n" + Envio.enviarPendientes(this).resumen();
            }
            String mensaje = aviso;
            runOnUiThread(() -> {
                Toast.makeText(getApplicationContext(), mensaje, Toast.LENGTH_LONG).show();
                finish();
            });
        }).start();
    }

    // --- construcción de la vista ----------------------------------------

    private int dp(int valor) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, valor, getResources().getDisplayMetrics());
    }

    private TextView texto(String contenido, int tam, boolean fuerte) {
        TextView t = new TextView(this);
        t.setText(contenido);
        t.setTextSize(tam);
        if (fuerte) {
            t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        } else {
            t.setTextColor(Color.GRAY);
        }
        t.setPadding(0, dp(4), 0, dp(10));
        return t;
    }

    private Button botonMateria(String nombre, String corto) {
        Button b = new Button(this);
        b.setText(nombre);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        b.setPadding(dp(16), 0, dp(16), 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52));
        lp.bottomMargin = dp(8);
        b.setLayoutParams(lp);
        b.setOnClickListener((View v) -> enviar(corto, nombre));
        return b;
    }
}
