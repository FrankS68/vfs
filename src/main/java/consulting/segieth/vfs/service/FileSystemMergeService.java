package consulting.segieth.vfs.service;

import consulting.segieth.vfs.drive.DriveInfoChanges;

import java.nio.file.NoSuchFileException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.IntConsumer;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import consulting.segieth.vfs.domain.FileNode;
import consulting.segieth.vfs.domain.FileNodeRepository;
import consulting.segieth.vfs.domain.FileSystem;
import consulting.segieth.vfs.domain.FileSystemRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

/**
 * Ein Dateisystem, das in einem anderen liegt (z.B. „WildKamera“ in „P“), in dieses
 * einhängen. VFS kennt jeden Eintrag über Dateisystem und Pfad; liegt ein Ordner unter
 * zwei Dateisystemen, steht er zweimal in der Datenbank, mit getrennten Tags,
 * Bewertungen und KI-Daten. Einhängen führt das zusammen:
 * <ul>
 * <li>Hat ein Eintrag ein Gegenstück mit gleichem Pfad im äußeren Dateisystem, wandern
 * Tags (vereinigt), Bewertungen (bei beiden die neuere), KI-Analysen, Vorschläge und die
 * Gesichtsprüfung dorthin; der doppelte Eintrag fällt weg.</li>
 * <li>Ohne Gegenstück zieht der Eintrag samt Vorschau und Hash ins äußere Dateisystem um.</li>
 * <li>KI-Sperren gelten danach im äußeren Dateisystem.</li>
 * <li>Das innere Dateisystem bleibt als Verknüpfung ({@link #LINK}) oben im Baum und
 * öffnet den Ordner im äußeren.</li>
 * </ul>
 * Die Dateien auf der Platte bleiben unberührt.
 */
@Service
public class FileSystemMergeService {

    private static final Logger log = LoggerFactory.getLogger(FileSystemMergeService.class);

    /** Typ einer Verknüpfung: steht oben im Baum, hat keine eigenen Einträge. */
    public static final String LINK = "link";

    private static final int CHUNK = 500;

    private final FileSystemRepository fileSystems;
    private final FileNodeRepository fileNodes;
    private final FileSystemService fileSystemService;
    private final TransactionTemplate tx;
    private final DriveInfoChanges driveInfoChanges;

    @PersistenceContext
    private EntityManager em;

    public FileSystemMergeService(FileSystemRepository fileSystems, FileNodeRepository fileNodes,
            FileSystemService fileSystemService, PlatformTransactionManager transactionManager,
            DriveInfoChanges driveInfoChanges) {
        this.driveInfoChanges = driveInfoChanges;
        this.fileSystems = fileSystems;
        this.fileNodes = fileNodes;
        this.fileSystemService = fileSystemService;
        this.tx = new TransactionTemplate(transactionManager);
    }

    /**
     * Was das Einhängen getan hat.
     *
     * @param merged  Einträge, die mit ihrem Gegenstück zusammengeführt wurden
     * @param moved   Einträge ohne Gegenstück, die ins äußere Dateisystem umgezogen sind
     * @param link    ob das innere Dateisystem als Verknüpfung stehen bleibt (sonst: gleicher Ordner, entfernt)
     */
    public record Result(String inner, String outer, int merged, int moved, boolean link) {
        public String summary() {
            StringBuilder text = new StringBuilder("„").append(inner).append("“ in „").append(outer).append("“ eingehängt");
            if (merged + moved > 0) {
                text.append(": ").append(merged + moved).append(merged + moved == 1 ? " Eintrag" : " Einträge")
                        .append(" übernommen");
                if (merged > 0) {
                    text.append(", davon ").append(merged).append(" mit dem vorhandenen zusammengeführt");
                }
            }
            return text.append(link ? ". „" + inner + "“ ist jetzt eine Verknüpfung." : ".").toString();
        }
    }

    /** Alle Dateisysteme und Verknüpfungen, die oben im Baum stehen. */
    public List<FileSystem> roots() {
        List<FileSystem> roots = new ArrayList<>(fileSystems.findAllByType("system"));
        roots.addAll(fileSystems.findAllByType(LINK));
        return roots;
    }

