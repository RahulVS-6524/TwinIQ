package com.twiniq.repository;

import com.twiniq.entity.DecisionMemory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface DecisionMemoryRepository extends JpaRepository<DecisionMemory, Long> {

    List<DecisionMemory> findByBusiness_IdOrderByRecordedAtDesc(Long businessId);

    boolean existsByActualOutcomeId(Long actualOutcomeId);
}
