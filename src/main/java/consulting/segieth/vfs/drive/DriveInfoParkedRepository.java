package consulting.segieth.vfs.drive;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface DriveInfoParkedRepository extends JpaRepository<DriveInfoParked, Long> {

    List<DriveInfoParked> findBySystemAndFolder(String system, String folder);

    Optional<DriveInfoParked> findFirstBySystemAndRelAndPart(String system, String rel, String part);
}
