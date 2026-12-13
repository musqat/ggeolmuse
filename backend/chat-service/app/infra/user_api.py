"""user-service 내부 API 에 묻는 DB 활성 관리자 여부(답은 30초 기억, 연달아 실패하면 잠시 바로 실패)"""
from __future__ import annotations

import time
from collections.abc import Callable

import httpx

from app.core.models import AdminRoleUnavailable

# 역할을 내린 뒤 남은 토큰이 통과할 수 있는 최대 시간
TTL_SECONDS = 30.0
FAILURE_THRESHOLD = 5
OPEN_SECONDS = 30.0
# 오래된 항목을 지우는 기억 개수 상한
MAX_ENTRIES = 1000


class AdminRoleClient:
    def __init__(self, http: httpx.AsyncClient, clock: Callable[[], float] = time.monotonic):
        self._http = http
        self._clock = clock
        self._cache: dict[str, tuple[bool, float]] = {}
        self._failures = 0
        self._open_until = float("-inf")

    async def is_active_admin(self, keycloak_id: str) -> bool:
        now = self._clock()
        cached = self._cache.get(keycloak_id)
        if cached and now < cached[1]:
            return cached[0]
        if now < self._open_until:
            raise AdminRoleUnavailable("관리자 역할 조회를 잠시 건너뜀")
        try:
            admin = await self._ask(keycloak_id)
        except AdminRoleUnavailable:
            self._failures += 1
            if self._failures >= FAILURE_THRESHOLD:
                self._open_until = now + OPEN_SECONDS
                self._failures = 0
            raise
        self._failures = 0
        if len(self._cache) >= MAX_ENTRIES:
            self._cache.clear()
        self._cache[keycloak_id] = (admin, now + TTL_SECONDS)
        return admin

    async def _ask(self, keycloak_id: str) -> bool:
        path = "/api/internal/users/admin-role"
        try:
            res = await self._http.get(path, params={"keycloakId": keycloak_id})
        except httpx.HTTPError as e:
            raise AdminRoleUnavailable(f"{path} {type(e).__name__}") from e
        if res.status_code >= 400:
            raise AdminRoleUnavailable(f"{path} {res.status_code}")
        try:
            admin = res.json()["admin"]
        except (ValueError, KeyError, TypeError) as e:
            raise AdminRoleUnavailable(f"{path} 응답 형식") from e
        if not isinstance(admin, bool):
            raise AdminRoleUnavailable(f"{path} 응답 형식")
        return admin
