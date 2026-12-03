package com.muscat.user.domain.account.dto.response;

import static com.muscat.user.common.enums.type.CurrencyType.KRW;
import static com.muscat.user.common.enums.type.CurrencyType.USD;

import com.muscat.commonlib.util.MoneyUtils;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.ToString;

@Schema(description = "환전 계산 결과 정보")
@Getter
@RequiredArgsConstructor
@ToString
public class ExchangeCalculationResult {

  @Schema(description = "환전 요청 금액", example = "100000.00")
  private final BigDecimal requestAmount;           // 환전 요청 금액
  @Schema(description = "적용된 환율", example = "1320.50")
  private final BigDecimal exchangeRate;            // 적용된 환율
  @Schema(description = "원본 통화 코드", example = "KRW")
  private final String fromCurrency;               // 원본 통화
  @Schema(description = "대상 통화 코드", example = "USD")
  private final String toCurrency;                 // 대상 통화
  @Schema(description = "수수료 차감 전 환전 금액", example = "75.76")
  private final BigDecimal beforeCommissionAmount; // 수수료 차감 전 환전 금액
  @Schema(description = "환전 수수료", example = "0.00")
  private final BigDecimal commissionAmount;       // 환전 수수료
  @Schema(description = "최종 환전 금액", example = "75.76")
  private final BigDecimal finalAmount;            // 최종 환전 금액

  // KRW → USD 환전 결과 생성 (수수료 없음)
  public static ExchangeCalculationResult ofKrwToUsd(
    BigDecimal krwAmount, BigDecimal exchangeRate) {

    BigDecimal usdAmount = MoneyUtils.calculateKrwToUsd(krwAmount, exchangeRate);

    return new ExchangeCalculationResult(
      krwAmount, exchangeRate, KRW.name(), USD.name(),
      usdAmount, BigDecimal.ZERO, usdAmount
    );
  }

  // USD → KRW 환전 결과 생성 (수수료 없음)
  public static ExchangeCalculationResult ofUsdToKrw(
    BigDecimal usdAmount, BigDecimal exchangeRate) {

    BigDecimal krwAmount = MoneyUtils.calculateUsdToKrw(usdAmount, exchangeRate);

    return new ExchangeCalculationResult(
      usdAmount, exchangeRate, USD.name(), KRW.name(),
      krwAmount, BigDecimal.ZERO, krwAmount
    );
  }

  // KRW → USD 환전 시 차감될 총 KRW 금액
  public BigDecimal getTotalKrwDeduction() {
    if (!KRW.is(fromCurrency)) {
      return BigDecimal.ZERO;
    }
    return requestAmount;
  }

  // USD → KRW 환전 시 받을 KRW 금액
  public BigDecimal getNetKrwAmount() {
    if (!KRW.is(toCurrency)) {
      return BigDecimal.ZERO;
    }
    return finalAmount;
  }

  // 수수료율 계산
  public BigDecimal getCommissionRate() {
    if (commissionAmount.compareTo(BigDecimal.ZERO) == 0) {
      return BigDecimal.ZERO;
    }

    BigDecimal baseAmount = KRW.is(fromCurrency) ? requestAmount : beforeCommissionAmount;
    return commissionAmount.divide(baseAmount, 6, MoneyUtils.ROUND_MODE);
  }

  // 환전 요약 정보
  public String getSummary() {
    return String.format("%s %s → %s %s (수수료: %s)",
      MoneyUtils.formatAmount(requestAmount, fromCurrency), fromCurrency,
      MoneyUtils.formatAmount(finalAmount, toCurrency), toCurrency,
      MoneyUtils.formatAmount(commissionAmount, getCommissionCurrency()));
  }

  // 상세 환전 정보 (환율 포함)
  public String getDetailedSummary() {
    return String.format("환전: %s %s → %s %s | 환율: %s | 수수료: %s %s (%.3f%%)",
      MoneyUtils.formatAmount(requestAmount, fromCurrency), fromCurrency,
      MoneyUtils.formatAmount(finalAmount, toCurrency), toCurrency,
      exchangeRate,
      MoneyUtils.formatAmount(commissionAmount, getCommissionCurrency()), getCommissionCurrency(),
      getCommissionRate().multiply(new BigDecimal("100")));
  }

  // 수수료 청구 통화 (현재 정책: 항상 KRW)
  public String getCommissionCurrency() {
    return KRW.name();
  }


}
