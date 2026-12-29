import { expect, test, type Route } from "@playwright/test";
import { generateKeyPairSync, sign } from "node:crypto";
import {
  ClockState,
  jwkFingerprint,
  verifyQrWithBundle,
  verifyTrustBundle,
  type PublicRsaJwk,
  type TrustBundle,
} from "../src/lib/checkin-crypto";

const headers = {
  "access-control-allow-origin": "*",
  "access-control-allow-headers": "*",
  "access-control-allow-methods": "*",
};
const json = (route: Route, body: unknown, status = 200) =>
  route.fulfill({ status, json: body, headers });

const IDS = {
  event: "11111111-1111-4111-8111-111111111111",
  type: "22222222-2222-4222-8222-222222222222",
  ticketA: "33333333-3333-4333-8333-333333333333",
  ticketB: "44444444-4444-4444-8444-444444444444",
  reservation: "55555555-5555-4555-8555-555555555555",
  payment: "66666666-6666-4666-8666-666666666666",
  caseId: "77777777-7777-4777-8777-777777777777",
  device: "88888888-8888-4888-8888-888888888888",
  designation: "99999999-9999-4999-8999-999999999999",
};

const admin = {
  id: "admin-1",
  fullName: "Admin Audit",
  email: "admin@example.test",
  roles: ["ADMIN"],
  status: "ACTIVE",
  emailVerified: true,
};

const event = {
  eventId: IDS.event,
  name: "Deep Audit Festival",
  venue: "Hà Nội",
  category: "MUSIC",
  startsAt: "2099-12-20T12:00:00Z",
  endsAt: "2099-12-20T16:00:00Z",
  status: "PUBLISHED",
};

const bundleKeys = generateKeyPairSync("rsa", { modulusLength: 2048 });
const bundleJwk: PublicRsaJwk = {
  ...(bundleKeys.publicKey.export({ format: "jwk" }) as PublicRsaJwk),
  kid: "b-key-1",
  kty: "RSA",
};
const bundleFp = jwkFingerprint(bundleJwk);

const qrKeys = generateKeyPairSync("rsa", { modulusLength: 2048 });
const qrJwk: PublicRsaJwk = {
  ...(qrKeys.publicKey.export({ format: "jwk" }) as PublicRsaJwk),
  kid: "qr-key-1",
  kty: "RSA",
};

function signBundleJws(overrides: Partial<TrustBundle> = {}) {
  const nowMs = Date.now();
  const payload: TrustBundle = {
    designationId: IDS.designation,
    eventId: IDS.event,
    deviceId: IDS.device,
    authorityEpoch: 1,
    snapshotVersion: 1,
    notBefore: nowMs - 60_000,
    notAfter: nowMs + 30 * 60_000,
    qrKeys: [{ kid: "qr-key-1", status: "ACTIVE", jwk: qrJwk }],
    deniedTicketIds: [],
    ...overrides,
  };
  const header = Buffer.from(
    JSON.stringify({ alg: "RS256", kid: "b-key-1" }),
  ).toString("base64url");
  const body = Buffer.from(JSON.stringify(payload)).toString("base64url");
  const sig = sign(
    "RSA-SHA256",
    Buffer.from(`${header}.${body}`),
    bundleKeys.privateKey,
  ).toString("base64url");
  return `${header}.${body}.${sig}`;
}

function signQr(ticketId = IDS.ticketA) {
  const nowSec = Math.floor(Date.now() / 1000);
  const data = Buffer.from(
    JSON.stringify({
      tid: ticketId,
      eid: IDS.event,
      tt: IDS.type,
      vf: nowSec - 60,
      vu: nowSec + 3600,
      me: 2,
    }),
  ).toString("base64url");
  return `qr-key-1.${data}.${sign("RSA-SHA256", Buffer.from(data), qrKeys.privateKey).toString("base64url")}`;
}

test.beforeEach(async ({ page }) => {
  await page.addInitScript(() =>
    sessionStorage.setItem(
      "eventpass.tokens",
      JSON.stringify({ accessToken: "test-token" }),
    ),
  );
});

