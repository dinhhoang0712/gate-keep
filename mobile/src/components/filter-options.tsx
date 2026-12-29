import { ScrollView, View, Pressable, Text } from "react-native";
import { Fonts } from "@/constants/theme";
import { colors } from "./ui-kit";

export function FilterOptions({
  label,
  value,
  options,
  onChange,
  disabled,
}: {
  label: string;
  value: string;
  options: readonly (readonly [string, string])[];
  onChange: (value: string) => void;
  disabled?: boolean;
}) {
  return (
    <View style={{ gap: 8 }}>
      <Text
        style={{
          fontFamily: Fonts?.sans,
          color: colors.muted,
          fontSize: 12,
          fontWeight: "600",
        }}
      >
        {label}
      </Text>
      <ScrollView
        horizontal
        showsHorizontalScrollIndicator={false}
        contentContainerStyle={{ gap: 7, paddingVertical: 2 }}
      >
        {options.map(([key, title]) => {
          const active = value === key;
          return (
            <Pressable
              key={key}
              accessibilityRole="button"
              accessibilityLabel={title}
              accessibilityState={{
                selected: active,
                disabled: !!disabled,
              }}
              disabled={disabled}
              onPress={() => onChange(key)}
              style={{
                minHeight: 38,
                justifyContent: "center",
                paddingHorizontal: 14,
                borderRadius: 999,
                borderWidth: 1.5,
                borderColor: active ? colors.primary : colors.lineStrong,
                backgroundColor: active ? colors.primary : colors.surface,
                opacity: disabled ? 0.5 : 1,
              }}
            >
              <Text
                style={{
                  fontFamily: Fonts?.sans,
                  fontSize: 12,
                  fontWeight: "600",
                  color: active ? "#ffffff" : colors.ink,
                }}
              >
                {title}
              </Text>
            </Pressable>
          );
        })}
      </ScrollView>
    </View>
  );
}
