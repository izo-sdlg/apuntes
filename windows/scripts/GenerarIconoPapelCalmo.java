import javax.imageio.ImageIO;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.geom.CubicCurve2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/**
 * Generador reproducible 1:1 del icono oficial «Papel Calmo · Trazo Vivo» (Propuesta A)
 * a partir de la geometria exacta de `ic_launcher_background.xml` + `ic_launcher_foreground.xml`.
 *
 * Uso: java windows/scripts/GenerarIconoPapelCalmo.java <salida.ico> [preview256.png]
 */
public final class GenerarIconoPapelCalmo {

    private static final int[] TAMANOS = {256, 128, 64, 48, 32, 24, 16};

    public static void main(String[] args) throws IOException {
        if (args.length < 1) {
            System.err.println("Uso: java GenerarIconoPapelCalmo.java <salida.ico> [preview256.png]");
            System.exit(1);
        }
        File salidaIco = new File(args[0]);
        if (salidaIco.getParentFile() != null) {
            salidaIco.getParentFile().mkdirs();
        }

        byte[][] framesPng = new byte[TAMANOS.length][];
        BufferedImage preview256 = null;
        for (int i = 0; i < TAMANOS.length; i++) {
            BufferedImage img = renderizarIcono(TAMANOS[i]);
            if (TAMANOS[i] == 256) preview256 = img;
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            ImageIO.write(img, "png", baos);
            framesPng[i] = baos.toByteArray();
        }

        escribirIco(salidaIco, TAMANOS, framesPng);
        System.out.println("Icono generado: " + salidaIco.getAbsolutePath() + " (" + salidaIco.length() + " bytes, " + TAMANOS.length + " resoluciones)");

        if (args.length >= 2 && preview256 != null) {
            File previewOut = new File(args[1]);
            if (previewOut.getParentFile() != null) previewOut.getParentFile().mkdirs();
            ImageIO.write(preview256, "png", previewOut);
        }
    }

