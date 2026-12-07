package com.muscat.user.common.exception;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.commonlib.exception.BusinessException;
import com.muscat.commonlib.exception.CommonResponse;
import com.muscat.user.common.enums.response.UserResponse;
import com.muscat.user.domain.account.controller.AccountController;
import com.muscat.user.domain.user.controller.AdminUserController;
import com.muscat.user.domain.user.controller.AuthController;
import com.muscat.user.domain.user.controller.UserController;
import java.util.List;
import java.util.Objects;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.webmvc.autoconfigure.error.BasicErrorController;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.ControllerAdviceBean;
import org.springframework.web.method.annotation.ExceptionHandlerMethodResolver;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@DisplayName("user 예외 핸들러 선택")
class GlobalExceptionHandlerTest {

  // 스프링이 advice 마다 만드는 resolver(같은 예외에 메서드가 둘 걸리면 생성에서 실패)
  private final ExceptionHandlerMethodResolver resolver =
    new ExceptionHandlerMethodResolver(GlobalExceptionHandler.class);

  private final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/accounts/abc");

  private String handlerFor(Exception e) {
    return Objects.requireNonNull(resolver.resolveMethod(e)).getName();
  }

  @SuppressWarnings("unused")
  private static void accountPath(Long accountId) {
  }

  @Test
  @DisplayName("서비스 예외 · 요청 값 오류는 공통 모듈에서 상속한 핸들러가, 그 밖의 예외는 서비스 500 핸들러가 받는다")
  void resolvesInheritedHandlers() throws Exception {
    MethodParameter accountId = new MethodParameter(
      GlobalExceptionHandlerTest.class.getDeclaredMethod("accountPath", Long.class), 0);

    assertThat(handlerFor(new UserException(UserResponse.USER_NOT_FOUND))).isEqualTo("handleBusinessException");
    assertThat(handlerFor(new AuthenticationException(UserResponse.AUTHENTICATION_FAILED)))
      .isEqualTo("handleBusinessException");
    assertThat(handlerFor(new BusinessException(CommonResponse.EXCESSIVE_AMOUNT))).isEqualTo("handleBusinessException");
    assertThat(handlerFor(new MissingServletRequestParameterException("rate", "BigDecimal")))
      .isEqualTo("handleMissingParameterException");
    assertThat(handlerFor(new MethodArgumentTypeMismatchException("abc", Long.class, "accountId", accountId, null)))
      .isEqualTo("handleTypeMismatch");
    assertThat(handlerFor(new HttpMessageNotReadableException("JSON parse error", new MockHttpInputMessage(new byte[0]))))
      .isEqualTo("handleNotReadable");
    assertThat(handlerFor(new IllegalStateException("원인"))).isEqualTo("handleGeneralException");
  }

  @Test
  @DisplayName("그 밖의 예외는 내용을 싣지 않고 공통 500 문구로 응답한다")
  void generalException_CommonMessage() {
    ResponseEntity<ProblemDetail> response = new GlobalExceptionHandler()
      .handleGeneralException(new IllegalStateException("jdbc:postgresql://db/secret"), request);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
    assertThat(response.getBody()).extracting(ProblemDetail::getDetail).isEqualTo(CommonResponse.INTERNAL_SERVER_ERROR.getMessage());
  }

  // 컨트롤러 패키지 밖에 둔 컨트롤러
  @RestController
  static class TestPackageController {
  }

  @Test
  @DisplayName("서비스 패키지 아래 모든 컨트롤러에 적용되고 스프링 기본 오류 컨트롤러에는 적용되지 않는다")
  void appliesToEveryServiceController() {
    ControllerAdviceBean advice;
    try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(GlobalExceptionHandler.class)) {
      advice = ControllerAdviceBean.findAnnotatedBeans(context).get(0);
    }

    assertThat(List.of(AuthController.class, UserController.class, AccountController.class,
      AdminUserController.class, TestPackageController.class))
      .allMatch(advice::isApplicableToBeanType);
    assertThat(advice.isApplicableToBeanType(BasicErrorController.class)).isFalse();
  }
}
