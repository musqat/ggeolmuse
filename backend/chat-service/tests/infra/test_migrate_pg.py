import asyncio

import asyncpg
import pytest
from testcontainers.postgres import PostgresContainer

from app.infra.migrate import migrate


@pytest.fixture(scope="module")
def postgres():
    with PostgresContainer("postgres:16-alpine", driver=None) as container:
        yield container


@pytest.fixture
async def pool(postgres):
    pool = await asyncpg.create_pool(postgres.get_connection_url(), min_size=0, max_size=4)
    yield pool
    async with pool.acquire() as connection:
        await connection.execute("DROP SCHEMA public CASCADE; CREATE SCHEMA public")
    await pool.close()


def _files(tmp_path, **sql):
    for name, body in sql.items():
        (tmp_path / f"{name}.sql").write_text(body, encoding="utf-8")
    return tmp_path


async def _versions(pool):
    return [row["version"] for row in await pool.fetch("SELECT version FROM chat_schema_history ORDER BY version")]


async def test_applies_files_in_order_and_records_history(pool, tmp_path):
    folder = _files(tmp_path, **{"0002_b": "CREATE TABLE b (id int REFERENCES a(id))", "0001_a": "CREATE TABLE a (id int PRIMARY KEY)"})

    assert await migrate(pool, folder) == [1, 2]
    assert await _versions(pool) == [1, 2]


async def test_second_run_applies_nothing(pool, tmp_path):
    folder = _files(tmp_path, **{"0001_a": "CREATE TABLE a (id int)"})
    await migrate(pool, folder)

    assert await migrate(pool, folder) == []


async def test_concurrent_runs_apply_once(pool, tmp_path):
    folder = _files(tmp_path, **{"0001_a": "CREATE TABLE a (id int)"})

    results = await asyncio.gather(migrate(pool, folder), migrate(pool, folder))

    assert sorted(results) == [[], [1]]


async def test_failed_file_rolls_back_and_keeps_earlier(pool, tmp_path):
    folder = _files(tmp_path, **{"0001_a": "CREATE TABLE a (id int)", "0002_b": "CREATE TABLE b (id int); SELECT broken("})

    with pytest.raises(asyncpg.PostgresError):
        await migrate(pool, folder)

    assert await _versions(pool) == [1]
    assert await pool.fetchval("SELECT to_regclass('b')") is None


async def test_shipped_migrations_continue_a_database_made_by_the_old_startup(pool):
    await pool.execute("CREATE TABLE chat_stat (day date NOT NULL, kind varchar(16) NOT NULL, item varchar(40) NOT NULL, "
                       "count integer NOT NULL, PRIMARY KEY (day, kind, item))")
    await pool.execute("INSERT INTO chat_stat VALUES ('2026-12-10', 'symbol', 'AAPL', 3)")
    await pool.execute("CREATE TABLE chat_wish (day date)")

    assert await migrate(pool) == [1]
    assert await pool.fetchval("SELECT count FROM chat_stat WHERE item = 'AAPL'") == 3
    assert await pool.fetchval("SELECT to_regclass('chat_wish')") is None
