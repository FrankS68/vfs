package consulting.segieth.vfs.ai;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/**
 * „🔒 Nie an KI senden“ für einen Ordner (samt allem darunter) oder ein Bild.
 * Gilt für alle Benutzer. Gemerkt über die Adresse, damit die Sperre auch
 * hält, wenn VFS den Ordner neu einliest.
 */
@Entity
@Table(name = "ai_lock", uniqueConstraints = @UniqueConstraint(columnNames = {"system", "address"}))
public class AiLock {

    @Id
    @GeneratedValue(strategy = GenerationType.AUTO)
    private Long id;

    @Column(nullable = false)
    private String system;

    @Column(nullable = false, length = 1000)
    private String address;

    @Column(name = "locked_by", nullable = false)
    private String lockedBy;

    @Column(name = "locked_at", nullable = false)
    private LocalDateTime lockedAt = LocalDateTime.now();

    protected AiLock() {}

    public AiLock(String system, String address, String lockedBy) {
        this.system = system;
        this.address = address;
        this.lockedBy = lockedBy;
    }

    /** Stand von einem anderen Rechner übernehmen. */
    public AiLock(String system, String address, String lockedBy, LocalDateTime lockedAt) {
        this(system, address, lockedBy);
        this.lockedAt = lockedAt;
    }

    public Long getId() { return id; }
    public String getSystem() { return system; }
    public String getAddress() { return address; }
    public String getLockedBy() { return lockedBy; }
    public LocalDateTime getLockedAt() { return lockedAt; }

    /** Gilt die Sperre für diese Adresse – sie selbst oder etwas darunter? */
    public boolean covers(String system, String address) {
        return this.system.equals(system) && isUnder(this.address, address);
    }

    /** {@code address} ist {@code folder} selbst oder liegt darunter. */
    static boolean isUnder(String folder, String address) {
        if (address.equals(folder)) return true;
        String prefix = folder.endsWith("/") || folder.endsWith("\\") ? folder
                : folder + (folder.contains("\\") ? "\\" : "/");
        return address.startsWith(prefix);
    }
}
