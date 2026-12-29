import { expect, test, type Page } from "@playwright/test";
import { generateKeyPairSync, sign } from "node:crypto";
import {
  ClockState,
  Decision,
  decideProvisional,
  jwkFingerprint,
  parsePins,
  verifyQrWithBundle,
  verifyTrustBundle,
  type PublicRsaJwk,
  type TrustBundle,
} from "../src/lib/checkin-crypto";
const nativeTextErrorsByPage = new WeakMap<Page, string[]>();

const eventId = "11111111-1111-4111-8111-111111111111";
const typeId = "22222222-2222-4222-8222-222222222222";
const ticketId = "33333333-3333-4333-8333-333333333333";
const event = {
  eventId,
  name: "EventPass Live",
  venue: "Nhà hát Thành phố",
  startsAt: "2026-12-20T12:00:00Z",
  endsAt: "2026-12-20T16:00:00Z",
  status: "PUBLISHED",
  description: "Đêm nhạc kết nối những trải nghiệm.",
};
const profile = {
  id: "buyer",
  fullName: "Người mua thử",
  email: "buyer@example.com",
  roles: ["USER"],
  emailVerified: true,
  status: "ACTIVE",
};
const ticket = {
  ticketId,
  eventId,
  ticketTypeId: typeId,
  holderName: profile.fullName,
  holderEmail: profile.email,
  status: "ISSUED",
  qrPayload: "signed-ticket-payload",
  priceCents: 25000000,
  validFrom: event.startsAt,
  validUntil: event.endsAt,
};
const reservationId = "44444444-4444-4444-8444-444444444444";
const payment = {
  paymentRequestId: "55555555-5555-4555-8555-555555555555",
  reservationId,
  amountCents: 25000000,
  status: "PENDING",
  provider: "VNPAY",
  txnRef: "test-transaction",
  paymentUrl: "https://sandbox.vnpayment.vn/paymentv2/vpcpay.html?test=1",
  createdAt: "2026-11-01T00:00:00Z",
};

async function mockReserved(page: Page) {
  await page.route("**/api/my/tickets?**", (route) =>
    route.fulfill({
      json: {
        content: [
          {
            ...ticket,
            reservationId,
            status: "RESERVED",
            reservationExpiresAt: new Date(Date.now() + 600000).toISOString(),
          },
        ],
        totalPages: 1,
        totalElements: 1,
      },
      headers: { "access-control-allow-origin": "*" },
    }),
  );
}

test("checkout creates a payment, keeps pending distinct, and verifies completion", async ({
  page,
}) => {
  await login(page);
  await mockReserved(page);
  let created = false;
  await page.route("**/api/payment/**", (route) => {
    if (route.request().method() === "OPTIONS") return route.fallback();
    const path = new URL(route.request().url()).pathname;
    if (path === "/api/payment/requests") {
      expect(route.request().postDataJSON()).toEqual({ reservationId });
      created = true;
    }
    const sync = path.includes("/sync/");
    return route.fulfill({
      status: !created && !sync ? 404 : 200,
      json:
        !created && !sync
          ? { message: "Not found" }
          : { ...payment, status: sync ? "COMPLETED" : "PENDING" },
      headers: { "access-control-allow-origin": "*" },
    });
  });
  await page.goto(`/checkout/${reservationId}`);
  await page
    .getByRole("button", { name: "Xác nhận thanh toán", exact: true })
    .click();
  await expect(
    page.getByText("Đang chờ thanh toán", { exact: true }),
  ).toBeVisible();
  await expect(
    page.getByText("Thanh toán thành công", { exact: true }),
  ).toHaveCount(0);
  await expect(
    page.getByRole("button", { name: "Mở cổng thanh toán VNPay", exact: true }),
  ).toBeVisible();
  await page
    .getByRole("button", {
      name: "Kiểm tra trạng thái thanh toán",
      exact: true,
    })
    .click();
  await expect(
    page.getByText("Thanh toán thành công", { exact: true }),
  ).toBeVisible();
  expect(
    await page.evaluate(
      () => document.documentElement.scrollWidth <= innerWidth,
    ),
  ).toBe(true);
});

test("free and mock completion uses the server amount without a forced outcome", async ({
  page,
}) => {
  await login(page);
  await mockReserved(page);
  await page.route("**/api/payment/**", (route) => {
    if (route.request().method() === "OPTIONS") return route.fallback();
    const create = route.request().method() === "POST";
    if (create)
      expect(route.request().postDataJSON()).toEqual({ reservationId });
    return route.fulfill({
      status: create ? 201 : 404,
      json: create
        ? {
            ...payment,
            provider: "MOCK",
            status: "COMPLETED",
            amountCents: 0,
            txnRef: null,
            paymentUrl: null,
          }
        : { message: "Not found" },
      headers: { "access-control-allow-origin": "*" },
    });
  });
  await page.goto(`/checkout/${reservationId}`);
  await page
    .getByRole("button", { name: "Xác nhận thanh toán", exact: true })
    .click();
  await expect(
    page.getByText("Thanh toán thành công", { exact: true }),
  ).toBeVisible();
  await expect(
    page.getByText("Tổng thanh toán: 0", { exact: false }),
  ).toBeVisible();
});