    /** Das Dateisystem, in dem {@code fs} liegt (das tiefste), oder leer. */
    public Optional<FileSystem> container(FileSystem fs) {
        if (!"system".equals(fs.getType())) return Optional.empty();
        return fileSystems.findAllByType("system").stream()
                .filter(other -> !other.getId().equals(fs.getId()))
                .filter(other -> contains(other.getAddress(), fs.getAddress()))
                .max(Comparator.comparingInt(other -> base(other.getAddress()).length()));
    }

    /** Dateisysteme, die in {@code fs} liegen (oder auf denselben Ordner zeigen). */
    public List<FileSystem> contained(FileSystem fs) {
        return fileSystems.findAllByType("system").stream()
                .filter(other -> !other.getId().equals(fs.getId()))
                .filter(other -> contains(fs.getAddress(), other.getAddress()))
                .filter(other -> container(other).map(c -> c.getId().equals(fs.getId())).orElse(false))
                .toList();
    }

    /**
     * {@code inner} liegt in {@code outer} oder ist derselbe Ordner. Windows-Pfade ohne
     * Rücksicht auf Groß- und Kleinschreibung, „\“ und „/“ gleichermaßen.
     */
    public static boolean contains(String outer, String inner) {
        String o = key(outer);
        String i = key(inner);
        return i.equals(o) || i.startsWith(o + "\\") || i.startsWith(o + "/") || o.isEmpty() && i.startsWith("/");
    }

    private static String key(String address) {
        String b = base(address);
        return windows(address) ? b.toLowerCase(Locale.ROOT).replace('/', '\\') : b;
    }

    /** Adresse ohne Trenner am Ende („P:\“ → „P:“, „/“ → „“). */
    static String base(String address) {
        return address.strip().replaceAll("[\\\\/]+$", "");
    }

    private static boolean windows(String address) {
        return address.contains("\\") || address.length() >= 2 && address.charAt(1) == ':';
    }