test("event detail enforces 10 physical-ticket hold cap for bundles and switches to waitlist by physical count", async ({
  page,
}) => {
  await page.route("**/api/**", (route) => {
    const req = route.request();
    if (req.method() === "OPTIONS") return route.fulfill({ status: 204, headers });
    const path = new URL(req.url()).pathname;
    if (path === "/api/user/me") return json(route, admin);
    if (path === `/api/event/${IDS.event}`) return json(route, event);
    if (path.endsWith("/views")) return route.fulfill({ status: 204, headers });
    if (path.endsWith("/ticket-types")) {
      return json(route, [
        {
          ticketTypeId: IDS.type,
          eventId: IDS.event,
          name: "Gói 4 vé còn nhiều",
          priceCents: 40000000,
          remaining: 20,
          quota: 20,
          bundleSize: 4,
          maxEntries: 1,
        },
        {
          ticketTypeId: IDS.ticketB,
          eventId: IDS.event,
          name: "Gói 4 vé sắp hết",
          priceCents: 40000000,
          remaining: 6,
          quota: 20,
          bundleSize: 4,
          maxEntries: 1,
        },
      ]);
    }
    if (path.endsWith("/quote")) {
      return json(route, { grossCents: 40000000, discountCents: 0, totalCents: 40000000 });
    }
    return json(route, { message: `Unhandled ${path}` }, 404);
  });

  await page.goto(`/events/${IDS.event}`);
  await expect(page.getByText("Tổng số vé vật lý: 4 vé")).toBeVisible();
  await expect(page.getByRole("button", { name: "Giữ vé", exact: true })).toBeEnabled();

  await page.getByRole("button", { name: "+", exact: true }).click();
  await expect(page.getByText("Tổng số vé vật lý: 8 vé")).toBeVisible();
  await expect(page.getByRole("button", { name: "Giữ vé", exact: true })).toBeEnabled();

  await page.getByRole("button", { name: "+", exact: true }).click();
  await expect(page.getByText("Tổng số vé vật lý: 12 vé")).toBeVisible();
  await expect(
    page.getByText("Mỗi tài khoản chỉ được giữ tối đa 10 vé chưa thanh toán cùng lúc."),
  ).toBeVisible();
  await expect(page.getByRole("button", { name: "Giữ vé", exact: true })).toBeDisabled();

  await page.getByRole("button", { name: "−", exact: true }).click();
  await page.getByRole("button", { name: /Gói 4 vé sắp hết/ }).click();
  await expect(
    page.getByRole("button", { name: "Tham gia danh sách chờ", exact: true }),
  ).toBeVisible();
});

test("admin payments supports list selection and financial cases acknowledge + disposition with evidence", async ({
  page,
}) => {
  let caseState = "OPEN";
  const dispositions: Array<{
    dispositionId: number;
    action: string;
    actor: string;
    reason?: string;
    occurredAt: string;
  }> = [];
  const calls: Array<{ path: string; body?: unknown }> = [];

  await page.route("**/api/**", (route) => {
    const req = route.request();
    if (req.method() === "OPTIONS") return route.fulfill({ status: 204, headers });
    const path = new URL(req.url()).pathname;
    if (path === "/api/user/me") return json(route, admin);
    if (path === "/api/user/admin/users") return json(route, { content: [admin], totalPages: 1, totalElements: 1 });
    if (path === "/api/admin/payments") {
      return json(route, {
        items: [
          {
            paymentRequestId: IDS.payment,
            reservationId: IDS.reservation,
            amountCents: 25000000,
            status: "REFUND_REQUIRED",
            provider: "VNPAY",
            providerEnvironment: "VNPAY_SANDBOX",
            reconciliationState: "AMBIGUOUS",
            createdAt: "2026-12-18T00:00:00Z",
          },
        ],
        page: 0,
        size: 10,
        total: 1,
      });
    }
    if (path === "/api/admin/payments/financial-cases") {
      return json(route, {
        items: [
          {
            caseId: IDS.caseId,
            paymentRequestId: IDS.payment,
            caseType: "REFUND_REQUIRED_OBLIGATION",
            state: caseState,
            severity: "HIGH",
            providerEnvironment: "VNPAY_SANDBOX",
            openedAt: "2026-12-18T00:00:00Z",
            overdue: true,
            summary: "Cần hoàn tiền thủ công cho đơn quá hạn",
          },
        ],
        page: 0,
        size: 20,
        total: 1,
      });
    }
    if (path === `/api/admin/payments/financial-cases/${IDS.caseId}` && req.method() === "GET") {
      return json(route, {
        financialCase: {
          caseId: IDS.caseId,
          paymentRequestId: IDS.payment,
          caseType: "REFUND_REQUIRED_OBLIGATION",
          state: caseState,
          severity: "HIGH",
          providerEnvironment: "VNPAY_SANDBOX",
          openedAt: "2026-12-18T00:00:00Z",
          overdue: true,
          summary: "Cần hoàn tiền thủ công cho đơn quá hạn",
        },
        dispositions,
      });
    }
    if (path === `/api/admin/payments/financial-cases/${IDS.caseId}/acknowledge`) {
      calls.push({ path });
      caseState = "ACKNOWLEDGED";
      return json(route, { financialCase: { caseId: IDS.caseId, state: caseState }, dispositions });
    }
    if (path === `/api/admin/payments/financial-cases/${IDS.caseId}/dispositions`) {
      const body = req.postDataJSON();
      calls.push({ path, body });
      caseState = "CLOSED";
      dispositions.push({
        dispositionId: 101,
        action: body.action,
        actor: admin.email,
        reason: body.reason,
        occurredAt: "2026-12-18T01:00:00Z",
      });
      return json(route, { financialCase: { caseId: IDS.caseId, state: caseState }, dispositions });
    }
    return json(route, { message: `Unhandled ${path}` }, 404);
  });

  await page.goto("/admin");
  await page.getByRole("button", { name: "Thanh toán", exact: true }).click();
  await page.getByRole("button", { name: "Danh sách giao dịch", exact: true }).click();
  await expect(page.getByText(`Mã: ${IDS.payment}`)).toBeVisible();
  await page.getByRole("button", { name: "Chọn giao dịch", exact: true }).click();
  await expect(page.getByLabel("Mã thanh toán (payment ID)")).toHaveValue(IDS.payment);

  await page.getByRole("button", { name: "Hàng đợi xử lý tài chính", exact: true }).click();
  await expect(page.getByText("Cần hoàn tiền thủ công cho đơn quá hạn")).toBeVisible();
  await page.getByRole("button", { name: "Xem chi tiết case", exact: true }).click();
  await page.getByRole("button", { name: "Tiếp nhận case", exact: true }).click();
  await expect(page.getByText("Đã tiếp nhận case.")).toBeVisible();

  await page.getByRole("button", { name: "Ghi nhận hoàn tiền ngoài", exact: true }).click();
  await page.getByLabel("Lý do xử lý (bắt buộc)").fill("Đã chuyển khoản hoàn tiền ngoài cổng");
  await page.getByLabel("Loại bằng chứng").fill("BANK_RECEIPT");
  await page.getByLabel("Mã tham chiếu bằng chứng").fill("FT-20261218-01");
  await page.getByRole("button", { name: "Lưu quyết định xử lý", exact: true }).click();
  await expect(page.getByText("Đã ghi nhận xử lý case.")).toBeVisible();

  expect(calls).toEqual([
    { path: `/api/admin/payments/financial-cases/${IDS.caseId}/acknowledge` },
    {
      path: `/api/admin/payments/financial-cases/${IDS.caseId}/dispositions`,
      body: {
        action: "EXTERNAL_REFUND_RECORDED",
        reason: "Đã chuyển khoản hoàn tiền ngoài cổng",
        evidenceType: "BANK_RECEIPT",
        evidenceReference: "FT-20261218-01",
      },
    },
  ]);
});

