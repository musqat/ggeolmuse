import React from 'react';
import type { AccountRisk } from '../../../services/api';
import { formatPercent, formatSigned } from '../../../utils/format';
import { gainLossClass } from '../../../utils/gainLoss';
import { STAT_CARD_CLASS } from './StatsCards';

const percentOrDash = (value: number | null) => (value == null ? '-' : formatPercent(value));

// 이름 · 큰 값 · 아래 작은 줄 한 칸
const Cell: React.FC<{ label: string; detail?: string | null; tone?: string; children: React.ReactNode }> = ({
  label,
  detail,
  tone,
  children,
}) => (
  <div data-stat={label} className="min-w-0">
    <p className="text-sm font-medium text-tx-2">{label}</p>
    <p className={`text-xl font-bold mt-1 break-words ${tone || 'text-tx-1'}`}>{children}</p>
    {detail && <p className="text-xs text-tx-2 mt-1">{detail}</p>}
  </div>
);

// 계좌 수익 탭의 위험 카드(시간가중 수익률 · 최대 낙폭 · 변동성 · 샤프, 점이 모자라거나 받지 못했으면 안내 한 줄)
export const RiskStats: React.FC<{ risk: AccountRisk | null | undefined }> = ({ risk }) => (
  <section aria-label="위험 지표" className={STAT_CARD_CLASS}>
    <div className="mb-3 flex flex-wrap items-baseline justify-between gap-x-3 gap-y-1">
      <h3 className="text-base font-semibold text-tx-1">위험</h3>
      <span className="text-xs text-tx-2">달러 기준 · 추가 매수를 뺀 시간가중 수익률 · 백테스트와 같은 정의</span>
    </div>
    {risk ? (
      <div className="grid grid-cols-2 sm:grid-cols-4 gap-4">
        <Cell label="시간가중 수익률" tone={gainLossClass(risk.timeWeightedReturnPercent)}>
          {formatSigned(risk.timeWeightedReturnPercent, formatPercent)}
        </Cell>
        <Cell
          label="최대 낙폭"
          detail={
            risk.mddPeakDate &&
            `${risk.mddPeakDate} → ${risk.mddTroughDate}${risk.mddRecoveryDate ? ` · ${risk.mddRecoveryDate} 회복` : ' · 회복 전'}`
          }
        >
          {formatPercent(risk.mdd)}
        </Cell>
        <Cell label="변동성(연)">{percentOrDash(risk.volatility)}</Cell>
        <Cell label="샤프 비율" detail="무위험 연 3%">
          {risk.sharpe == null ? '-' : risk.sharpe.toFixed(2)}
        </Cell>
      </div>
    ) : (
      <p className="text-sm text-tx-2">
        {risk === undefined ? '수익 흐름을 아직 받지 못했습니다' : '거래일 30일부터 보입니다'}
      </p>
    )}
  </section>
);
