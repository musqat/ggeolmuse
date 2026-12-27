import React, { useState } from 'react';
import { NumberInput } from '@/components/common/NumberInput';
import { useQuery } from '@tanstack/react-query';
import { addAmount } from '@/utils/amount';
import { Modal } from '@/components/common/Modal';
import { accountsApi, type AccountCash } from '@/services/api';
import { notify } from '@/components/common/notify';
import { DialogActions } from '@/components/common/DialogActions';
import { formatUsd, formatFxRate, formatKrw } from '../../../utils/format';
import { staleTimes } from '@services/queryKeys';

interface ExchangeModalProps {
  isOpen: boolean;
  onClose: () => void;
  onSubmit: (params: {
    fromCurrency: 'KRW' | 'USD';
    toCurrency: 'KRW' | 'USD';
    originalAmount: number;
    exchangeRate: number;
  }) =>Promise<void>;
  accountBalance: AccountCash | undefined;
}

const RATE_FAILED_MESSAGE = '환율을 불러오지 못했습니다. 다시 시도하거나 수동 환율 입력으로 넣어 주세요.';

// 한 번에 바꿀 수 있는 원화(서버 한도와 같은 값)
const MAX_EXCHANGE_KRW = 50_000_000;
const MAX_EXCHANGE_MESSAGE = `원화는 한 번에 ${formatKrw(MAX_EXCHANGE_KRW)}까지 환전할 수 있습니다`;