test("admin devices offline authority uses exact backend DTOs (epoch, fingerprint, snapshot)", async ({
  page,
}) => {
  await page.route("**/api/**", (route) => {
    const req = route.request();
    if (req.method() === "OPTIONS") return route.fulfill({ status: 204, headers });
    const path = new URL(req.url()).pathname;
    if (path === "/api/user/me") return json(route, admin);
    if (path === "/api/user/admin/users") return json(route, { content: [admin], totalPages: 1, totalElements: 1 });
    if (path === "/api/checkin/devices") return json(route, []);
    if (path === "/api/manage/events") return json(route, [event]);
    if (path === "/api/checkin/offline/designations" && req.method() === "POST") {
      return json(
        route,
        {
          designationId: IDS.designation,
          eventId: IDS.event,
          deviceId: IDS.device,
          epoch: 2,
          state: "GRANTED",
          resolution: "UNRESOLVED",
        },
        201,
      );
    }
    if (path === `/api/checkin/offline/designations/${IDS.designation}/activate`) {
      return json(route, {
        snapshot: { snapshotId: IDS.type, version: 1, deniedCount: 4, denyDigest: "abc123digest" },
        pinnedBundleKeys: [
          { kid: "b-key-1", fingerprint: bundleFp, current: true, jwk: bundleJwk },
        ],
      });
    }
    if (path === `/api/checkin/offline/designations/${IDS.designation}/close`) {
      expect(req.postDataJSON()).toEqual({ evidenceKind: "E2", evidenceRef: "CLOSE-REF-1" });
      return json(route, {
        designationId: IDS.designation,
        eventId: IDS.event,
        deviceId: IDS.device,
        epoch: 2,
        state: "CLOSED",
        resolution: "CESSATION",
      });
    }
    return json(route, { message: `Unhandled ${path}` }, 404);
  });

  await page.goto("/admin");
  await page.getByRole("button", { name: "Thiết bị", exact: true }).click();
  await page.getByRole("button", { name: "Ủy quyền soát vé ngoại tuyến", exact: true }).click();
  await page.getByLabel("Mã sự kiện (UUID)").fill(IDS.event);
  await page.getByLabel("Mã thiết bị (UUID)").fill(IDS.device);
  await page.getByRole("button", { name: "Ủy quyền thiết bị ngoại tuyến", exact: true }).click();
  await expect(page.getByText("Epoch: 2", { exact: true })).toBeVisible();

  await page.getByRole("button", { name: "Kích hoạt ủy quyền & lấy khóa ghim", exact: true }).click();
  await expect(page.getByText("Snapshot v1", { exact: true })).toBeVisible();
  await expect(page.getByText("Vé trong danh sách chặn: 4", { exact: true })).toBeVisible();
  await expect(page.getByText(`SHA-256: ${bundleFp}`, { exact: true })).toBeVisible();

  await page.getByRole("button", { name: "E2 (Bằng chứng ngoại lệ / khôi phục)", exact: true }).click();
  await page.getByLabel("Mã tham chiếu bằng chứng đóng (evidenceRef)").fill("CLOSE-REF-1");
  await page.getByRole("button", { name: "Đóng ủy quyền ngoại tuyến", exact: true }).click();
  await page.getByRole("button", { name: "Xác nhận đóng ủy quyền ngoại tuyến", exact: true }).click();
  await expect(page.getByText("Kết quả đóng: CESSATION", { exact: true })).toBeVisible();
});

