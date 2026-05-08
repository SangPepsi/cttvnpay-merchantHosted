package com.vnpay.springboot.merchanthosted.service;

import com.google.gson.JsonElement;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.vnpay.springboot.Config.VNPayMerchantHostedConfig;
import com.vnpay.springboot.Util.VNPayUtils;
import com.vnpay.springboot.audit.entity.VNPayAuditFlow;
import com.vnpay.springboot.audit.service.VNPayAuditLogService;
import com.vnpay.springboot.merchanthosted.dto.MerchantHostedExecuteResult;
import com.vnpay.springboot.merchanthosted.dto.MerchantHostedPayRequest;
import com.vnpay.springboot.merchanthosted.dto.MerchantHostedReturnResult;
import com.vnpay.springboot.merchanthosted.entity.MerchantHostedStatus;
import com.vnpay.springboot.merchanthosted.entity.MerchantHostedTransaction;
import com.vnpay.springboot.merchanthosted.repository.MerchantHostedTransactionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.reactive.function.client.WebClient;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.function.Supplier;

@Service
public class VNPayMerchantHostedService {

    private static final Logger log = LoggerFactory.getLogger(VNPayMerchantHostedService.class);
    private static final String COMMAND_PAY = "pay";
    private static final String CURR_CODE = "VND";

    private final VNPayMerchantHostedConfig config;
    private final WebClient webClient;
    private final MerchantHostedTransactionRepository transactionRepository;
    private final VNPayAuditLogService auditLogService;

    public VNPayMerchantHostedService(
            VNPayMerchantHostedConfig config,
            @Qualifier("vnpayMerchantHostedWebClient") WebClient webClient,
            MerchantHostedTransactionRepository transactionRepository,
            VNPayAuditLogService auditLogService) {
        this.config = config;
        this.webClient = webClient;
        this.transactionRepository = transactionRepository;
        this.auditLogService = auditLogService;
    }

