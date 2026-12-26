package com.muscat.trade.domain.service.impl;

import com.muscat.trade.common.enums.type.PriceType;
import com.muscat.trade.common.enums.type.TradeType;
import com.muscat.trade.config.TradeProperties;
import com.muscat.trade.domain.dto.account.AccountBalanceDto;
import com.muscat.trade.domain.dto.market.TradeQuote;
import com.muscat.trade.domain.dto.request.TradingCapacityRequestDto;
import com.muscat.trade.domain.dto.response.TradingCapacityResponseDto;
import com.muscat.trade.domain.entity.Holdings;
import com.muscat.trade.domain.repository.HoldingsRepository;
import com.muscat.trade.domain.repository.TradeRepository;
import com.muscat.trade.domain.service.MarketDataService;
import com.muscat.trade.domain.service.TradingCapacityService;
import com.muscat.trade.domain.service.support.OrderPricing;
import com.muscat.trade.domain.service.support.TradeAccountSupport;
import java.math.BigDecimal;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

// 거래 가능 수량 계산(계좌가 없거나 남의 계좌면 계좌 오류)
@Service
@RequiredArgsConstructor
@Slf4j
public class TradingCapacityServiceImpl implements TradingCapacityService {

  private final TradeRepository tradeRepository;
  private final HoldingsRepository holdingsRepository;
  private final MarketDataService marketDataService;
  private final TradeAccountSupport tradeAccountSupport;
  private final TradeProperties tradeProperties;

  @Override
  public TradingCapacityResponseDto calculateBuyingCapacity(String userId, TradingCapacityRequestDto request) {
    Long accountId = Long.valueOf(request.getAccountId());
    AccountBalanceDto balance = tradeAccountSupport.getAccountBalance(accountId, userId);
    TradeQuote quote = marketDataService.quoteOn(request.getSymbol(), request.getTradeDate());
    BigDecimal currentPrice = marketDataService.tradePrice(quote, priceType(request), request.getManualPrice());

    OrderPricing pricing = pricing(TradeType.BUY, request, currentPrice, balance);
    BigDecimal pending = tradeRepository.sumPendingBuyQuantity(userId, accountId, request.getSymbol())
      .orElse(BigDecimal.ZERO);
    BigDecimal maxShares = pricing.maxAffordable(balance.getBalanceUsd(),
      heldQuantity(userId, accountId, request.getSymbol()).add(pending));

    log.info("매수 가능 수량 계산 완료: userId={}, symbol={}, 잔액={}, 주가={}, 체결가={}, 최대주수={}",
      userId, request.getSymbol(), balance.getBalanceUsd(), currentPrice, pricing.executionPrice(), maxShares);
    return TradingCapacityResponseDto.forBuy(request.getSymbol(), quote.tradeDate(), currentPrice,
      balance.getBalanceUsd(), maxShares, pricing.amounts(maxShares).total());
  }

  @Override
  public TradingCapacityResponseDto calculateSellingCapacity(String userId, TradingCapacityRequestDto request) {
    Long accountId = Long.valueOf(request.getAccountId());
    AccountBalanceDto balance = tradeAccountSupport.getAccountBalance(accountId, userId);
    BigDecimal currentHoldings = heldQuantity(userId, accountId, request.getSymbol());

    TradeQuote quote = marketDataService.quoteOn(request.getSymbol(), request.getTradeDate());
    BigDecimal maxSellableShares = tradeRepository.calculateSellableQuantity(userId, accountId, request.getSymbol(),
      quote.tradeDate());
    BigDecimal currentPrice = marketDataService.tradePrice(quote, priceType(request), request.getManualPrice());
    OrderPricing pricing = pricing(TradeType.SELL, request, currentPrice, balance);

    log.info("매도 가능 수량 계산 완료: userId={}, symbol={}, 보유량={}, 매도가능량={}, 주가={}, 체결가={}",
      userId, request.getSymbol(), currentHoldings, maxSellableShares, currentPrice, pricing.executionPrice());
    return TradingCapacityResponseDto.forSell(request.getSymbol(), quote.tradeDate(), currentPrice,
      currentHoldings, maxSellableShares, pricing.amounts(maxSellableShares).total());
  }

  private BigDecimal heldQuantity(String userId, Long accountId, String symbol) {
    return holdingsRepository.findByUserIdAndAccountIdAndSymbol(userId, accountId, symbol)
      .map(Holdings::getTotalQuantity).orElse(BigDecimal.ZERO);
  }

  private OrderPricing pricing(TradeType tradeType, TradingCapacityRequestDto request, BigDecimal marketPrice,
                               AccountBalanceDto balance) {
    return OrderPricing.of(tradeType, priceType(request), marketPrice, balance,
      tradeProperties.getFee().getDefaultRate());
  }

  // 비우면 종가
  private static PriceType priceType(TradingCapacityRequestDto request) {
    return request.getPriceType() != null ? request.getPriceType() : PriceType.CLOSE;
  }
}
