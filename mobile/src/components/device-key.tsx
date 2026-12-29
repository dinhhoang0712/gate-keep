import { useState } from "react";
import { Text, View } from "react-native";
import * as Clipboard from "expo-clipboard";
import { Body, Button, Feedback, Notice, colors, styles } from "./ui-kit";
import { BottomSheet } from "./bottom-sheet";
import { messageOf } from "@/lib/types";

export function DeviceKey({
  value,
  onClose,
}: {
  value: string;
  onClose: () => void;
}) {
  const [notice, setNotice] = useState("");
  const [error, setError] = useState("");
  return (
    <BottomSheet title="Khóa thiết bị mới" close={onClose}>
      <Body>Khóa chỉ hiển thị lần này. Sao chép và lưu trước khi đóng.</Body>
      <View
        style={{
          backgroundColor: colors.sunken,
          borderWidth: 1,
          borderStyle: "dashed",
          borderColor: colors.lineStrong,
          borderRadius: 10,
          padding: 12,
        }}
      >
        <Text
          selectable
          accessibilityLabel="Khóa thiết bị mới"
          style={styles.mono}
        >
          {value}
        </Text>
      </View>
      <Feedback message={error} />
      {!!notice && <Notice success>{notice}</Notice>}
      <Button
        title="Sao chép khóa thiết bị"
        onPress={async () => {
          setError("");
          try {
            if (
              !(await Clipboard.setStringAsync(value, {
                android: { isSensitive: true },
              }))
            )
              throw new Error(
                "Không thể sao chép. Hãy chọn và sao chép khóa trong ô trên.",
              );
            setNotice("Đã sao chép khóa thiết bị.");
          } catch (error) {
            setError(messageOf(error));
          }
        }}
      />
      <Button secondary title="Đã lưu khóa, đóng" onPress={onClose} />
    </BottomSheet>
  );
}
