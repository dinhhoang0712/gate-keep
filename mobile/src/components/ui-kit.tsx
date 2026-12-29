import { useState, type PropsWithChildren, type ReactNode } from "react";
import {
  ActivityIndicator,
  Image,
  KeyboardAvoidingView,
  Platform,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  TextInput,
  View,
  type TextInputProps,
  type TextStyle,
  type ViewStyle,
} from "react-native";
import Svg, { Circle } from "react-native-svg";
import { router } from "expo-router";
import { SafeAreaView } from "react-native-safe-area-context";
import { Fonts } from "@/constants/theme";
import { useAuth } from "@/contexts/auth";
import { endpoints } from "@/lib/api";
import { categoryLabel } from "@/lib/events";
import { dateTime, type Event } from "@/lib/types";
import { BrandMark, Icon, type IconName } from "./gate-keep-icons";

export { Icon } from "./gate-keep-icons";

/**
 * Gate-Keep "Giấy & Mực" (Paper & Ink) tokens — synchronized with frontend/src/index.css (DEC-M15).
 */
export const colors = {
  // Brand ("xanh hồ" — deep lake teal)
  primary: "#0c6277",
  primaryDark: "#0a4f60",
  primaryDeep: "#072f39",
  primaryDeepest: "#041e25",
  primaryFocus: "#12788e",
  primaryText: "#093e4b",
  primaryBorder: "#99d3de",
  soft: "#e8f5f8",

  // Accent ("vàng nghệ" — turmeric; stubs, date tabs, avatars, gate chrome — NEVER status)
  accent: "#f2b93b",
  accentDark: "#e5a019",
  accentSoft: "#fff7e3",
  accentTint: "#fdebb8",
  accentBorder: "#fad97a",
  accentText: "#8a5906",

  // Paper & ink neutrals
  inkHeading: "#110f0c",
  ink: "#1b1814",
  inkSecondary: "#3e382e",
  muted: "#554e41",
  caption: "#6a6253",
  placeholder: "#8f8674",
  background: "#f8f5ef",
  surface: "#ffffff",
  sunken: "#f0ece3",
  line: "#e3ddd0",
  lineStrong: "#cfc7b6",
  overlay: "rgba(17, 15, 12, 0.6)",

  // Semantic status tokens (WCAG AA paired with tinted surfaces)
  success: "#2b7a34",
  successBg: "#edf7ee",
  successBorder: "#b4dcb8",
  successText: "#1c5223",

  warning: "#a85d00",
  warningBg: "#fff4dc",
  warningBorder: "#f6d58e",
  warningText: "#6d3b00",

  danger: "#b42318",
  dangerDark: "#7a1710",
  dangerBg: "#fdeeec",
  dangerBorder: "#f4bcb5",
  dangerText: "#7a1710",

  info: "#2559a7",
  infoBg: "#ecf2fb",
  infoBorder: "#bcd0ee",
  infoText: "#183b73",

  // Dark Check-in Gate surface
  gateBg: "#0d1518",
  gateRaised: "#16222a",
  gateLine: "#2a3b46",
  gateText: "#f3f1ec",
  gateMuted: "#a9b8c0",
  gateAdmit: "#1f7a3a",
  gateAdmitBg: "#0f3b22",
  gateAdmitText: "#c7f2d6",
  gateDeny: "#b42318",
  gateDenyBg: "#3b1410",
  gateDenyText: "#ffd9d5",
  gateDuplicate: "#6b2a8c",
  gateDuplicateBg: "#2a1238",
  gateDuplicateText: "#ecd8f7",
  gateProvisionalBg: "#fdebb8",
  gateProvisionalText: "#5c3a00",
};

const displayFont = Fonts?.display;
const sansFont = Fonts?.sans;
const monoFont = Fonts?.mono;

const cardShadow: ViewStyle =
  Platform.OS === "web"
    ? ({
        boxShadow:
          "0 1px 0 rgba(27, 24, 20, 0.04), 0 3px 10px -2px rgba(27, 24, 20, 0.07)",
      } as ViewStyle)
    : {
        shadowColor: "#1b1814",
        shadowOpacity: 0.06,
        shadowRadius: 8,
        shadowOffset: { width: 0, height: 2 },
        elevation: 2,
      };

