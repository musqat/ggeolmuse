package com.muscat.backtest.domain.dto.response;

import com.muscat.backtest.domain.model.StrategyTransaction;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Schema(description = "투자 시뮬레이션 결과")
@Data
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
public class SimulationResponse {

  @Schema(description = "종목 코드", example = "AAPL")
  private String symbol;
  @Schema(description = "매수일", example = "2024-01-15")
  private LocalDate purchaseDate;
  @Schema(description = "현재 기준일", example = "2024-09-18")
  private LocalDate currentDate;

  // 투자 정보
  @Schema(description = "투자 금액", example = "1000000.00")
  private BigDecimal investmentAmount;
  @Schema(description = "매수 단가 (USD)", example = "180.25")
  private BigDecimal purchasePrice;
  @Schema(description = "매수 주수", example = "41.7")
  private BigDecimal shares;

  // 현재 가치
  @Schema(description = "현재 주가 (USD)", example = "238.15")
  private BigDecimal currentPrice;
  @Schema(description = "현재 주식 가치 (USD, 기간 끝에 팔면 0)", example = "9930.86")
  private BigDecimal currentValue;

  // 수익률 분석
  @Schema(description = "주식 수익 (USD)", example = "2412.35")
  private BigDecimal stockReturn;
  @Schema(description = "주식 수익률 (%)", example = "32.08")
  private BigDecimal stockReturnPercent;

  // 환율 분석
  @Schema(description = "매수 시 환율", example = "1280.50")
  private BigDecimal purchaseFxRate;
  @Schema(description = "현재 환율", example = "1320.75")
  private BigDecimal currentFxRate;
  @Schema(description = "환율 차이(현재 환율 − 매수 시 환율, 원/달러)", example = "40.25")
  private BigDecimal fxReturn;
  @Schema(description = "환율 변동률 (%)", example = "3.14")
  private BigDecimal fxReturnPercent;

  // 배당금
  @Schema(description = "총 배당금 (USD)", example = "25.50")
  private BigDecimal totalDividends;
  @Schema(description = "배당 수익률 (%)", example = "0.34")
  private BigDecimal dividendYield;

  // 수수료 정보
  @Schema(description = "매매 수수료 (USD, 연말 정리 매도 · 재매수와 기간 끝 매도 수수료 포함)", example = "18.82")
  private BigDecimal tradingFee; // 매매수수료 (USD)
  @Schema(description = "매수 후 잔액 (USD, 기간 끝에 팔면 판 돈 포함)", example = "498.17")
  private BigDecimal remainingCash; // 매수 후 잔액 (USD)

  // 총 수익
  @Schema(description = "총 수익률 (%)", example = "32.42")
  private BigDecimal totalReturnPercent;

  // 현재 KRW 환산 가치
  @Schema(description = "현재 주식 가치 (KRW, 기간 끝에 팔면 0)", example = "13,118,442")
  private BigDecimal currentValueKrw;
  @Schema(description = "잔액 (KRW, 기간 끝에 팔면 판 돈 포함)", example = "657,902")
  private BigDecimal remainingCashKrw; // 잔액 KRW 환산
  @Schema(description = "총 자산 (주식+잔액+배당, KRW)", example = "13,776,344")
  private BigDecimal totalAssetKrw; // 총 자산 = 주식가치 + 잔액 + 배당금
  @Schema(description = "총 수익 (KRW)", example = "3,218,442")
  private BigDecimal totalReturnKrw;
  @Schema(description = "예상 양도소득세 · 세후 평가 (요청에서 끄면 null)")
  private CapitalGainsTax capitalGainsTax;
  @Schema(description = "평가일에 모두 팔면 손에 쥐는 돈 · 수익 분해 · 지수 결과 (비교 항목이면 null)")
  private SellToday sellToday;
  @Schema(description = "연말 정리 매도 · 재매수와 기간 끝 매도 (양도세와 연말 정리를 켰을 때만, 아니면 null)")
  private List<StrategyTransaction> transactions;

  // 최적 타이밍 정보
  @Schema(description = "최적 매수일 (원화 주가 기준)", example = "2024-01-10")
  private LocalDate optimalBuyDate;
  @Schema(description = "최적 매수일 종가 (USD)", example = "175.20")
  private BigDecimal optimalBuyPrice;
  @Schema(description = "최적 매도일 (원화 주가 기준)", example = "2024-09-15")
  private LocalDate optimalSellDate;
  @Schema(description = "최적 매도일 종가 (USD)", example = "245.80")
  private BigDecimal optimalSellPrice;
  @Schema(description = "최적 수익률 (원화 기준, %)", example = "40.31")
  private BigDecimal optimalReturnPercent;

  // 재투자 정보
  @Schema(description = "재투자된 배당금 (USD)", example = "12.50")
  private BigDecimal dividendsReinvested;
  @Schema(description = "배당 재투자 날짜 목록", example = "[\"2024-05-15\", \"2024-08-15\", \"2024-11-15\"]")
  private List<LocalDate> dividendReinvestDates;
  @Schema(description = "환율이 없어 기본 환율로 계산한 날(산 날 · 평가일)", example = "[\"2013-06-03\"]")
  @Builder.Default
  private List<LocalDate> defaultFxDates = List.of();
  @Schema(description = "배당 이력을 못 받아 배당 없이 계산한 종목", example = "[]")
  @Builder.Default
  private List<String> dividendUnavailableSymbols = List.of();
  @Schema(description = "종료일에 일봉이 없어 그 전 종가로 계산한 종목과 그 날짜", example = "[]")
  @Builder.Default
  private List<EarlierPrice> earlierPrices = List.of();

  // ===== 수익 · 위험 지표 =====
  @Schema(description = "원화 기준 수익 · 위험 지표")
  private PerformanceMetrics metricsKrw;
  @Schema(description = "달러 기준 수익 · 위험 지표")
  private PerformanceMetrics metricsUsd;
  @Schema(description = "매수일 ~ 평가일 일별 평가 가치(마지막 날은 총자산, 일봉을 못 받으면 평가일 하나)")
  @Builder.Default
  private List<DailyValue> dailyValues = List.of();
  @Schema(description = "매수일 ~ 평가일 전 거래일 각각에 샀다면 평가일까지 보유한 수익률(끝까지 보유면 첫 날은 위 총 수익률과 같음)")
  @Builder.Default
  private List<PurchaseDayReturn> purchaseDayReturns = List.of();
}
