package consulting.segieth.vfs.ai;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AiAnalysisRepository extends JpaRepository<AiAnalysis, Long> {

    Optional<AiAnalysis> findByFileNodeIdAndUserId(Long fileNodeId, String userId);

    @Query("SELECT a.fileNodeId FROM AiAnalysis a WHERE a.userId = :userId AND a.model <> :model")
    List<Long> findIdsByModelNot(@Param("userId") String userId, @Param("model") String model);

    @Query("SELECT a.fileNodeId FROM AiAnalysis a WHERE a.userId = :userId AND a.model = :model")
    List<Long> findIdsByModel(@Param("userId") String userId, @Param("model") String model);

    @Query("SELECT a.fileNodeId FROM AiAnalysis a WHERE a.userId = :userId AND a.fileNodeId IN :ids")
    List<Long> findAnalyzedIds(@Param("userId") String userId, @Param("ids") Collection<Long> ids);
}