export const styles = StyleSheet.create({
  page: { flex: 1, backgroundColor: colors.background },
  pageDark: { flex: 1, backgroundColor: colors.gateBg },
  content: {
    padding: 18,
    gap: 14,
    paddingBottom: 40,
    width: "100%",
    maxWidth: 600,
    alignSelf: "center",
  },
  card: {
    backgroundColor: colors.surface,
    borderRadius: 18,
    borderWidth: 1,
    borderColor: colors.line,
    padding: 16,
    gap: 12,
    ...cardShadow,
  },
  cardDark: {
    backgroundColor: colors.gateRaised,
    borderRadius: 18,
    borderWidth: 1,
    borderColor: colors.gateLine,
    padding: 16,
    gap: 12,
  },
  title: {
    fontFamily: displayFont,
    fontSize: 26,
    fontWeight: "700",
    color: colors.inkHeading,
    letterSpacing: -0.4,
    lineHeight: 34,
  },
  heading: {
    fontFamily: displayFont,
    fontSize: 18,
    fontWeight: "700",
    color: colors.inkHeading,
    letterSpacing: -0.2,
    lineHeight: 25,
  },
  text: {
    fontFamily: sansFont,
    fontSize: 14,
    color: colors.ink,
    lineHeight: 22,
    flexShrink: 1,
  },
  muted: {
    fontFamily: sansFont,
    fontSize: 13,
    color: colors.muted,
    lineHeight: 20,
    flexShrink: 1,
  },
  mono: {
    fontFamily: monoFont,
    fontSize: 12,
    color: colors.ink,
    lineHeight: 18,
  },
  row: {
    flexDirection: "row",
    alignItems: "center",
    gap: 10,
    flexWrap: "wrap",
  },
  input: {
    flex: 1,
    minWidth: 0,
    minHeight: 44,
    paddingVertical: 10,
    paddingHorizontal: 2,
    color: colors.ink,
    fontFamily: sansFont,
    fontSize: 15,
  },
  badge: {
    color: colors.primaryText,
    backgroundColor: colors.soft,
    paddingHorizontal: 10,
    paddingVertical: 4,
    borderRadius: 999,
    borderWidth: 1,
    borderColor: colors.primaryBorder,
    fontSize: 11,
    fontFamily: sansFont,
    fontWeight: "700",
    alignSelf: "flex-start",
    overflow: "hidden",
  },
  center: { alignItems: "center", gap: 8 },
  field: {
    minHeight: 46,
    flexDirection: "row",
    alignItems: "center",
    gap: 10,
    borderWidth: 1.5,
    borderColor: colors.lineStrong,
    borderRadius: 10,
    paddingHorizontal: 12,
    backgroundColor: colors.surface,
  },
  fieldDark: {
    minHeight: 46,
    flexDirection: "row",
    alignItems: "center",
    gap: 10,
    borderWidth: 1.5,
    borderColor: colors.gateLine,
    borderRadius: 10,
    paddingHorizontal: 12,
    backgroundColor: colors.gateBg,
  },
});

export function Brand({ dark = false }: { dark?: boolean }) {
  return (
    <View style={{ flexDirection: "row", gap: 8, alignItems: "center" }}>
      <BrandMark size={34} light={dark} />
      <Text
        style={{
          fontFamily: displayFont,
          fontWeight: "700",
          color: dark ? "#ffffff" : colors.inkHeading,
          fontSize: 23,
          letterSpacing: -0.5,
        }}
      >
        Event
        <Text style={{ color: dark ? colors.accent : colors.primary }}>
          Hub
        </Text>
      </Text>
    </View>
  );
}

/** Turmeric initial avatar — synchronized with frontend/src/components/layout/shell-parts.jsx. */
export function Avatar({
  name,
  email,
  size = 40,
}: {
  name?: string;
  email?: string;
  size?: number;
}) {
  const source = (name || email || "U").trim();
  const initials =
    source
      .split(/\s+/)
      .filter(Boolean)
      .map((part) => part[0])
      .slice(-2)
      .join("")
      .toUpperCase() || "U";
  return (
    <View
      style={{
        width: size,
        height: size,
        borderRadius: size / 2,
        backgroundColor: colors.accentTint,
        borderWidth: size >= 64 ? 3 : 1.5,
        borderColor: size >= 64 ? colors.surface : colors.accentBorder,
        alignItems: "center",
        justifyContent: "center",
      }}
    >
      <Text
        style={{
          fontFamily: displayFont,
          color: colors.accentText,
          fontSize: Math.round(size * 0.36),
          fontWeight: "700",
        }}
      >
        {initials}
      </Text>
    </View>
  );
}

