package com.muscat.commonlib.exception;

import org.springframework.web.bind.annotation.RestControllerAdvice;

// 컨트롤러가 정해지지 않은 요청(없는 주소 · 틀린 메서드)의 오류 응답
@RestControllerAdvice
public class UnmappedRequestHandler extends BaseExceptionHandler {
}
