package consulting.segieth.vfs.drive;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DriveInfoStampRepository extends JpaRepository<DriveInfoStamp, Long> {

    Optional<DriveInfoStamp> findByFileNodeIdAndPart(Long fileNodeId, String part);

    List<DriveInfoStamp> findByFileNodeIdIn(Collection<Long> fileNodeIds);

    @Query("SELECT s FROM DriveInfoStamp s WHERE s.published = false AND s.fileNodeId IN "
         + "(SELECT f.id FROM FileNode f WHERE f.system = :system) ORDER BY s.changedAt")
    List<DriveInfoStamp> findUnpublished(@Param("system") String system);

    @Query("SELECT DISTINCT f.system FROM DriveInfoStamp s, FileNode f WHERE f.id = s.fileNodeId AND s.published = false")
    List<String> systemsWithUnpublished();

    List<DriveInfoStamp> findByFileNodeId(Long fileNodeId);

    @Modifying
    @Query("DELETE FROM DriveInfoStamp s WHERE s.fileNodeId IN :ids")
    int deleteForFiles(@Param("ids") Collection<Long> ids);
}