test("callback success code cannot override a pending or failed backend verdict", async ({
  page,
}) => {
  await login(page);
  let status = "PENDING";
  await page.route("**/api/payment/vnpay/sync/**", (route) => {
    if (route.request().method() === "OPTIONS") return route.fallback();
    return route.fulfill({
      json: { ...payment, status },
      headers: { "access-control-allow-origin": "*" },
    });
  });
  await page.goto(
    "/payment-result?vnp_TxnRef=test-transaction&vnp_ResponseCode=00",
  );
  await expect(
    page.getByText("Đang chờ xác nhận", { exact: true }),
  ).toBeVisible();
  await expect(
    page.getByRole("img", { name: "Kết quả đang chờ xác nhận", exact: true }),
  ).toBeVisible();
  await expect(
    page.getByText("Thanh toán thành công", { exact: true }),
  ).toHaveCount(0);
  status = "FAILED";
  await page.reload();
  await expect(page.getByText("FAILED", { exact: true })).toBeVisible();
  await expect(
    page.getByRole("img", { name: "Kết quả không thành công", exact: true }),
  ).toBeVisible();
  await page.goto("/payment-result?vnp_ResponseCode=00");
  await expect(
    page.getByText("Thiếu mã giao dịch.", { exact: false }),
  ).toBeVisible();
  await expect(
    page.getByText("Thanh toán thành công", { exact: true }),
  ).toHaveCount(0);
});

test("lost payment response requires status lookup before another create", async ({
  page,
}) => {
  await login(page);
  await mockReserved(page);
  let attempted = false;
  await page.route("**/api/payment/**", (route) => {
    if (route.request().method() === "OPTIONS") return route.fallback();
    if (route.request().method() === "POST") {
      attempted = true;
      return route.abort("failed");
    }
    return route.fulfill({
      status: attempted ? 200 : 404,
      json: attempted ? payment : { message: "Not found" },
      headers: { "access-control-allow-origin": "*" },
    });
  });
  await page.goto(`/checkout/${reservationId}`);
  await page
    .getByRole("button", { name: "Xác nhận thanh toán", exact: true })
    .click();
  await expect(
    page.getByRole("button", { name: "Xác nhận thanh toán", exact: true }),
  ).toBeDisabled();
  await page
    .getByRole("button", {
      name: "Kiểm tra trạng thái thanh toán",
      exact: true,
    })
    .click();
  await expect(
    page.getByText("Đang chờ thanh toán", { exact: true }),
  ).toBeVisible();
  await expect(
    page.getByRole("button", { name: "Xác nhận thanh toán", exact: true }),
  ).toHaveCount(0);
});

test("account recovery submits backend contracts and validates password confirmation", async ({
  page,
}) => {
  const bodies: { path: string; body: unknown }[] = [];
  await page.route(
    /\/api\/user\/(password\/(forgot|reset)|email\/verify)$/,
    (route) => {
      if (route.request().method() === "OPTIONS") return route.fallback();
      expect(route.request().headers().authorization).toBeUndefined();
      bodies.push({
        path: new URL(route.request().url()).pathname,
        body: route.request().postDataJSON(),
      });
      return route.fulfill({
        status: 204,
        headers: { "access-control-allow-origin": "*" },
      });
    },
  );
  await page.goto("/login");
  await page
    .getByRole("button", { name: "Quên mật khẩu", exact: true })
    .click();
  await expect(
    page.getByRole("heading", { name: "Quên mật khẩu", exact: true }),
  ).toBeVisible();
  await page
    .getByRole("textbox", { name: "Email", exact: true })
    .fill(profile.email);
  await page
    .getByRole("button", { name: "Gửi hướng dẫn", exact: true })
    .click();
  await expect(
    page.getByText("Nếu email tồn tại", { exact: false }),
  ).toBeVisible();
  await page.goto("/reset-password?token=reset-token-from-email");
  await expect(page.getByLabel("Token từ email", { exact: true })).toHaveValue(
    "reset-token-from-email",
  );
  await page
    .getByLabel("Mật khẩu mới", { exact: true })
    .fill("new-password-123");
  await page
    .getByLabel("Xác nhận mật khẩu mới", { exact: true })
    .fill("different-password");
  await page
    .getByRole("button", { name: "Lưu mật khẩu mới", exact: true })
    .click();
  await expect(
    page
      .getByRole("alert")
      .getByText("Mật khẩu cần ít nhất 8 ký tự", { exact: false }),
  ).toBeVisible();
  expect(bodies).toHaveLength(1);
  await page
    .getByLabel("Xác nhận mật khẩu mới", { exact: true })
    .fill("new-password-123");
  await page
    .getByRole("button", { name: "Lưu mật khẩu mới", exact: true })
    .click();
  await expect(
    page.getByText("Đã đặt lại mật khẩu.", { exact: false }),
  ).toBeVisible();
  await page.goto("/verify-email?token=verify-token-from-email");
  await page
    .getByRole("button", { name: "Xác minh email", exact: true })
    .click();
  await expect(
    page.getByText("Xác minh email thành công.", { exact: true }),
  ).toBeVisible();
  expect(bodies).toEqual([
    { path: "/api/user/password/forgot", body: { email: profile.email } },
    {
      path: "/api/user/password/reset",
      body: {
        token: "reset-token-from-email",
        newPassword: "new-password-123",
      },
    },
    {
      path: "/api/user/email/verify",
      body: { token: "verify-token-from-email" },
    },
  ]);
});

const bundleKeys = generateKeyPairSync("rsa", { modulusLength: 2048 });
const bundleJwk: PublicRsaJwk = {
  ...(bundleKeys.publicKey.export({ format: "jwk" }) as PublicRsaJwk),
  kid: "bundle-key-1",
  kty: "RSA",
};
const bundleFingerprint = jwkFingerprint(bundleJwk);

