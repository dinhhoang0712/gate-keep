# Gate-Keep Motion Spec (Batch 13 / Phase 06)

Scope: design doc only. Does not change `frontend/src`. Existing tokens in `frontend/src/index.css`: `--ease-standard`, `--animate-fade-in|slide-in-*|pop|shimmer`, global reduced-motion clamp (0.01ms). This spec extends them; nothing here requires a library (CSS + vanilla/React hooks, see `hooks-sketch.md`). Demos: `prototypes/index.html`.

## 1. Principles
1. **Purposeful**: motion explains cause/effect (where did this come from, what changed, what is pending). No decoration-only loops.
2. **Fast**: UI feedback <= 200ms; entering 200-300ms; nothing > 450ms except progress that reflects real time (countdown bar, sync).
3. **Never blocks the task**: never wait for an animation to enable input, submit, or scan. Animations are interruptible; state updates are immediate, animation is a layer.
4. **Truthful**: motion never implies a state the server has not confirmed (pending != success).
5. **Redundant, not sole channel**: every state change carries text + icon/shape; motion and colour only reinforce.
6. **Calm under stress**: urgency (countdown, deny) uses clarity, not flashing. No flashing above 1 Hz, ever (WCAG 2.3.1).

## 2. Tokens (paste into `@theme`/`:root`)
```css
:root{
  --dur-instant:80ms;     /* press feedback, checkbox tick */
  --dur-fast:140ms;       /* hover, exit of small things, toast exit */
  --dur-base:200ms;       /* enter of toast/modal/menus, fades */
  --dur-slow:300ms;       /* drawers, banners, stage colour change */
  --dur-deliberate:450ms; /* reveals (QR), charts first paint; ceiling */
  --ease-standard:cubic-bezier(0.2,0,0,1);       /* existing token, keep */
  --ease-enter:cubic-bezier(0,0,0,1);            /* decelerate */
  --ease-exit:cubic-bezier(0.3,0,1,1);           /* accelerate */
  --ease-emphasis:cubic-bezier(0.3,1.25,0.5,1);  /* tiny overshoot: success pop only */
  --travel-sm:8px; --travel-md:16px;             /* max translate distance */
  --motion-scale:1;                              /* multiply every travel/scale delta */
}
@media (prefers-reduced-motion:reduce){:root{--motion-scale:0;--dur-fast:1ms;--dur-base:1ms;--dur-slow:1ms;--dur-deliberate:1ms}}
```
Usage pattern: `transform: translateY(calc(var(--travel-sm) * var(--motion-scale)))` so travel collapses to 0 but opacity fades are kept (see section 14). Enter = `--ease-enter`, exit = `--ease-exit`, exit duration ~70% of enter. Stagger: 40ms steps, cap at 6 items (240ms).

## 3. Route / page transitions
- No animated route transitions by default. Swap content instantly; on navigation move focus to the page `<h1>` (programmatic, `tabindex=-1`) and reset scroll.
- Optional: content area fade-in 140ms (`opacity` only, no outgoing animation, no overlap). Never slide pages on desktop. On the mobile check-in shell, no transitions at all between modes (speed over polish).
- Route-level loading: top 2px progress bar only if > 300ms; otherwise nothing.

## 4. Lists / skeleton to content
- Skeleton only if data takes > 200ms (avoid flash); once shown keep >= 400ms. Skeleton matches final dimensions (no layout shift; CLS target 0).
- Shimmer (`--animate-shimmer`, 1.4s) is the one allowed infinite loop; background-position animation is paint-only, acceptable but cap to visible items; reduced motion: static grey block.
- Content in: opacity + 8px rise, 200ms, 40ms stagger for first <= 6 items; later items and re-fetches appear with no animation. Pagination/sort/filter changes: keep previous rows, dim to 60% with `aria-busy`, swap instantly (no skeleton flash).
- Container: `aria-busy="true"` while loading; count change announced politely once ("Đã tải 12 sự kiện") via a status region, not per item.
- Demo: `prototypes/skeleton.html`.