export function Screen({
  children,
  auth = false,
  dark = false,
}: PropsWithChildren<{ auth?: boolean; dark?: boolean }>) {
  const pageStyle = dark ? styles.pageDark : styles.page;
  return (
    <SafeAreaView style={pageStyle} edges={["top", "left", "right"]}>
      <KeyboardAvoidingView
        style={pageStyle}
        behavior={Platform.OS === "ios" ? "padding" : undefined}
      >
        <ScrollView
          keyboardShouldPersistTaps="handled"
          contentContainerStyle={styles.content}
        >
          <View
            style={{
              flexDirection: "row",
              alignItems: "center",
              justifyContent: "center",
              minHeight: 46,
              paddingBottom: 8,
              marginBottom: auth ? 4 : 2,
              borderBottomWidth: auth ? 0 : 1,
              borderBottomColor: dark ? colors.gateLine : colors.line,
            }}
          >
            {!auth && (
              <Pressable
                accessibilityRole="button"
                accessibilityLabel="Quay lại"
                hitSlop={10}
                onPress={() =>
                  router.canGoBack() ? router.back() : router.replace("/(tabs)")
                }
                style={({ pressed }) => ({
                  position: "absolute",
                  left: 0,
                  padding: 8,
                  borderRadius: 10,
                  backgroundColor: pressed
                    ? dark
                      ? colors.gateRaised
                      : colors.sunken
                    : "transparent",
                })}
              >
                <Icon
                  name="back"
                  color={dark ? colors.gateText : colors.ink}
                />
              </Pressable>
            )}
            <Brand dark={dark} />
            {!auth && (
              <Pressable
                accessibilityRole="button"
                accessibilityLabel="Tài khoản của tôi"
                onPress={() => router.push("/(tabs)/profile")}
                style={{
                  position: "absolute",
                  right: 0,
                  padding: 8,
                  borderRadius: 999,
                  borderWidth: 1.5,
                  borderColor: dark ? colors.gateLine : colors.accentBorder,
                  backgroundColor: dark
                    ? colors.gateRaised
                    : colors.accentTint,
                }}
              >
                <Icon
                  name="user"
                  size={18}
                  color={dark ? colors.accent : colors.accentText}
                />
              </Pressable>
            )}
          </View>
          {children}
        </ScrollView>
      </KeyboardAvoidingView>
    </SafeAreaView>
  );
}

export function Card({
  children,
  style,
  dark = false,
}: PropsWithChildren<{ style?: ViewStyle; dark?: boolean }>) {
  const flat =
    style?.backgroundColor === "transparent" || style?.borderWidth === 0;
  return (
    <View
      style={[
        dark ? styles.cardDark : styles.card,
        flat &&
          (Platform.OS === "web"
            ? ({ boxShadow: "none" } as ViewStyle)
            : { shadowOpacity: 0, elevation: 0 }),
        style,
      ]}
    >
      {children}
    </View>
  );
}

export function Perforation({ dark = false }: { dark?: boolean }) {
  return (
    <View
      style={{
        borderTopWidth: 1,
        borderStyle: "dashed",
        borderColor: dark ? colors.gateLine : colors.lineStrong,
        marginVertical: 2,
      }}
    />
  );
}

/**
 * Perforated ticket stub ("Cuống vé" — signature motif of Gate-Keep "Giấy & Mực").
 * Use for tickets & QR passes only.
 */
export function StubCard({
  children,
  stub,
  muted = false,
  style,
}: PropsWithChildren<{
  stub: ReactNode;
  muted?: boolean;
  style?: ViewStyle;
}>) {
  return (
    <View
      style={[
        {
          backgroundColor: muted ? "#faf8f4" : colors.surface,
          borderRadius: 18,
          borderWidth: 1,
          borderColor: muted ? colors.line : colors.lineStrong,
          overflow: "hidden",
          ...cardShadow,
        },
        style,
      ]}
    >
      <View style={{ padding: 16, gap: 10 }}>{children}</View>
      <View
        style={{
          position: "relative",
          height: 22,
          justifyContent: "center",
          backgroundColor: muted ? colors.sunken : colors.soft,
        }}
      >
        <View
          style={{
            position: "absolute",
            top: 0,
            left: 0,
            right: 0,
            height: 11,
            backgroundColor: muted ? "#faf8f4" : colors.surface,
          }}
        />
        <View
          style={{
            borderTopWidth: 1.5,
            borderStyle: "dashed",
            borderColor: muted ? colors.lineStrong : colors.primaryBorder,
            marginHorizontal: 14,
          }}
        />
        <View
          pointerEvents="none"
          style={{
            position: "absolute",
            left: -11,
            width: 22,
            height: 22,
            borderRadius: 11,
            backgroundColor: colors.background,
            borderWidth: 1,
            borderColor: muted ? colors.line : colors.lineStrong,
          }}
        />
        <View
          pointerEvents="none"
          style={{
            position: "absolute",
            right: -11,
            width: 22,
            height: 22,
            borderRadius: 11,
            backgroundColor: colors.background,
            borderWidth: 1,
            borderColor: muted ? colors.line : colors.lineStrong,
          }}
        />
      </View>
      <View
        style={{
          padding: 16,
          paddingTop: 10,
          gap: 10,
          backgroundColor: muted ? colors.sunken : colors.soft,
        }}
      >
        {stub}
      </View>
    </View>
  );
}

/**
 * Tear-off calendar leaf with turmeric top edge (visual-direction §2).
 * Renders nothing for invalid dates.
 */
