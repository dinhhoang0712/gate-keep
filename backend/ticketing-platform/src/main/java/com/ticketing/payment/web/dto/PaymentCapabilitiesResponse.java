package com.ticketing.payment.web.dto;

import com.ticketing.payment.application.service.PaymentCapabilities;

import java.util.List;

public record PaymentCapabilitiesResponse(List<MethodView> methods, boolean freeOrdersSupported) {
    public record MethodView(String code, String environment, String purpose) {
    }

    public static PaymentCapabilitiesResponse from(PaymentCapabilities.Snapshot s) {
        return new PaymentCapabilitiesResponse(s.methods().stream().filter(PaymentCapabilities.Method::enabled)
                .map(m -> new MethodView(m.code(), m.environment(), m.purpose())).toList(), s.freeOrdersSupported());
    }
}