test("Batch-08 mobile check-in rejects bad fingerprint, preserves exact clientCheckinAt on fallback, and keeps BLOCKED queue on 403 revocation", async ({
  page,
}) => {
  const onlineBodies: Array<{ idempotencyKey: string; clientCheckinAt: string }> = [];
  const syncBodies: Array<{ items: Array<{ idempotencyKey: string; clientCheckinAt: string }> }> = [];

  await page.route("**/api/checkin**", (route) => {
    const req = route.request();
    if (req.method() === "OPTIONS") return route.fulfill({ status: 204, headers });
    const path = new URL(req.url()).pathname;
    if (path === "/api/checkin") {
      onlineBodies.push(req.postDataJSON());
      return json(route, { message: "503 transient" }, 503);
    }
    if (path.endsWith("/authority")) {
      return json(route, {
        authority: { designationId: IDS.designation, eventId: IDS.event, epoch: 1, state: "ACTIVE" },
      });
    }
    if (path.endsWith("/lease")) {
      return json(route, {
        state: "ACTIVE",
        epoch: 1,
        leaseGranted: true,
        serverTime: new Date().toISOString(),
        leaseNotAfter: new Date(Date.now() + 30 * 60_000).toISOString(),
      });
    }
    if (path.endsWith("/bundle")) {
      return json(route, { bundle: signBundleJws(), snapshotVersion: 1 });
    }
    if (path.endsWith("/sync")) {
      syncBodies.push(req.postDataJSON());
      return json(route, { code: "AUTHORITY_REVOKED", message: "Authority revoked" }, 403);
    }
    return json(route, { message: `Unhandled ${path}` }, 404);
  });

  await page.goto("/checkin");
  await page.getByRole("button", { name: "Cài đặt thiết bị", exact: true }).click();
  await page.getByRole("button", { name: "Tự đồng bộ: Bật", exact: true }).click();
  await page.getByLabel("Khóa thiết bị", { exact: true }).fill("dev-revoked");
  await page.getByLabel("Khóa công khai ghim (JWK JSON)", { exact: true }).fill(JSON.stringify(bundleJwk));
  await page.getByLabel("Dấu vân tay SHA-256 của khóa ghim", { exact: true }).fill("0000badfingerprint");
  await page.getByRole("button", { name: "Chuẩn bị ngoại tuyến", exact: true }).click();
  await expect(page.getByText("Không thể chuẩn bị ngoại tuyến: FINGERPRINT_MISMATCH.")).toBeVisible();

  await page.getByLabel("Dấu vân tay SHA-256 của khóa ghim", { exact: true }).fill(bundleFp);
  await page.getByRole("button", { name: "Chuẩn bị ngoại tuyến", exact: true }).click();
  await expect(page.getByText("SẴN SÀNG NGOẠI TUYẾN", { exact: true })).toBeVisible();

  await page.getByLabel("Nội dung mã QR").fill(signQr());
  await page.getByRole("button", { name: "Kiểm tra vé", exact: true }).click();
  await expect(
    page.getByText("CHO VÀO TẠM THỜI (CHƯA XÁC NHẬN MÁY CHỦ)", { exact: true }),
  ).toBeVisible();
  expect(onlineBodies).toHaveLength(1);

  await page.getByRole("button", { name: "Đồng bộ lượt quét", exact: true }).click();
  await expect(page.getByText("BỊ CHẶN CẦN ĐỐI SOÁT: 1", { exact: true })).toBeVisible();
  await expect(page.getByText("ĐÃ CHẤM DỨT QUYỀN NGOẠI TUYẾN", { exact: true })).toBeVisible();
  expect(syncBodies).toHaveLength(1);
  expect(syncBodies[0].items[0].idempotencyKey).toBe(onlineBodies[0].idempotencyKey);
  expect(syncBodies[0].items[0].clientCheckinAt).toBe(onlineBodies[0].clientCheckinAt);
});

