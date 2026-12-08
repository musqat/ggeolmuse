"""시장 스킬(미국 국채 10년물 금리 · 지수 흐름 · 원/달러 환율 자료)"""
from __future__ import annotations

import asyncio
from datetime import date

from app.core.analysis.trend import compute_trend
from app.core.models import Bar, Evidence, MarketUnavailable
from app.core.skills.lines import pct
from app.core.tools.market import YEAR_DAYS, MarketTools

RATE = ("^TNX", "미국 국채 10년물 금리")
INDEXES = (("^GSPC", "S&P 500"), ("^NDX", "나스닥 100"))
FX = "원/달러 환율"

# 출처 하나의 자료 줄과 기준일(자료가 없으면 None)
Found = tuple[str, date] | None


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
        """출처마다 동시에 부르고 실패한 출처만 자료 없음(모두 실패하면 MarketUnavailable)"""
        labels = [RATE[1], *(label for _, label in INDEXES), FX]
        results = await asyncio.gather(
            self._rate(tools),
            *(self._index(tools, code, label) for code, label in INDEXES),
            self._fx(tools),
            return_exceptions=True,
        )
        failures = [r for r in results if isinstance(r, MarketUnavailable)]
        if len(failures) == len(results):
            raise failures[0]

        lines: list[str] = []
        missing: list[str] = []
        dates: list[date] = []
        for label, result in zip(labels, results, strict=True):
            if result is None or isinstance(result, MarketUnavailable):
                missing.append(label)
                continue
            if isinstance(result, BaseException):
                raise result
            line, as_of = result
            lines.append(line)
            dates.append(as_of)

        if not lines:
            return None
        if missing:
            lines.append(f"자료 없음: {', '.join(missing)}")
        return Evidence(lines=tuple(lines), as_of=max(dates))

    async def _rate(self, tools: MarketTools) -> Found:
        code, label = RATE
        bars = await tools.bars(code, self._lookback_days)
        if not bars:
            return None
        last, old = bars[-1], _year_ago(bars)
        line = f"{label} {last.close:.2f}% (기준일 {last.date.isoformat()})"
        if old is not None:
            line += f", 1년 전 {old.close:.2f}% (차이 {last.close - old.close:+.2f}%p)"
        return line, last.date

    async def _index(self, tools: MarketTools, code: str, label: str) -> Found:
        snapshot = compute_trend(await tools.bars(code, self._lookback_days))
        if snapshot is None:
            return None
        parts = ", ".join(f"{r.label} {pct(r.price)}" for r in snapshot.returns)
        return f"{label} {snapshot.close:.2f} (기준일 {snapshot.as_of.isoformat()}), 기간 수익률: {parts}", snapshot.as_of

    async def _fx(self, tools: MarketTools) -> Found:
        latest, past = await tools.fx_change(YEAR_DAYS)
        if latest is None:
            return None
        line = f"{FX} {latest.rate:.2f}원 (기준일 {latest.date.isoformat()})"
        if past is not None:
            line += f", 1년 전 {past.rate:.2f}원 ({pct((latest.rate / past.rate - 1) * 100)})"
        return line, latest.date
