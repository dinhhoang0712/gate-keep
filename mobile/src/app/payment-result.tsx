import { useCallback } from "react";
import { router, useLocalSearchParams } from "expo-router";
import {
  Badge,
  Body,
  Button,
  Card,
  Feedback,
  Gate,
  Loading,
  Screen,
  Title,
  InfoRow,
  Notice,
} from "@/components/ui-kit";
import { useResource } from "@/hooks/use-resource";
import {
  buyerDetail,
  buyerDetailKey,
  findPayment,
  methodLabel,
  MOCK_NOTICE,
  reservationTickets,
  syncPayment,
} from "@/lib/payment";
import { AuthArtwork } from "@/components/auth-artwork";
import { money, type Payment } from "@/lib/types";
function ResultContent() {
  const { vnp_TxnRef, txnRef, reservationId } = useLocalSearchParams<{
    vnp_TxnRef?: string;
    txnRef?: string;
    reservationId?: string;
  }>();
  const reference = vnp_TxnRef || txnRef;
  const load = useCallback(
    async (signal: AbortSignal): Promise<{ payment: Payment | null; issued?: boolean }> => {
      if (reference) {
        return { payment: await syncPayment(reference) };
      }
      if (reservationId) {
        const payment = await findPayment(reservationId, signal);
        if (payment) return { payment };
        const tickets = await reservationTickets(reservationId, signal);
        if (tickets.length > 0 && tickets.every((t) => t.status === "ISSUED")) {
          return { payment: null, issued: true };
        }
      }
      throw new Error(
        "Thiếu mã giao dịch. Mở thanh toán từ Vé của tôi để kiểm tra.",
      );
    },
    [reference, reservationId],
  );
  const resource = useResource(load);
  const payment = resource.data?.payment || null;
  const detail = payment ? buyerDetail(payment) : null;
  const detailKey = payment ? buyerDetailKey(payment) : null;
  const heading =
    detailKey === "AWAITING_PAYMENT"
      ? "Đang chờ xác nhận"
      : detail?.title || "Kết quả thanh toán";
  return (
    <Screen>
      <Title>Kết quả thanh toán</Title>
      {resource.loading && <Loading />}
      <Feedback message={resource.error} retry={resource.reload} />
      {payment && detail && (
        <>
          <AuthArtwork
            kind={
              detailKey === "PAID"
                ? "success"
                : detailKey === "FAILED"
                  ? "failure"
                  : "pending"
            }
          />
          <Card>
            <Badge>{payment.status}</Badge>
            <Title>{heading}</Title>
            {detailKey !== "PAID" && <Body>{detail.message}</Body>}
            {(payment.provider === "MOCK" ||
              payment.providerEnvironment === "MOCK") &&
              payment.amountCents > 0 && <Notice warning>{MOCK_NOTICE}</Notice>}
            <Body>{money(payment.amountCents)}</Body>
            <InfoRow
              label="Mã giao dịch"
              value={payment.paymentRequestId}
              mono
            />
            <InfoRow
              label="Phương thức thanh toán"
              value={methodLabel(payment.provider)}
            />
            {detailKey === "PAID" && (
              <Notice success>
                Vé của bạn đã được xác nhận. Mở Vé của tôi để xem vé đã phát
                hành.
              </Notice>
            )}
            <Button
              title="Xem chi tiết giao dịch"
              onPress={() =>
                router.replace({
                  pathname: "/checkout/[id]",
                  params: { id: payment.reservationId },
                })
              }
            />
          </Card>
        </>
      )}
      {!payment && resource.data?.issued && (
        <>
          <AuthArtwork kind="success" />
          <Card>
            <Title>Thanh toán thành công</Title>
            <Notice success>
              Vé của bạn đã được phát hành. Mở Vé của tôi để xem vé.
            </Notice>
          </Card>
        </>
      )}
      <Button
        secondary
        title="Xem vé của tôi"
        onPress={() => router.replace("/(tabs)/tickets")}
      />
    </Screen>
  );
}
export default function PaymentResult() {
  return (
    <Gate>
      <ResultContent />
    </Gate>
  );
}
