import { useCallback, useEffect, useRef, useState } from "react";
import { post, request } from "@/lib/api";
import { isUuid } from "@/lib/management";
import { useResource } from "@/hooks/use-resource";
import {
  dateTime,
  messageOf,
  money,
  type FinancialCase,
  type FinancialCaseDetail,
  type Payment,
} from "@/lib/types";
import {
  Badge,
  Body,
  Button,
  Card,
  Feedback,
  Field,
  Heading,
  InfoRow,
  Loading,
  Notice,
} from "../ui-kit";
import { FilterOptions } from "../filter-options";
import { FilterPanel } from "../filter-panel";
import { ConfirmButton } from "../confirm-button";

interface PagedItems<T> {
  items: T[];
  page: number;
  size: number;
  total: number;
}

function queryString(params: Record<string, string | number | boolean>) {
  const sp = new URLSearchParams();
  for (const [k, v] of Object.entries(params)) {
    if (v !== "" && v !== false) sp.set(k, String(v));
  }
  const s = sp.toString();
  return s ? `?${s}` : "";
}

function AdminPaymentList({ onSelect }: { onSelect: (id: string) => void }) {
  const [status, setStatus] = useState("");
  const [provider, setProvider] = useState("");
  const [refundState, setRefundState] = useState("");
  const [page, setPage] = useState(0);
  const load = useCallback(
    (signal: AbortSignal) =>
      request<PagedItems<Payment>>(
        `/api/admin/payments${queryString({ status, provider, refundState, page, size: 10 })}`,
        { signal },
      ),
    [status, provider, refundState, page],
  );
  const resource = useResource(load);
  const items = Array.isArray(resource.data?.items) ? resource.data.items : [];
  const total = resource.data?.total ?? 0;
  const size = resource.data?.size || 10;
  const pages = Math.max(1, Math.ceil(total / size));
  return (
    <>
      <FilterOptions
        label="Trạng thái"
        value={status}
        options={[
          ["", "Tất cả"],
          ["PENDING", "Đang chờ"],
          ["COMPLETED", "Thành công"],
          ["FAILED", "Thất bại"],
          ["REFUND_REQUIRED", "Cần hoàn tiền"],
          ["REFUNDED", "Đã hoàn tiền"],
        ]}
        onChange={(v) => {
          setStatus(v);
          setPage(0);
        }}
      />
      <FilterOptions
        label="Cổng thanh toán"
        value={provider}
        options={[
          ["", "Tất cả"],
          ["VNPAY", "VNPay"],
          ["MOCK", "Mock"],
          ["FREE", "Miễn phí"],
        ]}
        onChange={(v) => {
          setProvider(v);
          setPage(0);
        }}
      />
      <FilterOptions
        label="Hoàn tiền"
        value={refundState}
        options={[
          ["", "Tất cả"],
          ["NONE", "Chưa hoàn"],
          ["CLAIMED", "Đã tiếp nhận"],
          ["SUBMITTING", "Đang gửi"],
          ["UNCONFIRMED", "Chờ xác nhận"],
          ["CONFIRMED", "Đã hoàn"],
          ["REJECTED", "Từ chối hoàn"],
        ]}
        onChange={(v) => {
          setRefundState(v);
          setPage(0);
        }}
      />
      <Feedback message={resource.error} retry={resource.reload} />
      {resource.loading ? (
        <Loading />
      ) : (
        <>
          {!items.length && !resource.error && (
            <Body muted>Không có giao dịch phù hợp bộ lọc.</Body>
          )}
          {items.map((item) => (
            <Card key={item.paymentRequestId}>
              <Badge>{item.status}</Badge>
              <Body>{money(item.amountCents)}</Body>
              <Body muted>Mã: {item.paymentRequestId}</Body>
              <Body muted>
                {item.provider}
                {item.providerEnvironment
                  ? ` · ${item.providerEnvironment}`
                  : ""}
                {item.refundState ? ` · ${item.refundState}` : ""}
              </Body>
              <Button
                secondary
                compact
                title="Chọn giao dịch"
                onPress={() => onSelect(item.paymentRequestId)}
              />
            </Card>
          ))}
          <Body muted>
            Trang {page + 1} / {pages} ({total} giao dịch)
          </Body>
          <Button
            secondary
            compact
            title="← Trang trước"
            disabled={page === 0 || resource.loading}
            onPress={() => setPage(page - 1)}
          />
          <Button
            secondary
            compact
            title="Trang sau →"
            disabled={page + 1 >= pages || resource.loading}
            onPress={() => setPage(page + 1)}
          />
        </>
      )}
    </>
  );
}

