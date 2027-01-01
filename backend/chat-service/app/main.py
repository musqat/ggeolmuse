"""앱 조립(시작할 때 클라이언트를 만들어 흐름에 넣고 끝날 때 닫음)"""
from __future__ import annotations

import logging
import os
from contextlib import asynccontextmanager

import asyncpg
import httpx
import redis.asyncio as aioredis
from fastapi import FastAPI
from openai import AsyncOpenAI
from prometheus_client import REGISTRY

from app.api.admin import router as admin_router
from app.api.chat import router as chat_router
from app.api.errors import register_error_handlers
from app.config import Settings, settings
from app.core.answerer import Answerer
from app.core.chat_service import ChatService
from app.core.ports import StatRecorder
from app.core.recommend import Recommender, RecommendService
from app.core.router import Router
from app.core.skills import build_skills
from app.core.tools.market import MarketTools
from app.infra.background_stats import BackgroundStats
from app.infra.conversations import RedisConversationStore
from app.infra.dialogs import RedisDialogStore
from app.infra.jwks import JwksVerifier
from app.infra.llm import ChatModel, LlmMetrics
from app.infra.logs import configure as configure_logs
from app.infra.market_api import MarketClient
from app.infra.metrics import MetricsMiddleware, RequestMetrics
from app.infra.quota import RateLimiter
from app.infra.service_token import ServiceTokenAuth
from app.infra.stats import PostgresStatStore, pg_dsn
from app.infra.tracing import instrument_app, instrument_client, provider_from_env
from app.infra.user_api import AdminRoleClient

configure_logs(os.getenv("OTEL_SERVICE_NAME", "chat-service"), logging.INFO)


def build_openai(config: Settings) -> AsyncOpenAI:
    """OpenAI 비동기 클라이언트(재시도 없이 호출마다 시간 제한만)"""
    return AsyncOpenAI(api_key=config.openai_api_key, max_retries=0)


async def build_db_pool(config: Settings) -> asyncpg.Pool | None:
    """chat DB 풀(연결은 처음 쓸 때 맺음, 연결 정보가 없으면 None)"""
    if not config.db_url_chat:
        return None
    return await asyncpg.create_pool(pg_dsn(config.db_url_chat), user=config.db_username_chat or None,
                                     password=config.db_password_chat or None, min_size=0, max_size=2,
                                     timeout=config.db_timeout_seconds, command_timeout=config.db_timeout_seconds)


def build_redis(config: Settings) -> aioredis.Redis:
    """Redis 클라이언트(운영 · 로컬 Redis 는 requirepass 로 비밀번호 요구, 연결 · 응답 시간 제한)"""
    return aioredis.Redis(host=config.redis_host, port=config.redis_port,
                          password=config.redis_password or None, decode_responses=True,
                          socket_connect_timeout=config.redis_timeout_seconds,
                          socket_timeout=config.redis_timeout_seconds)


def build_verifier(config: Settings) -> JwksVerifier:
    """토큰 검증(받는 iss · azp 는 설정에서 쉼표로 나눈 값)"""
    return JwksVerifier(config.keycloak_jwks_url, issuers=_csv(config.keycloak_issuers),
                        client_ids=_csv(config.keycloak_client_ids))


def build_service_http(config: Settings) -> tuple[httpx.AsyncClient, httpx.AsyncClient, httpx.AsyncClient]:
    """market-data · user-service 클라이언트(요청마다 서비스 토큰)와 서비스 토큰을 받는 Keycloak 클라이언트"""
    token_http = httpx.AsyncClient(timeout=config.market_timeout_seconds)
    auth = ServiceTokenAuth(config.keycloak_token_url, config.keycloak_service_client_id,
                            config.keycloak_service_client_secret, token_http)
    market = httpx.AsyncClient(base_url=config.market_data_base_url, timeout=config.market_timeout_seconds, auth=auth)
    user = httpx.AsyncClient(base_url=config.user_service_base_url, timeout=config.market_timeout_seconds, auth=auth)
    return market, user, token_http


