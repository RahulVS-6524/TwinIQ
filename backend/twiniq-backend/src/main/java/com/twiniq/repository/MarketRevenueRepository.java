package com.twiniq.repository;

import com.twiniq.entity.MarketRevenue;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface MarketRevenueRepository extends JpaRepository<MarketRevenue, Long> {
    List<MarketRevenue> findByBusiness_IdOrderByRecordedAtDesc(Long businessId);
}