    @Transactional
    public MerchantHostedExecuteResult executePay(MerchantHostedPayRequest request, String clientIp, String userAgent) {
        if (transactionRepository.existsByOrderReference(request.getOrderReference())) {
            throw new IllegalArgumentException("orderReference đã tồn tại. Vui lòng dùng mã mới.");
        }

        String reqId = String.valueOf(System.currentTimeMillis());
        String mcDate = getNowGmt7();
        String locale = normalizeLocale(request.getLocale());

        JsonObject payload = new JsonObject();
        payload.addProperty("reqId", reqId);
        payload.addProperty("tmnCode", config.getTmnCode());
        payload.addProperty("service", config.getServiceCode());
        payload.addProperty("command", COMMAND_PAY);

        JsonObject order = new JsonObject();
        order.addProperty("orderReference", request.getOrderReference());
        order.addProperty("orderInfo", request.getOrderInfo());
        order.addProperty("orderType", request.getOrderType());
        payload.add("order", order);

        JsonObject transaction = new JsonObject();
        transaction.addProperty("bankCode", request.getBankCode());
        transaction.addProperty("payMethod", request.getPayMethod());
        transaction.addProperty("amount", request.getAmount() * 100);
        transaction.addProperty("currCode", CURR_CODE);
        transaction.addProperty("returnUrl", config.getReturnUrl());
        transaction.addProperty("mcDate", mcDate);
        payload.add("transaction", transaction);

        JsonObject card = new JsonObject();
        card.addProperty("cardNumber", request.getCardNumber());
        card.addProperty("cardHolder", request.getCardHolder());
        if (!isBlank(request.getIssuingDate())) {
            card.addProperty("issuingDate", request.getIssuingDate());
        }
        if (!isBlank(request.getExpiryDate())) {
            card.addProperty("expiryDate", request.getExpiryDate());
        }
        if (!isBlank(request.getSecurityCode())) {
            card.addProperty("securityCode", request.getSecurityCode());
        }
        payload.add("card", card);

        JsonObject account = new JsonObject();
        if (!isBlank(request.getAccountNumber())) {
            account.addProperty("accountNumber", request.getAccountNumber());
        }
        if (!isBlank(request.getAccountHolder())) {
            account.addProperty("accountHolder", request.getAccountHolder());
        }
        if (!account.entrySet().isEmpty()) {
            payload.add("account", account);
        }

        JsonObject ib = new JsonObject();
        if (!isBlank(request.getIbUsername())) {
            ib.addProperty("username", request.getIbUsername());
        }
        if (!ib.entrySet().isEmpty()) {
            payload.add("ib", ib);
        }

        JsonObject auth = new JsonObject();
        if (!isBlank(request.getAuthType())) {
            auth.addProperty("authType", request.getAuthType());
        }
        if (!auth.entrySet().isEmpty()) {
            payload.add("auth", auth);
        }

        JsonObject customerInfo = new JsonObject();
        customerInfo.addProperty("fullName", request.getCustomerFullName());
        customerInfo.addProperty("email", request.getCustomerEmail());
        customerInfo.addProperty("address", request.getCustomerAddress());
        customerInfo.addProperty("city", request.getCustomerCity());
        customerInfo.addProperty("country", request.getCustomerCountry());
        payload.add("customerInfo", customerInfo);

        payload.addProperty("ipAddr", defaultString(clientIp, ""));
        payload.addProperty("userAgent", defaultString(userAgent, ""));
        payload.addProperty("version", config.getVersion());
        payload.addProperty("locale", locale);

        String token = authenticate();
        validateExecuteCondition(token, request);

        String secureHash = VNPayUtils.hmacSHA512(config.getSecretKey(), buildExecuteHashData(request, reqId, mcDate, clientIp, userAgent, locale));
        payload.addProperty("secureHash", secureHash);

        log.info("Merchant Hosted execute call: endpoint=/payment/execute, orderReference={}, amountMinor={}",
                request.getOrderReference(), request.getAmount() * 100);
        long startMs = System.currentTimeMillis();
        String url = config.getApiUrl() + "/payment/execute";
        String responseJson = withRetryOnPrematureClose(() -> webClient.post()
                .uri("/payment/execute")
                .header("Authorization", token)
                .header("Content-Type", "application/json")
                .bodyValue(payload.toString())
                .exchangeToMono(response -> response.bodyToMono(String.class)
                        .defaultIfEmpty("")
                        .map(body -> {
                            auditLogService.logOutbound(
                                    VNPayAuditFlow.MERCHANT_HOSTED,
                                    "MERCHANT_HOSTED_EXECUTE",
                                    request.getOrderReference(),
                                    url,
                                    "POST",
                                    payload.toString(),
                                    response.statusCode().value(),
                                    body,
                                    System.currentTimeMillis() - startMs,
                                    response.statusCode().isError() ? "HTTP " + response.statusCode().value() : null
                            );
                            if (response.statusCode().isError()) {
                                log.error("Merchant Hosted execute error: status={}, body={}", response.statusCode(), body);
                                throw new IllegalStateException("Execute thất bại: " + response.statusCode().value() + " " + body);
                            }
                            log.info("Merchant Hosted execute response: status={}, body={}", response.statusCode(), body);
                            return body;
                        }))
                .block(), "MERCHANT_HOSTED_EXECUTE");

        MerchantHostedTransaction tx = new MerchantHostedTransaction();
        tx.setOrderReference(request.getOrderReference());
        tx.setAmountMinor(request.getAmount() * 100);
        tx.setStatus(MerchantHostedStatus.PENDING);

        MerchantHostedExecuteResult result = parseExecuteResponse(responseJson);
        tx.setTransactionId(result.getTransactionId());
        tx.setDataKey(result.getDataKey());
        tx.setResponseCode(result.getRspCode());
        tx.setStatus(result.isSuccess() ? MerchantHostedStatus.PENDING : MerchantHostedStatus.FAILED);
        transactionRepository.save(tx);
        log.info("Merchant Hosted execute parsed result: success={}, rspCode={}, transactionId={}",
                result.isSuccess(), result.getRspCode(), result.getTransactionId());
        return result;
    }

    public String getPaymentInfoJson() {
        String token = authenticate();
        JsonArray paymentConfigs = queryPaymentInfo(token);
        return paymentConfigs == null ? "[]" : paymentConfigs.toString();
    }

