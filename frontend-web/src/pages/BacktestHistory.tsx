import React, { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { Link, useNavigate } from "react-router-dom";
import { useAuth } from "../hooks/useAuth";
import { backtestApi } from "../services/api";
import type { BacktestHistoryDto } from "../services/api";
import { getLocalBacktestHistory } from "../utils/localBacktestHistory";
import { LoadError } from "@components/common/LoadError";
import type { SettingsSnapshot } from "@components/backtest/settings/snapshot";
import { BacktestHistoryPanel } from "@components/backtest/history/BacktestHistoryPanel";

// 지난 백테스트 기록(로그인하면 계정 기록과 그 아래 이 기기 기록, 아니면 이 기기 기록만)
const BacktestHistory: React.FC = () => {
  const { isAuthenticated, user } = useAuth();
  const [historyPage, setHistoryPage] = useState(0);
  const navigate = useNavigate();

  const { data: historyResponse, isLoading: historyLoading, isLoadingError: historyFailed, refetch } = useQuery({
    queryKey: ["backtest", "history", user?.email, historyPage],
    queryFn: async () => {
      const response = await backtestApi.getHistory(historyPage, 20);
      return response.data;
    },
    enabled: isAuthenticated && !!user?.email,
    staleTime: 1 * 60 * 1000,
  });

  const localHistory = getLocalBacktestHistory();
  const historyData: BacktestHistoryDto[] = isAuthenticated ? historyResponse?.content || [] : localHistory;
  const historyTotalPages = isAuthenticated ? historyResponse?.totalPages || 0 : 0;

  const loadSettings = (settings: SettingsSnapshot) => navigate("/backtest", { state: { settings } });

  return (
    <div className="max-w-7xl mx-auto px-4 py-6">
      <div className="mb-6 flex flex-wrap items-end justify-between gap-4">
        <h1 className="text-3xl font-bold text-tx-1">지난 백테스트 기록</h1>
        <Link to="/backtest" className="rounded-btn border border-line-strong px-3 py-2 text-sm text-brand hover:bg-hover">
          ← 백테스트
        </Link>
      </div>
      {historyFailed ? (
        <LoadError message="백테스트 기록을 불러오지 못했습니다" onRetry={() => refetch()} />
      ) : (
        <BacktestHistoryPanel
          key={user?.email ?? "local"}
          historyData={historyData}
          historyLoading={historyLoading}
          isAuthenticated={isAuthenticated}
          historyPage={historyPage}
          setHistoryPage={setHistoryPage}
          historyTotalPages={historyTotalPages}
          onLoadSettings={loadSettings}
        />
      )}
      {isAuthenticated && localHistory.length > 0 && (
        <section aria-labelledby="local-history">
          <h2 id="local-history" className="text-xl font-semibold text-tx-1">이 기기 기록</h2>
          <p className="mb-3 mt-1 text-sm text-tx-2">로그인하지 않고 돌린 백테스트. 계정에는 없고 이 브라우저에만 남음</p>
          <BacktestHistoryPanel
            historyData={localHistory}
            historyLoading={false}
            isAuthenticated={false}
            historyPage={0}
            setHistoryPage={() => {}}
            historyTotalPages={0}
            onLoadSettings={loadSettings}
          />
        </section>
      )}
    </div>
  );
};

export default BacktestHistory;
