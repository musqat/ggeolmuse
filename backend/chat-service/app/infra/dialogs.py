"""Redis 백테스트 추천 대화 저장(키에 사용자가 들어 있어 다른 사용자의 대화는 못 읽음)"""
from __future__ import annotations

import json
import uuid
from dataclasses import asdict
from datetime import date

from app.core.models import RecommendDialog
from app.infra.ids import is_uuid


def _key(user_id: str, dialog_id: str) -> str:
    return f"aichat:rec:{user_id}:{dialog_id}"


def _calls_key(dialog: RecommendDialog) -> str:
    return f"aichat:rec-calls:{dialog.user_id}:{dialog.id}"


def _day(value: str | None) -> date | None:
    return date.fromisoformat(value) if value else None


class RedisDialogStore:
    def __init__(self, redis, ttl_seconds: int):
        self._redis = redis
        self._ttl = ttl_seconds

    async def create(self, user_id: str, symbols: tuple[str, ...]) -> RecommendDialog:
        dialog = RecommendDialog(id=str(uuid.uuid4()), user_id=user_id, symbols=symbols)
        await self.save(dialog)
        return dialog

    async def load(self, user_id: str, dialog_id: str) -> RecommendDialog | None:
        if not is_uuid(dialog_id):
            return None
        raw = await self._redis.get(_key(user_id, dialog_id))
        if raw is None:
            return None
        data = json.loads(raw)
        return RecommendDialog(id=dialog_id, user_id=user_id, mode=data["mode"], symbols=tuple(data["symbols"]),
                               start=_day(data["start"]), end=_day(data["end"]), amount=data["amount"],
                               note=data["note"], beyond=data.get("beyond"),
                               options=tuple((key, number) for key, number in data.get("options", [])),
                               direction=data.get("direction"), calls=data["calls"],
                               last_ask=data["last_ask"])

    async def save(self, dialog: RecommendDialog) -> None:
        """칸 전체를 한 값으로 쓰고 수명 다시 설정"""
        data = asdict(dialog)
        del data["id"], data["user_id"]
        data["start"] = dialog.start.isoformat() if dialog.start else None
        data["end"] = dialog.end.isoformat() if dialog.end else None
        await self._redis.set(_key(dialog.user_id, dialog.id), json.dumps(data, ensure_ascii=False), ex=self._ttl)

    async def delete(self, dialog: RecommendDialog) -> None:
        await self._redis.delete(_key(dialog.user_id, dialog.id), _calls_key(dialog))

    async def count_call(self, dialog: RecommendDialog) -> int:
        """이 대화의 모델 호출 수를 먼저 올림(동시에 와도 상한을 함께 넘지 않음, 수명은 대화와 같음)"""
        async with self._redis.pipeline(transaction=True) as pipe:
            pipe.incr(_calls_key(dialog))
            pipe.expire(_calls_key(dialog), self._ttl)
            count, _ = await pipe.execute()
        return int(count)

    async def uncount_call(self, dialog: RecommendDialog) -> None:
        """올린 호출 수를 하나 되돌림"""
        async with self._redis.pipeline(transaction=True) as pipe:
            pipe.decr(_calls_key(dialog))
            pipe.expire(_calls_key(dialog), self._ttl)
            await pipe.execute()