    /**
     * Hängt {@code inner} in {@code outer} ein. Kann bei vielen Einträgen dauern, deshalb
     * im Hintergrund aufrufen; {@code progress} bekommt die Zahl der erledigten Einträge.
     */
    public Result merge(FileSystem inner, FileSystem outer, IntConsumer progress) {
        if (!"system".equals(inner.getType()) || !"system".equals(outer.getType())) {
            throw new IllegalArgumentException("Nur Dateisysteme lassen sich einhängen");
        }
        if (inner.getId().equals(outer.getId()) || !contains(outer.getAddress(), inner.getAddress())) {
            throw new IllegalArgumentException("„" + inner.getName() + "“ liegt nicht in „" + outer.getName() + "“");
        }
        boolean sameFolder = key(outer.getAddress()).equals(key(inner.getAddress()));
        FileNode twinRoot = sameFolder ? outer : ensureFolder(outer, inner.getAddress());

        String innerBase = base(inner.getAddress());
        String twinBase = base(twinRoot.getAddress());
        boolean windows = windows(outer.getAddress());

        // Gegenstücke im äußeren Dateisystem: Pfad → Id
        Map<String, Long> twins = new HashMap<>();
        for (Object[] row : em.createQuery("SELECT f.id, f.address FROM FileNode f WHERE f.system = :system "
                + "AND (LOCATE(:win, f.address) = 1 OR LOCATE(:unix, f.address) = 1)", Object[].class)
                .setParameter("system", outer.getSystem())
                .setParameter("win", twinBase + "\\")
                .setParameter("unix", twinBase + "/")
                .getResultList()) {
            String address = (String) row[1];
            twins.putIfAbsent(address, (Long) row[0]);
            if (windows) twins.putIfAbsent(address.toLowerCase(Locale.ROOT), (Long) row[0]);
        }

        // Einträge des inneren Dateisystems, Eltern vor Kindern
        List<Object[]> own = em.createQuery("SELECT f.id, f.address FROM FileNode f WHERE f.system = :system "
                + "AND f.id <> :root", Object[].class)
                .setParameter("system", inner.getSystem())
                .setParameter("root", inner.getId())
                .getResultList();
        own.sort(Comparator.comparingInt(row -> ((String) row[1]).length()));

        List<long[]> pairs = new ArrayList<>();
        List<Long> movers = new ArrayList<>();
        for (Object[] row : own) {
            String address = (String) row[1];
            if (!address.startsWith(innerBase)) continue; // Altlast außerhalb des Ordners: bleibt liegen
            String twinAddress = twinBase + address.substring(innerBase.length());
            Long twin = twins.get(twinAddress);
            if (twin == null && windows) twin = twins.get(twinAddress.toLowerCase(Locale.ROOT));
            if (twin != null) {
                pairs.add(new long[] {(Long) row[0], twin});
            } else {
                movers.add((Long) row[0]);
            }
        }

        int[] done = {0};
        // Ohne Gegenstück: umziehen (Pfad mit der Schreibweise des äußeren Dateisystems)
        for (int from = 0; from < movers.size(); from += CHUNK) {
            List<Long> chunk = movers.subList(from, Math.min(from + CHUNK, movers.size()));
            tx.executeWithoutResult(status -> em.createQuery("UPDATE FileNode f SET f.system = :system, "
                    + "f.address = CONCAT(:base, SUBSTRING(f.address, :from)) WHERE f.id IN :ids")
                    .setParameter("system", outer.getSystem())
                    .setParameter("base", twinBase)
                    .setParameter("from", innerBase.length() + 1)
                    .setParameter("ids", chunk)
                    .executeUpdate());
            done[0] += chunk.size();
            progress.accept(done[0]);
        }
        // Mit Gegenstück: Daten hinüber, doppelten Eintrag löschen
        for (int from = 0; from < pairs.size(); from += CHUNK) {
            List<long[]> chunk = pairs.subList(from, Math.min(from + CHUNK, pairs.size()));
            tx.executeWithoutResult(status -> {
                for (long[] pair : chunk) {
                    carryOver(pair[0], pair[1]);
                }
                em.createQuery("DELETE FROM FileNode f WHERE f.id IN :ids")
                        .setParameter("ids", chunk.stream().map(p -> p[0]).toList())
                        .executeUpdate();
            });
            done[0] += chunk.size();
            progress.accept(done[0]);
        }

        Long twinRootId = twinRoot.getId();
        tx.executeWithoutResult(status -> {
            moveLocks(inner.getSystem(), innerBase, outer.getSystem(), twinBase);
            carryOver(inner.getId(), twinRootId);
            if (sameFolder) {
                em.createQuery("DELETE FROM FileSystem f WHERE f.id = :id").setParameter("id", inner.getId())
                        .executeUpdate();
            } else {
                em.createQuery("UPDATE FileSystem f SET f.type = :link, f.address = :address WHERE f.id = :id")
                        .setParameter("link", LINK)
                        .setParameter("address", twinRoot.getAddress())
                        .setParameter("id", inner.getId())
                        .executeUpdate();
            }
        });
        em.clear();
        Result result = new Result(inner.getName(), outer.getName(), pairs.size(), movers.size(), !sameFolder);
        // umgezogene Infos per Massen-Update: das Laufwerk einmal ganz abgleichen
        driveInfoChanges.full(outer.getSystem());
        log.info("{} ({}) in {} ({}) eingehängt: {} zusammengeführt, {} umgezogen", inner.getSystem(),
                inner.getAddress(), outer.getSystem(), outer.getAddress(), result.merged(), result.moved());
        return result;
    }

    /**
     * Den Ordner im äußeren Dateisystem finden; fehlende Ebenen scannen wie beim
     * Aufklappen, und was der Scan nicht findet (Laufwerk gerade nicht da), anlegen.
     */
    private FileNode ensureFolder(FileSystem outer, String innerAddress) {
        String outerBase = base(outer.getAddress());
        String rest = base(innerAddress).substring(outerBase.length()).replaceAll("^[\\\\/]+", "");
        char sep = windows(outer.getAddress()) ? '\\' : '/';
        FileNode node = outer;
        String current = outerBase;
        for (String name : rest.split("[\\\\/]+")) {
            if (name.isEmpty()) continue;
            String address = current + sep + name;
            FileNode child = find(outer.getSystem(), address);
            if (child == null) {
                try {
                    fileSystemService.scanSync(node);
                } catch (NoSuchFileException e) {
                    // Laufwerk nicht da: Ebene unten anlegen
                }
                child = find(outer.getSystem(), address);
            }
            if (child == null) {
                child = fileSystemService.createDirectory(name, outer.getSystem(), address, "", LocalDate.now());
            }
            node = child;
            current = base(child.getAddress());
        }
        return node;
    }

