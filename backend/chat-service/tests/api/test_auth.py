import logging
import threading
from types import SimpleNamespace

import pytest
from fastapi.testclient import TestClient

from app.api.auth import current_admin, extract_user_id
from app.api.errors import Unauthorized
from app.core.models import AuthUnavailable
from app.main import app


def test_extract_user_id_from_verified_claims():
    assert extract_user_id("Bearer t", verify=lambda token: {"sub": "user-123"}) == "user-123"


@pytest.mark.parametrize("header", [None, "Basic abc", "Bearer"])
def test_missing_bearer_is_unauthorized(header):
    with pytest.raises(Unauthorized):
        extract_user_id(header, verify=lambda token: {"sub": "x"})


def test_invalid_token_or_missing_sub_is_unauthorized():
    def invalid(token):
        raise ValueError("bad signature")

    with pytest.raises(Unauthorized):
        extract_user_id("Bearer t", verify=invalid)
    with pytest.raises(Unauthorized):
        extract_user_id("Bearer t", verify=lambda token: {"email": "x"})


def test_auth_server_down_passes_through():
    def down(token):
        raise AuthUnavailable("keycloak down")

    with pytest.raises(AuthUnavailable):
        extract_user_id("Bearer t", verify=down)


@pytest.fixture
def client():
    yield TestClient(app)
    del app.state.verify_token


@pytest.mark.parametrize("method, path, body", [
    ("POST", "/api/chat/conversations", {"symbol": "AAPL"}),
    ("POST", "/api/chat", {"conversation_id": "c", "message": "hi"}),
    ("GET", "/api/chat/quota", None),
])
def test_requests_without_token_get_401_problem(client, method, path, body):
    app.state.verify_token = lambda token: {"sub": "u1"}
    res = client.request(method, path, json=body)
    assert res.status_code == 401
    problem = res.json()
    assert problem.pop("timestamp")
    assert problem == {
        "type": "https://api.muscat.com/problems/unauthorized",
        "title": "Unauthorized",
        "status": 401,
        "detail": "로그인이 필요합니다.",
        "instance": path,
        "errorCode": "UNAUTHORIZED",
        "errorType": "UNAUTHORIZED",
    }


def test_auth_server_down_gets_503_problem(client, caplog):
    def down(token):
        raise AuthUnavailable("keycloak down")

    app.state.verify_token = down
    with caplog.at_level(logging.WARNING, logger="chat"):
        res = client.post("/api/chat", json={"conversation_id": "c", "message": "hi"},
                          headers={"Authorization": "Bearer t"})
    assert res.status_code == 503
    assert (res.json()["errorCode"], res.json()["errorType"]) == ("AUTH_UNAVAILABLE", "EXTERNAL_SERVICE")
    assert "outcome=error:AUTH_UNAVAILABLE detail='keycloak down'" in caplog.text


async def test_admin_token_check_runs_outside_event_loop():
    threads = []

    def verify(token):
        threads.append(threading.current_thread())
        return {"sub": "admin-1", "realm_access": {"roles": ["admin"]}}

    class Admins:
        async def is_active_admin(self, keycloak_id):
            return True

    state = SimpleNamespace(verify_token=verify, admin_lookup=Admins())
    request = SimpleNamespace(app=SimpleNamespace(state=state))

    assert await current_admin(request, "Bearer t") == "admin-1"
    assert threads != [threading.current_thread()]
