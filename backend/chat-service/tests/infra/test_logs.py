import json
import logging
import logging.config

import pytest
from opentelemetry.sdk.trace import TracerProvider
from uvicorn.config import LOGGING_CONFIG

from app.infra.logs import JsonFormatter, configure

UVICORN_LOGGERS = ("uvicorn", "uvicorn.error", "uvicorn.access")


def _record(msg="질문 처리", exc_info=None):
    return logging.LogRecord("chat", logging.WARNING, __file__, 1, msg, None, exc_info)


def test_line_is_json_with_level_logger_and_service():
    line = json.loads(JsonFormatter("chat-service").format(_record()))

    assert line["message"] == "질문 처리"
    assert line["log"] == {"level": "WARNING", "logger": "chat"}
    assert line["service"] == {"name": "chat-service"}
    assert "@timestamp" in line
    assert "trace_id" not in line


def test_line_inside_span_carries_trace_and_span_id():
    tracer = TracerProvider().get_tracer("test")
    with tracer.start_as_current_span("ask") as span:
        line = json.loads(JsonFormatter("chat-service").format(_record()))
        context = span.get_span_context()

    assert line["trace_id"] == format(context.trace_id, "032x")
    assert line["span_id"] == format(context.span_id, "016x")


def test_exception_goes_to_error_fields():
    try:
        raise ValueError("깨짐")
    except ValueError:
        import sys
        line = json.loads(JsonFormatter("chat-service").format(_record(exc_info=sys.exc_info())))

    assert line["error"]["type"] == "ValueError"
    assert "깨짐" in line["error"]["stack_trace"]


@pytest.fixture
def restore_logging():
    root = logging.getLogger()
    handlers, level = root.handlers[:], root.level
    uvicorn = {name: (logging.getLogger(name).handlers[:], logging.getLogger(name).propagate) for name in UVICORN_LOGGERS}
    yield
    root.handlers[:], root.level = handlers, level
    for name, (saved, propagate) in uvicorn.items():
        logging.getLogger(name).handlers[:] = saved
        logging.getLogger(name).propagate = propagate


def test_uvicorn_logs_are_json_after_uvicorn_config(capsys, restore_logging):
    logging.config.dictConfig(LOGGING_CONFIG)
    configure("chat-service")

    logging.getLogger("uvicorn.access").info('%s - "%s %s HTTP/%s" %d', "10.0.0.1:5000", "GET", "/health", "1.1", 200)
    logging.getLogger("uvicorn.error").info("Started server process")
    out = capsys.readouterr()

    lines = [json.loads(line) for line in (out.out + out.err).splitlines()]
    assert [line["log"]["logger"] for line in lines] == ["uvicorn.access", "uvicorn.error"]
    assert lines[0]["message"] == '10.0.0.1:5000 - "GET /health HTTP/1.1" 200'
