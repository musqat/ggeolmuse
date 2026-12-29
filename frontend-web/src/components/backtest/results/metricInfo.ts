import type { PerformanceMetrics, RelativeMetrics } from '../../../services/api';
import { hasValue } from '../../../utils/gainLoss';
import { formatPercent, formatSigned, NO_VALUE } from '../../../utils/format';

type MaybeNumber = number | null | undefined;

export interface MetricInfo<Source> {
  label: string;
  pick: (source: Source) => MaybeNumber;
  format: (value: number) => string;
  // 지표의 뜻
  meaning: string;
  // 이 값이면 어떻다는 풀이
  reading: (value: number) => string;
}

const ratio = (value: number) => value.toFixed(2);
const signedPercent = (value: number) => formatSigned(value, formatPercent);
const size = (value: number) => formatPercent(Math.abs(value));
const LOW_RETURN = '연 3% 이자보다 못 벌었음';

const longText = (days: number) => {
  if (days < 60) return `${days}일`;
  const months = Math.round(days / 30.44);
  return `약 ${months < 24 ? `${months}개월` : `${(days / 365.25).toFixed(1)}년`}`;
};

const cagr: MetricInfo<PerformanceMetrics> = {
  label: '연평균',
  pick: (m) => m.cagr,
  format: signedPercent,
  meaning: '돈이 1년에 평균 몇 %씩 불었는지. 앞 해에 번 돈까지 함께 굴린 값',
  reading: (v) => (v < 0 ? `해마다 평균 ${size(v)}씩 줄어든 셈` : `해마다 평균 ${size(v)}씩 늘어난 셈`),
};
const mdd: MetricInfo<PerformanceMetrics> = {
  label: '최대 낙폭',
  pick: (m) => m.mdd,
  format: formatPercent,
  meaning: '가장 높았던 때부터 가장 많이 떨어진 폭. 0에 가까울수록 좋음',
  reading: (v) => (v === 0 ? '기간 중 떨어진 적이 없음' : `가장 나쁠 때 ${size(v)} 떨어졌음`),
};
const longestDrawdown: MetricInfo<PerformanceMetrics> = {
  label: '가장 긴 낙폭 기간',
  pick: (m) => m.longestDrawdownDays,
  format: (v) => `${v}일`,
  meaning: '떨어진 뒤 앞서 가장 높았던 값을 되찾기까지 가장 오래 걸린 날수. 짧을수록 좋음',
  reading: (v) => (v === 0 ? '기간 중 떨어진 적이 없음' : `길게는 ${longText(v)} 동안 가장 높았던 값보다 낮았음`),
};
const volatility: MetricInfo<PerformanceMetrics> = {
  label: '변동성(연)',
  pick: (m) => m.volatility,
  format: formatPercent,
  meaning: '가격이 평소 얼마나 크게 오르내리는지. 낮을수록 안정적',
  reading: (v) => `3년 가운데 2년쯤은 평균에서 위아래 ${size(v)} 안에서 움직이는 정도`,
};
const sharpe: MetricInfo<PerformanceMetrics> = {
  label: '샤프 비율',
  pick: (m) => m.sharpe,
  format: ratio,
  meaning: '가격이 오르내린 폭에 비해 수익을 얼마나 냈는지. 높을수록 좋고 1을 넘으면 좋은 편',
  reading: (v) => (v >= 1 ? '오르내린 폭보다 수익이 커서 좋은 편' : v >= 0 ? '수익에 비해 오르내린 폭이 큼' : LOW_RETURN),
};
const sortino: MetricInfo<PerformanceMetrics> = {
  label: '소르티노 비율',
  pick: (m) => m.sortino,
  format: ratio,
  meaning: '가격이 떨어진 폭에 비해 수익을 얼마나 냈는지. 오른 날의 변동은 위험으로 보지 않음. 높을수록 좋음',
  reading: (v) => (v >= 1 ? '떨어진 폭보다 수익이 큼' : v >= 0 ? '수익에 비해 떨어진 폭이 큼' : LOW_RETURN),
};
const calmar: MetricInfo<PerformanceMetrics> = {
  label: '칼마 비율',
  pick: (m) => m.calmar,
  format: ratio,
  meaning: '가장 크게 떨어졌을 때의 폭에 비해 1년에 얼마나 벌었는지. 높을수록 좋음',
  reading: (v) => (v < 0 ? '1년 평균이 손실' : `가장 크게 떨어진 폭의 ${Math.round(v * 100)}%를 1년에 벌었음`),
};

