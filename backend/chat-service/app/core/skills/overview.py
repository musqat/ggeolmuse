"""종목 개요 스킬(회사 이름 · 현재가 · 주가 흐름을 한데 묶은 자료)"""
from __future__ import annotations

from app.core.analysis.trend import compute_trend
from app.core.models import Evidence
from app.core.skills.trend import trend_lines
from app.core.tools.market import MarketTools


class OverviewSkill:
    name = "overview"
    description = "회사 설명 · 흐름 읽기: 무슨 회사인지, 지금까지의 주가 흐름을 묶어서 읽기"
    guide = (
        "무슨 회사인지는 널리 알려진 사업 내용으로 짧게 말하되 매출 · 점유율 같은 숫자는 쓰지 않는다. "
        "흐름 읽기는 자료의 기간 수익률 · 52주 범위 · 낙폭 · 변동성을 묶어 지금까지 어떻게 움직였는지 설명한다."
    )

    def __init__(self, lookback_days: int):
        self._lookback_days = lookback_days

    async def gather(self, symbol: str, tools: MarketTools) -> Evidence | None:
        snapshot = compute_trend(await tools.bars(symbol, self._lookback_days))
        if snapshot is None:
            return None
        quote = await tools.quote(symbol)
        lines = [f"회사 이름 {quote.name}"] if quote is not None and quote.name else []
        return Evidence(lines=(*lines, *trend_lines(snapshot)), as_of=snapshot.as_of)
