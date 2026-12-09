from datetime import UTC, datetime, timedelta

from app.infra.wishes import KEY_TTL_SECONDS, RedisWishStore


def _store(redis, clock):
    return RedisWishStore(redis, now=lambda: clock["now"])


async def test_top_counts_same_summary_across_days_most_wanted_first(fake_redis):
    clock = {"now": datetime(2026, 10, 16, 3, 0, tzinfo=UTC)}
    store = _store(fake_redis, clock)
    await store.record("매달 적립식")
    await store.record("하락 때 추가 매수")
    clock["now"] += timedelta(days=1)
    await store.record("매달 적립식")

    assert await store.top(days=90, limit=10) == [("매달 적립식", 2), ("하락 때 추가 매수", 1)]
    assert await store.top(days=90, limit=1) == [("매달 적립식", 2)]


async def test_top_reads_only_the_last_days(fake_redis):
    clock = {"now": datetime(2026, 1, 1, 3, 0, tzinfo=UTC)}
    store = _store(fake_redis, clock)
    await store.record("오래된 요청")
    clock["now"] += timedelta(days=90)
    await store.record("최근 요청")

    assert await store.top(days=90, limit=10) == [("최근 요청", 1)]


async def test_day_key_expires_after_90_days(fake_redis):
    clock = {"now": datetime(2026, 10, 16, 3, 0, tzinfo=UTC)}
    await _store(fake_redis, clock).record("매달 적립식")

    ttl = await fake_redis.ttl("aichat:wishes:2026-10-16")
    assert 89 * 86_400 < ttl <= KEY_TTL_SECONDS


async def test_empty_store_is_empty(fake_redis):
    assert await RedisWishStore(fake_redis).top(days=90, limit=10) == []
