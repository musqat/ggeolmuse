package com.muscat.trade.domain.dto.request;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.commonlib.idempotency.IdempotencyKey;
import com.muscat.trade.common.enums.type.PriceType;
import com.muscat.trade.common.enums.type.TradeType;
import com.muscat.trade.domain.dto.OrderCommand;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("주문 요청 → 주문 명령")
class TradeRequestDtoTest {

  private static TradeRequestDto request() {
    TradeRequestDto request = new TradeRequestDto();
    request.setAccountId("12");
    request.setSymbol("AAPL");
    request.setQuantity(new BigDecimal("3"));
    request.setTradeDate(LocalDate.of(2026, 11, 30));
    request.setPriceType(PriceType.MANUAL);
    request.setManualPrice(new BigDecimal("190.5"));
    return request;
  }

  @Test
  @DisplayName("요청 칸 · 사용자 · 매수/매도 · 중복 요청 키를 명령 하나에 담고 계좌 ID 는 숫자로 바꾼다")
  void toCommand() {
    IdempotencyKey key = new IdempotencyKey("k-1");

    OrderCommand command = request().toCommand("user-1", TradeType.SELL, key);

    assertThat(command).isEqualTo(new OrderCommand("user-1", 12L, "AAPL", new BigDecimal("3"),
      LocalDate.of(2026, 11, 30), PriceType.MANUAL, new BigDecimal("190.5"), TradeType.SELL, key));
  }

  @Test
  @DisplayName("가격 유형을 null 로 보내면 칸을 뺀 것과 같이 종가")
  void nullPriceTypeIsClose() {
    TradeRequestDto request = request();
    request.setPriceType(null);

    assertThat(request.getPriceType()).isEqualTo(PriceType.CLOSE);
  }

  @Test
  @DisplayName("지문은 매수/매도 · 계좌 · 종목 · 수량 · 거래일 · 가격 유형 · 직접 입력 가격으로 만들고 사용자 · 키는 넣지 않는다")
  void fingerprint() {
    OrderCommand command = request().toCommand("user-1", TradeType.BUY, new IdempotencyKey("k-1"));
    OrderCommand otherUserKey = request().toCommand("user-2", TradeType.BUY, new IdempotencyKey("k-2"));
    OrderCommand sell = request().toCommand("user-1", TradeType.SELL, new IdempotencyKey("k-1"));

    assertThat(command.fingerprint()).isEqualTo(IdempotencyKey.fingerprint("BUY", 12L, "AAPL",
      new BigDecimal("3"), LocalDate.of(2026, 11, 30), PriceType.MANUAL, new BigDecimal("190.5")));
    assertThat(otherUserKey.fingerprint()).isEqualTo(command.fingerprint());
    assertThat(sell.fingerprint()).isNotEqualTo(command.fingerprint());
  }
}
