import type { PropsWithChildren } from "react";
import { Modal, Pressable, ScrollView, Text, View } from "react-native";
import { SafeAreaView } from "react-native-safe-area-context";
import { Fonts } from "@/constants/theme";
import { Icon } from "./gate-keep-icons";
import { colors } from "./ui-kit";

export function BottomSheet({
  children,
  title,
  close,
  busy = false,
}: PropsWithChildren<{ title: string; close: () => void; busy?: boolean }>) {
  return (
    <Modal
      transparent
      animationType="slide"
      visible
      onRequestClose={() => {
        if (!busy) close();
      }}
    >
      <View
        style={{
          flex: 1,
          justifyContent: "flex-end",
          backgroundColor: colors.overlay,
        }}
      >
        <Pressable
          accessibilityLabel="Đóng bảng thao tác"
          accessibilityRole="button"
          disabled={busy}
          onPress={close}
          style={{ position: "absolute", inset: 0 }}
        />
        <SafeAreaView
          edges={["bottom"]}
          style={{
            backgroundColor: colors.background,
            width: "100%",
            maxWidth: 600,
            alignSelf: "center",
            maxHeight: "90%",
            borderTopLeftRadius: 24,
            borderTopRightRadius: 24,
            borderTopWidth: 1,
            borderColor: colors.line,
          }}
        >
          <View
            style={{
              width: 42,
              height: 4,
              backgroundColor: colors.lineStrong,
              alignSelf: "center",
              borderRadius: 2,
              marginTop: 10,
            }}
          />
          <View
            style={{
              padding: 18,
              paddingBottom: 14,
              flexDirection: "row",
              alignItems: "center",
              gap: 12,
              borderBottomWidth: 1,
              borderStyle: "dashed",
              borderBottomColor: colors.lineStrong,
            }}
          >
            <Text
              accessibilityRole="header"
              style={{
                flex: 1,
                fontFamily: Fonts?.display,
                color: colors.inkHeading,
                fontSize: 19,
                fontWeight: "700",
              }}
            >
              {title}
            </Text>
            <Pressable
              disabled={busy}
              accessibilityLabel={`Đóng ${title.toLowerCase()}`}
              accessibilityRole="button"
              hitSlop={10}
              onPress={close}
              style={{
                padding: 6,
                borderRadius: 999,
                backgroundColor: colors.sunken,
              }}
            >
              <Icon name="close" size={18} color={colors.ink} />
            </Pressable>
          </View>
          <ScrollView
            keyboardShouldPersistTaps="handled"
            contentContainerStyle={{ padding: 18, gap: 14 }}
          >
            {children}
          </ScrollView>
        </SafeAreaView>
      </View>
    </Modal>
  );
}
