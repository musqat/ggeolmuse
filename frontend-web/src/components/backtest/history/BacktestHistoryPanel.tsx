import React, { useState } from 'react';
import { RotateCcw, Clock } from 'lucide-react';
import type { BacktestHistoryDto } from '../../../services/api';
import { formatPercent, formatSigned } from '../../../utils/format';
import { gainLossClass } from '../../../utils/gainLoss';
import { formatSavedDate } from '../shared/backtestDisplay';
import { percentOrDash } from '../results/resultValues';
import { HistoryCompare } from './HistoryCompare';
import { type HistorySort, historyKey, sortHistory } from './historyRows';
import { HISTORY_MODE_LABEL } from './historyMode';
import { settingsFromRequest } from './requestSettings';
import type { SettingsSnapshot } from '../settings/snapshot';

interface BacktestHistoryPanelProps {
  historyData: BacktestHistoryDto[];
  historyLoading: boolean;
  isAuthenticated: boolean;
  historyPage: number;
  setHistoryPage: (page: number) => void;
  historyTotalPages: number;
  // 기록의 설정을 백테스트 화면에 채우기(없으면 단추 칸 없음)
  onLoadSettings?: (settings: SettingsSnapshot) => void;
}

// 포트폴리오 요청 줄의 종목(종목 칸이 글인 줄만)
const portfolioSymbols = (assets: unknown[]) =>
  assets
    .map((asset) => (typeof asset === "object" && asset !== null ? (asset as { symbol?: unknown }).symbol : undefined))
    .filter((symbol): symbol is string => typeof symbol === "string")
    .join(",");

// 신호 난 날 종가로 체결한 이동평균 · 밴드 기록의 전략 타입 뒤 글(체결 시점이 빈 옛 기록은 신호 난 날 종가, 포트폴리오는 그 줄 수, 아니면 빈 글)
const sameDayCloseText = (params: Record<string, unknown>, assets: unknown, signal: boolean) => {
  if (Array.isArray(assets)) {
    const count = assets.filter((asset) => {
      const strategy = typeof asset === "object" && asset !== null
        ? (asset as { strategy?: { type?: unknown; executionTiming?: unknown } }).strategy
        : undefined;
      return (strategy?.type === 'MA_CROSS' || strategy?.type === 'MA_BAND') && strategy.executionTiming !== 'NEXT_DAY_OPEN';
    }).length;
    return count > 0 ? ` · ${count}개 신호 난 날 종가` : '';
  }
  return signal && params.executionTiming !== 'NEXT_DAY_OPEN' ? ' · 신호 난 날 종가' : '';
};

