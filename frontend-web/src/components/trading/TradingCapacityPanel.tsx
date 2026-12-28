import React, { useEffect, useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { TrendingUp, TrendingDown, DollarSign, Package } from "lucide-react";
import { tradeApi } from "../../services/api";
import { toBackendPriceType, validatePriceRange, type OHLCData, type PriceType } from "@/utils/priceUtils";
import { getServerMessage } from "@/utils/apiError";
import { Spinner } from "../common/Spinner";
import { formatShares, formatUsd, formatUsdPrice } from "@/utils/format";
import { queryKeys } from "@/services/queryKeys";
import { staleTimes } from '@services/queryKeys';

const LIMIT_PRICE_DELAY_MS = 300;

interface TradingCapacityPanelProps {
  accountId: number | null;
  symbol: string;
  tradeDate: string;
  orderType: "buy" | "sell";
  priceType: PriceType;
  currentPrice: number;
  // 거래일의 봉(지정가 범위 검사)
  ohlc: OHLCData | null;
}

const TradingCapacityPanel: React.FC<TradingCapacityPanelProps> = ({
  accountId,
  symbol,
  tradeDate,
  orderType,
  priceType,
  currentPrice,
  ohlc,
}) => {
  const isLimit = priceType === "limit";
  // 지정가는 입력이 멈춘 값으로만 물음
  const [settledPrice, setSettledPrice] = useState<number | null>(null);
  useEffect(() => {
    if (!isLimit) return;
    const timer = setTimeout(() => setSettledPrice(currentPrice), LIMIT_PRICE_DELAY_MS);
    return () => clearTimeout(timer);
  }, [currentPrice, isLimit]);
  const price = isLimit ? settledPrice : currentPrice;
  // 저가 ~ 고가 밖 지정가는 묻지 않고 범위를 안내
  const range = isLimit && ohlc && price !== null && price > 0 ? validatePriceRange(price, ohlc) : null;
  const outOfRange = range !== null && !range.isValid;

  // 거래 가능 수량(매수 수량은 주문과 같은 가격 유형으로 셈)
  const { data: capacity = null, isLoading: loading, isError, error } = useQuery({
    queryKey: queryKeys.trade.capacity(accountId, symbol, tradeDate, orderType, priceType, isLimit ? price : null),
    queryFn: async () => {
      const payload = {
        accountId: String(accountId),
        symbol,
        tradeDate: tradeDate,
        priceType: toBackendPriceType(priceType),
        manualPrice: isLimit ? price ?? undefined : undefined,
      };

      if (orderType === "buy") {
        const response = await tradeApi.canBuy(payload);
        return response.data;
      } else {
        const response = await tradeApi.canSell(payload);
        return response.data;
      }
    },
    enabled: !!accountId && !!symbol && !!tradeDate && price !== null && price > 0 && !outOfRange,
    staleTime: staleTimes.capacity,
  });

  if (!accountId) {
    return null;
  }

  if (outOfRange) {
    return (
      <div className="bg-elevated border border-line rounded-lg p-4 mb-4 text-sm text-tx-2 whitespace-pre-line">
        {range.message}
      </div>
    );
  }

  if (loading) {
    return (
      <div className="bg-elevated border border-brand/25 rounded-lg p-4 mb-4">
        <div className="flex items-center justify-center">
          <Spinner size="sm" />
          <span className="ml-2 text-sm text-brand">
            거래 가능 수량 계산 중...
          </span>
        </div>
      </div>
    );
  }

  if (isError) {
    return (
      <div className="bg-elevated border border-line rounded-lg p-4 mb-4 text-sm text-tx-2">
        {getServerMessage(error) ?? '거래 가능 수량을 불러오지 못했습니다'}
      </div>
    );
  }

  if (!capacity) {
    return null;
  }

  if (orderType === "buy") {
    return (
      <div className="bg-gain/10 border border-gain/25 rounded-lg p-4 mb-4">
        <div className="flex items-center mb-3">
          <TrendingUp className="w-5 h-5 text-gain mr-2" />
          <h4 className="font-semibold text-gain">매수 가능 정보</h4>
        </div>

        <div className="grid grid-cols-2 gap-3">
          <div className="bg-surface/60 rounded-lg p-3">
            <div className="flex items-center mb-1">
              <Package className="w-4 h-4 text-gain mr-1" />
              <p className="text-xs text-tx-2">최대 매수 가능</p>
            </div>
            <p className="text-lg font-bold text-gain">
              {formatShares(capacity.maxShares ?? 0)}
            </p>
          </div>

          <div className="bg-surface/60 rounded-lg p-3">
            <div className="flex items-center mb-1">
              <DollarSign className="w-4 h-4 text-gain mr-1" />
              <p className="text-xs text-tx-2">사용 가능 잔액</p>
            </div>
            <p className="text-lg font-bold text-gain">
              {formatUsd(capacity.availableBalance ?? 0)}
            </p>
          </div>
        </div>

        <div className="mt-3 p-2 bg-gain/10 rounded text-xs text-gain">
          {`${isLimit ? "지정가" : "기준가"} ${formatUsdPrice(currentPrice)} · ${
            isLimit ? "수수료" : "슬리피지·수수료"
          } 포함 최대 ${formatShares(capacity.maxShares ?? 0)} 매수 가능`}
        </div>
      </div>
    );
  } else {
    // 매도인 경우
    const hasHoldings = (capacity.currentHoldings ?? 0) > 0;

    return (
      <div
        className={`border rounded-lg p-4 mb-4 ${
          hasHoldings
            ? "bg-loss/10 border-loss/25"
            : "bg-elevated border-line-strong"
        }`}
      >
        <div className="flex items-center mb-3">
          <TrendingDown
            className={`w-5 h-5 mr-2 ${hasHoldings ? "text-loss" : "text-tx-2"}`}
          />
          <h4
            className={`font-semibold ${hasHoldings ? "text-loss" : "text-tx-1"}`}
          >
            매도 가능 정보
          </h4>
        </div>

        {hasHoldings ? (
          <>
            <div className="grid grid-cols-2 gap-3">
              <div className="bg-surface/60 rounded-lg p-3">
                <div className="flex items-center mb-1">
                  <Package className="w-4 h-4 text-loss mr-1" />
                  <p className="text-xs text-tx-2">보유 수량</p>
                </div>
                <p className="text-lg font-bold text-loss">
                  {formatShares(capacity.currentHoldings ?? 0)}
                </p>
              </div>

              <div className="bg-surface/60 rounded-lg p-3">
                <div className="flex items-center mb-1">
                  <TrendingDown className="w-4 h-4 text-loss mr-1" />
                  <p className="text-xs text-tx-2">매도 가능</p>
                </div>
                <p className="text-lg font-bold text-loss">
                  {formatShares(capacity.maxSellableShares ?? 0)}
                </p>
              </div>
            </div>

            {capacity.totalValue !== undefined &&
              capacity.totalValue !== null && (
                <div className="mt-3 grid grid-cols-1 gap-2">
                  <div className="bg-surface/60 rounded-lg p-3">
                    <p className="text-xs text-tx-2 mb-1">
                      {`받을 금액(${isLimit ? "수수료" : "슬리피지·수수료"} 뺌)`}
                    </p>
                    <p className="text-xl font-bold text-loss">
                      {formatUsd(capacity.totalValue)}
                    </p>
                  </div>
                </div>
              )}

            <div className="mt-3 p-2 bg-loss/10 rounded text-xs text-loss">
              {`${tradeDate} 매도 가능 ${formatShares(capacity.maxSellableShares ?? 0)}(뒤 날짜 거래까지 반영)`}
            </div>
          </>
        ) : (
          <div className="bg-surface/60 rounded-lg p-4 text-center">
            <Package className="w-8 h-8 text-tx-3 mx-auto mb-2" />
            <p className="text-sm text-tx-2 font-medium">보유 종목 없음</p>
            <p className="text-xs text-tx-2 mt-1">
              {symbol} 종목을 보유하고 있지 않습니다
            </p>
          </div>
        )}
      </div>
    );
  }
};

export default TradingCapacityPanel;
