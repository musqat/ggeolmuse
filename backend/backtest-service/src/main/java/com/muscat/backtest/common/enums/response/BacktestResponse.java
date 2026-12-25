package com.muscat.backtest.common.enums.response;

import com.muscat.commonlib.exception.ErrorCode;
import lombok.AllArgsConstructor;
import lombok.Getter;
import org.springframework.http.HttpStatus;

@Getter
@AllArgsConstructor
public enum BacktestResponse implements ErrorCode {

  // === 클라이언트 오류 (400) ===
  INSUFFICIENT_INVESTMENT("투자 금액이 부족합니다.", HttpStatus.BAD_REQUEST),

  // === 전략 관련 검증 오류 ===
  STRATEGY_REQUEST_NULL("전략 요청 정보는 필수입니다.", HttpStatus.BAD_REQUEST),
  STRATEGY_SYMBOL_REQUIRED("종목 코드는 필수입니다.", HttpStatus.BAD_REQUEST),
  INVALID_SYMBOL("종목 코드는 영문 · 숫자 · 마침표 · 하이픈 · ^ 로 16자까지 넣어 주세요.", HttpStatus.BAD_REQUEST),
  STRATEGY_START_DATE_REQUIRED("시작일은 필수입니다.", HttpStatus.BAD_REQUEST),
  STRATEGY_START_DATE_TOO_EARLY("시작일은 1900-01-01 이후여야 합니다.", HttpStatus.BAD_REQUEST),
  STRATEGY_END_DATE_REQUIRED("종료일은 필수입니다.", HttpStatus.BAD_REQUEST),
  STRATEGY_DATE_RANGE_INVALID("시작일은 종료일보다 이전이어야 합니다.", HttpStatus.BAD_REQUEST),
  PURCHASE_DATE_IN_FUTURE("매수일은 오늘보다 뒤일 수 없습니다.", HttpStatus.BAD_REQUEST),
  STRATEGY_TYPE_MISMATCH("지원하지 않는 전략 타입입니다.", HttpStatus.BAD_REQUEST),
  STRATEGY_AMOUNT_PER_PURCHASE_REQUIRED("회당 금액은 0보다 커야 합니다.", HttpStatus.BAD_REQUEST),
  AMOUNT_OR_SHARES_REQUIRED("회당 금액과 주식 수 가운데 하나만 넣어 주세요.", HttpStatus.BAD_REQUEST),
  INVALID_SHARES_PER_PURCHASE("주식 수는 1 ~ 1,000,000 사이여야 합니다.", HttpStatus.BAD_REQUEST),
  INVALID_TOTAL_INVESTMENT("예산은 0보다 커야 합니다.", HttpStatus.BAD_REQUEST),
  STRATEGY_DROP_PERCENTAGE_REQUIRED("하락률 · 상승률 조건은 필수입니다.", HttpStatus.BAD_REQUEST),
  INVALID_PURCHASE_DAY("투자일은 1-31 사이여야 합니다.", HttpStatus.BAD_REQUEST),
  INVALID_INVESTMENT_INTERVAL("투자 주기는 1-12개월 사이여야 합니다.", HttpStatus.BAD_REQUEST),
  INVALID_FIRST_PURCHASE_DATE("첫 매수일은 시작일과 종료일 사이여야 합니다.", HttpStatus.BAD_REQUEST),
  INVALID_PURCHASE_DATE("매수일은 시작일과 종료일 사이여야 합니다.", HttpStatus.BAD_REQUEST),
  INVALID_MAX_PURCHASES("최대 매수 횟수는 0보다 커야 합니다.", HttpStatus.BAD_REQUEST),
  INVALID_SELL_RATE("익절 · 손절 비율은 0보다 크고, 손절은 1보다 작아야 합니다.", HttpStatus.BAD_REQUEST),
  SELL_WITH_REINVEST("익절 · 손절 · 고점 대비 하락 매도 · 부분 익절 · 이동평균 교차 · 밴드는 배당 재투자와 함께 쓸 수 없습니다.", HttpStatus.BAD_REQUEST),
  INVALID_INVESTMENT_AMOUNT("투자금액은 0보다 커야 합니다.", HttpStatus.BAD_REQUEST),
  INVALID_MA_WINDOWS("이동평균 기간은 2 ~ 250 사이이고 짧은 기간이 긴 기간보다 작아야 합니다.", HttpStatus.BAD_REQUEST),
  INVALID_BAND("밴드 기간은 2 ~ 250, 위 · 아래 비율은 0% 이상 100% 미만이어야 합니다.", HttpStatus.BAD_REQUEST),
  INDEX_NOT_TRADABLE("지수는 신호 종목으로만 고를 수 있습니다.", HttpStatus.BAD_REQUEST),
  INVALID_TRAILING_STOP("고점 대비 하락 비율은 0% 초과 100% 미만, 팔 비율은 하락 비율과 함께 0% 초과 100% 이하여야 합니다.", HttpStatus.BAD_REQUEST),
  INVALID_PARTIAL_TAKE_PROFIT("부분 익절은 5단계까지, 수익률은 0% 초과로 앞 단계보다 크고 팔 비율은 0% 초과 100% 이하여야 합니다.", HttpStatus.BAD_REQUEST),
  INVALID_PORTFOLIO("종목은 1 ~ 10개, 같은 종목은 한 번만 넣어 주세요.", HttpStatus.BAD_REQUEST),
  INVALID_PORTFOLIO_AMOUNT("금액 방식은 줄마다 0보다 크고 1조원 미만인 원 단위 금액을, 비율 방식은 1조원 미만의 원 단위 총액과 줄마다 0보다 크고 합이 100% 인 비율을 넣어 주세요.", HttpStatus.BAD_REQUEST),
  INVALID_TAX_SALE("직접 순서는 종목마다 1 ~ 종목 수의 서로 다른 순서를 넣어 주세요.", HttpStatus.BAD_REQUEST),
  TOO_MANY_ROUNDS("적립 · 매수 회차가 너무 많습니다. 기간을 줄이거나 주기를 늘려 주세요.", HttpStatus.BAD_REQUEST),
  TOO_MANY_COMPARISON_ROUNDS("칩 회차 합이 너무 많음 — 칩 빼기 · 기간 줄이기 · 주기 늘리기", HttpStatus.BAD_REQUEST),

