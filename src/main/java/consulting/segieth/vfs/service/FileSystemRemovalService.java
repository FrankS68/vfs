package consulting.segieth.vfs.service;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import consulting.segieth.vfs.domain.FileSystem;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;

/**
 * Entfernt ein Dateisystem samt seinem virtuellen Zwilling aus VFS: alle
 * gescannten Ordner und Dateien darunter, Bilder mit Vorschaubildern, deren
 * Tag-Zuordnungen und Bewertungen. Die Dateien auf der Platte bleiben unberührt,
 * die Tags selbst auch.
 * <p>
 * Zum Zwilling gehört jeder Knoten mit dem {@code system} des Dateisystems, dessen
 * Adresse die des Dateisystems ist oder darunter liegt. Ein verschachteltes
 * Dateisystem hat ein eigenes {@code system} und bleibt stehen.
 */
@Service
public class FileSystemRemovalService {

    private static final Logger log = LoggerFactory.getLogger(FileSystemRemovalService.class);

    /** Knoten des Zwillings; :address selbst oder darunter (Windows- und Unix-Trenner). */
    private static final String TWIN = "f.system = :system AND (f.address = :address "
            + "OR LOCATE(:winPrefix, f.address) = 1 OR LOCATE(:unixPrefix, f.address) = 1)";

    /** Ids je Löschbefehl, damit die IN-Liste nicht ausufert. */
    private static final int CHUNK = 1000;

    @PersistenceContext
    private EntityManager em;

    /**
     * Was beim Löschen wegfällt.
     *
     * @param entries    Ordner und Dateien unter dem Dateisystem (ohne es selbst)
     * @param images     davon Bilder
     * @param tagLinks   Tag-Zuordnungen dieser Einträge
     * @param votes      Bewertungen dieser Einträge
     */
    public record Summary(long entries, long images, long tagLinks, long votes) {
    }

    @Transactional(readOnly = true)
    public Summary preview(FileSystem fs) {
        // Verzeichnisse legt der Scan als FileSystem mit type "directory" an, deshalb
        // nur das Dateisystem selbst (type "system") herausrechnen
        long all = count("SELECT COUNT(f) FROM FileNode f WHERE " + TWIN, fs);
        long systems = count("SELECT COUNT(f) FROM FileNode f WHERE f.type = 'system' AND " + TWIN, fs);
        long images = count("SELECT COUNT(f) FROM ImageFile f WHERE " + TWIN, fs);
        long tagLinks = count("SELECT COUNT(t) FROM FileNode f JOIN f.tags t WHERE " + TWIN, fs);
        long votes = count("SELECT COUNT(v) FROM FileVote v WHERE v.fileNode.id IN "
                + "(SELECT f.id FROM FileNode f WHERE " + TWIN + ")", fs);
        return new Summary(all - systems, images, tagLinks, votes);
    }

    /** Löscht das Dateisystem und seinen Zwilling; liefert, was gelöscht wurde. */
    @Transactional
    public Summary remove(FileSystem fs) {
        Summary summary = preview(fs);
        List<Long> ids = bind(em.createQuery("SELECT f.id FROM FileNode f WHERE " + TWIN, Long.class), fs)
                .getResultList();
        for (int from = 0; from < ids.size(); from += CHUNK) {
            List<Long> chunk = ids.subList(from, Math.min(from + CHUNK, ids.size()));
            em.createQuery("DELETE FROM FileVote v WHERE v.fileNode.id IN :ids")
                    .setParameter("ids", chunk).executeUpdate();
            em.createNativeQuery("DELETE FROM file_node_tag WHERE file_node_id IN (:ids)")
                    .setParameter("ids", chunk).executeUpdate();
            em.createQuery("DELETE FROM FileNode f WHERE f.id IN :ids")
                    .setParameter("ids", chunk).executeUpdate();
        }
        // Dateisystem selbst, falls es (alte Daten) nicht unter seiner Adresse stand
        em.createQuery("DELETE FROM FileSystem f WHERE f.id = :id").setParameter("id", fs.getId()).executeUpdate();
        em.flush();
        em.clear();
        log.info("Dateisystem {} ({}) aus VFS entfernt: {}", fs.getSystem(), fs.getAddress(), summary);
        return summary;
    }

    private long count(String jpql, FileSystem fs) {
        return bind(em.createQuery(jpql, Long.class), fs).getSingleResult();
    }

    private static <Q extends Query> Q bind(Q query, FileSystem fs) {
        String address = fs.getAddress();
        query.setParameter("system", fs.getSystem());
        query.setParameter("address", address);
        query.setParameter("winPrefix", address.endsWith("\\") ? address : address + "\\");
        query.setParameter("unixPrefix", address.endsWith("/") ? address : address + "/");
        return query;
    }
}
