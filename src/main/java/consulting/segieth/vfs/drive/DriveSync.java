package consulting.segieth.vfs.drive;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.OptionalLong;

import org.jspecify.annotations.Nullable;

import consulting.segieth.vfs.drive.DriveInfoFile.Journal;

/**
 * Wer liest wessen Änderungen ab wo, wer braucht den vollständigen Stand, was darf weg.
 * <p>
 * Ein Rechner, der ein Laufwerk neu kennt (oder zu lange weg war, sodass schon gelöscht
 * wurde, was er noch nicht gelesen hatte), bekommt von jedem anderen einmal dessen
 * vollständigen Stand zum Zusammenführen. Ab da reichen die Änderungen.
 */
final class DriveSync {

    /** Wer so lange nicht aktiv war, hält das Löschen gelesener Einträge nicht mehr auf. */
    static final Duration STALE = Duration.ofDays(30);

    private DriveSync() {
    }

    static boolean active(Journal peer, LocalDateTime now) {
        return peer.active() != null && peer.active().isAfter(now.minus(STALE));
    }

    /** Muss {@code me} für {@code peer} seinen vollständigen Stand schreiben? */
    static boolean needsFull(Journal me, Journal peer) {
        Long read = peer.read().get(me.id());
        boolean behind = read == null || read < me.deletedUpTo();
        if (!behind) return false;
        Long full = me.full().get(peer.id());
        boolean pending = full != null && full > me.deletedUpTo() && (read == null || full > read);
        return !pending;
    }

    /**
     * Ab welcher Nummer {@code me} die Einträge von {@code peer} lesen soll; leer: noch warten,
     * bis {@code peer} den vollständigen Stand für {@code me} geschrieben hat.
     */
    static OptionalLong readFrom(Journal me, Journal peer) {
        Long read = me.read().get(peer.id());
        if (read != null && read >= peer.deletedUpTo()) return OptionalLong.of(read + 1);
        Long full = peer.full().get(me.id());
        if (full != null && full > peer.deletedUpTo()) return OptionalLong.of(full);
        return OptionalLong.empty();
    }

    /**
     * Löscht die eigenen Einträge, die alle aktiven anderen Rechner gelesen haben, und
     * Hinweise auf vollständige Stände, die gelesen sind.
     */
    static void prune(Journal me, Collection<Journal> peers, LocalDateTime now) {
        long upTo = me.next() - 1;
        for (Journal peer : peers) {
            if (peer.id().equals(me.id()) || !active(peer, now)) continue;
            Long read = peer.read().get(me.id());
            Long full = me.full().get(peer.id());
            long needed = read != null && read >= me.deletedUpTo() ? read
                    : full != null ? full - 1
                    : me.deletedUpTo();
            upTo = Math.min(upTo, needed);
        }
        if (upTo > me.deletedUpTo()) {
            me.entries().headMap(upTo, true).clear();
            me.deletedUpTo = upTo;
        }
        me.full().entrySet().removeIf(e -> {
            @Nullable Journal peer = peers.stream().filter(p -> p.id().equals(e.getKey())).findFirst().orElse(null);
            if (peer == null || !active(peer, now)) return true;
            Long read = peer.read().get(me.id());
            return read != null && read >= e.getValue() || e.getValue() <= me.deletedUpTo();
        });
    }
}
