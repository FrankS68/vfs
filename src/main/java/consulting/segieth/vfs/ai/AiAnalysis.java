package consulting.segieth.vfs.ai;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/** Merkt sich, dass die KI eine Datei für einen Benutzer schon angesehen hat (kostet sonst doppelt). */
@Entity
@Table(name = "ai_analysis", uniqueConstraints = @UniqueConstraint(columnNames = {"file_node_id", "user_id"}))
public class AiAnalysis {

    @Id
    @GeneratedValue(strategy = GenerationType.AUTO)
    private Long id;

    @Column(name = "file_node_id", nullable = false)
    private Long fileNodeId;

    @Column(name = "user_id", nullable = false)
    private String userId;

    @Column(nullable = false, length = 200)
    private String model;

    @Column(name = "analyzed_at", nullable = false)
    private LocalDateTime analyzedAt = LocalDateTime.now();

    protected AiAnalysis() {}

    public AiAnalysis(Long fileNodeId, String userId, String model) {
        this.fileNodeId = fileNodeId;
        this.userId = userId;
        this.model = model;
    }

    public Long getFileNodeId() { return fileNodeId; }
    public String getModel() { return model; }
    public String getUserId() { return userId; }
    public LocalDateTime getAnalyzedAt() { return analyzedAt; }

    /** Stand von einem anderen Rechner übernehmen. */
    public void restore(String model, LocalDateTime analyzedAt) {
        this.model = model;
        this.analyzedAt = analyzedAt;
    }
    public void renew(String model) {
        this.model = model;
        this.analyzedAt = LocalDateTime.now();
    }
}