const qrKeys = generateKeyPairSync("rsa", { modulusLength: 2048 });
const qrJwk: PublicRsaJwk = {
  ...(qrKeys.publicKey.export({ format: "jwk" }) as PublicRsaJwk),
  kid: "test-key",
  kty: "RSA",
};

const designationId = "66666666-6666-4666-8666-666666666666";
const deviceId = "77777777-7777-4777-8777-777777777777";

function buildTrustBundlePayload(overrides: Partial<TrustBundle> = {}): TrustBundle {
  const nowMs = Date.now();
  return {
    designationId,
    eventId,
    deviceId,
    authorityEpoch: 1,
    snapshotVersion: 1,
    notBefore: nowMs - 60_000,
    notAfter: nowMs + 30 * 60_000,
    qrKeys: [{ kid: "test-key", status: "ACTIVE", jwk: qrJwk }],
    deniedTicketIds: [],
    ...overrides,
  };
}

function signBundleJws(
  payload: TrustBundle = buildTrustBundlePayload(),
  headerOverrides: Record<string, unknown> = {},
) {
  const header = Buffer.from(
    JSON.stringify({ alg: "RS256", kid: "bundle-key-1", ...headerOverrides }),
  ).toString("base64url");
  const body = Buffer.from(JSON.stringify(payload)).toString("base64url");
  const sig = sign(
    "RSA-SHA256",
    Buffer.from(`${header}.${body}`),
    bundleKeys.privateKey,
  ).toString("base64url");
  return `${header}.${body}.${sig}`;
}

const claims = {
  tid: ticketId,
  eid: eventId,
  tt: typeId,
  vf: Math.floor(Date.now() / 1000) - 60,
  vu: Math.floor(Date.now() / 1000) + 3600,
  me: 1,
};
function signedPayload(value = claims) {
  const data = Buffer.from(JSON.stringify(value)).toString("base64url");
  return `test-key.${data}.${sign("RSA-SHA256", Buffer.from(data), qrKeys.privateKey).toString("base64url")}`;
}

test("Batch-08 pinning, trust bundle and provisional decision reject tampering, wrong events, voided tickets and unknown keys", () => {
  expect(parsePins(JSON.stringify(bundleJwk), "").ok).toBe(false);
  expect(parsePins(JSON.stringify(bundleJwk), "0000").ok).toBe(false);
  const parsed = parsePins(JSON.stringify(bundleJwk), bundleFingerprint);
  expect(parsed.ok).toBe(true);
  if (!parsed.ok) return;

  const nowMs = Date.now();
  const clock = {
    state: ClockState.CALIBRATED,
    estimateMs: nowMs,
    uncertaintyMs: 250,
  };
  const jws = signBundleJws();
  const verified = verifyTrustBundle(jws, parsed.pins, { clock, eventId });
  expect(verified.ok).toBe(true);
  if (!verified.ok) return;

  expect(verifyTrustBundle(jws, parsed.pins, { clock, eventId: typeId }).ok).toBe(false);
  expect(
    verifyTrustBundle(signBundleJws(buildTrustBundlePayload(), { alg: "none" }), parsed.pins, { clock, eventId }).ok,
  ).toBe(false);

  const authority = {
    designationId,
    eventId,
    deviceId,
    epoch: 1,
    state: "ACTIVE",
  };
  const payload = signedPayload();
  const qrValid = verifyQrWithBundle(payload, verified.bundle, {
    nowSec: nowMs / 1000,
  });
  expect(
    decideProvisional({ qr: qrValid, authority, clock, bundleOk: true }).decision,
  ).toBe(Decision.PROVISIONAL_ADMIT);
  expect(
    decideProvisional({
      qr: qrValid,
      authority,
      clock,
      bundleOk: true,
      denied: new Set([ticketId]),
    }),
  ).toEqual({ decision: Decision.PROVISIONAL_DENY, reason: "TICKET_VOIDED" });
  expect(
    decideProvisional({
      qr: qrValid,
      authority: { ...authority, eventId: typeId },
      clock,
      bundleOk: true,
    }),
  ).toEqual({ decision: Decision.PROVISIONAL_DENY, reason: "WRONG_EVENT" });
  expect(
    decideProvisional({
      qr: qrValid,
      authority,
      clock: { state: ClockState.CALIBRATED, estimateMs: (claims.vu + 5) * 1000, uncertaintyMs: 250 },
      bundleOk: true,
    }),
  ).toEqual({ decision: Decision.PROVISIONAL_DENY, reason: "EXPIRED_WINDOW" });
  expect(
    decideProvisional({
      qr: verifyQrWithBundle(signedPayload({ ...claims, tid: "invalid" }), verified.bundle),
      authority,
      clock,
      bundleOk: true,
    }),
  ).toEqual({ decision: Decision.PROVISIONAL_DENY, reason: "BAD_CLAIMS" });
  expect(
    decideProvisional({
      qr: verifyQrWithBundle(payload.replace("test-key", "unknown-key"), verified.bundle),
      authority,
      clock,
      bundleOk: true,
    }),
  ).toEqual({ decision: Decision.NO_DECISION, reason: "UNKNOWN_KID" });
  const parts = payload.split(".");
  parts[1] = Buffer.from(JSON.stringify({ ...claims, me: 1000 })).toString(
    "base64url",
  );
  expect(
    decideProvisional({
      qr: verifyQrWithBundle(parts.join("."), verified.bundle),
      authority,
      clock,
      bundleOk: true,
    }),
  ).toEqual({ decision: Decision.PROVISIONAL_DENY, reason: "INVALID_SIGNATURE" });
});

