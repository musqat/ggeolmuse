import React, { useEffect, useRef, useState } from 'react';
import { init, dispose, LineType, TooltipShowRule, type Chart } from 'klinecharts';
import type { CandlestickChartData } from '../../types/ohlc';
import { IndicatorPanel } from './indicators/IndicatorPanel';
import { IndicatorSheet } from './indicators/IndicatorSheet';
import { parseLocalDate } from '../../utils/dateUtils';
import {
  DEFAULT_INDICATORS,
  MA_LINES,
  PANE_CALC_PARAMS,
  PANE_INDICATORS,
  type IndicatorKey,
  type IndicatorState,
  type PaneKey,
} from './indicators/indicators';

interface KLineChartComponentProps {
  // 바뀌면 그린 선을 지움(그리기 도구가 있는 화면)
  symbol?: string;
  data: CandlestickChartData[];
  showIndicatorPanel?: boolean;
  height?: number;
}

const MA_PANE_ID = 'candle_pane';


// 아래 패널 하나 높이(좁은 화면은 줄임)
const PANE_HEIGHT = 100;
const NARROW_PANE_HEIGHT = 80;
// 아래 패널 위 여백 px(범례 한 줄이 막대 · 선과 겹치지 않게)
const PANE_GAP = { top: 32 };

// 캔들 · 거래량 막대의 오름 · 내림 색(오름 빨강 · 내림 파랑)
const UP_COLOR = '#ef4444';
const DOWN_COLOR = '#3b82f6';

// 거래량 막대(캔들 색에 불투명도 70%)
const volumeBars = (noChangeColor: string) => [
  { upColor: `${UP_COLOR}b3`, downColor: `${DOWN_COLOR}b3`, noChangeColor },
];

// y축 현재가 표시(캔들과 같은 색)
const lastPriceMark = (noChangeColor: string) => ({
  last: { upColor: UP_COLOR, downColor: DOWN_COLOR, noChangeColor },
});

function convertData(data: CandlestickChartData[]) {
  return data.map(d => ({
    timestamp: parseLocalDate(d.time).getTime(),
    open: d.open,
    high: d.high,
    low: d.low,
    close: d.close,
    volume: d.volume ?? 0,
  }));
}

// 켜진 이동평균을 MA 지표 하나로(선 색은 지표 목록 색)
function maIndicator(state: IndicatorState) {
  const active = MA_LINES.filter(({ key }) => state[key]);
  return {
    name: 'MA',
    calcParams: active.map(({ period }) => period),
    styles: {
      lines: active.map(({ color }) => ({
        style: LineType.Solid,
        smooth: false,
        size: 1,
        color,
        dashedValue: [2, 2],
      })),
    },
  };
}

function getDarkStyles() {
  return {
    grid: {
      horizontal: { color: '#334155' },
      vertical: { color: '#334155' },
    },
    candle: {
      bar: {
        upColor: UP_COLOR,
        downColor: DOWN_COLOR,
        noChangeColor: '#94a3b8',
        upBorderColor: UP_COLOR,
        downBorderColor: DOWN_COLOR,
        noChangeBorderColor: '#94a3b8',
        upWickColor: UP_COLOR,
        downWickColor: DOWN_COLOR,
        noChangeWickColor: '#94a3b8',
      },
      priceMark: lastPriceMark('#94a3b8'),
      tooltip: {
        labels: ['T', 'O', 'H', 'L', 'C', 'V'],
        values: null,
        defaultValue: 'n/a',
      },
    },
    indicator: {
      bars: volumeBars('#94a3b8'),
      ohlc: {
        upColor: UP_COLOR,
        downColor: DOWN_COLOR,
        noChangeColor: '#94a3b8',
      },
    },
    xAxis: {
      axisLine: { color: '#475569' },
      tickLine: { color: '#475569' },
      tickText: { color: '#94a3b8' },
    },
    yAxis: {
      axisLine: { color: '#475569' },
      tickLine: { color: '#475569' },
      tickText: { color: '#94a3b8' },
    },
    separator: {
      color: '#334155',
    },
    crosshair: {
      horizontal: { line: { color: '#475569' }, text: { backgroundColor: '#334155', color: '#e2e8f0' } },
      vertical: { line: { color: '#475569' }, text: { backgroundColor: '#334155', color: '#e2e8f0' } },
    },
  };
}

