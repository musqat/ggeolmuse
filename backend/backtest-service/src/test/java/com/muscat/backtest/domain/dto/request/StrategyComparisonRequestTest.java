package com.muscat.backtest.domain.dto.request;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.backtest.domain.model.StrategyParameter;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import java.util.Arrays;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("전략 비교 요청 검증")
class StrategyComparisonRequestTest {

  @Test
  @DisplayName("전략 목록에 null 이 섞이면 검증에서 막는다")
  void rejectsNullStrategy() {
    StrategyComparisonRequest request = new StrategyComparisonRequest();
    request.setStrategies(Arrays.asList(new StrategyParameter(), null));

    try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
      assertThat(factory.getValidator().validateProperty(request, "strategies"))
        .extracting(ConstraintViolation::getMessage).contains("비교할 전략이 비어 있습니다");
    }
  }
}
