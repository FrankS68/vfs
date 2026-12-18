package consulting.segieth.vfs.ai;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Ergebnis der lokalen Gesichtserkennung für ein Bild („Nur prüfen“ oder ein KI-Lauf).
 * Gilt für alle Benutzer; ein späterer Lauf muss das Bild nicht noch einmal prüfen.
 */
@Entity
@Table(name = "face_check")
public class FaceCheck {

    @Id
    @GeneratedValue(strategy = GenerationType.AUTO)
    private Long id;

    @Column(name = "file_node_id", nullable = false, unique = true)
    private Long fileNodeId;

    @Column(nullable = false)
    private boolean face;

    /** Höchste Sicherheit, mit der ein Gesicht gefunden wurde (0–1). */
    @Column(nullable = false)
    private float score;

    @Column(name = "checked_at", nullable = false)
    private LocalDateTime checkedAt = LocalDateTime.now();

    protected FaceCheck() {}

    public FaceCheck(Long fileNodeId, boolean face, float score) {
        this.fileNodeId = fileNodeId;
        this.face = face;
        this.score = score;
    }

    /** Stand von einem anderen Rechner übernehmen. */
    public FaceCheck(Long fileNodeId, boolean face, float score, LocalDateTime checkedAt) {
        this(fileNodeId, face, score);
        this.checkedAt = checkedAt;
    }

    public Long getFileNodeId() { return fileNodeId; }
    public boolean isFace() { return face; }
    public float getScore() { return score; }
    public LocalDateTime getCheckedAt() { return checkedAt; }
}
