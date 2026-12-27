import logging

import pytest
import redis
from fastapi.testclient import TestClient

from app.api.auth import current_user_id
from app.api.chat import fingerprint
from app.api.deps import get_chat_service, get_recommend_service, get_stat_store
from app.core.answerer import Answerer
from app.core.chat_service import ChatService
from app.core.messages import DISCLAIMER, ERRORS
from app.core.models import AdminRoleUnavailable, AiUnavailable, MarketUnavailable, StoreUnavailable
from app.core.recommend import ASK_START, ASK_SYMBOL, REJECTED, Recommender, RecommendService
from app.core.router import Router
from app.core.tools.market import MarketTools
from app.main import app
from tests.core.fakes import (
    TODAY,
    FakeMarket,
    FakeModel,
    MemoryDialogs,
    MemoryQuota,
    MemoryStats,
    MemoryStore,
    StubSkill,
)


class FakeAdminRoles:
    """user-service 가 답하는 DB 활성 관리자 여부"""

    def __init__(self):
        self.admins = {"admin-1"}
        self.down = False

    async def is_active_admin(self, keycloak_id):
        if self.down:
            raise AdminRoleUnavailable("user-service 503")
        return keycloak_id in self.admins


class Env:
    def __init__(self):
        self.market = FakeMarket()
        self.model = FakeModel()
        self.quota = MemoryQuota()
        self.skill = StubSkill("indicators")
        self.stats = MemoryStats()
        self.service = ChatService(
            tools=MarketTools(self.market, today=lambda: TODAY),
            store=MemoryStore(),
            quota=self.quota,
            router=Router(self.model, [self.skill]),
            answerer=Answerer(self.model, history_turns=3),
            stats=self.stats,
        )
        self.recommend = RecommendService(Recommender(self.model, today=lambda: TODAY), self.quota, self.stats,
                                          MemoryDialogs(), MarketTools(self.market, today=lambda: TODAY))
        self.admin_roles = FakeAdminRoles()
        self.client = TestClient(app)

    def start(self, symbol="AAPL"):
        return self.client.post("/api/chat/conversations", json={"symbol": symbol})

    def ask(self, conversation_id, message="RSI 어때?"):
        return self.client.post("/api/chat", json={"conversation_id": conversation_id, "message": message})


@pytest.fixture
def env():
    env = Env()
    app.dependency_overrides[current_user_id] = lambda: "user-1"
    app.dependency_overrides[get_chat_service] = lambda: env.service
    app.dependency_overrides[get_recommend_service] = lambda: env.recommend
    app.dependency_overrides[get_stat_store] = lambda: env.stats
    app.state.admin_lookup = env.admin_roles
    yield env
    app.dependency_overrides.clear()
    del app.state.admin_lookup


def test_start_returns_conversation(env):
    res = env.start("aapl")
    assert res.status_code == 201
    body = res.json()
    assert (body["symbol"], body["name"], body["remaining"]) == ("AAPL", "Apple Inc.", 5)
    assert body["conversation_id"]
    assert set(body["card"]) == {"price", "change_1y", "low_52w", "high_52w", "dividend_yield"}
    assert body["card"]["price"] == 109.43


def test_start_unknown_symbol_is_404_problem(env):
    res = env.start("ZZZZ")
    assert res.status_code == 404
    assert res.headers["content-type"] == "application/problem+json"
    body = res.json()
    assert body.pop("timestamp")
    assert body == {
        "type": "https://api.muscat.com/problems/symbol-not-found",
        "title": "Not Found",
        "status": 404,
        "detail": "종목을 찾을 수 없습니다. 종목 코드로 입력해 주세요. (예: AAPL)",
        "instance": "/api/chat/conversations",
        "errorCode": "SYMBOL_NOT_FOUND",
        "errorType": "NOT_FOUND",
    }


def test_unknown_symbol_log_keeps_code_without_error(env, caplog):
    with caplog.at_level(logging.INFO, logger="chat"):
        env.start("ZZZZ")
    assert "symbol=ZZZZ outcome=SYMBOL_NOT_FOUND ms=" in caplog.text


def test_ask_answers(env):
    conversation_id = env.start().json()["conversation_id"]
    res = env.ask(conversation_id)
    assert res.status_code == 200
    assert res.json() == {"answer": f"상승 경향으로 해석될 수 있습니다.\n\n{DISCLAIMER}", "remaining": 4,
                          "conversation_id": conversation_id, "symbol": "AAPL", "rejected": None}


