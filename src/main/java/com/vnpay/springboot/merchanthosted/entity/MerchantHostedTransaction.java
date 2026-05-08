package com.vnpay.springboot.merchanthosted.entity;

import jakarta.persistence.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "merchant_hosted_transactions", indexes = {
        @Index(name = "idx_mh_order_ref", columnList = "orderReference", unique = true)
})
public class MerchantHostedTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 100)
    private String orderReference;

    @Column(nullable = false)
    private long amountMinor;

    @Column(length = 30)
    private String transactionId;

    @Column(length = 1200)
    private String dataKey;

    @Column(length = 10)
    private String responseCode;

    @Column(length = 10)
    private String transactionStatus;

    @Column(length = 20)
    private String transactionNo;

    @Column(length = 14)
    private String payDate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private MerchantHostedStatus status = MerchantHostedStatus.PENDING;

    @Column(nullable = false)
    private LocalDateTime createdAt;

    @Column(nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    public void prePersist() {
        LocalDateTime now = LocalDateTime.now();
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    public void preUpdate() {
        updatedAt = LocalDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public String getOrderReference() {
        return orderReference;
    }

    public void setOrderReference(String orderReference) {
        this.orderReference = orderReference;
    }

    public long getAmountMinor() {
        return amountMinor;
    }

    public void setAmountMinor(long amountMinor) {
        this.amountMinor = amountMinor;
    }

    public String getTransactionId() {
        return transactionId;
    }

    public void setTransactionId(String transactionId) {
        this.transactionId = transactionId;
    }

    public String getDataKey() {
        return dataKey;
    }

    public void setDataKey(String dataKey) {
        this.dataKey = dataKey;
    }

    public String getResponseCode() {
        return responseCode;
    }

    public void setResponseCode(String responseCode) {
        this.responseCode = responseCode;
    }

    public String getTransactionStatus() {
        return transactionStatus;
    }

    public void setTransactionStatus(String transactionStatus) {
        this.transactionStatus = transactionStatus;
    }

    public String getTransactionNo() {
        return transactionNo;
    }

    public void setTransactionNo(String transactionNo) {
        this.transactionNo = transactionNo;
    }

    public String getPayDate() {
        return payDate;
    }

    public void setPayDate(String payDate) {
        this.payDate = payDate;
    }

    public MerchantHostedStatus getStatus() {
        return status;
    }

    public void setStatus(MerchantHostedStatus status) {
        this.status = status;
    }
}
