package consulting.segieth.vfs.ai;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/**
 * Ein Tag-Vorschlag der KI für eine Datei, bis der Benutzer ihn übernimmt
 * (dann wird der Tag vergeben und der Vorschlag gelöscht) oder verwirft.
 * Die Datei steht nur als ID drin, damit Löschen und Verschieben von Dateien
 * nicht an Vorschlägen hängen bleibt; verwaiste Vorschläge räumt der Dienst weg.
 */
@Entity
@Table(name = "tag_suggestion",
       uniqueConstraints = @UniqueConstraint(columnNames = {"file_node_id", "user_id", "path"}),
       indexes = @Index(columnList = "user_id, status, path"))
public class TagSuggestion {

    public enum Status { OPEN, REJECTED }

    @Id
    @GeneratedValue(strategy = GenerationType.AUTO)
    private Long id;

    @Column(name = "file_node_id", nullable = false)
    private Long fileNodeId;

    @Column(name = "user_id", nullable = false)
    private String userId;

    /** Tag-Pfad wie „Motiv/Strand“; ob es den Tag schon gibt, entscheidet sich beim Übernehmen. */
    @Column(nullable = false, length = 300)
    private String path;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.OPEN;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    protected TagSuggestion() {}

    public TagSuggestion(Long fileNodeId, String userId, String path) {
        this.fileNodeId = fileNodeId;
        this.userId = userId;
        this.path = path;
    }

    public Long getId() { return id; }
    public Long getFileNodeId() { return fileNodeId; }
    public String getUserId() { return userId; }
    public String getPath() { return path; }
    public Status getStatus() { return status; }
    public void setStatus(Status status) { this.status = status; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
