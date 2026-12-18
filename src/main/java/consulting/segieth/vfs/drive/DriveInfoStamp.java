package consulting.segieth.vfs.drive;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/**
 * Wann ein Teil der Infos zu einer Datei (Tags eines Benutzers, eine Bewertung, die Sperre …)
 * zuletzt geändert wurde. Damit entscheidet der Abgleich mit der Laufwerksdatei, wer
 * neuer ist: dieser Rechner oder ein anderer.
 */
@Entity
@Table(name = "drive_info_stamp",
       uniqueConstraints = @UniqueConstraint(columnNames = {"file_node_id", "part"}),
       indexes = {@Index(columnList = "file_node_id"), @Index(columnList = "published")})
public class DriveInfoStamp {

    @Id
    @GeneratedValue(strategy = GenerationType.AUTO)
    private Long id;

    @Column(name = "file_node_id", nullable = false)
    private Long fileNodeId;

    @Column(nullable = false, length = 300)
    private String part;

    @Column(name = "changed_at", nullable = false)
    private LocalDateTime changedAt;

    /** Schon in die eigene Laufwerksdatei geschrieben? */
    @Column(nullable = false)
    private boolean published;

    protected DriveInfoStamp() {}

    public DriveInfoStamp(Long fileNodeId, String part, LocalDateTime changedAt) {
        this.fileNodeId = fileNodeId;
        this.part = part;
        this.changedAt = changedAt;
    }

    public Long getFileNodeId() { return fileNodeId; }
    public String getPart() { return part; }
    public LocalDateTime getChangedAt() { return changedAt; }
    public void setChangedAt(LocalDateTime changedAt) { this.changedAt = changedAt; }
    public boolean isPublished() { return published; }
    public void setPublished(boolean published) { this.published = published; }
}
