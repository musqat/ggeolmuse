import type { ReactNode } from 'react';
import type { BacktestHistoryDto } from '@services/api';
import type { BacktestMode, BacktestResult } from '../shared/backtestDisplay';
import type { PeriodState } from '../settings/period';
import type { BacktestOptionsState } from '../shared/backtestOptions';
import type { ModeSummary } from '../settings/SettingsSummary';
import type { TaxSaleControl } from '../shared/taxSale';

export type RunMode = BacktestMode;

// 실행 순간에 정하는 값
export interface RunContext {
  // 빈 종료일 · 매도일을 채우고 단순 매수일이 과거인지 본다 (YYYY-MM-DD, 로컬 날짜)
  today: string;
}

// 검사를 통과한 요청 또는 alert 문구
export type BuildResult<T> = { request: T } | { error: string };

// 설정을 가져온 곳(기록의 출처 칸)
export type RunSource = 'recommend';

// 요청에 출처를 실음(없으면 그대로)
export const withSource = <T extends object>(request: T, source?: RunSource): T =>
  source ? { ...request, source } : request;

export interface PreparedRun {
  // API 호출 + mode 태그(출처를 받으면 요청에 실음)
  execute: (source?: RunSource) => Promise<BacktestResult>;
  // 로컬 기록에 남기는 모드
  mode: RunMode;
  historyType: BacktestHistoryDto['backtestType'];
  // 비로그인 로컬 히스토리에 저장할 요청
  params: object;
  fxMode: 'auto' | 'manual';
  failureMessage: string;
}

export type Prepared = PreparedRun | { error: string };

// 실행할 때의 종목 · 시작일 · 종료일(비우면 오늘)
export interface RunInputs {
  symbol: string;
  start: string;
  end: string;
}

// 모드가 같이 쓰는 종목(종목 비교는 담을 때만) · 기간 · 세부 설정
export interface SharedModeProps {
  symbol: string;
  setSymbol: (symbol: string) => void;
  supportedSymbols: string[];
  period: PeriodState;
  options: BacktestOptionsState;
  // 세부 설정을 열고 환율 직접 입력의 매수 환율 칸으로
  openManualFx: () => void;
  // 로그인했는지(이동평균 교차 결과의 기간 민감도 탭)
  isAuthenticated: boolean;
}

export interface ModeController {
  id: RunMode;
  // 모드 고르기 이름
  label: string;
  // 모드 칩 아래 한 줄 설명
  description: string;
  // 상세 차트 보기 링크
  showsChartLink: boolean;
  form: ReactNode;
  summary: ModeSummary;
  // 실행을 막는 칸 오류 수
  errorCount: number;
  // 세부 설정의 배당 재투자를 못 쓰는지
  reinvestLocked?: boolean;
  // 배당 칸 안내(막혔으면 막힌 까닭)
  reinvestNote?: string;
  // 세부 설정의 양도세 낼 현금이 모자랄 때 고르기(없으면 칸 없음)
  taxSale?: TaxSaleControl;
  // 세부 설정의 연말 정리 칩을 보이는지
  harvest?: boolean;
  // 직전 설정 · 설정 초기화가 저장하는 이 모드의 값
  saved: object;
  // 저장한 값(없거나 모양이 다른 칸은 기본값)
  load: (saved: unknown) => void;
  // 이 모드로 바꿀 때
  onEnter?: () => void;
  prepare: (ctx: RunContext) => Prepared;
  // 다른 모드 결과면 null(종목 · 기간은 실행할 때 값)
  renderResult: (result: BacktestResult, inputs: RunInputs) => ReactNode;
}