export const BacktestHistoryPanel: React.FC<BacktestHistoryPanelProps> = ({
  historyData,
  historyLoading,
  isAuthenticated,
  historyPage,
  setHistoryPage,
  historyTotalPages,
  onLoadSettings,
}) => {
  const [sort, setSort] = useState<HistorySort>('recent');
  // 비교로 고른 기록 번호(둘까지, 먼저 고른 것이 왼쪽)
  const [picked, setPicked] = useState<string[]>([]);
  const rowsToShow = sortHistory(historyData, sort);
  const pickedRows = picked
    .map((key) => historyData.find((history) => historyKey(history) === key))
    .filter((history): history is BacktestHistoryDto => history !== undefined);
  const togglePick = (key: string) =>
    setPicked((current) =>
      current.includes(key) ? current.filter((k) => k !== key) : current.length < 2 ? [...current, key] : current,
    );

  return (
    <div className="bg-surface rounded-xl shadow-sm border border-line/50 p-6 mb-6">
      {historyLoading ? (
        <div className="flex items-center justify-center py-12">
          <RotateCcw className="w-6 h-6 animate-spin text-brand" />
          <span className="ml-2 text-tx-2">로딩 중...</span>
        </div>
      ) : historyData.length === 0 ? (
        <div className="text-center py-12 text-tx-2">
          <Clock className="w-12 h-12 mx-auto mb-3 opacity-50" />
          <p>아직 백테스트 히스토리가 없습니다.</p>
          <p className="text-sm mt-1">
            {isAuthenticated
              ? '백테스트를 실행하면 여기에 기록됩니다.'
              : '백테스트를 실행하면 이 기기에 저장됩니다. 로그인하면 서버에 영구 저장됩니다.'}
          </p>
        </div>
      ) : (
        <>
          <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
            <label className="flex items-center gap-2 text-sm text-tx-2">
              정렬
              <select
                value={sort}
                onChange={(e) => setSort(e.target.value as HistorySort)}
                className="rounded-md border border-line-strong bg-surface px-2 py-1 text-sm text-tx-1"
              >
                <option value="recent">최근 순</option>
                <option value="return">수익률 높은 순</option>
                <option value="mdd">낙폭 얕은 순</option>
              </select>
            </label>
            <span className="text-xs text-tx-2">두 기록을 고르면 나란히 비교</span>
          </div>
          {pickedRows.length === 2 && (
            <HistoryCompare left={pickedRows[0]} right={pickedRows[1]} onClose={() => setPicked([])} />
          )}
          <div className="overflow-x-auto">
            <table className="w-full">
              <thead className="bg-surface/50">
                <tr>
                  <th className="px-2 py-3 text-left text-xs font-medium text-tx-2">
                    <span className="sr-only">비교</span>
                  </th>
                  <th className="px-4 py-3 text-left text-xs font-medium text-tx-2 uppercase tracking-wider">
                    실행일시
                  </th>
                  <th className="px-4 py-3 text-left text-xs font-medium text-tx-2 uppercase tracking-wider">
                    전략 타입
                  </th>
                  <th className="px-4 py-3 text-left text-xs font-medium text-tx-2 uppercase tracking-wider">
                    환율 모드
                  </th>
                  <th className="px-4 py-3 text-left text-xs font-medium text-tx-2 uppercase tracking-wider">
                    종목 및 기간
                  </th>
                  <th className="px-4 py-3 text-right text-xs font-medium text-tx-2 uppercase tracking-wider">
                    수익률
                  </th>
                  <th className="px-4 py-3 text-right text-xs font-medium text-tx-2 uppercase tracking-wider">
                    MDD
                  </th>
                  {onLoadSettings && (
                    <th className="px-4 py-3 text-left text-xs font-medium text-tx-2 uppercase tracking-wider">
                      <span className="sr-only">설정</span>
                    </th>
                  )}
                </tr>
              </thead>
              <tbody className="bg-surface divide-y divide-line">
                {rowsToShow.map((history) => {
                  // 저장된 요청 파라미터(JSON.parse 결과라 값 모양이 섞임)
                  let params: Record<string, string | number | boolean | string[]> = {};
                  try {
                    params = JSON.parse(history.requestParams);
                  } catch (e) {
                    // 파라미터가 깨지면 {} 로 두고 나머지 내역은 보임
                    console.warn('백테스트 내역의 파라미터를 읽지 못했습니다', history.backtestId, e);
                  }

                  // 포트폴리오 종목 줄(종목 · 금액 객체 목록)
                  const assets: unknown = (params as Record<string, unknown>).assets;

                  // 기록의 모드, 모드가 없는 옛 기록은 파라미터로 상세 백테스트 유형 결정
                  let backtestTypeLabel: string = history.backtestType;

                  if (history.backtestMode && HISTORY_MODE_LABEL[history.backtestMode]) {
                    backtestTypeLabel = HISTORY_MODE_LABEL[history.backtestMode];
                  } else if (history.backtestType === "STRATEGY_SIMULATION") {
                    // 전략별 파라미터를 확인하여 유형 결정
                    if (Array.isArray(assets)) {
                      backtestTypeLabel = "포트폴리오";
                    } else if (params.bandWindow !== undefined) {
                      backtestTypeLabel = "이동평균 밴드";
                    } else if (params.shortWindow !== undefined || params.longWindow !== undefined) {
                      backtestTypeLabel = "이동평균 교차";
                    } else if (
                      params.frequency !== undefined ||
                      params.monthlyAmount !== undefined ||
                      params.purchaseDay !== undefined
                    ) {
                      backtestTypeLabel = "적립식";
                    } else if (
                      params.dropPercentage !== undefined ||
                      params.totalInvestment !== undefined
                    ) {
                      backtestTypeLabel = "조건부 매수";
                    } else {
                      backtestTypeLabel = "단순";
                    }
                  } else if (history.backtestType === "COMPARISON") {
                    // 종목 비교 · 전략 비교 · 단순(매수일만 있는 시뮬레이션) 구분
                    if (params.symbols && Array.isArray(params.symbols)) {
                      backtestTypeLabel = "종목 비교";
                    } else if (
                      params.strategies &&
                      Array.isArray(params.strategies)
                    ) {
                      backtestTypeLabel = "전략 비교";
                    } else if (params.purchaseDate) {
                      backtestTypeLabel = "단순";
                    } else {
                      backtestTypeLabel = "비교 분석";
                    }
                  } else if (
                    history.backtestType === "INVESTMENT_ANALYSIS"
                  ) {
                    backtestTypeLabel = "투자 분석";
                  }
                  // 모드가 남은 기록만 화면 설정으로 되돌림
                  const settings = onLoadSettings && history.backtestMode
                    ? settingsFromRequest(history.backtestMode, history.requestParams)
                    : null;
                  backtestTypeLabel += sameDayCloseText(params, assets,
                    backtestTypeLabel === "이동평균 교차" || backtestTypeLabel === "이동평균 밴드");

                  const key = historyKey(history);
                  const isPicked = picked.includes(key);
                  return (
                    <tr
                      key={key}
                      className="hover:bg-surface/50"
                    >
                      <td className="px-2 py-3">
                        <input
                          type="checkbox"
                          checked={isPicked}
                          disabled={!isPicked && picked.length >= 2}
                          onChange={() => togglePick(key)}
                          aria-label={`${formatSavedDate(history.createdAt)} 기록 비교`}
                        />
                      </td>
                      <td
                        className="px-4 py-3 whitespace-nowrap text-sm text-tx-1"
                        title={new Date(history.createdAt).toLocaleString("ko-KR")}
                      >
                        {formatSavedDate(history.createdAt)}
                      </td>
                      <td className="px-4 py-3 whitespace-nowrap text-sm text-tx-1">
                        {backtestTypeLabel}
                        {history.source === "recommend" && (
                          <span className="ml-2 rounded-full bg-brand/10 px-2 py-0.5 text-xs text-brand">AI 추천</span>
                        )}
                      </td>
                      <td className="px-4 py-3 whitespace-nowrap text-sm">
                        <span
                          className={`px-2 py-1 rounded-full text-xs font-medium ${
                            history.fxRateMode === "manual"
                              ? "bg-warning-soft/15 text-warning"
                              : "bg-info/10 text-info"
                          }`}
                        >
                          {history.fxRateMode === "manual"
                            ? "수동"
                            : "자동"}
                        </span>
                      </td>
                      <td className="px-4 py-3 text-sm text-tx-2">
                        {params.symbol && (
                          <span className="font-medium">
                            {params.symbol}
                          </span>
                        )}
                        {Array.isArray(assets) && (
                          <span className="font-medium">
                            {portfolioSymbols(assets)}
                          </span>
                        )}
                        {params.symbols && (
                          <span className="font-medium">
                            {Array.isArray(params.symbols) ? params.symbols.join(",") : params.symbols}
                          </span>
                        )}

                        {(params.startDate || params.purchaseDate) && (
                          <span className="ml-2 text-tx-2">
                            ({params.startDate || params.purchaseDate}
                            {` ~ ${params.endDate || params.saleDate || "현재"}`})
                          </span>
                        )}
                      </td>
                      <td className={`px-4 py-3 whitespace-nowrap text-right text-sm ${gainLossClass(history.totalReturnPercent) || "text-tx-1"}`}>
                        {formatSigned(history.totalReturnPercent, formatPercent)}
                      </td>
                      <td className="px-4 py-3 whitespace-nowrap text-right text-sm text-tx-1">
                        {percentOrDash(history.mdd)}
                      </td>
                      {onLoadSettings && (
                        <td className="px-4 py-3 whitespace-nowrap text-sm">
                          {settings && (
                            <button
                              type="button"
                              onClick={() => onLoadSettings(settings)}
                              className="rounded-btn border border-line-strong px-2 py-1 text-xs text-brand hover:bg-hover"
                            >
                              설정 불러오기
                            </button>
                          )}
                        </td>
                      )}
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>

          {/* 페이지네이션 */}
          {historyTotalPages > 1 && (
            <div className="mt-4 flex items-center justify-center space-x-2">
              <button
                onClick={() => setHistoryPage(historyPage - 1)}
                disabled={historyPage === 0 || historyLoading}
                className="px-3 py-1 border border-line-strong rounded-md text-sm disabled:opacity-50 disabled:cursor-not-allowed hover:bg-surface/50"
              >
                이전
              </button>
              <span className="text-sm text-tx-2">
                {historyPage + 1} / {historyTotalPages}
              </span>
              <button
                onClick={() => setHistoryPage(historyPage + 1)}
                disabled={
                  historyPage >= historyTotalPages - 1 || historyLoading
                }
                className="px-3 py-1 border border-line-strong rounded-md text-sm disabled:opacity-50 disabled:cursor-not-allowed hover:bg-surface/50"
              >
                다음
              </button>
            </div>
          )}
        </>
      )}
    </div>
  );
};
