package consulting.segieth.vfs.ui.view;

import java.io.ByteArrayInputStream;
import java.io.File;

import com.vaadin.flow.server.streams.DownloadHandler;
import com.vaadin.flow.server.streams.DownloadResponse;

import consulting.segieth.vfs.domain.ImageFile;

/**
 * Bildquellen für {@code Image}: Thumbnail aus der DB oder Originaldatei.
 * Ersetzt das veraltete {@code StreamResource} durch {@link DownloadHandler};
 * {@code inline()}, damit der Browser das Bild anzeigt statt es herunterzuladen.
 */
final class ImageSources {

    private ImageSources() {
    }

    /** Thumbnail (JPEG, siehe {@link ImageFile#generateThumbnail()}) aus der DB. */
    static DownloadHandler thumbnail(ImageFile image) {
        byte[] bytes = image.getThumbnail();
        return DownloadHandler.fromInputStream(event -> new DownloadResponse(
                new ByteArrayInputStream(bytes), image.getName(), "image/jpeg", bytes.length))
                .inline();
    }

    /** Originaldatei von der Platte; der Content-Type ergibt sich aus der Dateiendung. */
    static DownloadHandler original(File file) {
        return DownloadHandler.forFile(file).inline();
    }
}
