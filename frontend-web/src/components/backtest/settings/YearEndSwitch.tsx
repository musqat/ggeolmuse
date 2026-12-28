import { useId } from 'react';
import type { BacktestOptionsState } from '../shared/backtestOptions';

const NOTE = '해마다 연말에 이익이 250만원이 될 만큼 팔고 같은 날 다시 사 양도세를 줄임. 손실이 나 있으면 이익과 상계';

// 기간 아래 "연말마다 250만원 공제 채우기" 켜고 끄기(양도세를 끄면 고를 수 없음)
export const YearEndSwitch = ({ options }: { options: BacktestOptionsState }) => {
  const { values, set } = options;
  const noteId = useId();
  const locked = !values.capitalGainsTax;
  const on = values.yearEndHarvest && !locked;
  return (
    <div className="mt-3 flex items-start gap-3 rounded-[10px] border border-line bg-canvas/45 px-3.5 py-3">
      <button
        type="button"
        role="switch"
        aria-checked={on}
        aria-disabled={locked || undefined}
        aria-label="연말마다 250만원 공제 채우기"
        aria-describedby={noteId}
        onClick={() => !locked && set('yearEndHarvest', !values.yearEndHarvest)}
        className={`relative mt-0.5 inline-flex h-6 w-11 shrink-0 rounded-full border transition-colors motion-reduce:transition-none ${
          on ? 'border-brand bg-brand' : 'border-line-strong bg-elevated'
        } aria-disabled:cursor-not-allowed aria-disabled:opacity-45`}
      >
        <span
          aria-hidden
          className={`absolute top-0.5 h-[18px] w-[18px] rounded-full transition-[left] motion-reduce:transition-none ${
            on ? 'left-[22px] bg-brand-ink' : 'left-0.5 bg-tx-2'
          }`}
        />
      </button>
      <div className="min-w-0 [word-break:keep-all]">
        <p className="text-sm font-medium text-tx-1">연말마다 250만원 공제 채우기</p>
        <p id={noteId} className="mt-0.5 text-xs text-tx-2">
          {locked ? '세부 설정에서 양도세를 켜면 고를 수 있음' : NOTE}
        </p>
      </div>
    </div>
  );
};
