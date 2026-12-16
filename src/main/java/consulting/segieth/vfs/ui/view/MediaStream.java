package consulting.segieth.vfs.ui.view;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;

import com.vaadin.flow.server.VaadinResponse;
import com.vaadin.flow.server.streams.DownloadEvent;
import com.vaadin.flow.server.streams.DownloadHandler;

import consulting.segieth.vfs.domain.MediaKind;

/**
 * Liefert Videos und Musik an {@code <video>}/{@code <audio>} aus, mit HTTP-Range,
 * damit der Browser spulen kann und für das Vorschaubild nicht die ganze Datei lädt.
 * Vaadins eigener {@link DownloadHandler#forFile(File)} kennt kein Range.
 */
final class MediaStream implements DownloadHandler {

    private static final int BUFFER = 64 * 1024;

    private final File file;

    private MediaStream(File file) {
        this.file = file;
    }

    static DownloadHandler of(File file) {
        return new MediaStream(file);
    }

    /** Gewünschter Ausschnitt; {@code end} einschließlich. */
    record ByteRange(long start, long end) {
        long length() {
            return end - start + 1;
        }

        /**
         * Liest {@code Range: bytes=a-b}, {@code bytes=a-} und {@code bytes=-n}.
         * Mehrere Bereiche werden nicht unterstützt (dann die ganze Datei).
         *
         * @return {@code null}, wenn kein (gültiger) Range-Header da ist: ganze Datei senden
         * @throws IllegalArgumentException wenn der Bereich außerhalb der Datei liegt (416)
         */
        static ByteRange parse(String header, long fileLength) {
            if (header == null || !header.startsWith("bytes=") || header.contains(",")) {
                return null;
            }
            String spec = header.substring(6).trim();
            int dash = spec.indexOf('-');
            if (dash < 0) return null;
            try {
                String from = spec.substring(0, dash).trim();
                String to = spec.substring(dash + 1).trim();
                long start;
                long end;
                if (from.isEmpty()) {
                    long suffix = Long.parseLong(to);
                    if (suffix <= 0) throw new IllegalArgumentException("leerer Bereich");
                    start = Math.max(0, fileLength - suffix);
                    end = fileLength - 1;
                } else {
                    start = Long.parseLong(from);
                    end = to.isEmpty() ? fileLength - 1 : Math.min(Long.parseLong(to), fileLength - 1);
                }
                if (start >= fileLength || start > end) {
                    throw new IllegalArgumentException("Bereich außerhalb der Datei");
                }
                return new ByteRange(start, end);
            } catch (NumberFormatException e) {
                return null;
            }
        }
    }

    @Override
    public void handleDownloadRequest(DownloadEvent event) throws IOException {
        VaadinResponse response = event.getResponse();
        if (!file.isFile()) {
            response.setStatus(404);
            return;
        }
        long length = file.length();
        response.setHeader("Accept-Ranges", "bytes");
        response.setHeader("Cache-Control", "private, max-age=3600");
        response.setContentType(MediaKind.mimeType(file.getName()));

        ByteRange range;
        try {
            range = ByteRange.parse(event.getRequest().getHeader("Range"), length);
        } catch (IllegalArgumentException e) {
            response.setStatus(416);
            response.setHeader("Content-Range", "bytes */" + length);
            return;
        }
        if (range == null) {
            range = new ByteRange(0, length - 1);
            response.setStatus(200);
        } else {
            response.setStatus(206);
            response.setHeader("Content-Range", "bytes " + range.start() + "-" + range.end() + "/" + length);
        }
        response.setHeader("Content-Length", Long.toString(Math.max(0, range.length())));
        if (length == 0) return;

        try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
            OutputStream out = response.getOutputStream();
            in.seek(range.start());
            byte[] buffer = new byte[BUFFER];
            long remaining = range.length();
            while (remaining > 0) {
                int read = in.read(buffer, 0, (int) Math.min(buffer.length, remaining));
                if (read < 0) break;
                out.write(buffer, 0, read);
                remaining -= read;
            }
            out.flush();
        } catch (IOException e) {
            // Browser bricht beim Spulen oder Schließen ab: normal, nicht melden.
        }
    }
}
