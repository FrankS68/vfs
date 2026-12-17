package consulting.segieth.vfs.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class MediaKindTest {

    @Test
    void erkenntVideoUndMusikAnDerEndung() {
        assertEquals(MediaKind.VIDEO, MediaKind.ofFileName("P:\\Filme\\Urlaub.MP4"));
        assertEquals(MediaKind.VIDEO, MediaKind.ofFileName("/home/frank/clip.mov"));
        assertEquals(MediaKind.AUDIO, MediaKind.ofFileName("Lied.mp3"));
        assertEquals(MediaKind.AUDIO, MediaKind.ofFileName("C:\\Musik\\a.b\\Lied.m4a"));
        assertNull(MediaKind.ofFileName("Bild.jpg"));
        assertNull(MediaKind.ofFileName("C:\\Ordner.mp4\\ohne-endung"));
        assertNull(MediaKind.ofFileName(null));
    }

    @Test
    void typUndMimeTyp() {
        assertEquals("video", MediaKind.VIDEO.type());
        assertEquals(MediaKind.AUDIO, MediaKind.ofType("audio"));
        assertEquals(MediaKind.PICTURE, MediaKind.ofType("image"));
        assertEquals("video/mp4", MediaKind.mimeType("x.mp4"));
        assertEquals("audio/mpeg", MediaKind.mimeType("x.MP3"));
        assertEquals("application/octet-stream", MediaKind.mimeType("x.txt"));
    }

    @Test
    void browserSpieltNichtAlles() {
        assertTrue(MediaKind.playableInBrowser("x.mp4"));
        assertTrue(MediaKind.playableInBrowser("x.mp3"));
        assertFalse(MediaKind.playableInBrowser("x.avi"));
        assertFalse(MediaKind.playableInBrowser("x.wma"));
    }
}