def _csv(value: str) -> tuple[str, ...]:
    return tuple(part.strip() for part in value.split(",") if part.strip())


def build_model(config: Settings, openai: AsyncOpenAI, metrics: LlmMetrics | None = None) -> ChatModel:
    return ChatModel(
        openai,
        router_model=config.openai_model_router,
        main_model=config.openai_model_main,
        router_timeout=config.router_timeout_seconds,
        answer_timeout=config.answer_timeout_seconds,
        max_answer_tokens=config.max_answer_tokens,
        metrics=metrics,
    )


def build_quota(config: Settings, redis) -> RateLimiter:
    """질문 · 추천 대화가 같이 쓰는 하루 한도"""
    return RateLimiter(redis, limit=config.daily_limit, reject_limit=config.daily_reject_limit,
                       start_limit=config.daily_start_limit, call_limit=config.daily_call_limit)


def build_chat_service(config: Settings, redis, http: httpx.AsyncClient, model: ChatModel, quota: RateLimiter,
                       stats: StatRecorder) -> ChatService:
    return ChatService(
        tools=MarketTools(MarketClient(http)),
        store=RedisConversationStore(
            redis,
            ttl_seconds=config.conversation_ttl_hours * 3600,
            max_turns=config.history_turns,
            answer_chars=config.history_answer_chars,
        ),
        quota=quota,
        router=Router(model, build_skills(config.ohlc_lookback_days, config.dividend_lookback_years)),
        answerer=Answerer(model, history_turns=config.history_turns),
        stats=stats,
        dividend_years=config.dividend_lookback_years,
        lookback_days=config.ohlc_lookback_days,
        total_seconds=config.question_timeout_seconds,
    )


def build_recommend_service(config: Settings, redis, http: httpx.AsyncClient, model: ChatModel, quota: RateLimiter,
                            stats: StatRecorder) -> RecommendService:
    """백테스트 추천 대화(작은 모델 하나, 질문과 같은 하루 한도 · 대화 시작 한도, 대화는 질문 대화와 같은 수명)"""
    dialogs = RedisDialogStore(redis, ttl_seconds=config.conversation_ttl_hours * 3600)
    return RecommendService(Recommender(model), quota, stats, dialogs, MarketTools(MarketClient(http)))


tracer_provider = provider_from_env()
request_metrics = RequestMetrics(REGISTRY)
llm_metrics = LlmMetrics(REGISTRY)


@asynccontextmanager
async def lifespan(app: FastAPI):
    redis = build_redis(settings)
    http, user_http, token_http = build_service_http(settings)
    if tracer_provider:
        instrument_client(http, tracer_provider)
        instrument_client(user_http, tracer_provider)
    openai = build_openai(settings)
    app.state.verify_token = build_verifier(settings)
    app.state.admin_lookup = AdminRoleClient(user_http)
    db = await build_db_pool(settings)
    app.state.stat_store = PostgresStatStore(db)
    stats = BackgroundStats(app.state.stat_store)
    model = build_model(settings, openai, llm_metrics)
    quota = build_quota(settings, redis)
    app.state.chat_service = build_chat_service(settings, redis, http, model, quota, stats)
    app.state.recommend_service = build_recommend_service(settings, redis, http, model, quota, stats)
    yield
    await stats.drain()
    await http.aclose()
    await user_http.aclose()
    await token_http.aclose()
    await redis.aclose()
    if db is not None:
        await db.close()
    await openai.close()
    if tracer_provider:
        tracer_provider.shutdown()


app = FastAPI(title="ai-chat-service", lifespan=lifespan)
register_error_handlers(app)
app.include_router(chat_router)
app.include_router(admin_router)
app.add_middleware(MetricsMiddleware, metrics=request_metrics)
if tracer_provider:
    instrument_app(app, tracer_provider)


@app.get("/health")
def health():
    return {"status": "UP"}


@app.get("/metrics", include_in_schema=False)
def metrics():
    return request_metrics.response()
