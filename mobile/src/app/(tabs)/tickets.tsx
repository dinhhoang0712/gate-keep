import { useCallback, useState } from "react";
import { router, useFocusEffect } from "expo-router";
import { View } from "react-native";
import { FilterOptions } from "@/components/filter-options";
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
  StubCard,
  Title,
  styles,
} from "@/components/ui-kit";
import { ConfirmButton } from "@/components/confirm-button";
import { useAuth } from "@/contexts/auth";
import { useResource } from "@/hooks/use-resource";
import { identity, request } from "@/lib/api";
import {
  dateTime,
  isEmailVerification403,
  listOf,
  messageOf,
  money,
  type Page,
  type Ticket,
  type WaitlistEntry,
} from "@/lib/types";
function TicketsContent() {
  const { user, reload: reloadProfile } = useAuth();
  const [tab, setTab] = useState<"tickets" | "waitlist">("tickets");
  const [error, setError] = useState("");
  const [verifyNotice, setVerifyNotice] = useState("");
  const [resendingVerify, setResendingVerify] = useState(false);
  const [page, setPage] = useState(0);
  const [totalPages, setTotalPages] = useState(1);
  const load = useCallback(
    async (signal: AbortSignal): Promise<(Ticket | WaitlistEntry)[]> => {
      if (tab === "waitlist") {
        setTotalPages(1);
        return request<WaitlistEntry[] | Page<WaitlistEntry>>(
          "/api/my/waitlist",
          { signal },
        ).then(listOf);
      }
      const data = await request<Ticket[] | Page<Ticket>>(
        `/api/my/tickets?page=${page}&size=20`,
        { signal },
      );
      if (!signal.aborted)
        setTotalPages(
          Array.isArray(data) ? Math.ceil(data.length / 20) : data.totalPages,
        );
      return Array.isArray(data)
        ? data.slice(page * 20, (page + 1) * 20)
        : data.content;
    },
    [tab, page],
  );
  const resource = useResource<(Ticket | WaitlistEntry)[]>(load);
  const { reload } = resource;
  useFocusEffect(
    useCallback(() => {
      reload();
    }, [reload]),
  );
  const needsEmailVerification =
    tab === "tickets" &&
    isEmailVerification403(
      resource.errorStatus,
      resource.error,
      resource.errorCode,
      user,
    );
  return (
    <Screen>
      <Title>Vé của tôi & Hàng đợi</Title>
      <Body muted>Quản lý vé đã đặt và theo dõi danh sách chờ.</Body>
      <FilterOptions
        label="Quản lý vé"
        value={tab}
        options={[
          ["tickets", "Vé của tôi"],
          ["waitlist", "Danh sách chờ"],
        ]}
        onChange={(value) => {
          setTab(value as "tickets" | "waitlist");
          setPage(0);
        }}
      />
      {!needsEmailVerification && (
        <Feedback message={resource.error || error} retry={resource.reload} />
      )}
      {needsEmailVerification ? (
        <Card>
          <Heading>Cần xác minh email</Heading>
          <Body muted>
            Bạn cần xác minh email của tài khoản trước khi xem danh sách vé và
            mã QR.
          </Body>
          {!!verifyNotice && <Body>{verifyNotice}</Body>}
          {!!error && <Feedback message={error} />}
          <Button
            title="Gửi lại email xác minh"
            busy={resendingVerify}
            onPress={async () => {
              setResendingVerify(true);
              setError("");
              setVerifyNotice("");
              try {
                await identity("/email/verify/resend", { method: "POST" });
                setVerifyNotice(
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
                // ignore profile reload failure; still recheck tickets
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
        !resource.error && (
          <>
            {!resource.data?.length && (
              <Card>
                <Body muted>
                  {tab === "tickets"
                    ? "Bạn chưa có vé nào. Khám phá sự kiện để bắt đầu!"
                    : "Bạn chưa tham gia danh sách chờ nào."}
                </Body>
                <Button
                  secondary
                  title="Khám phá sự kiện"
                  onPress={() => router.push("/(tabs)")}
                />
              </Card>
            )}
            {resource.data?.map((item) =>
              tab === "tickets" ? (
                <TicketCard
                  key={(item as Ticket).ticketId}
                  ticket={item as Ticket}
                />
              ) : (
                <Card key={(item as WaitlistEntry).entryId}>
                  <Badge>{item.status}</Badge>
                  <Heading>Danh sách chờ</Heading>
                  <Body>Mã: {(item as WaitlistEntry).entryId}</Body>
                  <Body>Số lượng: {(item as WaitlistEntry).quantity}</Body>
                  <Body muted>
                    Được mời lúc: {dateTime((item as WaitlistEntry).offeredAt)}
                  </Body>
                  {!!(item as WaitlistEntry).reservationId && (
                    <>
                      <Body>
                        Mã đặt vé: {(item as WaitlistEntry).reservationId}
                      </Body>
                      {!!(item as WaitlistEntry).offerExpiresAt && (
                        <Body muted>
                          Hạn nhận vé:{" "}
                          {dateTime((item as WaitlistEntry).offerExpiresAt)}
                        </Body>
                      )}
                      {item.status === "OFFERED" && (
                        <Button
                          title="Thanh toán vé được mời"
                          onPress={() =>
                            router.push({
                              pathname: "/checkout/[id]",
                              params: {
                                id: (item as WaitlistEntry).reservationId!,
                              },
                            })
                          }
                        />
                      )}
                    </>
                  )}
                  {["WAITING", "OFFERED"].includes(item.status) && (
                    <ConfirmButton
                      title="Rời danh sách chờ"
                      description="Bạn sẽ nhường vị trí cho người tiếp theo. Tiếp tục?"
                      onConfirm={async () => {
                        setError("");
                        try {
                          await request(
                            `/api/waitlist/${(item as WaitlistEntry).entryId}`,
                            { method: "DELETE" },
                          );
                          resource.reload();
                        } catch (error) {
                          setError(messageOf(error));
                        }
                      }}
                    />
                  )}
                </Card>
              ),
            )}
          </>
        )
      )}
      {tab === "tickets" && (
        <View style={styles.row}>
          <Button
            secondary
            title="← Trước"
            disabled={page === 0 || resource.loading}
            onPress={() => setPage(page - 1)}
          />
          <Body>
            Trang {page + 1} / {Math.max(1, totalPages)}
          </Body>
          <Button
            secondary
            title="Sau →"
            disabled={resource.loading || page + 1 >= totalPages}
            onPress={() => setPage(page + 1)}
          />
        </View>
      )}
      <Button secondary title="Tải lại" onPress={resource.reload} />
    </Screen>
  );
}
function TicketCard({ ticket }: { ticket: Ticket }) {
  const inactive = ["CANCELLED", "VOID", "VOIDED", "REFUNDED", "TRANSFERRED"].includes(
    ticket.status,
  );
  return (
    <StubCard
      muted={inactive}
      stub={
        <>
          {ticket.status === "RESERVED" && (
            <>
              <Body muted>
                Giữ đến: {dateTime(ticket.reservationExpiresAt)}
              </Body>
              <Button
                title="Thanh toán / Kiểm tra giao dịch"
                onPress={() =>
                  router.push({
                    pathname: "/checkout/[id]",
                    params: { id: ticket.reservationId },
                  })
                }
              />
            </>
          )}
          <Button
            secondary
            icon="ticket"
            title="Xem vé & mã QR"
            onPress={() =>
              router.push({
                pathname: "/tickets/[id]",
                params: { id: ticket.ticketId },
              })
            }
          />
          <Button
            secondary
            title="Xem sự kiện"
            onPress={() =>
              router.push({
                pathname: "/events/[id]",
                params: { id: ticket.eventId },
              })
            }
          />
        </>
      }
    >
      <Badge>{ticket.status}</Badge>
      <Heading>{ticket.holderName}</Heading>
      <Body muted>{ticket.holderEmail}</Body>
      <Body style={styles.mono}>Mã vé: {ticket.ticketId}</Body>
      <Heading>{money(ticket.priceCents)}</Heading>
    </StubCard>
  );
}
export default function Tickets() {
  return (
    <Gate>
      <TicketsContent />
    </Gate>
  );
}