    private @Nullable FileNode find(String system, String address) {
        FileNode node = fileNodes.findBySystemAndAddress(system, address);
        return node != null || !windows(address) ? node : fileNodes.findFirstBySystemAndAddressIgnoreCase(system, address);
    }

    /** Tags, Bewertungen und KI-Daten von {@code from} auf {@code to} übertragen. */
    private void carryOver(long from, long to) {
        native_("INSERT INTO file_node_tag (file_node_id, tag_id) SELECT :to, tag_id FROM file_node_tag "
                + "WHERE file_node_id = :from AND tag_id NOT IN (SELECT tag_id FROM file_node_tag WHERE file_node_id = :to)",
                from, to);
        native_("DELETE FROM file_node_tag WHERE file_node_id = :from", from, to);

        // Bewertung: hat derselbe Benutzer beide bewertet, gilt die neuere
        native_("DELETE FROM file_vote v WHERE v.file_node_id = :to AND EXISTS (SELECT 1 FROM file_vote o "
                + "WHERE o.file_node_id = :from AND o.user_id = v.user_id "
                + "AND COALESCE(o.voted_at, TIMESTAMP '1970-01-01 00:00:00') > COALESCE(v.voted_at, TIMESTAMP '1970-01-01 00:00:00'))",
                from, to);
        moveRows("file_vote", "o.user_id = s.user_id", from, to);
        moveRows("ai_analysis", "o.user_id = s.user_id", from, to);
        moveRows("tag_suggestion", "o.user_id = s.user_id AND o.path = s.path", from, to);
        moveRows("face_check", "1 = 1", from, to);
    }

    /** Zeilen von {@code from} nach {@code to} umhängen, soweit {@code to} nicht schon eine gleiche hat; Rest löschen. */
    private void moveRows(String table, String same, long from, long to) {
        native_("UPDATE " + table + " s SET file_node_id = :to WHERE s.file_node_id = :from AND NOT EXISTS "
                + "(SELECT 1 FROM " + table + " o WHERE o.file_node_id = :to AND " + same + ")", from, to);
        native_("DELETE FROM " + table + " WHERE file_node_id = :from", from, to);
    }

    private void native_(String sql, long from, long to) {
        var query = em.createNativeQuery(sql);
        if (sql.contains(":from")) query.setParameter("from", from);
        if (sql.contains(":to")) query.setParameter("to", to);
        query.executeUpdate();
    }

    /** KI-Sperren aus dem inneren ins äußere Dateisystem; gibt es dort schon dieselbe, fällt die innere weg. */
    private void moveLocks(String innerSystem, String innerBase, String outerSystem, String twinBase) {
        List<Object[]> locks = em.createQuery("SELECT l.id, l.address FROM AiLock l WHERE l.system = :system",
                Object[].class).setParameter("system", innerSystem).getResultList();
        for (Object[] lock : locks) {
            String address = (String) lock[1];
            if (!address.startsWith(innerBase)) continue;
            String target = twinBase + address.substring(innerBase.length());
            long existing = em.createQuery("SELECT COUNT(l) FROM AiLock l WHERE l.system = :system AND l.address = :address",
                    Long.class).setParameter("system", outerSystem).setParameter("address", target).getSingleResult();
            if (existing > 0) {
                em.createQuery("DELETE FROM AiLock l WHERE l.id = :id").setParameter("id", lock[0]).executeUpdate();
            } else {
                em.createQuery("UPDATE AiLock l SET l.system = :system, l.address = :address WHERE l.id = :id")
                        .setParameter("system", outerSystem).setParameter("address", target)
                        .setParameter("id", lock[0]).executeUpdate();
            }
        }
    }
}