test("checkout blocks expired reservations and finds a waitlist offer beyond the first page", async ({
  page,
}) => {
  await login(page);
  let expired = true;
  await page.route("**/api/my/tickets?**", (route) => {
    const second =
      new URL(route.request().url()).searchParams.get("page") === "1";
    return route.fulfill({
      json: {
        content: second
          ? [
              {
                ...ticket,
                reservationId,
                status: "RESERVED",
                reservationExpiresAt: new Date(
                  Date.now() + (expired ? -60000 : 600000),
                ).toISOString(),
              },
            ]
          : [{ ...ticket, reservationId: "different-order" }],
        totalPages: 2,
        totalElements: 2,
      },
      headers: { "access-control-allow-origin": "*" },
    });
  });
  await page.goto(`/checkout/${reservationId}`);
  await expect(
    page.getByText("Không có vé đang giữ hoặc đã hết hạn giữ vé."),
  ).toBeVisible();
  await expect(
    page.getByRole("button", { name: "Xác nhận thanh toán", exact: true }),
  ).toHaveCount(0);
  expired = false;
  await page.route("**/api/my/waitlist", (route) =>
    route.fulfill({
      json: [
        {
          entryId: "offer-one",
          ticketTypeId: typeId,
          quantity: 1,
          status: "OFFERED",
          reservationId,
        },
      ],
      headers: { "access-control-allow-origin": "*" },
    }),
  );
  await page.goto("/tickets");
  await page
    .getByRole("button", { name: "Danh sách chờ", exact: true })
    .click();
  await page
    .getByRole("button", { name: "Thanh toán vé được mời", exact: true })
    .click();
  await expect(
    page.getByRole("button", { name: "Xác nhận thanh toán", exact: true }),
  ).toBeVisible();
  await expect(page.getByText("Số vé: 1", { exact: true })).toBeVisible();
});

test("legacy pending scan migrates and an incomplete batch never removes it", async ({
  page,
}) => {
  await page.goto("/");
  await expect(page.getByText("EventPass Live", { exact: true })).toBeVisible();
  const oldBody = {
    qrPayload: "legacy-payload",
    idempotencyKey: "legacy-idempotency-key",
    clientCheckinAt: event.startsAt,
  };
  await page.evaluate(
    async ({ oldBody }) => {
      const bytes = await crypto.subtle.digest(
        "SHA-256",
        new TextEncoder().encode("legacy-device"),
      );
      const device = Array.from(new Uint8Array(bytes), (byte) =>
        byte.toString(16).padStart(2, "0"),
      ).join("");
      sessionStorage.setItem(
        "eventpass.pending-scan",
        JSON.stringify({ device, body: oldBody }),
      );
    },
    { oldBody },
  );
  const attempts: unknown[] = [];
  await page.route("**/api/checkin/batch", (route) => {
    if (route.request().method() === "OPTIONS") return route.fallback();
    attempts.push(route.request().postDataJSON());
    return route.fulfill({
      json: [],
      headers: { "access-control-allow-origin": "*" },
    });
  });
  await page.goto("/checkin");
  await page
    .getByRole("button", { name: "Cài đặt thiết bị", exact: true })
    .click();
  await page
    .getByRole("button", { name: "Tự đồng bộ: Bật", exact: true })
    .click();
  await page.getByLabel("Khóa thiết bị", { exact: true }).fill("legacy-device");
  await expect(page.getByText("CHỜ ĐỒNG BỘ: 1", { exact: true })).toBeVisible();
  await page
    .getByRole("button", { name: "Đồng bộ lượt quét", exact: true })
    .click();
  await expect(
    page.getByText("Phản hồi đồng bộ không đầy đủ. Giữ lại hàng đợi."),
  ).toBeVisible();
  await expect(page.getByText("CHỜ ĐỒNG BỘ: 1", { exact: true })).toBeVisible();
  expect(attempts).toEqual([[oldBody]]);
  expect(
    await page.evaluate(() => sessionStorage.getItem("eventpass.pending-scan")),
  ).toBeNull();
});

