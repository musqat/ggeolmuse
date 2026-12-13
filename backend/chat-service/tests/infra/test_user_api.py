import httpx
import pytest
import respx

from app.core.models import AdminRoleUnavailable
from app.infra.user_api import AdminRoleClient

BASE = "http://user-service:8080"
URL = f"{BASE}/api/internal/users/admin-role"


class Clock:
    def __init__(self):
        self.now = 1000.0

    def __call__(self):
        return self.now


@pytest.fixture
async def http():
    async with httpx.AsyncClient(base_url=BASE, timeout=5.0) as client:
        yield client


@respx.mock
async def test_admin_field_is_the_answer(http):
    route = respx.get(URL).mock(side_effect=lambda req: httpx.Response(
        200, json={"admin": req.url.params["keycloakId"] == "kc-admin"}))
    roles = AdminRoleClient(http)

    assert await roles.is_active_admin("kc-admin") is True
    assert await roles.is_active_admin("kc-user") is False
    assert route.call_count == 2


@respx.mock
async def test_answer_is_kept_for_30_seconds(http):
    route = respx.get(URL).mock(return_value=httpx.Response(200, json={"admin": True}))
    clock = Clock()
    roles = AdminRoleClient(http, clock=clock)

    await roles.is_active_admin("kc-1")
    clock.now += 29
    await roles.is_active_admin("kc-1")
    assert route.call_count == 1
    clock.now += 2
    await roles.is_active_admin("kc-1")
    assert route.call_count == 2


@respx.mock
@pytest.mark.parametrize("response", [httpx.Response(503), httpx.Response(200, text="not json"),
                                      httpx.Response(200, json={"other": 1})])
async def test_failed_or_broken_answer_is_unavailable(http, response):
    respx.get(URL).mock(return_value=response)
    with pytest.raises(AdminRoleUnavailable):
        await AdminRoleClient(http).is_active_admin("kc-1")


@respx.mock
async def test_five_failures_in_a_row_fail_fast_for_30_seconds(http):
    route = respx.get(URL).mock(side_effect=httpx.ConnectError("down"))
    clock = Clock()
    roles = AdminRoleClient(http, clock=clock)

    for _ in range(5):
        with pytest.raises(AdminRoleUnavailable):
            await roles.is_active_admin("kc-1")
    with pytest.raises(AdminRoleUnavailable):
        await roles.is_active_admin("kc-1")
    assert route.call_count == 5

    clock.now += 31
    route.mock(return_value=httpx.Response(200, json={"admin": True}))
    assert await roles.is_active_admin("kc-1") is True
