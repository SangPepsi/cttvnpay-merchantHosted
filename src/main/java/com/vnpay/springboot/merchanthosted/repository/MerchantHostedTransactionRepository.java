package com.vnpay.springboot.merchanthosted.repository;

import com.vnpay.springboot.merchanthosted.entity.MerchantHostedTransaction;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface MerchantHostedTransactionRepository extends JpaRepository<MerchantHostedTransaction, Long> {
    boolean existsByOrderReference(String orderReference);

    Optional<MerchantHostedTransaction> findByOrderReference(String orderReference);
}
