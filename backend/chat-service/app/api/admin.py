"""관리자 API(원하는 전략 목록)"""
from __future__ import annotations

import logging

from fastapi import APIRouter, Depends, Query, Request

from app.api.auth import current_admin
from app.api.deps import get_wish_store
from app.api.errors import error_response
from app.api.schemas import Wish, WishesResponse
from app.core.ports import WishStore
from app.infra.wishes import KEEP_DAYS

log = logging.getLogger("chat")
router = APIRouter()


@router.get("/api/admin/chat/wishes", response_model=WishesResponse)
async def wishes(
    request: Request,
    days: int = Query(default=KEEP_DAYS, ge=1, le=KEEP_DAYS),
    limit: int = Query(default=50, ge=1, le=200),
    _: str = Depends(current_admin),
    store: WishStore = Depends(get_wish_store),
):
    try:
        top = await store.top(days, limit)
    except Exception as exc:
        log.warning("wishes outcome=error:%s", type(exc).__name__, exc_info=True)
        return error_response(exc, request.url.path)
    return WishesResponse(days=days, wishes=[Wish(summary=summary, count=count) for summary, count in top])