test("manage event tickets respects canVoid=false and payment-result supports reservationId fallback", async ({
  page,
}) => {
  await page.route("**/api/**", (route) => {
    const req = route.request();
    if (req.method() === "OPTIONS") return route.fulfill({ status: 204, headers });
    const path = new URL(req.url()).pathname;
    if (path === "/api/user/me") return json(route, admin);
    if (path === `/api/event/${IDS.event}`) return json(route, event);
    if (path.endsWith("/report")) {
      return json(route, {
        generatedAt: "2026-12-18T00:00:00Z",
        ticketTypes: [],
        totals: { ticketsIssued: 2, checkedIn: 0, noShow: 2, netRevenueCents: 0, collectedCents: 0, refundedCents: 0 },
      });
    }
    if (path === `/api/event/${IDS.event}/tickets`) {
      return json(route, {
        content: [
          { ticketId: IDS.ticketA, eventId: IDS.event, ticketTypeId: IDS.type, reservationId: IDS.reservation, holderName: "Blocked Void", holderEmail: "a@test.com", status: "ISSUED", canVoid: false, priceCents: 0, validFrom: event.startsAt, validUntil: event.endsAt },
          { ticketId: IDS.ticketB, eventId: IDS.event, ticketTypeId: IDS.type, reservationId: IDS.reservation, holderName: "Allowed Void", holderEmail: "b@test.com", status: "ISSUED", canVoid: true, priceCents: 0, validFrom: event.startsAt, validUntil: event.endsAt },
        ],
        totalPages: 1,
        totalElements: 2,
      });
    }
    if (
      path === `/api/admin/payments/by-reservation/${IDS.reservation}` ||
      path === `/api/payment/requests/by-reservation/${IDS.reservation}`
    ) {
      return json(route, { message: "Not found" }, 404);
    }
    if (path === "/api/my/tickets") {
      return json(route, {
        content: [{ ticketId: IDS.ticketA, eventId: IDS.event, ticketTypeId: IDS.type, reservationId: IDS.reservation, holderName: "Buyer", holderEmail: "a@test.com", status: "ISSUED", priceCents: 0, validFrom: event.startsAt, validUntil: event.endsAt }],
        totalPages: 1,
        totalElements: 1,
      });
    }
    return json(route, { message: `Unhandled ${path}` }, 404);
  });

  await page.goto(`/manage/${IDS.event}?tab=tickets`);
  await expect(page.getByText("Blocked Void", { exact: true })).toBeVisible();
  await expect(page.getByText("Allowed Void", { exact: true })).toBeVisible();
  await expect(page.getByRole("button", { name: "Vô hiệu hóa vé", exact: true })).toHaveCount(1);

  await page.goto(`/payment-result?reservationId=${IDS.reservation}`);
  await expect(page.getByText("Thanh toán thành công", { exact: true })).toBeVisible();
});

test("MOB-C1: VNPay checkout keeps redirect button when backend marks detail.canPay=false and replays fresh URL on reopen", async ({
  page,
}) => {
  let paymentCreated = false;
  let createCalls = 0;
  await page.route("**/api/**", (route) => {
    const req = route.request();
    if (req.method() === "OPTIONS") return route.fulfill({ status: 204, headers });
    const path = new URL(req.url()).pathname;
    if (path === "/api/user/me") return json(route, admin);
    if (path === "/api/my/tickets") {
      return json(route, {
        content: [
          {
            ticketId: IDS.ticketA,
            eventId: IDS.event,
            ticketTypeId: IDS.type,
            reservationId: IDS.reservation,
            holderName: "Buyer VNPay",
            holderEmail: admin.email,
            status: "RESERVED",
            priceCents: 25000000,
            reservationExpiresAt: "2099-12-20T12:00:00Z",
            validFrom: event.startsAt,
            validUntil: event.endsAt,
          },
        ],
        totalPages: 1,
        totalElements: 1,
      });
    }
    if (path === `/api/reservations/${IDS.reservation}`) {
      return json(route, {
        reservationId: IDS.reservation,
        eventId: IDS.event,
        ticketTypeId: IDS.type,
        status: paymentCreated ? "PAYMENT_PENDING" : "HELD",
        physicalTicketCount: 1,
        quantity: 1,
        totalCents: 25000000,
        expiresAt: "2099-12-20T12:00:00Z",
        serverTime: new Date().toISOString(),
        paymentStatus: paymentCreated ? "PENDING" : null,
        canCancel: !paymentCreated,
        canPay: !paymentCreated,
      });
    }
    if (path === "/api/payment/capabilities") {
      return json(route, {
        methods: [{ code: "VNPAY", environment: "VNPAY_SANDBOX" }],
      });
    }
    if (
      path === `/api/admin/payments/by-reservation/${IDS.reservation}` ||
      path === `/api/payment/requests/by-reservation/${IDS.reservation}`
    ) {
      if (!paymentCreated) return json(route, { message: "Not found" }, 404);
      // Real backend never persists paymentUrl in DB
      return json(route, {
        paymentRequestId: IDS.payment,
        reservationId: IDS.reservation,
        amountCents: 25000000,
        status: "PENDING",
        statusDetail: "AWAITING_PAYMENT",
        provider: "VNPAY",
        txnRef: "EH-VNPAY-1",
        paymentUrl: null,
        createdAt: "2026-12-18T00:00:00Z",
      });
    }
    if (path === "/api/payment/requests" && req.method() === "POST") {
      paymentCreated = true;
      createCalls += 1;
      return json(route, {
        paymentRequestId: IDS.payment,
        reservationId: IDS.reservation,
        amountCents: 25000000,
        status: "PENDING",
        statusDetail: "AWAITING_PAYMENT",
        provider: "VNPAY",
        txnRef: "EH-VNPAY-1",
        paymentUrl: `https://sandbox.vnpayment.vn/paymentv2/vpcpay.html?call=${createCalls}`,
        createdAt: "2026-12-18T00:00:00Z",
      });
    }
    if (path === "/api/payment/vnpay/sync/EH-VNPAY-1") {
      return json(route, {
        paymentRequestId: IDS.payment,
        reservationId: IDS.reservation,
        amountCents: 25000000,
        status: "PENDING",
        statusDetail: "AWAITING_PAYMENT",
        provider: "VNPAY",
        txnRef: "EH-VNPAY-1",
        paymentUrl: null,
        createdAt: "2026-12-18T00:00:00Z",
      });
    }
    return json(route, { message: `Unhandled ${path}` }, 404);
  });

  await page.goto(`/checkout/${IDS.reservation}`);
  await page.getByRole("button", { name: "Xác nhận thanh toán", exact: true }).click();
  await expect(
    page.getByRole("button", { name: "Mở cổng thanh toán VNPay", exact: true }),
  ).toBeVisible();

  // Reopen checkout page where GET /by-reservation returns paymentUrl: null and detail.canPay: false
  await page.reload();
  await expect(
    page.getByRole("button", { name: "Mở cổng thanh toán VNPay", exact: true }),
  ).toBeVisible();
});

