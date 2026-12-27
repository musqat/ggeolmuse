import React from 'react';
import { SOLID_FILL } from '@/styles/buttons';

interface OrderTypeToggleProps {
  orderType: 'buy' | 'sell';
  setOrderType: (type: 'buy' | 'sell') => void;
}

// 매수 · 매도 토글
const OrderTypeToggle: React.FC<OrderTypeToggleProps> = ({ orderType, setOrderType }) => {
  return (
    <div className="flex rounded-lg bg-elevated p-1 mb-6">
      <button
        type="button"
        aria-pressed={orderType === 'buy'}
        onClick={() => setOrderType('buy')}
        className={`flex-1 py-2 rounded-md font-medium transition-colors ${
          orderType === 'buy'
            ? `${SOLID_FILL.buy} shadow-sm`
            : 'text-tx-2'
        }`}
      >
        매수
      </button>
      <button
        type="button"
        aria-pressed={orderType === 'sell'}
        onClick={() => setOrderType('sell')}
        className={`flex-1 py-2 rounded-md font-medium transition-colors ${
          orderType === 'sell'
            ? `${SOLID_FILL.sell} shadow-sm`
            : 'text-tx-2'
        }`}
      >
        매도
      </button>
    </div>
  );
};

export default OrderTypeToggle;
