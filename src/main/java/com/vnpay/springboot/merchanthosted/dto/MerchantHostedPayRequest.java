package com.vnpay.springboot.merchanthosted.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public class MerchantHostedPayRequest {

    @NotBlank
    @Size(max = 100)
    private String orderReference;

    @NotBlank
    @Size(max = 255)
    private String orderInfo;

    @NotBlank
    @Size(max = 100)
    private String orderType;

    @Min(1)
    private long amount;

    @NotBlank
    @Size(max = 20)
    private String bankCode;

    @NotBlank
    @Size(max = 20)
    private String payMethod;

    @Pattern(regexp = "\\d{15,19}", message = "Số thẻ phải từ 15-19 ký tự số")
    private String cardNumber;

    @Size(max = 255)
    private String cardHolder;

    @Size(max = 5)
    private String issuingDate;

    @Size(max = 5)
    private String expiryDate;

    @Size(max = 4)
    private String securityCode;

    @Size(max = 16)
    private String accountNumber;

    @Size(max = 255)
    private String accountHolder;

    @Size(max = 255)
    private String ibUsername;

    @Size(max = 255)
    private String authType;

    @Size(max = 5)
    private String locale;

    @Size(max = 255)
    private String customerFullName;

    @Size(max = 255)
    private String customerEmail;

    @Size(max = 255)
    private String customerAddress;

    @Size(max = 100)
    private String customerCity;

    @Size(max = 2)
    private String customerCountry;

    public String getOrderReference() {
        return orderReference;
    }

    public void setOrderReference(String orderReference) {
        this.orderReference = orderReference;
    }

    public String getOrderInfo() {
        return orderInfo;
    }

    public void setOrderInfo(String orderInfo) {
        this.orderInfo = orderInfo;
    }

    public String getOrderType() {
        return orderType;
    }

    public void setOrderType(String orderType) {
        this.orderType = orderType;
    }

    public long getAmount() {
        return amount;
    }

    public void setAmount(long amount) {
        this.amount = amount;
    }

    public String getBankCode() {
        return bankCode;
    }

    public void setBankCode(String bankCode) {
        this.bankCode = bankCode;
    }

    public String getPayMethod() {
        return payMethod;
    }

    public void setPayMethod(String payMethod) {
        this.payMethod = payMethod;
    }

    public String getCardNumber() {
        return cardNumber;
    }

    public void setCardNumber(String cardNumber) {
        this.cardNumber = cardNumber;
    }

    public String getCardHolder() {
        return cardHolder;
    }

    public void setCardHolder(String cardHolder) {
        this.cardHolder = cardHolder;
    }

    public String getIssuingDate() {
        return issuingDate;
    }

    public void setIssuingDate(String issuingDate) {
        this.issuingDate = issuingDate;
    }

    public String getExpiryDate() {
        return expiryDate;
    }

    public void setExpiryDate(String expiryDate) {
        this.expiryDate = expiryDate;
    }

    public String getSecurityCode() {
        return securityCode;
    }

    public void setSecurityCode(String securityCode) {
        this.securityCode = securityCode;
    }

    public String getLocale() {
        return locale;
    }

    public void setLocale(String locale) {
        this.locale = locale;
    }

    public String getAccountNumber() {
        return accountNumber;
    }

    public void setAccountNumber(String accountNumber) {
        this.accountNumber = accountNumber;
    }

    public String getAccountHolder() {
        return accountHolder;
    }

    public void setAccountHolder(String accountHolder) {
        this.accountHolder = accountHolder;
    }

    public String getIbUsername() {
        return ibUsername;
    }

    public void setIbUsername(String ibUsername) {
        this.ibUsername = ibUsername;
    }

    public String getAuthType() {
        return authType;
    }

    public void setAuthType(String authType) {
        this.authType = authType;
    }

    public String getCustomerFullName() {
        return customerFullName;
    }

    public void setCustomerFullName(String customerFullName) {
        this.customerFullName = customerFullName;
    }

    public String getCustomerEmail() {
        return customerEmail;
    }

    public void setCustomerEmail(String customerEmail) {
        this.customerEmail = customerEmail;
    }

    public String getCustomerAddress() {
        return customerAddress;
    }

    public void setCustomerAddress(String customerAddress) {
        this.customerAddress = customerAddress;
    }

    public String getCustomerCity() {
        return customerCity;
    }

    public void setCustomerCity(String customerCity) {
        this.customerCity = customerCity;
    }

    public String getCustomerCountry() {
        return customerCountry;
    }

    public void setCustomerCountry(String customerCountry) {
        this.customerCountry = customerCountry;
    }
}
