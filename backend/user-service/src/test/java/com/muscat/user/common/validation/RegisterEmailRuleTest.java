package com.muscat.user.common.validation;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.user.domain.user.dto.request.RegisterRequestDto;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("가입 이메일 길이")
class RegisterEmailRuleTest {

  // 골뱅이 앞 64자 + 도메인 190자 = 255자
  private static final String LONGEST = "a".repeat(64) + "@" + "b".repeat(63) + "." + "c".repeat(63) + "."
    + "d".repeat(58) + ".com";

  private static ValidatorFactory factory;
  private static Validator validator;

  @BeforeAll
  static void setUp() {
    factory = Validation.buildDefaultValidatorFactory();
    validator = factory.getValidator();
  }

  @AfterAll
  static void tearDown() {
    factory.close();
  }

  private static List<String> messages(String email) {
    RegisterRequestDto request = new RegisterRequestDto();
    request.setEmail(email);
    request.setPassword("abcd123!");
    request.setNickname("투자자");
    return validator.validate(request).stream().map(ConstraintViolation::getMessage).toList();
  }

  @Test
  @DisplayName("255자는 받고 256자는 길이 문구로 거절한다")
  void limit() {
    assertThat(LONGEST).hasSize(255);
    assertThat(messages(LONGEST)).isEmpty();
    assertThat(messages(LONGEST.replace(".com", "d.com"))).containsExactly("이메일은 255자까지입니다");
  }
}