test("MOB-H2 & MOB-M7: handles unverified-email 403 on checkout/tickets and renders embedded ticket.event on 404", async ({
  page,
}) => {
  let verified = false;
  let resendCalls = 0;
  await page.route("**/api/**", (route) => {
    const req = route.request();
    if (req.method() === "OPTIONS") return route.fulfill({ status: 204, headers });
    const path = new URL(req.url()).pathname;
    if (path === "/api/user/me") {
      return json(route, { ...admin, roles: ["USER"], emailVerified: verified });
    }
    if (path === "/api/user/email/verify/resend" && req.method() === "POST") {
      resendCalls += 1;
      return route.fulfill({ status: 204, headers });
    }
    if (path === "/api/my/tickets") {
      if (!verified) {
        return json(route, { message: "Email address must be verified" }, 403);
      }
      return json(route, { content: [], totalPages: 1, totalElements: 0 });
    }
    if (path === `/api/reservations/${IDS.reservation}`) {
      return json(route, {
        reservationId: IDS.reservation,
        eventId: IDS.event,
        ticketTypeId: IDS.type,
        status: "HELD",
        physicalTicketCount: 2,
        quantity: 2,
        totalCents: 50000000,
        expiresAt: "2099-12-20T12:00:00Z",
        serverTime: new Date().toISOString(),
        paymentStatus: null,
        canCancel: true,
        canPay: true,
      });
    }
    if (
      path === `/api/admin/payments/by-reservation/${IDS.reservation}` ||
      path === `/api/payment/requests/by-reservation/${IDS.reservation}`
    ) {
      return json(route, { message: "Not found" }, 404);
    }
    if (path === "/api/payment/capabilities") {
      return json(route, { methods: [{ code: "MOCK" }] });
    }
    if (path === `/api/ticket/${IDS.ticketA}`) {
      if (!verified) {
        return json(route, { message: "Email address must be verified" }, 403);
      }
      return json(route, {
        ticketId: IDS.ticketA,
        eventId: IDS.event,
        ticketTypeId: IDS.type,
        reservationId: IDS.reservation,
        holderName: "Ended Event Holder",
        holderEmail: admin.email,
        status: "ISSUED",
        canDisplayQr: false,
        canResend: false,
        canTransfer: false,
        unavailableReasonCode: "EVENT_CANCELLED",
        priceCents: 25000000,
        validFrom: event.startsAt,
        validUntil: event.endsAt,
        event: {
          eventId: IDS.event,
          name: "Sự kiện đã hủy (embedded)",
          venue: "Nhà hát Lớn",
          startsAt: event.startsAt,
          status: "CANCELLED",
        },
      });
    }
    if (path === `/api/event/${IDS.event}`) {
      return json(route, { message: "Event not public" }, 404);
    }
    return json(route, { message: `Unhandled ${path}` }, 404);
  });

  // Checkout survives 403 from /api/my/tickets and displays reservation detail + verify prompt
  await page.goto(`/checkout/${IDS.reservation}`);
  await expect(page.getByText("Cần xác minh email", { exact: true })).toBeVisible();
  await expect(page.getByText("Thông tin đặt chỗ", { exact: true })).toBeVisible();

  // Tickets tab shows verify-email gate and resend button
  await page.goto("/tickets");
  await expect(page.getByText("Cần xác minh email", { exact: true })).toBeVisible();
  await page.getByRole("button", { name: "Gửi lại email xác minh", exact: true }).click();
  await expect.poll(() => resendCalls).toBe(1);

  // Ticket detail shows verify-email gate while unverified, then embedded event once verified
  await page.goto(`/tickets/${IDS.ticketA}`);
  await expect(page.getByText("Cần xác minh email", { exact: true })).toBeVisible();
  verified = true;
  await page.getByRole("button", { name: "Tôi đã xác minh", exact: true }).click();
  await expect(page.getByText("Sự kiện đã hủy (embedded)", { exact: true })).toBeVisible();
  await expect(page.getByText("Nhà hát Lớn", { exact: true })).toBeVisible();
});

