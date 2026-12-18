package consulting.segieth.vfs.ai;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.FloatBuffer;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtLoggingLevel;
import ai.onnxruntime.OrtSession;
import jakarta.annotation.PreDestroy;

/**
 * Findet Gesichter auf einem Bild, bevor es an die KI geht. Läuft nur auf
 * diesem Rechner: Modell „UltraFace RFB-640“ (MIT, 1,5 MB) mit ONNX Runtime.
 * Die Schwelle ist eher niedrig – lieber ein Bild zu viel zurückhalten als
 * eines mit Gesicht hinausschicken.
 */
@Component
public class FaceDetector {

    private static final Logger log = LoggerFactory.getLogger(FaceDetector.class);

    static final String MODEL = "/ai/ultraface-rfb-640.onnx";
    static final int WIDTH = 640, HEIGHT = 480;
    /** Ab dieser Sicherheit zählt ein Fund als Gesicht (das Beispiel des Modells nimmt 0,7). */
    static final float THRESHOLD = 0.6f;

    /** Die Erkennung lässt sich nicht starten (z. B. fehlt die native Bibliothek für dieses System). */
    public static class UnavailableException extends RuntimeException {
        UnavailableException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private OrtEnvironment env;
    private OrtSession session;

    /** @return die höchste Sicherheit, mit der ein Gesicht gefunden wurde (0–1) */
    public float score(BufferedImage image) {
        float[] input = input(image);
        try (OnnxTensor tensor = OnnxTensor.createTensor(environment(), FloatBuffer.wrap(input),
                     new long[] {1, 3, HEIGHT, WIDTH});
             OrtSession.Result result = session().run(Map.of("input", tensor))) {
            float[][] scores = ((float[][][]) result.get(0).getValue())[0];
            float best = 0;
            for (float[] s : scores) best = Math.max(best, s[1]);
            return best;
        } catch (OrtException e) {
            throw new UnavailableException("Gesichtserkennung fehlgeschlagen: " + e.getMessage(), e);
        }
    }

    public boolean hasFace(BufferedImage image) {
        return score(image) >= THRESHOLD;
    }

    /**
     * Bild ins Format des Modells: 640 × 480, Seitenverhältnis bleibt (Rand grau,
     * damit Gesichter nicht gestaucht werden), RGB als (Wert − 127) / 128, Kanäle zuerst.
     */
    static float[] input(BufferedImage image) {
        BufferedImage boxed = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = boxed.createGraphics();
        g.setColor(new Color(127, 127, 127));
        g.fillRect(0, 0, WIDTH, HEIGHT);
        double f = Math.min((double) WIDTH / image.getWidth(), (double) HEIGHT / image.getHeight());
        int w = Math.max(1, (int) Math.round(image.getWidth() * f));
        int h = Math.max(1, (int) Math.round(image.getHeight() * f));
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(image, (WIDTH - w) / 2, (HEIGHT - h) / 2, w, h, null);
        g.dispose();
        int plane = WIDTH * HEIGHT;
        int[] rgb = boxed.getRGB(0, 0, WIDTH, HEIGHT, null, 0, WIDTH);
        float[] out = new float[3 * plane];
        for (int i = 0; i < plane; i++) {
            int p = rgb[i];
            out[i] = (((p >> 16) & 0xff) - 127f) / 128f;
            out[plane + i] = (((p >> 8) & 0xff) - 127f) / 128f;
            out[2 * plane + i] = ((p & 0xff) - 127f) / 128f;
        }
        return out;
    }

    private synchronized OrtEnvironment environment() {
        if (env == null) {
            try {
                env = OrtEnvironment.getEnvironment(OrtLoggingLevel.ORT_LOGGING_LEVEL_ERROR);
            } catch (Throwable e) { // UnsatisfiedLinkError, wenn es die native Bibliothek nicht gibt
                throw new UnavailableException("Gesichtserkennung läuft auf diesem System nicht (" + e + ")", e);
            }
        }
        return env;
    }

    private synchronized OrtSession session() {
        if (session == null) {
            try (InputStream in = FaceDetector.class.getResourceAsStream(MODEL)) {
                if (in == null) throw new IOException(MODEL + " fehlt");
                OrtSession.SessionOptions options = new OrtSession.SessionOptions();
                options.setSessionLogLevel(OrtLoggingLevel.ORT_LOGGING_LEVEL_ERROR);
                options.setIntraOpNumThreads(Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() / 2)));
                session = environment().createSession(in.readAllBytes(), options);
                log.info("Gesichtserkennung geladen ({})", MODEL);
            } catch (IOException | OrtException e) {
                throw new UnavailableException("Gesichtserkennung lässt sich nicht laden: " + e.getMessage(), e);
            }
        }
        return session;
    }

    @PreDestroy
    synchronized void close() {
        if (session != null) {
            try {
                session.close();
            } catch (OrtException e) {
                // beim Herunterfahren egal
            }
            session = null;
        }
    }
}
