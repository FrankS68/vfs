package consulting.segieth.vfs.drive;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;

/**
 * Eine Änderung eines anderen Rechners an einer Datei, die VFS hier noch nicht eingelesen hat
 * (der Ordner war noch nie aufgeklappt). Sie wird übernommen, sobald der Ordner eingelesen wird.
 */
@Entity
@Table(name = "drive_info_parked", indexes = @Index(columnList = "system, folder"))
public class DriveInfoParked {

    @Id
    @GeneratedValue(strategy = GenerationType.AUTO)
    private Long id;

    @Column(nullable = false)
    private String system;

    /** Ordner (relativ zum Laufwerk), in dem die Datei liegt. */
    @Column(nullable = false, length = 2000)
    private String folder;

    @Column(nullable = false, length = 2000)
    private String rel;

    @Column(nullable = false, length = 300)
    private String part;

    @Column(nullable = false)
    private LocalDateTime changed;

    @Lob
    @Column(nullable = false)
    private String entry;

    protected DriveInfoParked() {}

    public DriveInfoParked(String system, String rel, String part, LocalDateTime changed, String entry) {
        this.system = system;
        this.folder = DriveInfoFile.parent(rel);
        this.rel = rel;
        this.part = part;
        this.changed = changed;
        this.entry = entry;
    }

    public String getRel() { return rel; }
    public String getPart() { return part; }
    public LocalDateTime getChanged() { return changed; }
    public String getEntry() { return entry; }

    public void replace(LocalDateTime changed, String entry) {
        this.changed = changed;
        this.entry = entry;
    }
}
