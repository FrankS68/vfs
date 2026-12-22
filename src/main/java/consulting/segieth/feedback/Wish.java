package consulting.segieth.feedback;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

/**
 * Ein abgeschickter Wunsch („Das ist doof“): wer, wann, Titel und wo er in Vikunja steht.
 * Der Text selbst liegt nur in Vikunja; ob er erledigt ist, fragt die Seite „Meine Wünsche“ dort nach.
 */
@Entity
@Table(name = "wish", indexes = @Index(name = "idx_wish_user", columnList = "user_id"))
public class Wish {

    @Id
    @GeneratedValue(strategy = GenerationType.AUTO)
    private Long id;

    /** {@code null}: ohne Anmeldung abgeschickt. */
    @Column(name = "user_id", length = 200)
    private String userId;

    @Column(name = "user_name", length = 200)
    private String userName;

    @Column(nullable = false, length = 200)
    private String title;

    /** Der ganze Text des Wunsches; {@code null} bei Wünschen, die VFS vor 1.3 gemerkt hat. */
    @Column(length = 5000)
    private String text;

    @Column(name = "task_id", nullable = false)
    private long taskId;

    @Column(length = 50)
    private String identifier;

    @Column(length = 500)
    private String url;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected Wish() {}

    public Wish(String userId, String userName, String title, String text, VikunjaClient.Task task,
            Instant createdAt) {
        this.userId = userId;
        this.userName = userName;
        this.title = title;
        this.text = text;
        this.taskId = task.id();
        this.identifier = task.identifier();
        this.url = task.url();
        this.createdAt = createdAt;
    }

    public Long getId() { return id; }
    public String getUserId() { return userId; }
    public String getUserName() { return userName; }
    public String getTitle() { return title; }
    /** Der ganze Text; bei alten Wünschen ohne gemerkten Text der Titel. */
    public String getText() { return text == null || text.isBlank() ? title : text; }
    public long getTaskId() { return taskId; }
    public String getIdentifier() { return identifier; }
    public String getUrl() { return url; }
    public Instant getCreatedAt() { return createdAt; }
}
