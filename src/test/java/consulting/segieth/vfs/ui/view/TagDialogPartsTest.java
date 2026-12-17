package consulting.segieth.vfs.ui.view;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Field;
import java.util.List;

import org.junit.jupiter.api.Test;

import consulting.segieth.vfs.domain.Tag;

/** Tag-Pfade im Suchfeld und die Liste der zuletzt benutzten Tags. */
class TagDialogPartsTest {

    private static Tag tag(long id, String name) throws Exception {
        Tag tag = new Tag(name, null, "frank", false);
        Field f = Tag.class.getDeclaredField("id");
        f.setAccessible(true);
        f.set(tag, id);
        return tag;
    }

    @Test
    void pfadAusDemSuchfeld() {
        assertEquals("Urlaub/Kreta", TagDialog.normalizedPath(" Urlaub / Kreta "));
        assertEquals("Urlaub/Kreta", TagDialog.normalizedPath("Urlaub\\Kreta/"));
        assertEquals("", TagDialog.normalizedPath(" / "));
    }

    @Test
    void zuletztBenutztNeuesteZuerstHoechstensNeun() throws Exception {
        RecentTags recent = RecentTags.current();
        List<Tag> all = new java.util.ArrayList<>();
        for (int i = 1; i <= 11; i++) all.add(tag(i, "T" + i));
        all.forEach(recent::used);
        recent.used(all.get(4)); // T5 nochmal: wieder vorne

        List<String> names = recent.from(all).stream().map(Tag::getName).toList();
        assertEquals(RecentTags.MAX, names.size());
        assertEquals(List.of("T5", "T11", "T10", "T9", "T8", "T7", "T6", "T4", "T3"), names);

        // gelöschte Tags fallen heraus
        assertEquals(List.of("T11"), recent.from(List.of(all.get(10))).stream().map(Tag::getName).toList());
    }

    @Test
    void tagsMitGleicherIdSindGleich() throws Exception {
        assertEquals(tag(7, "a"), tag(7, "b"));
        assertEquals(false, tag(7, "a").equals(tag(8, "a")));
        assertEquals(false, new Tag("x", null, "f", false).equals(new Tag("x", null, "f", false)), "ungespeichert");
    }
}
