package com.vnpay.springboot.merchanthosted.controller;

import com.vnpay.springboot.Config.VNPayMerchantHostedConfig;
import com.vnpay.springboot.Util.VNPayUtils;
import com.vnpay.springboot.audit.entity.VNPayAuditFlow;
import com.vnpay.springboot.audit.service.VNPayAuditLogService;
import com.vnpay.springboot.merchanthosted.dto.MerchantHostedExecuteResult;
import com.vnpay.springboot.merchanthosted.dto.MerchantHostedPayRequest;
import com.vnpay.springboot.merchanthosted.dto.MerchantHostedReturnResult;
import com.vnpay.springboot.merchanthosted.service.VNPayMerchantHostedService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.ResponseBody;

import java.util.Enumeration;
import java.util.HashMap;
import java.util.Map;

@Controller
@RequestMapping("/vnpay/merchant-hosted")
public class VNPayMerchantHostedController {

    private final VNPayMerchantHostedService service;
    private final VNPayMerchantHostedConfig config;
    private final VNPayAuditLogService auditLogService;

    public VNPayMerchantHostedController(
            VNPayMerchantHostedService service,
            VNPayMerchantHostedConfig config,
            VNPayAuditLogService auditLogService) {
        this.service = service;
        this.config = config;
        this.auditLogService = auditLogService;
    }

    @GetMapping("/pay")
    public String showPayForm(Model model) {
        enrichPayFormModel(model);
        return "vnpay_merchant_hosted_pay";
    }

    @PostMapping("/pay")
    public String executePay(
            @Valid MerchantHostedPayRequest request,
            BindingResult bindingResult,
            HttpServletRequest httpRequest,
            Model model) {
        if (bindingResult.hasErrors()) {
            model.addAttribute("error", "Vui lòng kiểm tra lại thông tin Merchant Hosted.");
            enrichPayFormModel(model);
            return "vnpay_merchant_hosted_pay";
        }

        try {
            MerchantHostedExecuteResult result = service.executePay(
                    request,
                    VNPayUtils.getIpAddress(httpRequest),
                    getUserAgent(httpRequest)
            );
            model.addAttribute("result", result);
            model.addAttribute("confirmUrl", config.getConfirmUrl());
            model.addAttribute("tmnCode", config.getTmnCode());
            return "vnpay_merchant_hosted_pay_result";
        } catch (IllegalArgumentException | IllegalStateException ex) {
            model.addAttribute("error", ex.getMessage());
            enrichPayFormModel(model);
            return "vnpay_merchant_hosted_pay";
        }
    }

    private void enrichPayFormModel(Model model) {
        model.addAttribute("defaultReturnUrl", config.getReturnUrl());
        try {
            model.addAttribute("paymentInfoJson", service.getPaymentInfoJson());
        } catch (IllegalStateException ex) {
            model.addAttribute("paymentInfoJson", "[]");
            model.addAttribute("paymentInfoError", "Không tải được payment-info từ VNPAY: " + ex.getMessage());
        }
    }

    @GetMapping("/return")
    public String handleReturn(HttpServletRequest request, Model model) {
        Map<String, String> params = collectParams(request);
        auditLogService.logInbound(
                VNPayAuditFlow.MERCHANT_HOSTED,
                "MERCHANT_HOSTED_RETURN",
                getCorrId(params),
                VNPayUtils.getFullRequestUrl(request),
                request.getMethod(),
                VNPayUtils.getIpAddress(request),
                getUserAgent(request),
                params
        );
        MerchantHostedReturnResult result = service.processReturn(params);
        model.addAttribute("result", result);
        return "vnpay_merchant_hosted_return";
    }

    @RequestMapping(value = "/ipn", method = {RequestMethod.GET, RequestMethod.POST})
    @ResponseBody
    public Map<String, String> handleIpn(HttpServletRequest request) {
        Map<String, String> params = collectParams(request);
        auditLogService.logInbound(
                VNPayAuditFlow.MERCHANT_HOSTED,
                "MERCHANT_HOSTED_IPN",
                getCorrId(params),
                VNPayUtils.getFullRequestUrl(request),
                request.getMethod(),
                VNPayUtils.getIpAddress(request),
                getUserAgent(request),
                params
        );
        return service.processIpn(params);
    }

    private String getCorrId(Map<String, String> params) {
        String value = params.get("vnp_TxnRef");
        return (value == null || value.isBlank()) ? params.get("vnp_txn_ref") : value;
    }

    private Map<String, String> collectParams(HttpServletRequest request) {
        Map<String, String> params = new HashMap<>();
        Enumeration<String> names = request.getParameterNames();
        while (names.hasMoreElements()) {
            String name = names.nextElement();
            params.put(name, request.getParameter(name));
        }
        return params;
    }

    private String getUserAgent(HttpServletRequest request) {
        String userAgent = request.getHeader("User-Agent");
        return userAgent == null ? "Unknown" : userAgent;
    }
}
