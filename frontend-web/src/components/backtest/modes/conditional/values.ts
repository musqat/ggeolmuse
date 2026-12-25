import type { PriceDirection } from '@services/api';
import type { AmountUnitValues } from '../../shared/amountUnit';
import type { TakeProfitStep } from '../../shared/partialTakeProfit';
import { amountOf, percent, sellOf, text, type Fields, type Saved } from '../../shared/requestFields';

export interface ConditionalSettings extends AmountUnitValues {
  // 회당 금액
  amount: string;
  // 예산 · 최대 횟수(비우면 제한 없음)
  budget: string;
  maxPurchases: string;
  direction: PriceDirection;
  // 전날보다 내리거나 오른 비율(%)
  percent: string;
  // 익절 · 손절(비우면 안 함)
  takeProfit: string;
  stopLoss: string;
  // 트레일링 스탑 고점 대비 하락 % · 보유의 팔 %(비우면 끔 · 전량)
  trailingStop: string;
  trailingSell: string;
  // 부분 익절 단계(비우면 끔)
  partialTakeProfits: TakeProfitStep[];
}

export const DEFAULTS: ConditionalSettings = {
  amount: '100000',
  unit: 'AMOUNT',
  shares: '1',
  budget: '1000000',
  maxPurchases: '',
  direction: 'DROP',
  percent: '5',
  takeProfit: '',
  stopLoss: '',
  trailingStop: '',
  trailingSell: '',
  partialTakeProfits: [],
};

export const fromRequest = (req: Fields): Saved<ConditionalSettings> => ({
  ...amountOf(req, 'amountPerPurchase'),
  budget: text(req.totalInvestment),
  maxPurchases: text(req.maxPurchases),
  direction: text(req.direction) || 'DROP',
  percent: percent(req.dropPercentage),
  takeProfit: percent(req.takeProfitRate),
  stopLoss: percent(req.stopLossRate),
  ...sellOf(req),
});
