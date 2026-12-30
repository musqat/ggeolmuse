package com.muscat.user.common.enums.response;

import com.muscat.commonlib.exception.ErrorCode;
import lombok.AllArgsConstructor;
import lombok.Getter;
import org.springframework.http.HttpStatus;

@Getter
@AllArgsConstructor
public enum KeycloakResponse implements ErrorCode {

  // 500 Internal Server Error - 실제 사용되는 오류들
  API_ERROR("Keycloak API 호출 중 오류가 발생했습니다.", HttpStatus.INTERNAL_SERVER_ERROR),
  USER_CREATE_FAILED("Keycloak 사용자 생성에 실패했습니다.", HttpStatus.INTERNAL_SERVER_ERROR),
  USER_DELETE_FAILED("Keycloak 사용자 삭제에 실패했습니다.", HttpStatus.INTERNAL_SERVER_ERROR),
  ADMIN_CLIENT_SECRET_MISSING("사용자 관리 클라이언트 secret 이 없습니다.", HttpStatus.INTERNAL_SERVER_ERROR),

  // 401 Unauthorized - 토큰 갱신 실패
  TOKEN_REFRESH_FAILED("토큰 갱신에 실패했습니다. 다시 로그인해주세요.", HttpStatus.UNAUTHORIZED),

  // 409 Conflict - 같은 사용자 이름(이메일)이 Keycloak 에 이미 있음
  USER_ALREADY_EXISTS("Keycloak 에 이미 있는 사용자입니다.", HttpStatus.CONFLICT),
  SIGNUP_UNFINISHED("앞서 한 가입이 끝나지 않았습니다. 10분 뒤에 다시 가입해 주세요.", HttpStatus.CONFLICT),

  // 로그인 거절(틀린 비밀번호 · 잠금, 비활성 계정)
  LOGIN_REJECTED("이메일 또는 비밀번호가 올바르지 않습니다.", HttpStatus.UNAUTHORIZED),
  LOGIN_ACCOUNT_DISABLED("비활성화된 계정입니다.", HttpStatus.FORBIDDEN),

  // 400 Bad Request - Keycloak 이 받지 않는 이메일(가입 입력 검사보다 규칙이 좁음)
  EMAIL_REJECTED("쓸 수 없는 이메일입니다. 다른 이메일로 가입해 주세요.", HttpStatus.BAD_REQUEST),

  // 400 Bad Request - 구글 로그인 인가 코드 교환 실패(만료 · 재사용 · verifier 불일치)
  CODE_EXCHANGE_FAILED("구글 로그인 처리에 실패했습니다. 다시 로그인해주세요.", HttpStatus.BAD_REQUEST);

  private final String message;
  private final HttpStatus httpStatus;
}