function CaseDetailCard({
  caseId,
  onChanged,
  onClose,
}: {
  caseId: string;
  onChanged: () => void;
  onClose: () => void;
}) {
  const load = useCallback(
    (signal: AbortSignal) =>
      request<FinancialCaseDetail>(
        `/api/admin/payments/financial-cases/${encodeURIComponent(caseId)}`,
        { signal },
      ),
    [caseId],
  );
  const resource = useResource(load);
  const [action, setAction] = useState("RECORD_ACTION");
  const [reason, setReason] = useState("");
  const [evType, setEvType] = useState("");
  const [evRef, setEvRef] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  async function run(task: () => Promise<unknown>, okMsg: string) {
    if (busy) return;
    setBusy(true);
    setError("");
    setNotice("");
    try {
      await task();
      setReason("");
      setEvType("");
      setEvRef("");
      setNotice(okMsg);
      resource.reload();
      onChanged();
    } catch (err) {
      setError(messageOf(err));
    } finally {
      setBusy(false);
    }
  }
  const fc = resource.data?.financialCase;
  const dispositions = resource.data?.dispositions || [];
  return (
    <Card>
      <Heading>Chi tiết case tài chính</Heading>
      <Feedback message={resource.error || error} retry={resource.reload} />
      {!!notice && <Notice success>{notice}</Notice>}
      {resource.loading && <Loading />}
      {fc && (
        <>
          <Badge>
            {fc.caseType} · {fc.state}
          </Badge>
          <InfoRow label="Mức độ" value={fc.severity} />
          {!!fc.providerEnvironment && (
            <InfoRow label="Môi trường" value={fc.providerEnvironment} />
          )}
          {!!fc.ackDueAt && (
            <InfoRow label="Hạn tiếp nhận" value={dateTime(fc.ackDueAt)} />
          )}
          {!!fc.actionDueAt && (
            <InfoRow label="Hạn xử lý" value={dateTime(fc.actionDueAt)} />
          )}
          {!!fc.summary && <Body>{fc.summary}</Body>}
          {fc.overdue && <Notice>Case đã quá hạn xử lý.</Notice>}
          <Heading>Lịch sử xử lý</Heading>
          {!dispositions.length ? (
            <Body muted>Chưa có hành động nào.</Body>
          ) : (
            dispositions.map((d) => (
              <Body key={d.dispositionId} muted>
                {dateTime(d.occurredAt)} · {d.action} · {d.actor}
                {d.reason ? ` — ${d.reason}` : ""}
              </Body>
            ))
          )}
          {fc.state !== "CLOSED" && (
            <>
              {fc.state === "OPEN" && (
                <Button
                  secondary
                  title="Tiếp nhận case"
                  busy={busy}
                  onPress={() =>
                    run(
                      () =>
                        post(
                          `/api/admin/payments/financial-cases/${encodeURIComponent(caseId)}/acknowledge`,
                          {},
                        ),
                      "Đã tiếp nhận case.",
                    )
                  }
                />
              )}
              <FilterOptions
                label="Hành động xử lý"
                value={action}
                disabled={busy}
                options={[
                  ["RECORD_ACTION", "Ghi nhận xử lý"],
                  ["RECHECK_PROVIDER", "Kiểm tra lại cổng"],
                  ["NON_FINANCIAL_CLOSE", "Đóng không phát sinh tài chính"],
                  ["EXTERNAL_REFUND_RECORDED", "Ghi nhận hoàn tiền ngoài"],
                ]}
                onChange={setAction}
              />
              <Field
                label="Lý do xử lý (bắt buộc)"
                value={reason}
                maxLength={500}
                editable={!busy}
                onChangeText={setReason}
              />
              {action === "EXTERNAL_REFUND_RECORDED" && (
                <>
                  <Field
                    label="Loại bằng chứng"
                    value={evType}
                    editable={!busy}
                    onChangeText={setEvType}
                  />
                  <Field
                    label="Mã tham chiếu bằng chứng"
                    value={evRef}
                    editable={!busy}
                    onChangeText={setEvRef}
                  />
                </>
              )}
              <Button
                title="Lưu quyết định xử lý"
                busy={busy}
                disabled={!reason.trim()}
                onPress={() =>
                  run(
                    () =>
                      post(
                        `/api/admin/payments/financial-cases/${encodeURIComponent(caseId)}/dispositions`,
                        {
                          action,
                          reason: reason.trim(),
                          evidenceType: evType.trim() || undefined,
                          evidenceReference: evRef.trim() || undefined,
                        },
                      ),
                    "Đã ghi nhận xử lý case.",
                  )
                }
              />
            </>
          )}
        </>
      )}
      <Button secondary compact title="Đóng chi tiết case" onPress={onClose} />
    </Card>
  );
}

