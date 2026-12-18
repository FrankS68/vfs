package consulting.segieth.vfs.drive;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

import org.springframework.stereotype.Component;

import consulting.segieth.vfs.ai.AiAnalysis;
import consulting.segieth.vfs.ai.AiAnalysisRepository;
import consulting.segieth.vfs.ai.AiLock;
import consulting.segieth.vfs.ai.AiLockRepository;
import consulting.segieth.vfs.ai.FaceCheck;
import consulting.segieth.vfs.ai.FaceCheckRepository;
import consulting.segieth.vfs.ai.TagSuggestion;
import consulting.segieth.vfs.ai.TagSuggestion.Status;
import consulting.segieth.vfs.ai.TagSuggestionRepository;
import consulting.segieth.vfs.domain.FileNode;
import consulting.segieth.vfs.domain.FileNodeRepository;
import consulting.segieth.vfs.domain.FileVote;
import consulting.segieth.vfs.domain.FileVote.Vote;
import consulting.segieth.vfs.domain.FileVoteRepository;
import consulting.segieth.vfs.domain.Tag;
import consulting.segieth.vfs.service.TagService;
import jakarta.persistence.EntityManager;

/**
 * Liest einen Teil der Infos zu einer Datei als Felder für die Laufwerksdatei und übernimmt
 * Felder von einem anderen Rechner: ersetzen ({@code =}) oder zusammenführen ({@code +}).
 * Läuft immer innerhalb einer Transaktion von {@link DriveInfoService}.
 */
@Component
class DriveInfoParts {

    private static final String OPEN = "offen:";
    private static final String REJECTED = "abgelehnt:";

    private final FileNodeRepository nodes;
    private final FileVoteRepository votes;
    private final AiAnalysisRepository analyses;
    private final TagSuggestionRepository suggestions;
    private final FaceCheckRepository faces;
    private final AiLockRepository locks;
    private final TagService tagService;
    private final EntityManager em;

    DriveInfoParts(FileNodeRepository nodes, FileVoteRepository votes, AiAnalysisRepository analyses,
            TagSuggestionRepository suggestions, FaceCheckRepository faces, AiLockRepository locks,
            TagService tagService, EntityManager em) {
        this.nodes = nodes;
        this.votes = votes;
        this.analyses = analyses;
        this.suggestions = suggestions;
        this.faces = faces;
        this.locks = locks;
        this.tagService = tagService;
        this.em = em;
    }

    // ── lesen ────────────────────────────────────────────────────

    List<String> read(FileNode node, String part) {
        String user = DriveInfoFile.user(part);
        if (part.startsWith(DriveInfoFile.TAGS)) {
            return node.getTags().stream()
                    .filter(t -> user.equals(t.getOwnerUserId()))
                    .map(DriveInfoParts::tagField)
                    .sorted()
                    .toList();
        }
        if (part.startsWith(DriveInfoFile.VOTE)) {
            return votes.findByFileNodeAndUserId(node, user)
                    .map(v -> List.of(v.getVote().name(), v.getUserName() == null ? "" : v.getUserName()))
                    .orElse(List.of());
        }
        if (part.startsWith(DriveInfoFile.AI)) {
            return analyses.findByFileNodeIdAndUserId(node.getId(), user)
                    .map(a -> List.of(a.getModel()))
                    .orElse(List.of());
        }
        if (part.startsWith(DriveInfoFile.SUGGESTIONS)) {
            return suggestions.findByFileNodeIdAndUserId(node.getId(), user).stream()
                    .map(s -> (s.getStatus() == Status.REJECTED ? REJECTED : OPEN) + s.getPath())
                    .sorted()
                    .toList();
        }
        if (part.equals(DriveInfoFile.FACE)) {
            return faces.findByFileNodeId(node.getId())
                    .map(f -> List.of(f.isFace() ? "ja" : "nein", Float.toString(f.getScore())))
                    .orElse(List.of());
        }
        if (part.equals(DriveInfoFile.LOCK)) {
            return readLock(node.getSystem(), node.getAddress());
        }
        return List.of();
    }