## 5. Modal / drawer / toast
- **Modal**: scrim opacity 200ms; panel opacity + translateY(8px) + scale .97 -> 1, `--ease-standard`. Exit 140ms. Focus trap, Esc, focus returns to opener, scroll lock (already in `Overlay.jsx`; keep). Set `visibility` after the exit transition so it is not focusable while hidden.
- **Drawer** (filters, mobile nav, side panels): translateX(100%) -> 0, 300ms; reduced: fade only. Swipe-to-dismiss is out of scope.
- **Toast**: bottom-right desktop / bottom-center mobile above safe area; enter opacity + 16px rise 200ms, exit 140ms fade. Auto-dismiss >= 6s (matches design-system), pause on hover/focus, never auto-dismiss errors that need action. `role="status"` polite (errors that block: `role="alert"`). Max 3 visible, newest at the bottom, others shift by transform. Toasts must not hold focus or steal it.
- Never stack a modal on a modal; never animate scrim and panel on different easings.
- Demo: `prototypes/overlays.html`.

## 6. Button and form feedback
- Press: scale .98, 80ms. Hover: background 140ms. Focus ring is instant (never animated away).
- **Pending**: button text swaps to "Đang ..."; spinner (rotating 1s) appears left of text without changing button width (reserve space); button is `aria-disabled="true"` (stays focusable, per design-system), ignores clicks. Reduced motion: spinner replaced by static "..." / three dots that do not move; text still changes.
- **Success**: inline confirmation text (+ check icon) replacing/adjacent to the control for 3s, plus toast only when the user navigates away from the context. Pop (`--ease-emphasis`, scale .94 -> 1, 200ms) allowed on the check icon only, once.
- **Error (server)**: `Alert`/field error appears with height reveal (grid-rows 0fr -> 1fr, 200ms) and focus/scroll moves to the first error; message text is the signal.
- **Validation without shaking**: shake is vestibular-risky and not accessible-by-itself. Use instead: (a) error text + icon + red border change (border 140ms), (b) `aria-invalid` + `aria-describedby`, (c) error summary at top with focus on submit failure, (d) optional single 1px-offset "settle" of the error text (opacity 0 -> 1 + 4px rise). No horizontal shake anywhere except the DENY check-in nudge (section 13), which is also removed under reduced motion.
- Validate on blur / submit, not per keystroke, except password-strength and counters (polite, throttled).

## 7. Reservation countdown (HELD)
Source of truth: server `expiresAt` minus `serverTime` (offset computed once; never device clock alone). Re-sync on tab visibility change and after any API response. Tick with `setInterval` 1s corrected by `performance.now()` drift; stop at 0 and re-fetch the reservation, do not assume expiry client-side is final.

| Stage | Remaining | Visual (never colour alone) | Announce |
|---|---|---|---|
| calm | > 5:00 | neutral frame, clock icon, `mm:ss` | none |
| notice | 5:00-2:00 | info frame, icon "i", text "Còn dưới 5 phút" | one polite: "Còn 5 phút" |
| attention | 2:00-0:30 | solid amber frame, warning icon, text "Sắp hết giờ" | one polite: "Còn 2 phút" |
| final | < 0:30 | dashed frame, timer icon, text "Dưới 30 giây", progress bar visible, 1px/1s breath of the number (not flashing) | one polite: "Còn 30 giây" |
| expired | 0 | double frame, no clock, text "Đã hết thời gian giữ chỗ", pay button disabled, CTA "Chọn lại" | one polite on entry |

Rules: stage change = frame/background colour transition 300ms; no shaking, no flashing, no sound. Progress bar is `scaleX` with 1s linear steps. Total never hidden from users who want it: a visible text duration ("Còn khoảng 2 phút") is rendered alongside the digits.
**aria-live policy**: the ticking digits are `aria-hidden`; a visually hidden sibling gives rounded minutes and is NOT live; a single polite `role="status"` region receives only the milestone sentences above, each once per reservation, plus expiry. Never `assertive` (does not interrupt typing card fields). Waitlist offers follow the same component; if `offerExpiresAt` is missing show static text, no timer. Demo: `prototypes/countdown.html`.

## 8. Payment pending to confirmed
Never show success until the server says `PAID/CONFIRMED` (poll or SSE result). States:
1. **Submitting** (button pending, form locked, text "Đang gửi thanh toán").
2. **Processing** (after 2xx accept but status not final): neutral "Đang xác nhận thanh toán với hệ thống", indeterminate subtle progress, explicit "Không đóng trang / không thanh toán lại"; copy never says "Thành công/Đã thanh toán". Polling backoff 1.5s -> 5s; after 30s add "Vẫn đang xử lý. Bạn có thể xem trạng thái trong Vé của tôi" (not an error).
3. **Confirmed**: only now the success treatment: check icon pop (200ms, once), heading "Thanh toán thành công", then QR/ticket reveal CTA. Focus moves to heading; polite announcement once.
4. **Failed/expired**: static error with reason and retry; no animation beyond the alert reveal.
Countdown (section 7) keeps running in step 2 only if the hold is still live; if it elapses mid-processing show "Đang xác nhận" rather than "Hết giờ" until the server decides.