function FinancialCasesPanel() {
  const [state, setState] = useState("");
  const [overdueOnly, setOverdueOnly] = useState(false);
  const [selected, setSelected] = useState("");
  const load = useCallback(
    (signal: AbortSignal) =>
      request<PagedItems<FinancialCase>>(
        `/api/admin/payments/financial-cases${queryString({ state, overdue: overdueOnly, size: 20 })}`,
        { signal },
      ),
    [state, overdueOnly],
  );
  const resource = useResource(load);
  const items = Array.isArray(resource.data?.items) ? resource.data.items : [];
  return (
    <>
      <FilterOptions
        label="Trạng thái case"
        value={state}
        options={[
          ["", "Tất cả"],
          ["OPEN", "Mở"],
          ["ACKNOWLEDGED", "Đã tiếp nhận"],
          ["ACTION_RECORDED", "Đã ghi nhận xử lý"],
          ["CLOSED", "Đã đóng"],
        ]}
        onChange={setState}
      />
      <FilterOptions
        label="Lọc quá hạn"
        value={overdueOnly ? "true" : ""}
        options={[
          ["", "Tất cả case"],
          ["true", "Chỉ hiện case quá hạn"],
        ]}
        onChange={(v) => setOverdueOnly(v === "true")}
      />
      <Feedback message={resource.error} retry={resource.reload} />
      {resource.loading ? (
        <Loading />
      ) : (
        <>
          {!items.length && !resource.error && (
            <Body muted>Không có case tài chính nào.</Body>
          )}
          {items.map((c) => (
            <Card key={c.caseId}>
              <Badge>
                {c.caseType} · {c.state}
                {c.overdue ? " · QUÁ HẠN" : ""}
              </Badge>
              <Body muted>Mở lúc: {dateTime(c.openedAt)}</Body>
              {!!c.summary && <Body>{c.summary}</Body>}
              <Button
                secondary
                compact
                title="Xem chi tiết case"
                onPress={() => setSelected(c.caseId)}
              />
            </Card>
          ))}
        </>
      )}
      {!!selected && (
        <CaseDetailCard
          key={selected}
          caseId={selected}
          onChanged={resource.reload}
          onClose={() => setSelected("")}
        />
      )}
    </>
  );
}

