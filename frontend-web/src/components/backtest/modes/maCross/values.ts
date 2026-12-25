import type { ExecutionTiming } from '@services/api';
import { MA_WINDOWS } from '../../shared/maWindows';
import type { TakeProfitStep } from '../../shared/partialTakeProfit';
import { sellOf, signalOf, text, type Fields, type Saved } from '../../shared/requestFields';
import type { SignalChoice } from '../../shared/signalSymbol';

export interface MaCrossSettings {
  // 원금
  amount: string;
  // 이동평균 짧은 · 긴 기간(일)
  short: string;
  long: string;
  signal: SignalChoice;
  // 직접 적은 신호 종목
  signalOther: string;
  executionTiming: ExecutionTiming;
  // 트레일링 스탑 고점 대비 하락 % · 보유의 팔 %(비우면 끔 · 전량)
  trailingStop: string;
  trailingSell: string;
  // 부분 익절 단계(비우면 끔)
  partialTakeProfits: TakeProfitStep[];
}

export const DEFAULTS: MaCrossSettings = {
  amount: '1000000',
  short: MA_WINDOWS.short,
  long: MA_WINDOWS.long,
  signal: 'same',
  signalOther: '',
  executionTiming: 'NEXT_DAY_OPEN',
  trailingStop: '',
  trailingSell: '',
  partialTakeProfits: [],
};

export const fromRequest = (req: Fields): Saved<MaCrossSettings> => ({
  amount: text(req.investmentAmount),
  short: text(req.shortWindow),
  long: text(req.longWindow),
  ...signalOf(req),
  ...sellOf(req),
});
