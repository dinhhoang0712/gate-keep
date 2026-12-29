package com.ticketing.payment.infrastructure.vnpay;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ticketing.payment.application.port.OnlinePaymentPort;
import com.ticketing.payment.application.port.ProviderOutcomePolicy;
import com.ticketing.payment.application.port.ProviderQueryException;
import com.ticketing.payment.domain.model.PaymentRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.EOFException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.URI;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** VNPay (sandbox or production, by {@code ticketing.payment.vnpay.*}) behind {@link OnlinePaymentPort}. */
@Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnExpression(com.ticketing.payment.application.service.PaymentCapabilities.VNPAY_ENABLED_EXPRESSION)
@Slf4j
public class VnpayGateway implements OnlinePaymentPort {

    static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh"); // UTC+7, no DST
    static final DateTimeFormatter VN_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(VN_ZONE);
    private static final String VERSION = "2.1.0";
    private static final int QUERY_MAX_ATTEMPTS = 3;
    // Leave headroom for local persistence and outbox work inside the full sync request budget.
    private static final Duration QUERY_RETRY_BUDGET = Duration.ofMillis(1200);
    private static final Duration QUERY_ATTEMPT_TIMEOUT = Duration.ofMillis(350);
    private static final Duration QUERY_RETRY_DELAY = Duration.ofMillis(50);
    private static final Duration REFUND_TIMEOUT = Duration.ofSeconds(15);

    private static final List<String> QUERY_REQUEST_FIELDS = List.of("vnp_RequestId", "vnp_Version", "vnp_Command",
            "vnp_TmnCode", "vnp_TxnRef", "vnp_TransactionDate", "vnp_CreateDate", "vnp_IpAddr", "vnp_OrderInfo");
    private static final List<String> REFUND_REQUEST_FIELDS = List.of("vnp_RequestId", "vnp_Version", "vnp_Command",
            "vnp_TmnCode", "vnp_TransactionType", "vnp_TxnRef", "vnp_Amount", "vnp_TransactionNo", "vnp_TransactionDate",
            "vnp_CreateBy", "vnp_CreateDate", "vnp_IpAddr", "vnp_OrderInfo");
    private static final List<String> QUERY_RESPONSE_FIELDS = List.of("vnp_ResponseId", "vnp_Command", "vnp_ResponseCode",
            "vnp_Message", "vnp_TmnCode", "vnp_TxnRef", "vnp_Amount", "vnp_BankCode", "vnp_PayDate", "vnp_TransactionNo",
            "vnp_TransactionType", "vnp_TransactionStatus", "vnp_OrderInfo", "vnp_PromotionCode", "vnp_PromotionAmount");
    private static final List<String> REFUND_RESPONSE_FIELDS = List.of("vnp_ResponseId", "vnp_Command", "vnp_ResponseCode",
            "vnp_Message", "vnp_TmnCode", "vnp_TxnRef", "vnp_Amount", "vnp_BankCode", "vnp_PayDate", "vnp_TransactionNo",
            "vnp_TransactionType", "vnp_TransactionStatus", "vnp_OrderInfo");

    private final VnpaySigner signer;
    private final ObjectMapper objectMapper;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    private final String tmnCode;
    private final String payUrl;
    private final String apiUrl;
    private final String returnUrl;
    private final String orderType;
    private final String serverIp;
    private final boolean queryFailureDefinitive;

    public VnpayGateway(
            ObjectMapper objectMapper,
            @Value("${ticketing.payment.vnpay.tmn-code:}") String tmnCode,
            @Value("${ticketing.payment.vnpay.hash-secret:}") String hashSecret,
            @Value("${ticketing.payment.vnpay.pay-url:https://sandbox.vnpayment.vn/paymentv2/vpcpay.html}") String payUrl,
            @Value("${ticketing.payment.vnpay.api-url:https://sandbox.vnpayment.vn/merchant_webapi/api/transaction}") String apiUrl,
            @Value("${ticketing.payment.vnpay.return-url:}") String returnUrl,
            @Value("${ticketing.payment.vnpay.order-type:other}") String orderType,
            @Value("${ticketing.payment.vnpay.server-ip:127.0.0.1}") String serverIp,
            @Value("${ticketing.payment.vnpay.query-failure-definitive:false}") boolean queryFailureDefinitive) {
        if (tmnCode.isBlank() || hashSecret.isBlank() || returnUrl.isBlank()) {
            // Fail at startup, not on the first buyer's checkout.
            throw new IllegalStateException("VNPay is enabled (ticketing.payment.vnpay.enabled, or the legacy ticketing.payment.provider=vnpay) and requires ticketing.payment.vnpay.tmn-code, "
                    + "hash-secret and return-url (see docs/setup.md)");
        }
        this.objectMapper = objectMapper;
        this.signer = new VnpaySigner(hashSecret);
        this.tmnCode = tmnCode;
        this.payUrl = payUrl;
        this.apiUrl = apiUrl;
        this.returnUrl = returnUrl;
        this.orderType = orderType;
        this.serverIp = serverIp;
        this.queryFailureDefinitive = queryFailureDefinitive;
    }