def test_ask_rejection_keeps_quota(env):
    env.model.choose_text = '{"skill": null, "reason": "off_topic"}'
    conversation_id = env.start().json()["conversation_id"]
    body = env.ask(conversation_id, "날씨 어때?").json()
    assert (body["rejected"], body["remaining"]) == ("off_topic", 5)
    assert body["answer"] == "AAPL 이야기나 금리 · 환율 같은 시장 이야기를 물어봐 주세요."


def test_ask_unknown_conversation_is_404(env):
    res = env.ask("00000000-0000-0000-0000-000000000000")
    assert (res.status_code, res.json()["errorCode"], res.json()["instance"]) == (404, "CONVERSATION_NOT_FOUND", "/api/chat")


def test_quota_exceeded_is_429(env):
    conversation_id = env.start().json()["conversation_id"]
    env.quota.used["user-1"] = 5
    res = env.ask(conversation_id)
    assert (res.status_code, res.json()["errorCode"], res.json()["errorType"]) == (429, "QUOTA_EXCEEDED", "RATE_LIMIT")


def test_start_and_call_limits_have_their_own_message(env):
    conversation_id = env.start().json()["conversation_id"]
    env.quota.call_limit = 0
    asked = env.ask(conversation_id)
    env.quota.start_limit = 0
    started = env.start()

    assert (asked.status_code, asked.json()["errorCode"]) == (429, "CALL_LIMIT_EXCEEDED")
    assert (started.status_code, started.json()["errorCode"]) == (429, "START_LIMIT_EXCEEDED")
    assert len({asked.json()["detail"], started.json()["detail"], ERRORS["QUOTA_EXCEEDED"]}) == 3


def test_recommend_start_takes_sixteen_letter_symbol(env):
    assert env.client.post("/api/chat/recommend/start", json={"symbol": "A" * 16}).status_code == 201


def test_outages_are_503_with_source(env):
    conversation_id = env.start().json()["conversation_id"]
    env.model.answer_error = AiUnavailable("timeout")
    body = env.ask(conversation_id).json()
    assert (body["errorCode"], body["errorType"], body["title"]) == ("AI_UNAVAILABLE", "EXTERNAL_SERVICE", "Service Unavailable")

    env.model.answer_error = None
    env.market.error = MarketUnavailable("down")
    assert env.start().json()["errorCode"] == "MARKET_UNAVAILABLE"


def test_unexpected_error_is_500(env, caplog):
    conversation_id = env.start().json()["conversation_id"]
    env.model.answer_error = RuntimeError("bug")
    with caplog.at_level(logging.ERROR, logger="chat"):
        res = env.ask(conversation_id)
    assert (res.status_code, res.json()["errorCode"], res.json()["errorType"]) == (500, "INTERNAL_SERVER_ERROR", "SYSTEM")
    assert "Traceback" in caplog.text


def test_outage_log_keeps_cause(env, caplog):
    conversation_id = env.start().json()["conversation_id"]
    env.model.answer_error = AiUnavailable("APITimeoutError")
    with caplog.at_level(logging.WARNING, logger="chat"):
        env.ask(conversation_id)

    line = next(r.getMessage() for r in caplog.records if r.getMessage().startswith("ask "))
    assert "outcome=error:AI_UNAVAILABLE" in line
    assert "detail=APITimeoutError" in line


def test_client_values_stay_on_one_log_line(env, caplog):
    with caplog.at_level(logging.INFO, logger="chat"):
        env.start("A\nB")
        env.ask("c\nask user=forged outcome=answered")

    lines = [r.getMessage() for r in caplog.records if r.name == "chat"]
    assert len(lines) == 2
    assert all("\n" not in line for line in lines)


def test_quota_returns_remaining_without_using_it(env):
    env.quota.used["user-1"] = 2
    responses = [env.client.get("/api/chat/quota") for _ in range(2)]
    assert [(r.status_code, r.json()) for r in responses] == [(200, {"remaining": 3})] * 2


def test_quota_log_line(env, caplog):
    with caplog.at_level(logging.INFO, logger="chat"):
        env.client.get("/api/chat/quota")
    assert f"quota user={fingerprint('user-1')} remaining=5 ms=" in caplog.text


def test_quota_error_is_500_with_code(env, monkeypatch, caplog):
    async def down(user_id):
        raise RuntimeError("redis down")

    monkeypatch.setattr(env.quota, "remaining", down)
    with caplog.at_level(logging.ERROR, logger="chat"):
        res = env.client.get("/api/chat/quota")
    assert (res.status_code, res.json()["errorCode"], res.json()["instance"]) == (500, "INTERNAL_SERVER_ERROR", "/api/chat/quota")
    assert "quota user=" in caplog.text and "outcome=error:INTERNAL_SERVER_ERROR" in caplog.text


