"""Authorization 헤더 → 사용자 ID · 관리자 확인"""
from __future__ import annotations

from collections.abc import Callable

from fastapi import Header, Request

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


def current_admin(request: Request, authorization: str | None = Header(default=None)) -> str:
    """Keycloak realm 역할 admin 이 든 토큰의 sub(없으면 Forbidden)"""
    claims = _claims(authorization, request.app.state.verify_token)
    access = claims.get("realm_access")
    roles = access.get("roles") if isinstance(access, dict) else None
    if not isinstance(roles, list) or "admin" not in roles:
        raise Forbidden("admin 역할 없음")
    return str(claims.get("sub") or "")
