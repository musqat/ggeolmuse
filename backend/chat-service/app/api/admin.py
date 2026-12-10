"""관리자 API(AI 대화 통계)"""
from __future__ import annotations

import logging

from fastapi import APIRouter, Depends, Query, Request

from app.api.auth import current_admin
from app.api.deps import get_stat_store
from app.api.errors import error_response
from app.api.schemas import ChatStatsResponse, Ranked
from app.core.ports import StatStore
from app.core.recommend import BEYOND, MODES
from app.infra.stats import KEEP_DAYS

log = logging.getLogger("chat")
router = APIRouter()

# 순위마다 보이는 개수
TOP = 10


async def _ranked(store: StatStore, kind: str, days: int, labels: dict[str, str]) -> list[Ranked]:
    return [Ranked(key=key, label=labels.get(key, key), count=count)
            for key, count in await store.top(kind, days, TOP)]


@router.get("/api/admin/chat/stats", response_model=ChatStatsResponse)
async def stats(
    request: Request,
    days: int = Query(default=KEEP_DAYS, ge=1, le=KEEP_DAYS),
    _: str = Depends(current_admin),
    store: StatStore = Depends(get_stat_store),
):
    try:
        totals = await store.totals(days)
        symbols = await _ranked(store, "symbol", days, {})
        modes = await _ranked(store, "mode", days, MODES)
        beyond = await _ranked(store, "beyond", days, BEYOND)
    except Exception as exc:
        log.warning("stats outcome=error:%s", type(exc).__name__, exc_info=True)
        return error_response(exc, request.url.path)
    return ChatStatsResponse(
        days=days,
        conversations=totals.get("symbol", 0),
        recommendations=totals.get("mode", 0),
        beyond_requests=totals.get("beyond", 0),
        symbols=symbols,
        modes=modes,
        beyond=beyond,
    )
