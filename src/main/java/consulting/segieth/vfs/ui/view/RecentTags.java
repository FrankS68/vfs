package consulting.segieth.vfs.ui.view;

import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.vaadin.flow.server.VaadinSession;

import consulting.segieth.vfs.domain.Tag;

/**
 * Zuletzt vergebene Tags dieser Browser-Sitzung, neuester zuerst. Der Tag-Dialog
 * zeigt sie oben an, die Galerie legt die ersten neun auf die Tasten 1–9.
 */
final class RecentTags {

    static final int MAX = 9;

    /** Tag-IDs, neueste zuerst. */
    private final LinkedList<Long> ids = new LinkedList<>();

    private RecentTags() {}

    /** Die Liste der aktuellen Sitzung (ohne Sitzung, z.B. in Tests: eine leere neue). */
    static RecentTags current() {
        VaadinSession session = VaadinSession.getCurrent();
        if (session == null) return new RecentTags();
        RecentTags recent = session.getAttribute(RecentTags.class);
        if (recent == null) {
            recent = new RecentTags();
            session.setAttribute(RecentTags.class, recent);
        }
        return recent;
    }

    synchronized void used(Tag tag) {
        if (tag.getId() == null) return;
        ids.remove(tag.getId());
        ids.addFirst(tag.getId());
        while (ids.size() > MAX) ids.removeLast();
    }

    synchronized void forget(Tag tag) {
        ids.remove(tag.getId());
    }

    /** Die zuletzt benutzten Tags, soweit es sie unter {@code available} (noch) gibt. */
    synchronized List<Tag> from(List<Tag> available) {
        Map<Long, Tag> byId = available.stream().collect(Collectors.toMap(Tag::getId, Function.identity(), (a, b) -> a));
        List<Tag> result = new ArrayList<>();
        for (Long id : ids) {
            Tag tag = byId.get(id);
            if (tag != null) result.add(tag);
        }
        return result;
    }
}
