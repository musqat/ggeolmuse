import { text, type Fields, type Saved } from '../../shared/requestFields';

export interface SymbolComparisonSettings {
  symbols: string[];
  // 종목마다 금액
  investment: string;
}

export const DEFAULTS: SymbolComparisonSettings = { symbols: ['AAPL', 'MSFT'], investment: '1000000' };

export const fromRequest = (req: Fields): Saved<SymbolComparisonSettings> => ({
  symbols: Array.isArray(req.symbols) ? req.symbols.filter((item): item is string => typeof item === 'string') : [],
  investment: text(req.investmentAmount),
});