    private static BufferedImage renderizarIcono(int size) {
        // Super-muestreo 2x para iconos <= 64px para bordes ultra nitidos
        int renderSize = size <= 64 ? size * 4 : size;
        BufferedImage hi = new BufferedImage(renderSize, renderSize, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = hi.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);

            // Margen sutil estilo Windows 11 (4% por lado) + esquinas redondeadas limpias
            float pad = renderSize * 0.04f;
            float w = renderSize - pad * 2f;
            float s = w / 108f;

            // Sombra ambiental muy sutil bajo la hoja
            g.setColor(new Color(20, 18, 15, 28));
            g.fill(new RoundRectangle2D.Float(pad, pad + 2.2f * s, w, w, 24f * s, 24f * s));

            RoundRectangle2D.Float clipHoja = new RoundRectangle2D.Float(pad, pad, w, w, 24f * s, 24f * s);
            AffineTransform baseTx = g.getTransform();
            g.setClip(clipHoja);
            g.translate(pad, pad);

            // 1. Fondo Papel Calido degradado (#FDFBF7 -> #EFEAE0)
            g.setPaint(new GradientPaint(0f, 0f, new Color(0xFD, 0xFB, 0xF7), 0f, 108f * s, new Color(0xEF, 0xEA, 0xE0)));
            g.fillRect(0, 0, Math.round(w) + 2, Math.round(w) + 2);

            // 2. Cuadricula sutil (paso 12dp, #E3DDD2 @ 82%)
            g.setColor(new Color(0xE3, 0xDD, 0xD2, 209));
            g.setStroke(new BasicStroke(Math.max(1f, 1.05f * s), BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
            for (int p = 18; p <= 90; p += 12) {
                float pos = p * s;
                g.drawLine(Math.round(pos), 0, Math.round(pos), Math.round(108f * s));
                g.drawLine(0, Math.round(pos), Math.round(108f * s), Math.round(pos));
            }

            // 3. Linea de margen rosa palido (x = 33.5, #E5B4B4 @ 85%)
            g.setColor(new Color(0xE5, 0xB4, 0xB4, 217));
            g.setStroke(new BasicStroke(Math.max(1.2f, 1.35f * s)));
            g.drawLine(Math.round(33.5f * s), 0, Math.round(33.5f * s), Math.round(108f * s));

            // 4. Resalte amarillo calido suave (#FFDE5C @ 48%)
            g.setColor(new Color(0xFF, 0xDE, 0x5C, 122));
            g.fill(new RoundRectangle2D.Float(24f * s, 28f * s, 36f * s, 8.2f * s, 4.1f * s, 4.1f * s));

            // 5. Linea guia de encabezado (#7E8188 @ 55%)
            g.setColor(new Color(0x7E, 0x81, 0x88, 140));
            g.setStroke(new BasicStroke(2.2f * s, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.drawLine(Math.round(27.5f * s), Math.round(32.1f * s), Math.round(53.5f * s), Math.round(32.1f * s));

            // 6. Trazo caligrafico fluido Azul Apple (#007AFF), ligeramente mas protagonista para desktop
            Path2D.Float trazo = new Path2D.Float();
            trazo.moveTo(21.5f * s, 74.5f * s);
            trazo.curveTo(31.5f * s, 73.2f * s, 35.0f * s, 47.0f * s, 46.2f * s, 47.0f * s);
            trazo.curveTo(55.5f * s, 47.0f * s, 51.5f * s, 69.2f * s, 62.0f * s, 67.8f * s);
            trazo.curveTo(66.5f * s, 67.2f * s, 69.0f * s, 62.8f * s, 71.0f * s, 59.5f * s);
            g.setColor(new Color(0x00, 0x7A, 0xFF));
            g.setStroke(new BasicStroke(5.6f * s, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(trazo);

            // 7. Stylus minimalista inclinado +34 grados descansando en el extremo del trazo
            g.translate(71.0f * s, 59.5f * s);
            g.rotate(Math.toRadians(34.0));

            // Sombra suave del stylus
            g.setColor(new Color(0, 0, 0, 32));
            g.fill(new RoundRectangle2D.Float(-2.1f * s, -26.8f * s, 8.2f * s, 19.8f * s, 3.0f * s, 3.0f * s));

            // Cono de punta (#E8E2D6)
            Path2D.Float cono = new Path2D.Float();
            cono.moveTo(0f, 0f);
            cono.lineTo(-4.3f * s, -9.8f * s);
            cono.lineTo(4.3f * s, -9.8f * s);
            cono.closePath();
            g.setColor(new Color(0xE8, 0xE2, 0xD6));
            g.fill(cono);

            // Punta fina azul (#007AFF)
            Path2D.Float punta = new Path2D.Float();
            punta.moveTo(0f, 0f);
            punta.lineTo(-1.7f * s, -4.2f * s);
            punta.lineTo(1.7f * s, -4.2f * s);
            punta.closePath();
            g.setColor(new Color(0x00, 0x7A, 0xFF));
            g.fill(punta);

            // Cuerpo grafito (#23262E)
            g.setColor(new Color(0x23, 0x26, 0x2E));
            g.fill(new RoundRectangle2D.Float(-4.3f * s, -29.8f * s, 8.6f * s, 20.5f * s, 3.2f * s, 3.2f * s));

            // Brillo especular lateral (#3A3F4B @ 65%)
            g.setColor(new Color(0x3A, 0x3F, 0x4B, 166));
            g.fill(new RoundRectangle2D.Float(-2.1f * s, -28.6f * s, 2.0f * s, 17.8f * s, 1.0f * s, 1.0f * s));

            // Aro metalico Azul Apple (#007AFF)
            g.setColor(new Color(0x00, 0x7A, 0xFF));
            g.fillRect(Math.round(-4.3f * s), Math.round(-13.4f * s), Math.round(8.6f * s), Math.round(2.9f * s));

            g.setTransform(baseTx);
            g.setClip(null);

            // Borde hairline exterior Papel Calmo
            g.setColor(new Color(29, 31, 36, 36));
            g.setStroke(new BasicStroke(Math.max(1f, 1.2f * s)));
            g.draw(clipHoja);
        } finally {
            g.dispose();
        }

        if (renderSize == size) return hi;

        BufferedImage out = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2 = out.createGraphics();
        try {
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g2.setComposite(AlphaComposite.Src);
            g2.drawImage(hi, 0, 0, size, size, null);
        } finally {
            g2.dispose();
        }
        return out;
    }

    /** Escribe archivo ICO estandar Windows con frames PNG embebidos (little-endian). */
    private static void escribirIco(File archivo, int[] tamanos, byte[][] pngs) throws IOException {
        try (FileOutputStream fos = new FileOutputStream(archivo);
             DataOutputStream dos = new DataOutputStream(fos)) {
            int n = tamanos.length;
            // ICONDIR (6 bytes)
            writeShortLE(dos, 0); // reserved
            writeShortLE(dos, 1); // type = 1 (ICO)
            writeShortLE(dos, n); // count

            int offset = 6 + 16 * n;
            for (int i = 0; i < n; i++) {
                int dim = tamanos[i] >= 256 ? 0 : tamanos[i];
                dos.writeByte(dim); // width (0 = 256)
                dos.writeByte(dim); // height (0 = 256)
                dos.writeByte(0);   // color count
                dos.writeByte(0);   // reserved
                writeShortLE(dos, 1);  // planes
                writeShortLE(dos, 32); // bpp
                writeIntLE(dos, pngs[i].length);
                writeIntLE(dos, offset);
                offset += pngs[i].length;
            }
            for (byte[] png : pngs) {
                dos.write(png);
            }
        }
    }

    private static void writeShortLE(DataOutputStream dos, int v) throws IOException {
        dos.writeByte(v & 0xFF);
        dos.writeByte((v >>> 8) & 0xFF);
    }

    private static void writeIntLE(DataOutputStream dos, int v) throws IOException {
        dos.writeByte(v & 0xFF);
        dos.writeByte((v >>> 8) & 0xFF);
        dos.writeByte((v >>> 16) & 0xFF);
        dos.writeByte((v >>> 24) & 0xFF);
    }
}
