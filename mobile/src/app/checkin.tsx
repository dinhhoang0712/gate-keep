import { useCallback, useEffect, useRef, useState } from "react";
import { useFocusEffect } from "expo-router";
import { CameraView, useCameraPermissions } from "expo-camera";
import { useNetworkState } from "expo-network";
import { AppState, View, Text } from "react-native";
import {
  Badge,
  Body,
  Button,
  Card,
  Feedback,
  Field,
  Heading,
  Perforation,
  Screen,
  Title,
  Notice,
  Icon,
  colors,
  styles,
} from "@/components/ui-kit";
import { Fonts } from "@/constants/theme";
import {
  clearOfflineSession,
  getOfflineStatus,
  heartbeatOffline,
  historyFor,
  migratePending,
  prepareOffline,
  submitScan,
  syncScans,
  type OfflineStatus,
  type Scan,
} from "@/lib/checkin";
import { dateTime, messageOf } from "@/lib/types";
import { FilterPanel } from "@/components/filter-panel";

function phaseLabel(phase: OfflineStatus["phase"]) {
  if (phase === "READY") return "SẴN SÀNG NGOẠI TUYẾN";
  if (phase === "PREPARING") return "ĐANG CHUẨN BỊ";
  if (phase === "DEGRADED") return "GIẢM CẤP · CẦN TRỰC TUYẾN";
  if (phase === "TERMINATED") return "ĐÃ CHẤM DỨT QUYỀN NGOẠI TUYẾN";
  return "CHƯA CHUẨN BỊ NGOẠI TUYẾN";
}

function resultHeadline(scan: Scan) {
  if (scan.provisional) {
    if (scan.outcome === "PROVISIONAL_ADMIT")
      return "CHO VÀO TẠM THỜI (CHƯA XÁC NHẬN MÁY CHỦ)";
    if (scan.outcome === "PROVISIONAL_DENY") return "TỪ CHỐI TẠM THỜI";
    return "CHƯA QUYẾT ĐỊNH ĐƯỢC · CẦN KIỂM TRA TRỰC TUYẾN";
  }
  if (scan.outcome === "ACCEPTED") return "VÉ HỢP LỆ";
  if (scan.outcome === "PENDING") return "CHƯA XÁC NHẬN ĐƯỢC · CHƯA CHO VÀO";
  return "KHÔNG CHẤP NHẬN";
}

type GateShape = "admit" | "provisional" | "duplicate" | "deny";

function gateShapeOf(scan: Scan): GateShape {
  if (scan.provisional) return "provisional";
  if (scan.outcome === "ACCEPTED") return "admit";
  if (/DUPLICATE/i.test(scan.outcome)) return "duplicate";
  return "deny";
}

