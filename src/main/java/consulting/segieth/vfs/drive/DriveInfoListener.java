package consulting.segieth.vfs.drive;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.event.spi.EventType;
import org.hibernate.event.spi.PostCollectionRecreateEvent;
import org.hibernate.event.spi.PostCollectionRecreateEventListener;
import org.hibernate.event.spi.PostCollectionUpdateEvent;
import org.hibernate.event.spi.PostCollectionUpdateEventListener;
import org.hibernate.event.spi.PostDeleteEvent;
import org.hibernate.event.spi.PostDeleteEventListener;
import org.hibernate.event.spi.PostInsertEvent;
import org.hibernate.event.spi.PostInsertEventListener;
import org.hibernate.event.spi.PostUpdateEvent;
import org.hibernate.event.spi.PostUpdateEventListener;
import org.hibernate.event.spi.PreCollectionRemoveEvent;
import org.hibernate.event.spi.PreCollectionRemoveEventListener;
import org.hibernate.persister.entity.EntityPersister;
import org.springframework.stereotype.Component;

import consulting.segieth.vfs.ai.AiAnalysis;
import consulting.segieth.vfs.ai.AiLock;
import consulting.segieth.vfs.ai.FaceCheck;
import consulting.segieth.vfs.ai.TagSuggestion;
import consulting.segieth.vfs.domain.FileNode;
import consulting.segieth.vfs.domain.FileVote;
import consulting.segieth.vfs.domain.Tag;
import jakarta.annotation.PostConstruct;
import jakarta.persistence.EntityManagerFactory;

/**
 * Bemerkt jede Änderung an Tags, Bewertungen, KI-Daten, Gesichtern und Sperren, egal von
 * welcher Stelle in VFS, und meldet sie an {@link DriveInfoChanges}.
 */
@Component
class DriveInfoListener implements PostInsertEventListener, PostUpdateEventListener, PostDeleteEventListener,
        PostCollectionRecreateEventListener, PostCollectionUpdateEventListener, PreCollectionRemoveEventListener {

    private final EntityManagerFactory emf;
    private final DriveInfoChanges changes;

    DriveInfoListener(EntityManagerFactory emf, DriveInfoChanges changes) {
        this.emf = emf;
        this.changes = changes;
    }

    @PostConstruct
    void register() {
        var registry = emf.unwrap(SessionFactoryImplementor.class).getEventListenerRegistry();
        registry.appendListeners(EventType.POST_INSERT, this);
        registry.appendListeners(EventType.POST_UPDATE, this);
        registry.appendListeners(EventType.POST_DELETE, this);
        registry.appendListeners(EventType.POST_COLLECTION_RECREATE, this);
        registry.appendListeners(EventType.POST_COLLECTION_UPDATE, this);
        registry.appendListeners(EventType.PRE_COLLECTION_REMOVE, this);
    }

    @Override
    public boolean requiresPostCommitHandling(EntityPersister persister) {
        return false;
    }

    @Override
    public void onPostInsert(PostInsertEvent event) {
        changed(event.getEntity());
    }

    @Override
    public void onPostUpdate(PostUpdateEvent event) {
        Object entity = event.getEntity();
        if (entity instanceof FileNode node) {
            int[] dirty = event.getDirtyProperties();
            String[] names = event.getPersister().getPropertyNames();
            if (dirty == null) return;
            for (int i : dirty) {
                if ("address".equals(names[i])) {
                    changes.moved(node.getId());
                    return;
                }
            }
            return;
        }
        changed(entity);
    }

    @Override
    public void onPostDelete(PostDeleteEvent event) {
        // eine gelöschte Datei braucht keine Einträge mehr; andere Rechner merken es beim Einlesen
        if (!(event.getEntity() instanceof FileNode)) changed(event.getEntity());
    }

    private void changed(Object entity) {
        switch (entity) {
            case FileVote v -> changes.part(v.getFileNode().getId(), DriveInfoFile.VOTE + v.getUserId());
            case AiAnalysis a -> changes.part(a.getFileNodeId(), DriveInfoFile.AI + a.getUserId());
            case TagSuggestion s -> changes.part(s.getFileNodeId(), DriveInfoFile.SUGGESTIONS + s.getUserId());
            case FaceCheck f -> changes.part(f.getFileNodeId(), DriveInfoFile.FACE);
            case AiLock l -> changes.lock(l.getSystem(), l.getAddress());
            default -> { }
        }
    }

    // ── Tags einer Datei ────────────────────────────────────────

    @Override
    public void onPostRecreateCollection(PostCollectionRecreateEvent event) {
        tags(event.getAffectedOwnerOrNull(), event.getCollection(), true);
    }

    @Override
    public void onPostUpdateCollection(PostCollectionUpdateEvent event) {
        tags(event.getAffectedOwnerOrNull(), event.getCollection(), false);
    }

    @Override
    public void onPreRemoveCollection(PreCollectionRemoveEvent event) {
        tags(event.getAffectedOwnerOrNull(), event.getCollection(), true);
    }

    /** Meldet die Benutzer, deren Tags an der Datei sich geändert haben. */
    private void tags(Object owner, org.hibernate.collection.spi.PersistentCollection<?> collection, boolean all) {
        if (!(owner instanceof FileNode node) || !(collection instanceof Collection<?> current)) return;
        String role = collection.getRole();
        if (role == null || !role.endsWith(".tags")) return;
        Map<String, Set<Long>> now = byOwner(current);
        Map<String, Set<Long>> before = all ? Map.of()
                : collection.getStoredSnapshot() instanceof Collection<?> snapshot ? byOwner(snapshot) : Map.of();
        Set<String> owners = new HashSet<>(now.keySet());
        owners.addAll(before.keySet());
        for (String o : owners) {
            if (all || !now.getOrDefault(o, Set.of()).equals(before.getOrDefault(o, Set.of()))) {
                changes.part(node.getId(), DriveInfoFile.TAGS + o);
            }
        }
    }

    private static Map<String, Set<Long>> byOwner(Collection<?> tags) {
        Map<String, Set<Long>> result = new HashMap<>();
        for (Object o : tags) {
            if (o instanceof Tag t && t.getOwnerUserId() != null) {
                result.computeIfAbsent(t.getOwnerUserId(), k -> new HashSet<>()).add(t.getId());
            }
        }
        return result;
    }
}
