import type { AmountUnitValues } from '../../shared/amountUnit';
import { amountOf, type Fields, type Saved } from '../../shared/requestFields';

export interface SimpleSettings extends AmountUnitValues {
  amount: string;
}

export const DEFAULTS: SimpleSettings = { amount: '300000', unit: 'AMOUNT', shares: '1' };

export const fromRequest = (req: Fields): Saved<SimpleSettings> => amountOf(req, 'investmentAmount');
