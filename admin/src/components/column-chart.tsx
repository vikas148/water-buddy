'use client';

import { useState } from 'react';

export interface Point {
  label: string;
  value: number;
}

const HEIGHT = 160;
const LEFT = 36;
const BOTTOM = 22;
const TOP = 8;

/** Clean tick steps: 1, 2, 5, 10, 20, 50... */
function niceMax(max: number) {
  if (max <= 4) return 4;
  const step = 10 ** Math.floor(Math.log10(max));
  for (const m of [1, 2, 2.5, 5, 10]) if (m * step >= max) return m * step;
  return 10 * step;
}

/**
 * One series of columns over days. Thin columns with rounded tops on a single baseline,
 * hairline gridlines, a tooltip per column and a table view (see the dataviz skill).
 */
export function ColumnChart({
  title,
  points,
  unit,
  color = '#2563eb',
  period = 'Day',
  axisLabel = (label: string) => label.slice(5),
  format = (v: number) => v.toLocaleString(),
}: {
  title: string;
  points: Point[];
  unit: string;
  color?: string;
  /** What one column is: "Day", "Month", "Hour". */
  period?: string;
  /** The short label under the axis. */
  axisLabel?: (label: string) => string;
  format?: (value: number) => string;
}) {
  const [hover, setHover] = useState<number | null>(null);
  const [table, setTable] = useState(false);
  const width = 640;
  const plotW = width - LEFT - 4;
  const plotH = HEIGHT - TOP - BOTTOM;
  const max = niceMax(Math.max(0, ...points.map((p) => p.value)));
  const ticks = [0, max / 2, max];
  const slot = plotW / Math.max(points.length, 1);
  const barW = Math.min(24, slot - 2);
  const y = (v: number) => TOP + plotH - (v / max) * plotH;

  return (
    <div>
      <div className="mb-2 flex items-baseline justify-between">
        <h3 className="text-sm font-medium text-slate-800">{title}</h3>
        <button onClick={() => setTable((t) => !t)} className="text-xs text-blue-700 hover:underline">
          {table ? 'Show chart' : 'Show table'}
        </button>
      </div>
      {table ? (
        <div className="max-h-48 overflow-auto rounded-lg ring-1 ring-slate-200">
          <table className="w-full text-sm tabular-nums">
            <thead className="sticky top-0 bg-slate-50 text-left text-xs text-slate-500">
              <tr>
                <th className="px-3 py-1.5 font-medium">{period}</th>
                <th className="px-3 py-1.5 text-right font-medium">{unit}</th>
              </tr>
            </thead>
            <tbody>
              {[...points].reverse().map((p) => (
                <tr key={p.label} className="border-t border-slate-100">
                  <td className="px-3 py-1">{p.label}</td>
                  <td className="px-3 py-1 text-right">{format(p.value)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ) : (
        <div className="relative">
          <svg viewBox={`0 0 ${width} ${HEIGHT}`} className="w-full" role="img" aria-label={`${title}, ${points.length} ${period.toLowerCase()}s`}>
            {ticks.map((t) => (
              <g key={t}>
                <line x1={LEFT} x2={width} y1={y(t)} y2={y(t)} stroke="#e2e8f0" strokeWidth={1} />
                <text x={LEFT - 6} y={y(t)} textAnchor="end" dominantBaseline="middle" className="fill-slate-500 text-[10px] tabular-nums">
                  {format(t)}
                </text>
              </g>
            ))}
            {points.map((p, i) => {
              const x = LEFT + i * slot + (slot - barW) / 2;
              const h = (p.value / max) * plotH;
              const r = Math.min(4, h / 2, barW / 2);
              const top = y(p.value);
              const base = TOP + plotH;
              return (
                <g key={p.label} onMouseEnter={() => setHover(i)} onMouseLeave={() => setHover(null)}>
                  {/* Hit target: the whole slot, taller than the column. */}
                  <rect x={LEFT + i * slot} y={TOP} width={slot} height={plotH} fill="transparent" />
                  {h > 0 && (
                    <path
                      d={`M${x},${base} V${top + r} Q${x},${top} ${x + r},${top} H${x + barW - r} Q${x + barW},${top} ${x + barW},${top + r} V${base} Z`}
                      fill={color}
                      opacity={hover === null || hover === i ? 1 : 0.55}
                    />
                  )}
                </g>
              );
            })}
            {[0, Math.floor(points.length / 2), points.length - 1].filter((i, n, a) => points[i] && a.indexOf(i) === n).map((i) => (
              <text key={i} x={LEFT + i * slot + slot / 2} y={HEIGHT - 6} textAnchor="middle" className="fill-slate-500 text-[10px]">
                {axisLabel(points[i].label)}
              </text>
            ))}
          </svg>
          {hover !== null && points[hover] && (
            <div
              className="pointer-events-none absolute -translate-x-1/2 rounded-lg bg-slate-900 px-2 py-1 text-xs whitespace-nowrap text-white shadow"
              style={{ left: `${((LEFT + hover * slot + slot / 2) / width) * 100}%`, top: 0 }}
            >
              {points[hover].label}: <span className="font-semibold">{format(points[hover].value)}</span> {unit}
            </div>
          )}
        </div>
      )}
    </div>
  );
}