function GateResultCard({ scan }: { scan: Scan }) {
  const shape = gateShapeOf(scan);
  const isProvisional = shape === "provisional";
  const isDuplicate = shape === "duplicate";
  const isAdmit = shape === "admit";

  const bg = isAdmit
    ? colors.gateAdmit
    : isProvisional
      ? colors.gateProvisionalBg
      : isDuplicate
        ? colors.gateDuplicate
        : colors.gateDeny;
  const fg = isProvisional ? colors.gateProvisionalText : "#ffffff";
  const glyphColor = isAdmit
    ? colors.gateAdmit
    : isProvisional
      ? colors.accentText
      : isDuplicate
        ? colors.gateDuplicate
        : colors.gateDeny;
  const glyphIcon = isAdmit
    ? "check"
    : isProvisional
      ? "clock"
      : isDuplicate
        ? "duplicate"
        : "stopOctagon";

  const innerContent = (
    <View style={{ alignItems: "center", gap: 10, width: "100%" }}>
      <View
        style={{
          width: 60,
          height: 60,
          borderRadius: isDuplicate ? 14 : shape === "deny" ? 10 : 30,
          backgroundColor: "#ffffff",
          borderWidth: isProvisional ? 2.5 : 0,
          borderStyle: isProvisional ? "dashed" : "solid",
          borderColor: colors.accentText,
          alignItems: "center",
          justifyContent: "center",
        }}
      >
        <Icon name={glyphIcon} color={glyphColor} size={32} />
      </View>
      <Text
        style={{
          fontFamily: Fonts?.sans,
          color: fg,
          fontSize: 11,
          fontWeight: "700",
          letterSpacing: 1,
          textTransform: "uppercase",
          textAlign: "center",
        }}
      >
        {scan.provisional
          ? "QUYẾT ĐỊNH TẠM THỜI · CHỜ MÁY CHỦ XÁC NHẬN"
          : scan.pending
            ? "CHỜ ĐỒNG BỘ MÁY CHỦ"
            : "MÁY CHỦ ĐÃ XÁC NHẬN"}
      </Text>
      <Text
        accessibilityRole="header"
        style={{
          fontFamily: Fonts?.display,
          color: fg,
          fontSize: isProvisional ? 19 : 22,
          fontWeight: "700",
          lineHeight: isProvisional ? 25 : 28,
          textAlign: "center",
        }}
      >
        {resultHeadline(scan)}
      </Text>
      <Text
        style={{
          fontFamily: Fonts?.mono,
          color: fg,
          fontSize: 12,
          fontWeight: "700",
          opacity: 0.92,
          textAlign: "center",
        }}
      >
        {scan.outcome}
      </Text>
      {!!scan.detail && (
        <Text
          style={{
            fontFamily: Fonts?.sans,
            color: fg,
            fontSize: 14,
            lineHeight: 20,
            textAlign: "center",
          }}
        >
          {scan.detail}
        </Text>
      )}
      <View
        style={{
          width: "100%",
          borderTopWidth: 1,
          borderStyle: "dashed",
          borderTopColor: fg,
          opacity: 0.45,
          marginVertical: 2,
        }}
      />
      {!!scan.ticketId && (
        <Text
          style={{
            fontFamily: Fonts?.mono,
            color: fg,
            fontSize: 12,
            textAlign: "center",
          }}
        >
          Mã vé: {scan.ticketId}
        </Text>
      )}
      {!!scan.entryNo && (
        <Text
          style={{
            fontFamily: Fonts?.sans,
            color: fg,
            fontSize: 14,
            fontWeight: "700",
            textAlign: "center",
          }}
        >
          Lượt vào: {scan.entryNo}
        </Text>
      )}
      {typeof scan.seq === "number" && (
        <Text
          style={{
            fontFamily: Fonts?.mono,
            color: fg,
            fontSize: 12,
            opacity: 0.9,
            textAlign: "center",
          }}
        >
          Thứ tự ngoại tuyến (seq): #{scan.seq}
        </Text>
      )}
      <Text
        style={{
          fontFamily: Fonts?.sans,
          color: fg,
          fontSize: 12,
          opacity: 0.9,
          textAlign: "center",
        }}
      >
        {dateTime(scan.serverReceivedAt || scan.clientCheckinAt)}
      </Text>
    </View>
  );

  return (
    <View
      accessibilityRole="alert"
      style={{
        backgroundColor: bg,
        borderRadius: shape === "deny" ? 6 : 22,
        padding: isDuplicate ? 8 : 18,
        borderWidth: isProvisional ? 3 : 0,
        borderStyle: isProvisional ? "dashed" : "solid",
        borderColor: isProvisional ? colors.accentText : "transparent",
      }}
    >
      {isDuplicate ? (
        <View
          style={{
            borderWidth: 2.5,
            borderColor: "#ffffff",
            borderRadius: 15,
            padding: 14,
          }}
        >
          {innerContent}
        </View>
      ) : (
        innerContent
      )}
    </View>
  );
}

