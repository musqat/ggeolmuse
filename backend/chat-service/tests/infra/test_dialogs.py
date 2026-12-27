import json
from dataclasses import replace
from datetime import date

from app.infra.dialogs import RedisDialogStore

TTL = 3600


async def test_create_then_load_round_trips_fields(fake_redis):
    store = RedisDialogStore(fake_redis, ttl_seconds=TTL)
    dialog = await store.create("u1", ("TSLA",))
    changed = replace(dialog, mode="DCA", start=date(2020, 1, 1), end=None, amount=1_000_000.0,
                      note="배당주 고르기는 없어요", beyond="OTHER", options=(("stopLossRate", 0.1),), direction="RISE", calls=2,
                      last_ask="어떤 종목으로 해 볼까요? (예: 애플, AAPL)")
    await store.save(changed)

    assert dialog.symbols == ("TSLA",) and dialog.calls == 0
    assert await store.load("u1", dialog.id) == changed


async def test_saved_before_beyond_loads_without_it(fake_redis):
    store = RedisDialogStore(fake_redis, ttl_seconds=TTL)
    dialog = await store.create("u1", ())
    key = f"aichat:rec:u1:{dialog.id}"
    old = json.loads(await fake_redis.get(key))
    del old["beyond"]
    await fake_redis.set(key, json.dumps(old))

    assert (await store.load("u1", dialog.id)).beyond is None


async def test_saved_before_options_loads_empty(fake_redis):
    store = RedisDialogStore(fake_redis, ttl_seconds=TTL)
    dialog = await store.create("u1", ())
    key = f"aichat:rec:u1:{dialog.id}"
    old = json.loads(await fake_redis.get(key))
    del old["options"]
    await fake_redis.set(key, json.dumps(old))

    assert (await store.load("u1", dialog.id)).options == ()


async def test_saved_before_direction_loads_without_it(fake_redis):
    store = RedisDialogStore(fake_redis, ttl_seconds=TTL)
    dialog = await store.create("u1", ())
    key = f"aichat:rec:u1:{dialog.id}"
    old = json.loads(await fake_redis.get(key))
    del old["direction"]
    await fake_redis.set(key, json.dumps(old))

    assert (await store.load("u1", dialog.id)).direction is None


async def test_other_user_cannot_load(fake_redis):
    store = RedisDialogStore(fake_redis, ttl_seconds=TTL)
    dialog = await store.create("u1", ())

    assert await store.load("u2", dialog.id) is None


async def test_bad_id_is_none(fake_redis):
    assert await RedisDialogStore(fake_redis, ttl_seconds=TTL).load("u1", "not-a-uuid") is None


async def test_delete_removes(fake_redis):
    store = RedisDialogStore(fake_redis, ttl_seconds=TTL)
    dialog = await store.create("u1", ())
    await store.delete(dialog)

    assert await store.load("u1", dialog.id) is None


async def test_ttl_is_set_on_create_and_save(fake_redis):
    store = RedisDialogStore(fake_redis, ttl_seconds=TTL)
    dialog = await store.create("u1", ())
    key = f"aichat:rec:u1:{dialog.id}"
    assert 0 < await fake_redis.ttl(key) <= TTL

    await fake_redis.persist(key)
    await store.save(replace(dialog, calls=1))
    assert 0 < await fake_redis.ttl(key) <= TTL


async def test_model_calls_are_counted_per_dialog_and_cleared_with_it(fake_redis):
    store = RedisDialogStore(fake_redis, ttl_seconds=TTL)
    dialog = await store.create("u1", ())

    assert [await store.count_call(dialog) for _ in range(3)] == [1, 2, 3]
    await store.uncount_call(dialog)
    assert await store.count_call(dialog) == 3
    assert 0 < await fake_redis.ttl(f"aichat:rec-calls:u1:{dialog.id}") <= TTL
    await store.delete(dialog)
    assert await store.count_call(dialog) == 1
