import { useRef } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { tradeApi } from '../services/api';
import { invalidateAfterTrade, refreshAfterSettlement } from '../services/queryKeys';
import { calculateExecutionPrice, toBackendPriceType, validatePriceRange, type OHLCData, type PriceType } from '../utils/priceUtils';
import { formatTradeResult } from '../utils/tradeResult';
import { getApiErrorCode, getApiErrorMessage } from '../utils/apiError';
import { TRADE_ERROR_GUIDES } from '../utils/tradeErrors';
import { createIdempotencyKeys } from '../utils/idempotencyKey';
import { cancelReasonLabel } from '../utils/tradeStatus';
import { followPendingTrade } from '../utils/pendingTrade';
import { notify } from '@/components/common/notify';


interface TradeOrderRequest {
  orderType: 'buy' | 'sell';
  order: Parameters<typeof tradeApi.buy>[0];
  key: string;
}

interface TradeOrderInput {
  accountId: number | null;
  symbol: string;
  orderType: 'buy' | 'sell';
  priceType: PriceType;
  quantity: string;
  limitPrice: string;
  tradeDate: string;
  // 거래일의 봉(없으면 최신 봉)
  ohlc: OHLCData | null;
}

// 체결가와 주문(지정가 범위 검사 · 주문 · 다시 받기 · 정산 대기 체결 따라가기), 주문이 받아지면 true
export const useTradeOrder = ({
  accountId,
  symbol,
  orderType,
  priceType,
  quantity,
  limitPrice,
  tradeDate,
  ohlc,
}: TradeOrderInput) => {
  const queryClient = useQueryClient();
  const executionPrice = calculateExecutionPrice(priceType, ohlc, Number(limitPrice));
  const inFlight = useRef(false);
  // 주문의 중복 요청 키(실패한 주문을 그대로 다시 보내면 같은 키)
  const keys = useRef(createIdempotencyKeys()).current;

  const { mutateAsync, isPending } = useMutation({
    // 연결이 끊기면 쌓아 두지 않고 바로 실패
    networkMode: 'always',
    mutationFn: async ({ orderType: side, order, key }: TradeOrderRequest) =>
      (side === 'buy' ? await tradeApi.buy(order, key) : await tradeApi.sell(order, key)).data,
    onSuccess: () => {
      keys.reset();
      // 잔고와 보유가 바뀌어 매수 · 매도 가능 수량 · 거래 내역 · 보유 · 계좌 잔액과 총자산을 다시 받음
      invalidateAfterTrade(queryClient);
    },
  });

  // 주문 요청이 끝날 때까지 다시 보내지 않음(같은 화면 그리기 안의 두 번째 누름도 막음)
  const submit = async (): Promise<boolean> => {
    if (inFlight.current) return false;
    inFlight.current = true;
    try {
      return await place();
    } finally {
      inFlight.current = false;
    }
  };

  const place = async (): Promise<boolean> => {
    if (priceType === 'limit') {
      const result = validatePriceRange(executionPrice, ohlc);
      if (!result.isValid) {
        notify.error(result.message ?? '가격이 허용 범위를 벗어났습니다.');
        return false;
      }
    }

    // 잔액은 서버가 슬리피지 · 수수료까지 넣어 검사
    try {
      const order = {
        accountId: accountId!,
        symbol,
        quantity: Number(quantity),
        tradeDate,
        priceType: toBackendPriceType(priceType),
        manualPrice: priceType === 'limit' ? executionPrice : undefined,
      };

      const key = keys.keyFor({ orderType, ...order });
      const trade = await mutateAsync({ orderType, order, key });
      // 같은 키로 다시 받은 체결이 그새 잔액 반영 실패로 취소된 경우
      if (trade.status === 'CANCELLED') {
        notify.error(`주문 실패: 체결이 취소되었습니다(${cancelReasonLabel(trade.cancelReason)})`);
        return false;
      }
      // 정산 전 매수는 정산이 끝날 때까지 체결을 다시 보고, 끝나면 보유 · 거래 · 계좌를 다시 받아 결과를 알림
      if (trade.status === 'PENDING') {
        void followPendingTrade(async () => (await tradeApi.getTrade(trade.id)).data).then((settled) => {
          refreshAfterSettlement(queryClient);
          if (settled?.status === 'COMPLETED') notify.success(`${trade.symbol} 매수 정산이 끝나 보유에 반영했습니다.`);
          if (settled?.status === 'CANCELLED') {
            notify.error(`${trade.symbol} 매수가 취소되었습니다(${cancelReasonLabel(settled.cancelReason)})`);
          }
        });
      }
      notify.success(formatTradeResult(trade));
      return true;
    } catch (error: unknown) {
      const guide = TRADE_ERROR_GUIDES[getApiErrorCode(error) ?? ''];
      notify.error(`주문 실패: ${guide ?? getApiErrorMessage(error, '알 수 없는 오류')}`);
      return false;
    }
  };

  // 기준가를 셀 거래일 일봉(지정가는 입력 가격)이 있는지(없으면 $0 으로 주문 확인을 띄우지 않게)
  const priced = executionPrice > 0;

  return { executionPrice, priced, submit, submitting: isPending };
};