export function DateTab({
  value,
  style,
}: {
  value?: string;
  style?: ViewStyle;
}) {
  if (!value) return null;
  const parsed = new Date(value);
  if (Number.isNaN(parsed.getTime())) return null;
  let day = "";
  let month = "";
  try {
    const parts = new Intl.DateTimeFormat("vi-VN", {
      timeZone: "Asia/Ho_Chi_Minh",
      day: "2-digit",
      month: "2-digit",
    }).formatToParts(parsed);
    day = parts.find((p) => p.type === "day")?.value || "";
    month = parts.find((p) => p.type === "month")?.value || "";
  } catch {
    day = String(parsed.getDate()).padStart(2, "0");
    month = String(parsed.getMonth() + 1).padStart(2, "0");
  }
  if (!day || !month) return null;
  return (
    <View
      accessible={false}
      style={[
        {
          minWidth: 50,
          paddingTop: 5,
          paddingBottom: 6,
          paddingHorizontal: 8,
          borderRadius: 9,
          backgroundColor: colors.surface,
          borderTopWidth: 4,
          borderTopColor: colors.accent,
          alignItems: "center",
          ...cardShadow,
        },
        style,
      ]}
    >
      <Text
        style={{
          fontFamily: sansFont,
          fontSize: 10,
          fontWeight: "700",
          letterSpacing: 0.7,
          color: colors.muted,
          textTransform: "uppercase",
        }}
      >
        THG {month}
      </Text>
      <Text
        style={{
          fontFamily: displayFont,
          fontSize: 20,
          fontWeight: "700",
          lineHeight: 23,
          color: colors.inkHeading,
          fontVariant: ["tabular-nums"],
        }}
      >
        {day}
      </Text>
    </View>
  );
}

export function Title({
  children,
  dark = false,
  style,
}: PropsWithChildren<{ dark?: boolean; style?: TextStyle }>) {
  return (
    <Text
      accessibilityRole="header"
      style={[styles.title, dark && { color: colors.gateText }, style]}
    >
      {children}
    </Text>
  );
}

export function Heading({
  children,
  dark = false,
  style,
}: PropsWithChildren<{ dark?: boolean; style?: TextStyle }>) {
  return (
    <Text
      accessibilityRole="header"
      style={[styles.heading, dark && { color: colors.gateText }, style]}
    >
      {children}
    </Text>
  );
}

export function Body({
  children,
  muted = false,
  selectable = false,
  dark = false,
  style,
}: PropsWithChildren<{
  muted?: boolean;
  selectable?: boolean;
  dark?: boolean;
  style?: TextStyle;
}>) {
  return (
    <Text
      selectable={selectable}
      style={[
        muted ? styles.muted : styles.text,
        dark && { color: muted ? colors.gateMuted : colors.gateText },
        style,
      ]}
    >
      {children}
    </Text>
  );
}

export type BadgeTone =
  | "neutral"
  | "brand"
  | "success"
  | "warning"
  | "danger"
  | "info";

const BADGE_TONES: Record<
  BadgeTone,
  { color: string; bg: string; border: string }
> = {
  neutral: {
    color: colors.inkSecondary,
    bg: colors.sunken,
    border: colors.line,
  },
  brand: {
    color: colors.primaryText,
    bg: colors.soft,
    border: colors.primaryBorder,
  },
  success: {
    color: colors.successText,
    bg: colors.successBg,
    border: colors.successBorder,
  },
  warning: {
    color: colors.warningText,
    bg: colors.warningBg,
    border: colors.warningBorder,
  },
  danger: {
    color: colors.dangerText,
    bg: colors.dangerBg,
    border: colors.dangerBorder,
  },
  info: {
    color: colors.infoText,
    bg: colors.infoBg,
    border: colors.infoBorder,
  },
};

const DARK_BADGE_TONES: Record<
  BadgeTone,
  { color: string; bg: string; border: string }
> = {
  neutral: {
    color: colors.gateMuted,
    bg: colors.gateRaised,
    border: colors.gateLine,
  },
  brand: {
    color: "#99d3de",
    bg: "#093e4b",
    border: "#2e96ab",
  },
  success: {
    color: colors.gateAdmitText,
    bg: colors.gateAdmitBg,
    border: colors.gateAdmit,
  },
  warning: {
    color: colors.gateProvisionalText,
    bg: colors.gateProvisionalBg,
    border: colors.accentText,
  },
  danger: {
    color: colors.gateDenyText,
    bg: colors.gateDenyBg,
    border: colors.gateDeny,
  },
  info: {
    color: "#bcd0ee",
    bg: "#162a48",
    border: "#2559a7",
  },
};

