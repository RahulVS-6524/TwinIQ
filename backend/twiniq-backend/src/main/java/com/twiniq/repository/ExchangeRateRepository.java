package com.twiniq.repository;

import com.twiniq.entity.ExchangeRate;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface ExchangeRateRepository extends JpaRepository<ExchangeRate, Long> {
    Optional<ExchangeRate> findTopByBaseCurrencyAndTargetCurrencyAndIsHistoricalFalseOrderByRateDateDescFetchedAtDesc(
            String baseCurrency, String targetCurrency);

    Optional<ExchangeRate> findTopByBaseCurrencyAndTargetCurrencyAndRateDateOrderByFetchedAtDesc(
            String baseCurrency, String targetCurrency, LocalDate rateDate);

    List<ExchangeRate> findTop50ByOrderByFetchedAtDesc();

    List<ExchangeRate> findByBaseCurrencyAndTargetCurrencyOrderByRateDateDesc(String baseCurrency, String targetCurrency);
}
