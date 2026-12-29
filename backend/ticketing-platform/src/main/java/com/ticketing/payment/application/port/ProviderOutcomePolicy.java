package com.ticketing.payment.application.port;

import java.util.Set;

/**
 * Conservative authoritative settlement (D-01 / OI-01). Only verified, internally consistent success evidence settles a captured
 * payment. Anything that could mean money moved (04, 07), anything conflicting, unknown, absent, late or unverifiable is
 * AMBIGUOUS/POSSIBLE_CAPTURE and keeps the payment protected. IPN response codes, IPN TransactionStatus, querydr API codes and
 * refund API codes are separate code spaces and are never merged.
 */
public final class ProviderOutcomePolicy {

    public enum Verdict {
        /** ResponseCode 00 and TransactionStatus 00. */
        SUCCESS,
        /** TransactionStatus 02 with a response code the contract lists as a no-capture decline/cancel; test-vector list below. */
        DEFINITIVE_FAILURE,
        /** TransactionStatus 04/07 or ResponseCode 07: money may have been debited. */
        POSSIBLE_CAPTURE,
        /** Conflicting, incomplete or unknown evidence. */
        AMBIGUOUS
    }

    /** Documented IPN response codes (error table) accepted as no-capture only together with TransactionStatus 02. */
    static final Set<String> IPN_NO_CAPTURE_CODES = Set.of("09", "10", "11", "12", "13", "24", "51", "65", "75", "79");

    private ProviderOutcomePolicy() {
    }

    public static Verdict classifyIpn(String responseCode, String transactionStatus) {
        if ("00".equals(responseCode) && "00".equals(transactionStatus)) {
            return Verdict.SUCCESS;
        }
        if ("04".equals(transactionStatus) || "07".equals(transactionStatus) || "07".equals(responseCode)) {
            return Verdict.POSSIBLE_CAPTURE;
        }
        if ("00".equals(responseCode) || "00".equals(transactionStatus)) {
            return Verdict.POSSIBLE_CAPTURE; // exactly one of the two says success: conflicting evidence, money may have moved
        }
        if ("02".equals(transactionStatus) && responseCode != null && IPN_NO_CAPTURE_CODES.contains(responseCode)) {
            return Verdict.DEFINITIVE_FAILURE;
        }
        return Verdict.AMBIGUOUS;
    }

    /** Refund API (code, TransactionStatus): only 00+09 and 95 are definitive rejections; 91, 94, 02, 98, 99 and timeouts are not. */
    public static boolean isDefinitiveRefundRejection(String code, String transactionStatus) {
        return ("00".equals(code) && "09".equals(transactionStatus)) || "95".equals(code);
    }
}
