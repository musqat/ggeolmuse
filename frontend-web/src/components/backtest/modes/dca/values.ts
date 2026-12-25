import { AMOUNT_UNITS, type AmountUnitValues } from '../../shared/amountUnit';
import { NO_PICK, toCadence, type DcaCadence, type FirstPick } from '../../shared/dcaSchedule';
import { amountOf, scheduleOf, text, type Fields, type Saved } from '../../shared/requestFields';
import { oneOf, pickValues } from '../../settings/snapshot';

export interface DcaSettings extends AmountUnitValues {
  // 회당 금액
  amount: string;
  // 주식 수 단위의 예산(비우면 제한 없음)
  budget: string;
  cadence: DcaCadence;
  // N개월마다의 개월 수
  months: string;
  firstPick: FirstPick;
}

export const DEFAULTS: DcaSettings = {
  amount: '100000',
  unit: 'AMOUNT',
  shares: '1',
  budget: '',
  cadence: 'MONTHLY',
  months: '3',
  firstPick: NO_PICK,
};

export const readSaved = (saved: unknown): DcaSettings => {
  const next = pickValues(DEFAULTS, saved);
  return { ...next, unit: oneOf(next.unit, AMOUNT_UNITS, DEFAULTS.unit), cadence: toCadence(next.cadence) };
};

export const fromRequest = (req: Fields): Saved<DcaSettings> => ({
  ...amountOf(req, 'amountPerPurchase'),
  budget: text(req.totalInvestmentLimit),
  ...scheduleOf(req),
});
