package com.muscat.user.common.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.nio.charset.StandardCharsets;

// 비밀번호의 UTF-8 길이 검사(BCrypt 가 받는 72바이트까지)
public class PasswordBytesValidator implements ConstraintValidator<ValidPassword, String> {

  private static final int MAX_BYTES = 72;

  @Override
  public boolean isValid(String password, ConstraintValidatorContext context) {
    return password == null || password.getBytes(StandardCharsets.UTF_8).length <= MAX_BYTES;
  }
}
