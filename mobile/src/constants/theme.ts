/**
 * Gate-Keep "Giấy & Mực" (Paper & Ink) theme tokens — synchronized with frontend/src/index.css (DEC-M15).
 */

import '@/global.css';

import { Platform } from 'react-native';

export const Colors = {
  light: {
    text: '#1b1814',
    background: '#f8f5ef',
    backgroundElement: '#ffffff',
    backgroundSelected: '#e8f5f8',
    textSecondary: '#554e41',
  },
  dark: {
    text: '#f3f1ec',
    background: '#0d1518',
    backgroundElement: '#16222a',
    backgroundSelected: '#2a3b46',
    textSecondary: '#a9b8c0',
  },
} as const;

export type ThemeColor = keyof typeof Colors.light & keyof typeof Colors.dark;

export const Fonts = Platform.select({
  ios: {
    sans: 'System',
    display: 'Georgia',
    serif: 'Georgia',
    rounded: 'System',
    mono: 'Menlo',
  },
  android: {
    sans: 'sans-serif',
    display: 'serif',
    serif: 'serif',
    rounded: 'sans-serif',
    mono: 'monospace',
  },
  web: {
    sans: "'Be Vietnam Pro', 'Segoe UI', system-ui, sans-serif",
    display: "'Fraunces', Georgia, 'Times New Roman', serif",
    serif: "'Fraunces', Georgia, 'Times New Roman', serif",
    rounded: "'Be Vietnam Pro', system-ui, sans-serif",
    mono: "ui-monospace, 'Cascadia Mono', Consolas, monospace",
  },
  default: {
    sans: 'sans-serif',
    display: 'serif',
    serif: 'serif',
    rounded: 'sans-serif',
    mono: 'monospace',
  },
});

export const Spacing = {
  half: 2,
  one: 4,
  two: 8,
  three: 16,
  four: 24,
  five: 32,
  six: 64,
} as const;

export const BottomTabInset = Platform.select({ ios: 50, android: 80 }) ?? 0;
export const MaxContentWidth = 800;