function inferBadgeTone(value: string): BadgeTone {
  const upper = value.trim().toUpperCase();
  if (
    /^(LOCKED|CANCELLED|REVOKED|VOID|VOIDED|FAILED|EXPIRED|ĐÃ TẮT)$/.test(
      upper,
    ) ||
    /(BỊ CHẶN|CHẤM DỨT|TỪ CHỐI|KHÔNG CHẤP NHẬN)/.test(upper)
  )
    return "danger";
  if (
    /^(RESERVED|PENDING|AWAITING_PAYMENT|UNDER_REVIEW|REFUND_REQUIRED|REFUND_PENDING)$/.test(
      upper,
    ) ||
    /(TẠM THỜI|CHƯA XÁC MINH|CHỜ ĐỒNG BỘ|NGOẠI TUYẾN|GIẢM CẤP|ĐANG CHUẨN BỊ|CHƯA CHUẨN BỊ|QUÁ HẠN)/.test(
      upper,
    )
  )
    return "warning";
  if (
    /^(ACTIVE|ISSUED|PUBLISHED|COMPLETED|ACCEPTED|PAID|ĐANG BẬT|ĐÃ ĐỒNG BỘ)$/.test(
      upper,
    ) ||
    /(ĐÃ XÁC MINH EMAIL|CÓ KẾT NỐI MẠNG|ĐÃ CHẤP NHẬN|MÁY CHỦ ĐÃ XÁC NHẬN)/.test(
      upper,
    )
  )
    return "success";
  if (/^(REFUNDED|TRANSFERRED|REFUND_PROCESSING)$/.test(upper)) return "info";
  if (/^(DRAFT|WAITING)$/.test(upper)) return "neutral";
  return "brand";
}

export function Badge({
  children,
  center = false,
  tone,
  dark = false,
}: PropsWithChildren<{
  center?: boolean;
  tone?: BadgeTone;
  dark?: boolean;
}>) {
  const textValue = Array.isArray(children)
    ? children.map((part) => (part ?? "").toString()).join("")
    : typeof children === "string" || typeof children === "number"
      ? String(children)
      : "";
  const resolvedTone = tone ?? inferBadgeTone(textValue);
  const palette = (dark ? DARK_BADGE_TONES : BADGE_TONES)[resolvedTone];
  return (
    <Text
      style={[
        styles.badge,
        center && { alignSelf: "center" },
        {
          color: palette.color,
          backgroundColor: palette.bg,
          borderColor: palette.border,
        },
      ]}
    >
      {children}
    </Text>
  );
}

export function Button({
  title,
  onPress,
  disabled,
  busy,
  secondary,
  danger,
  accent,
  dark,
  compact = false,
  icon,
}: {
  title: string;
  onPress: () => void;
  disabled?: boolean;
  busy?: boolean;
  secondary?: boolean;
  danger?: boolean;
  accent?: boolean;
  dark?: boolean;
  compact?: boolean;
  icon?: IconName;
}) {
  const isDisabled = !!disabled || !!busy;
  const fg = isDisabled
    ? dark
      ? "#7f929c"
      : colors.caption
    : danger
      ? "#ffffff"
      : accent
        ? colors.inkHeading
        : secondary
          ? dark
            ? colors.gateText
            : colors.ink
          : "#ffffff";

  return (
    <Pressable
      accessibilityRole="button"
      accessibilityState={{ disabled: isDisabled, busy: !!busy }}
      disabled={isDisabled}
      onPress={onPress}
      style={({ pressed }) => {
        const bg = isDisabled
          ? dark
            ? "#1e2c35"
            : colors.sunken
          : danger
            ? pressed
              ? colors.dangerDark
              : colors.danger
            : accent
              ? pressed
                ? colors.accentDark
                : colors.accent
              : secondary
                ? dark
                  ? pressed
                    ? "#21323d"
                    : colors.gateRaised
                  : pressed
                    ? colors.sunken
                    : colors.surface
                : pressed
                  ? colors.primaryDark
                  : colors.primary;

        const borderColor = isDisabled
          ? dark
            ? colors.gateLine
            : colors.line
          : danger
            ? "transparent"
            : accent
              ? "transparent"
              : secondary
                ? dark
                  ? colors.gateLine
                  : colors.lineStrong
                : "transparent";

        return {
          minHeight: compact ? 38 : 46,
          borderRadius: 10,
          paddingHorizontal: compact ? 13 : 18,
          paddingVertical: compact ? 8 : 11,
          flexDirection: "row",
          gap: 8,
          alignItems: "center",
          justifyContent: "center",
          borderWidth: secondary || isDisabled ? 1.5 : 0,
          borderColor,
          backgroundColor: bg,
          ...(!secondary && !isDisabled && !danger
            ? Platform.OS === "web"
              ? ({
                  boxShadow:
                    "0 1px 0 rgba(255, 255, 255, 0.18) inset, 0 2px 6px -2px rgba(12, 98, 119, 0.45)",
                } as ViewStyle)
              : {
                  shadowColor: colors.primaryDeepest,
                  shadowOpacity: 0.18,
                  shadowRadius: 4,
                  shadowOffset: { width: 0, height: 2 },
                  elevation: 2,
                }
            : {}),
        };
      }}
    >
      {busy ? (
        <ActivityIndicator color={fg} />
      ) : (
        <>
          {icon && <Icon name={icon} size={compact ? 16 : 18} color={fg} />}
          <Text
            style={{
              fontFamily: sansFont,
              color: fg,
              fontWeight: "600",
              fontSize: compact ? 13 : 14,
              textAlign: "center",
              flexShrink: 1,
            }}
          >
            {title}
          </Text>
        </>
      )}
    </Pressable>
  );
}