    private void validateExecuteCondition(String token, MerchantHostedPayRequest request) {
        JsonArray paymentConfigs = queryPaymentInfo(token);
        if (paymentConfigs == null || paymentConfigs.isEmpty()) {
            throw new IllegalStateException("Không lấy được cấu hình payment-info từ VNPAY.");
        }

        JsonObject bankConfig = findBankConfig(paymentConfigs, request.getBankCode());
        if (bankConfig == null) {
            throw new IllegalArgumentException("bankCode không hợp lệ với terminal hiện tại: " + request.getBankCode());
        }

        JsonObject payMethodConfig = findPayMethodConfig(bankConfig, request.getPayMethod());
        if (payMethodConfig == null) {
            throw new IllegalArgumentException("payMethod không hỗ trợ cho bankCode " + request.getBankCode() + ": " + request.getPayMethod());
        }

        List<String> missingFields = findMissingMandatoryFields(payMethodConfig, request);
        if (!missingFields.isEmpty()) {
            throw new IllegalArgumentException("Thiếu dữ liệu bắt buộc theo payment-info: " + String.join(", ", missingFields));
        }
    }

    private JsonArray queryPaymentInfo(String token) {
        long startMs = System.currentTimeMillis();
        String url = config.getApiUrl() + "/category/payment-info?tmnCode=" + config.getTmnCode() + "&service=" + config.getServiceCode();
        String responseJson = withRetryOnPrematureClose(() -> webClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/category/payment-info")
                        .queryParam("tmnCode", config.getTmnCode())
                        .queryParam("service", config.getServiceCode())
                        .build())
                .header("Authorization", token)
                .exchangeToMono(response -> response.bodyToMono(String.class)
                        .defaultIfEmpty("")
                        .map(body -> {
                            auditLogService.logOutbound(
                                    VNPayAuditFlow.MERCHANT_HOSTED,
                                    "MERCHANT_HOSTED_PAYMENT_INFO",
                                    null,
                                    url,
                                    "GET",
                                    null,
                                    response.statusCode().value(),
                                    body,
                                    System.currentTimeMillis() - startMs,
                                    response.statusCode().isError() ? "HTTP " + response.statusCode().value() : null
                            );
                            if (response.statusCode().isError()) {
                                throw new IllegalStateException("payment-info thất bại: HTTP " + response.statusCode().value());
                            }
                            return body;
                        }))
                .block(), "MERCHANT_HOSTED_PAYMENT_INFO");