test("MOB-H3: admin payments allows refunding REFUND_REQUIRED and accepts statusDetail=REFUND_PROCESSING", async ({
  page,
}) => {
  let refundCalls = 0;
  await page.route("**/api/**", (route) => {
    const req = route.request();
    if (req.method() === "OPTIONS") return route.fulfill({ status: 204, headers });
    const path = new URL(req.url()).pathname;
    if (path === "/api/user/me") return json(route, admin);
    if (path === "/api/admin/payments") {
      return json(route, { items: [], total: 0, page: 0, size: 20 });
    }
    if (
      path === `/api/admin/payments/by-reservation/${IDS.reservation}` ||
      path === `/api/payment/requests/by-reservation/${IDS.reservation}`
    ) {
      return json(route, {
        paymentRequestId: IDS.payment,
        reservationId: IDS.reservation,
        amountCents: 25000000,
        status: "REFUND_REQUIRED",
        statusDetail: "REFUND_PENDING",
        provider: "VNPAY",
        txnRef: "TXN-REFUND-REQ",
        createdAt: "2026-12-18T00:00:00Z",
      });
    }
    if (path === `/api/payment/requests/${IDS.payment}/refund` && req.method() === "POST") {
      refundCalls += 1;
      return json(route, {
        paymentRequestId: IDS.payment,
        reservationId: IDS.reservation,
        amountCents: 25000000,
        status: "REFUND_REQUIRED",
        statusDetail: "REFUND_PROCESSING",
        provider: "VNPAY",
        txnRef: "TXN-REFUND-REQ",
        createdAt: "2026-12-18T00:00:00Z",
      });
    }
    return json(route, { message: `Unhandled ${path}` }, 404);
  });

  await page.goto("/admin");
  await page.getByText("Thanh toán", { exact: true }).click();
  await page.getByLabel("Mã đặt vé (reservation ID)").fill(IDS.reservation);
  await page.getByRole("button", { name: "Tra cứu giao dịch", exact: true }).click();
  await expect(page.getByText("REFUND_REQUIRED", { exact: true })).toBeVisible();
  await page.getByLabel("Lý do hoàn tiền (bắt buộc)").fill("Khách thanh toán nhưng hết vé");
  await page.getByRole("button", { name: "Hoàn tiền toàn bộ", exact: true }).click();
  await page.getByRole("button", { name: "Xác nhận hoàn tiền toàn bộ", exact: true }).click();
  await expect.poll(() => refundCalls).toBe(1);
  await expect(
    page.getByText(/Yêu cầu hoàn tiền đã được tiếp nhận và đang chờ VNPay xác nhận/),
  ).toBeVisible();
});

test("MOB-H4 & MOB-M8: offline sync handles RETRY honesty, manual force retry, and HTTP 200 authority REVOKED", async ({
  page,
}) => {
  let syncCalls = 0;
  await page.route("**/api/**", (route) => {
    const req = route.request();
    if (req.method() === "OPTIONS") return route.fulfill({ status: 204, headers });
    const path = new URL(req.url()).pathname;
    if (path === "/api/user/me") return json(route, admin);
    if (path === "/api/checkin/offline/authority") {
      return json(route, {
        authority: {
          designationId: IDS.designation,
          eventId: IDS.event,
          deviceId: IDS.device,
          epoch: 1,
          state: "ACTIVE",
        },
      });
    }
    if (path === "/api/checkin/offline/lease") {
      return json(route, {
        state: "ACTIVE",
        epoch: 1,
        leaseNotAfter: new Date(Date.now() + 900_000).toISOString(),
        serverTime: new Date().toISOString(),
        leaseGranted: true,
      });
    }
    if (path === "/api/checkin/offline/bundle") {
      return json(route, { bundle: signBundleJws(), snapshotVersion: 1 });
    }
    if (path === "/api/checkin/offline/sync") {
      syncCalls += 1;
      const body = req.postDataJSON() as { items: { idempotencyKey: string; seq: number }[] };
      if (syncCalls === 1) {
        return json(route, {
          batchId: "b-1",
          serverReceivedAt: new Date().toISOString(),
          authority: { state: "ACTIVE", epoch: 1 },
          items: body.items.map((i) => ({
            idempotencyKey: i.idempotencyKey,
            seq: i.seq,
            status: "RETRY",
            error: "TEMPORARY_FAILURE",
          })),
        });
      }
      return json(route, {
        batchId: "b-2",
        serverReceivedAt: new Date().toISOString(),
        authority: { state: "REVOKED", epoch: 1 },
        items: body.items.map((i) => ({
          idempotencyKey: i.idempotencyKey,
          seq: i.seq,
          status: "ACKED",
          outcome: "ACCEPTED",
        })),
      });
    }
    return json(route, { message: `Unhandled ${path}` }, 404);
  });

  await page.goto("/checkin");
  await page.getByRole("button", { name: "Cài đặt thiết bị", exact: true }).click();
  await page.getByRole("button", { name: "Tự đồng bộ: Bật", exact: true }).click();
  await page.getByLabel("Khóa thiết bị", { exact: true }).fill("device-key-retry-revoke");
  await page.getByLabel("Khóa công khai ghim (JWK JSON)", { exact: true }).fill(JSON.stringify(bundleJwk));
  await page.getByLabel("Dấu vân tay SHA-256 của khóa ghim", { exact: true }).fill(bundleFp);
  await page.getByRole("button", { name: "Chuẩn bị ngoại tuyến", exact: true }).click();
  await expect(page.getByText("SẴN SÀNG NGOẠI TUYẾN", { exact: true })).toBeVisible();
  await page.getByRole("button", { name: "Chế độ quét ngoại tuyến: Tắt", exact: true }).click();
  await page.getByLabel("Nội dung mã QR").fill(signQr());
  await page.getByRole("button", { name: "Kiểm tra vé", exact: true }).click();
  await expect(page.getByText("CHỜ ĐỒNG BỘ: 1", { exact: true })).toBeVisible();

  // First sync gets RETRY: must NOT show "Đã đồng bộ 0 lượt quét."
  await page.getByRole("button", { name: "Đồng bộ lượt quét", exact: true }).click();
  await expect(page.getByText(/Chưa đồng bộ được 1 lượt quét.*TEMPORARY_FAILURE/)).toBeVisible();
  await expect(page.getByText("Đã đồng bộ 0 lượt quét.", { exact: true })).toHaveCount(0);

  // Manual second click immediately bypasses backoff and receives HTTP 200 + authority REVOKED
  await page.getByRole("button", { name: "Đồng bộ lượt quét", exact: true }).click();
  await expect.poll(() => syncCalls).toBe(2);
  await expect(page.getByText("ĐÃ CHẤM DỨT QUYỀN NGOẠI TUYẾN", { exact: true })).toBeVisible();
});

