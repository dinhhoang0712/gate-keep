import { useCallback, useState } from "react";
import { router, useLocalSearchParams } from "expo-router";
import { View } from "react-native";
import QRCode from "react-native-qrcode-svg";
import {
  Badge,
  Body,
  Button,
  Card,
  Feedback,
  Field,
  Gate,
  Heading,
  Loading,
  Screen,
  StubCard,
  Title,
  Banner,
  Notice,
  InfoRow,
  colors,
} from "@/components/ui-kit";
import { ConfirmButton } from "@/components/confirm-button";
import { useAuth } from "@/contexts/auth";
import { useResource } from "@/hooks/use-resource";
import { ApiError, identity, post, request } from "@/lib/api";
import {
  dateTime,
  isEmail,
  isEmailVerification403,
  messageOf,
  type Ticket,
  type Event,
} from "@/lib/types";

const UNAVAILABLE_REASONS: Record<string, string> = {
  NOT_ISSUED: "Vé chưa được phát hành nên chưa thể dùng mã QR hoặc chuyển nhượng.",
  TRANSFERRED: "Vé đã được chuyển nhượng cho người khác và không còn hiệu lực.",
  CANCELLED: "Vé đã bị hủy.",
  VOIDED: "Vé đã bị thu hồi bởi ban tổ chức.",
  REFUNDED: "Vé đã được hoàn tiền và không còn hiệu lực sử dụng.",
  EVENT_CANCELLED: "Sự kiện đã bị hủy nên vé không còn hiệu lực.",
  REFUND_IN_PROGRESS: "Đơn hàng đang trong quá trình xử lý hoàn tiền.",
  ALREADY_USED: "Vé đã được sử dụng để check-in nên không thể chuyển nhượng.",
  USAGE_UNCERTAIN: "Vé đang chờ đồng bộ trạng thái soát vé ngoại tuyến.",
  TRANSFER_CLOSED: "Đã quá thời hạn cho phép chuyển nhượng vé.",
  TRANSFER_LIMIT: "Vé đã đạt giới hạn số lần chuyển nhượng.",
  TRANSFERS_DISABLED: "Sự kiện không cho phép chuyển nhượng vé.",
  SELF_TRANSFER: "Không thể chuyển nhượng vé cho chính email hiện tại của bạn.",
};

function reasonMessage(code?: string, fallback?: string) {
  return (code && UNAVAILABLE_REASONS[code]) || fallback || "";
}

