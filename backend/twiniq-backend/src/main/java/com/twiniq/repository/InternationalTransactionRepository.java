package com.twiniq.repository;

import com.twiniq.entity.InternationalTransaction;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface InternationalTransactionRepository extends JpaRepository<InternationalTransaction, Long> {
    List<InternationalTransaction> findByBusiness_IdOrderByTransactionDateDescCreatedAtDesc(Long businessId);
}
