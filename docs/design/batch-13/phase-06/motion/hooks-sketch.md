# Hooks and components sketch (for Design System Specialist)

API sketches only; plain React 18+, no animation library. Files suggested under `frontend/src/hooks/` and `frontend/src/components/ui/`.

## 1. `usePrefersReducedMotion(): boolean`
- Reads `matchMedia('(prefers-reduced-motion: reduce)')`, subscribes to `change`, SSR-safe default `false`. Also returns true when `document.documentElement.dataset.reduceMotion === 'true'` (in-app override; listen via a small `MotionPrefsContext` or MutationObserver).
- Used by every other hook below. a11y: the single source of truth for JS-driven motion; CSS uses the token block.

## 2. `useCountdown({ expiresAt, serverTime, onExpire, stages? }) -> { remainingMs, stage, text, srText, announce }`
- `serverTime` establishes `offset = serverTime - Date.now()` once; target = `expiresAt`. Drift-corrected 1s tick (setTimeout aligned to next second); pauses when `document.hidden`, recalculates on `visibilitychange`.
- `stage`: `'calm'|'notice'|'attention'|'final'|'expired'` with default thresholds `[300,120,30]` s (overridable).
- `text`: `mm:ss` (visual, put in `aria-hidden`); `srText`: rounded minutes sentence (not live).
- `announce`: the single milestone string when a stage is first entered (`null` otherwise); consumer renders it into a `role="status" aria-live="polite"` region. Each stage announces at most once per `expiresAt`.
- `onExpire` fires once; caller must refetch (server decides). Returns `remainingMs = 0` only after expiry, never negative. Missing `expiresAt` -> `stage: null`, no timer.

## 3. `useHaptics(): { supported, enabled, setEnabled, pulse(pattern: 'admit'|'provisional'|'deny'|'duplicate'|number[]) }`
- `enabled` persisted in localStorage (`gate-keep.haptics`), default false. `pulse` no-ops if not enabled or `!('vibrate' in navigator)`; patterns per motion-spec section 13. Returns void, never throws. Companion `useAudioCue()` with same shape (`pulse` -> `play(pattern)`), lazily creating `AudioContext` on first user gesture, default off.
- a11y: settings UI is a labelled switch ("Rung khi quét", "Âm báo khi quét") with hint that iOS may not support vibration.

## 4. `<AnimatedNumber value format? duration=600 once />`
- Renders `<span>` with `tabular-nums`. First time it intersects the viewport (IntersectionObserver) counts 0 -> value with rAF + cubic ease-out; afterwards updates immediately. If `usePrefersReducedMotion()` or `animate={false}` (money/operational counts) renders the value at once.
- a11y: the visible animating text is `aria-hidden`; a visually hidden sibling holds the final formatted value (so no intermediate numbers are read). Cleans up rAF on unmount.

## 5. `<TransitionPresence show duration=200 enter exit onExited>{children}</TransitionPresence>`
- Keeps children mounted through the exit transition: states `entering -> entered -> exiting -> unmounted`, sets `data-state` attribute so CSS (using the motion tokens) does the work; `onExited` after `transitionend` with a timeout fallback (duration + 50ms) so a missing event never leaves ghosts. If reduced motion: duration collapses and only opacity transitions are applied by CSS.
- Used by Modal, Drawer, Toast, offline banner. Does not manage focus (Overlay does); sets `inert` and `aria-hidden` on the exiting subtree so it is not reachable while fading.

## 6. `useStatusAnnouncer(): { announce(message, { politeness = 'polite' }) }` + `<LiveRegion />`
- One app-level visually hidden live region (polite and assertive siblings). `announce` clears then sets text on the next tick so repeated identical messages are re-read; dedupes identical message within 1s. Used by countdown milestones, copy confirmation, "Đã tải N mục", payment confirmation. Assertive reserved for check-in official results and blocking errors.

## Notes
- All hooks unit-testable with fake timers (`vi.useFakeTimers`) and a mocked `matchMedia`; test: countdown announces once per stage, expiry fires once, hidden-tab resync, AnimatedNumber renders final text under reduced motion.
- Optional `useCopyToClipboard(): { copy(text), status: 'idle'|'copied'|'error' }` resets to idle after 2s and announces via the announcer.
