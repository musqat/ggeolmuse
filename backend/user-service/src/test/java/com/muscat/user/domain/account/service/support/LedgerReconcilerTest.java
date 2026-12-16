package com.muscat.user.domain.account.service.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import com.muscat.user.domain.account.repository.AccountRepository;
import com.muscat.user.domain.account.repository.AccountRepositoryCustom.LedgerGap;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("LedgerReconciler 잔액 · 원장 대조")
class LedgerReconcilerTest {

  private final AccountRepository repository = mock(AccountRepository.class);
  private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
  private final LedgerReconciler reconciler = new LedgerReconciler(repository, registry);

  private static LedgerGap gap(long accountId, String krw, String usd) {
    return new LedgerGap(accountId, new BigDecimal(krw), new BigDecimal(usd));
  }

  private double gauge() {
    return registry.get("account.ledger.mismatch.accounts").gauge().value();
  }

  @Test
  @DisplayName("어긋난 계좌 수를 지표로 내고, 다음 대조에서 맞으면 0 으로 돌린다")
  void mismatchGauge() {
    given(repository.findLedgerGaps()).willReturn(List.of(gap(1, "0", "12.50"), gap(7, "-1000", "0")), List.of());

    assertThat(reconciler.reconcile()).isEqualTo(2);
    assertThat(gauge()).isEqualTo(2.0);

    assertThat(reconciler.reconcile()).isZero();
    assertThat(gauge()).isZero();
  }
}
