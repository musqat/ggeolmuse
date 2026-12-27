"""Authorization 헤더 → 사용자 ID · 관리자 확인"""
from __future__ import annotations

from collections.abc import Callable

from fastapi import Header, Request
from fastapi.concurrency import run_in_threadpool

from app.api.errors import Forbidden, Unauthorized
from app.core.models import AuthUnavailable

VerifyFn = Callable[[str], dict]


def extract_user_id(authorization: str | None, verify: VerifyFn) -> str:
    """토큰의 sub(공개키를 못 받으면 AuthUnavailable, 나머지 실패는 Unauthorized)"""
    sub = _claims(authorization, verify).get("sub")
    if not sub:
        raise Unauthorized("sub 클레임 없음")
    return sub


def _claims(authorization: str | None, verify: VerifyFn) -> dict:
    """검증한 토큰 클레임"""
    if not authorization or not authorization.startswith("Bearer "):
        raise Unauthorized("Authorization 헤더 없음")
    token = authorization[len("Bearer "):]
    try:
        claims = verify(token)
    except AuthUnavailable:
        raise
    except Exception as e:
        raise Unauthorized(f"토큰 검증 실패: {e}") from e
    return claims


def current_user_id(request: Request, authorization: str | None = Header(default=None)) -> str:
    return extract_user_id(authorization, request.app.state.verify_token)


async def current_admin(request: Request, authorization: str | None = Header(default=None)) -> str:
    """realm 역할 admin 이 든 토큰이고 user-service DB 에서도 활성 관리자인 사용자의 sub(아니면 Forbidden)"""
    # 공개키를 다시 받는 동안 다른 요청이 멈추지 않게 스레드에서 검증
    claims = await run_in_threadpool(_claims, authorization, request.app.state.verify_token)
    access = claims.get("realm_access")
    roles = access.get("roles") if isinstance(access, dict) else None
    if not isinstance(roles, list) or "admin" not in roles:
        raise Forbidden("admin 역할 없음")
    sub = str(claims.get("sub") or "")
    if not sub or not await request.app.state.admin_lookup.is_active_admin(sub):
        raise Forbidden("DB 활성 관리자 아님")
    return sub