@pytest.mark.parametrize("failure", [
    redis.exceptions.ConnectionError("Error 111 connecting to redis:6379"),
    redis.exceptions.TimeoutError("Timeout reading from redis:6379"),
])
def test_store_outage_is_503(env, monkeypatch, caplog, failure):
    async def down(*args, **kwargs):
        raise failure

    monkeypatch.setattr(env.quota, "remaining", down)
    with caplog.at_level(logging.WARNING, logger="chat"):
        res = env.client.get("/api/chat/quota")
    assert (res.status_code, res.json()["errorCode"], res.json()["errorType"]) == (503, "STORE_UNAVAILABLE", "EXTERNAL_SERVICE")
    assert "outcome=error:STORE_UNAVAILABLE" in caplog.text and "Traceback" not in caplog.text

    monkeypatch.undo()
    conversation_id = env.start().json()["conversation_id"]
    monkeypatch.setattr(env.quota, "try_acquire", down)
    assert env.ask(conversation_id).json()["errorCode"] == "STORE_UNAVAILABLE"


def test_invalid_body_is_400_validation_problem(env):
    res = env.ask("c", "")
    assert (res.status_code, res.headers["content-type"]) == (400, "application/problem+json")
    body = res.json()
    assert (body["errorCode"], body["errorType"], body["title"]) == ("VALIDATION_ERROR", "VALIDATION", "Validation Error")
    assert (body["detail"], body["instance"]) == ("입력값 검증에 실패했습니다.", "/api/chat")
    assert list(body["validationErrors"]) == ["message"]


def test_request_log_line(env, caplog):
    conversation_id = env.start().json()["conversation_id"]
    with caplog.at_level(logging.INFO, logger="chat"):
        env.ask(conversation_id)

    line = next(r.getMessage() for r in caplog.records if r.getMessage().startswith("ask "))
    assert f"user={fingerprint('user-1')}" in line
    assert "user-1" not in line
    assert "symbol=AAPL skill=indicators outcome=answered" in line
    assert "llm_calls=2 tokens=110" in line


def _reply(env, dialog_id, text):
    env.model.extract_text = text
    return env.client.post("/api/chat/recommend", json={"dialog_id": dialog_id, "message": "말"})


def test_recommend_start_then_reply_completes_with_settings(env):
    start = env.client.post("/api/chat/recommend/start", json={})
    assert start.status_code == 201
    body = start.json()
    assert (body["ask"], body["remaining"]) == (ASK_START, 5)

    res = _reply(env, body["dialog_id"], '{"mode": "DCA", "symbols": ["AAPL"], "start_date": "2021-10-16", '
                                         '"end_date": null, "amount": 1000000, "note": null}')

    assert res.status_code == 200
    assert res.json() == {"dialog_id": body["dialog_id"], "ask": None, "mode": "DCA", "symbols": ["AAPL"],
                          "start_date": "2021-10-16", "end_date": None, "amount": 1000000.0, "note": None, "options": {},
                          "dropped": {}, "direction": None, "rejected": None, "remaining": 4}


def test_recommend_returns_options_the_mode_lacks_as_dropped(env):
    dialog_id = env.client.post("/api/chat/recommend/start", json={}).json()["dialog_id"]

    body = _reply(env, dialog_id, '{"mode": "SIMPLE", "symbols": ["AAPL"], "options": {"stopLossRate": 0.1}}').json()

    assert (body["options"], body["dropped"]) == ({}, {"stopLossRate": 0.1})


def test_recommend_returns_condition_direction(env):
    dialog_id = env.client.post("/api/chat/recommend/start", json={}).json()["dialog_id"]

    body = _reply(env, dialog_id, '{"mode": "CONDITIONAL_PURCHASE", "symbols": ["AAPL"], "direction": "RISE", '
                                  '"options": {"dropPercentage": 0.05}}').json()

    assert (body["direction"], body["options"]) == ("RISE", {"dropPercentage": 0.05})


def test_recommend_asks_missing_symbol_without_quota(env, caplog):
    dialog_id = env.client.post("/api/chat/recommend/start", json={"symbol": None}).json()["dialog_id"]
    with caplog.at_level(logging.INFO, logger="chat"):
        body = _reply(env, dialog_id, '{"mode": "DCA"}').json()

    assert (body["ask"], body["mode"], body["remaining"]) == (ASK_SYMBOL, None, 5)
    assert "outcome=asked" in caplog.text


