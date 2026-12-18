package consulting.segieth.vfs.ai;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface AiSettingsRepository extends JpaRepository<AiSettings, Long> {
    Optional<AiSettings> findByUserId(String userId);
}