## 9. QR ticket reveal
- Triggered by user action ("Xem vé & QR") only when `canDisplayQr`. QR container fades in + scale .98 -> 1, 300ms. QR itself never animates/blurs/scales after render (scanners must read it); no parallax, no shimmer overlay on the code.
- On open, raise screen brightness is not possible on web; show hint "Tăng độ sáng màn hình" text. Keep the QR square on white with quiet zone regardless of theme.
- Entitlement states (voided/expired) swap QR for a static explanation, no transition drama.
- Rotating/expiring QR (if added later) refreshes by crossfade 140ms with an updated "cập nhật lúc hh:mm:ss" text.

## 10. Copy to clipboard
Button label/icon swaps to check + "Đã sao chép" for 2s (icon crossfade 140ms), plus a polite status announcement (the same string). On failure (insecure context / denied) show "Không thể sao chép. Hãy chọn và sao chép thủ công" and select the text. No toast needed when the button itself changes. Never rely on the icon swap alone.

## 11. Optimistic UI: do / don't
Do (low-risk, reversible, idempotent): toggling a favourite, marking notifications read, reordering UI-only preferences, removing a row from a local filter. Show immediately, roll back with a polite message "Không lưu được, đã hoàn tác" on failure.
Don't (money, inventory, entitlement, access): reserve, pay, refund, transfer, void, coupon redemption, check-in result, role/permission changes, anything where another actor can win (capacity). Use pending state; show result only after the server answer. For check-in, provisional offline results are a different, explicitly labelled layer (section 13), not optimism.

## 12. Charts and stat count-up
- Count-up only on first appearance of a stat tile in the viewport (IntersectionObserver), 600ms, cubic ease-out, `tabular-nums`, integers/percentages only; later data updates change instantly (optionally a 140ms highlight background fade). Never count up money, revenue, refunds, or counts used for operational decisions (door counts, remaining capacity): they show final values immediately.
- Screen readers get the final value in `aria-label`/text at once; the animated node is `aria-hidden` or labelled by the final value.
- Charts: bars/lines grow once (`scaleY`/`clip-path`, 450ms, 30ms stagger, <= 12 marks); no looping; tooltips fade 140ms. Always provide a table/summary alternative. Reduced motion: static, final.
- Demo: `prototypes/count-up.html`.

## 13. Check-in result feedback (mobile, gate)
Principle: the result must be recognisable in <= 200ms from 1m away, even in glare/with colour-blind staff, without audio. Four patterns differ by **frame shape + icon + headline + motion**; haptic and audio are additional and user-toggleable (Settings of the gate shell; default: haptic OFF, audio OFF, persisted locally). Visual feedback is never delayed to sync with sound.

| Result | Frame | Icon + headline | Motion | Haptic (`navigator.vibrate`) | Audio (optional, <=300ms, WebAudio, no files) |
|---|---|---|---|---|---|
| ADMIT (`ACCEPTED`) | solid thick border, filled | check + "CHO VÀO" + "Lượt vào số N" + "Máy chủ đã xác nhận" | one settle-pop 200ms (scale .94 -> 1) | single 80ms | one high tone 880Hz 90ms |
| PROVISIONAL (`PROVISIONAL_ADMIT/DENY`) | **dashed** border + **diagonal stripes** | half-clock + "TẠM CHO VÀO / TẠM TỪ CHỐI" + "Chưa được máy chủ xác nhận" | slow fade only 450ms, no pop (deliberately "unsettled") | two short 50ms pulses | two soft 520Hz blips |
| DENY (invalid, expired window, wrong event, voided) | heavy solid border (thickest), tinted | X + "KHÔNG CHO VÀO" + reason text | one 2-step horizontal nudge 300ms (+-8px) | one long 320ms | one low 180Hz 320ms buzz |
| DUPLICATE | **double** border | stacked-tickets icon + "VÉ ĐÃ DÙNG" + action text | two border pulses 900ms (box-shadow ring, no layout) | 3 pulses 90/60/90/60/90 | three 440Hz blips |

