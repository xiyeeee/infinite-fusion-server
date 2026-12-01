package com.xiye.infinitefusion.generation;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GenerationTaskRepository extends JpaRepository<GenerationTaskEntity, Long> {
    Optional<GenerationTaskEntity> findByPublicIdAndUserId(String publicId, Long userId);

    List<GenerationTaskEntity> findByUserIdOrderByCreatedAtDesc(Long userId);
}