export default function Checkin() {
  const [permission, requestPermission] = useCameraPermissions();
  const network = useNetworkState();
  const [deviceKey, setDeviceKey] = useState("");
  const [pinnedKeysText, setPinnedKeysText] = useState("");
  const [fingerprintsText, setFingerprintsText] = useState("");
  const [offlineMode, setOfflineMode] = useState(false);
  const [offlineStatus, setOfflineStatus] = useState<OfflineStatus | null>(
    null,
  );
  const [payload, setPayload] = useState("");
  const [camera, setCamera] = useState(false);
  const [focused, setFocused] = useState(true);
  const [foreground, setForeground] = useState(
    AppState.currentState === "active",
  );
  const [busy, setBusy] = useState(false);
  const lock = useRef(false);
  const [ready, setReady] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [history, setHistory] = useState<Scan[]>([]);
  const [result, setResult] = useState<Scan>();
  const [filter, setFilter] = useState("all");
  const [limit, setLimit] = useState(30);
  const [autoSync, setAutoSync] = useState(true);
  const [scannerInput, setScannerInput] = useState(false);

  useFocusEffect(
    useCallback(() => {
      setFocused(true);
      return () => {
        setFocused(false);
        setCamera(false);
      };
    }, []),
  );

  useEffect(() => {
    const subscription = AppState.addEventListener("change", (state) =>
      setForeground(state === "active"),
    );
    return () => subscription.remove();
  }, []);

  useEffect(() => {
    let active = true;
    (async () => {
      await migratePending();
      if (active) setReady(true);
    })().catch((err) => {
      if (active) setError(messageOf(err));
    });
    return () => {
      active = false;
    };
  }, []);

  const refreshLocalState = useCallback(async (key: string) => {
    const trimmed = key.trim();
    if (!trimmed) {
      setHistory([]);
      setOfflineStatus(null);
      return;
    }
    const [scans, status] = await Promise.all([
      historyFor(trimmed),
      getOfflineStatus(trimmed),
    ]);
    setHistory(scans);
    setOfflineStatus(status);
  }, []);

  useEffect(() => {
    let active = true;
    if (deviceKey.trim() && ready) {
      Promise.all([
        historyFor(deviceKey.trim()),
        getOfflineStatus(deviceKey.trim()),
      ])
        .then(([scans, status]) => {
          if (active) {
            setHistory(scans);
            setOfflineStatus(status);
          }
        })
        .catch((err) => {
          if (active) setError(messageOf(err));
        });
    }
    return () => {
      active = false;
    };
  }, [deviceKey, ready]);

  async function act(task: () => Promise<void>) {
    if (lock.current || !ready) return;
    lock.current = true;
    setBusy(true);
    setCamera(false);
    setError("");
    setNotice("");
    try {
      await task();
    } catch (err) {
      setError(messageOf(err));
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }

  async function scan(value: string) {
    if (!deviceKey.trim() || !value.trim() || lock.current) return;
    setResult(undefined);
    await act(async () => {
      const response = await submitScan(deviceKey.trim(), value.trim(), {
        offlineMode,
      });
      setResult(response.scan);
      setPayload("");
      await refreshLocalState(deviceKey.trim());
      if (response.networkError) setError(response.networkError);
    });
  }

  const pending = history.filter((s) => s.pending).length;
  const blocked = history.filter((s) => s.syncState === "BLOCKED").length;

  async function sync(force = false) {
    await act(async () => {
      const k = deviceKey.trim();
      try {
        const count = await syncScans(k, { force });
        const scans = await historyFor(k);
        const stillPending = scans.filter((s) => s.pending);
        setResult(scans[0]);
        if (count > 0 && stillPending.length === 0) {
          setNotice(`Đã đồng bộ ${count} lượt quét.`);
        } else if (count > 0) {
          setNotice(
            `Đã đồng bộ ${count} lượt quét; còn ${stillPending.length} lượt đang chờ thử lại.`,
          );
        } else if (stillPending.length > 0) {
          const reason = stillPending[0]?.lastError;
          setError(
            `Chưa đồng bộ được ${stillPending.length} lượt quét${reason ? ` (${reason})` : ""}. Hàng đợi vẫn được giữ lại để thử lại.`,
          );
        } else {
          setNotice("Không có lượt quét nào cần đồng bộ.");
        }
      } finally {
        await refreshLocalState(k);
      }
    });
  }

  const syncRef = useRef(sync);
  useEffect(() => {
    syncRef.current = sync;
  });

  useEffect(() => {
    if (
      !autoSync ||
      !focused ||
      !foreground ||
      !ready ||
      network.isConnected === false ||
      !deviceKey.trim() ||
      pending === 0
    )
      return;
    const timer = setInterval(() => {
      void syncRef.current(false);
    }, 15000);
    return () => clearInterval(timer);
  }, [
    autoSync,
    focused,
    foreground,
    ready,
    deviceKey,
    pending,
    network.isConnected,
  ]);

  useEffect(() => {
    if (
      !focused ||
      !foreground ||
      !ready ||
      network.isConnected === false ||
      !deviceKey.trim() ||
      offlineStatus?.phase !== "READY"
    )
      return;
    const timer = setInterval(() => {
      void heartbeatOffline(deviceKey.trim())
        .then((status) => setOfflineStatus(status))
        .catch(() => {});
    }, 30000);
    return () => clearInterval(timer);
  }, [
    focused,
    foreground,
    ready,
    deviceKey,
    network.isConnected,
    offlineStatus?.phase,
  ]);

  const visible = history.filter(
    (s) =>
      filter === "all" ||
      (filter === "pending"
        ? s.pending || s.syncState === "BLOCKED"
        : filter === "ACCEPTED"
          ? s.outcome === "ACCEPTED" || s.outcome === "PROVISIONAL_ADMIT"
          : s.outcome !== "ACCEPTED" && s.outcome !== "PROVISIONAL_ADMIT"),
  );

  return (
    <Screen dark>
      <Title dark>Soát vé tại cổng</Title>
      <Body dark muted>
        Kiểm tra và xác thực vé tham dự sự kiện
      </Body>
      <View style={styles.row}>
        <Badge
          dark
          tone={network.isConnected === false ? "warning" : "success"}
        >
          {network.isConnected === false
            ? offlineStatus?.phase === "READY"
              ? "NGOẠI TUYẾN · CHẾ ĐỘ TẠM THỜI"
              : "NGOẠI TUYẾN"
            : "CÓ KẾT NỐI MẠNG"}
        </Badge>
        {offlineStatus && offlineStatus.phase !== "OFF" && (
          <Badge
            dark
            tone={
              offlineStatus.phase === "TERMINATED" ? "danger" : "warning"
            }
          >
            {phaseLabel(offlineStatus.phase)}
          </Badge>
        )}
      </View>
      {offlineStatus?.phase === "TERMINATED" && (
        <Notice dark warning>
          Quyền soát vé ngoại tuyến đã chấm dứt ({offlineStatus.reason}). Không
          nhận thêm lượt quét tạm thời; hàng đợi vẫn được giữ nguyên để đối soát.
        </Notice>
      )}
      <Feedback dark message={error} />
      {!!notice && (
        <Notice dark success>
          {notice}
        </Notice>
      )}
      <FilterPanel dark title="Cài đặt thiết bị">
        <View style={{ gap: 12 }}>
          <Field
            dark
            label="Khóa thiết bị"
            value={deviceKey}
            onChangeText={(value) => {
              setDeviceKey(value);
              clearOfflineSession();
              setOfflineMode(false);
              setOfflineStatus(null);
              setHistory([]);
              setResult(undefined);
            }}
            secureTextEntry
            autoCapitalize="none"
            editable={!busy}
          />
          <Perforation dark />
          <Heading dark>Chuẩn bị ngoại tuyến (Batch-08)</Heading>
          <Body dark muted>
            Dán khóa công khai JWK và dấu vân tay SHA-256 do quản trị viên cung
            cấp khi kích hoạt ủy quyền. Thiết bị không bao giờ tự tin tưởng khóa
            nằm trong bundle.
          </Body>
          <Field
            dark
            label="Khóa công khai ghim (JWK JSON)"
            value={pinnedKeysText}
            onChangeText={setPinnedKeysText}
            multiline
            autoCapitalize="none"
            editable={!busy}
          />
          <Field
            dark
            label="Dấu vân tay SHA-256 của khóa ghim"
            value={fingerprintsText}
            onChangeText={setFingerprintsText}
            autoCapitalize="none"
            editable={!busy}
          />
          <Button
            dark
            secondary
            title="Chuẩn bị ngoại tuyến"
            disabled={
              !ready ||
              !deviceKey.trim() ||
              !pinnedKeysText.trim() ||
              !fingerprintsText.trim()
            }
            busy={busy}
            onPress={() =>
              act(async () => {
                const status = await prepareOffline(
                  deviceKey.trim(),
                  pinnedKeysText.trim(),
                  fingerprintsText.trim(),
                );
                setOfflineStatus(status);
                if (status.phase === "READY") {
                  setNotice(
                    "Đã xác minh trust bundle và hiệu chuẩn đồng hồ máy chủ. Sẵn sàng soát vé ngoại tuyến (quyết định tạm thời).",
                  );
                } else {
                  setError(
                    `Không thể chuẩn bị ngoại tuyến: ${status.reason}.`,
                  );
                }
              })
            }
          />
          {offlineStatus?.phase === "READY" && (
            <>
              <Button
                dark
                secondary
                title={
                  offlineMode
                    ? "Chế độ quét ngoại tuyến: Bật"
                    : "Chế độ quét ngoại tuyến: Tắt"
                }
                disabled={busy}
                onPress={() => setOfflineMode(!offlineMode)}
              />
              <Button
                dark
                secondary
                title="Gia hạn lease & kiểm tra quyền"
                disabled={busy}
                onPress={() =>
                  act(async () => {
                    const status = await heartbeatOffline(deviceKey.trim());
                    setOfflineStatus(status);
                    if (status.phase === "READY") {
                      setNotice("Đã gia hạn lease ngoại tuyến.");
                    } else {
                      setError(`Quyền ngoại tuyến đã dừng: ${status.reason}.`);
                    }
                  })
                }
              />
              {!!offlineStatus.leaseNotAfter && (
                <Body dark muted>
                  Hạn lease: {dateTime(offlineStatus.leaseNotAfter)} · Đồng hồ:{" "}
                  {offlineStatus.clockState}
                </Body>
              )}
            </>
          )}
          <Perforation dark />
          <View style={styles.row}>
            <Badge dark tone={pending > 0 ? "warning" : "neutral"}>
              CHỜ ĐỒNG BỘ: {pending}
            </Badge>
            {blocked > 0 && (
              <Badge dark tone="danger">
                BỊ CHẶN CẦN ĐỐI SOÁT: {blocked}
              </Badge>
            )}
          </View>
          <Button
            accent
            dark
            title="Đồng bộ lượt quét"
            disabled={!ready || !deviceKey.trim() || pending === 0}
            busy={busy}
            onPress={() => sync(true)}
          />
          <Button
            dark
            secondary
            title={autoSync ? "Tự đồng bộ: Bật" : "Tự đồng bộ: Tắt"}
            disabled={busy}
            onPress={() => setAutoSync(!autoSync)}
          />
          <Body dark muted>
            Hàng đợi được lưu bền vững trên thiết bị, giữ nguyên mã idempotency
            và thứ tự seq khi thử lại. Quyết định ngoại tuyến luôn là tạm thời
            cho tới khi máy chủ xác nhận từng mục.
          </Body>
        </View>
      </FilterPanel>
      {!camera && (
        <View
          style={{
            height: 196,
            borderRadius: 18,
            backgroundColor: colors.gateRaised,
            borderWidth: 1.5,
            borderStyle: "dashed",
            borderColor: colors.gateLine,
            alignItems: "center",
            justifyContent: "center",
            gap: 12,
          }}
        >
          <Icon name="scan" color={colors.accent} size={64} />
          <Text
            style={{
              fontFamily: Fonts?.sans,
              color: colors.gateText,
              fontSize: 13,
              paddingHorizontal: 22,
              textAlign: "center",
              lineHeight: 20,
            }}
          >
            Chọn quét camera hoặc nhập nội dung QR bên dưới.
          </Text>
        </View>
      )}
      <Card dark>
        <Button
          dark
          secondary
          title={
            scannerInput ? "Chế độ máy quét Bluetooth / USB" : "Chế độ nhập tay"
          }
          disabled={busy}
          onPress={() => setScannerInput(!scannerInput)}
        />
        <Field
          dark
          label="Nội dung mã QR"
          value={payload}
          onChangeText={setPayload}
          multiline={!scannerInput}
          returnKeyType="done"
          onSubmitEditing={() => {
            void scan(payload);
          }}
          autoCapitalize="none"
          editable={!busy}
          maxLength={16384}
        />
        <Button
          accent
          dark
          title="Kiểm tra vé"
          busy={busy}
          disabled={!ready || !deviceKey.trim() || !payload.trim()}
          onPress={() => scan(payload)}
        />
        <Button
          dark
          secondary
          icon="scan"
          title={camera ? "Đóng camera" : "Quét mã bằng camera"}
          disabled={!ready || busy || !deviceKey.trim()}
          onPress={async () => {
            if (camera) {
              setCamera(false);
              return;
            }
            try {
              const allowed =
                permission?.granted || (await requestPermission()).granted;
              if (allowed) setCamera(true);
              else
                setError(
                  "Chưa có quyền camera. Cho phép camera trong cài đặt hoặc nhập nội dung QR.",
                );
            } catch (err) {
              setError(messageOf(err));
            }
          }}
        />
      </Card>
      {camera && focused && foreground && permission?.granted && (
        <View
          style={{
            height: 260,
            overflow: "hidden",
            borderRadius: 18,
            backgroundColor: colors.gateRaised,
            borderWidth: 1,
            borderColor: colors.gateLine,
          }}
        >
          <CameraView
            style={{ flex: 1 }}
            facing="back"
            barcodeScannerSettings={{ barcodeTypes: ["qr"] }}
            onBarcodeScanned={({ data }) => {
              void scan(data);
            }}
          />
          <View
            pointerEvents="none"
            style={{
              position: "absolute",
              top: "14%",
              left: "18%",
              width: "64%",
              height: "72%",
              borderWidth: 3,
              borderColor: colors.accent,
              borderRadius: 18,
            }}
          >
            <View
              style={{
                position: "absolute",
                top: "50%",
                height: 2,
                backgroundColor: colors.accent,
                width: "100%",
              }}
            />
          </View>
        </View>
      )}
      {result && <GateResultCard scan={result} />}
      <Notice dark>
        Chế độ ngoại tuyến yêu cầu ủy quyền từ quản trị viên cùng khóa công khai
        ghim và dấu vân tay SHA-256. Mọi quyết định ngoại tuyến đều là tạm thời
        cho đến khi máy chủ xác nhận từng mục.
      </Notice>
      <Heading dark>Lịch sử thiết bị ({history.length})</Heading>
      <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8 }}>
        {[
          ["all", "Tất cả"],
          ["ACCEPTED", "Cho vào"],
          ["rejected", "Chưa cho vào"],
          ["pending", "Chờ đồng bộ"],
        ].map(([key, label]) => (
          <Button
            key={key}
            compact
            dark
            accent={filter === key}
            secondary={filter !== key}
            title={label}
            onPress={() => {
              setFilter(key);
              setLimit(30);
            }}
          />
        ))}
      </View>
      {visible.slice(0, limit).map((s) => (
        <Card dark key={s.idempotencyKey}>
          <Badge
            dark
            tone={
              s.syncState === "BLOCKED"
                ? "danger"
                : s.pending
                  ? "warning"
                  : "success"
            }
          >
            {s.syncState === "BLOCKED"
              ? "BỊ CHẶN"
              : s.pending
                ? "CHỜ ĐỒNG BỘ"
                : "ĐÃ ĐỒNG BỘ"}
          </Badge>
          <Body dark>
            {s.outcome} · {s.ticketId || "Không xác định vé"}
          </Body>
          {!!s.localReason && s.pending && (
            <Body dark muted>
              Lý do cục bộ: {s.localReason}
            </Body>
          )}
          {!!s.lastError && (
            <Body dark muted>
              Trạng thái đồng bộ: {s.lastError}
            </Body>
          )}
          <Body dark muted>
            {dateTime(s.clientCheckinAt)}
          </Body>
          {!!s.localOutcome && s.localOutcome !== s.outcome && (
            <Body dark>Kết quả tạm thời trước đó: {s.localOutcome}</Body>
          )}
          <Button
            dark
            secondary
            title="Xem kết quả lượt quét"
            onPress={() => setResult(s)}
          />
        </Card>
      ))}
      {visible.length > limit && (
        <Button
          dark
          secondary
          title="Xem thêm lịch sử"
          onPress={() => setLimit(limit + 30)}
        />
      )}
    </Screen>
  );
}
