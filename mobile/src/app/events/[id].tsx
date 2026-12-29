import { useCallback, useEffect, useRef, useState } from "react";
import { router, useLocalSearchParams } from "expo-router";
import { View, Pressable, Text } from "react-native";
import {
  Badge,
  Banner,
  Body,
  Button,
  Card,
  DateTab,
  Feedback,
  Field,
  Heading,
  Loading,
  Perforation,
  Screen,
  Title,
  styles,
  colors,
  Icon,
  InfoRow,
} from "@/components/ui-kit";
import { useAuth } from "@/contexts/auth";
import { useResource } from "@/hooks/use-resource";
import { post, request } from "@/lib/api";
import { categoryLabel, salesMessage } from "@/lib/events";
import {
  dateTime,
  isEmail,
  messageOf,
  money,
  type Event,
  type Quote,
  type Reservation,
  type TicketType,
} from "@/lib/types";

export default function EventDetail() {
  const { id } = useLocalSearchParams<{ id: string }>();
  const { user, ready } = useAuth();
  const load = useCallback(
    async (signal: AbortSignal) => {
      const [event, types] = await Promise.all([
        request<Event>(`/api/event/${encodeURIComponent(id)}`, {
          signal,
          public: true,
        }),
        request<TicketType[]>(
          `/api/event/${encodeURIComponent(id)}/ticket-types`,
          { signal, public: true },
        ),
      ]);
      return { event, types };
    },
    [id],
  );
  const resource = useResource(load);
  const viewed = useRef("");
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(timer);
  }, []);
  useEffect(() => {
    if (resource.data?.event.status !== "PUBLISHED" || viewed.current === id)
      return;
    viewed.current = id;
    void request(`/api/event/${encodeURIComponent(id)}/views`, {
      method: "POST",
      body: {},
      public: true,
    }).catch(() => {});
  }, [id, resource.data]);
  const [selectedId, setSelectedId] = useState("");
  const [quantity, setQuantity] = useState(1);
  const [coupon, setCoupon] = useState("");
  const [appliedCoupon, setAppliedCoupon] = useState("");
  const [nameInput, setName] = useState<string>();
  const [emailInput, setEmail] = useState<string>();
  const name = nameInput ?? user?.fullName ?? "";
  const email = emailInput ?? user?.email ?? "";
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const lock = useRef(false);
  const [reservation, setReservation] = useState<Reservation>();
  const [joined, setJoined] = useState(false);
  const selected =
    resource.data?.types.find((type) => type.ticketTypeId === selectedId) ||
    resource.data?.types[0];
  const MAX_HELD_TICKETS = 10;
  const ticketId = selected?.ticketTypeId;
  const physicalTickets = quantity * (selected?.bundleSize || 1);
  const overHoldCap = physicalTickets > MAX_HELD_TICKETS;
  const waiting = !!selected && selected.remaining < physicalTickets;
  const loadQuote = useCallback(
    (signal: AbortSignal) => {
      if (!ticketId || waiting) return Promise.resolve(null);
      return request<Quote>(
        `/api/ticket-types/${encodeURIComponent(ticketId)}/quote?quantity=${quantity}&coupon=${encodeURIComponent(appliedCoupon)}`,
        { signal, public: true },
      );
    },
    [ticketId, quantity, appliedCoupon, waiting],
  );
  const {
    data: quote,
    loading: quoteBusy,
    error: quoteError,
  } = useResource(loadQuote);
  async function book() {
    if (lock.current || !selected) return;
    const closed =
      resource.data && salesMessage(resource.data.event, Date.now());
    if (closed) {
      setError(closed);
      return;
    }
    if (!user) {
      router.push({ pathname: "/login", params: { eventId: id } });
      return;
    }
    if (!user.emailVerified) {
      setError(
        "Vui lòng xác minh email trong phần Tài khoản trước khi đặt vé.",
      );
      return;
    }
    if (!waiting && overHoldCap) {
      setError(
        `Mỗi tài khoản chỉ được giữ tối đa ${MAX_HELD_TICKETS} vé chưa thanh toán cùng lúc.`,
      );
      return;
    }
    if (!name.trim() || !isEmail(email)) {
      setError("Nhập họ tên và email người nhận vé hợp lệ.");
      return;
    }
    lock.current = true;
    setBusy(true);
    setError("");
    try {
      const body = {
        quantity,
        holderName: name.trim(),
        holderEmail: email.trim(),
      };
      if (waiting) {
        await post(`/api/ticket-types/${selected.ticketTypeId}/waitlist`, body);
        setJoined(true);
      } else {
        setReservation(
          await post<Reservation>(
            `/api/ticket-types/${selected.ticketTypeId}/reservations`,
            { ...body, couponCode: appliedCoupon || undefined },
          ),
        );
      }
    } catch (error) {
      setError(messageOf(error));
      resource.reload();
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }
  if (resource.loading)
    return (
      <Screen>
        <Loading />
      </Screen>
    );
  if (resource.error || !resource.data)
    return (
      <Screen>
        <Feedback
          message={resource.error || "Không tìm thấy sự kiện."}
          retry={resource.reload}
        />
      </Screen>
    );
  const { event, types } = resource.data;
  return (
    <Screen>
      <View style={{ position: "relative" }}>
        <Banner uri={event.bannerUrl} height={200} />
        <DateTab
          value={event.startsAt}
          style={{ position: "absolute", left: 12, top: 12 }}
        />
      </View>
      <View style={styles.row}>
        <Badge>{event.status}</Badge>
        <Badge tone="neutral">{categoryLabel(event.category)}</Badge>
      </View>
      <Title>{event.name}</Title>
      <View style={{ flexDirection: "row", gap: 6, alignItems: "center" }}>
        <Icon name="pin" size={16} color={colors.caption} />
        <Body muted>{event.venue}</Body>
      </View>
      <View style={{ flexDirection: "row", gap: 6, alignItems: "center" }}>
        <Icon name="calendar" size={16} color={colors.caption} />
        <Body muted>
          {dateTime(event.startsAt)} → {dateTime(event.endsAt)}
        </Body>
      </View>
      {!!event.salesStartAt && (
        <Body muted>
          Mở bán: {dateTime(event.salesStartAt)} → {dateTime(event.salesEndAt)}
        </Body>
      )}
      <Card>
        <Heading>Giới thiệu sự kiện</Heading>
        <Body>{event.description || "Ban tổ chức chưa cập nhật mô tả."}</Body>
      </Card>
      {reservation ? (
        <Card>
          <Heading>Đã giữ vé</Heading>
          <Body>Mã đặt vé: {reservation.reservationId}</Body>
          <Body>Tổng tiền: {money(reservation.totalCents)}</Body>
          <Body muted>
            Hạn giữ vé: {dateTime(reservation.tickets[0]?.reservationExpiresAt)}
          </Body>
          <Body muted>
            Hoàn tất thanh toán trước khi hết hạn giữ vé để nhận mã QR.
          </Body>
          <Button
            title="Tiếp tục thanh toán"
            onPress={() =>
              router.push({
                pathname: "/checkout/[id]",
                params: { id: reservation.reservationId },
              })
            }
          />
          <Button
            title="Xem vé của tôi"
            onPress={() => router.push("/(tabs)/tickets")}
          />
        </Card>
      ) : joined ? (
        <Card>
          <Heading>Đã tham gia danh sách chờ</Heading>
          <Body muted>Theo dõi trạng thái trong Vé của tôi.</Body>
          <Button
            title="Xem danh sách chờ"
            onPress={() => router.push("/(tabs)/tickets")}
          />
        </Card>
      ) : (
        <Card>
          <Heading>Chọn vé của bạn</Heading>
          <Feedback message={salesMessage(event, now)} />
          {types.length === 0 && <Body muted>Sự kiện chưa mở bán vé.</Body>}
          <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8 }}>
            {types.map((type) => (
              <Pressable
                key={type.ticketTypeId}
                accessibilityRole="button"
                accessibilityLabel={`${type.name} · ${money(type.priceCents)} · Còn ${type.remaining}`}
                accessibilityState={{
                  selected: selected?.ticketTypeId === type.ticketTypeId,
                  disabled: busy,
                }}
                disabled={busy}
                style={{
                  minWidth: "44%",
                  flexGrow: 1,
                  padding: 12,
                  gap: 6,
                  alignItems: "center",
                  borderWidth: 1.5,
                  borderColor:
                    selected?.ticketTypeId === type.ticketTypeId
                      ? colors.primary
                      : colors.line,
                  borderRadius: 12,
                  backgroundColor:
                    selected?.ticketTypeId === type.ticketTypeId
                      ? colors.soft
                      : "#fff",
                }}
                onPress={() => {
                  setSelectedId(type.ticketTypeId);
                  setError("");
                }}
              >
                <Icon name="ticket" />
                <Text style={{ color: colors.ink, fontWeight: "700" }}>
                  {type.name}
                </Text>
                <Text
                  style={{
                    color: colors.primary,
                    fontSize: 13,
                    fontWeight: "700",
                  }}
                >
                  {money(type.priceCents)}
                </Text>
                <Body muted>Còn {type.remaining}</Body>
              </Pressable>
            ))}
          </View>
          {selected && (
            <>
              <Body muted>
                Mỗi đơn vị gồm {selected.bundleSize} vé · Mỗi vé vào cửa tối đa{" "}
                {selected.maxEntries} lượt
              </Body>
              <View style={styles.row}>
                <Button
                  secondary
                  title="−"
                  disabled={quantity <= 1 || busy}
                  onPress={() => setQuantity(quantity - 1)}
                />
                <Body>Số lượng: {quantity}</Body>
                <Button
                  secondary
                  title="+"
                  disabled={quantity >= 10 || busy}
                  onPress={() => setQuantity(quantity + 1)}
                />
              </View>
              {!waiting && (
                <>
                  <Field
                    label="Mã ưu đãi"
                    value={coupon}
                    editable={!busy}
                    onChangeText={setCoupon}
                    autoCapitalize="characters"
                    maxLength={40}
                  />
                  <Button
                    secondary
                    title="Áp dụng mã"
                    disabled={busy || coupon.trim() === appliedCoupon}
                    onPress={() => setAppliedCoupon(coupon.trim())}
                  />
                  <Feedback message={quoteError} />
                  {quoteBusy ? (
                    <Loading />
                  ) : (
                    quote && (
                      <>
                        <InfoRow
                          label="Tạm tính"
                          value={money(quote.grossCents)}
                        />
                        <InfoRow
                          label="Giảm giá"
                          value={money(quote.discountCents)}
                        />
                        <Perforation />
                        <Heading>Tổng tiền: {money(quote.totalCents)}</Heading>
                      </>
                    )
                  )}
                </>
              )}
              <Field
                label="Họ tên người nhận vé"
                value={name}
                editable={!busy}
                onChangeText={setName}
              />
              <Field
                label="Email người nhận vé"
                value={email}
                editable={!busy}
                onChangeText={setEmail}
                keyboardType="email-address"
                autoCapitalize="none"
              />
              {selected.bundleSize > 1 && (
                <Body muted>Tổng số vé vật lý: {physicalTickets} vé</Body>
              )}
              {!waiting && overHoldCap && (
                <Feedback
                  message={`Mỗi tài khoản chỉ được giữ tối đa ${MAX_HELD_TICKETS} vé chưa thanh toán cùng lúc.`}
                />
              )}
              <Feedback message={error} />
              <Button
                title={
                  !user
                    ? "Đăng nhập để đặt vé"
                    : waiting
                      ? "Tham gia danh sách chờ"
                      : "Giữ vé"
                }
                busy={busy}
                disabled={
                  !ready ||
                  (!waiting && overHoldCap) ||
                  (!!user && !waiting && (quoteBusy || !quote)) ||
                  !!salesMessage(event, now)
                }
                onPress={book}
              />
            </>
          )}
        </Card>
      )}
    </Screen>
  );
}
