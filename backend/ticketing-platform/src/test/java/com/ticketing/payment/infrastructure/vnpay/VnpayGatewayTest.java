package com.ticketing.payment.infrastructure.vnpay;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.ticketing.payment.application.port.OnlinePaymentPort.TransactionState;
import com.ticketing.payment.application.port.ProviderQueryException;
import com.ticketing.payment.domain.model.PaymentRequest;
import com.ticketing.payment.domain.model.PaymentStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Talks to a local fake that signs its answers with the same scheme VNPay documents. */
class VnpayGatewayTest {

    private static final String SECRET = "TESTSECRET";
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final List<String> QUERY_RESPONSE = List.of("vnp_ResponseId", "vnp_Command", "vnp_ResponseCode",
            "vnp_Message", "vnp_TmnCode", "vnp_TxnRef", "vnp_Amount", "vnp_BankCode", "vnp_PayDate", "vnp_TransactionNo",
            "vnp_TransactionType", "vnp_TransactionStatus", "vnp_OrderInfo", "vnp_PromotionCode", "vnp_PromotionAmount");

    private static final List<String> REFUND_RESPONSE = QUERY_RESPONSE.subList(0, 13); // no promotion fields

    private HttpServer server;
    private final AtomicInteger requests = new AtomicInteger();
    private final AtomicReference<Map<String, Object>> lastRequest = new AtomicReference<>();
    private volatile Map<String, String> nextResponse;
    private volatile boolean signResponse = true;
    private volatile boolean malformedResponse;
    private volatile int nextHttpStatus = 200;
    private volatile long firstResponseDelayMillis;
    private volatile boolean delayFirstBody;
    private VnpayGateway gateway;
    private final VnpaySigner signer = new VnpaySigner(SECRET);

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api", ex -> {
            int attempt = requests.incrementAndGet();
            Map<String, Object> req = MAPPER.readValue(ex.getRequestBody(), new com.fasterxml.jackson.core.type.TypeReference<>() {
            });
            lastRequest.set(req);
            if (nextHttpStatus / 100 != 2) {
                ex.sendResponseHeaders(nextHttpStatus, -1);
                ex.close();
                return;
            }
            if (malformedResponse) {
                byte[] body = "not-json".getBytes(StandardCharsets.UTF_8);
                ex.sendResponseHeaders(200, body.length);
                ex.getResponseBody().write(body);
                ex.close();
                return;
            }
            List<String> fields = "refund".equals(req.get("vnp_Command")) ? REFUND_RESPONSE : QUERY_RESPONSE;
            Map<String, String> res = new LinkedHashMap<>(nextResponse);
            res.put("vnp_SecureHash", signResponse ? signer.signPipe(res, fields) : "deadbeef");
            byte[] body = MAPPER.writeValueAsBytes(res);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            try (ex) {
                if (attempt == 1 && firstResponseDelayMillis > 0 && !delayFirstBody) {
                    Thread.sleep(firstResponseDelayMillis);
                }
                ex.sendResponseHeaders(200, body.length);
                if (attempt == 1 && firstResponseDelayMillis > 0 && delayFirstBody) {
                    ex.getResponseBody().write(body[0]);
                    ex.getResponseBody().flush();
                    Thread.sleep(firstResponseDelayMillis);
                    ex.getResponseBody().write(body, 1, body.length - 1);
                } else {
                    ex.getResponseBody().write(body);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        server.start();
        gateway = new VnpayGateway(MAPPER, "TMN", SECRET, "https://pay.example/vpcpay.html",
                "http://127.0.0.1:" + server.getAddress().getPort() + "/api", "http://localhost/return", "other", "10.0.0.1", false);
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private PaymentRequest payment() {
        return PaymentRequest.builder().reservationId(java.util.UUID.randomUUID()).amountCents(5_000_000L).status(PaymentStatus.PENDING)
                .refundRequestId(java.util.UUID.randomUUID())
                .txnRef("ref1").providerTxnNo("777").providerCreatedAt("20260101100000")
                .payExpiresAt(Instant.parse("2026-01-01T03:15:00Z")).build();
    }

    private static Map<String, String> queryParams(String url) {
        Map<String, String> m = new LinkedHashMap<>();
        for (String kv : URI.create(url).getRawQuery().split("&")) {
            String[] p = kv.split("=", 2);
            m.put(URLDecoder.decode(p[0], StandardCharsets.UTF_8), URLDecoder.decode(p[1], StandardCharsets.UTF_8));
        }
        return m;
    }

    @Test
    void paymentUrlCarriesSignedParamsAndIsDeterministic() {
        String url = gateway.buildPaymentUrl(payment(), "1.2.3.4");
        assertThat(url).startsWith("https://pay.example/vpcpay.html?");
        Map<String, String> q = queryParams(url);
        assertThat(q).containsEntry("vnp_Amount", "5000000").containsEntry("vnp_TxnRef", "ref1")
                .containsEntry("vnp_TmnCode", "TMN").containsEntry("vnp_CreateDate", "20260101100000")
                .containsEntry("vnp_ExpireDate", "20260101101500") // 03:15Z == 10:15 in GMT+7
                .containsEntry("vnp_IpAddr", "1.2.3.4").containsEntry("vnp_ReturnUrl", "http://localhost/return");
        assertThat(signer.verifyQuery(q, q.get("vnp_SecureHash"))).isTrue();
        assertThat(gateway.buildPaymentUrl(payment(), "1.2.3.4")).isEqualTo(url);
    }

    @Test
    void verifyCallbackRequiresValidSignatureAndBothCodesZeroForSuccess() {
        Map<String, String> cb = new LinkedHashMap<>(Map.of("vnp_TxnRef", "ref1", "vnp_Amount", "5000000", "vnp_TmnCode", "TMN",
                "vnp_ResponseCode", "00", "vnp_TransactionStatus", "00", "vnp_TransactionNo", "999", "vnp_PayDate", "20260101101010"));
        cb.put("vnp_SecureHash", signer.signQuery(cb));
        var ok = gateway.verifyCallback(cb).orElseThrow();
        assertThat(ok.success()).isTrue();
        assertThat(ok.amountCents()).isEqualTo(5_000_000L);

        Map<String, String> declined = new LinkedHashMap<>(cb);
        declined.put("vnp_ResponseCode", "24");
        declined.put("vnp_SecureHash", signer.signQuery(declined));
        assertThat(gateway.verifyCallback(declined).orElseThrow().success()).isFalse();

        Map<String, String> halfDone = new LinkedHashMap<>(cb);
        halfDone.put("vnp_TransactionStatus", "02");
        halfDone.put("vnp_SecureHash", signer.signQuery(halfDone));
        assertThat(gateway.verifyCallback(halfDone).orElseThrow().success()).isFalse();

        Map<String, String> forged = new LinkedHashMap<>(cb);
        forged.put("vnp_Amount", "1"); // hash no longer matches
        assertThat(gateway.verifyCallback(forged)).isEmpty();
        // F-07: a correctly signed callback for another merchant is rejected, as is one with no merchant at all
        Map<String, String> otherMerchant = new LinkedHashMap<>(cb);
        otherMerchant.put("vnp_TmnCode", "OTHER");
        otherMerchant.put("vnp_SecureHash", signer.signQuery(otherMerchant));
        assertThat(gateway.verifyCallback(otherMerchant)).isEmpty();
        Map<String, String> noMerchant = new LinkedHashMap<>(cb);
        noMerchant.remove("vnp_TmnCode");
        noMerchant.remove("vnp_SecureHash");
        noMerchant.put("vnp_SecureHash", signer.signQuery(noMerchant));
        assertThat(gateway.verifyCallback(noMerchant)).isEmpty();
        Map<String, String> unsigned = new LinkedHashMap<>(cb);
        unsigned.remove("vnp_SecureHash");
        assertThat(gateway.verifyCallback(unsigned)).isEmpty();
    }

    @Test
    void queryReportsSuccessAndSendsASignedRequestWithTheOriginalDate() {
        nextResponse = paymentResponse("00");
        var tx = gateway.query(payment());
        assertThat(tx.state()).isEqualTo(TransactionState.SUCCESS);
        assertThat(tx.amountCents()).isEqualTo(5_000_000L);
        assertThat(tx.providerTxnNo()).isEqualTo("999");
        Map<String, Object> sent = lastRequest.get();
        assertThat(sent).containsEntry("vnp_Command", "querydr").containsEntry("vnp_TxnRef", "ref1")
                .containsEntry("vnp_TransactionDate", "20260101100000");
        assertThat(sent.get("vnp_SecureHash")).isNotNull();
    }

    @Test
    void queryMapsNotFoundPendingAndFailed() {
        nextResponse = Map.of("vnp_ResponseCode", "91", "vnp_Message", "not found");
        assertThat(gateway.query(payment()).state()).isEqualTo(TransactionState.NOT_FOUND);
        nextResponse = paymentResponse("01");
        assertThat(gateway.query(payment()).state()).isEqualTo(TransactionState.PENDING);
        // OI-01/OI-05: status 02 is not a proven no-capture signal until the Sandbox contract is verified
        nextResponse = paymentResponse("02");
        assertThat(gateway.query(payment()).state()).isEqualTo(TransactionState.AMBIGUOUS);
        // 04 (debited at the bank) and 07 (suspected fraud) are possible captures, never failures (F-05)
        nextResponse = paymentResponse("04");
        assertThat(gateway.query(payment()).state()).isEqualTo(TransactionState.POSSIBLE_CAPTURE);
        nextResponse = paymentResponse("07");
        assertThat(gateway.query(payment()).state()).isEqualTo(TransactionState.POSSIBLE_CAPTURE);
    }

    @Test
    void queryStatus02IsDefinitiveOnlyWhenTheContractIsVerifiedAndEnabled() {
        var enabled = new VnpayGateway(MAPPER, "TMN", SECRET, "https://pay.example/vpcpay.html",
                "http://127.0.0.1:" + server.getAddress().getPort() + "/api", "http://localhost/return", "other", "10.0.0.1", true);
        nextResponse = paymentResponse("02");
        assertThat(enabled.query(payment()).state()).isEqualTo(TransactionState.FAILED);
    }

    @Test
    void anUnsignedOrForgedApiResponseIsNeverTrusted() {
        signResponse = false;
        nextResponse = Map.of("vnp_ResponseCode", "00", "vnp_Message", "ok", "vnp_TransactionStatus", "00", "vnp_Amount", "5000000");
        assertThatThrownBy(() -> gateway.query(payment())).isInstanceOf(ProviderQueryException.class).hasMessageContaining("signature");
        assertThat(requests).hasValue(1);
    }

    @Test
    void queryDoesNotRetryHttpClientErrorsOrProviderBusinessErrors() {
        nextHttpStatus = 429;
        assertThatThrownBy(() -> gateway.query(payment())).isInstanceOf(ProviderQueryException.class);
        assertThat(requests).hasValue(1);

        requests.set(0);
        nextHttpStatus = 200;
        nextResponse = Map.of("vnp_ResponseCode", "99", "vnp_Message", "business error");
        assertThatThrownBy(() -> gateway.query(payment())).isInstanceOf(ProviderQueryException.class);
        assertThat(requests).hasValue(1);
    }

    @Test
    void queryDoesNotRetryMalformedResponses() {
        malformedResponse = true;

        assertThatThrownBy(() -> gateway.query(payment())).isInstanceOf(ProviderQueryException.class);
        assertThat(requests).hasValue(1);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void queryRetriesRequestTimeoutWithinTheRetryBudget(boolean delayBody) {
        firstResponseDelayMillis = 600;
        delayFirstBody = delayBody;
        nextResponse = paymentResponse("00");

        assertThat(gateway.query(payment()).state()).isEqualTo(TransactionState.SUCCESS);
        // A timed-out response may still occupy the local fake server while the retry arrives.
        // Depending on scheduling, that retry can also time out; the contract is eventual success
        // within the configured three-attempt cap, not an exact attempt count.
        assertThat(requests.get()).isBetween(2, 3);
    }

    private Map<String, String> paymentResponse(String status) {
        return Map.of("vnp_Command", "querydr", "vnp_ResponseCode", "00", "vnp_Message", "OK",
                "vnp_TmnCode", "TMN", "vnp_TxnRef", "ref1", "vnp_Amount", "5000000", "vnp_PayDate", "20260101101010",
                "vnp_TransactionNo", "999", "vnp_TransactionStatus", status, "vnp_TransactionType", "01");
    }

    @Test
    void approvedLocalReturnUrlIsPercentEncodedInTheUrlAndCoveredByTheSignature() {
        // OI-06: the approved local Return URL travels per transaction as vnp_ReturnUrl (no portal field exists for it)
        var local = new VnpayGateway(MAPPER, "TMN", SECRET, "https://pay.example/vpcpay.html", "http://127.0.0.1:1/api",
                "http://localhost:5173/payment/result", "other", "10.0.0.1", false);
        String url = local.buildPaymentUrl(payment(), "1.2.3.4");
        assertThat(url).contains("vnp_ReturnUrl=http%3A%2F%2Flocalhost%3A5173%2Fpayment%2Fresult");
        Map<String, String> q = queryParams(url);
        assertThat(q).containsEntry("vnp_ReturnUrl", "http://localhost:5173/payment/result");
        assertThat(signer.verifyQuery(q, q.get("vnp_SecureHash"))).isTrue();
        // tampering with the return URL breaks the signature
        Map<String, String> tampered = new LinkedHashMap<>(q);
        tampered.put("vnp_ReturnUrl", "https://evil.example/");
        assertThat(signer.verifyQuery(tampered, q.get("vnp_SecureHash"))).isFalse();
    }

    @Test
    void refundLookupNotFoundNeverConfirmsOrRejectsTheAttempt() {
        // F-09: querydr identifies the payment, not a refund attempt, so "91 not found" must stay unresolved
        // (neither confirmed nor rejected) and can never allow a second refund submission.
        nextResponse = Map.of("vnp_ResponseCode", "91", "vnp_Message", "not found");
        var result = gateway.lookupRefund(payment());
        assertThat(result.accepted()).isFalse();
        assertThat(result.rejected()).isFalse();
    }

    @Test
    void refundDoesNotRetryHttpServerErrors() {
        nextHttpStatus = 503;
        assertThatThrownBy(() -> gateway.refund(payment(), "admin@x.com")).isInstanceOf(IllegalStateException.class);
        assertThat(requests).hasValue(1);
    }

    @Test
    void refundRequiresAConfirmedFullRefundForTheSamePayment() {
        nextResponse = Map.of("vnp_Command", "refund", "vnp_ResponseCode", "00", "vnp_Message", "Refund OK", "vnp_TransactionStatus", "00",
                "vnp_TransactionType", "02", "vnp_TmnCode", "TMN", "vnp_TxnRef", "ref1", "vnp_Amount", "5000000");
        assertThat(gateway.refund(payment(), "admin@x.com").accepted()).isTrue();
        assertThat(lastRequest.get()).containsEntry("vnp_Command", "refund").containsEntry("vnp_TransactionType", "02")
                .containsEntry("vnp_Amount", "5000000").containsEntry("vnp_TransactionNo", "777").containsEntry("vnp_CreateBy", "admin@x.com");
        nextResponse = Map.of("vnp_ResponseCode", "94", "vnp_Message", "dup");
        assertThat(gateway.refund(payment(), "a").accepted()).isFalse();
        nextResponse = Map.of("vnp_ResponseCode", "00", "vnp_TransactionStatus", "05",
                "vnp_TransactionType", "02", "vnp_TmnCode", "TMN", "vnp_TxnRef", "ref1", "vnp_Amount", "5000000");
        assertThat(gateway.refund(payment(), "a").accepted()).isFalse();
        nextResponse = Map.of("vnp_ResponseCode", "02", "vnp_Message", "bad");
        assertThat(gateway.refund(payment(), "a").accepted()).isFalse();
    }

    @Test
    void startupFailsFastWhenCredentialsAreMissing() {
        assertThatThrownBy(() -> new VnpayGateway(MAPPER, "", "", "p", "a", "", "other", "ip", false))
                .isInstanceOf(IllegalStateException.class);
    }
}