export const RETURN_AND_RISK = [cagr, mdd, longestDrawdown, volatility];
export const RETURN_FOR_RISK = [sharpe, sortino, calmar];
// 비교 결과 상세의 위험 칸(연평균 · 최대 낙폭은 표에 있음)
export const RISK_ONLY = [volatility, sharpe, sortino, calmar, longestDrawdown];

const correlationReading = (v: number) => {
  if (v >= 0.8) return '지수와 거의 같은 방향으로 움직였음';
  if (v >= 0.4) return '지수와 대체로 같은 방향으로 움직였음';
  return v > -0.4 ? '지수와 거의 따로 움직였음' : '지수와 반대로 움직인 편';
};

export const RELATIVE: MetricInfo<RelativeMetrics>[] = [
  {
    label: '베타',
    pick: (m) => m.beta,
    format: ratio,
    meaning: '지수가 움직일 때 얼마나 크게 따라 움직이는지. 1이면 지수만큼, 1보다 크면 더 크게 움직임',
    reading: (v) => `지수가 1% 오르면 평균 ${size(v)} ${v < 0 ? '내리는' : '오르는'} 편`,
  },
  {
    label: '알파(연)',
    pick: (m) => m.alpha,
    format: signedPercent,
    meaning: '지수를 따라 움직인 몫을 빼고 1년에 더 번 수익. 0보다 크면 지수 덕이 아닌 수익이 있음. 날마다 수익률의 평균으로 계산해 맨 위 연평균과 방향이 다를 수 있음',
    reading: (v) => `지수를 따라 움직인 몫보다 1년에 ${size(v)} ${v < 0 ? '낮은' : '높은'} 편`,
  },
  {
    label: '상관계수',
    pick: (m) => m.correlation,
    format: ratio,
    meaning: '지수와 얼마나 같은 방향으로 움직이는지. 1이면 똑같이, 0이면 따로, -1이면 반대로 움직임',
    reading: correlationReading,
  },
  {
    label: '추적 오차(연)',
    pick: (m) => m.trackingError,
    format: formatPercent,
    meaning: '지수와 수익률이 얼마나 벌어지는지. 작을수록 지수와 비슷하게 움직임',
    reading: (v) => `3년 가운데 2년쯤은 지수와 벌어진 차이가 평소에서 위아래 ${size(v)} 안쪽인 정도`,
  },
  {
    label: '정보 비율',
    pick: (m) => m.informationRatio,
    format: ratio,
    meaning: '지수와 다르게 움직인 폭에 비해 지수보다 얼마나 더 벌었는지. 높을수록 좋음. 날마다 수익률의 평균으로 계산해 맨 위 연평균과 방향이 다를 수 있음',
    reading: (v) => (v >= 0.5 ? '지수를 앞선 몫이 다르게 움직인 폭에 비해 큰 편' : v >= 0 ? '지수를 앞선 몫이 다르게 움직인 폭에 비해 작음' : '지수보다 못한 편'),
  },
];

export const metricText = <Source>(info: MetricInfo<Source>, source: Source | null | undefined) => {
  const value = source ? info.pick(source) : null;
  return hasValue(value) ? info.format(value) : NO_VALUE;
};

// ⓘ 에 띄울 뜻과 이 결과의 값 풀이(값이 없으면 뜻만)
export const metricLines = <Source>(info: MetricInfo<Source>, source: Source | null | undefined) => {
  const value = source ? info.pick(source) : null;
  return hasValue(value) ? [info.meaning, `${info.format(value)}: ${info.reading(value)}`] : [info.meaning];
};
