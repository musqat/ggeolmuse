"""로그 한 줄 JSON(자바 서비스와 같은 칸, 지금 스팬의 trace_id · span_id 로 Grafana 가 트레이스를 엶)"""
from __future__ import annotations

import json
import logging
from datetime import UTC, datetime

from opentelemetry import trace


class JsonFormatter(logging.Formatter):
    def __init__(self, service: str):
        super().__init__()
        self._service = service

    def format(self, record: logging.LogRecord) -> str:
        line: dict = {
            "@timestamp": datetime.fromtimestamp(record.created, UTC).isoformat(timespec="milliseconds"),
            "log": {"level": record.levelname, "logger": record.name},
            "service": {"name": self._service},
            "message": record.getMessage(),
        }
        context = trace.get_current_span().get_span_context()
        if context.is_valid:
            line["trace_id"] = format(context.trace_id, "032x")
            line["span_id"] = format(context.span_id, "016x")
        if record.exc_info:
            line["error"] = {"type": record.exc_info[0].__name__ if record.exc_info[0] else "",
                             "message": str(record.exc_info[1]),
                             "stack_trace": self.formatException(record.exc_info)}
        return json.dumps(line, ensure_ascii=False)


def configure(service: str, level: int = logging.INFO) -> None:
    """루트 로거와 실행기(uvicorn) 로거가 표준 출력에 JSON 한 줄씩"""
    handler = logging.StreamHandler()
    handler.setFormatter(JsonFormatter(service))
    logging.basicConfig(level=level, handlers=[handler], force=True)
    for name in ("uvicorn", "uvicorn.error", "uvicorn.access"):
        logger = logging.getLogger(name)
        logger.handlers.clear()
        logger.propagate = True