export function Field({
  label,
  icon,
  style,
  secureTextEntry,
  dark = false,
  ...props
}: TextInputProps & { label: string; icon?: IconName; dark?: boolean }) {
  const [visible, setVisible] = useState(false);
  const [focused, setFocused] = useState(false);
  const inferred =
    icon ||
    (/tìm/i.test(label)
      ? "search"
      : /email/i.test(label)
        ? "mail"
        : /mật khẩu|khóa thiết bị/i.test(label)
          ? "lock"
          : /họ.*tên/i.test(label)
            ? "user"
            : undefined);
  return (
    <View style={{ gap: 6 }}>
      <Text
        style={{
          fontFamily: sansFont,
          color: dark ? colors.gateText : colors.ink,
          fontWeight: "600",
          fontSize: 13,
        }}
      >
        {label}
      </Text>
      <View
        style={[
          dark ? styles.fieldDark : styles.field,
          focused && {
            borderColor: dark ? colors.accent : colors.primaryFocus,
          },
          props.multiline && { alignItems: "flex-start" },
        ]}
      >
        {inferred && (
          <View style={props.multiline ? { marginTop: 12 } : undefined}>
            <Icon
              name={inferred}
              color={dark ? colors.gateMuted : colors.caption}
              size={18}
            />
          </View>
        )}
        <TextInput
          accessibilityLabel={label}
          placeholderTextColor={dark ? colors.gateMuted : colors.placeholder}
          {...props}
          onFocus={(e) => {
            setFocused(true);
            props.onFocus?.(e);
          }}
          onBlur={(e) => {
            setFocused(false);
            props.onBlur?.(e);
          }}
          secureTextEntry={secureTextEntry && !visible}
          style={[
            styles.input,
            dark && { color: colors.gateText },
            style,
          ]}
        />
        {secureTextEntry && (
          <Pressable
            accessibilityRole="button"
            accessibilityLabel={
              visible
                ? `Ẩn ${label.toLowerCase()}`
                : `Hiện ${label.toLowerCase()}`
            }
            hitSlop={8}
            style={{
              minWidth: 36,
              minHeight: 36,
              alignItems: "center",
              justifyContent: "center",
            }}
            onPress={() => setVisible(!visible)}
          >
            <Icon
              name="eye"
              size={19}
              color={dark ? colors.gateMuted : colors.caption}
            />
          </Pressable>
        )}
      </View>
    </View>
  );
}

export function Feedback({
  message,
  retry,
  dark = false,
}: {
  message: string;
  retry?: () => void;
  dark?: boolean;
}) {
  if (!message) return null;
  return (
    <View
      accessibilityRole="alert"
      style={{
        backgroundColor: dark ? colors.gateDenyBg : colors.dangerBg,
        borderRadius: 12,
        padding: 13,
        gap: 10,
        borderWidth: 1,
        borderColor: dark ? colors.gateDeny : colors.dangerBorder,
      }}
    >
      <View style={{ flexDirection: "row", gap: 9, alignItems: "flex-start" }}>
        <View style={{ marginTop: 1 }}>
          <Icon
            name="alert"
            size={18}
            color={dark ? colors.gateDenyText : colors.danger}
          />
        </View>
        <Text
          style={{
            flex: 1,
            fontFamily: sansFont,
            color: dark ? colors.gateDenyText : colors.dangerText,
            lineHeight: 21,
            fontSize: 13,
            fontWeight: "500",
          }}
        >
          {message}
        </Text>
      </View>
      {retry && (
        <Button secondary dark={dark} title="Thử lại" onPress={retry} />
      )}
    </View>
  );
}

