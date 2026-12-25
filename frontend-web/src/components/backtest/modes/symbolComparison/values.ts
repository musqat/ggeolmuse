import { text, type Fields, type Saved } from '../../shared/requestFields';
import { pickValues } from '../../settings/snapshot';

export const MAX_SYMBOLS = 10;

export interface SymbolComparisonSettings {
  symbols: string[];
  // 종목마다 금액
  investment: string;
}

export const DEFAULTS: SymbolComparisonSettings = { symbols: ['AAPL', 'MSFT'], investment: '1000000' };

// 종목은 글자만, 겹치지 않게, 10개까지
export const readSaved = (saved: unknown): SymbolComparisonSettings => {
  const next = pickValues(DEFAULTS, saved);
  const symbols = (next.symbols as unknown[]).filter((item): item is string => typeof item === 'string' && item.trim() !== '');
  return { ...next, symbols: [...new Set(symbols)].slice(0, MAX_SYMBOLS) };
};

export const fromRequest = (req: Fields): Saved<SymbolComparisonSettings> => ({
  symbols: Array.isArray(req.symbols) ? req.symbols.filter((item): item is string => typeof item === 'string') : [],
  investment: text(req.investmentAmount),
});
