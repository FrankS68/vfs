package consulting.segieth.vfs.ui.view;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.vaadin.flow.server.VaadinRequest;
import com.vaadin.flow.server.VaadinResponse;
import com.vaadin.flow.server.streams.DownloadEvent;

import consulting.segieth.vfs.ui.view.MediaStream.ByteRange;

class MediaStreamTest {

    @Test
    void rangeLesen() {
        assertEquals(new ByteRange(0, 99), ByteRange.parse("bytes=0-", 100));
        assertEquals(new ByteRange(10, 19), ByteRange.parse("bytes=10-19", 100));
        assertEquals(new ByteRange(90, 99), ByteRange.parse("bytes=-10", 100));
        assertEquals(new ByteRange(50, 99), ByteRange.parse("bytes=50-5000", 100));
        assertNull(ByteRange.parse(null, 100));
        assertNull(ByteRange.parse("bytes=0-1,5-6", 100));
        assertNull(ByteRange.parse("bytes=abc", 100));
        assertThrows(IllegalArgumentException.class, () -> ByteRange.parse("bytes=100-", 100));
    }

    @Test
    void liefertTeilbereichMit206(@TempDir Path dir) throws Exception {
        byte[] content = new byte[1000];
        for (int i = 0; i < content.length; i++) content[i] = (byte) i;
        Path clip = Files.write(dir.resolve("clip.mp4"), content);

        VaadinRequest request = mock(VaadinRequest.class);
        VaadinResponse response = mock(VaadinResponse.class);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        when(request.getHeader("Range")).thenReturn("bytes=100-199");
        when(response.getOutputStream()).thenReturn(out);

        MediaStream.of(clip.toFile()).handleDownloadRequest(new DownloadEvent(request, response, null, null));

        verify(response).setStatus(206);
        verify(response).setContentType("video/mp4");
        verify(response).setHeader("Content-Range", "bytes 100-199/1000");
        verify(response).setHeader("Content-Length", "100");
        assertArrayEquals(Arrays.copyOfRange(content, 100, 200), out.toByteArray());
    }

    @Test
    void ohneRangeDieGanzeDatei(@TempDir Path dir) throws Exception {
        Path song = Files.write(dir.resolve("lied.mp3"), new byte[] { 1, 2, 3 });
        VaadinRequest request = mock(VaadinRequest.class);
        VaadinResponse response = mock(VaadinResponse.class);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        when(response.getOutputStream()).thenReturn(out);

        MediaStream.of(song.toFile()).handleDownloadRequest(new DownloadEvent(request, response, null, null));

        verify(response).setStatus(200);
        verify(response).setContentType("audio/mpeg");
        assertArrayEquals(new byte[] { 1, 2, 3 }, out.toByteArray());
    }
}
