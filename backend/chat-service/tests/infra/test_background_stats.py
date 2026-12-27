import asyncio
import logging

from app.core.models import StoreUnavailable
from app.infra.background_stats import BackgroundStats


class _SlowStore:
    def __init__(self):
        self.gate = asyncio.Event()
        self.items = []
        self.error: Exception | None = None

    async def record(self, items):
        await self.gate.wait()
        if self.error:
            raise self.error
        self.items += items


async def test_record_returns_before_the_store_answers():
    store = _SlowStore()
    stats = BackgroundStats(store)
    await asyncio.wait_for(stats.record([("symbol", "AAPL")]), timeout=1)

    assert store.items == []
    store.gate.set()
    await stats.drain()
    assert store.items == [("symbol", "AAPL")]


async def test_store_failure_is_only_logged(caplog):
    store = _SlowStore()
    store.error = StoreUnavailable("TimeoutError")
    store.gate.set()
    stats = BackgroundStats(store)
    with caplog.at_level(logging.WARNING):
        await stats.record([("symbol", "AAPL")])
        await stats.drain()

    assert "통계 기록 실패" in caplog.text
