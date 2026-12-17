package consulting.segieth.vfs.service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import consulting.segieth.vfs.domain.FileNode;
import consulting.segieth.vfs.domain.FileNodeRepository;
import consulting.segieth.vfs.domain.Tag;
import consulting.segieth.vfs.domain.TagRepository;
import de.witchcafe.auth.AppUserInfo;

@Service
public class TagService {

    private final TagRepository tagRepository;
    private final FileNodeRepository fileNodeRepository;

    public TagService(TagRepository tagRepository, FileNodeRepository fileNodeRepository) {
        this.tagRepository = tagRepository;
        this.fileNodeRepository = fileNodeRepository;
    }

    /** Owner-ID für Abfragen; ohne Anmeldung passt sie auf keinen Tag, es bleiben die öffentlichen */
    private static String ownerId(@Nullable AppUserInfo user) {
        return user == null ? "" : user.getUserId().toString();
    }

    /** Root-Tags für einen User (eigene + öffentliche); user == null: nur öffentliche */
    public List<Tag> getRootTags(@Nullable AppUserInfo user) {
        return tagRepository.findRootTagsForUser(ownerId(user));
    }

    /** Kinder eines Tags für einen User; user == null: nur öffentliche */
    public List<Tag> getChildren(Tag parent, @Nullable AppUserInfo user) {
        return tagRepository.findChildrenForUser(parent, ownerId(user));
    }

    /** Alle Tags für einen User — für Autocomplete/Picker; user == null: nur öffentliche */
    public List<Tag> getAllTags(@Nullable AppUserInfo user) {
        return tagRepository.findAllForUser(ownerId(user));
    }

    /** Neuen Tag anlegen */
    @Transactional
    public Tag createTag(String name, Tag parent, AppUserInfo user, boolean isPublic) {
        return createTag(name, parent, user.getUserId().toString(), isPublic);
    }

    /** Neuen Tag für eine Owner-ID anlegen; gibt es ihn schon, den vorhandenen. */
    @Transactional
    public Tag createTag(String name, @Nullable Tag parent, String userId, boolean isPublic) {
        Optional<Tag> existing = parent == null
                ? tagRepository.findRootTagByNameAndOwnerUserId(name, userId)
                : tagRepository.findByNameAndParentAndOwnerUserId(name, parent, userId);
        if (existing.isPresent()) return existing.get();
        Tag tag = new Tag(name, parent, userId, isPublic);
        return tagRepository.save(tag);
    }

    /** Tag umbenennen */
    @Transactional
    public Tag renameTag(Tag tag, String newName) {
        tag.setName(newName);
        return tagRepository.save(tag);
    }

    /** Tag löschen (entfernt auch alle FileNode-Verknüpfungen) */
    @Transactional
    public void deleteTag(Tag tag) {
        tagRepository.delete(tag);
    }

    /** Tag als öffentlich/privat markieren */
    @Transactional
    public Tag setPublic(Tag tag, boolean isPublic) {
        tag.setPublic(isPublic);
        return tagRepository.save(tag);
    }

    /** Tag einer Datei hinzufügen */
    @Transactional
    public void addTag(FileNode node, Tag tag) {
        // Lazy-Liste laden
        FileNode managed = fileNodeRepository.findById(node.getId()).orElse(node);
        managed.addTag(tag);
        fileNodeRepository.save(managed);
    }

    /** Tag von einer Datei entfernen */
    @Transactional
    public void removeTag(FileNode node, Tag tag) {
        FileNode managed = fileNodeRepository.findById(node.getId()).orElse(node);
        managed.removeTag(tag);
        fileNodeRepository.save(managed);
    }

    /**
     * Tag an viele Knoten auf einmal hängen, in einer Transaktion.
     * @return wie viele ihn neu bekommen haben
     */
    @Transactional
    public int addTagToAll(Collection<? extends FileNode> nodes, Tag tag) {
        Tag managedTag = tagRepository.getReferenceById(tag.getId());
        int added = 0;
        for (FileNode node : fileNodeRepository.findAllById(ids(nodes))) {
            if (node.getTags().stream().noneMatch(t -> t.getId().equals(tag.getId()))) {
                node.getTags().add(managedTag);
                added++;
            }
        }
        return added;
    }

