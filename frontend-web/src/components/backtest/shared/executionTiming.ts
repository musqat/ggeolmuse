import type { ExecutionTiming } from '@services/api';

export const EXECUTION_TIMINGS: readonly ExecutionTiming[] = ['SAME_DAY_CLOSE', 'NEXT_DAY_OPEN'];

export const EXECUTION_LABELS: Record<ExecutionTiming, string> = {
  SAME_DAY_CLOSE: '신호 난 날 종가',
  NEXT_DAY_OPEN: '다음 거래일 시가',
};

export const EXECUTION_OPTIONS = EXECUTION_TIMINGS.map((value) => ({ value, label: EXECUTION_LABELS[value] }));
