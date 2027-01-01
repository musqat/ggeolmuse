import React, { useState } from 'react';
import { useAuth } from '../hooks/useAuth';
import { PageSpinner } from '../components/common/Spinner';
import { LoadError } from '../components/common/LoadError';

import { useAccountData } from '../hooks/useAccountData';
import { useAccountOperations } from '../hooks/useAccountOperations';
import { useAccountModals } from '../hooks/useAccountModals';

import { AccountPageHeader } from '../components/account/AccountPageHeader';
import { TotalAssetsSummary } from '../components/account/TotalAssetsSummary';
import { AccountCard } from '../components/account/AccountCard';
import CreateAccountModal from '../components/account/modals/CreateAccountModal';
import DepositModal from '../components/account/modals/DepositModal';
import ExchangeModal from '../components/account/modals/ExchangeModal';
import DeleteAccountModal from '../components/account/modals/DeleteAccountModal';
import { formatBalanceAmount } from '../utils/format';

const Account: React.FC = () => {
  const { isAuthenticated } = useAuth();

  const [hideBalances, setHideBalances] = useState(false);

  const {
    accounts,
    accountBalances,
    currentExchangeRate,
    exchangeRateFallback,
    rateUnavailable,
    totalAssets,
    stocksUnavailable,
    unpricedOf,
    loading,
    error,
    refetch
  } = useAccountData(isAuthenticated);

  const {
    createAccount,
    depositKrw,
    exchangeCurrency,
    deleteAccount
  } = useAccountOperations(refetch);

  const modals = useAccountModals();
  const selectedAccountId = modals.accountId;

  // 잔액 포맷팅
  const formatBalance = (amount: number, currency: 'KRW' | 'USD') => {
    if (hideBalances) {
      return currency === 'KRW' ? '₩***,***' : '$***.**';
    }

    return formatBalanceAmount(amount, currency);
  };

  if (loading) {
    return <PageSpinner />;
  }

  return (
    <div className="max-w-7xl mx-auto px-4 py-6">
      <div className="space-y-6">
        {/* 헤더 */}
        <AccountPageHeader
          hideBalances={hideBalances}
          onToggleBalances={() => setHideBalances(!hideBalances)}
          onCreateAccount={() => modals.show('create')}
        />

        {error && (
          <LoadError message={error} onRetry={() => { void refetch(); }} />
        )}
        {rateUnavailable && (
          <LoadError message="환율을 불러오지 못해 총 자산을 계산하지 못했습니다" onRetry={() => { void refetch(); }} />
        )}

        {/* 총 자산 요약 */}
        {(accounts.length > 0 || !error) && (
          <TotalAssetsSummary
            totalAssets={rateUnavailable ? null : totalAssets}
            accountCount={accounts.length}
            currentExchangeRate={currentExchangeRate}
            exchangeRateFallback={exchangeRateFallback}
            formatBalance={formatBalance}
            stocksUnavailable={stocksUnavailable}
            unpricedSymbols={unpricedOf('all')}
          />
        )}

        {/* 계좌 목록 */}
        <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-6">
          {accounts.map((account) => {
            const balance = accountBalances.get(account.accountId);
            if (!balance) return null;

            return (
              <AccountCard
                key={account.accountId}
                account={account}
                balance={balance}
                formatBalance={formatBalance}
                onDeposit={() => modals.show('deposit', account.accountId)}
                onExchange={() => modals.show('exchange', account.accountId)}
                onDelete={() => modals.show('delete', account.accountId)}
              />
            );
          })}
        </div>

        {/* 빈 상태 */}
        {accounts.length === 0 && !error && (
          <div className="bg-surface rounded-xl shadow-sm border border-line/50 p-12 text-center">
            <h3 className="text-lg font-semibold text-tx-1 mb-2">계좌가 없습니다</h3>
            <p className="text-tx-2 mb-6">첫 번째 계좌를 생성하여 투자를 시작해보세요</p>
            <button
              onClick={() => modals.show('create')}
              className="px-6 py-3 bg-brand text-brand-ink rounded-lg hover:bg-brand-dark transition-colors"
            >
              계좌 생성하기
            </button>
          </div>
        )}
      </div>

      <CreateAccountModal
        isOpen={modals.open === 'create'}
        onClose={modals.close}
        onSubmit={async (accountName: string, commissionRate: number, slippageRate: number) => {
          await createAccount({ accountName, commissionRate, slippageRate });
        }}
      />

      <DepositModal
        isOpen={modals.open === 'deposit'}
        onClose={modals.close}
        onSubmit={async (amount: number) => {
          if (selectedAccountId) {
            await depositKrw({ accountId: selectedAccountId, amount });
          }
        }}
      />

      <ExchangeModal
        isOpen={modals.open === 'exchange'}
        onClose={modals.close}
        onSubmit={async (params) => {
          if (selectedAccountId) {
            await exchangeCurrency({
              accountId: selectedAccountId,
              fromCurrency: params.fromCurrency,
              amount: params.originalAmount,
              exchangeRate: params.exchangeRate
            });
          }
        }}
        accountBalance={selectedAccountId ? accountBalances.get(selectedAccountId) : undefined}
      />

      <DeleteAccountModal
        isOpen={modals.open === 'delete'}
        onClose={modals.close}
        onConfirm={async () => {
          if (selectedAccountId) {
            await deleteAccount({ accountId: selectedAccountId });
          }
        }}
      />
    </div>
  );
};

export default Account;
