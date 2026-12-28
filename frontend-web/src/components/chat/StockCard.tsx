import React from 'react';
import type { StockCardData } from '../../services/aiChatApi';
import { formatUsdPrice } from '../../utils/format';

interface StockCardProps {
  card: StockCardData;
  onStrategy: () => void;
}

const percent = (value: number) => `${value > 0 ? '+' : ''}${value.toFixed(1)}%`;

// 숫자 한 줄(구하지 못한 칸은 뺌)
const cardLine = (card: StockCardData): string =>
  [
    `현재가 ${formatUsdPrice(card.price)}`,
    card.change_1y !== null ? `1년 ${percent(card.change_1y)}` : null,
    card.low_52w !== null && card.high_52w !== null ? `52주 ${formatUsdPrice(card.low_52w)} ~ ${formatUsdPrice(card.high_52w)}` : null,
    card.dividend_yield !== null ? `배당 수익률 ${card.dividend_yield.toFixed(1)}%` : null,
  ]
    .filter((part) => part !== null)
    .join(' · ');

// 종목 대화를 열 때 보이는 숫자 카드(모델 · 한도 없음)와 그 종목으로 전략 대화를 여는 단추
const StockCard: React.FC<StockCardProps> = ({ card, onStrategy }) => (
  <div className="text-sm p-3 rounded-lg bg-elevated text-tx-1 mr-8 space-y-2">
    <p>{cardLine(card)}</p>
    <button
      onClick={onStrategy}
      className="px-3 py-1.5 border border-line-strong text-tx-1 rounded-lg hover:bg-surface"
    >
      이 종목으로 전략 돌려 보기
    </button>
  </div>
);

export default StockCard;
