"""통계를 응답 뒤에서 기록(DB 가 느려도 대화 시작 · 추천이 기다리지 않음)"""
from __future__ import annotations

import asyncio
import logging
from collections.abc import Sequence

from app.core.ports import StatRecorder

log = logging.getLogger(__name__)


class BackgroundStats:
    def __init__(self, store: StatRecorder):
        self._store = store
        self._running: set[asyncio.Task[None]] = set()  # 끝나기 전에 수거되지 않게 잡아 둠

    async def record(self, items: Sequence[tuple[str, str]]) -> None:
        """기록을 맡기고 바로 돌아옴"""
        task = asyncio.create_task(self._write(items))
        self._running.add(task)
        task.add_done_callback(self._running.discard)

    async def drain(self) -> None:
        """맡긴 기록이 끝날 때까지 기다림(종료할 때)"""
        await asyncio.gather(*self._running)

    async def _write(self, items: Sequence[tuple[str, str]]) -> None:
        try:
            await self._store.record(items)
        except Exception:
            log.exception("통계 기록 실패")
