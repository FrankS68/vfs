package consulting.segieth.vfs.ai;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface AiLockRepository extends JpaRepository<AiLock, Long> {

    List<AiLock> findBySystem(String system);

    Optional<AiLock> findBySystemAndAddress(String system, String address);

    List<AiLock> findAllByOrderBySystemAscAddressAsc();
}
