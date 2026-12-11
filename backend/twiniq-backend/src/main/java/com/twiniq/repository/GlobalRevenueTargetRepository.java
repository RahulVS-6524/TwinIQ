package com.twiniq.repository;

import com.twiniq.entity.GlobalRevenueTarget;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface GlobalRevenueTargetRepository extends JpaRepository<GlobalRevenueTarget, Long> {
    List<GlobalRevenueTarget> findByBusiness_IdOrderByCreatedAtDesc(Long businessId);
}
