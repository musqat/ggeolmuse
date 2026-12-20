package com.muscat.marketdata.datasource.common;

// 환율 원천 조회 실패(서버 오류 · 오류 응답, 휴일 · 미게시와 가름)
public class FxSourceFailedException extends RuntimeException {

  public FxSourceFailedException(String message) {
    super(message);
  }

  public FxSourceFailedException(String message, Throwable cause) {
    super(message, cause);
  }
}
