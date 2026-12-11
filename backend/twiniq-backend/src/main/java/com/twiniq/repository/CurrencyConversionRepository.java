package com.twiniq.repository;

import com.twiniq.entity.CurrencyConversion;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface CurrencyConversionRepository extends JpaRepository<CurrencyConversion, Long> {
    List<CurrencyConversion> findTop30ByBusinessIdOrderByConvertedAtDesc(Long businessId);
    List<CurrencyConversion> findTop30ByOrderByConvertedAtDesc();
}