test("MOB-M5: wrong RSA key reports BAD_SIGNATURE / INVALID_SIGNATURE instead of MALFORMED", () => {
  const wrongKeys = generateKeyPairSync("rsa", { modulusLength: 2048 });
  const clock = { state: ClockState.CALIBRATED, estimateMs: Date.now(), uncertaintyMs: 0 };
  const header = Buffer.from(JSON.stringify({ alg: "RS256", kid: "b-key-1" })).toString("base64url");
  const body = Buffer.from(JSON.stringify({ designationId: IDS.designation, eventId: IDS.event })).toString("base64url");
  const wrongBundleSig = sign("RSA-SHA256", Buffer.from(`${header}.${body}`), wrongKeys.privateKey).toString("base64url");
  const bundleResult = verifyTrustBundle(
    `${header}.${body}.${wrongBundleSig}`,
    [{ kid: "b-key-1", jwk: bundleJwk, fingerprint: bundleFp }],
    { clock, eventId: IDS.event },
  );
  expect(bundleResult.ok).toBe(false);
  if (!bundleResult.ok) expect(bundleResult.reason).toBe("BAD_SIGNATURE");

  const validBundle = verifyTrustBundle(
    signBundleJws(),
    [{ kid: "b-key-1", jwk: bundleJwk, fingerprint: bundleFp }],
    { clock, eventId: IDS.event },
  );
  expect(validBundle.ok).toBe(true);
  if (!validBundle.ok) throw new Error("Expected valid bundle");
  const qrPayloadData = Buffer.from(
    JSON.stringify({ tid: IDS.ticketA, eid: IDS.event, tt: IDS.type, vf: 0, vu: 4_000_000_000, me: 1 }),
  ).toString("base64url");
  const wrongQrSig = sign("RSA-SHA256", Buffer.from(qrPayloadData), wrongKeys.privateKey).toString("base64url");
  const qrResult = verifyQrWithBundle(`qr-key-1.${qrPayloadData}.${wrongQrSig}`, validBundle.bundle);
  expect(qrResult.verdict).toBe("INVALID_SIGNATURE");
});

test("MOB-M6: logout with expired access token revokes rotated refresh token instead of stale token", async ({
  page,
}) => {
  const logoutPayloads: { auth: string | undefined; refreshToken: string }[] = [];
  await page.addInitScript(() =>
    sessionStorage.setItem(
      "eventpass.tokens",
      JSON.stringify({ accessToken: "expired-access", refreshToken: "refresh-R1" }),
    ),
  );
  let meCalls = 0;
  await page.route("**/api/**", (route) => {
    const req = route.request();
    if (req.method() === "OPTIONS") return route.fulfill({ status: 204, headers });
    const path = new URL(req.url()).pathname;
    if (path === "/api/user/me") {
      meCalls += 1;
      return json(route, admin);
    }
    if (path === "/api/user/logout" && req.method() === "POST") {
      const body = req.postDataJSON() as { refreshToken: string };
      const auth = req.headers()["authorization"];
      logoutPayloads.push({ auth, refreshToken: body.refreshToken });
      if (auth === "Bearer expired-access") {
        return json(route, { message: "Expired" }, 401);
      }
      return route.fulfill({ status: 204, headers });
    }
    if (path === "/api/user/refresh" && req.method() === "POST") {
      return json(route, { accessToken: "fresh-access", refreshToken: "refresh-R2" });
    }
    return json(route, { message: `Unhandled ${path}` }, 404);
  });

  await page.goto("/profile");
  await expect.poll(() => meCalls).toBeGreaterThan(0);
  await page.getByRole("button", { name: "Đăng xuất", exact: true }).click();
  await expect.poll(() => logoutPayloads.length).toBe(2);
  expect(logoutPayloads[0]).toEqual({ auth: "Bearer expired-access", refreshToken: "refresh-R1" });
  expect(logoutPayloads[1]).toEqual({ auth: "Bearer fresh-access", refreshToken: "refresh-R2" });
});
