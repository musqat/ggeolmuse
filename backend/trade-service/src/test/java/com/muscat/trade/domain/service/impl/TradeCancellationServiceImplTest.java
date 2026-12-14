package com.muscat.trade.domain.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.muscat.messaging.event.TradeRejectedEvent;
import com.muscat.trade.common.enums.type.TradeStatus;
import com.muscat.trade.domain.entity.Trade;
import com.muscat.trade.domain.event.TradeCancelledEvent;
import com.muscat.trade.domain.repository.TradeRepository;
import com.muscat.trade.domain.service.support.HoldingsRebuilder;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

@ExtendWith(MockitoExtension.class)
@DisplayName("반영 실패 체결 취소")
class TradeCancellationServiceImplTest {

  @Mock
  private TradeRepository tradeRepository;

  @Mock
  private HoldingsRebuilder holdingsRebuilder;

  @Mock
  private ApplicationEventPublisher eventPublisher;

  @Spy
  private Clock clock = Clock.systemDefaultZone();

  @InjectMocks
  private TradeCancellationServiceImpl service;

  private final TradeRejectedEvent event = TradeRejectedEvent.builder()
    .tradeId(7L).userId("user-1").accountId(20L).reasonCode("INSUFFICIENT_USD_BALANCE").build();

  private Trade trade(String userId) {
    return Trade.builder().id(7L).userId(userId).accountId(20L).symbol("AAPL")
      .executedAt(LocalDateTime.of(2026, 10, 8, 9, 0)).build();
  }

  @Test
  @DisplayName("체결을 취소됨으로 바꾸고 그 종목 보유를 다시 쌓은 뒤 배당 몫 재계산을 알린다")
  void cancel_MarksCancelledAndRebuilds() {
    Trade trade = trade("user-1");
    given(tradeRepository.findByIdForUpdate(7L)).willReturn(Optional.of(trade));

    service.cancel(event);

    assertThat(trade.getStatus()).isEqualTo(TradeStatus.CANCELLED);
    assertThat(trade.getCancelReason()).isEqualTo("INSUFFICIENT_USD_BALANCE");
    assertThat(trade.getCancelledAt()).isNotNull();
    verify(holdingsRebuilder).rebuild("user-1", 20L, "AAPL", true);
    verify(eventPublisher).publishEvent(new TradeCancelledEvent("user-1", 20L, "AAPL"));
  }

  @Test
  @DisplayName("대기 매수는 보유에 들어간 적이 없어, 다시 쌓을 때 보유보다 많은 옛 매도를 검토로 세지 않는다")
  void cancel_PendingBuy_DoesNotReviewUncoveredSells() {
    Trade trade = Trade.builder().id(7L).userId("user-1").accountId(20L).symbol("AAPL")
      .status(TradeStatus.PENDING).executedAt(LocalDateTime.of(2026, 10, 8, 9, 0)).build();
    given(tradeRepository.findByIdForUpdate(7L)).willReturn(Optional.of(trade));

    service.cancel(event);

    assertThat(trade.getStatus()).isEqualTo(TradeStatus.CANCELLED);
    verify(holdingsRebuilder).rebuild("user-1", 20L, "AAPL", false);
  }

  @Test
  @DisplayName("체결이 없으면 아무것도 안 한다")
  void cancel_NotFound_DoesNothing() {
    given(tradeRepository.findByIdForUpdate(7L)).willReturn(Optional.empty());

    service.cancel(event);

    verify(holdingsRebuilder, never()).rebuild(any(), any(), any(), anyBoolean());
    verify(eventPublisher, never()).publishEvent(any(Object.class));
  }

  @Test
  @DisplayName("이미 취소한 체결이면 아무것도 안 한다")
  void cancel_AlreadyCancelled_DoesNothing() {
    Trade trade = trade("user-1");
    trade.cancel("ACCOUNT_NOT_FOUND", LocalDateTime.of(2026, 10, 8, 8, 0));
    given(tradeRepository.findByIdForUpdate(7L)).willReturn(Optional.of(trade));

    service.cancel(event);

    assertThat(trade.getCancelReason()).isEqualTo("ACCOUNT_NOT_FOUND");
    verify(holdingsRebuilder, never()).rebuild(any(), any(), any(), anyBoolean());
    verify(eventPublisher, never()).publishEvent(any(Object.class));
  }

  @Test
  @DisplayName("이벤트 사용자와 체결 사용자가 다르면 취소하지 않는다")
  void cancel_UserMismatch_DoesNothing() {
    Trade trade = trade("someone-else");
    given(tradeRepository.findByIdForUpdate(7L)).willReturn(Optional.of(trade));

    service.cancel(event);

    assertThat(trade.getStatus()).isEqualTo(TradeStatus.COMPLETED);
    verify(holdingsRebuilder, never()).rebuild(any(), any(), any(), anyBoolean());
    verify(eventPublisher, never()).publishEvent(any(Object.class));
  }
}
