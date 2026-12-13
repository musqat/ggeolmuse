import json
import logging

from opentelemetry.sdk.trace import TracerProvider

from app.infra.logs import JsonFormatter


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
