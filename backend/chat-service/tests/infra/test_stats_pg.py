from datetime import UTC, datetime, timedelta

import asyncpg
import pytest
from testcontainers.postgres import PostgresContainer

from app.core.models import StoreUnavailable
from app.infra.stats import KEEP_DAYS, PostgresStatStore, pg_dsn


@pytest.fixture(scope="module")
def postgres():
    with PostgresContainer("postgres:16-alpine", driver=None) as container:
        yield container


@pytest.fixture
async def pool(postgres):
    pool = await asyncpg.create_pool(postgres.get_connection_url(), min_size=0, max_size=2)
    yield pool
    async with pool.acquire() as connection:
        await connection.execute("DROP TABLE IF EXISTS chat_stat, chat_schema_history")
    await pool.close()


def _store(pool, clock):
    return PostgresStatStore(pool, now=lambda: clock["now"])


async def test_top_counts_one_kind_across_days_most_first(pool):
    clock = {"now": datetime(2026, 10, 16, 3, 0, tzinfo=UTC)}
    store = _store(pool, clock)
    await store.record([("symbol", "AAPL")])
    await store.record([("symbol", "TSLA")])
    await store.record([("symbol", "AAPL"), ("mode", "DCA")])
    clock["now"] += timedelta(days=1)
    await store.record([("symbol", "NVDA")])
    await store.record([("symbol", "TSLA")])

    assert await store.top("symbol", days=90, limit=10) == [("AAPL", 2), ("TSLA", 2), ("NVDA", 1)]
    assert await store.top("symbol", days=1, limit=10) == [("NVDA", 1), ("TSLA", 1)]
    assert await store.top("symbol", days=90, limit=1) == [("AAPL", 2)]
    assert await store.top("mode", days=90, limit=10) == [("DCA", 1)]


async def test_totals_sum_each_kind(pool):
    clock = {"now": datetime(2026, 10, 16, 3, 0, tzinfo=UTC)}
    store = _store(pool, clock)
    await store.record([("symbol", "AAPL")])
    await store.record([("symbol", "TSLA")])
    await store.record([("mode", "CONDITIONAL_PURCHASE"), ("beyond", "INDICATOR")])

    assert await store.totals(days=90) == {"symbol": 2, "mode": 1, "beyond": 1}


async def test_day_is_korean_date(pool):
    clock = {"now": datetime(2026, 10, 16, 14, 59, tzinfo=UTC)}  # 한국 23:59
    store = _store(pool, clock)
    await store.record([("symbol", "AAPL")])
    clock["now"] += timedelta(minutes=2)  # 한국 다음 날 00:01
    await store.record([("symbol", "AAPL")])

    async with pool.acquire() as connection:
        rows = await connection.fetch("SELECT day::text, count FROM chat_stat ORDER BY day")
    assert [(row["day"], row["count"]) for row in rows] == [("2026-10-16", 1), ("2026-10-17", 1)]


async def test_record_drops_days_past_keep_window(pool):
    clock = {"now": datetime(2026, 1, 1, 3, 0, tzinfo=UTC)}
    store = _store(pool, clock)
    await store.record([("symbol", "OLD")])
    clock["now"] += timedelta(days=1)
    await store.record([("symbol", "LAST")])
    clock["now"] += timedelta(days=KEEP_DAYS)
    await store.record([("symbol", "NOW")])

    assert await store.top("symbol", days=KEEP_DAYS, limit=10) == [("NOW", 1)]
    async with pool.acquire() as connection:
        left = {row["item"] for row in await connection.fetch("SELECT item FROM chat_stat")}
    assert left == {"LAST", "NOW"}


async def test_old_wish_table_is_dropped(pool):
    async with pool.acquire() as connection:
        await connection.execute("CREATE TABLE chat_wish (day date, summary varchar(120), count integer)")
    await _store(pool, {"now": datetime(2026, 10, 16, tzinfo=UTC)}).record([("symbol", "AAPL")])

    async with pool.acquire() as connection:
        assert await connection.fetchval("SELECT to_regclass('chat_wish')") is None


async def test_without_pool_record_is_quiet_and_reads_are_unavailable():
    store = PostgresStatStore(None)

    await store.record([("symbol", "AAPL")])
    with pytest.raises(StoreUnavailable):
        await store.top("symbol", days=90, limit=10)
    with pytest.raises(StoreUnavailable):
        await store.totals(days=90)


async def test_database_errors_become_unavailable(postgres):
    pool = await asyncpg.create_pool(postgres.get_connection_url(), min_size=0, max_size=1)
    await pool.close()
    store = PostgresStatStore(pool)

    with pytest.raises(StoreUnavailable):
        await store.record([("symbol", "AAPL")])
    with pytest.raises(StoreUnavailable):
        await store.top("symbol", days=90, limit=10)
    with pytest.raises(StoreUnavailable):
        await store.totals(days=90)


def test_pg_dsn_strips_jdbc_prefix_and_options():
    assert pg_dsn("jdbc:postgresql://db.example:5432/ggeolmuse_chat?sslmode=require") == \
        "postgresql://db.example:5432/ggeolmuse_chat"
    assert pg_dsn("postgresql://localhost/chatdb") == "postgresql://localhost/chatdb"
