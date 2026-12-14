"""user 내부 API 고정 파일(backend/contracts/user-internal)을 AdminRoleClient 로 읽음"""
import json
from pathlib import Path

import httpx
import respx

from app.infra.user_api import AdminRoleClient

BASE = "http://user-service:8080"
CONTRACTS = Path(__file__).resolve().parents[3] / "contracts" / "user-internal"


@respx.mock
async def test_admin_role_contract():
    body = json.loads((CONTRACTS / "admin-role.json").read_text(encoding="utf-8"))
    respx.get(f"{BASE}/api/internal/users/admin-role").mock(return_value=httpx.Response(200, json=body))
    async with httpx.AsyncClient(base_url=BASE, timeout=5.0) as http:
        assert await AdminRoleClient(http).is_active_admin("kc-1") is True
