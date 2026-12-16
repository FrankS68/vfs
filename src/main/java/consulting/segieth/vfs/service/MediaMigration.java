package consulting.segieth.vfs.service;

import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import consulting.segieth.vfs.domain.MediaKind;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

/**
 * Macht aus Videos und Musik, die ein älterer Scan als einfache Datei (Typ {@code "file"})
 * aufgenommen hat, Medien-Einträge in der Tabelle {@code image}.
 * <p>
 * Die ID bleibt dabei gleich (alle Knoten teilen sich eine Sequenz), deshalb gelten
 * Tags ({@code file_node_tag}) und Bewertungen ({@code file_vote}) unverändert weiter.
 */
@Service
public class MediaMigration {

    private static final String COLUMNS =
            "fsystem_id, address, content_hash, created_date, file_size, modified_date, name, synch_date, system";

    @PersistenceContext
    private EntityManager em;

    /** @return Anzahl umgewandelter Einträge */
    @Transactional
    public int convertPlainFilesToMedia() {
        int converted = 0;
        for (MediaKind kind : new MediaKind[] { MediaKind.VIDEO, MediaKind.AUDIO }) {
            String where = "type = 'file' AND (" + kind.extensions().stream()
                    .map(ext -> "LOWER(address) LIKE '%." + ext + "'")
                    .collect(Collectors.joining(" OR ")) + ")";
            String description = kind == MediaKind.VIDEO ? "Video" : "Musik";
            for (String table : new String[] { "fsystem", "file_node" }) {
                int moved = em.createNativeQuery("INSERT INTO image (" + COLUMNS + ", description, type) "
                        + "SELECT " + COLUMNS + ", '" + description + "', '" + kind.type() + "' FROM " + table
                        + " WHERE " + where).executeUpdate();
                if (moved > 0) {
                    em.createNativeQuery("DELETE FROM " + table + " WHERE " + where).executeUpdate();
                    converted += moved;
                }
            }
        }
        return converted;
    }
}
