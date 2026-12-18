package consulting.segieth.vfs.ai;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import consulting.segieth.vfs.ai.TagSuggestion.Status;

public interface TagSuggestionRepository extends JpaRepository<TagSuggestion, Long> {

    List<TagSuggestion> findByFileNodeIdAndUserId(Long fileNodeId, String userId);

    List<TagSuggestion> findByFileNodeIdAndUserIdAndStatus(Long fileNodeId, String userId, Status status);

    long countByUserIdAndStatus(String userId, Status status);

    /** Offene Vorschläge nach Tag-Pfad: (Pfad, Anzahl), die häufigsten zuerst. */
    @Query("SELECT s.path, COUNT(s) FROM TagSuggestion s WHERE s.userId = :userId AND s.status = :status "
         + "GROUP BY s.path ORDER BY COUNT(s) DESC, s.path")
    List<Object[]> countByPath(@Param("userId") String userId, @Param("status") Status status);

    @Query("SELECT s.fileNodeId FROM TagSuggestion s WHERE s.userId = :userId AND s.status = :status AND s.path = :path "
         + "ORDER BY s.fileNodeId")
    List<Long> findFileIds(@Param("userId") String userId, @Param("status") Status status, @Param("path") String path);

    @Modifying
    @Query("DELETE FROM TagSuggestion s WHERE s.userId = :userId AND s.path = :path AND s.fileNodeId IN :ids")
    int deleteFor(@Param("userId") String userId, @Param("path") String path, @Param("ids") Collection<Long> ids);

    @Modifying
    @Query("UPDATE TagSuggestion s SET s.status = :status WHERE s.userId = :userId AND s.path = :path AND s.fileNodeId IN :ids")
    int setStatus(@Param("userId") String userId, @Param("path") String path, @Param("ids") Collection<Long> ids,
                  @Param("status") Status status);

    @Modifying
    @Query("DELETE FROM TagSuggestion s WHERE s.fileNodeId IN :ids")
    int deleteForFiles(@Param("ids") Collection<Long> ids);
}
