import { useRef, useState } from "react";
import { patch, post, request } from "@/lib/api";
import { isUuid, managementEvents, normalizeSearch } from "@/lib/management";
import { dateTime, messageOf, type Device } from "@/lib/types";
import { useResource } from "@/hooks/use-resource";
import {
  Badge,
  Body,
  Button,
  Card,
  Feedback,
  Field,
  Heading,
  Loading,
  Notice,
} from "../ui-kit";
import { FilterOptions } from "../filter-options";
import { ConfirmButton } from "../confirm-button";
import { DeviceKey } from "../device-key";
import { RecordActions } from "../record-actions";
import { Icon } from "../gate-keep-icons";
import { BottomSheet } from "../bottom-sheet";
import { FilterPanel } from "../filter-panel";

interface OfflineDesignationState {
  designationId: string;
  eventId?: string;
  deviceId?: string;
  state: string;
  epoch?: number;
  resolution?: string;
}

interface OfflineSnapshotSummary {
  snapshotId?: string;
  version: number;
  deniedCount: number;
  denyDigest?: string;
}

interface PinnedBundleKey {
  kid: string;
  fingerprint: string;
  current?: boolean;
  jwk: Record<string, unknown>;
}

function OfflineAuthoritySection() {
  const [eventId, setEventId] = useState("");
  const [deviceId, setDeviceId] = useState("");
  const [designationId, setDesignationId] = useState("");
  const [evidenceKind, setEvidenceKind] = useState("E1");
  const [evidenceRef, setEvidenceRef] = useState("");
  const [result, setResult] = useState<OfflineDesignationState | null>(null);
  const [snapshot, setSnapshot] = useState<OfflineSnapshotSummary | null>(null);
  const [pinnedKeys, setPinnedKeys] = useState<PinnedBundleKey[]>([]);
  const [reviewJson, setReviewJson] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");

  async function run(task: () => Promise<void>) {
    if (busy) return;
    setBusy(true);
    setError("");
    setNotice("");
    try {
      await task();
    } catch (err) {
      setError(messageOf(err));
    } finally {
      setBusy(false);
    }
  }

  return (
    <>
      <Body muted>
        Quản lý vòng đời ủy quyền thiết bị soát vé ngoại tuyến (chỉ ADMIN).
      </Body>
      <Feedback message={error} />
      {!!notice && <Notice success>{notice}</Notice>}
      <Field
        label="Mã sự kiện (UUID)"
        value={eventId}
        editable={!busy}
        autoCapitalize="none"
        onChangeText={setEventId}
      />
      <Field
        label="Mã thiết bị (UUID)"
        value={deviceId}
        editable={!busy}
        autoCapitalize="none"
        onChangeText={setDeviceId}
      />
      <Button
        title="Ủy quyền thiết bị ngoại tuyến"
        busy={busy}
        disabled={!isUuid(eventId) || !isUuid(deviceId)}
        onPress={() =>
          run(async () => {
            const res = await post<OfflineDesignationState>(
              "/api/checkin/offline/designations",
              { eventId: eventId.trim(), deviceId: deviceId.trim() },
            );
            setResult(res);
            setDesignationId(res.designationId);
            setNotice(`Đã tạo ủy quyền ${res.designationId}.`);
          })
        }
      />
      <Field
        label="Mã ủy quyền (Designation ID)"
        value={designationId}
        editable={!busy}
        autoCapitalize="none"
        onChangeText={setDesignationId}
      />
      <Button
        secondary
        title="Kích hoạt ủy quyền & lấy khóa ghim"
        disabled={busy || !isUuid(designationId)}
        onPress={() =>
          run(async () => {
            const id = designationId.trim();
            const res = await post<{
              snapshot?: OfflineSnapshotSummary;
              pinnedBundleKeys?: PinnedBundleKey[] | null;
            }>(
              `/api/checkin/offline/designations/${encodeURIComponent(id)}/activate`,
              {},
            );
            setResult((prev) =>
              prev
                ? { ...prev, designationId: id, state: "ACTIVE" }
                : { designationId: id, state: "ACTIVE" },
            );
            if (res?.snapshot) setSnapshot(res.snapshot);
            if (Array.isArray(res?.pinnedBundleKeys))
              setPinnedKeys(res.pinnedBundleKeys);
            setNotice("Đã kích hoạt ủy quyền ngoại tuyến.");
          })
        }
      />
      <Button
        secondary
        title="Làm mới snapshot"
        disabled={busy || !isUuid(designationId)}
        onPress={() =>
          run(async () => {
            const snap = await post<OfflineSnapshotSummary>(
              `/api/checkin/offline/designations/${encodeURIComponent(designationId.trim())}/snapshot`,
              {},
            );
            if (snap) setSnapshot(snap);
            setNotice("Đã tạo snapshot mới cho thiết bị ngoại tuyến.");
          })
        }
      />
      <Button
        secondary
        title="Xem khóa bundle đang hoạt động"
        disabled={busy}
        onPress={() =>
          run(async () => {
            const res = await request<{ keys?: PinnedBundleKey[] } | PinnedBundleKey[]>(
              "/api/checkin/offline/designations/bundle-keys",
            );
            const list = Array.isArray(res) ? res : res?.keys || [];
            setPinnedKeys(list);
            setNotice(`Tìm thấy ${list.length} khóa bundle.`);
          })
        }
      />
      <Button
        secondary
        title="Xem báo cáo đối soát (Review)"
        disabled={busy || !isUuid(designationId)}
        onPress={() =>
          run(async () => {
            const res = await request<unknown>(
              `/api/checkin/offline/designations/${encodeURIComponent(designationId.trim())}/review`,
            );
            setReviewJson(JSON.stringify(res, null, 2));
          })
        }
      />
      <ConfirmButton
        title="Thu hồi ủy quyền ngoại tuyến"
        disabled={busy || !isUuid(designationId)}
        description="Thu hồi ủy quyền ngoại tuyến của thiết bị này?"
        onConfirm={() =>
          run(async () => {
            const res = await post<OfflineDesignationState>(
              `/api/checkin/offline/designations/${encodeURIComponent(designationId.trim())}/revoke`,
              {},
            );
            setResult(res);
            setNotice("Đã thu hồi ủy quyền ngoại tuyến.");
          })
        }
      />
      <ConfirmButton
        title="Hết hạn ủy quyền (Expire)"
        disabled={busy || !isUuid(designationId)}
        description="Đánh dấu hết hạn ủy quyền ngoại tuyến này?"
        onConfirm={() =>
          run(async () => {
            const res = await post<OfflineDesignationState>(
              `/api/checkin/offline/designations/${encodeURIComponent(designationId.trim())}/expire`,
              {},
            );
            setResult(res);
            setNotice("Đã đánh dấu hết hạn ủy quyền.");
          })
        }
      />
      <FilterOptions
        label="Loại bằng chứng đóng ủy quyền"
        value={evidenceKind}
        disabled={busy}
        options={[
          ["E1", "E1 (Đồng bộ đầy đủ)"],
          ["E2", "E2 (Bằng chứng ngoại lệ / khôi phục)"],
        ]}
        onChange={setEvidenceKind}
      />
      <Field
        label="Mã tham chiếu bằng chứng đóng (evidenceRef)"
        value={evidenceRef}
        editable={!busy}
        onChangeText={setEvidenceRef}
      />
      <ConfirmButton
        title="Đóng ủy quyền ngoại tuyến"
        disabled={busy || !isUuid(designationId) || !evidenceRef.trim()}
        description={`Đóng ủy quyền ${designationId} với bằng chứng ${evidenceKind}?`}
        onConfirm={() =>
          run(async () => {
            const res = await post<OfflineDesignationState>(
              `/api/checkin/offline/designations/${encodeURIComponent(designationId.trim())}/close`,
              { evidenceKind, evidenceRef: evidenceRef.trim() },
            );
            setResult(res);
            setNotice("Đã đóng ủy quyền ngoại tuyến.");
          })
        }
      />
      {result && (
        <Card>
          <Badge>{result.state}</Badge>
          <Body>Mã ủy quyền: {result.designationId}</Body>
          {typeof result.epoch === "number" && (
            <Body muted>Epoch: {result.epoch}</Body>
          )}
          {!!result.resolution && (
            <Body muted>Kết quả đóng: {result.resolution}</Body>
          )}
        </Card>
      )}
      {snapshot && (
        <Card>
          <Heading>Snapshot v{snapshot.version}</Heading>
          <Body muted>Vé trong danh sách chặn: {snapshot.deniedCount}</Body>
          {!!snapshot.denyDigest && (
            <Body muted selectable>
              Digest: {snapshot.denyDigest}
            </Body>
          )}
        </Card>
      )}
      {pinnedKeys.map((k) => (
        <Card key={k.kid}>
          <Heading>Khóa bundle: {k.kid}</Heading>
          <Body muted selectable>
            SHA-256: {k.fingerprint}
          </Body>
          <Body muted selectable>
            {JSON.stringify(k.jwk)}
          </Body>
        </Card>
      ))}
      {!!reviewJson && (
        <Card>
          <Heading>Kết quả đối soát</Heading>
          <Body muted selectable>
            {reviewJson}
          </Body>
        </Card>
      )}
    </>
  );
}