export function Notice({
  children,
  success = false,
  warning = false,
  dark = false,
}: PropsWithChildren<{
  success?: boolean;
  warning?: boolean;
  dark?: boolean;
}>) {
  const bg = dark
    ? success
      ? colors.gateAdmitBg
      : warning
        ? colors.gateProvisionalBg
        : colors.gateRaised
    : success
      ? colors.successBg
      : warning
        ? colors.warningBg
        : colors.soft;
  const border = dark
    ? success
      ? colors.gateAdmit
      : warning
        ? colors.accentText
        : colors.gateLine
    : success
      ? colors.successBorder
      : warning
        ? colors.warningBorder
        : colors.primaryBorder;
  const fg = dark
    ? success
      ? colors.gateAdmitText
      : warning
        ? colors.gateProvisionalText
        : colors.gateText
    : success
      ? colors.successText
      : warning
        ? colors.warningText
        : colors.primaryText;
  const iconColor = dark
    ? success
      ? colors.gateAdmitText
      : warning
        ? colors.gateProvisionalText
        : colors.accent
    : success
      ? colors.success
      : warning
        ? colors.warning
        : colors.primary;

  return (
    <View
      style={{
        flexDirection: "row",
        gap: 10,
        borderRadius: 12,
        backgroundColor: bg,
        borderWidth: 1,
        borderColor: border,
        padding: 13,
        alignItems: "flex-start",
      }}
    >
      <View style={{ marginTop: 1 }}>
        <Icon
          name={success ? "check" : warning ? "alert" : "info"}
          size={18}
          color={iconColor}
        />
      </View>
      <Text
        style={[
          styles.text,
          { flex: 1, fontSize: 13, color: fg, lineHeight: 20 },
        ]}
      >
        {children}
      </Text>
    </View>
  );
}

export function Loading() {
  return (
    <View style={{ padding: 32, alignItems: "center", gap: 10 }}>
      <ActivityIndicator size="large" color={colors.primary} />
      <Body muted>Đang tải dữ liệu…</Body>
    </View>
  );
}

export function Gate({
  children,
  roles,
}: PropsWithChildren<{ roles?: string[] }>) {
  const { user, ready } = useAuth();
  if (!ready) return <Loading />;
  if (!user)
    return (
      <Screen>
        <Title>Chào bạn đến Gate-Keep</Title>
        <Body muted>Đăng nhập để quản lý vé và tài khoản của bạn.</Body>
        <Button title="Đăng nhập" onPress={() => router.push("/login")} />
        <Button
          secondary
          title="Tạo tài khoản"
          onPress={() => router.push("/register")}
        />
      </Screen>
    );
  if (roles && !user.roles.some((role) => roles.includes(role)))
    return (
      <Screen>
        <Title>Không có quyền truy cập</Title>
        <Body muted>
          Tài khoản của bạn không có quyền sử dụng màn hình này.
        </Body>
      </Screen>
    );
  return children;
}

export function Banner({
  uri,
  compact = false,
  height,
  borderRadius = 14,
}: {
  uri?: string;
  compact?: boolean;
  height?: number;
  borderRadius?: number;
}) {
  const [failedUri, setFailedUri] = useState<string>();
  const resolved = uri?.startsWith("/") ? `${endpoints.ticketing}${uri}` : uri;
  const h = height ?? (compact ? 110 : 185);
  return resolved && resolved !== failedUri ? (
    <Image
      source={{ uri: resolved }}
      onError={() => setFailedUri(resolved)}
      accessibilityLabel="Ảnh sự kiện"
      style={{
        height: h,
        width: "100%",
        borderRadius,
        backgroundColor: colors.primaryDeep,
      }}
    />
  ) : (
    <View
      style={{
        height: h,
        width: "100%",
        borderRadius,
        backgroundColor: colors.primaryDeep,
        alignItems: "center",
        justifyContent: "center",
        gap: 8,
        overflow: "hidden",
      }}
    >
      <Svg
        pointerEvents="none"
        width="100%"
        height="100%"
        viewBox="0 0 320 180"
        style={{ position: "absolute", top: 0, left: 0 }}
      >
        <Circle cx="36" cy="30" r="56" fill="#093e4b" opacity={0.65} />
        <Circle cx="286" cy="150" r="72" fill="#041e25" opacity={0.75} />
        <Circle cx="250" cy="34" r="4" fill="#f2b93b" opacity={0.35} />
        <Circle cx="72" cy="142" r="3" fill="#99d3de" opacity={0.3} />
      </Svg>
      <Icon name="ticket" size={compact ? 26 : 36} color="#99d3de" />
      {!compact && (
        <Text
          style={{
            fontFamily: sansFont,
            fontSize: 12,
            fontWeight: "600",
            color: "#99d3de",
            letterSpacing: 0.4,
          }}
        >
          Gate-Keep · Sự kiện
        </Text>
      )}
    </View>
  );
}

/**
 * Paper & Ink EventCard — synchronized with frontend/src/components/ui/EventCard.jsx.
 * 16:9-style banner + tear-off DateTab + white category pill + Fraunces title + dashed footer.
 */
