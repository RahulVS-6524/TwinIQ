package com.twiniq.repository;

import com.twiniq.entity.ForeignExchangeExposure;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface ForeignExchangeExposureRepository extends JpaRepository<ForeignExchangeExposure, Long> {
    List<ForeignExchangeExposure> findByBusiness_IdOrderByUpdatedAtDesc(Long businessId);
}
