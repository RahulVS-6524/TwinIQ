package com.twiniq.repository;

import com.twiniq.entity.CurrencyRiskScenario;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface CurrencyRiskScenarioRepository extends JpaRepository<CurrencyRiskScenario, Long> {
    List<CurrencyRiskScenario> findByBusiness_IdOrderByCreatedAtDesc(Long businessId);
}
