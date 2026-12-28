package com.muscat.marketdata.datasource.common;

import com.muscat.commonlib.util.Amounts;
import com.muscat.marketdata.common.enums.response.MarketDataResponse;
import com.muscat.marketdata.common.exception.MarketDataException;
import com.muscat.marketdata.config.MarketDataProperties;
import com.muscat.marketdata.datasource.common.MarketDataProvider.FxSource;
import com.muscat.marketdata.domain.entity.FxRate;
import com.muscat.marketdata.domain.repository.FxRateRepository;
import jakarta.annotation.PostConstruct;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.core.DefaultLockingTaskExecutor;
import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.core.LockingTaskExecutor.TaskResult;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

// 공급원별 FxSource 로 앱 시작 때 과거 · 빠진 환율을 채우고 하루치를 받는 수집기
@Slf4j
@Component
@RequiredArgsConstructor
public class FxDataCollector {

  private final FxSource fxSource;
  private final FxRateRepository fxRateRepository;
  private final MarketDataProperties properties;
  private final LockProvider lockProvider;
  private final Clock clock;

  private static final ZoneId KST = ZoneId.of("Asia/Seoul");
  // 시작 때 채우기를 멈추는 연속 실패 날 수(공휴일은 폴백이 앞 영업일 값으로 채워 실패로 안 셈)
  static final int MAX_CONSECUTIVE_FAILURES = 3;
  // 시작 때 원천 값과 다시 맞춰 볼 오늘 앞 날 수(고시가 늦어 앞 영업일 값으로 채운 날을 고침)
  static final int RECHECK_DAYS = 7;
  // 롤링 배포로 두 파드가 함께 떠도 시작 때 채우기는 한 파드만
  private static final String STARTUP_LOCK = "fxCollectOnStartup";
  private static final Duration STARTUP_LOCK_AT_MOST = Duration.ofMinutes(30);

  @PostConstruct
  void logSettings() {
    log.info("[환율수집] 초기화 설정: 과거데이터={}, 증분={}",
      properties.getFxIngest().getBackfill().isEnabled(),
      properties.getFxIngest().getIncremental().isEnabled());
  }

  // 앱이 준비된 뒤 다른 스레드에서 과거 · 빠진 환율 채우기(실패는 로그만, 저장은 락을 풀기 전에 커밋)
  @Async
  @EventListener(ApplicationReadyEvent.class)
  public void collectOnStartup() {
    LockConfiguration lock = new LockConfiguration(clock.instant(), STARTUP_LOCK, STARTUP_LOCK_AT_MOST, Duration.ZERO);
    try {
      TaskResult<Void> result = new DefaultLockingTaskExecutor(lockProvider).executeWithLock(() -> {
        collectAll();
        return null;
      }, lock);
      if (!result.wasExecuted()) {
        log.info("[환율수집] 다른 파드가 시작 때 채우기 중이라 건너뜀");
      }
    } catch (Throwable e) {
      log.error("[환율수집] 실패 - 서비스는 계속 실행됩니다", e);
    }
  }

  private void collectAll() {
    if (properties.getFxIngest().getBackfill().isEnabled()) {
      runHistoricalCollection();
    }

    if (properties.getFxIngest().getIncremental().isEnabled()) {
      recheckRecentDays();
      runIncrementalCollection();
    }
  }

  @Transactional
  protected void runHistoricalCollection() {
    LocalDate endDate = LocalDate.now(clock.withZone(KST));
    LocalDate startDate = endDate.minusDays(properties.getFxIngest().getBackfill().getLookbackDays());

    log.info("[환율수집] 과거데이터 시작: {} ~ {}", startDate, endDate);

    if (saveBulk(startDate, endDate)) {
      return;
    }

    int totalSaved = 0;
    LocalDate currentDate = startDate;

    while (!currentDate.isAfter(endDate)) {
      LocalDate batchEndDate = currentDate.plusMonths(1).minusDays(1);
      if (batchEndDate.isAfter(endDate)) {
        batchEndDate = endDate;
      }

      List<FxRate> collected = collectDateRange(currentDate, batchEndDate);
      fxRateRepository.saveAll(collected);
      totalSaved += collected.size();

      log.info("[환율수집] 배치 완료: {} ~ {}, 저장={}", currentDate, batchEndDate, collected.size());
      currentDate = batchEndDate.plusDays(1);
    }

    log.info("[환율수집] 과거데이터 완료: 총 {}건", totalSaved);
  }

  // 한 번에 받을 수 있는 공급원이면 기간 안 저장 안 된 날만 넣음
  private boolean saveBulk(LocalDate startDate, LocalDate endDate) {
    Map<LocalDate, BigDecimal> all = fxSource.fetchAll();
    if (all.isEmpty()) {
      return false;
    }
    Set<LocalDate> stored = fxRateRepository.findByDateBetween(startDate, endDate).stream()
      .map(FxRate::getDate)
      .collect(Collectors.toSet());
    List<FxRate> rows = all.entrySet().stream()
      .filter(e -> !e.getKey().isBefore(startDate) && !e.getKey().isAfter(endDate) && !stored.contains(e.getKey()))
      .map(e -> FxRate.builder()
        .date(e.getKey())
        .rate(Amounts.roundExchangeRate(e.getValue()))
        .currencyPair("USD/KRW")
        .build())
      .toList();
    fxRateRepository.saveAll(rows);
    log.info("[환율수집] 과거데이터 한 번에 완료: {}건", rows.size());
    return true;
  }

