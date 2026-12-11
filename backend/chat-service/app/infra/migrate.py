"""chat DB 마이그레이션(번호 붙은 SQL 파일을 차례로 한 번씩, 적용 이력은 chat_schema_history)"""
from __future__ import annotations

import logging
from pathlib import Path

import asyncpg

log = logging.getLogger(__name__)

MIGRATIONS = Path(__file__).parent / "migrations"
# 레플리카가 동시에 떠도 한 곳만 적용하는 advisory lock 번호
LOCK_ID = 7_244_001

HISTORY = """
CREATE TABLE IF NOT EXISTS chat_schema_history (
    version integer PRIMARY KEY,
    name varchar(100) NOT NULL,
    applied_at timestamptz NOT NULL DEFAULT now()
)
"""


def _pending(directory: Path, applied: set[int]) -> list[tuple[int, Path]]:
    """번호 순으로 아직 안 적용한 파일(이름은 0001_설명.sql)"""
    files = sorted((int(path.name.split("_", 1)[0]), path) for path in directory.glob("*.sql"))
    return [(version, path) for version, path in files if version not in applied]


async def migrate(pool: asyncpg.Pool, directory: Path = MIGRATIONS) -> list[int]:
    """아직 안 적용한 파일을 파일마다 한 트랜잭션으로 적용하고 적용한 번호를 줌"""
    async with pool.acquire() as connection:
        await connection.execute("SELECT pg_advisory_lock($1)", LOCK_ID)
        try:
            await connection.execute(HISTORY)
            applied = {row["version"] for row in await connection.fetch("SELECT version FROM chat_schema_history")}
            done: list[int] = []
            for version, path in _pending(directory, applied):
                async with connection.transaction():
                    await connection.execute(path.read_text(encoding="utf-8"))
                    await connection.execute("INSERT INTO chat_schema_history (version, name) VALUES ($1, $2)",
                                             version, path.name)
                log.info("chat DB 마이그레이션 적용: %s", path.name)
                done.append(version)
            return done
        finally:
            await connection.execute("SELECT pg_advisory_unlock($1)", LOCK_ID)
