package com.muscat.trade.domain.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;

import com.muscat.trade.common.enums.response.TradeResponse;
import com.muscat.trade.common.enums.type.TradeStatus;
import com.muscat.trade.common.enums.type.TradeType;
import com.muscat.trade.common.exception.TradeException;
import com.muscat.trade.domain.dto.response.TradeResponseDto;
import com.muscat.trade.domain.entity.Trade;
import com.muscat.trade.domain.repository.TradeRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("체결 한 건 조회")
class TradeLookupTest {

  @Mock
  private TradeRepository tradeRepository;

  @InjectMocks
  private TradingServiceImpl tradingService;

  @Test
  @DisplayName("내 체결이면 상태 · 취소 사유까지 돌려준다")
  void ownTrade() {
    Trade trade = Trade.builder().id(7L).userId("u1").accountId(3L).symbol("AAPL").tradeType(TradeType.BUY)
      .quantity(BigDecimal.ONE).price(BigDecimal.TEN).totalAmount(BigDecimal.TEN).tradeDate(LocalDate.of(2026, 12, 11))
      .status(TradeStatus.CANCELLED).cancelReason("INSUFFICIENT_BALANCE").build();
    given(tradeRepository.findByIdAndUserId(7L, "u1")).willReturn(Optional.of(trade));

    TradeResponseDto found = tradingService.getTrade("u1", 7L);

    assertThat(found.id()).isEqualTo(7L);
    assertThat(found.status()).isEqualTo(TradeStatus.CANCELLED);
    assertThat(found.cancelReason()).isEqualTo("INSUFFICIENT_BALANCE");
  }

  @Test
  @DisplayName("없는 체결과 남의 체결은 같은 404 로 답한다")
  void otherUsersTrade() {
    given(tradeRepository.findByIdAndUserId(7L, "u2")).willReturn(Optional.empty());

    assertThatThrownBy(() -> tradingService.getTrade("u2", 7L))
      .isInstanceOf(TradeException.class)
      .extracting("code").isEqualTo(TradeResponse.TRADE_NOT_FOUND);
  }
}
