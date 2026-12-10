"""원하는 전략 요약을 한국 날짜별로 세어 90일 두는 Postgres 저장소"""
from __future__ import annotations

import logging
from collections.abc import Callable
from datetime import datetime, timedelta

import asyncpg

from app.core.models import StoreUnavailable
from app.infra.quota import KST

log = logging.getLogger(__name__)

KEEP_DAYS = 90

CREATE_TABLE = """
CREATE TABLE IF NOT EXISTS chat_wish (
    day date NOT NULL,
    summary varchar(120) NOT NULL,
    count integer NOT NULL,
    PRIMARY KEY (day, summary)
)
"""


def pg_dsn(jdbc_url: str) -> str:
    """jdbc 주소에서 앞의 jdbc: 와 ? 뒤 선택 값을 뗀 Postgres 주소(db-backup 잡과 같음)"""
    url = jdbc_url.removeprefix("jdbc:")
    return url.split("?", 1)[0]


class PostgresWishStore:
    def __init__(self, pool: asyncpg.Pool | None, now: Callable[[], datetime] = lambda: datetime.now(KST)):
        self._pool = pool
        self._now = now
        self._table_ready = False

    async def _connection_pool(self) -> asyncpg.Pool:
        """표가 없으면 한 번 만들고 풀을 줌(연결 정보가 없으면 저장소 장애)"""
        if self._pool is None:
            raise StoreUnavailable("chat DB 연결 정보 없음")
        if not self._table_ready:
            await self._pool.execute(CREATE_TABLE)
            self._table_ready = True
        return self._pool

    async def record(self, summary: str) -> None:
        """오늘 한 번 세고 보관 기간이 지난 날을 같은 트랜잭션에서 지움(연결 정보가 없으면 기록만 건너뜀)"""
        if self._pool is None:
            log.warning("chat DB 연결 정보가 없어 원하는 전략을 기록하지 않음")
            return
        today = self._now().astimezone(KST).date()
        try:
            pool = await self._connection_pool()
            async with pool.acquire() as connection, connection.transaction():
                await connection.execute(
                    "INSERT INTO chat_wish (day, summary, count) VALUES ($1, $2, 1) "
                    "ON CONFLICT (day, summary) DO UPDATE SET count = chat_wish.count + 1",
                    today, summary)
                await connection.execute("DELETE FROM chat_wish WHERE day < $1", today - timedelta(days=KEEP_DAYS))
        except (asyncpg.PostgresError, asyncpg.InterfaceError, OSError) as exc:
            raise StoreUnavailable(type(exc).__name__) from exc

    async def top(self, days: int, limit: int) -> list[tuple[str, int]]:
        """최근 days 일(오늘 포함) 합계가 큰 순, 같으면 글 순"""
        today = self._now().astimezone(KST).date()
        try:
            pool = await self._connection_pool()
            rows = await pool.fetch(
                "SELECT summary, SUM(count)::integer AS total FROM chat_wish WHERE day > $1 "
                "GROUP BY summary ORDER BY total DESC, summary LIMIT $2",
                today - timedelta(days=days), limit)
        except (asyncpg.PostgresError, asyncpg.InterfaceError, OSError) as exc:
            raise StoreUnavailable(type(exc).__name__) from exc
        return [(row["summary"], row["total"]) for row in rows]