    List<String> readLock(String system, String address) {
        return locks.findBySystemAndAddress(system, address).map(l -> List.of(l.getLockedBy())).orElse(List.of());
    }

    /** Alle Teile mit Daten zu Dateien eines Laufwerks: Knoten → Teile. */
    Map<Long, Set<String>> partsWithData(String system) {
        Map<Long, Set<String>> result = new HashMap<>();
        collect(result, DriveInfoFile.TAGS,
                "SELECT f.id, t.ownerUserId FROM FileNode f JOIN f.tags t WHERE f.system = :system", system);
        collect(result, DriveInfoFile.VOTE,
                "SELECT v.fileNode.id, v.userId FROM FileVote v WHERE v.fileNode.system = :system", system);
        collect(result, DriveInfoFile.AI,
                "SELECT a.fileNodeId, a.userId FROM AiAnalysis a WHERE a.fileNodeId IN "
                        + "(SELECT f.id FROM FileNode f WHERE f.system = :system)", system);
        collect(result, DriveInfoFile.SUGGESTIONS,
                "SELECT s.fileNodeId, s.userId FROM TagSuggestion s WHERE s.fileNodeId IN "
                        + "(SELECT f.id FROM FileNode f WHERE f.system = :system)", system);
        collect(result, DriveInfoFile.FACE,
                "SELECT c.fileNodeId, '' FROM FaceCheck c WHERE c.fileNodeId IN "
                        + "(SELECT f.id FROM FileNode f WHERE f.system = :system)", system);
        return result;
    }

    List<AiLock> locks(String system) {
        return locks.findBySystem(system);
    }

    private void collect(Map<Long, Set<String>> result, String prefix, String jpql, String system) {
        List<Object[]> rows = em.createQuery(jpql, Object[].class).setParameter("system", system).getResultList();
        for (Object[] row : rows) {
            String part = prefix.endsWith("/") ? prefix + row[1] : prefix;
            result.computeIfAbsent((Long) row[0], k -> new TreeSet<>()).add(part);
        }
    }

    // ── übernehmen ───────────────────────────────────────────────

    /**
     * Übernimmt die Felder eines anderen Rechners.
     * @return beim Zusammenführen: hat dieser Rechner danach mehr als der andere?
     */
    boolean apply(FileNode node, String part, boolean merge, LocalDateTime changed, List<String> data) {
        String user = DriveInfoFile.user(part);
        if (part.startsWith(DriveInfoFile.TAGS)) applyTags(node, user, merge, data);
        else if (part.startsWith(DriveInfoFile.VOTE)) applyVote(node, user, merge, changed, data);
        else if (part.startsWith(DriveInfoFile.AI)) applyAnalysis(node, user, merge, changed, data);
        else if (part.startsWith(DriveInfoFile.SUGGESTIONS)) applySuggestions(node, user, merge, data);
        else if (part.equals(DriveInfoFile.FACE)) applyFace(node, merge, changed, data);
        else if (part.equals(DriveInfoFile.LOCK)) return applyLock(node.getSystem(), node.getAddress(), merge, changed, data);
        em.flush();
        return merge && !read(node, part).equals(data);
    }

    boolean applyLock(String system, String address, boolean merge, LocalDateTime changed, List<String> data) {
        Optional<AiLock> existing = locks.findBySystemAndAddress(system, address);
        if (data.isEmpty()) {
            if (!merge) existing.ifPresent(locks::delete);
        } else if (existing.isEmpty()) {
            locks.save(new AiLock(system, address, data.get(0), changed));
        }
        em.flush();
        return merge && !readLock(system, address).equals(data);
    }

    private void applyTags(FileNode node, String owner, boolean merge, List<String> data) {
        Map<String, Boolean> wanted = new LinkedHashMap<>();
        for (String field : data) {
            boolean isPublic = field.startsWith("+");
            String path = field.startsWith("\\") || isPublic ? field.substring(1) : field;
            if (!path.isBlank()) wanted.put(path, isPublic);
        }
        List<Tag> own = node.getTags().stream().filter(t -> owner.equals(t.getOwnerUserId())).toList();
        if (!merge) {
            for (Tag t : own) {
                if (!wanted.containsKey(t.getFullPath())) node.removeTag(t);
            }
        }
        wanted.forEach((path, isPublic) -> {
            Tag tag = ensureTag(path, owner, isPublic);
            if (!merge && tag.isPublic() != isPublic) tag.setPublic(isPublic);
            node.addTag(tag);
        });
        nodes.save(node);
    }

