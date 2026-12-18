package consulting.segieth.vfs.ai;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface FaceCheckRepository extends JpaRepository<FaceCheck, Long> {

    Optional<FaceCheck> findByFileNodeId(Long fileNodeId);

    @Query("SELECT f.fileNodeId FROM FaceCheck f WHERE f.face = :face")
    List<Long> findIdsByFace(@Param("face") boolean face);
}