  // === 리소스 없음 (404) ===
  DATA_NOT_FOUND("백테스트에 필요한 데이터를 찾을 수 없습니다.", HttpStatus.NOT_FOUND),
  SIGNAL_DATA_NOT_FOUND("신호 종목 시세가 없습니다", HttpStatus.NOT_FOUND),
  ALL_SYMBOLS_DATA_NOT_FOUND("모든 종목의 데이터를 찾을 수 없습니다", HttpStatus.NOT_FOUND),
  ALL_STRATEGIES_FAILED("모든 전략의 실행에 실패했습니다", HttpStatus.NOT_FOUND),
  STOCK_DATA_NOT_FOUND("주가 데이터를 찾을 수 없습니다.", HttpStatus.NOT_FOUND),

  // === 요청 과다 (429) ===
  TOO_MANY_BACKTESTS("동시에 실행 중인 백테스트가 많습니다. 잠시 뒤 다시 실행해 주세요.", HttpStatus.TOO_MANY_REQUESTS),

  // === 외부 서비스 오류 (502, 503) ===
  MARKET_DATA_UNAVAILABLE("시장 데이터 서비스를 사용할 수 없습니다.", HttpStatus.SERVICE_UNAVAILABLE),

  // === 서버 내부 오류 (500) ===
  RETURN_CALCULATION_ERROR("수익률 계산 중 오류가 발생했습니다.", HttpStatus.INTERNAL_SERVER_ERROR),
  FX_CONVERSION_ERROR("환율 변환 중 오류가 발생했습니다.", HttpStatus.INTERNAL_SERVER_ERROR),
  SHARES_CALCULATION_ERROR("주식 수량 계산 중 오류가 발생했습니다.", HttpStatus.INTERNAL_SERVER_ERROR),
  AVERAGE_PRICE_CALCULATION_ERROR("평균 매수가 계산 중 오류가 발생했습니다.", HttpStatus.INTERNAL_SERVER_ERROR),
  TRADING_FEE_CALCULATION_ERROR("거래 수수료 계산 중 오류가 발생했습니다.", HttpStatus.INTERNAL_SERVER_ERROR),
  REMAINING_CASH_CALCULATION_ERROR("잔액 계산 중 오류가 발생했습니다.", HttpStatus.INTERNAL_SERVER_ERROR),
  PERFORMANCE_CALCULATION_ERROR("성과 지표 계산 중 오류가 발생했습니다.", HttpStatus.INTERNAL_SERVER_ERROR);

  private final String message;
  private final HttpStatus httpStatus;
}
