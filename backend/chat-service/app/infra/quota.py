"""Redis 하루 한도 · 거절 한도 · 대화 시작 한도 · 모델 호출 총량(하루는 한국 날짜)"""
from __future__ import annotations

from collections.abc import Callable
from datetime import datetime, timedelta, timezone

KST = timezone(timedelta(hours=9))
KEY_TTL_SECONDS = 90_000  # 25시간, 날짜 키 정리용


def _now_kst() -> datetime:
    return datetime.now(KST)


class RateLimiter:
    def __init__(self, redis, limit: int, reject_limit: int, start_limit: int, call_limit: int,
                 now: Callable[[], datetime] = _now_kst):
        self._redis = redis
        self._limit = limit
        self._reject_limit = reject_limit
        self._start_limit = start_limit
        self._call_limit = call_limit
        self._now = now

    def _day(self) -> str:
        return self._now().astimezone(KST).strftime("%Y-%m-%d")

    def _key(self, user_id: str) -> str:
        return f"aichat:daily:{user_id}:{self._day()}"

    async def _count(self, key: str) -> int:
        """한 번 세고 정리 시간을 같은 트랜잭션으로(세다 끊겨도 정리 시간 없는 키가 남지 않음)"""
        async with self._redis.pipeline(transaction=True) as pipe:
            pipe.incr(key)
            pipe.expire(key, KEY_TTL_SECONDS)
            count, _ = await pipe.execute()
        return int(count)

    async def remaining(self, user_id: str) -> int:
        val = await self._redis.get(self._key(user_id))
        return max(0, self._limit - (int(val) if val else 0))

    # 오늘 한 칸을 잡고 그 키 반환(먼저 INCR 로 올려 동시에 와도 한도를 안 넘음, 넘으면 되돌리고 None)
    async def try_acquire(self, user_id: str) -> str | None:
        key = self._key(user_id)
        if await self._count(key) > self._limit:
            await self._redis.decr(key)
            return None
        return key

    # 잡은 칸 반환(자정을 넘겨도 잡은 날의 키)
    async def release(self, slot: str) -> None:
        await self._redis.decr(slot)

    async def count_reject(self, user_id: str) -> bool:
        """거절 한 번 기록(오늘 거절이 한도 안이면 True, 칸 반환)"""
        return await self._count(f"aichat:rejected:{user_id}:{self._day()}") <= self._reject_limit

    async def count_start(self, user_id: str) -> bool:
        """대화 시작 한 번 기록(오늘 시작이 한도 안이면 True)"""
        return await self._count(f"aichat:started:{user_id}:{self._day()}") <= self._start_limit

    async def count_call(self, user_id: str) -> bool:
        """모델 호출 한 번 기록(오늘 호출이 총량 안이면 True, 칸을 돌려받는 거절 · 되물음도 셈)"""
        return await self._count(f"aichat:calls:{user_id}:{self._day()}") <= self._call_limit