const loadDevices = (signal: AbortSignal) =>
  request<Device[]>("/api/checkin/devices", { signal });
export function AdminDevices() {
  const resource = useResource(loadDevices);
  const events = useResource(managementEvents);
  const [query, setQuery] = useState("");
  const [creating, setCreating] = useState(false);
  const [scope, setScope] = useState("");
  const [status, setStatus] = useState("");
  const [limit, setLimit] = useState(20);
  const [detail, setDetail] = useState("");
  const [label, setLabel] = useState("");
  const [eventId, setEventId] = useState("");
  const [eventQuery, setEventQuery] = useState("");
  const [eventLimit, setEventLimit] = useState(10);
  const [creatingScope, setCreatingScope] = useState("global");
  const [key, setKey] = useState("");
  const [busy, setBusy] = useState(false);
  const lock = useRef(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const eventName = (id?: string) =>
    id
      ? events.data?.find((event) => event.eventId === id)?.name || id
      : "Toàn hệ thống";
  const devices = (resource.data || []).filter(
    (device) =>
      (!scope || (scope === "global" ? !device.eventId : !!device.eventId)) &&
      (!status || device.status === status) &&
      normalizeSearch(
        `${device.label} ${device.deviceId} ${eventName(device.eventId)}`,
      ).includes(normalizeSearch(query)),
  );
  const options = (events.data || []).filter((event) =>
    normalizeSearch(`${event.name} ${event.venue}`).includes(
      normalizeSearch(eventQuery),
    ),
  );
  async function act(task: () => Promise<void>) {
    if (lock.current) return;
    lock.current = true;
    setBusy(true);
    setError("");
    setNotice("");
    try {
      await task();
    } catch (error) {
      setError(messageOf(error));
    } finally {
      resource.reload();
      lock.current = false;
      setBusy(false);
    }
  }
  function create() {
    if (
      !label.trim() ||
      key ||
      (creatingScope === "event" &&
        !events.data?.some((event) => event.eventId === eventId))
    ) {
      setError(
        "Nhập tên và chọn một sự kiện hợp lệ, hoặc chọn thiết bị toàn hệ thống.",
      );
      return;
    }
    void act(async () => {
      const result = await post<Device>("/api/checkin/devices", {
        label: label.trim(),
        eventId: creatingScope === "event" ? eventId : null,
      });
      if (!result?.apiKey)
        throw new Error(
          "Thiết bị đã được tạo nhưng thiếu khóa. Hãy tra cứu, thu hồi thiết bị đó và tạo lại.",
        );
      setKey(result.apiKey);
      setLabel("");
      setCreating(false);
    });
  }
  return (
    <>
      <Heading>Thiết bị toàn hệ thống</Heading>
      <Field
        label="Tìm thiết bị theo tên, mã hoặc sự kiện"
        value={query}
        onChangeText={(value) => {
          setQuery(value);
          setLimit(20);
        }}
      />
      <FilterOptions
        label="Phạm vi thiết bị"
        value={scope}
        options={[
          ["", "Tất cả thiết bị"],
          ["global", "Toàn hệ thống"],
          ["event", "Theo sự kiện"],
        ]}
        onChange={(value) => {
          setScope(value);
          setLimit(20);
        }}
      />
      <FilterPanel>
        <FilterOptions
          label="Trạng thái thiết bị"
          value={status}
          options={[
            ["", "Tất cả trạng thái"],
            ["ACTIVE", "Đang hoạt động"],
            ["REVOKED", "Đã thu hồi"],
          ]}
          onChange={(value) => {
            setStatus(value);
            setLimit(20);
          }}
        />
      </FilterPanel>
      <Feedback message={resource.error || error} retry={resource.reload} />
      {!!notice && <Body>{notice}</Body>}
      {resource.loading ? (
        <Loading />
      ) : (
        !resource.error && (
          <>
            <Body>{devices.length} thiết bị phù hợp</Body>
            {!devices.length && (
              <Body muted>Không tìm thấy thiết bị phù hợp.</Body>
            )}
            {devices.slice(0, limit).map((device) => (
              <Card key={device.deviceId}>
                <Icon name="scan" size={24} />
                <Heading>{device.label}</Heading>
                <Badge>{device.status}</Badge>
                <Body>Sự kiện: {eventName(device.eventId)}</Body>
                <RecordActions label={device.label}>
                  <Button
                    secondary
                    title={
                      detail === device.deviceId
                        ? "Đóng chi tiết thiết bị"
                        : "Xem chi tiết thiết bị"
                    }
                    onPress={() =>
                      setDetail(
                        detail === device.deviceId ? "" : device.deviceId,
                      )
                    }
                  />
                  {detail === device.deviceId && (
                    <>
                      <Body>Mã thiết bị: {device.deviceId}</Body>
                      <Body muted>Tạo lúc: {dateTime(device.createdAt)}</Body>
                      <Body muted>
                        Hoạt động lần cuối: {dateTime(device.lastSeenAt)}
                      </Body>
                      <Body muted>
                        Thu hồi lúc: {dateTime(device.revokedAt)}
                      </Body>
                    </>
                  )}
                  {device.status === "ACTIVE" && (
                    <ConfirmButton
                      title="Thu hồi thiết bị"
                      disabled={busy}
                      description={`Thu hồi quyền soát vé của ${device.label}? Khóa không thể kích hoạt lại.`}
                      onConfirm={() =>
                        act(async () => {
                          await patch(
                            `/api/checkin/devices/${encodeURIComponent(device.deviceId)}/revoke`,
                          );
                          setNotice("Đã thu hồi thiết bị.");
                        })
                      }
                    />
                  )}
                </RecordActions>
              </Card>
            ))}
            {devices.length > limit && (
              <Button
                secondary
                title="Xem thêm thiết bị"
                onPress={() => setLimit(limit + 20)}
              />
            )}
          </>
        )
      )}
      {key && <DeviceKey value={key} onClose={() => setKey("")} />}
      <Button
        title="+ Tạo thiết bị mới"
        onPress={() => setCreating(true)}
        disabled={busy || !!key}
      />
      {creating && (
        <BottomSheet
          title="Đăng ký thiết bị"
          close={() => setCreating(false)}
          busy={busy}
        >
          <Card
            style={{
              borderWidth: 0,
              padding: 0,
              backgroundColor: "transparent",
            }}
          >
            <Feedback message={error} />
            <Field
              label="Tên thiết bị"
              value={label}
              maxLength={255}
              editable={!busy && !key}
              onChangeText={setLabel}
            />
            <FilterOptions
              label="Loại thiết bị mới"
              value={creatingScope}
              disabled={busy || !!key}
              options={[
                ["global", "Tạo thiết bị toàn hệ thống"],
                ["event", "Gắn với sự kiện"],
              ]}
              onChange={setCreatingScope}
            />
            {creatingScope === "event" && (
              <>
                <Feedback message={events.error} retry={events.reload} />
                {events.loading ? (
                  <Loading />
                ) : (
                  <>
                    <Field
                      label="Tìm sự kiện để gắn thiết bị"
                      value={eventQuery}
                      editable={!busy && !key}
                      onChangeText={(value) => {
                        setEventQuery(value);
                        setEventLimit(10);
                      }}
                    />
                    <Body>
                      Đã chọn:{" "}
                      {eventId ? eventName(eventId) : "Chưa chọn sự kiện"}
                    </Body>
                    {options.slice(0, eventLimit).map((event) => (
                      <Button
                        key={event.eventId}
                        title={`Chọn sự kiện: ${event.name}`}
                        secondary={eventId !== event.eventId}
                        disabled={busy || !!key}
                        onPress={() => setEventId(event.eventId)}
                      />
                    ))}
                    {!options.length && (
                      <Body muted>Không có sự kiện phù hợp.</Body>
                    )}
                    {options.length > eventLimit && (
                      <Button
                        secondary
                        title="Xem thêm lựa chọn sự kiện"
                        onPress={() => setEventLimit(eventLimit + 10)}
                      />
                    )}
                  </>
                )}
              </>
            )}
            <Button
              title="Tạo thiết bị"
              busy={busy}
              disabled={
                !label.trim() ||
                !!key ||
                (creatingScope === "event" &&
                  (!eventId || events.loading || !!events.error))
              }
              onPress={create}
            />
          </Card>
        </BottomSheet>
      )}
      <FilterPanel title="Ủy quyền soát vé ngoại tuyến">
        <OfflineAuthoritySection />
      </FilterPanel>
      <Button
        secondary
        title="Tải lại thiết bị"
        disabled={busy}
        onPress={() => {
          resource.reload();
          events.reload();
        }}
      />
    </>
  );
}
