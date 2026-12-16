import type { MaCrossStrategyRequest, PartialTakeProfitRequest, StrategyResponse, TrailingStopRequest } from '@services/api';
import { type PreparedRun, withSource } from './types';
import type { BandSetting } from '../shared/maBand';
import type { SellRules } from '../shared/backtestDisplay';

interface StrategyRunInput<T extends PreparedRun['params']> {
  request: T;
  call: (request: T) => Promise<{ data: StrategyResponse }>;
  mode: 'dca' | 'conditional' | 'ma-cross' | 'ma-band';
  fxMode: PreparedRun['fxMode'];
  failureMessage: string;
  // 결과에 같이 담는 요청의 예산
  budget?: number;
  // 결과에 같이 담는 요청의 이동평균 짧은 · 긴 기간
  windows?: { short: number; long: number };
  // 결과에 같이 담는 이동평균 교차 요청(기간 민감도 격자)
  maCrossRequest?: MaCrossStrategyRequest;
  // 결과에 같이 담는 요청의 밴드 평균 기간 · 위 · 아래 비율
  band?: BandSetting;
  // 결과에 같이 담는 요청에서 켠 트레일링 스탑 · 부분 익절
  sellRules?: SellRules;
}

// 트레일링 하락 비율 · 부분 익절 단계가 있으면 그 규칙을 켠 것으로
export const sellRulesOf = (request: TrailingStopRequest & PartialTakeProfitRequest): SellRules => ({
  trailing: request.trailingStopRate != null,
  partial: Boolean(request.partialTakeProfits?.length),
});

// 적립식 · 조건부 · 이동평균 · 밴드 실행 준비(결과에 모드 태그, 이력은 전략 시뮬레이션)
export const strategyRun = <T extends PreparedRun['params']>({
  request,
  call,
  mode,
  fxMode,
  failureMessage,
  budget,
  windows,
  maCrossRequest,
  band,
  sellRules,
}: StrategyRunInput<T>): PreparedRun => ({
  execute: async (source) => ({
    ...(await call(withSource(request, source))).data,
    mode,
    ...(budget !== undefined && { budget }),
    ...(windows && { windows }),
    ...(maCrossRequest && { maCrossRequest }),
    ...(band && { band }),
    ...(sellRules && { sellRules }),
  }),
  mode,
  historyType: 'STRATEGY_SIMULATION',
  params: request,
  fxMode,
  failureMessage,
});