    /**
     * Tag von vielen Knoten auf einmal entfernen, in einer Transaktion.
     * @return bei wie vielen er entfernt wurde
     */
    @Transactional
    public int removeTagFromAll(Collection<? extends FileNode> nodes, Tag tag) {
        int removed = 0;
        for (FileNode node : fileNodeRepository.findAllById(ids(nodes))) {
            if (node.getTags().removeIf(t -> t.getId().equals(tag.getId()))) removed++;
        }
        return removed;
    }

    /** Tag-ID → wie viele der Knoten ihn tragen (nur Tags, die mindestens einer trägt). */
    @Transactional(readOnly = true)
    public Map<Long, Long> countTags(Collection<? extends FileNode> nodes) {
        Map<Long, Long> counts = new HashMap<>();
        List<Long> ids = ids(nodes);
        if (ids.isEmpty()) return counts;
        for (Object[] row : fileNodeRepository.countTagsOf(ids)) {
            counts.put((Long) row[0], (Long) row[1]);
        }
        return counts;
    }

    /**
     * Tags, die ein Knoten von seinen Ordnern erbt (ein Tag am Ordner gilt für alles darin),
     * soweit der User sie sehen darf; ohne die, die er selbst trägt.
     */
    @Transactional(readOnly = true)
    public List<Tag> getInheritedTags(FileNode node, @Nullable AppUserInfo user) {
        List<String> ancestors = ancestorAddresses(node.getAddress());
        if (ancestors.isEmpty()) return List.of();
        String owner = ownerId(user);
        Set<Long> own = new HashSet<>();
        getTagsForNode(node).forEach(t -> own.add(t.getId()));
        Map<Long, Tag> inherited = new LinkedHashMap<>();
        for (FileNode folder : fileNodeRepository.findBySystemAndAddressIn(node.getSystem(), ancestors)) {
            for (Tag t : folder.getTags()) {
                if ((t.isPublic() || owner.equals(t.getOwnerUserId())) && !own.contains(t.getId())) {
                    inherited.putIfAbsent(t.getId(), t);
                }
            }
        }
        return new ArrayList<>(inherited.values());
    }

    /**
     * Adressen aller Ordner über einer Datei, Windows- und Unix-Pfade:
     * {@code D:\Fotos\Kreta\a.jpg} → {@code D:\Fotos\Kreta}, {@code D:\Fotos}, {@code D:}, {@code D:\}.
     */
    static List<String> ancestorAddresses(String address) {
        List<String> result = new ArrayList<>();
        for (int i = address.length() - 1; i > 0; i--) {
            char c = address.charAt(i);
            if (c == '\\' || c == '/') {
                result.add(address.substring(0, i));
                result.add(address.substring(0, i + 1)); // mit Trenner am Ende, für Wurzeln wie D:\
            }
        }
        if (address.startsWith("/")) result.add("/");
        return result;
    }

    private static List<Long> ids(Collection<? extends FileNode> nodes) {
        return nodes.stream().map(FileNode::getId).filter(java.util.Objects::nonNull).distinct().toList();
    }

    /** Tags einer Datei laden */
    public List<Tag> getTagsForNode(FileNode node) {
        FileNode managed = fileNodeRepository.findById(node.getId()).orElse(node);
        return managed.getTags();
    }

    /** Tags einer Datei, die der User sehen darf (eigene + öffentliche); user == null: nur öffentliche */
    public List<Tag> getVisibleTagsForNode(FileNode node, @Nullable AppUserInfo user) {
        String owner = ownerId(user);
        return getTagsForNode(node).stream()
                .filter(t -> t.isPublic() || owner.equals(t.getOwnerUserId()))
                .toList();
    }

    /** Dateien unter einem Tag — via Repository Query statt lazy Collection */
    public List<FileNode> getFilesForTag(Tag tag) {
        return fileNodeRepository.findByTag(tag);
    }

    /** Hat ein Tag Kinder oder getaggte Dateien? */
    public boolean hasChildren(Tag tag, @Nullable AppUserInfo user) {
        if (!getChildren(tag, user).isEmpty()) return true;
        return fileNodeRepository.countByTag(tag) > 0;
    }
}
