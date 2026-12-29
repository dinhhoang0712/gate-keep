import { View } from "react-native";
import { Image } from "expo-image";
import Svg, {
  Circle,
  Defs,
  LinearGradient,
  Path,
  Rect,
  Stop,
} from "react-native-svg";
import { colors } from "./ui-kit";

export function AuthArtwork({
  kind = "concert",
}: {
  kind?: "concert" | "lock" | "mail" | "success" | "pending" | "failure";
}) {
  if (kind === "concert")
    return (
      <View
        style={{
          height: 152,
          marginVertical: 2,
          overflow: "hidden",
          borderRadius: 20,
          borderWidth: 1,
          borderColor: colors.line,
          backgroundColor: colors.primaryDeep,
        }}
      >
        <Image
          source={require("../../assets/gate-keep/concert.jpg")}
          contentFit="cover"
          style={{ width: "100%", height: "100%" }}
        />
        <View
          style={{
            position: "absolute",
            inset: 0,
            backgroundColor: colors.primaryDeepest,
            opacity: 0.28,
          }}
        />
        <View
          style={{
            position: "absolute",
            left: 14,
            bottom: 12,
            height: 4,
            width: 44,
            borderRadius: 2,
            backgroundColor: colors.accent,
          }}
        />
      </View>
    );
  return (
    <View
      accessibilityRole="image"
      accessibilityLabel={
        kind === "pending"
          ? "Kết quả đang chờ xác nhận"
          : kind === "failure"
            ? "Kết quả không thành công"
            : kind === "success"
              ? "Kết quả thành công"
              : "Minh họa bảo mật tài khoản"
      }
      style={{
        height: kind === "success" ? 116 : 172,
        alignItems: "center",
        justifyContent: "center",
      }}
    >
      <Svg width="100%" height="100%" viewBox="0 0 320 180">
        <Defs>
          <LinearGradient id="tealInk" x1="0" y1="0" x2="1" y2="1">
            <Stop stopColor="#2e96ab" />
            <Stop offset="1" stopColor="#0c6277" />
          </LinearGradient>
        </Defs>
        <Path
          d="M41 105C3 50 107 35 151 22s99 1 114 40 57 69-9 90S76 163 41 105"
          fill="#e8f5f8"
        />
        {kind === "lock" ? (
          <>
            <Rect
              x="195"
              y="66"
              width="72"
              height="57"
              rx="10"
              fill="#fdebb8"
              transform="rotate(-15 195 66)"
            />
            <Path
              d="M119 83V62c0-54 77-54 77 0v21"
              stroke="#0a4f60"
              strokeWidth="14"
              fill="none"
            />
            <Rect
              x="101"
              y="77"
              width="112"
              height="86"
              rx="18"
              fill="url(#tealInk)"
            />
            <Circle cx="157" cy="111" r="10" fill="#fdebb8" />
            <Path
              d="M157 116v18"
              stroke="#fdebb8"
              strokeWidth="9"
              strokeLinecap="round"
            />
          </>
        ) : kind === "mail" ? (
          <>
            <Path d="m72 76 86-52 91 52v77H72z" fill="#093e4b" />
            <Rect
              x="94"
              y="45"
              width="132"
              height="96"
              rx="10"
              fill="#ffffff"
            />
            <Path
              d="M111 63h94m-94 15h94"
              stroke="#e3ddd0"
              strokeWidth="5"
              strokeLinecap="round"
            />
            <Path d="m72 77 88 52 89-52v76H72z" fill="url(#tealInk)" />
            <Circle cx="161" cy="89" r="24" fill="#2b7a34" />
            <Path
              d="m150 89 8 8 16-19"
              fill="none"
              stroke="#ffffff"
              strokeWidth="6"
              strokeLinecap="round"
              strokeLinejoin="round"
            />
          </>
        ) : (
          <>
            <Circle
              cx="160"
              cy="91"
              r="59"
              fill={
                kind === "failure"
                  ? "#fdeeec"
                  : kind === "pending"
                    ? "#fff4dc"
                    : "#edf7ee"
              }
            />
            <Circle
              cx="160"
              cy="91"
              r="40"
              fill={
                kind === "failure"
                  ? "#b42318"
                  : kind === "pending"
                    ? "#a85d00"
                    : "#2b7a34"
              }
            />
            <Path
              d={
                kind === "failure"
                  ? "m145 76 30 30m0-30-30 30"
                  : kind === "pending"
                    ? "M160 66v25l17 12"
                    : "m138 91 16 16 30-35"
              }
              stroke="#ffffff"
              fill="none"
              strokeWidth="9"
              strokeLinecap="round"
              strokeLinejoin="round"
            />
          </>
        )}
        <Path
          d="m42 40 4 10 10 4-10 4-4 10-4-10-10-4 10-4m240 65 4 10 10 4-10 4-4 10-4-10-10-4 10-4"
          fill="#f2b93b"
        />
      </Svg>
    </View>
  );
}
