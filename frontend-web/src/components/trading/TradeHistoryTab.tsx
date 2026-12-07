import React from 'react';
import { useQuery } from '@tanstack/react-query';
import { accountListQuery } from '../../hooks/useAccounts';
import { TradeHistoryList } from './history/TradeHistoryList';
import { tradeHistoryQuery } from '../../hooks/tradeQueries';
import { LoadError } from '../common/LoadError';
import { Spinner } from '../common/Spinner';

// 거래 화면의 거래 내역 탭(거래 내역 페이지와 같은 목록)
const TradeHistoryTab: React.FC = () => {
  const { data: accounts = [] } = useQuery(accountListQuery);

  const {
    data: transactions = [],
    isLoading: loading,
    error,
    refetch
  } = useQuery(tradeHistoryQuery);

  if (loading) {
    return (
      <div className="flex justify-center items-center py-12">
        <Spinner size="md" />
      </div>
    );
  }

  if (error) {
    return <LoadError message="거래내역을 불러오지 못했습니다" onRetry={() => void refetch()} className="my-6" />;
  }

  return (
    <TradeHistoryList
      transactions={transactions}
      accounts={accounts}
      onRefresh={() => refetch()}
    />
  );
};

export default TradeHistoryTab;
