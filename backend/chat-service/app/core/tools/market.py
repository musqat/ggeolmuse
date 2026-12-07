"""스킬이 쓰는 시세 도구(조회 기간은 여기서)"""
from __future__ import annotations

from collections.abc import Callable
from datetime import date, timedelta

from app.core.models import Bar, Dividend, FxRate, Quote
from app.core.ports import MarketData

# 지난 환율을 찾아 거슬러 가는 날 수(휴일 · 주말)
FX_LOOKBACK_DAYS = 7


class MarketTools:
    def __init__(self, market: MarketData, today: Callable[[], date] = date.today):
        self._market = market
        self._today = today

    def today(self) -> date:
        return self._today()

    async def quote(self, symbol: str) -> Quote | None:
        """현재가 · 이름 · 상장 여부(없는 종목이면 None)"""
        return await self._market.quote(symbol)

    async def bars(self, symbol: str, days: int) -> list[Bar]:
        """최근 days 일(달력)의 일봉, 오래된 것부터"""
        end = self._today()
        return await self._market.bars(symbol, end - timedelta(days=days), end)

    async def dividends(self, symbol: str, years: int) -> list[Dividend]:
        """최근 years 년의 배당, 오래된 것부터"""
        end = self._today()
        return await self._market.dividends(symbol, end - timedelta(days=365 * years), end)

    async def fx_change(self, days: int) -> tuple[FxRate | None, FxRate | None]:
        """최신 환율과 그보다 days 일 앞(없으면 그 전 일주일 안 가장 가까운 날) 환율"""
        latest = await self._market.fx(None)
        if latest is None:
            return None, None
        target = latest.date - timedelta(days=days)
        for back in range(FX_LOOKBACK_DAYS):
            past = await self._market.fx(target - timedelta(days=back))
            if past is not None:
                return latest, past
        return latest, None