function TicketContent() {
  const { id } = useLocalSearchParams<{ id: string }>();
  const { user, reload: reloadProfile } = useAuth();
  const load = useCallback(
    (signal: AbortSignal) =>
      request<Ticket>(`/api/ticket/${encodeURIComponent(id)}`, { signal }),
    [id],
  );
  const resource = useResource(load);
  const [name, setName] = useState("");
  const [email, setEmail] = useState("");
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [busy, setBusy] = useState(false);
  const [resendingVerify, setResendingVerify] = useState(false);
  const ticket = resource.data;
  const embeddedEvent = ticket?.event || null;
  const eventId = embeddedEvent ? undefined : ticket?.eventId;
  const eventInfo = useResource(
    useCallback(
      (signal: AbortSignal) =>
        eventId
          ? request<Event>(`/api/event/${encodeURIComponent(eventId)}`, {
              signal,
              public: true,
            }).catch(() => null)
          : Promise.resolve(null),
      [eventId],
    ),
  );
  const displayEvent = embeddedEvent || eventInfo.data;
  const needsEmailVerification = isEmailVerification403(
    resource.errorStatus,
    resource.error,
    resource.errorCode,
    user,
  );
  const canDisplayQr = ticket
    ? typeof ticket.canDisplayQr === "boolean"
      ? ticket.canDisplayQr
      : ticket.status === "ISSUED"
    : false;
  const canResend = ticket
    ? typeof ticket.canResend === "boolean"
      ? ticket.canResend
      : ticket.status === "ISSUED"
    : false;
  const canTransfer = ticket
    ? typeof ticket.canTransfer === "boolean"
      ? ticket.canTransfer
      : ticket.status === "ISSUED"
    : false;
  async function transfer() {
    setError("");
    setNotice("");
    if (!canTransfer) {
      setError(
        reasonMessage(
          ticket?.unavailableReasonCode,
          "Vé hiện không thể chuyển nhượng.",
        ),
      );
      return;
    }
    if (!name.trim() || !isEmail(email)) {
      setError("Nhập họ tên và email người nhận hợp lệ.");
      return;
    }
    try {
      await post(`/api/ticket/${id}/transfer`, {
        toEmail: email.trim(),
        holderName: name.trim(),
      });
      setNotice("Đã chuyển nhượng vé. Mã QR cũ không còn hiệu lực.");
      resource.reload();
    } catch (error) {
      if (
        error instanceof ApiError &&
        isEmailVerification403(error.status, error.message, error.code, user)
      ) {
        setError(
          "Cần xác minh email của tài khoản trước. Vào Hồ sơ để gửi lại email xác minh.",
        );
        return;
      }
      const code = error instanceof ApiError ? error.code : undefined;
      setError(reasonMessage(code, messageOf(error)));
    }
  }
  return (
    <Screen>
      <Title>Chi tiết vé</Title>
      {!needsEmailVerification && (
        <Feedback
          message={resource.error || error}
          retry={resource.error ? resource.reload : undefined}
        />
      )}
      {!!notice && <Body>{notice}</Body>}
      {needsEmailVerification ? (
        <Card>
          <Heading>Cần xác minh email</Heading>
          <Body muted>
            Bạn cần xác minh email của tài khoản trước khi xem vé và mã QR.
          </Body>
          {!!error && <Feedback message={error} />}
          <Button
            title="Gửi lại email xác minh"
            busy={resendingVerify}
            onPress={async () => {
              setResendingVerify(true);
              setError("");
              setNotice("");
              try {
                await identity("/email/verify/resend", { method: "POST" });
                setNotice(
                  "Đã gửi lại email xác minh. Hãy kiểm tra hộp thư (kể cả thư rác).",
                );
              } catch (err) {
                setError(messageOf(err));
              } finally {
                setResendingVerify(false);
              }
            }}
          />
          <Button
            secondary
            title="Tôi đã xác minh"
            onPress={async () => {
              setError("");
              try {
                await reloadProfile();
              } catch {
                // ignore
              }
              resource.reload();
            }}
          />
          <Button
            secondary
            title="Mở hồ sơ tài khoản"
            onPress={() => router.push("/(tabs)/profile")}
          />
        </Card>
      ) : resource.loading ? (
        <Loading />
      ) : (
        ticket &&
        !resource.error && (
          <>
            {displayEvent && (
              <>
                <Banner uri={displayEvent.bannerUrl} compact />
                <Heading>{displayEvent.name}</Heading>
                {!!displayEvent.venue && <Body muted>{displayEvent.venue}</Body>}
                {!!displayEvent.startsAt && (
                  <Body muted>{dateTime(displayEvent.startsAt)}</Body>
                )}
              </>
            )}
            <StubCard
              muted={!canDisplayQr}
              stub={
                <View style={{ alignItems: "center", gap: 10 }}>
                  {canDisplayQr && ticket.qrPayload ? (
                    <>
                      <View
                        accessibilityLabel="Mã QR vé"
                        accessibilityRole="image"
                        style={{
                          alignItems: "center",
                          padding: 14,
                          borderRadius: 14,
                          backgroundColor: colors.surface,
                          borderWidth: 1,
                          borderColor: colors.line,
                        }}
                      >
                        <QRCode value={ticket.qrPayload} size={220} />
                      </View>
                      <Body muted>Tăng độ sáng màn hình khi quét tại cổng</Body>
                      <Notice>
                        Không chia sẻ mã QR này cho người khác để tránh rủi ro bị
                        từ chối check-in.
                      </Notice>
                    </>
                  ) : (
                    <Body muted style={{ textAlign: "center" }}>
                      {reasonMessage(
                        ticket.unavailableReasonCode,
                        "Mã QR chỉ được hiển thị khi vé đã phát hành và còn hiệu lực.",
                      )}
                    </Body>
                  )}
                </View>
              }
            >
              <Badge center>{ticket.status}</Badge>
              {!!ticket.statusReason && (
                <Body muted style={{ textAlign: "center" }}>
                  Lý do: {ticket.statusReason}
                </Body>
              )}
              <Body muted style={{ textAlign: "center" }}>
                Thời gian check-in hợp lệ:
              </Body>
              <Body style={{ textAlign: "center", fontWeight: "600" }}>
                {dateTime(ticket.validFrom)} → {dateTime(ticket.validUntil)}
              </Body>
            </StubCard>
            <Card>
              <InfoRow label="Mã vé" value={ticket.ticketId} mono />
              <InfoRow label="Người nhận" value={ticket.holderName} />
              <InfoRow label="Email" value={ticket.holderEmail} />
              <Button
                secondary
                title="Gửi lại email vé"
                busy={busy}
                disabled={!canResend}
                onPress={async () => {
                  setBusy(true);
                  setError("");
                  try {
                    await post(`/api/ticket/${id}/resend`, {});
                    setNotice("Đã yêu cầu gửi lại email vé.");
                  } catch (error) {
                    if (
                      error instanceof ApiError &&
                      isEmailVerification403(
                        error.status,
                        error.message,
                        error.code,
                        user,
                      )
                    ) {
                      setError(
                        "Cần xác minh email của tài khoản trước. Vào Hồ sơ để gửi lại email xác minh.",
                      );
                      return;
                    }
                    const code =
                      error instanceof ApiError ? error.code : undefined;
                    setError(reasonMessage(code, messageOf(error)));
                  } finally {
                    setBusy(false);
                  }
                }}
              />
            </Card>
            {canTransfer ? (
              <Card>
                <Heading>Chuyển nhượng vé</Heading>
                <Body muted>
                  Người nhận sẽ được cấp vé mới. Vé hiện tại sẽ mất hiệu lực.
                </Body>
                {typeof ticket.remainingTransfers === "number" && (
                  <Body muted>
                    Số lượt chuyển nhượng còn lại: {ticket.remainingTransfers}
                  </Body>
                )}
                {!!ticket.transferDeadline && (
                  <Body muted>
                    Hạn chuyển nhượng: {dateTime(ticket.transferDeadline)}
                  </Body>
                )}
                <Field
                  label="Họ tên người nhận"
                  value={name}
                  onChangeText={setName}
                />
                <Field
                  label="Email người nhận"
                  value={email}
                  onChangeText={setEmail}
                  keyboardType="email-address"
                  autoCapitalize="none"
                />
                <ConfirmButton
                  title="Chuyển nhượng vé"
                  description={`Chuyển vé cho ${name} (${email})? Thao tác này sẽ vô hiệu hóa vé hiện tại.`}
                  onConfirm={transfer}
                />
              </Card>
            ) : (
              ticket.status === "ISSUED" && (
                <Card>
                  <Heading>Chuyển nhượng vé</Heading>
                  <Body muted>
                    {reasonMessage(
                      ticket.unavailableReasonCode,
                      "Vé hiện không đủ điều kiện chuyển nhượng.",
                    )}
                  </Body>
                </Card>
              )
            )}
          </>
        )
      )}
    </Screen>
  );
}
export default function TicketDetail() {
  return (
    <Gate>
      <TicketContent />
    </Gate>
  );
}