export function EventCard({
  event,
  manage = false,
}: {
  event: Event;
  manage?: boolean;
}) {
  const cat = event.category ? categoryLabel(event.category) : "";
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={`${manage ? "Quản lý sự kiện" : "Xem chi tiết"}: ${event.name}`}
      onPress={() =>
        router.push(
          manage
            ? { pathname: "/manage/[id]", params: { id: event.eventId } }
            : { pathname: "/events/[id]", params: { id: event.eventId } },
        )
      }
      style={({ pressed }) => ({ opacity: pressed ? 0.94 : 1 })}
    >
      <Card style={{ padding: 0, overflow: "hidden", gap: 0 }}>
        <View style={{ position: "relative" }}>
          <Banner uri={event.bannerUrl} height={148} borderRadius={0} />
          <DateTab
            value={event.startsAt}
            style={{ position: "absolute", left: 12, top: 12 }}
          />
          {!!cat && (
            <View
              style={{
                position: "absolute",
                right: 12,
                top: 12,
                backgroundColor: colors.surface,
                borderRadius: 999,
                paddingHorizontal: 10,
                paddingVertical: 4,
                ...cardShadow,
              }}
            >
              <Text
                style={{
                  fontFamily: sansFont,
                  fontSize: 11,
                  fontWeight: "700",
                  color: "#2a2620",
                }}
              >
                {cat}
              </Text>
            </View>
          )}
        </View>
        <View style={{ padding: 14, gap: 8 }}>
          <Text
            numberOfLines={2}
            style={[styles.heading, { fontSize: 17, lineHeight: 23 }]}
          >
            {event.name}
          </Text>
          <View style={{ flexDirection: "row", gap: 6, alignItems: "center" }}>
            <Icon name="calendar" size={15} color={colors.caption} />
            <Text style={[styles.muted, { fontSize: 12, flex: 1 }]}>
              {dateTime(event.startsAt)}
            </Text>
          </View>
          <View style={{ flexDirection: "row", gap: 6, alignItems: "flex-start" }}>
            <View style={{ marginTop: 2 }}>
              <Icon name="pin" size={15} color={colors.caption} />
            </View>
            <Text
              numberOfLines={2}
              style={[styles.muted, { fontSize: 12, lineHeight: 18, flex: 1 }]}
            >
              {event.venue || "Chưa cập nhật địa điểm"}
            </Text>
          </View>
          <View
            style={{
              marginTop: 4,
              paddingTop: 10,
              borderTopWidth: 1,
              borderStyle: "dashed",
              borderColor: colors.lineStrong,
              flexDirection: "row",
              alignItems: "center",
              justifyContent: "space-between",
              gap: 8,
              flexWrap: "wrap",
            }}
          >
            <View style={{ flexDirection: "row", alignItems: "center", gap: 6 }}>
              {manage ? (
                <Badge>{event.status}</Badge>
              ) : (
                <Badge
                  tone={
                    event.status === "CANCELLED"
                      ? "danger"
                      : event.status === "COMPLETED"
                        ? "neutral"
                        : "success"
                  }
                >
                  {event.status === "CANCELLED"
                    ? "Đã hủy"
                    : event.status === "COMPLETED"
                      ? "Đã kết thúc"
                      : "Đang mở bán"}
                </Badge>
              )}
            </View>
            <Text
              style={{
                fontFamily: sansFont,
                color: colors.primaryDark,
                fontSize: 13,
                fontWeight: "700",
              }}
            >
              {manage ? "Quản lý sự kiện" : "Xem chi tiết"} →
            </Text>
          </View>
        </View>
      </Card>
    </Pressable>
  );
}

/** Stat cards with turmeric accent strip (visual-direction §3). */
export function MetricStrip({
  items,
}: {
  items: { label: string; value: string | number; icon?: IconName }[];
}) {
  return (
    <View style={{ flexDirection: "row", gap: 8 }}>
      {items.map((item) => (
        <Card
          key={item.label}
          style={{
            flex: 1,
            minWidth: 0,
            padding: 11,
            gap: 5,
            borderRadius: 14,
            borderTopWidth: 3,
            borderTopColor: colors.accent,
            backgroundColor: colors.surface,
          }}
        >
          {item.icon && (
            <Icon name={item.icon} size={18} color={colors.primary} />
          )}
          <Text style={[styles.muted, { fontSize: 11, lineHeight: 15 }]}>
            {item.label}
          </Text>
          <Text
            style={{
              fontFamily: displayFont,
              color: colors.inkHeading,
              fontWeight: "700",
              fontSize: 19,
              fontVariant: ["tabular-nums"],
            }}
          >
            {item.value}
          </Text>
        </Card>
      ))}
    </View>
  );
}

export function InfoRow({
  label,
  value,
  mono = false,
}: {
  label: string;
  value?: string | number;
  mono?: boolean;
}) {
  return (
    <View
      style={{
        flexDirection: "row",
        gap: 12,
        justifyContent: "space-between",
        paddingVertical: 8,
        borderBottomWidth: 1,
        borderStyle: "dashed",
        borderBottomColor: colors.line,
      }}
    >
      <Text style={styles.muted}>{label}</Text>
      <Text
        style={[
          mono ? styles.mono : styles.text,
          { fontWeight: "600", textAlign: "right", flex: 1 },
        ]}
      >
        {value ?? "—"}
      </Text>
    </View>
  );
}
