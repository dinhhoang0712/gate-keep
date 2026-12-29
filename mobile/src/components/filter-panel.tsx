import { useState, type PropsWithChildren } from "react";
import { View } from "react-native";
import { Button, Card } from "./ui-kit";

export function FilterPanel({
  children,
  title = "Bộ lọc",
  dark = false,
}: PropsWithChildren<{ title?: string; dark?: boolean }>) {
  const [open, setOpen] = useState(false);
  return (
    <View style={{ gap: 10 }}>
      <Button
        compact
        secondary
        dark={dark}
        icon="filter"
        title={open ? `Đóng ${title.toLowerCase()}` : title}
        onPress={() => setOpen(!open)}
      />
      {open && <Card dark={dark}>{children}</Card>}
    </View>
  );
}