def test_recommend_unrelated_until_cap_is_rejected(env, caplog):
    dialog_id = env.client.post("/api/chat/recommend/start", json={}).json()["dialog_id"]
    for _ in range(3):
        _reply(env, dialog_id, '{"mode": null}')
    with caplog.at_level(logging.INFO, logger="chat"):
        body = _reply(env, dialog_id, '{"mode": null}').json()

    assert (body["rejected"], body["remaining"]) == (REJECTED, 5)
    assert "recommend user=" in caplog.text and "outcome=rejected" in caplog.text


def test_recommend_unknown_dialog_is_404(env):
    res = _reply(env, "00000000-0000-4000-8000-000000000000", '{"mode": "DCA"}')

    assert res.status_code == 404 and res.json()["errorCode"] == "DIALOG_NOT_FOUND"


@pytest.mark.parametrize("message", ["", "가" * 501])
def test_recommend_message_length_is_checked(env, message):
    dialog_id = env.client.post("/api/chat/recommend/start", json={}).json()["dialog_id"]
    assert env.client.post("/api/chat/recommend", json={"dialog_id": dialog_id, "message": message}).status_code == 400


ADMIN = {"sub": "admin-1", "realm_access": {"roles": ["user", "admin"]}}


def _as(claims):
    app.state.verify_token = lambda token: claims
    return {"Authorization": "Bearer t"}


def test_admin_sees_totals_and_rankings_with_labels(env):
    env.stats.counts = {("symbol", "AAPL"): 3, ("symbol", "NVDA"): 5, ("mode", "DCA"): 2,
                        ("mode", "CONDITIONAL_PURCHASE"): 1, ("beyond", "INDICATOR"): 1}
    try:
        res = env.client.get("/api/admin/chat/stats?days=30", headers=_as(ADMIN))
    finally:
        del app.state.verify_token

    assert res.status_code == 200
    assert res.json() == {
        "days": 30, "conversations": 8, "recommendations": 3, "beyond_requests": 1,
        "symbols": [{"key": "NVDA", "label": "NVDA", "count": 5}, {"key": "AAPL", "label": "AAPL", "count": 3}],
        "modes": [{"key": "DCA", "label": "정해진 주기로 나눠 사기(적립식)", "count": 2},
                  {"key": "CONDITIONAL_PURCHASE", "label": "정한 만큼 떨어지거나 오를 때마다 사기", "count": 1}],
        "beyond": [{"key": "INDICATOR", "label": "보조지표 조건(RSI 등)", "count": 1}],
    }


def test_empty_stats_are_zero(env):
    try:
        res = env.client.get("/api/admin/chat/stats", headers=_as(ADMIN))
    finally:
        del app.state.verify_token

    assert res.json() == {"days": 90, "conversations": 0, "recommendations": 0, "beyond_requests": 0,
                          "symbols": [], "modes": [], "beyond": []}


def test_stats_store_down_is_503(env):
    async def down(days):
        raise StoreUnavailable("ConnectionRefusedError")

    env.stats.totals = down
    try:
        res = env.client.get("/api/admin/chat/stats", headers=_as(ADMIN))
    finally:
        del app.state.verify_token

    assert (res.status_code, res.json()["errorCode"]) == (503, "STORE_UNAVAILABLE")


@pytest.mark.parametrize("claims, status", [({"sub": "u1", "realm_access": {"roles": ["user"]}}, 403),
                                            ({"sub": "u1"}, 403)])
def test_stats_are_admin_only(env, claims, status):
    try:
        res = env.client.get("/api/admin/chat/stats", headers=_as(claims))
        no_token = env.client.get("/api/admin/chat/stats")
    finally:
        del app.state.verify_token

    assert res.status_code == status and res.json()["errorCode"] == "ADMIN_ROLE_REQUIRED"
    assert no_token.status_code == 401


@pytest.mark.parametrize("query", ["days=0", "days=91"])
def test_stats_days_are_bounded(env, query):
    try:
        res = env.client.get(f"/api/admin/chat/stats?{query}", headers=_as(ADMIN))
    finally:
        del app.state.verify_token
    assert res.status_code == 400


def test_stats_need_active_admin_in_db(env):
    env.admin_roles.admins = set()
    try:
        res = env.client.get("/api/admin/chat/stats", headers=_as(ADMIN))
    finally:
        del app.state.verify_token

    assert (res.status_code, res.json()["errorCode"]) == (403, "ADMIN_ROLE_REQUIRED")


def test_stats_are_503_when_admin_role_cannot_be_checked(env):
    env.admin_roles.down = True
    try:
        res = env.client.get("/api/admin/chat/stats", headers=_as(ADMIN))
    finally:
        del app.state.verify_token

    assert (res.status_code, res.json()["errorCode"]) == (503, "ADMIN_ROLE_UNAVAILABLE")