export function AdminPayments() {
  const [query, setQuery] = useState("");
  const [kind, setKind] = useState("reservation");
  const [payment, setPayment] = useState<Payment>();
  const [reason, setReason] = useState("");
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [busy, setBusy] = useState<"lookup" | "refund" | null>(null);
  const [stale, setStale] = useState(false);
  const controller = useRef<AbortController | null>(null);
  const version = useRef(0);
  const refundLock = useRef(false);
  useEffect(
    () => () => {
      version.current++;
      controller.current?.abort();
    },
    [],
  );
  function edit(value: string, type = kind) {
    if (refundLock.current) return;
    version.current++;
    controller.current?.abort();
    controller.current = null;
    setQuery(value);
    setKind(type);
    setPayment(undefined);
    setReason("");
    setError("");
    setNotice("");
    setStale(true);
    setBusy(null);
  }
  async function lookup() {
    if (refundLock.current || !isUuid(query)) return;
    controller.current?.abort();
    const abort = new AbortController();
    controller.current = abort;
    const generation = ++version.current;
    const id = query.trim().toLowerCase();
    setBusy("lookup");
    setError("");
    setNotice("");
    setPayment(undefined);
    setReason("");
    setStale(true);
    try {
      const result = await request<Payment>(
        kind === "reservation"
          ? `/api/admin/payments/by-reservation/${encodeURIComponent(id)}`
          : `/api/admin/payments/${encodeURIComponent(id)}`,
        { signal: abort.signal },
      );
      if (abort.signal.aborted || generation !== version.current) return;
      if (
        !result ||
        !isUuid(result.paymentRequestId || "") ||
        !isUuid(result.reservationId || "") ||
        (kind === "reservation"
          ? result.reservationId
          : result.paymentRequestId
        ).toLowerCase() !== id ||
        !Number.isSafeInteger(result.amountCents) ||
        result.amountCents < 0 ||
        ![
          "PENDING",
          "COMPLETED",
          "FAILED",
          "REFUND_REQUIRED",
          "REFUNDED",
          "EXPIRED",
        ].includes(result.status)
      )
        throw new Error(
          "Phản hồi tra cứu không khớp giao dịch. Vui lòng tra cứu lại.",
        );
      setPayment(result);
      setStale(false);
    } catch (error) {
      if (!abort.signal.aborted && generation === version.current)
        setError(messageOf(error));
    } finally {
      if (generation === version.current) {
        controller.current = null;
        setBusy(null);
      }
    }
  }
  const eligible =
    !!payment &&
    !stale &&
    !busy &&
    payment.provider === "VNPAY" &&
    ["COMPLETED", "REFUND_REQUIRED"].includes(payment.status) &&
    payment.amountCents > 0 &&
    !["CLAIMED", "SUBMITTING", "UNCONFIRMED", "CONFIRMED"].includes(
      payment.refundState || "",
    );
  async function refund() {
    if (!eligible || !payment || refundLock.current) return;
    const trimmed = reason.trim();
    if (!trimmed || trimmed.length > 500) {
      setError("Cần nhập lý do hoàn tiền (tối đa 500 ký tự).");
      return;
    }
    refundLock.current = true;
    setBusy("refund");
    setStale(true);
    setError("");
    try {
      const result = await post<Payment>(
        `/api/payment/requests/${encodeURIComponent(payment.paymentRequestId)}/refund`,
        { reason: trimmed },
      );
      const inFlight =
        result?.statusDetail === "REFUND_PROCESSING" ||
        ["CLAIMED", "SUBMITTING", "UNCONFIRMED"].includes(
          result?.refundState || "",
        );
      if (
        !result ||
        result.paymentRequestId !== payment.paymentRequestId ||
        result.reservationId !== payment.reservationId ||
        (result.status !== "REFUNDED" && !inFlight) ||
        result.amountCents !== payment.amountCents
      )
        throw new Error("Máy chủ chưa xác nhận hoàn tiền đúng giao dịch.");
      setPayment(result);
      setReason("");
      setNotice(
        result.status === "REFUNDED"
          ? "Máy chủ đã xác nhận hoàn tiền. Vé liên quan đang được cập nhật."
          : "Yêu cầu hoàn tiền đã được tiếp nhận và đang chờ VNPay xác nhận. Đừng gửi lại; hãy tra cứu lại sau.",
      );
    } catch (error) {
      setError(
        `${messageOf(error)} Hãy tra cứu lại trạng thái trước khi thử tiếp.`,
      );
    } finally {
      refundLock.current = false;
      setBusy(null);
    }
  }
  return (
    <>
      <Heading>Tra cứu & Hoàn tiền</Heading>
      <Card>
        <FilterOptions
          label="Loại mã tra cứu"
          value={kind}
          disabled={busy === "refund"}
          options={[
            ["reservation", "Mã đặt vé"],
            ["payment", "Mã thanh toán"],
          ]}
          onChange={(type) => edit("", type)}
        />
        <Field
          label={
            kind === "reservation"
              ? "Mã đặt vé (reservation ID)"
              : "Mã thanh toán (payment ID)"
          }
          value={query}
          editable={busy !== "refund"}
          onChangeText={(value) => edit(value)}
          autoCapitalize="none"
        />
        <Body muted>
          ADMIN có thể tra cứu giao dịch của mọi tài khoản, gồm VNPay, miễn phí
          và mock.
        </Body>
        <Button
          title="Tra cứu giao dịch"
          busy={busy === "lookup"}
          disabled={busy === "refund" || !isUuid(query)}
          onPress={lookup}
        />
      </Card>
      <Feedback message={error} />
      {!!notice && <Notice success>{notice}</Notice>}
      {payment && (
        <Card>
          <Badge>{payment.status}</Badge>
          <Heading>{money(payment.amountCents)}</Heading>
          <InfoRow label="Tổng thanh toán" value={money(payment.amountCents)} />
          <Body>Nhà cung cấp: {payment.provider}</Body>
          {!!payment.providerEnvironment && (
            <Body>Môi trường: {payment.providerEnvironment}</Body>
          )}
          {!!payment.reconciliationState && (
            <Body>Đối soát: {payment.reconciliationState}</Body>
          )}
          {!!payment.refundState && (
            <Body>Trạng thái hoàn tiền: {payment.refundState}</Body>
          )}
          <Body>Mã đặt vé: {payment.reservationId}</Body>
          <Body>Mã giao dịch: {payment.paymentRequestId}</Body>
          <Body muted>Tạo lúc: {dateTime(payment.createdAt)}</Body>
          {!!payment.completedAt && (
            <Body muted>Hoàn tất: {dateTime(payment.completedAt)}</Body>
          )}
          {!!payment.failureReason && <Body>{payment.failureReason}</Body>}
          <Field
            label="Lý do hoàn tiền (bắt buộc)"
            value={reason}
            onChangeText={setReason}
            maxLength={500}
            editable={eligible}
          />
          <ConfirmButton
            danger={false}
            key={payment.paymentRequestId}
            title="Hoàn tiền toàn bộ"
            disabled={!eligible || !reason.trim()}
            description={`Hoàn lại toàn bộ ${money(payment.amountCents)} cho đơn ${payment.reservationId}? Vé liên quan sẽ bị thu hồi.`}
            onConfirm={refund}
          />
        </Card>
      )}
      <FilterPanel title="Danh sách giao dịch">
        <AdminPaymentList onSelect={(id) => edit(id, "payment")} />
      </FilterPanel>
      <FilterPanel title="Hàng đợi xử lý tài chính">
        <FinancialCasesPanel />
      </FilterPanel>
    </>
  );
}
