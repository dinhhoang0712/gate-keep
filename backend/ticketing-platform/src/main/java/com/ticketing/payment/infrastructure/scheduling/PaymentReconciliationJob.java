package com.ticketing.payment.infrastructure.scheduling;

import com.ticketing.payment.application.port.OnlinePaymentUseCase;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** The safety net under the IPN: a lost or unreachable callback must not leave a buyer's
 * payment, or a reservation, hanging. */
@Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnExpression(com.ticketing.payment.application.service.PaymentCapabilities.VNPAY_ENABLED_EXPRESSION)
@RequiredArgsConstructor
public class PaymentReconciliationJob {

    private final OnlinePaymentUseCase onlinePayment;
    private final com.ticketing.payment.application.service.PaymentCapabilities capabilities;

    @Scheduled(fixedDelayString = "${ticketing.payment.reconcile.interval-ms:60000}", scheduler = "vnpayReconciliationScheduler")
    public void run() {
        if (capabilities.vnpayRecoveryEnabled()) { // no outbound provider traffic until recovery is explicitly enabled
            onlinePayment.reconcile();
        }
    }
}