test("Batch-08 offline scans issue provisional decisions, detect local duplicates, isolate devices and sync via /api/checkin/offline/sync", async ({
  page,
}) => {
  const syncBodies: Array<{
    batchId: string;
    designationId: string;
    authorityEpoch: number;
    items: Array<{
      idempotencyKey: string;
      seq: number;
      kind: string;
      localDecision: string;
      localReason: string;
    }>;
  }> = [];
  await page.route("**/api/checkin/offline/**", (route) => {
    if (route.request().method() === "OPTIONS") return route.fallback();
    const path = new URL(route.request().url()).pathname;
    if (path.endsWith("/authority")) {
      return route.fulfill({
        json: {
          authority: {
            designationId,
            eventId,
            epoch: 1,
            state: "ACTIVE",
          },
        },
        headers: { "access-control-allow-origin": "*" },
      });
    }
    if (path.endsWith("/lease")) {
      return route.fulfill({
        json: {
          state: "ACTIVE",
          epoch: 1,
          leaseGranted: true,
          serverTime: new Date().toISOString(),
          leaseNotAfter: new Date(Date.now() + 30 * 60_000).toISOString(),
        },
        headers: { "access-control-allow-origin": "*" },
      });
    }
    if (path.endsWith("/bundle")) {
      return route.fulfill({
        json: {
          bundle: signBundleJws(),
          snapshotVersion: 1,
          notAfter: new Date(Date.now() + 30 * 60_000).toISOString(),
        },
        headers: { "access-control-allow-origin": "*" },
      });
    }
    if (path.endsWith("/sync")) {
      const body = route.request().postDataJSON();
      syncBodies.push(body);
      return route.fulfill({
        json: {
          batchId: body.batchId,
          serverReceivedAt: new Date().toISOString(),
          items: body.items.map(
            (item: { idempotencyKey: string; seq: number; kind: string }) => ({
              idempotencyKey: item.idempotencyKey,
              seq: item.seq,
              status: "ACKED",
              outcome: item.kind === "ADMISSION" ? "ACCEPTED" : "RECORDED",
            }),
          ),
        },
        headers: { "access-control-allow-origin": "*" },
      });
    }
    return route.fallback();
  });
  await page.route("**/api/checkin", (route) => {
    if (route.request().method() === "OPTIONS") return route.fallback();
    return route.fulfill({
      status: 503,
      json: { message: "Offline test" },
      headers: { "access-control-allow-origin": "*" },
    });
  });

  await page.goto("/checkin");
  await page
    .getByRole("button", { name: "Cài đặt thiết bị", exact: true })
    .click();
  await page
    .getByRole("button", { name: "Tự đồng bộ: Bật", exact: true })
    .click();
  await page.getByLabel("Khóa thiết bị", { exact: true }).fill("device-a");
  await page
    .getByLabel("Khóa công khai ghim (JWK JSON)", { exact: true })
    .fill(JSON.stringify(bundleJwk));
  await page
    .getByLabel("Dấu vân tay SHA-256 của khóa ghim", { exact: true })
    .fill(bundleFingerprint);
  await page
    .getByRole("button", { name: "Chuẩn bị ngoại tuyến", exact: true })
    .click();
  await expect(
    page.getByText("SẴN SÀNG NGOẠI TUYẾN", { exact: true }),
  ).toBeVisible();

  await page.getByLabel("Nội dung mã QR").fill(signedPayload());
  await page.getByRole("button", { name: "Kiểm tra vé", exact: true }).click();
  await expect(
    page.getByText("CHO VÀO TẠM THỜI (CHƯA XÁC NHẬN MÁY CHỦ)", { exact: true }),
  ).toBeVisible();
  await expect(page.getByText("VÉ HỢP LỆ", { exact: true })).toHaveCount(0);

  await page.getByLabel("Nội dung mã QR").fill(signedPayload());
  await page.getByRole("button", { name: "Kiểm tra vé", exact: true }).click();
  await expect(
    page.getByText("TỪ CHỐI TẠM THỜI", { exact: true }),
  ).toBeVisible();
  await expect(page.getByText("CHỜ ĐỒNG BỘ: 2", { exact: true })).toBeVisible();

  await page.reload();
  await page
    .getByRole("button", { name: "Cài đặt thiết bị", exact: true })
    .click();
  await expect(page.getByLabel("Khóa thiết bị", { exact: true })).toHaveValue(
    "",
  );
  await page.getByLabel("Khóa thiết bị", { exact: true }).fill("device-b");
  await expect(page.getByText("CHỜ ĐỒNG BỘ: 0", { exact: true })).toBeVisible();
  await page.getByLabel("Khóa thiết bị", { exact: true }).fill("device-a");
  await expect(page.getByText("CHỜ ĐỒNG BỘ: 2", { exact: true })).toBeVisible();

  await page
    .getByRole("button", { name: "Đồng bộ lượt quét", exact: true })
    .click();
  await expect(page.getByText("CHỜ ĐỒNG BỘ: 0", { exact: true })).toBeVisible();
  expect(syncBodies).toHaveLength(1);
  expect(syncBodies[0].designationId).toBe(designationId);
  expect(syncBodies[0].authorityEpoch).toBe(1);
  expect(syncBodies[0].items.map((i) => [i.seq, i.kind, i.localDecision, i.localReason])).toEqual([
    [1, "ADMISSION", "PROVISIONAL_ADMIT", "INSIDE_WINDOW"],
    [2, "OBSERVATION", "PROVISIONAL_DENY", "LOCAL_DUPLICATE"],
  ]);
});

test.beforeEach(async ({ page }) => {
  const nativeTextErrors: string[] = [];
  nativeTextErrorsByPage.set(page, nativeTextErrors);
  page.on("pageerror", (error) => nativeTextErrors.push(error.message));
  page.on("console", (message) => {
    if (message.text().includes("Unexpected text node"))
      nativeTextErrors.push(message.text());
  });
  await page.route("**/api/**", async (route) => {
    const url = new URL(route.request().url());
    const path = url.pathname;
    const method = route.request().method();
    if (method === "OPTIONS") {
      await route.fulfill({
        status: 204,
        headers: {
          "access-control-allow-origin": "*",
          "access-control-allow-headers": "*",
          "access-control-allow-methods": "*",
        },
      });
      return;
    }
    let body: unknown;
    if (path === "/api/user/login")
      body = {
        accessToken: "test-access-token",
        refreshToken: "test-refresh-token",
      };
    else if (path === "/api/user/me") body = profile;
    else if (path === "/api/user/register") body = profile;
    else if (path === "/api/event") body = [event];
    else if (path === `/api/event/${eventId}`) body = event;
    else if (path.endsWith("/report"))
      body = {
        generatedAt: event.startsAt,
        ticketTypes: [],
        totals: {
          ticketsIssued: 1,
          checkedIn: 0,
          noShow: 1,
          netRevenueCents: 0,
          collectedCents: 0,
          refundedCents: 0,
        },
      };
    else if (path.endsWith("/ticket-types"))
      body = [
        {
          ticketTypeId: typeId,
          name: "Tiêu chuẩn",
          priceCents: 25000000,
          remaining: 50,
          quota: 100,
          bundleSize: 1,
          maxEntries: 1,
        },
      ];
    else if (path.endsWith("/quote"))
      body = {
        grossCents: 25000000 * Number(url.searchParams.get("quantity")),
        discountCents: 0,
        totalCents: 25000000 * Number(url.searchParams.get("quantity")),
      };
    else if (path.endsWith("/reservations"))
      body = {
        reservationId: "reservation-one",
        tickets: [
          {
            ...ticket,
            status: "RESERVED",
            reservationExpiresAt: "2026-12-20T12:00:00Z",
          },
        ],
        totalCents: 25000000,
        discountCents: 0,
      };
    else if (path === "/api/my/tickets")
      body = { content: [ticket], totalPages: 1, totalElements: 1 };
    else if (path === "/api/my/waitlist")
      body = [
        {
          entryId: "entry-one",
          ticketTypeId: typeId,
          status: "WAITING",
          quantity: 1,
        },
      ];
    else if (path === `/api/ticket/${ticketId}`) body = ticket;
    else if (path === "/api/manage/events") {
      await route.fulfill({
        status: 403,
        json: { message: "Forbidden" },
        headers: { "access-control-allow-origin": "*" },
      });
      return;
    } else {
      await route.fulfill({
        status: 404,
        json: { message: `Unexpected API: ${method} ${path}` },
        headers: { "access-control-allow-origin": "*" },
      });
      return;
    }
    await route.fulfill({
      json: body,
      headers: { "access-control-allow-origin": "*" },
    });
  });
});

