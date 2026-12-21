package consulting.segieth.feedback;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface WishRepository extends JpaRepository<Wish, Long> {
    List<Wish> findByUserIdOrderByCreatedAtDesc(String userId);

    List<Wish> findAllByOrderByCreatedAtDesc();
}
