import asyncio

from app.infra.stats import PostgresStatStore


class _SlowPool:
    """execute 사이에 다른 요청이 끼어들게 잠깐 쉬는 풀"""

    def __init__(self):
        self.executed: list[str] = []

    async def execute(self, sql):
        self.executed.append(sql)
        await asyncio.sleep(0)

    async def fetch(self, sql, *args):
        return []


async def test_concurrent_first_requests_create_table_once():
    pool = _SlowPool()
    store = PostgresStatStore(pool)
    await asyncio.gather(*(store.totals(7) for _ in range(5)))

    assert sum("CREATE TABLE" in sql for sql in pool.executed) == 1
