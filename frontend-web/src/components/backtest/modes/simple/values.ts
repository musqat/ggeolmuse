import { AMOUNT_UNITS, type AmountUnitValues } from '../../shared/amountUnit';
import { amountOf, type Fields, type Saved } from '../../shared/requestFields';
import { oneOf, pickValues } from '../../settings/snapshot';

export interface SimpleSettings extends AmountUnitValues {
  amount: string;
}

export const DEFAULTS: SimpleSettings = { amount: '300000', unit: 'AMOUNT', shares: '1' };

export const readSaved = (saved: unknown): SimpleSettings => {
  const next = pickValues(DEFAULTS, saved);
  return { ...next, unit: oneOf(next.unit, AMOUNT_UNITS, DEFAULTS.unit) };
};

export const fromRequest = (req: Fields): Saved<SimpleSettings> => amountOf(req, 'investmentAmount');
