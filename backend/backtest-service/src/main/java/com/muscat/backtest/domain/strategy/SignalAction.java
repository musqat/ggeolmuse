package com.muscat.backtest.domain.strategy;

import java.time.LocalDate;
import org.jspecify.annotations.Nullable;

// 신호 줄의 하루 판단: 보유와 신호가 어긋나면 지금 사고팔거나 다음 거래일 시가 주문을 냄(단일 종목 신호 전략 · 포트폴리오 신호 줄 공용)
public enum SignalAction {
  NONE,
  BUY_NOW,
  SELL_NOW,
  ORDER_BUY,
  ORDER_SELL;

  // 보유 중 신호가 꺼지면 매도, 보유 없이 신호가 켜지고 살 돈이 있으면 매수(다음 거래일 시가 체결이면 주문으로)
  public static SignalAction of(boolean holding, boolean wanted, boolean buyable, boolean nextOpen) {
    if (holding && !wanted) {
      return nextOpen ? ORDER_SELL : SELL_NOW;
    }
    if (!holding && wanted && buyable) {
      return nextOpen ? ORDER_BUY : BUY_NOW;
    }
    return NONE;
  }

  // 다음 거래일 시가 주문(주문이 아니면 null)
  public @Nullable SignalOrder order(LocalDate signalDate) {
    return switch (this) {
      case ORDER_BUY -> new SignalOrder(signalDate, true);
      case ORDER_SELL -> new SignalOrder(signalDate, false);
      default -> null;
    };
  }
}