function getLightStyles() {
  return {
    grid: {
      horizontal: { color: '#e2e8f0' },
      vertical: { color: '#e2e8f0' },
    },
    candle: {
      bar: {
        upColor: UP_COLOR,
        downColor: DOWN_COLOR,
        noChangeColor: '#64748b',
        upBorderColor: UP_COLOR,
        downBorderColor: DOWN_COLOR,
        noChangeBorderColor: '#64748b',
        upWickColor: UP_COLOR,
        downWickColor: DOWN_COLOR,
        noChangeWickColor: '#64748b',
      },
      priceMark: lastPriceMark('#64748b'),
    },
    indicator: {
      bars: volumeBars('#64748b'),
      ohlc: {
        upColor: UP_COLOR,
        downColor: DOWN_COLOR,
        noChangeColor: '#64748b',
      },
    },
    xAxis: {
      axisLine: { color: '#cbd5e1' },
      tickLine: { color: '#cbd5e1' },
      tickText: { color: '#64748b' },
    },
    yAxis: {
      axisLine: { color: '#cbd5e1' },
      tickLine: { color: '#cbd5e1' },
      tickText: { color: '#64748b' },
    },
    separator: {
      color: '#e2e8f0',
    },
    crosshair: {
      horizontal: { line: { color: '#94a3b8' }, text: { backgroundColor: '#f1f5f9', color: '#1e293b' } },
      vertical: { line: { color: '#94a3b8' }, text: { backgroundColor: '#f1f5f9', color: '#1e293b' } },
    },
  };
}

const DRAW_TOOLS = [
  { name: 'straightLine',           label: '╱', title: '추세선' },
  { name: 'horizontalStraightLine', label: '—', title: '수평선' },
  { name: 'verticalStraightLine',   label: '|', title: '수직선' },
  { name: 'fibonacciLine',          label: 'Fib', title: '피보나치' },
  { name: 'segment',                label: '↗', title: '선분' },
];

const isDark = () => document.documentElement.dataset.theme !== 'light';