    private Tag ensureTag(String path, String owner, boolean isPublic) {
        Tag parent = null;
        for (String name : path.split("/")) {
            if (name.isBlank()) continue;
            parent = tagService.createTag(name, parent, owner, isPublic);
        }
        return parent;
    }

    private void applyVote(FileNode node, String user, boolean merge, LocalDateTime changed, List<String> data) {
        Optional<FileVote> existing = votes.findByFileNodeAndUserId(node, user);
        if (data.isEmpty()) {
            if (!merge) existing.ifPresent(votes::delete);
            return;
        }
        Vote vote;
        try {
            vote = Vote.valueOf(data.get(0));
        } catch (IllegalArgumentException e) {
            return;
        }
        String name = data.size() > 1 ? data.get(1) : "";
        if (existing.isEmpty()) {
            FileVote v = new FileVote(node, user, name.isBlank() ? null : name, vote);
            v.restore(vote, changed, name);
            votes.save(v);
        } else if (!merge || existing.get().getVotedAt() == null || existing.get().getVotedAt().isBefore(changed)) {
            existing.get().restore(vote, changed, name);
        }
    }

    private void applyAnalysis(FileNode node, String user, boolean merge, LocalDateTime changed, List<String> data) {
        Optional<AiAnalysis> existing = analyses.findByFileNodeIdAndUserId(node.getId(), user);
        if (data.isEmpty()) {
            if (!merge) existing.ifPresent(analyses::delete);
        } else if (existing.isEmpty()) {
            AiAnalysis a = new AiAnalysis(node.getId(), user, data.get(0));
            a.restore(data.get(0), changed);
            analyses.save(a);
        } else if (!merge || existing.get().getAnalyzedAt().isBefore(changed)) {
            existing.get().restore(data.get(0), changed);
        }
    }

    private void applySuggestions(FileNode node, String user, boolean merge, List<String> data) {
        Map<String, Status> wanted = new LinkedHashMap<>();
        for (String field : data) {
            if (field.startsWith(OPEN)) wanted.put(field.substring(OPEN.length()), Status.OPEN);
            else if (field.startsWith(REJECTED)) wanted.put(field.substring(REJECTED.length()), Status.REJECTED);
        }
        List<TagSuggestion> existing = new ArrayList<>(suggestions.findByFileNodeIdAndUserId(node.getId(), user));
        for (TagSuggestion s : existing) {
            Status status = wanted.remove(s.getPath());
            if (status == null) {
                if (!merge) suggestions.delete(s);
            } else if (!merge || status == Status.REJECTED) {
                s.setStatus(status);
            }
        }
        wanted.forEach((path, status) -> {
            TagSuggestion s = new TagSuggestion(node.getId(), user, path);
            s.setStatus(status);
            suggestions.save(s);
        });
    }

    private void applyFace(FileNode node, boolean merge, LocalDateTime changed, List<String> data) {
        Optional<FaceCheck> existing = faces.findByFileNodeId(node.getId());
        if (data.isEmpty()) {
            if (!merge) existing.ifPresent(faces::delete);
            return;
        }
        if (existing.isPresent() && merge) return;
        boolean face = "ja".equals(data.get(0));
        float score;
        try {
            score = data.size() > 1 ? Float.parseFloat(data.get(1)) : (face ? 1f : 0f);
        } catch (NumberFormatException e) {
            score = face ? 1f : 0f;
        }
        existing.ifPresent(f -> {
            faces.delete(f);
            faces.flush();
        });
        faces.save(new FaceCheck(node.getId(), face, score, changed));
    }

    /** Tag als Feld: öffentliche mit {@code +} davor. */
    static String tagField(Tag tag) {
        String path = tag.getFullPath();
        String escaped = path.startsWith("+") || path.startsWith("\\") ? "\\" + path : path;
        return tag.isPublic() ? "+" + path : escaped;
    }
}
