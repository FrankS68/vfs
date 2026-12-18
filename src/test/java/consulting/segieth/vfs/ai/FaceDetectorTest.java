package consulting.segieth.vfs.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Path;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

import consulting.segieth.vfs.autotag.AutoTagPartsTestAccess;

/** Lokale Gesichtserkennung vor dem Senden (UltraFace über ONNX Runtime). */
class FaceDetectorTest {

    static final FaceDetector detector = new FaceDetector();

    @AfterAll
    static void close() {
        detector.close();
    }

    static BufferedImage astronaut() throws Exception {
        return ImageIO.read(FaceDetectorTest.class.getResource("/ai/astronaut.jpg"));
    }

    static BufferedImage fixture(String name) throws Exception {
        Path file = AutoTagPartsTestAccess.fixture(name);
        return PreviewImage.load(file);
    }

    @Test
    void findetDasGesicht() throws Exception {
        float score = detector.score(astronaut());
        assertTrue(score > 0.95f, "Gesicht erkannt: " + score);
        assertTrue(detector.hasFace(astronaut()));
    }

    @Test
    void landschaftOhneGesicht() throws Exception {
        assertFalse(detector.hasFace(fixture("kreta.jpg")), "Score " + detector.score(fixture("kreta.jpg")));
        assertFalse(detector.hasFace(fixture("ohne-exif.jpg")));
    }

    @Test
    void hochformatUndKleinesGesichtImGrossenBild() throws Exception {
        // Hochformat (vom Handy gedreht): das Seitenverhältnis bleibt, nichts wird gestaucht
        assertTrue(detector.hasFace(PreviewImage.rotate(astronaut(), 6)), "Hochformat");

        // ein Gesicht unter vielen Menschen: Kopf nur ein kleiner Teil des Bildes
        BufferedImage wide = new BufferedImage(1600, 1200, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = wide.createGraphics();
        g.setColor(new Color(90, 140, 70));
        g.fillRect(0, 0, 1600, 1200);
        g.drawImage(astronaut(), 900, 500, 300, 300, null);
        g.dispose();
        assertTrue(detector.hasFace(PreviewImage.scale(wide)), "Score " + detector.score(PreviewImage.scale(wide)));
    }

    @Test
    void eingabeFormat() {
        BufferedImage white = new BufferedImage(64, 48, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = white.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, 64, 48);
        g.dispose();
        float[] in = FaceDetector.input(white);
        assertEquals(3 * FaceDetector.WIDTH * FaceDetector.HEIGHT, in.length);
        assertEquals(1f, in[FaceDetector.WIDTH * 240 + 320], 0.01f, "Weiß → (255 − 127) / 128");

        // Hochformat: grauer Rand links, der zu 0 wird
        BufferedImage tall = new BufferedImage(30, 60, BufferedImage.TYPE_INT_RGB);
        Graphics2D t = tall.createGraphics();
        t.setColor(Color.WHITE);
        t.fillRect(0, 0, 30, 60);
        t.dispose();
        float[] boxed = FaceDetector.input(tall);
        assertEquals(0f, boxed[FaceDetector.WIDTH * 240 + 5], 0.001f, "Rand");
        assertEquals(1f, boxed[FaceDetector.WIDTH * 240 + 320], 0.01f, "Bild in der Mitte");
    }
}
