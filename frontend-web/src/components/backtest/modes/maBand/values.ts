import type { ExecutionTiming } from '@services/api';
import { MA_BAND } from '../../shared/maBand';
import type { TakeProfitStep } from '../../shared/partialTakeProfit';
import { percent, sellOf, signalOf, text, type Fields, type Saved } from '../../shared/requestFields';
import type { SignalChoice } from '../../shared/signalSymbol';

export interface MaBandSettings {
  // 원금
  amount: string;
  // 평균 기간(일) · 위 · 아래 비율(%)
  window: string;
  upper: string;
  lower: string;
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

export const DEFAULTS: MaBandSettings = {
  amount: '1000000',
  window: MA_BAND.window,
  upper: MA_BAND.upper,
  lower: MA_BAND.lower,
  signal: 'same',
  signalOther: '',
  executionTiming: 'NEXT_DAY_OPEN',
  trailingStop: '',
  trailingSell: '',
  partialTakeProfits: [],
};

export const fromRequest = (req: Fields): Saved<MaBandSettings> => ({
  amount: text(req.investmentAmount),
  window: text(req.bandWindow),
  upper: percent(req.upperRate),
  lower: percent(req.lowerRate),
  ...signalOf(req),
  ...sellOf(req),
});
