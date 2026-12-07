"""시장 스킬(미국 국채 10년물 금리 · 지수 흐름 · 원/달러 환율 자료)"""
from __future__ import annotations

from datetime import date

from app.core.analysis.trend import compute_trend
from app.core.models import Bar, Evidence
from app.core.tools.market import MarketTools

RATE = ("^TNX", "미국 국채 10년물 금리")
INDEXES = (("^GSPC", "S&P 500"), ("^NDX", "나스닥 100"))
YEAR_DAYS = 365


def _pct(value: float | None) -> str:
    return "—" if value is None else f"{value:+.1f}%"


def _year_ago(bars: list[Bar]) -> Bar | None:
    """마지막 봉보다 1년 앞이거나 그 전의 가장 가까운 봉"""
    target = bars[-1].date.toordinal() - YEAR_DAYS
    earlier = [b for b in bars if b.date.toordinal() <= target]
    return earlier[-1] if earlier else None


class MarketSkill:
    name = "market"
    description = "시장: 미국 국채 10년물 금리, S&P 500 · 나스닥 100 흐름, 원/달러 환율"
    guide = (
        "자료는 시장 전체 숫자다. 금리는 % 단위 값이고 1년 전과의 차이는 %p 로 말한다. 지수는 기간 수익률로, "
        "환율은 원 단위 값과 1년 전 대비 변화로 설명한다. 종목 질문에 시장 이야기를 섞을 때도 자료의 숫자만 쓴다. "
        "자료 없음에 있는 값은 확인할 수 없다고 말한다."
    )

    def __init__(self, lookback_days: int):
        self._lookback_days = lookback_days

    async def gather(self, symbol: str, tools: MarketTools) -> Evidence | None:
        lines: list[str] = []
        missing: list[str] = []
        dates: list[date] = []

        code, label = RATE
        bars = await tools.bars(code, self._lookback_days)
        if bars:
            last, old = bars[-1], _year_ago(bars)
            line = f"{label} {last.close:.2f}% (기준일 {last.date.isoformat()})"
            if old is not None:
                line += f", 1년 전 {old.close:.2f}% (차이 {last.close - old.close:+.2f}%p)"
            lines.append(line)
            dates.append(last.date)
        else:
            missing.append(label)

        for code, label in INDEXES:
            snapshot = compute_trend(await tools.bars(code, self._lookback_days))
            if snapshot is None:
                missing.append(label)
                continue
            parts = ", ".join(f"{r.label} {_pct(r.price)}" for r in snapshot.returns)
            lines.append(f"{label} {snapshot.close:.2f} (기준일 {snapshot.as_of.isoformat()}), 기간 수익률: {parts}")
            dates.append(snapshot.as_of)

        latest, past = await tools.fx_change(YEAR_DAYS)
        if latest is not None:
            line = f"원/달러 환율 {latest.rate:.2f}원 (기준일 {latest.date.isoformat()})"
            if past is not None:
                line += f", 1년 전 {past.rate:.2f}원 ({_pct((latest.rate / past.rate - 1) * 100)})"
            lines.append(line)
            dates.append(latest.date)
        else:
            missing.append("원/달러 환율")

        if not lines:
            return None
        if missing:
            lines.append(f"자료 없음: {', '.join(missing)}")
        return Evidence(lines=tuple(lines), as_of=max(dates))
