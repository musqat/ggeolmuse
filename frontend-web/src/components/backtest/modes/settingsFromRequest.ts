import type { BacktestHistoryMode } from '@services/api';
import { isRecord } from '../../../utils/isRecord';
import { makeSnapshot, type SettingsSnapshot } from '../settings/snapshot';
import type { BacktestMode } from '../shared/backtestDisplay';
import { fromOptionFields } from '../shared/backtestOptions';
import { text, type Fields } from '../shared/requestFields';
import { modeOfHistory } from './catalog';
import { fromRequest as simple } from './simple/values';
import { fromRequest as dca } from './dca/values';
import { fromRequest as conditional } from './conditional/values';
import { fromRequest as maCross } from './maCross/values';
import { fromRequest as maBand } from './maBand/values';
import { fromRequest as portfolio } from './portfolio/values';
import { fromRequest as symbolComparison } from './symbolComparison/values';
import { fromRequest as strategyComparison } from './strategyComparison/values';

// 기록의 요청 값(JSON) → 화면 설정, 화면이 기본값 위에 덮어씀(없는 칸은 기본값으로 남음)

const READERS: Record<BacktestMode, (req: Fields) => object> = {
  simple,
  dca,
  conditional,
  'ma-cross': maCross,
  'ma-band': maBand,
  portfolio,
  'compare-symbols': symbolComparison,
  'compare-strategies': strategyComparison,
};

// 한 종목 요청은 그 종목, 포트폴리오 · 종목 비교는 첫 종목
const symbolOf = (req: Fields): string => {
  const first = Array.isArray(req.assets) ? req.assets.find(isRecord)?.symbol : Array.isArray(req.symbols) ? req.symbols[0] : undefined;
  return text(req.symbol ?? first);
};

// 기간(직접 고른 시작일 · 종료일)
const periodOf = (req: Fields) => ({
  start: text(req.startDate ?? req.purchaseDate),
  end: text(req.endDate ?? req.saleDate),
  agoCount: '1',
  agoUnit: 'YEAR',
  agoOn: false,
});

// 기록 한 건의 요청 값을 화면 설정으로(JSON 이 아니거나 모르는 모드면 null)
export const settingsFromRequest = (type: BacktestHistoryMode, requestParams: string): SettingsSnapshot | null => {
  let req: unknown;
  try {
    req = JSON.parse(requestParams);
  } catch {
    return null;
  }
  const mode = modeOfHistory(type);
  if (!isRecord(req) || !mode) return null;
  return makeSnapshot({
    mode,
    symbol: symbolOf(req),
    period: periodOf(req),
    options: fromOptionFields(req),
    modes: { [mode]: READERS[mode](req) },
  });
};
