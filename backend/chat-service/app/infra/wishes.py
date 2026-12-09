"""원하는 전략 요약을 한국 날짜별로 세어 90일 두는 Redis 저장소"""
from __future__ import annotations

from collections.abc import Callable
from datetime import datetime, timedelta

from app.infra.quota import KST

KEEP_DAYS = 90
KEY_TTL_SECONDS = (KEEP_DAYS + 1) * 86_400  # 마지막 날 키가 읽기 범위를 다 지난 뒤 지워짐


class RedisWishStore:
    def __init__(self, redis, now: Callable[[], datetime] = lambda: datetime.now(KST)):
        self._redis = redis
        self._now = now

    def _key(self, day: datetime) -> str:
        return f"aichat:wishes:{day.astimezone(KST).strftime('%Y-%m-%d')}"

    async def record(self, summary: str) -> None:
        """오늘 키에 한 번 세고 정리 시간을 같은 트랜잭션으로"""
        key = self._key(self._now())
        async with self._redis.pipeline(transaction=True) as pipe:
            pipe.zincrby(key, 1, summary)
            pipe.expire(key, KEY_TTL_SECONDS)
            await pipe.execute()

    async def top(self, days: int, limit: int) -> list[tuple[str, int]]:
        """최근 days 일(오늘 포함) 합계가 큰 순, 같으면 글 순"""
        now = self._now()
        keys = [self._key(now - timedelta(days=back)) for back in range(days)]
        async with self._redis.pipeline(transaction=False) as pipe:
            for key in keys:
                pipe.zrange(key, 0, -1, withscores=True)
            rows = await pipe.execute()
        counts: dict[str, int] = {}
        for row in rows:
            for summary, score in row:
                counts[summary] = counts.get(summary, 0) + int(score)
        return sorted(counts.items(), key=lambda item: (-item[1], item[0]))[:limit]