const KLineChartComponent: React.FC<KLineChartComponentProps> = ({
  symbol,
  data,
  showIndicatorPanel = false,
  height = 600,
}) => {
  // 좁은 화면은 폭 기준으로 줄인 높이(600px 이면 화면을 다 차지)
  const [isNarrow, setIsNarrow] = useState(
    typeof window !== 'undefined' && window.innerWidth < 768
  );
  useEffect(() => {
    const onResize = () => setIsNarrow(window.innerWidth < 768);
    window.addEventListener('resize', onResize);
    return () => window.removeEventListener('resize', onResize);
  }, []);

  const chartContainerRef = useRef<HTMLDivElement>(null);
  const chartRef = useRef<Chart | null>(null);
  const panelIdsRef = useRef<Record<PaneKey, string | null>>({
    rsi: null,
    macd: null,
    kdj: null,
    vol: null,
  });

  // 다 그리지 않은 선
  const drawingRef = useRef<string | null>(null);
  const [activeTool, setActiveTool] = useState<string | null>(null);
  const [indicators, setIndicators] = useState<IndicatorState>(DEFAULT_INDICATORS);

  // height 는 거래량 패널 하나를 포함한 높이(아래 패널이 늘면 그만큼 키워 캔들 영역 유지)
  const paneHeight = isNarrow ? NARROW_PANE_HEIGHT : PANE_HEIGHT;
  const baseHeight = isNarrow ? Math.min(height, 380) : height;
  const paneCount = (Object.keys(PANE_INDICATORS) as PaneKey[]).filter((key) => indicators[key]).length;
  const chartHeight = baseHeight + paneHeight * (paneCount - 1);

  // 도구를 고르면 그리기 시작, 고른 도구를 다시 누르거나 다른 도구로 바꾸면 다 그리지 않은 선만 지움
  const startDrawing = (toolName: string) => {
    if (!chartRef.current) return;
    const unfinished = drawingRef.current;
    drawingRef.current = null;
    if (unfinished) chartRef.current.removeOverlay(unfinished);
    if (activeTool === toolName) {
      setActiveTool(null);
      return;
    }
    const id = chartRef.current.createOverlay({
      name: toolName,
      onDrawEnd: () => {
        drawingRef.current = null;
        setActiveTool(null);
        return false;
      },
      // 오른쪽 클릭으로 그리던 선을 지우면 도구 선택도 풂
      onRemoved: ({ overlay }) => {
        if (overlay.id === drawingRef.current) {
          drawingRef.current = null;
          setActiveTool(null);
        }
        return false;
      },
    });
    drawingRef.current = typeof id === 'string' ? id : null;
    setActiveTool(toolName);
  };

  const clearDrawings = () => {
    if (!chartRef.current) return;
    chartRef.current.removeOverlay();
    drawingRef.current = null;
    setActiveTool(null);
  };

  // 종목이 바뀌면 앞 종목에 그린 선 지우기
  useEffect(() => {
    clearDrawings();
  }, [symbol]);

  // 차트 만들기
  useEffect(() => {
    if (!chartContainerRef.current) return;

    // cleanup 때 ref 가 바뀌어 있을 수 있어 지금 값을 잡아 둠
    const container = chartContainerRef.current;

    const chart = init(container);

    if (!chart) {
      console.error('[KLineChart] init() returned null');
      return;
    }
    chartRef.current = chart;

    try {
      chart.setStyles(isDark() ? getDarkStyles() : getLightStyles());
    } catch (e) {
      console.warn('[KLineChart] setStyles failed:', e);
    }

    // 첫 데이터도 아래 데이터 effect 가 넣음(여기서 넣으면 data 가 의존성이 되어 바뀔 때마다 차트를 다시 만듦)

    // Default: MA20 + VOL (서브패널)
    try {
      chart.createIndicator(maIndicator(DEFAULT_INDICATORS), true, { id: MA_PANE_ID });
      const volHeight = window.innerWidth < 768 ? NARROW_PANE_HEIGHT : PANE_HEIGHT;
      panelIdsRef.current.vol = chart.createIndicator('VOL', false, { height: volHeight, gap: PANE_GAP });
    } catch (e) {
      console.warn('[KLineChart] createIndicator failed:', e);
    }

    // 컨테이너 폭이 바뀌면 캔버스 크기 다시 잡기(안 하면 화면 회전 · 지표 패널 변화 뒤 옛 크기로 남음)
    const observer = new ResizeObserver(() => {
      chartRef.current?.resize();
    });
    observer.observe(container);

    return () => {
      observer.disconnect();
      dispose(container);
      chartRef.current = null;
    };
  }, []);

  // 데이터 effect(같은 배열이면 다시 그리지 않음)
  useEffect(() => {
    const last = data[data.length - 1]?.close ?? 1;
    // 거래량은 정수
    chartRef.current?.setPriceVolumePrecision(last < 1 ? 6 : 2, 0);
    chartRef.current?.applyNewData(convertData(data));
  }, [data]);

  // 좁은 화면 범례는 십자선이 뜰 때만(여러 줄로 감겨 캔들을 덮음)
  useEffect(() => {
    const showRule = isNarrow ? TooltipShowRule.FollowCross : TooltipShowRule.Always;
    chartRef.current?.setStyles({ candle: { tooltip: { showRule } }, indicator: { tooltip: { showRule } } });
  }, [isNarrow]);

  // 높이가 바뀌면(모바일 ↔ 데스크탑, 아래 패널 수) 캔버스 다시 잡기(폭은 위 ResizeObserver)
  useEffect(() => {
    chartRef.current?.resize();
  }, [chartHeight]);

  // 테마 바꾸기
  useEffect(() => {
    const observer = new MutationObserver(() => {
      if (chartRef.current) {
        chartRef.current.setStyles(isDark() ? getDarkStyles() : getLightStyles());
      }
    });
    observer.observe(document.documentElement, { attributes: true, attributeFilter: ['data-theme'] });
    return () => observer.disconnect();
  }, []);

  // 지표 하나 켜고 끄기(next 는 바꾼 뒤 상태)
  const applyIndicator = (chart: Chart, key: IndicatorKey, next: IndicatorState) => {
    // MA 계열 — 한 번에 재생성
    if (MA_LINES.some((line) => line.key === key)) {
      chart.removeIndicator(MA_PANE_ID, 'MA');
      const ma = maIndicator(next);
      if (ma.calcParams.length > 0) {
        chart.createIndicator(ma, true, { id: MA_PANE_ID });
      }
      return;
    }

    if (key === 'ema') {
      if (next.ema) {
        chart.createIndicator({ name: 'EMA', calcParams: [12, 26] }, true, { id: MA_PANE_ID });
      } else {
        chart.removeIndicator(MA_PANE_ID, 'EMA');
      }
      return;
    }

    if (key === 'boll') {
      if (next.boll) {
        chart.createIndicator('BOLL', true, { id: MA_PANE_ID });
      } else {
        chart.removeIndicator(MA_PANE_ID, 'BOLL');
      }
      return;
    }

    const paneKey = key as PaneKey;
    const name = PANE_INDICATORS[paneKey];
    if (next[paneKey]) {
      const calcParams = PANE_CALC_PARAMS[paneKey];
      const indicator = calcParams ? { name, calcParams: [...calcParams] } : name;
      panelIdsRef.current[paneKey] = chart.createIndicator(indicator, false, { height: paneHeight, gap: PANE_GAP });
    } else if (panelIdsRef.current[paneKey]) {
      chart.removeIndicator(panelIdsRef.current[paneKey]!, name);
      panelIdsRef.current[paneKey] = null;
    }
  };

  // 차트는 setState 밖에서 바꿈(업데이터 함수는 StrictMode 에서 두 번 불려 패널이 두 번 생김)
  const toggleIndicator = (key: IndicatorKey) => {
    const chart = chartRef.current;
    if (!chart) return;
    const next = { ...indicators, [key]: !indicators[key] };
    applyIndicator(chart, key, next);
    setIndicators(next);
  };

  return (
    <div className="w-full">
      {showIndicatorPanel && <IndicatorSheet indicators={indicators} onToggle={toggleIndicator} />}
      <div className="flex w-full relative">
        {/* 드로잉 툴바 (왼쪽 세로) */}
        <div
          className="flex-shrink-0 w-9 bg-surface border-r border-line/60 flex flex-col items-center py-2 gap-1"
          style={{ height: chartHeight }}
        >
          {DRAW_TOOLS.map(tool => (
            <button
              key={tool.name}
              title={tool.title}
              aria-pressed={activeTool === tool.name}
              onClick={() => startDrawing(tool.name)}
              className={`w-7 h-7 rounded text-[12px] font-mono flex items-center justify-center transition-colors
                ${activeTool === tool.name
                  ? 'bg-brand text-brand-ink'
                  : 'text-tx-3 hover:bg-hover hover:text-tx-1'
                }`}
            >
              {tool.label}
            </button>
          ))}
          <div className="border-t border-line/60 w-5 my-1" />
          <button
            title="전체 삭제"
            onClick={clearDrawings}
            className="w-7 h-7 rounded text-[11px] flex items-center justify-center text-tx-3 hover:bg-danger/15 hover:text-danger transition-colors"
          >
            ✕
          </button>
        </div>

        {/* 차트 영역 */}
        <div className="flex-1 min-w-0">
          <div ref={chartContainerRef} style={{ width: '100%', height: chartHeight }} />
        </div>

        {showIndicatorPanel && (
          <IndicatorPanel indicators={indicators} onToggle={toggleIndicator} height={chartHeight} />
        )}
      </div>
    </div>
  );
};

export default KLineChartComponent;
