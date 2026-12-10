from datetime import UTC, datetime, timedelta

import asyncpg
import pytest
from testcontainers.postgres import PostgresContainer

from app.core.models import StoreUnavailable
from app.infra.wishes import KEEP_DAYS, PostgresWishStore, pg_dsn


@pytest.fixture(scope="module")
def postgres():
    with PostgresContainer("postgres:16-alpine", driver=None) as container:
        yield container


@pytest.fixture
async def pool(postgres):
    pool = await asyncpg.create_pool(postgres.get_connection_url(), min_size=0, max_size=2)
    yield pool
    async with pool.acquire() as connection:
        await connection.execute("DROP TABLE IF EXISTS chat_wish")
    await pool.close()


def _store(pool, clock):
    return PostgresWishStore(pool, now=lambda: clock["now"])


async def test_top_counts_same_summary_across_days_most_wanted_first(pool):
    clock = {"now": datetime(2026, 10, 16, 3, 0, tzinfo=UTC)}
    store = _store(pool, clock)
    await store.record("매달 적립식")
    await store.record("하락 때 추가 매수")
    await store.record("매달 적립식")
    clock["now"] += timedelta(days=1)
    await store.record("한 번에 사서 들고 있기")
    await store.record("하락 때 추가 매수")

    assert await store.top(days=90, limit=10) == [("매달 적립식", 2), ("하락 때 추가 매수", 2), ("한 번에 사서 들고 있기", 1)]
    assert await store.top(days=1, limit=10) == [("하락 때 추가 매수", 1), ("한 번에 사서 들고 있기", 1)]
    assert await store.top(days=90, limit=1) == [("매달 적립식", 2)]


async def test_day_is_korean_date(pool):
    clock = {"now": datetime(2026, 10, 16, 14, 59, tzinfo=UTC)}  # 한국 23:59
    store = _store(pool, clock)
    await store.record("매달 적립식")
    clock["now"] += timedelta(minutes=2)  # 한국 다음 날 00:01
    await store.record("매달 적립식")

    async with pool.acquire() as connection:
        rows = await connection.fetch("SELECT day::text, count FROM chat_wish ORDER BY day")
    assert [(row["day"], row["count"]) for row in rows] == [("2026-10-16", 1), ("2026-10-17", 1)]


async def test_record_drops_days_past_keep_window(pool):
    clock = {"now": datetime(2026, 1, 1, 3, 0, tzinfo=UTC)}
    store = _store(pool, clock)
    await store.record("오래된 것")
    clock["now"] += timedelta(days=1)
    await store.record("마지막 날 남는 것")
    clock["now"] += timedelta(days=KEEP_DAYS)
    await store.record("오늘")

    assert await store.top(days=KEEP_DAYS, limit=10) == [("오늘", 1)]
    async with pool.acquire() as connection:
        left = {row["summary"] for row in await connection.fetch("SELECT summary FROM chat_wish")}
    assert left == {"마지막 날 남는 것", "오늘"}


async def test_without_pool_record_is_quiet_and_top_is_unavailable():
    store = PostgresWishStore(None)

    await store.record("매달 적립식")
    with pytest.raises(StoreUnavailable):
        await store.top(days=90, limit=10)


async def test_database_errors_become_unavailable(postgres):
    pool = await asyncpg.create_pool(postgres.get_connection_url(), min_size=0, max_size=1)
    await pool.close()
    store = PostgresWishStore(pool)

    with pytest.raises(StoreUnavailable):
        await store.record("매달 적립식")
    with pytest.raises(StoreUnavailable):
        await store.top(days=90, limit=10)


def test_pg_dsn_strips_jdbc_prefix_and_options():
    assert pg_dsn("jdbc:postgresql://db.example:5432/ggeolmuse_chat?sslmode=require") == \
        "postgresql://db.example:5432/ggeolmuse_chat"
    assert pg_dsn("postgresql://localhost/chatdb") == "postgresql://localhost/chatdb"