test.afterEach(async ({ page }) => {
  expect(nativeTextErrorsByPage.get(page)).toEqual([]);
});

async function login(page: Page) {
  await page.goto("/login");
  await page.getByLabel("Email", { exact: true }).fill(profile.email);
  await page.getByLabel("Mật khẩu", { exact: true }).fill("password123");
  await page.getByRole("button", { name: "Đăng nhập", exact: true }).click();
  await expect(page.getByText("EventPass Live", { exact: true })).toBeVisible();
}

test("ticket pagination can reach tickets beyond the first backend page", async ({
  page,
}) => {
  await page.route("**/api/my/tickets?**", (route) => {
    const second =
      new URL(route.request().url()).searchParams.get("page") === "1";
    return route.fulfill({
      json: {
        content: [
          {
            ...ticket,
            holderName: second ? "Người giữ vé trang hai" : profile.fullName,
          },
        ],
        totalPages: 2,
        totalElements: 21,
      },
      headers: { "access-control-allow-origin": "*" },
    });
  });
  await login(page);
  await page.goto("/tickets");
  await expect(page.getByText(profile.fullName, { exact: true })).toBeVisible();
  await page.getByRole("button", { name: "Sau →", exact: true }).click();
  await expect(page.getByText("Người giữ vé trang hai")).toBeVisible();
  await expect(
    page.getByRole("button", { name: "Sau →", exact: true }),
  ).toBeDisabled();
});

test("organizer can create a ticket type with cents and bundle rules", async ({
  page,
}) => {
  await page.route("**/api/user/me", (route) =>
    route.fulfill({
      json: { ...profile, roles: ["USER", "ORGANIZER"] },
      headers: { "access-control-allow-origin": "*" },
    }),
  );
  await page.route("**/api/manage/events", (route) =>
    route.fulfill({
      json: [event],
      headers: { "access-control-allow-origin": "*" },
    }),
  );
  await page.route(`**/api/event/${eventId}/ticket-types`, (route) =>
    route.fulfill({
      json:
        route.request().method() === "POST"
          ? { ticketTypeId: typeId }
          : [
              {
                ticketTypeId: typeId,
                name: "Tiêu chuẩn",
                priceCents: 25000000,
                remaining: 50,
                quota: 100,
                bundleSize: 1,
                maxEntries: 1,
              },
            ],
      headers: { "access-control-allow-origin": "*" },
    }),
  );
  await login(page);
  await page.goto(`/manage/${eventId}`);
  await page.getByRole("button", { name: "Loại vé", exact: true }).click();
  await page.getByLabel("Tên loại vé").fill("Gói gia đình");
  await page.getByLabel("Giá mỗi đơn vị (VNĐ)").fill("500000");
  await page.getByLabel("Hạn ngạch", { exact: true }).fill("100");
  await page.getByLabel("Số vé trong gói (1–20)").fill("4");
  await page.getByLabel("Số lượt vào cửa (1–50)").fill("2");
  const create = page.waitForRequest(
    (request) =>
      request.method() === "POST" && request.url().endsWith("/ticket-types"),
  );
  await page.getByRole("button", { name: "Tạo loại vé", exact: true }).click();
  expect((await create).postDataJSON()).toMatchObject({
    name: "Gói gia đình",
    priceCents: 50000000,
    quota: 100,
    bundleSize: 4,
    maxEntries: 2,
    validFrom: new Date(event.startsAt).toISOString(),
    validUntil: new Date(event.endsAt).toISOString(),
  });
  await expect(page.getByText("Đã lưu thay đổi.")).toBeVisible();
});