        if (isBlank(responseJson)) {
            return null;
        }
        JsonObject resp = JsonParser.parseString(responseJson).getAsJsonObject();
        String rspCode = getString(resp, "rspCode");
        if (!"00".equals(rspCode)) {
            throw new IllegalStateException("payment-info thất bại: " + defaultString(rspCode, "") + " - " + defaultString(getString(resp, "rspMsg"), ""));
        }
        return getArray(resp, "data");
    }

    private JsonObject findBankConfig(JsonArray configs, String bankCode) {
        if (configs == null) {
            return null;
        }
        for (JsonElement el : configs) {
            if (!el.isJsonObject()) {
                continue;
            }
            JsonObject bank = el.getAsJsonObject();
            if (bankCode != null && bankCode.equalsIgnoreCase(defaultString(getString(bank, "bankCode"), ""))) {
                return bank;
            }
        }
        return null;
    }

    private JsonObject findPayMethodConfig(JsonObject bankConfig, String payMethod) {
        JsonArray payMethods = getArray(bankConfig, "payMethods");
        if (payMethods == null) {
            return null;
        }
        for (JsonElement el : payMethods) {
            if (!el.isJsonObject()) {
                continue;
            }
            JsonObject method = el.getAsJsonObject();
            if (payMethod != null && payMethod.equalsIgnoreCase(defaultString(getString(method, "payMethod"), ""))) {
                return method;
            }
        }
        return null;
    }

    private List<String> findMissingMandatoryFields(JsonObject payMethodConfig, MerchantHostedPayRequest request) {
        List<String> missing = new ArrayList<>();
        JsonArray fieldConfigs = getArray(payMethodConfig, "fieldConfigs");
        if (fieldConfigs == null) {
            return missing;
        }
        for (JsonElement el : fieldConfigs) {
            if (!el.isJsonObject()) {
                continue;
            }
            JsonObject cfg = el.getAsJsonObject();
            boolean mandatory = Boolean.parseBoolean(defaultString(getString(cfg, "mandatory"), "false"));
            if (!mandatory) {
                continue;
            }
            String key = getString(cfg, "key");
            if (isBlank(key)) {
                continue;
            }
            if (isBlank(resolveFieldValue(key, request))) {
                missing.add(key);
            }
        }
        return missing;
    }

    private String resolveFieldValue(String key, MerchantHostedPayRequest request) {
        return switch (key) {
            case "card.cardNumber" -> request.getCardNumber();
            case "card.cardHolder" -> request.getCardHolder();
            case "card.issuingDate" -> request.getIssuingDate();
            case "card.expiryDate" -> request.getExpiryDate();
            case "card.securityCode" -> request.getSecurityCode();
            case "account.accountNumber" -> request.getAccountNumber();
            case "account.accountHolder" -> request.getAccountHolder();
            case "ib.username" -> request.getIbUsername();
            case "auth.authType" -> request.getAuthType();
            case "customerInfo.fullName" -> request.getCustomerFullName();
            case "customerInfo.email" -> request.getCustomerEmail();
            case "customerInfo.address" -> request.getCustomerAddress();
            case "customerInfo.city" -> request.getCustomerCity();
            case "customerInfo.country" -> request.getCustomerCountry();
            default -> "";
        };
    }

    @Transactional
    public MerchantHostedReturnResult processReturn(Map<String, String> params) {
        MerchantHostedReturnResult result = buildReturnResult(params);

        String receivedHash = getParam(params, "vnp_SecureHash", "vnp_securehash");
        String calculatedHash = createSecureHash(params);
        boolean signatureValid = calculatedHash.equalsIgnoreCase(defaultString(receivedHash, ""));
        result.setSignatureValid(signatureValid);
        log.info("Merchant Hosted return received: txnRef={}, signatureValid={}", result.getTxnRef(), signatureValid);

        if (!signatureValid) {
            result.setSuccess(false);
            result.setMessage("Lỗi xác thực dữ liệu (Invalid Signature).");
            log.warn("Merchant Hosted return invalid signature: txnRef={}", result.getTxnRef());
            return result;
        }

        Optional<MerchantHostedTransaction> txOpt = transactionRepository.findByOrderReference(result.getTxnRef());
        if (txOpt.isEmpty()) {
            result.setSuccess(false);
            result.setMessage("Không tìm thấy đơn hàng.");
            log.warn("Merchant Hosted return order not found: txnRef={}", result.getTxnRef());
            return result;
        }

        MerchantHostedTransaction tx = txOpt.get();
        Long amount = parseLongSafe(result.getAmount());
        if (amount != null && amount != tx.getAmountMinor()) {
            result.setSuccess(false);
            result.setMessage("Số tiền không hợp lệ.");
            log.warn("Merchant Hosted return invalid amount: txnRef={}, expected={}, actual={}",
                    result.getTxnRef(), tx.getAmountMinor(), amount);
            return result;
        }

        tx.setResponseCode(result.getResponseCode());
        tx.setTransactionStatus(result.getTransactionStatus());
        tx.setTransactionNo(result.getTransactionNo());
        tx.setPayDate(result.getPayDate());

        boolean success = "00".equals(result.getResponseCode()) && "00".equals(defaultString(result.getTransactionStatus(), "00"));
        tx.setStatus(success ? MerchantHostedStatus.SUCCESS : MerchantHostedStatus.FAILED);
        transactionRepository.save(tx);

        result.setSuccess(success);
        result.setMessage(success ? "Thanh toán Merchant Hosted thành công!" : "Giao dịch không thành công.");
        log.info("Merchant Hosted return processed: txnRef={}, responseCode={}, transactionStatus={}, success={}",
                result.getTxnRef(), result.getResponseCode(), result.getTransactionStatus(), success);
        return result;
    }

    @Transactional
    public Map<String, String> processIpn(Map<String, String> params) {
        String receivedHash = getParam(params, "vnp_SecureHash", "vnp_securehash");
        String calculatedHash = createSecureHash(params);
        if (!calculatedHash.equalsIgnoreCase(defaultString(receivedHash, ""))) {
            log.warn("Merchant Hosted IPN invalid checksum");
            return createIpnResponse("97", "Invalid Checksum");
        }

        String orderRef = getParam(params, "vnp_TxnRef", "vnp_txn_ref");
        if (isBlank(orderRef)) {
            log.warn("Merchant Hosted IPN missing orderRef");
            return createIpnResponse("01", "Order not Found");
        }

        Optional<MerchantHostedTransaction> txOpt = transactionRepository.findByOrderReference(orderRef);
        if (txOpt.isEmpty()) {
            log.warn("Merchant Hosted IPN order not found: txnRef={}", orderRef);
            return createIpnResponse("01", "Order not Found");
        }

        MerchantHostedTransaction tx = txOpt.get();
        Long amount = parseLongSafe(getParam(params, "vnp_Amount", "vnp_amount"));
        if (amount != null && amount != tx.getAmountMinor()) {
            log.warn("Merchant Hosted IPN invalid amount: txnRef={}, expected={}, actual={}",
                    orderRef, tx.getAmountMinor(), amount);
            return createIpnResponse("04", "Invalid Amount");
        }

        if (tx.getStatus() == MerchantHostedStatus.SUCCESS) {
            log.info("Merchant Hosted IPN already confirmed: txnRef={}", orderRef);
            return createIpnResponse("02", "Order already confirmed");
        }

        String responseCode = getParam(params, "vnp_ResponseCode", "vnp_response_code");
        String transactionStatus = getParam(params, "vnp_TransactionStatus", "vnp_transaction_status");
        String transactionNo = getParam(params, "vnp_TransactionNo", "vnp_transaction_no");
        String payDate = getParam(params, "vnp_PayDate", "vnp_pay_date");

        tx.setResponseCode(responseCode);
        tx.setTransactionStatus(transactionStatus);
        tx.setTransactionNo(transactionNo);
        tx.setPayDate(payDate);
        boolean success = "00".equals(responseCode) && "00".equals(defaultString(transactionStatus, "00"));
        tx.setStatus(success ? MerchantHostedStatus.SUCCESS : MerchantHostedStatus.FAILED);
        transactionRepository.save(tx);
        log.info("Merchant Hosted IPN processed: txnRef={}, responseCode={}, transactionStatus={}, success={}",
                orderRef, responseCode, transactionStatus, success);
        return createIpnResponse("00", "Confirm Success");
    }

    private MerchantHostedExecuteResult parseExecuteResponse(String responseJson) {
        MerchantHostedExecuteResult result = new MerchantHostedExecuteResult();
        result.setRawResponse(responseJson);
        if (responseJson == null || responseJson.isBlank()) {
            result.setSuccess(false);
            result.setSignatureValid(false);
            result.setRspCode("99");
            result.setRspMsg("Empty response");
            result.setMessage("Không nhận được phản hồi từ VNPAY.");
            return result;
        }

        JsonObject resp = JsonParser.parseString(responseJson).getAsJsonObject();
        result.setRspCode(getString(resp, "rspCode"));
        result.setRspMsg(getString(resp, "rspMsg"));
        result.setDataKey(getString(resp, "dataKey"));
        JsonObject tx = getObject(resp, "transaction");
        if (tx != null) {
            result.setTransactionId(getString(tx, "id"));
            result.setAmount(getString(tx, "amount"));
            result.setCurrCode(getString(tx, "currCode"));
        }

        boolean signatureValid = verifyExecuteChecksum(resp);
        result.setSignatureValid(signatureValid);
        result.setSuccess(signatureValid && "00".equals(result.getRspCode()));
        result.setMessage(result.isSuccess() ? "Execute thành công. Bấm tiếp tục để xác nhận OTP." : defaultString(result.getRspMsg(), "Execute thất bại."));
        return result;
    }

    private boolean verifyExecuteChecksum(JsonObject resp) {
        String secureHash = getString(resp, "secureHash");
        if (isBlank(secureHash)) {
            return true;
        }
        String rspCode = getString(resp, "rspCode");
        String rspMsg = getString(resp, "rspMsg");
        String addData = getString(resp, "addData");
        String dataKey = getString(resp, "dataKey");
        JsonObject tx = getObject(resp, "transaction");
        String id = getString(tx, "id");
        String amount = getString(tx, "amount");
        String currCode = getString(tx, "currCode");
        String hashData = String.join("|",
                defaultString(rspCode, ""),
                defaultString(rspMsg, ""),
                defaultString(id, ""),
                defaultString(amount, ""),
                defaultString(currCode, ""),
                defaultString(addData, ""),
                defaultString(dataKey, "")
        );
        return VNPayUtils.hmacSHA512(config.getSecretKey(), hashData).equalsIgnoreCase(secureHash);
    }

    private String authenticate() {
        JsonObject body = new JsonObject();
        body.addProperty("clientId", config.getClientId());
        body.addProperty("username", config.getUsername());
        body.addProperty("password", config.getPassword());
        body.addProperty("clientSecret", config.getClientSecret());

        long startMs = System.currentTimeMillis();
        String url = config.getApiUrl() + "/oauth/authenticate";
        log.info("Merchant Hosted auth call: endpoint=/oauth/authenticate, clientId={}, username={}",
                config.getClientId(), config.getUsername());
        String responseJson = withRetryOnPrematureClose(() -> webClient.post()
                .uri("/oauth/authenticate")
                .header("Content-Type", "application/json")
                .bodyValue(body.toString())
                .exchangeToMono(response -> response.bodyToMono(String.class)
                        .defaultIfEmpty("")
                        .map(respBody -> {
                            auditLogService.logOutbound(
                                    VNPayAuditFlow.MERCHANT_HOSTED,
                                    "MERCHANT_HOSTED_AUTH",
                                    null,
                                    url,
                                    "POST",
                                    body.toString(),
                                    response.statusCode().value(),
                                    respBody,
                                    System.currentTimeMillis() - startMs,
                                    response.statusCode().isError() ? "HTTP " + response.statusCode().value() : null
                            );
                            if (response.statusCode().isError()) {
                                log.error("Merchant Hosted auth HTTP error: status={}, body={}", response.statusCode(), respBody);
                                throw new IllegalStateException("Auth thất bại: " + response.statusCode().value() + " " + respBody);
                            }
                            log.info("Merchant Hosted auth response: status={}, body={}", response.statusCode(), respBody);
                            return respBody;
                        }))
                .block(), "MERCHANT_HOSTED_AUTH");

        if (responseJson == null || responseJson.isBlank()) {
            throw new IllegalStateException("Auth thất bại: empty response");
        }

        JsonObject resp = JsonParser.parseString(responseJson).getAsJsonObject();
        if (!"00".equals(getString(resp, "rspCode"))) {
            log.warn("Merchant Hosted auth business failure: rspCode={}, rspMsg={}",
                    getString(resp, "rspCode"), getString(resp, "rspMsg"));
            throw new IllegalStateException("Auth thất bại: " + getString(resp, "rspCode") + " - " + getString(resp, "rspMsg"));
        }
        JsonObject data = getObject(resp, "data");
        log.info("Merchant Hosted auth success");
        return getString(data, "tokenType") + " " + getString(data, "accessToken");
    }

    private MerchantHostedReturnResult buildReturnResult(Map<String, String> params) {
        MerchantHostedReturnResult result = new MerchantHostedReturnResult();
        result.setTxnRef(getParam(params, "vnp_TxnRef", "vnp_txn_ref"));
        result.setAmount(getParam(params, "vnp_Amount", "vnp_amount"));
        result.setOrderInfo(getParam(params, "vnp_OrderInfo", "vnp_txn_desc"));
        result.setResponseCode(getParam(params, "vnp_ResponseCode", "vnp_response_code"));
        result.setTransactionStatus(getParam(params, "vnp_TransactionStatus", "vnp_transaction_status"));
        result.setTransactionNo(getParam(params, "vnp_TransactionNo", "vnp_transaction_no"));
        result.setPayDate(getParam(params, "vnp_PayDate", "vnp_pay_date"));
        result.setBankCode(getParam(params, "vnp_BankCode", "vnp_bank_code"));
        result.setCardType(getParam(params, "vnp_CardType", "vnp_card_type"));
        return result;
    }

    private String buildExecuteHashData(
            MerchantHostedPayRequest request,
            String reqId,
            String mcDate,
            String clientIp,
            String userAgent,
            String locale) {
        return String.join("|",
                reqId,
                config.getTmnCode(),
                config.getServiceCode(),
                COMMAND_PAY,
                request.getOrderReference(),
                request.getOrderInfo(),
                request.getOrderType(),
                request.getBankCode(),
                request.getPayMethod(),
                String.valueOf(request.getAmount() * 100),
                CURR_CODE,
                config.getReturnUrl(),
                mcDate,
                defaultString(request.getCardNumber(), ""),
                defaultString(request.getCardHolder(), ""),
                defaultString(request.getIssuingDate(), ""),
                defaultString(request.getExpiryDate(), ""),
                defaultString(request.getSecurityCode(), ""),
                defaultString(request.getAccountNumber(), ""),
                defaultString(request.getAccountHolder(), ""),
                defaultString(request.getIbUsername(), ""),
                defaultString(request.getAuthType(), ""),
                defaultString(request.getCustomerFullName(), ""),
                defaultString(request.getCustomerEmail(), ""),
                defaultString(request.getCustomerAddress(), ""),
                defaultString(request.getCustomerCity(), ""),
                defaultString(request.getCustomerCountry(), ""),
                defaultString(clientIp, ""),
                defaultString(userAgent, ""),
                defaultString(config.getVersion(), ""),
                defaultString(locale, "")
        );
    }

    private String createSecureHash(Map<String, String> params) {
        List<String> names = new ArrayList<>(params.keySet());
        Collections.sort(names);
        StringBuilder hashData = new StringBuilder();
        for (String name : names) {
            if (name == null) {
                continue;
            }
            if ("vnp_SecureHash".equalsIgnoreCase(name)
                    || "vnp_securehash".equalsIgnoreCase(name)
                    || "vnp_SecureHashType".equalsIgnoreCase(name)
                    || "vnp_securehashtype".equalsIgnoreCase(name)) {
                continue;
            }
            String value = params.get(name);
            if (isBlank(value)) {
                continue;
            }
            hashData.append(name)
                    .append("=")
                    .append(URLEncoder.encode(value, StandardCharsets.US_ASCII))
                    .append("&");
        }
        if (hashData.length() > 0) {
            hashData.setLength(hashData.length() - 1);
        }
        return VNPayUtils.hmacSHA512(config.getSecretKey(), hashData.toString());
    }

    private <T> T withRetryOnPrematureClose(Supplier<T> supplier, String action) {
        try {
            return supplier.get();
        } catch (WebClientRequestException ex) {
            if (!isPrematureClose(ex)) {
                log.error("Merchant Hosted request error without retry: action={}, message={}", action, ex.getMessage());
                throw ex;
            }
            log.warn("Merchant Hosted premature close, retrying once: action={}", action);
            auditLogService.logOutbound(
                    VNPayAuditFlow.MERCHANT_HOSTED,
                    action + "_RETRY",
                    null,
                    config.getApiUrl(),
                    "POST",
                    null,
                    null,
                    null,
                    null,
                    "Retry once due to premature close"
            );
            T result = supplier.get();
            log.info("Merchant Hosted retry succeeded: action={}", action);
            return result;
        }
    }

    private boolean isPrematureClose(WebClientRequestException ex) {
        Throwable cause = ex.getCause();
        return cause != null && cause.getClass().getName().contains("PrematureCloseException");
    }

    private Map<String, String> createIpnResponse(String rspCode, String message) {
        Map<String, String> response = new HashMap<>();
        response.put("RspCode", rspCode);
        response.put("Message", message);
        return response;
    }

    private String getNowGmt7() {
        Calendar cld = Calendar.getInstance(TimeZone.getTimeZone("Etc/GMT+7"));
        SimpleDateFormat formatter = new SimpleDateFormat("yyyyMMddHHmmss");
        return formatter.format(cld.getTime());
    }

    private String normalizeLocale(String locale) {
        if (locale == null || locale.isBlank()) {
            return "vn";
        }
        String lower = locale.trim().toLowerCase(Locale.ROOT);
        return (lower.equals("vn") || lower.equals("en")) ? lower : "vn";
    }

    private String getParam(Map<String, String> params, String... keys) {
        for (String key : keys) {
            if (params.containsKey(key)) {
                return params.get(key);
            }
        }
        return null;
    }

    private String getString(JsonObject obj, String key) {
        if (obj == null || !obj.has(key)) {
            return null;
        }
        JsonElement el = obj.get(key);
        if (el == null || el.isJsonNull()) {
            return null;
        }
        return el.getAsString();
    }

    private JsonObject getObject(JsonObject obj, String key) {
        if (obj == null || !obj.has(key) || !obj.get(key).isJsonObject()) {
            return null;
        }
        return obj.getAsJsonObject(key);
    }

    private JsonArray getArray(JsonObject obj, String key) {
        if (obj == null || !obj.has(key) || !obj.get(key).isJsonArray()) {
            return null;
        }
        return obj.getAsJsonArray(key);
    }

    private Long parseLongSafe(String value) {
        try {
            if (isBlank(value)) {
                return null;
            }
            return Long.parseLong(value);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private String defaultString(String value, String defaultValue) {
        return value == null ? defaultValue : value;
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
