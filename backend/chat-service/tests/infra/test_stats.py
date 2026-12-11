import asyncio

from app.infra import stats
from app.infra.stats import PostgresStatStore


class _Pool:
    async def fetch(self, sql, *args):
        return []


async def test_concurrent_first_requests_migrate_once(monkeypatch):
    calls = []

    async def slow_migrate(pool):
        calls.append(pool)
        await asyncio.sleep(0)
        return []

    monkeypatch.setattr(stats, "migrate", slow_migrate)
    store = PostgresStatStore(_Pool())
    await asyncio.gather(*(store.totals(7) for _ in range(5)))

    assert len(calls) == 1