Rules: haptics/audio call sites check feature support (`'vibrate' in navigator`; iOS Safari has none: silently skipped, visual unaffected); AudioContext is created/resumed on the first user gesture (scan start button). Respect OS silent mode: audio is off unless toggled. Result panel: official results `aria-live="assertive"`, provisional `polite` (per 05-checkin-app.md). The panel stays until the next scan or tap; auto-clear is not default (staff control the pace); optional auto-clear after 3s is a setting. Next scan interrupts instantly (no waiting for animation). Under `prefers-reduced-motion` all four keep their static frame + icon + text; nudge/pulse/pop/fade are removed; haptic and audio settings are unaffected (user-chosen, not motion). Never imply PROVISIONAL is authoritative: no check icon, no "ACCEPTED" word, no entry number. Demo: `prototypes/checkin-results.html`.

## 14. Offline / online banner
- Offline: wait 1.5s of sustained loss (debounce flapping), then banner expands (grid-rows 0fr -> 1fr, 200ms; pushes content, never overlays the scan target). Dashed bottom border + warning icon + text; persistent, `role="status"`. Text states consequence: "kết quả là TẠM THỜI".
- Back online: switch to "Đang đồng bộ N lượt quét" (info frame, rotating icon; reduced: static icon) -> "Đã đồng bộ" (success frame) -> auto-collapse after 4s. If conflicts exist, do not auto-collapse; link to conflict list.
- Online flapping within 1.5s produces no UI. Queue counter updates instantly (no count-up).
- Demo: `prototypes/offline-banner.html`.

## 15. `prefers-reduced-motion` policy
Replaced (not just shortened): slides/translate/scale become opacity cross-fades (or instant); drawer = fade; modal = fade; toast = fade; stagger = none; count-up = final value; chart grow = static; skeleton shimmer = static block; spinners = static glyph/dots + text; DENY nudge, DUPLICATE ring pulse, ADMIT pop, countdown breath = removed (static frame stays); smooth scroll = auto; page fade = none.
Stays (information, not motion): all text/icon/frame-shape changes; countdown digits updating each second (they are content) and bar width steps; progress that reflects real work (sync counter, upload %); opacity fades <= 200ms (kept short via the token clamp; acceptable per WCAG as non-vestibular); user-enabled haptics and audio.
Implementation: tokens collapse via `--motion-scale:0` and `--dur-*:1ms` in the media query; keep the existing global clamp as safety net; JS (count-up, countdown breath, Web Animations) reads `usePrefersReducedMotion()`. Provide an in-app "Giảm chuyển động" override (Settings, persisted, sets `data-reduce-motion="true"` on `<html>` with the same token block) for users whose OS setting is off. No autoplaying media/carousels without pause control.

## 16. Performance rules
- Animate only `transform` and `opacity` (plus `box-shadow` ring pulses only on small elements, `background-position` for shimmer only). Never width/height/top/left; height reveals use `grid-template-rows` 0fr -> 1fr or `max-height` replaced by transform where possible.
- Batch DOM reads then writes; no `getBoundingClientRect` in rAF loops; one `requestAnimationFrame` loop per feature, cancelled on unmount/hidden tab (`document.hidden` pauses countdown rendering, re-syncs on visible).
- Budget: 16.6ms/frame; target Android low-end (Moto G class, 4x CPU slowdown test): <= 2 concurrent animated layers, <= 12 animated elements, no animation on list items beyond first 6, no blur/backdrop-filter in animated layers (scrim is flat colour).
- `will-change` only during the animation (add/remove), never permanent. Avoid animating large images; skeleton uses CSS only.
- Timers: countdown uses a single interval; infinite loops limited to shimmer and spinner, both off-screen paused where feasible.
- Measure: Chrome DevTools Performance with 4x throttle for countdown (final stage) and list entry; no long tasks > 50ms during overlays.
- No animation library; keyframes in CSS, orchestration in hooks.

## 17. Verification status
Demos checked in Edge via Playwright (normal and `reducedMotion: reduce`), screenshots in `shots/`, script `tools/verify.cjs`. Not verified: real device haptics/audio, screen-reader output, low-end Android frame rate.