test("check-in retries a persisted attempt with the same idempotency key", async ({
  page,
}) => {
  const bodies: unknown[] = [];
  await page.route(/\/api\/checkin(?:\/batch)?$/, (route) => {
    if (route.request().method() === "OPTIONS")
      return route.fulfill({
        status: 204,
        headers: {
          "access-control-allow-origin": "*",
          "access-control-allow-headers": "*",
          "access-control-allow-methods": "*",
        },
      });
    const body = route.request().postDataJSON();
    bodies.push(Array.isArray(body) ? body[0] : body);
    return route.fulfill({
      status: bodies.length === 1 ? 503 : 200,
      json:
        bodies.length === 1
          ? { message: "Máy chủ tạm gián đoạn" }
          : [
              {
                ticketId,
                outcome: "ACCEPTED",
                entryNo: 1,
                serverReceivedAt: event.startsAt,
              },
            ],
      headers: { "access-control-allow-origin": "*" },
    });
  });
  await page.goto("/checkin");
  await page
    .getByRole("button", { name: "Cài đặt thiết bị", exact: true })
    .click();
  await page
    .getByLabel("Khóa thiết bị", { exact: true })
    .fill("test-device-key");
  await page.getByLabel("Nội dung mã QR").fill("signed-ticket-payload");
  await page.getByRole("button", { name: "Kiểm tra vé", exact: true }).click();
  await expect(page.getByText("Máy chủ tạm gián đoạn")).toBeVisible();
  await page.reload();
  await page
    .getByRole("button", { name: "Cài đặt thiết bị", exact: true })
    .click();
  await page
    .getByLabel("Khóa thiết bị", { exact: true })
    .fill("test-device-key");
  await expect(page.getByText("CHỜ ĐỒNG BỘ: 1", { exact: true })).toBeVisible();
  await page
    .getByRole("button", { name: "Đồng bộ lượt quét", exact: true })
    .click();
  await expect(page.getByText("VÉ HỢP LỆ", { exact: true })).toBeVisible();
  expect(bodies).toHaveLength(2);
  expect(bodies[0]).toEqual(bodies[1]);
});

test("discovery renders the backend array and search filters through the API", async ({
  page,
}) => {
  const errors: string[] = [];
  page.on("pageerror", (error) => errors.push(error.message));
  await page.goto("/");
  await expect(page.getByText("EventPass Live", { exact: true })).toBeVisible();
  await expect(page.getByText("Không tìm thấy sự kiện phù hợp.")).toHaveCount(
    0,
  );
  await page.getByLabel("Tìm kiếm sự kiện").fill("Live");
  const search = page.waitForRequest((request) =>
    request.url().includes("/api/event?q=Live"),
  );
  await page.getByRole("button", { name: "Tìm kiếm →", exact: true }).click();
  await search;
  await expect(page.getByText("Kết quả: Live")).toBeVisible();
  expect(
    await page.evaluate(
      () => document.documentElement.scrollWidth <= window.innerWidth,
    ),
  ).toBe(true);
  await page.screenshot({
    path: "test-results/discovery-mobile.png",
    fullPage: true,
  });
  expect(errors).toEqual([]);
});

test("login returns to event, reserves with authoritative quote, and shows QR ticket", async ({
  page,
}) => {
  await page.goto(`/events/${eventId}`);
  await page.getByRole("button", { name: "Đăng nhập để đặt vé" }).click();
  await page.getByLabel("Email", { exact: true }).fill(profile.email);
  await page.getByLabel("Mật khẩu", { exact: true }).fill("password123");
  await page.getByRole("button", { name: "Đăng nhập", exact: true }).click();
  await expect(page.getByLabel("Họ tên người nhận vé")).toHaveValue(
    profile.fullName,
  );
  const reservation = page.waitForRequest((request) =>
    request.url().endsWith("/reservations"),
  );
  await page.getByRole("button", { name: "Giữ vé", exact: true }).click();
  expect((await reservation).postDataJSON()).toEqual({
    quantity: 1,
    holderName: profile.fullName,
    holderEmail: profile.email,
  });
  await expect(page.getByText("Đã giữ vé", { exact: true })).toBeVisible();
  await expect(
    page.getByRole("button", { name: "Tiếp tục thanh toán", exact: true }),
  ).toBeVisible();
  await page
    .getByRole("button", { name: "Xem vé của tôi", exact: true })
    .click();
  await page.getByRole("button", { name: "Xem vé & mã QR" }).click();
  await expect(
    page.getByText("Chuyển nhượng vé", { exact: true }).first(),
  ).toBeVisible();
  await expect(
    page.getByRole("img", { name: "Mã QR vé", exact: true }),
  ).toBeVisible();
  await page.screenshot({
    path: "test-results/ticket-mobile.png",
    fullPage: true,
  });
});

test("failed quote blocks reservation and does not fabricate discounts", async ({
  page,
}) => {
  await page.route("**/api/ticket-types/*/quote?**", (route) =>
    route.fulfill({
      status: 400,
      json: { message: "Mã ưu đãi không hợp lệ" },
      headers: { "access-control-allow-origin": "*" },
    }),
  );
  await page.goto("/login");
  await page.getByLabel("Email", { exact: true }).fill(profile.email);
  await page.getByLabel("Mật khẩu", { exact: true }).fill("password123");
  await page.getByRole("button", { name: "Đăng nhập", exact: true }).click();
  await expect(page.getByText("EventPass Live", { exact: true })).toBeVisible();
  await page.goto(`/events/${eventId}`);
  await expect(page.getByText("Mã ưu đãi không hợp lệ")).toBeVisible();
  await expect(
    page.getByRole("button", { name: "Giữ vé", exact: true }),
  ).toBeDisabled();
});

test("anonymous and buyer accounts cannot access management routes", async ({
  page,
}) => {
  await page.goto("/admin");
  await expect(page.getByText("Chào bạn đến Gate-Keep")).toBeVisible();
  await page.getByRole("button", { name: "Đăng nhập", exact: true }).click();
  await page.getByLabel("Email", { exact: true }).fill(profile.email);
  await page.getByLabel("Mật khẩu", { exact: true }).fill("password123");
  await page.getByRole("button", { name: "Đăng nhập", exact: true }).click();
  await expect(page.getByText("EventPass Live", { exact: true })).toBeVisible();
  await page.goto("/admin");
  await expect(page.getByText("Không có quyền truy cập")).toBeVisible();
});

