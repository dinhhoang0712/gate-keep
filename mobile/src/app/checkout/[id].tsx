import { useCallback, useEffect, useRef, useState } from "react";
import { router, useLocalSearchParams, useFocusEffect } from "expo-router";
import { AppState } from "react-native";
import * as WebBrowser from "expo-web-browser";
import {
  Badge,
  Body,
  Button,
  Card,
  Feedback,
  Gate,
  Heading,
  Loading,
  Screen,
  Title,
  InfoRow,
  Notice,
} from "@/components/ui-kit";
import { ConfirmButton } from "@/components/confirm-button";
import { FilterOptions } from "@/components/filter-options";
import { useResource } from "@/hooks/use-resource";
import { ApiError, post } from "@/lib/api";
import {
  buyerDetail,
  buyerDetailKey,
  cancelReservation,
  findPayment,
  getPaymentCapabilities,
  getReservationDetail,
  methodLabel,
  MOCK_NOTICE,
  reservationTickets,
  syncPayment,
  terminalPayment,
} from "@/lib/payment";
import {
  dateTime,
  messageOf,
  money,
  type Payment,
  type Ticket,
} from "@/lib/types";

function CheckoutContent() {
  const { id } = useLocalSearchParams<{ id: string }>();
  const load = useCallback(
    async (signal: AbortSignal) => {
      const started = Date.now();
      const ticketsPromise = reservationTickets(id, signal)
        .then((list) => ({ list, forbidden: false as boolean, error: null as unknown }))
        .catch((error) => {
          if (error instanceof ApiError && error.status === 403)
            return { list: [] as Ticket[], forbidden: true, error };
          throw error;
        });
      const [ticketsResult, payment, detail, methods] = await Promise.all([
        ticketsPromise,
        findPayment(id, signal),
        getReservationDetail(id, signal),
        getPaymentCapabilities(signal),
      ]);
      if (ticketsResult.forbidden && !detail) throw ticketsResult.error;
      const ended = Date.now();
      const parsedServer = detail?.serverTime
        ? Date.parse(detail.serverTime)
        : NaN;
      const clockOffsetMs = Number.isFinite(parsedServer)
        ? parsedServer - Math.round((started + ended) / 2)
        : 0;
      return {
        tickets: ticketsResult.list,
        ticketsForbidden: ticketsResult.forbidden,
        payment,
        detail,
        methods,
        clockOffsetMs,
      };
    },
    [id],
  );
  const resource = useResource(load);
  const [updated, setUpdated] = useState<Payment | null>(null);
  const [selectedMethod, setSelectedMethod] = useState("");
  const payment = updated || resource.data?.payment;
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [uncertain, setUncertain] = useState(false);
  const lock = useRef(false);
  const focused = useRef(true);
  useFocusEffect(
    useCallback(() => {
      focused.current = true;
      return () => {
        focused.current = false;
      };
    }, []),
  );
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(timer);
  }, []);
  const refresh = useCallback(async () => {
    if (lock.current) return;
    lock.current = true;
    setBusy(true);
    setError("");
    try {
      const latest =
        payment?.txnRef && !terminalPayment(payment.status)
          ? await syncPayment(payment.txnRef)
          : await findPayment(id);
      setUpdated(
        latest &&
          latest.status === "PENDING" &&
          !latest.paymentUrl &&
          payment?.paymentUrl
          ? { ...latest, paymentUrl: payment.paymentUrl }
          : latest,
      );
      setUncertain(false);
      resource.reload();
    } catch (error) {
      setError(messageOf(error));
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }, [id, payment, resource]);
  const refreshRef = useRef(refresh);
  useEffect(() => {
    refreshRef.current = refresh;
  }, [refresh]);
  useEffect(() => {
    const subscription = AppState.addEventListener("change", (state) => {
      if (state === "active" && focused.current) void refreshRef.current();
    });
    return () => subscription.remove();
  }, []);
  useEffect(() => {
    if (!payment?.txnRef || payment.status !== "PENDING") return;
    const timer = setInterval(() => {
      if (focused.current && AppState.currentState === "active")
        void refreshRef.current();
    }, 5000);
    return () => clearInterval(timer);
  }, [payment?.txnRef, payment?.status]);
  const tickets = resource.data?.tickets || [];
  const ticketsForbidden = Boolean(resource.data?.ticketsForbidden);
  const detail = resource.data?.detail || null;
  const methods = resource.data?.methods ?? null;
  const clockOffsetMs = resource.data?.clockOffsetMs ?? 0;
  const eventId = detail?.eventId || tickets[0]?.eventId;
  const totalCents =
    detail?.totalCents ??
    tickets.reduce((sum, ticket) => sum + ticket.priceCents, 0);
  const chosenMethod =
    selectedMethod && methods?.some((m) => m.code === selectedMethod)
      ? selectedMethod
      : methods?.[0]?.code || "";
  const noMethods = Array.isArray(methods) && methods.length === 0 && totalCents > 0;
  const usingMock =
    totalCents > 0 &&
    (chosenMethod === "MOCK" ||
      payment?.provider === "MOCK" ||
      payment?.providerEnvironment === "MOCK");
  const expiresAt = detail?.expiresAt || tickets[0]?.reservationExpiresAt;
  const remaining = expiresAt
    ? Math.max(
        0,
        Math.floor((Date.parse(expiresAt) - (now + clockOffsetMs)) / 1000),
      )
    : 0;
  const canPay = detail
    ? detail.canPay && remaining > 0
    : tickets.length > 0 &&
      tickets.every((ticket) => ticket.status === "RESERVED") &&
      remaining > 0;
  const canResumeVnpay =
    payment?.status === "PENDING" &&
    payment.provider === "VNPAY" &&
    (detail
      ? ["PAYMENT_PENDING", "HELD"].includes(detail.status) &&
        (!expiresAt || remaining > 0)
      : resource.loading
        ? Boolean(payment.paymentUrl)
        : tickets.length > 0 &&
          tickets.every((ticket) => ticket.status === "RESERVED") &&
          (!expiresAt || remaining > 0));
  const canCancel = Boolean(
    detail?.canCancel && payment?.status !== "PENDING" && remaining > 0,
  );
  async function create() {
    if (lock.current || noMethods) return;
    lock.current = true;
    setBusy(true);
    setError("");
    try {
      const payload: { reservationId: string; method?: string } = {
        reservationId: id,
      };
      if (chosenMethod && totalCents > 0) payload.method = chosenMethod;
      const result = await post<Payment>("/api/payment/requests", payload);
      if (!result?.paymentRequestId || !result.status)
        throw new Error(
          "Chưa xác nhận được giao dịch. Hãy kiểm tra trạng thái trước khi thử lại.",
        );
      setUpdated(result);
      resource.reload();
    } catch (error) {
      setUncertain(true);
      setError(messageOf(error));
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }
  async function cancelHold() {
    if (lock.current) return;
    lock.current = true;
    setBusy(true);
    setError("");
    try {
      await cancelReservation(id);
      setUpdated(null);
      resource.reload();
    } catch (error) {
      setError(messageOf(error));
      resource.reload();
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }
  async function openPayment() {
    if (lock.current) return;
    lock.current = true;
    setBusy(true);
    setError("");
    try {
      let targetUrl = payment?.paymentUrl || "";
      if (!targetUrl && payment?.status === "PENDING") {
        const replayed = await post<Payment>("/api/payment/requests", {
          reservationId: id,
          method: payment.provider,
        });
        if (replayed?.paymentRequestId) {
          setUpdated(replayed);
          targetUrl = replayed.paymentUrl || "";
        }
      }
      const url = new URL(targetUrl);
      if (!["https:", "http:"].includes(url.protocol))
        throw new Error("Địa chỉ thanh toán không hợp lệ.");
      await WebBrowser.openBrowserAsync(url.href);
    } catch (error) {
      setError(messageOf(error));
    } finally {
      lock.current = false;
      setBusy(false);
    }
    await refresh();
  }
  const paymentDetail = payment ? buyerDetail(payment) : null;
  const paymentDetailKey = payment ? buyerDetailKey(payment) : null;
  return (
    <Screen>
      <Title>Thanh toán</Title>
      <Body muted>Hoàn tất thanh toán để giữ chỗ sự kiện</Body>
      <Body muted>Mã đặt vé: {id}</Body>
      <Feedback message={resource.error || error} />
      {resource.loading && <Loading />}
      {ticketsForbidden && (
        <Card>
          <Heading>Cần xác minh email</Heading>
          <Body muted>
            Bạn cần xác minh email của tài khoản để xem chi tiết vé/QR hoặc tạo
            giao dịch thanh toán mới.
          </Body>
          <Button
            secondary
            title="Đi tới hồ sơ để xác minh email"
            onPress={() => router.push("/(tabs)/profile")}
          />
        </Card>
      )}
      {!tickets.length && detail && (
        <>
          {(canPay || canResumeVnpay) && remaining > 0 && (
            <Notice warning>
              Thời gian giữ chỗ:{" "}
              {String(Math.floor(remaining / 60)).padStart(2, "0")}:
              {String(remaining % 60).padStart(2, "0")} · Vui lòng thanh toán
              trước khi hết hạn.
            </Notice>
          )}
          <Card>
            <Heading>Thông tin đặt chỗ</Heading>
            <InfoRow label="Trạng thái" value={detail.status} />
            <InfoRow label="Số vé" value={detail.physicalTicketCount} />
            <InfoRow label="Tạm tính" value={money(detail.totalCents)} />
            <Body muted>Hạn giữ vé: {dateTime(expiresAt)}</Body>
          </Card>
        </>
      )}
      {!!tickets.length && (
        <>
          {(canPay || canResumeVnpay) && remaining > 0 && (
            <Notice warning>
              Thời gian giữ chỗ:{" "}
              {String(Math.floor(remaining / 60)).padStart(2, "0")}:
              {String(remaining % 60).padStart(2, "0")} · Vui lòng thanh toán
              trước khi hết hạn.
            </Notice>
          )}
          <Card>
            <Heading>Thông tin người nhận</Heading>
            <Body>
              {tickets[0].holderName} · {tickets[0].holderEmail}
            </Body>
            <Body>Số vé: {tickets.length}</Body>
            <Body>
              Giá vé:{" "}
              {money(
                tickets.reduce((sum, ticket) => sum + ticket.priceCents, 0),
              )}
            </Body>
            <Body muted>Hạn giữ vé: {dateTime(expiresAt)}</Body>
            {canPay && (
              <Body>
                Còn {Math.floor(remaining / 60)} phút {remaining % 60} giây
              </Body>
            )}
          </Card>
          <Card>
            <Heading>Thông tin vé</Heading>
            <InfoRow label="Số vé" value={tickets.length} />
            <InfoRow
              label="Tạm tính"
              value={money(
                tickets.reduce((sum, ticket) => sum + ticket.priceCents, 0),
              )}
            />
            <Body muted>
              Tổng thanh toán được xác nhận từ máy chủ khi tạo giao dịch.
            </Body>
          </Card>
        </>
      )}
      {payment && paymentDetail ? (
        <Card>
          <Badge>{payment.status}</Badge>
          <Heading>{paymentDetail.title}</Heading>
          <Body>{paymentDetail.message}</Body>
          {(payment.provider === "MOCK" ||
            payment.providerEnvironment === "MOCK") &&
            payment.amountCents > 0 && <Notice warning>{MOCK_NOTICE}</Notice>}
          <Body>Tổng thanh toán: {money(payment.amountCents)}</Body>
          <Body>Nhà cung cấp: {methodLabel(payment.provider)}</Body>
          <Body muted>
            Mã giao dịch: {payment.txnRef || payment.paymentRequestId}
          </Body>
          {!!payment.completedAt && (
            <Body>{dateTime(payment.completedAt)}</Body>
          )}
          {payment.status === "PENDING" && (
            <>
              <Body muted>
                Hoàn tất trong trình duyệt, sau đó quay lại ứng dụng để kiểm tra
                kết quả.
              </Body>
              {canResumeVnpay && (
                <Button
                  title="Mở cổng thanh toán VNPay"
                  disabled={busy}
                  onPress={openPayment}
                />
              )}
            </>
          )}
          {(paymentDetailKey === "FAILED" ||
            ["FAILED", "EXPIRED"].includes(payment.status)) &&
            eventId && (
              <Button
                secondary
                title="Quay lại sự kiện để đặt vé"
                onPress={() =>
                  router.replace({
                    pathname: "/events/[id]",
                    params: { id: eventId },
                  })
                }
              />
            )}
        </Card>
      ) : (
        !resource.loading &&
        !resource.error && (
          <Card>
            <Body>
              {canPay
                ? "Thanh toán qua nhà cung cấp được cấu hình trên hệ thống. Vé miễn phí cũng cần xác nhận."
                : "Không có vé đang giữ hoặc đã hết hạn giữ vé."}
            </Body>
            {canPay && totalCents > 0 && methods && methods.length > 1 && (
              <FilterOptions
                label="Phương thức thanh toán"
                value={chosenMethod}
                disabled={busy}
                options={methods.map((m) => [m.code, methodLabel(m.code)])}
                onChange={setSelectedMethod}
              />
            )}
            {canPay && usingMock && <Notice warning>{MOCK_NOTICE}</Notice>}
            {canPay && noMethods && (
              <Feedback message="Hiện chưa có cổng thanh toán khả dụng. Vui lòng thử lại sau." />
            )}
            {canPay && (
              <Button
                title="Xác nhận thanh toán"
                busy={busy}
                disabled={uncertain || noMethods}
                onPress={create}
              />
            )}
            {canCancel && (
              <ConfirmButton
                title="Hủy giữ chỗ"
                description="Hủy giữ chỗ hiện tại và trả lại vé vào kho?"
                disabled={busy}
                onConfirm={cancelHold}
              />
            )}
          </Card>
        )
      )}
      {uncertain && (
        <Body muted>
          Yêu cầu có thể đã được xử lý. Kiểm tra trạng thái trước khi thử tiếp.
        </Body>
      )}
      <Button
        secondary
        title="Kiểm tra trạng thái thanh toán"
        busy={busy}
        onPress={refresh}
      />
      <Button
        secondary
        title="Xem vé của tôi"
        onPress={() => router.push("/(tabs)/tickets")}
      />
    </Screen>
  );
}
export default function Checkout() {
  const { id } = useLocalSearchParams<{ id: string }>();
  return (
    <Gate>
      <CheckoutContent key={id} />
    </Gate>
  );
}