    public static String formatVnTime(Instant instant) {
        return VN_TIME.format(instant);
    }

    @Override
    public String buildPaymentUrl(PaymentRequest payment, String clientIp) {
        Map<String, String> params = new TreeMap<>();
        params.put("vnp_Version", VERSION);
        params.put("vnp_Command", "pay");
        params.put("vnp_TmnCode", tmnCode);
        params.put("vnp_Amount", String.valueOf(payment.getAmountCents())); // VND x 100 == our cents
        params.put("vnp_CreateDate", payment.getProviderCreatedAt());
        params.put("vnp_CurrCode", "VND");
        params.put("vnp_IpAddr", clientIp == null || clientIp.isBlank() ? "127.0.0.1" : clientIp);
        params.put("vnp_Locale", "vn");
        params.put("vnp_OrderInfo", "Thanh toan ve " + payment.getTxnRef()); // unaccented, no special characters
        params.put("vnp_OrderType", orderType);
        params.put("vnp_ReturnUrl", returnUrl);
        params.put("vnp_ExpireDate", formatVnTime(payment.getPayExpiresAt()));
        params.put("vnp_TxnRef", payment.getTxnRef());
        return payUrl + "?" + VnpaySigner.canonicalQuery(params) + "&vnp_SecureHash=" + signer.signQuery(params);
    }

    @Override
    public Optional<ProviderCallback> verifyCallback(Map<String, String> params) {
        String hash = params.get("vnp_SecureHash");
        if (!signer.verifyQuery(params, hash)) {
            return Optional.empty();
        }
        String txnRef = params.get("vnp_TxnRef");
        String amount = params.get("vnp_Amount");
        if (txnRef == null || amount == null || !amount.matches("\\d{1,12}")) {
            return Optional.empty();
        }
        // F-07: a callback for another merchant is rejected before any state is touched (the field is required by the contract).
        if (!tmnCode.equals(params.get("vnp_TmnCode"))) {
            return Optional.empty();
        }
        // Both fields must be "00": ResponseCode alone can be 00 while the transaction itself is not final.
        boolean success = "00".equals(params.get("vnp_ResponseCode")) && "00".equals(params.get("vnp_TransactionStatus"));
        return Optional.of(new ProviderCallback(txnRef, Long.parseLong(amount), success,
                params.get("vnp_TransactionNo"), params.get("vnp_PayDate"), params.get("vnp_ResponseCode"),
                params.get("vnp_TransactionStatus")));
    }

    @Override
    public ProviderTransaction query(PaymentRequest payment) {
        Map<String, String> res = queryResponse(payment);
        String code = res.get("vnp_ResponseCode");
        if ("91".equals(code)) {
            if (differsWhenPresent(res.get("vnp_Command"), "querydr")
                    || differsWhenPresent(res.get("vnp_TmnCode"), tmnCode)
                    || differsWhenPresent(res.get("vnp_TxnRef"), payment.getTxnRef())) {
                throw new ProviderQueryException("VNPay querydr not-found response does not match the payment");
            }
            return new ProviderTransaction(TransactionState.NOT_FOUND, 0, null, null, res.get("vnp_Message"), code, null);
        }
        if (!"00".equals(code)) {
            throw new ProviderQueryException("VNPay querydr failed: " + code + " " + res.get("vnp_Message"));
        }
        if (!matchesTransaction(payment, res, "querydr", "01")) {
            throw new ProviderQueryException("VNPay querydr response does not match the payment");
        }
        long amount;
        try {
            amount = res.get("vnp_Amount") == null ? 0 : Long.parseLong(res.get("vnp_Amount"));
        } catch (NumberFormatException e) {
            throw new ProviderQueryException("VNPay querydr returned an invalid amount", e);
        }
        TransactionState state = switch (String.valueOf(res.get("vnp_TransactionStatus"))) {
            case "00" -> TransactionState.SUCCESS;
            case "01" -> TransactionState.PENDING;
            // 02 is "error" in the contract, but its consistency with the Sandbox merchant is unproven (OI-05): definitive only when enabled.
            case "02" -> queryFailureDefinitive ? TransactionState.FAILED : TransactionState.AMBIGUOUS;
            case "04", "07" -> TransactionState.POSSIBLE_CAPTURE; // debited-but-not-successful / suspected: never a no-capture proof
            default -> throw new ProviderQueryException("VNPay querydr returned an unknown payment status");
        };
        return new ProviderTransaction(state, amount, res.get("vnp_TransactionNo"), res.get("vnp_PayDate"), res.get("vnp_Message"),
                code, res.get("vnp_TransactionStatus"));
    }

