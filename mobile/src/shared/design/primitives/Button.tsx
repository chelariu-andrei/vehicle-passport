import { ActivityIndicator, Pressable } from "react-native";

import { useTheme } from "../theme";
import { tokens, type ColorName } from "../tokens.generated";
import { Icon, type IconName } from "./Icon";
import { Text } from "./Text";

type Props = {
  kind?: "primary" | "secondary" | "danger" | "quiet";
  title: string;
  onPress: () => void;
  disabled?: boolean;
  loading?: boolean;
  icon?: IconName;
  /** Only for `quiet`: draws the text in the danger colour. */
  danger?: boolean;
  /** Full width. Defaults to false; ActionBar passes true. */
  fill?: boolean;
};

export const MIN_TOUCH = 48;
export const BUTTON_HEIGHT = 52;

export function Button({
  kind = "primary",
  title,
  onPress,
  disabled = false,
  loading = false,
  icon,
  danger = false,
  fill = false,
}: Props) {
  const { colors } = useTheme();
  const inactive = disabled || loading;
  const text: ColorName =
    kind === "primary"
      ? "on-brand"
      : kind === "danger" || (kind === "quiet" && danger)
        ? "danger"
        : kind === "quiet"
          ? "brand"
          : "ink";
  const border = kind === "danger" ? colors.danger : colors["line-strong"];

  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={title}
      accessibilityState={{ disabled: inactive, busy: loading }}
      disabled={inactive}
      onPress={() => {
        if (!inactive) onPress();
      }}
      style={({ pressed }) => [
        {
          minHeight: kind === "quiet" ? MIN_TOUCH : BUTTON_HEIGHT,
          alignSelf: fill ? "stretch" : undefined,
          minWidth: MIN_TOUCH,
          paddingHorizontal: tokens.space["space-5"],
          paddingVertical: tokens.space["space-3"],
          flexDirection: "row",
          alignItems: "center",
          justifyContent: "center",
          gap: tokens.space["space-2"],
          opacity: inactive && !loading ? 0.5 : pressed ? 0.85 : 1,
        },
        kind === "primary"
          ? {
              backgroundColor: colors.brand,
              borderRadius: tokens.radius["radius-pill"],
            }
          : kind === "quiet"
            ? { borderRadius: tokens.radius["radius-md"] }
            : {
                borderWidth: 1,
                borderColor: border,
                borderRadius: tokens.radius["radius-pill"],
              },
      ]}
    >
      {loading ? (
        <ActivityIndicator color={colors[text]} />
      ) : icon ? (
        <Icon name={icon} size={20} color={text} />
      ) : null}
      <Text
        variant="label"
        color={text}
        style={
          kind === "quiet"
            ? { fontSize: 15, lineHeight: 20 }
            : { fontSize: 16, lineHeight: 22 }
        }
      >
        {title}
      </Text>
    </Pressable>
  );
}
