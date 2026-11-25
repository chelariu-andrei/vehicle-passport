import { useState } from 'react';
import { View, type LayoutChangeEvent } from 'react-native';
import Svg, { Circle, Line, Polyline, Text as SvgText } from 'react-native-svg';

import { useTheme } from '@/shared/design';

import type { ChartPoint } from '../../model/chartData';

type Props = {
  series: ChartPoint[];
  /** The numbers in words, for screen readers: the chart itself is not the only carrier of meaning. */
  ariaSummary: string;
  onPointPress?: (index: number) => void;
  /** A dashed reference line with its label (such as "avg 6.5"). */
  average?: { value: number; label: string };
  /** How the newest point's value is written; one decimal by default. */
  format?: (value: number) => string;
  height?: number;
};

const PAD_X = 12;
const PAD_Y = 22;
const HIT_RADIUS = 18;

/** A 2 pt line with dots, the newest one marked and labelled. No chart library: scaled to the data's own min and max. */
export function LineChart({ series, ariaSummary, onPointPress, average, format = (v) => v.toFixed(1), height = 160 }: Props) {
  const { colors } = useTheme();
  const [width, setWidth] = useState(320);
  const onLayout = (e: LayoutChangeEvent) => setWidth(Math.max(120, e.nativeEvent.layout.width));

  const xs = series.map((p) => p.x);
  const ys = [...series.map((p) => p.y), ...(average ? [average.value] : [])];
  const [x0, x1] = [Math.min(...xs), Math.max(...xs)];
  let [y0, y1] = [Math.min(...ys), Math.max(...ys)];
  if (y0 === y1) [y0, y1] = [y0 - 1, y1 + 1];
  const px = (x: number) => (x1 === x0 ? width / 2 : PAD_X + ((x - x0) / (x1 - x0)) * (width - 2 * PAD_X));
  const py = (y: number) => height - PAD_Y - ((y - y0) / (y1 - y0)) * (height - 2 * PAD_Y);
  const line = series.map((p) => `${px(p.x)},${py(p.y)}`).join(' ');
  const newest = series.length > 0 ? series[series.length - 1] : null;

  return (
    <View accessible accessibilityLabel={ariaSummary} onLayout={onLayout} style={{ height }}>
      <Svg width={width} height={height}>
        <Line x1={PAD_X} y1={height - PAD_Y} x2={width - PAD_X} y2={height - PAD_Y} stroke={colors.line} strokeWidth={1} />
        {average ? (
          <>
            <Line
              testID="chart-average-line"
              x1={PAD_X}
              y1={py(average.value)}
              x2={width - PAD_X}
              y2={py(average.value)}
              stroke={colors['ink-muted']}
              strokeWidth={1.5}
              strokeDasharray="4 4"
            />
            <SvgText testID="chart-average-label" x={width - PAD_X} y={py(average.value) - 5} fontSize={11} fill={colors['ink-muted']} textAnchor="end">
              {average.label}
            </SvgText>
          </>
        ) : null}
        {series.length > 1 ? <Polyline points={line} fill="none" stroke={colors.brand} strokeWidth={2} strokeLinejoin="round" strokeLinecap="round" /> : null}
        {series.map((p, i) => (
          <Circle
            key={`${p.x}-${i}`}
            cx={px(p.x)}
            cy={py(p.y)}
            r={p.flagged ? 6 : p === newest ? 5 : 3.5}
            fill={p.flagged ? colors.warning : colors.brand}
          />
        ))}
        {newest ? (
          <SvgText
            testID="chart-latest-label"
            x={px(newest.x)}
            y={py(newest.y) + 20}
            fontSize={12}
            fontWeight="700"
            fill={colors.ink}
            textAnchor={px(newest.x) > width / 2 ? 'end' : 'start'}
          >
            {format(newest.y)}
          </SvgText>
        ) : null}
        {/* Generous invisible targets over the dots, so a thumb can hit a 3 pt dot. */}
        {onPointPress
          ? series.map((p, i) => (
              <Circle key={`hit-${p.x}-${i}`} testID={`chart-point-${i}`} cx={px(p.x)} cy={py(p.y)} r={HIT_RADIUS} fill="transparent" onPress={() => onPointPress(i)} />
            ))
          : null}
        {series.length > 0 ? (
          <>
            <SvgText x={PAD_X} y={10} fontSize={11} fill={colors['ink-muted']}>{Number(y1.toFixed(1))}</SvgText>
            <SvgText x={PAD_X} y={height - 2} fontSize={11} fill={colors['ink-muted']}>{Number(y0.toFixed(1))}</SvgText>
          </>
        ) : null}
      </Svg>
    </View>
  );
}