    private static boolean differsWhenPresent(String actual, String expected) {
        return actual != null && !actual.isBlank() && !actual.equals(expected);
    }

    private Map<String, String> queryResponse(PaymentRequest payment) {
        Map<String, String> req = new LinkedHashMap<>();
        req.put("vnp_RequestId", UUID.randomUUID().toString().replace("-", ""));
        req.put("vnp_Version", VERSION);
        req.put("vnp_Command", "querydr");
        req.put("vnp_TmnCode", tmnCode);
        req.put("vnp_TxnRef", payment.getTxnRef());
        req.put("vnp_OrderInfo", "Truy van giao dich " + payment.getTxnRef());
        req.put("vnp_TransactionDate", payment.getProviderCreatedAt());
        req.put("vnp_CreateDate", formatVnTime(Instant.now()));
        req.put("vnp_IpAddr", serverIp);
        req.put("vnp_SecureHash", signer.signPipe(req, QUERY_REQUEST_FIELDS));

        return postQuery(req, QUERY_RESPONSE_FIELDS);
    }

    @Override
    public RefundResult refund(PaymentRequest payment, String requestedBy) {
        Map<String, String> req = new LinkedHashMap<>();
        req.put("vnp_RequestId", payment.getRefundRequestId().toString().replace("-", ""));
        req.put("vnp_Version", VERSION);
        req.put("vnp_Command", "refund");
        req.put("vnp_TmnCode", tmnCode);
        req.put("vnp_TransactionType", "02"); // full refund
        req.put("vnp_TxnRef", payment.getTxnRef());
        req.put("vnp_Amount", String.valueOf(payment.getAmountCents()));
        req.put("vnp_OrderInfo", "Hoan tien giao dich " + payment.getTxnRef());
        req.put("vnp_TransactionNo", payment.getProviderTxnNo() == null ? "" : payment.getProviderTxnNo());
        req.put("vnp_TransactionDate", payment.getProviderCreatedAt());
        req.put("vnp_CreateBy", requestedBy);
        req.put("vnp_CreateDate", formatVnTime(Instant.now()));
        req.put("vnp_IpAddr", serverIp);
        req.put("vnp_SecureHash", signer.signPipe(req, REFUND_REQUEST_FIELDS));

        return refundResult(payment, post(req, REFUND_RESPONSE_FIELDS), "refund");
    }

    @Override
    public RefundResult lookupRefund(PaymentRequest payment) {
        return refundResult(payment, queryResponse(payment), "querydr");
    }

    private RefundResult refundResult(PaymentRequest payment, Map<String, String> res, String command) {
        String code = res.get("vnp_ResponseCode");
        boolean matching = matchesTransaction(payment, res, command, "02")
                && matchesAmount(res.get("vnp_Amount"), payment.getAmountCents());
        String status = res.get("vnp_TransactionStatus");
        boolean confirmed = matching && "00".equals(code) && "00".equals(status);
        // querydr identifies the payment, not a particular refund attempt. Only a response to the
        // refund submission can reject that attempt and allow another submission.
        boolean rejected = matching && "refund".equals(command)
                && ProviderOutcomePolicy.isDefinitiveRefundRejection(code, status);
        return new RefundResult(confirmed, rejected, code + " " + res.get("vnp_Message"));
    }

    private boolean matchesTransaction(PaymentRequest payment, Map<String, String> response, String command, String type) {
        return command.equals(response.get("vnp_Command"))
                && type.equals(response.get("vnp_TransactionType"))
                && tmnCode.equals(response.get("vnp_TmnCode"))
                && payment.getTxnRef().equals(response.get("vnp_TxnRef"));
    }