// KRW ↔ USD 환전 창(현재 환율 · 수동 환율 중 고름)
const ExchangeModal: React.FC<ExchangeModalProps> = ({
  isOpen,
  onClose,
  onSubmit,
  accountBalance,
}) => {
  const [exchangeFromCurrency, setExchangeFromCurrency] = useState<'KRW' | 'USD'>('KRW');
  const [exchangeAmount, setExchangeAmount] = useState('');
  const [useManualRate, setUseManualRate] = useState(false);
  const [manualExchangeRate, setManualExchangeRate] = useState('');

  // 환전에 쓸 현재 환율(못 받으면 다시 시도 · 수동 환율 안내)
  const rateQuery = useQuery({
    queryKey: ['exchange-rate', 'current'],
    queryFn: async () => (await accountsApi.getCurrentExchangeRate()).data,
    enabled: isOpen,
    staleTime: staleTimes.balance,
    retry: false,
  });
  const currentExchangeRate = rateQuery.data;

  // 수동 환율 입력 범위(서버 검사 범위와 같음)
  const { data: rateRange } = useQuery({
    queryKey: ['exchange-rate-range'],
    queryFn: async () => (await accountsApi.getExchangeRateRange()).data,
    enabled: isOpen,
    staleTime: staleTimes.reference,
  });

  const handleClose = () => {
    setExchangeAmount('');
    setExchangeFromCurrency('KRW');
    setUseManualRate(false);
    setManualExchangeRate('');
    onClose();
  };

  const handleSubmit = async () => {
    const amount = parseFloat(exchangeAmount);
    if (isNaN(amount) || amount <= 0) {
      notify.error('올바른 금액을 입력해주세요.');
      return;
    }
    if (exchangeFromCurrency === 'KRW' && amount > MAX_EXCHANGE_KRW) {
      notify.error(MAX_EXCHANGE_MESSAGE);
      return;
    }

    // 환율 결정: 수동 입력 우선, 아니면 현재 환율 사용
    let exchangeRate: number;
    if (useManualRate) {
      exchangeRate = parseFloat(manualExchangeRate);
      if (isNaN(exchangeRate) || exchangeRate <= 0) {
        notify.error('올바른 환율을 입력해주세요.');
        return;
      }
      if (rateRange && (exchangeRate < rateRange.min || exchangeRate > rateRange.max)) {
        notify.error(`환율은 ${rateRange.min} ~ ${rateRange.max}원 사이로 넣어 주세요.`);
        return;
      }
    } else {
      if (rateQuery.isError) {
        notify.error(RATE_FAILED_MESSAGE);
        return;
      }
      if (!currentExchangeRate || currentExchangeRate <= 0) {
        notify.error('환율 정보를 불러오는 중입니다. 잠시 후 다시 시도해주세요.');
        return;
      }
      exchangeRate = currentExchangeRate;
    }

    const toCurrency = exchangeFromCurrency === 'KRW' ? 'USD' : 'KRW';

    try {
      await onSubmit({
        fromCurrency: exchangeFromCurrency,
        toCurrency: toCurrency,
        originalAmount: amount,
        exchangeRate: exchangeRate,
      });
      handleClose();
    } catch {
      // 실패하면 창과 입력을 그대로 둠
    }
  };

  // 예상 환전 금액 계산
  const calculateExpectedAmount = (): string | null => {
    if (!exchangeAmount || parseFloat(exchangeAmount) <= 0) return null;

    const displayRate = useManualRate && manualExchangeRate
      ? parseFloat(manualExchangeRate)
      : currentExchangeRate;

    if (!displayRate || displayRate <= 0) return null;

    const amount = parseFloat(exchangeAmount);
    if (exchangeFromCurrency === 'KRW') {
      return formatUsd(amount / displayRate);
    } else {
      return formatKrw(amount * displayRate);
    }
  };

  const expectedAmount = calculateExpectedAmount();

  const footer = (
    <DialogActions
      onCancel={handleClose}
      onSubmit={handleSubmit}
      submitLabel="환전하기"
      tone="info"
      disabled={!exchangeAmount || parseFloat(exchangeAmount) <= 0}
    />
  );

  return (
    <Modal
      isOpen={isOpen}
      onClose={handleClose}
      title="환전"
      footer={footer}
      maxWidth="md"
    >
      {rateQuery.isError ? (
        <div role="alert" className="mb-4 p-3 bg-danger/10 rounded-lg flex items-center justify-between gap-3">
          <p className="text-sm text-danger">{RATE_FAILED_MESSAGE}</p>
          <button
            type="button"
            onClick={() => void rateQuery.refetch()}
            className="shrink-0 py-1 px-3 bg-elevated text-tx-1 rounded-md hover:bg-hover transition-colors text-sm"
          >
            다시 시도
          </button>
        </div>
      ) : (
        <div className="mb-4 p-3 bg-info/10 rounded-lg">
          <p className="text-sm text-info">
            현재 환율: {currentExchangeRate ? `${formatFxRate(currentExchangeRate)}/USD` : '불러오는 중'}
          </p>
        </div>
      )}

      <div className="space-y-4">
        <div>
          <label htmlFor="exchange-direction" className="block text-sm font-medium text-tx-1 mb-2">환전 방향</label>
          <select
            id="exchange-direction"
            value={exchangeFromCurrency}
            onChange={(e) => setExchangeFromCurrency(e.target.value as 'KRW' | 'USD')}
            className="w-full border border-line-strong rounded-md px-3 py-2 focus:ring-2 focus:ring-brand focus:border-brand"
          >
            <option value="KRW">KRW → USD</option>
            <option value="USD">USD → KRW</option>
          </select>
        </div>

        <div>
          <label htmlFor="exchange-amount" className="block text-sm font-medium text-tx-1 mb-2">
            환전 금액 ({exchangeFromCurrency})
          </label>
          <NumberInput
            id="exchange-amount"
            value={exchangeAmount}
            onChange={setExchangeAmount}
            placeholder={`환전할 ${exchangeFromCurrency} 금액`}
            showKoreanHint={exchangeFromCurrency === 'KRW'}
            className="w-full border border-line-strong rounded-md px-3 py-2 focus:ring-2 focus:ring-brand focus:border-brand"
          />

          {exchangeFromCurrency === 'KRW' && <p className="mt-1 text-xs text-tx-3">{MAX_EXCHANGE_MESSAGE}</p>}

          {/* 빠른 금액 버튼(누를 때마다 더함) */}
          <div className="grid grid-cols-3 gap-2 mt-2">
            {exchangeFromCurrency === 'KRW' ? (
              <>
                <button
                  onClick={() => setExchangeAmount((current) => addAmount(current, 1000000))}
                  className="py-2 px-3 bg-elevated text-tx-1 rounded-md hover:bg-hover transition-colors text-sm"
                >
                  +$1천 (₩100만)
                </button>
                <button
                  onClick={() => setExchangeAmount((current) => addAmount(current, 10000000))}
                  className="py-2 px-3 bg-elevated text-tx-1 rounded-md hover:bg-hover transition-colors text-sm"
                >
                  +$1만 (₩1000만)
                </button>
                <button
                  onClick={() => {
                    if (accountBalance) {
                      setExchangeAmount(Math.min(accountBalance.balanceKrw, MAX_EXCHANGE_KRW).toString());
                    }
                  }}
                  className="py-2 px-3 bg-brand-bg text-brand-dark rounded-md hover:bg-brand/20 transition-colors text-sm font-medium"
                >
                  {accountBalance && accountBalance.balanceKrw > MAX_EXCHANGE_KRW ? '최대' : '전액'}
                </button>
              </>
            ) : (
              <>
                <button
                  onClick={() => setExchangeAmount((current) => addAmount(current, 1000))}
                  className="py-2 px-3 bg-elevated text-tx-1 rounded-md hover:bg-hover transition-colors text-sm"
                >
                  +$1,000
                </button>
                <button
                  onClick={() => setExchangeAmount((current) => addAmount(current, 10000))}
                  className="py-2 px-3 bg-elevated text-tx-1 rounded-md hover:bg-hover transition-colors text-sm"
                >
                  +$10,000
                </button>
                <button
                  onClick={() => {
                    if (accountBalance) {
                      setExchangeAmount(accountBalance.balanceUsd.toString());
                    }
                  }}
                  className="py-2 px-3 bg-brand-bg text-brand-dark rounded-md hover:bg-brand/20 transition-colors text-sm font-medium"
                >
                  전액
                </button>
              </>
            )}
          </div>
        </div>

        <div>
          <div className="flex items-center space-x-2 mb-2">
            <input
              type="checkbox"
              id="useManualRate"
              checked={useManualRate}
              onChange={(e) => setUseManualRate(e.target.checked)}
              className="w-4 h-4 text-brand border-line-strong rounded focus:ring-brand"
            />
            <label htmlFor="useManualRate" className="text-sm font-medium text-tx-1">
              수동 환율 입력
            </label>
          </div>
          {useManualRate && (
            <>
              <input
                type="number"
                aria-label="수동 환율"
                value={manualExchangeRate}
                onChange={(e) => setManualExchangeRate(e.target.value)}
                placeholder="원하는 환율 입력 (예: 1350)"
                min={rateRange?.min}
                max={rateRange?.max}
                className="w-full border border-line-strong rounded-md px-3 py-2 focus:ring-2 focus:ring-brand focus:border-brand"
              />
              {rateRange && (
                <p className="text-xs text-tx-2 mt-1">
                  가능 범위: {formatFxRate(rateRange.min)} ~ {formatFxRate(rateRange.max)}
                </p>
              )}
            </>
          )}
        </div>

        {expectedAmount && (
          <div className="p-3 bg-surface/50 rounded-lg">
            <p className="text-sm text-tx-1">
              예상 환전 금액: {expectedAmount}
            </p>
            {useManualRate && manualExchangeRate && parseFloat(manualExchangeRate) > 0 && (
              <p className="text-xs text-brand mt-1">
                수동 환율: {formatFxRate(parseFloat(manualExchangeRate))}/USD
              </p>
            )}
          </div>
        )}
      </div>
    </Modal>
  );
};

export default ExchangeModal;
