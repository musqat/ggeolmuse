"""Keycloak 공개키(JWKS) 조회 · 캐시와 토큰 검증"""
from __future__ import annotations

import logging
import time
from collections.abc import Callable, Iterable

import httpx
import jwt

from app.core.models import AuthUnavailable

log = logging.getLogger(__name__)


class JwksVerifier:
    def __init__(self, jwks_url: str, *, issuers: Iterable[str], client_ids: Iterable[str],
                 refresh_seconds: float = 60.0, max_age_seconds: float = 300.0,
                 clock: Callable[[], float] = time.monotonic):
        self._url = jwks_url
        self._issuers = tuple(issuers)
        self._client_ids = tuple(client_ids)
        self._refresh_seconds = refresh_seconds
        self._max_age_seconds = max_age_seconds
        self._clock = clock
        self._keys: dict | None = None
        self._tried_at: float | None = None  # 마지막으로 받으려 한 시각(실패 포함)

    def __call__(self, token: str) -> dict:
        """서명 · 만료 · 발급자(iss) · 받은 클라이언트(azp) · 이메일 인증을 확인한 클레임(틀린 토큰은 ValueError)"""
        try:
            kid = jwt.get_unverified_header(token).get("kid")
            claims = jwt.decode(token, self._signing_key(kid), algorithms=["RS256"], issuer=self._issuers,
                                options={"verify_aud": False, "require": ["exp", "iss", "sub"]})
        except jwt.PyJWTError as e:
            raise ValueError(str(e)) from e
        # aud 에는 Keycloak 기본값(account)만 실려 받은 클라이언트는 azp 로 봄
        if claims.get("azp") not in self._client_ids:
            raise ValueError(f"받지 않는 클라이언트의 토큰: {claims.get('azp')}")
        if claims.get("email_verified") is not True:
            raise ValueError("이메일 인증 전 사용자의 토큰")
        return claims

    # JWKS 에서 키 ID 가 같은 RS256 공개키
    def _signing_key(self, kid: str | None) -> jwt.PyJWK:
        for key in self._keys_for(kid).get("keys", []):
            if key.get("kid") == kid:
                return jwt.PyJWK(key, algorithm="RS256")
        raise ValueError(f"JWKS 에 없는 키 ID: {kid}")

    # 처음 · max_age_seconds 마다(폐기한 키 빼기) · 모르는 키 ID 인데 refresh_seconds 가 지났을 때(키 교체) 다시 받음
    def _keys_for(self, kid: str | None) -> dict:
        now = self._clock()
        age = None if self._tried_at is None else now - self._tried_at
        known = self._keys is not None and any(k.get("kid") == kid for k in self._keys.get("keys", []))
        if age is None or age >= self._max_age_seconds or (not known and age >= self._refresh_seconds):
            self._tried_at = now
            try:
                self._keys = self._fetch()
            except AuthUnavailable:
                if self._keys is None:
                    raise
                log.warning("JWKS 다시 받기 실패, 받아 둔 키로 검증")
        if self._keys is None:
            raise AuthUnavailable("JWKS 를 받지 못함")
        return self._keys

    def _fetch(self) -> dict:
        try:
            resp = httpx.get(self._url, timeout=10.0)
            resp.raise_for_status()
            return resp.json()
        except Exception as e:
            raise AuthUnavailable(str(e)) from e
