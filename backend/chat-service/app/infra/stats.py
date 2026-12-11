"""물어본 종목 · 추천 전략 · 안 되는 분류를 한국 날짜별로 세어 90일 두는 Postgres 저장소"""
from __future__ import annotations

import asyncio
import logging
from collections.abc import Callable, Sequence
from datetime import datetime, timedelta

import asyncpg

from app.core.models import StoreUnavailable
from app.infra.quota import KST

log = logging.getLogger(__name__)

KEEP_DAYS = 90

CREATE_TABLE = """
CREATE TABLE IF NOT EXISTS chat_stat (
    day date NOT NULL,
    kind varchar(16) NOT NULL,
    item varchar(40) NOT NULL,
    count integer NOT NULL,
    PRIMARY KEY (day, kind, item)
)
"""
# 옛 원한 전략 표 정리
DROP_OLD_TABLE = "DROP TABLE IF EXISTS chat_wish"

UNAVAILABLE = (asyncpg.PostgresError, asyncpg.InterfaceError, OSError)


def pg_dsn(jdbc_url: str) -> str:
    """jdbc 주소에서 앞의 jdbc: 와 ? 뒤 선택 값을 뗀 Postgres 주소(db-backup 잡과 같음)"""
    url = jdbc_url.removeprefix("jdbc:")
    return url.split("?", 1)[0]


class PostgresStatStore:
    def __init__(self, pool: asyncpg.Pool | None, now: Callable[[], datetime] = lambda: datetime.now(KST)):
        self._pool = pool
        self._now = now
        self._table_ready = False
        self._table_lock = asyncio.Lock()

    def _today(self):
        return self._now().astimezone(KST).date()

    async def _connection_pool(self) -> asyncpg.Pool:
        """표가 없으면 한 번 만들고 풀을 줌(연결 정보가 없으면 저장소 장애)"""
        if self._pool is None:
            raise StoreUnavailable("chat DB 연결 정보 없음")
        async with self._table_lock:
            if not self._table_ready:
                await self._pool.execute(CREATE_TABLE)
                await self._pool.execute(DROP_OLD_TABLE)
                self._table_ready = True
        return self._pool

    async def record(self, items: Sequence[tuple[str, str]]) -> None:
        """(종류, 값)마다 오늘 한 번 세고 보관 기간이 지난 날을 같은 트랜잭션에서 지움(연결 정보가 없으면 기록만 건너뜀)"""
        if self._pool is None:
            log.warning("chat DB 연결 정보가 없어 통계를 기록하지 않음")
            return
        today = self._today()
        try:
            pool = await self._connection_pool()
            async with pool.acquire() as connection, connection.transaction():
                for kind, item in items:
                    await connection.execute(
                        "INSERT INTO chat_stat (day, kind, item, count) VALUES ($1, $2, $3, 1) "
                        "ON CONFLICT (day, kind, item) DO UPDATE SET count = chat_stat.count + 1",
                        today, kind, item)
                await connection.execute("DELETE FROM chat_stat WHERE day < $1", today - timedelta(days=KEEP_DAYS))
        except UNAVAILABLE as exc:
            raise StoreUnavailable(type(exc).__name__) from exc

    async def top(self, kind: str, days: int, limit: int) -> list[tuple[str, int]]:
        """한 종류의 최근 days 일(오늘 포함) 합계가 큰 순, 같으면 값 순"""
        try:
            pool = await self._connection_pool()
            rows = await pool.fetch(
                "SELECT item, SUM(count)::integer AS total FROM chat_stat WHERE kind = $1 AND day > $2 "
                "GROUP BY item ORDER BY total DESC, item LIMIT $3",
                kind, self._today() - timedelta(days=days), limit)
        except UNAVAILABLE as exc:
            raise StoreUnavailable(type(exc).__name__) from exc
        return [(row["item"], row["total"]) for row in rows]

    async def totals(self, days: int) -> dict[str, int]:
        """종류별 최근 days 일 합계(기록이 없는 종류는 빠짐)"""
        try:
            pool = await self._connection_pool()
            rows = await pool.fetch(
                "SELECT kind, SUM(count)::integer AS total FROM chat_stat WHERE day > $1 GROUP BY kind",
                self._today() - timedelta(days=days))
        except UNAVAILABLE as exc:
            raise StoreUnavailable(type(exc).__name__) from exc
        return {row["kind"]: row["total"] for row in rows}
