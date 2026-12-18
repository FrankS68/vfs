package consulting.segieth.vfs.drive;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Sammelt, was sich an den Infos geändert hat, bis {@link DriveInfoService} es auf die
 * Laufwerke schreibt. Änderungen innerhalb einer Transaktion zählen erst nach dem Commit:
 * sonst könnte der Abgleich noch den alten Stand lesen.
 */
@Component
public class DriveInfoChanges {

    /** Ein Teil einer Datei hat sich geändert; {@code part == null}: alle Teile neu schreiben (verschoben). */
    public record NodePart(Long nodeId, String part) {}

    public record Lock(String system, String address) {}

    /** Ein Ordner wurde eingelesen: neu angelegte Knoten holen sich ihre Infos vom Laufwerk. */
    public record Scanned(String system, String address) {}

    /** Alles eines Laufwerks abgleichen (Start, Einschalten, Einhängen). */
    public record Full(String system) {}

    private static final ThreadLocal<Integer> SUPPRESSED = ThreadLocal.withInitial(() -> 0);

    private final Object lock = new Object();
    private Set<Object> pending = new LinkedHashSet<>();

    /** Ändert die Infos, ohne dass es als neue Änderung zählt (beim Übernehmen vom Laufwerk). */
    public static <T> T suppressed(Supplier<T> action) {
        SUPPRESSED.set(SUPPRESSED.get() + 1);
        try {
            return action.get();
        } finally {
            SUPPRESSED.set(SUPPRESSED.get() - 1);
        }
    }

    public void part(Long nodeId, String part) {
        if (nodeId != null) add(new NodePart(nodeId, part));
    }

    public void moved(Long nodeId) {
        if (nodeId != null) add(new NodePart(nodeId, null));
    }

    public void lock(String system, String address) {
        add(new Lock(system, address));
    }

    public void scanned(String system, String address) {
        add(new Scanned(system, address));
    }

    public void full(String system) {
        add(new Full(system));
    }

    /** Alles Gesammelte, in der Reihenfolge des Auftretens. */
    List<Object> drain() {
        synchronized (lock) {
            List<Object> all = new ArrayList<>(pending);
            pending = new LinkedHashSet<>();
            return all;
        }
    }

    private void add(Object change) {
        if (SUPPRESSED.get() > 0) return;
        if (TransactionSynchronizationManager.isSynchronizationActive()
                && TransactionSynchronizationManager.isActualTransactionActive()) {
            @SuppressWarnings("unchecked")
            List<Object> inTx = (List<Object>) TransactionSynchronizationManager.getResource(this);
            if (inTx == null) {
                List<Object> list = new ArrayList<>();
                TransactionSynchronizationManager.bindResource(this, list);
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCompletion(int status) {
                        TransactionSynchronizationManager.unbindResourceIfPossible(DriveInfoChanges.this);
                        if (status == STATUS_COMMITTED) enqueue(list);
                    }
                });
                inTx = list;
            }
            inTx.add(change);
        } else {
            enqueue(List.of(change));
        }
    }

    private void enqueue(List<Object> changes) {
        synchronized (lock) {
            pending.addAll(changes);
        }
    }
}