test("auto-refreshes expired access token on 401 without logging out", async ({
  page,
}) => {
  await login(page);
  let refreshed = false;
  await page.route("**/api/user/refresh", (route) => {
    if (route.request().method() === "OPTIONS") return route.fallback();
    expect(route.request().postDataJSON()).toEqual({
      refreshToken: "test-refresh-token",
    });
    refreshed = true;
    return route.fulfill({
      json: {
        accessToken: "refreshed-access-token",
        refreshToken: "rotated-refresh-token",
      },
      headers: { "access-control-allow-origin": "*" },
    });
  });
  await page.route("**/api/my/tickets?**", (route) => {
    const auth = route.request().headers().authorization;
    if (auth !== "Bearer refreshed-access-token") {
      return route.fulfill({
        status: 401,
        json: { message: "Expired" },
        headers: { "access-control-allow-origin": "*" },
      });
    }
    return route.fulfill({
      json: { content: [ticket], totalPages: 1, totalElements: 1 },
      headers: { "access-control-allow-origin": "*" },
    });
  });
  await page.goto("/tickets");
  await expect(page.getByText(profile.fullName, { exact: true })).toBeVisible();
  expect(refreshed).toBe(true);
});

test("tickets list hides QR and detail respects server capability flags", async ({
  page,
}) => {
  await login(page);
  await page.route(`**/api/ticket/${ticketId}`, (route) =>
    route.fulfill({
      json: {
        ...ticket,
        canDisplayQr: false,
        canTransfer: false,
        canResend: false,
        unavailableReasonCode: "ALREADY_USED",
      },
      headers: { "access-control-allow-origin": "*" },
    }),
  );
  await page.goto("/tickets");
  await expect(page.getByText(profile.fullName, { exact: true })).toBeVisible();
  await expect(page.getByRole("img", { name: "QR vé đã phát hành" })).toHaveCount(
    0,
  );
  await page.getByRole("button", { name: "Xem vé & mã QR" }).click();
  await expect(page.getByRole("img", { name: "Mã QR vé" })).toHaveCount(0);
  await expect(
    page.getByText("Vé đã được sử dụng để check-in nên không thể chuyển nhượng.").first(),
  ).toBeVisible();
  await expect(
    page.getByRole("button", { name: "Gửi lại email vé", exact: true }),
  ).toBeDisabled();
});

test("checkout shows capabilities, MOCK notice, cancel hold and hides raw failureReason", async ({
  page,
}) => {
  await login(page);
  await mockReserved(page);
  let cancelled = false;
  await page.route(`**/api/reservations/${reservationId}`, (route) =>
    route.fulfill({
      json: {
        reservationId,
        eventId,
        ticketTypeId: typeId,
        status: cancelled ? "CANCELLED" : "RESERVED",
        physicalTicketCount: 1,
        totalCents: 25000000,
        expiresAt: new Date(Date.now() + 600000).toISOString(),
        serverTime: new Date().toISOString(),
        canCancel: !cancelled,
        canPay: !cancelled,
      },
      headers: { "access-control-allow-origin": "*" },
    }),
  );
  await page.route(`**/api/reservations/${reservationId}/cancel`, (route) => {
    if (route.request().method() === "OPTIONS") return route.fallback();
    cancelled = true;
    return route.fulfill({
      status: 204,
      headers: { "access-control-allow-origin": "*" },
    });
  });
  await page.route("**/api/payment/capabilities", (route) =>
    route.fulfill({
      json: {
        methods: [
          { code: "MOCK", environment: "MOCK" },
          { code: "VNPAY", environment: "SANDBOX" },
        ],
      },
      headers: { "access-control-allow-origin": "*" },
    }),
  );
  await page.route(`**/api/payment/requests/by-reservation/${reservationId}`, (route) =>
    route.fulfill({
      status: 404,
      json: { message: "Not found" },
      headers: { "access-control-allow-origin": "*" },
    }),
  );

  await page.goto(`/checkout/${reservationId}`);
  await page
    .getByRole("button", { name: "Thanh toán mô phỏng (MOCK)", exact: true })
    .click();
  await expect(
    page.getByText("Thanh toán thử nghiệm — Không phát sinh giao dịch tiền thật."),
  ).toBeVisible();
  await page.getByRole("button", { name: "Hủy giữ chỗ", exact: true }).click();
  await page
    .getByRole("button", { name: "Xác nhận hủy giữ chỗ", exact: true })
    .click();
  await expect(
    page.getByText("Không có vé đang giữ hoặc đã hết hạn giữ vé."),
  ).toBeVisible();
  expect(cancelled).toBe(true);

  await page.route("**/api/payment/vnpay/sync/**", (route) =>
    route.fulfill({
      json: {
        ...payment,
        status: "FAILED",
        statusDetail: "FAILED",
        failureReason: "RAW_INTERNAL_GATEWAY_CODE_99",
      },
      headers: { "access-control-allow-origin": "*" },
    }),
  );
  await page.goto("/payment-result?txnRef=test-transaction");
  await expect(
    page.getByText("Thanh toán không thành công", { exact: true }),
  ).toBeVisible();
  await expect(
    page.getByText("RAW_INTERNAL_GATEWAY_CODE_99", { exact: false }),
  ).toHaveCount(0);
});