    private static boolean matchesAmount(String amount, long expected) {
        try {
            return Long.parseLong(amount) == expected;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private Map<String, String> post(Map<String, String> body, List<String> responseFields) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(apiUrl))
                    .timeout(REFUND_TIMEOUT)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body)))
                    .build();
            HttpResponse<String> response = sendWithin(request, System.nanoTime() + REFUND_TIMEOUT.toNanos());
            if (response.statusCode() / 100 != 2) {
                throw new IllegalStateException("VNPay API HTTP " + response.statusCode());
            }
            Map<String, Object> raw = objectMapper.readValue(response.body(), new TypeReference<>() {
            });
            Map<String, String> res = new LinkedHashMap<>();
            raw.forEach((k, v) -> res.put(k, v == null ? null : String.valueOf(v)));
            if (!signer.verifyPipe(res, responseFields, res.get("vnp_SecureHash"))) {
                // A response we cannot authenticate must never be acted on (it could be forged or tampered).
                throw new IllegalStateException("VNPay API response failed signature verification");
            }
            return res;
        } catch (IOException e) {
            throw new IllegalStateException("VNPay API call failed: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("VNPay API call interrupted", e);
        }
    }

    /** Retries only querydr transport failures and server errors; refund requests never use this path. */
    private Map<String, String> postQuery(Map<String, String> body, List<String> responseFields) {
        long deadline = System.nanoTime() + QUERY_RETRY_BUDGET.toNanos();
        final String json;
        try {
            json = objectMapper.writeValueAsString(body);
        } catch (JsonProcessingException e) {
            throw new ProviderQueryException("Unable to encode VNPay querydr request", e);
        }

        ProviderQueryException lastFailure = null;
        for (int attempt = 1; attempt <= QUERY_MAX_ATTEMPTS; attempt++) {
            long remainingNanos = deadline - System.nanoTime();
            if (remainingNanos <= 0) {
                break;
            }

            HttpResponse<String> response;
            try {
                long attemptNanos = Math.min(remainingNanos, QUERY_ATTEMPT_TIMEOUT.toNanos());
                HttpRequest request = HttpRequest.newBuilder(URI.create(apiUrl))
                        .timeout(Duration.ofNanos(attemptNanos))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(json))
                        .build();
                response = sendWithin(request, deadline - remainingNanos + attemptNanos);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ProviderQueryException("VNPay querydr call interrupted", e);
            } catch (IOException e) {
                lastFailure = new ProviderQueryException("VNPay querydr transport failed: " + e.getMessage(), e);
                if (!isTransientTransportFailure(e) || attempt == QUERY_MAX_ATTEMPTS
                        || !waitBeforeQueryRetry(deadline)) {
                    throw lastFailure;
                }
                continue;
            } catch (IllegalArgumentException e) {
                // Invalid provider URL or request configuration cannot be repaired by another attempt.
                throw new ProviderQueryException("Invalid VNPay querydr request configuration", e);
            }

            int status = response.statusCode();
            if (status >= 500 && status <= 599) {
                lastFailure = new ProviderQueryException("VNPay querydr API HTTP " + status);
                if (attempt == QUERY_MAX_ATTEMPTS || !waitBeforeQueryRetry(deadline)) {
                    throw lastFailure;
                }
                continue;
            }
            if (status / 100 != 2) {
                throw new ProviderQueryException("VNPay querydr API HTTP " + status);
            }

            Map<String, String> result = decodeResponse(response.body());
            if (!signer.verifyPipe(result, responseFields, result.get("vnp_SecureHash"))) {
                // An unauthenticated answer is never acted on and is not a transient failure.
                throw new ProviderQueryException("VNPay API response failed signature verification");
            }
            return result;
        }

        if (lastFailure != null) {
            throw lastFailure;
        }
        throw new ProviderQueryException("VNPay querydr retry budget elapsed before an attempt could start");
    }

    private HttpResponse<String> sendWithin(HttpRequest request, long deadline)
            throws InterruptedException, IOException {
        var response = http.sendAsync(request, HttpResponse.BodyHandlers.ofString());
        try {
            return response.get(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
        } catch (TimeoutException e) {
            response.cancel(true);
            throw new HttpTimeoutException("VNPay response was not fully received before the deadline");
        } catch (InterruptedException e) {
            response.cancel(true);
            throw e;
        } catch (ExecutionException e) {
            if (e.getCause() instanceof IOException failure) {
                throw failure;
            }
            throw new IOException("VNPay HTTP request failed", e.getCause());
        }
    }

    private Map<String, String> decodeResponse(String responseBody) {
        try {
            Map<String, Object> raw = objectMapper.readValue(responseBody, new TypeReference<>() {
            });
            Map<String, String> result = new LinkedHashMap<>();
            raw.forEach((key, value) -> result.put(key, value == null ? null : String.valueOf(value)));
            return result;
        } catch (IOException | RuntimeException e) {
            // Parsing and shape errors indicate a malformed response, so they are deliberately not retried.
            throw new ProviderQueryException("VNPay querydr returned a malformed response", e);
        }
    }

    private static boolean isTransientTransportFailure(IOException failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof HttpTimeoutException || cause instanceof SocketTimeoutException
                    || cause instanceof ConnectException || cause instanceof NoRouteToHostException
                    || cause instanceof UnknownHostException || cause instanceof SocketException
                    || cause instanceof EOFException) {
                return true;
            }
        }
        return false;
    }

    private static boolean waitBeforeQueryRetry(long deadline) {
        long remainingNanos = deadline - System.nanoTime();
        if (remainingNanos <= 0) {
            return false;
        }
        long delayNanos = Math.min(QUERY_RETRY_DELAY.toNanos(), remainingNanos);
        try {
            TimeUnit.NANOSECONDS.sleep(delayNanos);
            return System.nanoTime() < deadline;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ProviderQueryException("VNPay querydr retry interrupted", e);
        }
    }
}