  // 최근 저장된 평일을 다시 받아 원천이 다른 값을 주는 날만 바꿈(원천에 값이 없는 공휴일은 그대로)
  private void recheckRecentDays() {
    LocalDate today = LocalDate.now(clock.withZone(KST));
    List<FxRate> changed = new ArrayList<>();
    for (FxRate stored : fxRateRepository.findByDateBetween(today.minusDays(RECHECK_DAYS), today.minusDays(1))) {
      if (!isWeekday(stored.getDate())) {
        continue;
      }
      try {
        collectSingleDate(stored.getDate(), false)
          .filter(fetched -> fetched.getRate().compareTo(stored.getRate()) != 0)
          .ifPresent(changed::add);
      } catch (Exception e) {
        log.warn("[환율수집] 최근 환율 다시 확인을 멈춤: date={}, error={}", stored.getDate(), e.getMessage());
        break;
      }
    }
    if (!changed.isEmpty()) {
      fxRateRepository.saveAll(changed);
      log.info("[환율수집] 원천과 다르던 최근 환율 {}일을 고침: {}", changed.size(),
        changed.stream().map(FxRate::getDate).toList());
    }
  }

  // 시작일 ~ 오늘 평일 중 저장 안 된 날을 최근 날부터 최대 defaultDays 일
  @Transactional
  protected void runIncrementalCollection() {
    LocalDate today = LocalDate.now(clock.withZone(KST));
    List<LocalDate> missing = missingWeekdays(properties.getFxIngest().getStartDate(), today);
    if (missing.isEmpty()) {
      log.info("[환율수집] 증분수집 스킵: 빈 날 없음 (오늘={})", today);
      return;
    }

    int limit = properties.getFxIngest().getIncremental().getDefaultDays();
    List<LocalDate> targets = missing.subList(Math.max(0, missing.size() - limit), missing.size());
    log.info("[환율수집] 증분수집: 빈 날 {}일 중 {}일 ({} ~ {})",
      missing.size(), targets.size(), targets.get(0), targets.get(targets.size() - 1));

    List<FxRate> collected = new ArrayList<>();
    int consecutiveFailures = 0;
    for (LocalDate date : targets) {
      try {
        collectSingleDate(date, true).ifPresent(collected::add);
        consecutiveFailures = 0;
      } catch (Exception e) {
        consecutiveFailures++;
        log.warn("[환율수집] 빈 날 수집 실패: date={}, error={}", date, e.getMessage());
        if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) {
          log.warn("[환율수집] 원천이 연속 {}일 환율을 주지 않아 시작 때 채우기를 멈춤(마지막 {})",
            MAX_CONSECUTIVE_FAILURES, date);
          break;
        }
      }
    }
    fxRateRepository.saveAll(collected);
    log.info("[환율수집] 증분수집 완료: {}건", collected.size());
  }

  // from ~ to 평일 중 저장 안 된 날(오래된 날부터)
  public List<LocalDate> missingWeekdays(LocalDate from, LocalDate to) {
    Set<LocalDate> stored = fxRateRepository.findByDateBetween(from, to).stream()
      .map(FxRate::getDate)
      .collect(Collectors.toSet());
    return weekdays(from, to).stream().filter(date -> !stored.contains(date)).toList();
  }

  /**
   * 특정 날짜의 환율 데이터 수집 (주말 fallback 지원)
   */
  public Optional<FxRate> collectSingleDate(LocalDate targetDate, boolean useBusinessDayFallback) {
    LocalDate currentDate = targetDate;
    int attempts = 0;

    while (attempts <= properties.getFx().getMaxFallbackDays()) {
      // 원천 조회 실패는 앞 영업일로 넘기지 않음(채우면 그 날이 빈 날 목록에서 빠져 다시 받지 않음)
      Optional<BigDecimal> rateOpt = fxSource.fetchFx(currentDate);
      if (rateOpt.isPresent()) {
        BigDecimal rate = Amounts.roundExchangeRate(rateOpt.get());
        return Optional.of(FxRate.builder()
          .date(targetDate)
          .rate(rate)
          .currencyPair("USD/KRW")
          .build());
      }

      if (!useBusinessDayFallback) {
        break;
      }

      currentDate = getPreviousBusinessDay(currentDate);
      attempts++;

      if (attempts > properties.getFx().getMaxFallbackDays()) {
        log.warn("환율 폴백 기간 초과: targetDate={}", targetDate);
        throw new MarketDataException(MarketDataResponse.FX_RATE_NOT_FOUND);
      }
    }

    return Optional.empty();
  }

  /**
   * 날짜 범위의 환율 데이터 수집 (평일만)
   */
  public List<FxRate> collectDateRange(LocalDate startDate, LocalDate endDate) {
    List<FxRate> collected = new ArrayList<>();

    for (LocalDate date = startDate; !date.isAfter(endDate); date = date.plusDays(1)) {
      if (isWeekday(date)) {
        collectSingleDate(date, true).ifPresent(collected::add);
      }
    }

    return collected;
  }

  // from ~ to 의 평일
  public static List<LocalDate> weekdays(LocalDate from, LocalDate to) {
    List<LocalDate> days = new ArrayList<>();
    for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
      if (isWeekday(date)) {
        days.add(date);
      }
    }
    return days;
  }

  private static boolean isWeekday(LocalDate date) {
    return date.getDayOfWeek() != DayOfWeek.SATURDAY && date.getDayOfWeek() != DayOfWeek.SUNDAY;
  }

  private static LocalDate getPreviousBusinessDay(LocalDate date) {
    LocalDate prev = date.minusDays(1);

    while (prev.getDayOfWeek() == DayOfWeek.SATURDAY || prev.getDayOfWeek() == DayOfWeek.SUNDAY) {
      prev = prev.minusDays(1);
    }

    return prev;
  }
}
