package com.muscat.user.common.exception;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;

// UniqueViolations: 데이터 무결성 오류가 어느 유일 제약의 위반인지 가리는 함수
public final class UniqueViolations {

  private UniqueViolations() {
  }

  // 원인 가운데 그 이름의 제약 위반이 있는지(Postgres 는 제약 이름을 소문자로 줌)
  public static boolean of(DataIntegrityViolationException e, String constraint) {
    for (Throwable cause = e; cause != null; cause = cause.getCause()) {
      if (cause instanceof ConstraintViolationException violation && constraint.equalsIgnoreCase(violation.getConstraintName())) {
        return true;
      }
    }
    return false;
  }
}
