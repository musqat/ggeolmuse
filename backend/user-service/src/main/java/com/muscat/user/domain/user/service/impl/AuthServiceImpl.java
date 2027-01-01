package com.muscat.user.domain.user.service.impl;

import com.muscat.user.common.enums.response.KeycloakResponse;
import com.muscat.user.common.enums.response.UserResponse;
import com.muscat.user.common.exception.AuthenticationException;
import com.muscat.user.common.exception.KeycloakException;
import com.muscat.user.common.exception.UserException;
import com.muscat.user.domain.user.dto.response.TokenResponseDto;
import com.muscat.user.domain.user.entity.User;
import com.muscat.user.domain.user.repository.UserRepository;
import com.muscat.user.domain.user.service.AuthService;
import com.muscat.user.domain.user.service.KeycloakService;
import com.nimbusds.jwt.JWTParser;
import java.text.ParseException;
import java.time.Clock;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

// 로그인 · 토큰 갱신 · 로그아웃(비밀번호 확인과 토큰 발급은 Keycloak)
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {

  private final UserRepository userRepository;
  private final KeycloakService keycloakService;
  private final PasswordEncoder passwordEncoder;
  private final Clock clock;

  @Override
  public TokenResponseDto login(String email, String password) {
    User user = userRepository.findByEmailIgnoreCase(email)
      .orElseThrow(() -> {
        log.warn("로그인 실패 - 사용자 없음: {}", email);
        return new AuthenticationException(UserResponse.INVALID_CREDENTIALS);
      });

    // 비밀번호는 Keycloak 이 확인(틀린 시도가 Keycloak 잠금에 셈), 미인증 · 비활성 안내는 비밀번호 통과 뒤만(가입 여부 노출 방지)
    TokenResponseDto token;
    try {
      token = keycloakService.login(email, password);
    } catch (KeycloakException e) {
      throw loginRejection(user, email, password, e);
    }

    if (!user.isEmailVerified()) {
      log.warn("로그인 실패 - 이메일 미인증: {}", email);
      closeSessionQuietly(token.refreshToken());
      throw new UserException(UserResponse.EMAIL_NOT_VERIFIED);
    }

    if (!user.isEnabled()) {
      log.warn("로그인 실패 - 비활성 계정: {}", email);
      closeSessionQuietly(token.refreshToken());
      throw new UserException(UserResponse.ACCOUNT_DISABLED);
    }

    log.info("로그인 성공: {}", email);
    syncPasswordHashQuietly(user, password);
    recordLastLoginQuietly(user);

    return token;
  }

  // Keycloak 로그인 거절을 사용자 응답으로(비활성 계정은 DB 해시로 비밀번호가 맞을 때만 비활성 안내)
  private RuntimeException loginRejection(User user, String email, String password, KeycloakException e) {
    if (KeycloakResponse.LOGIN_ACCOUNT_DISABLED.name().equals(e.getErrorCode())) {
      boolean passwordMatches = user.getPasswordHash() != null && passwordEncoder.matches(password, user.getPasswordHash());
      log.warn("로그인 실패 - 비활성 계정(비밀번호 {}): {}", passwordMatches ? "일치" : "불일치", email);
      return new UserException(passwordMatches ? UserResponse.ACCOUNT_DISABLED : UserResponse.INVALID_CREDENTIALS);
    }
    if (KeycloakResponse.LOGIN_REJECTED.name().equals(e.getErrorCode())) {
      log.warn("로그인 실패 - 비밀번호 불일치 또는 잠금: {}", email);
      return new UserException(UserResponse.INVALID_CREDENTIALS);
    }
    return e;
  }

  // 로그인을 막은 사용자에게 방금 발급한 세션 종료(실패하면 로그만, 응답은 막은 까닭 그대로)
  private void closeSessionQuietly(String refreshToken) {
    try {
      keycloakService.logout(refreshToken);
    } catch (RuntimeException e) {
      log.warn("막은 로그인의 세션 종료 실패: {}", e.getMessage());
    }
  }

  // Keycloak 이 받은 비밀번호와 다른 DB 해시를 맞춤(탈퇴 · 비밀번호 변경 확인이 DB 해시를 봄, 실패하면 로그만)
  private void syncPasswordHashQuietly(User user, String password) {
    String readHash = user.getPasswordHash();
    if (readHash == null || passwordEncoder.matches(password, readHash)) {
      return;
    }
    try {
      userRepository.replacePasswordHash(user.getId(), readHash, passwordEncoder.encode(password));
      log.warn("DB 비밀번호 해시가 Keycloak 과 달라 맞춤: userId={}", user.getId());
    } catch (RuntimeException e) {
      log.warn("DB 비밀번호 해시 맞추기 실패: userId={}, error={}", user.getId(), e.getMessage());
    }
  }

  // 마지막 로그인 시각 기록(실패해도 발급한 토큰은 그대로)
  private void recordLastLoginQuietly(User user) {
    try {
      userRepository.updateLastLoginAt(user.getId(), LocalDateTime.now(clock));
    } catch (RuntimeException e) {
      log.warn("마지막 로그인 시각 기록 실패: userId={}, error={}", user.getId(), e.getMessage());
    }
  }

  // Keycloak 에서 방금 받은 토큰 주인의 마지막 로그인 시각 기록(프로필이 아직 없으면 넘어감)
  private void recordLastLoginQuietly(TokenResponseDto token) {
    try {
      String keycloakId = JWTParser.parse(token.accessToken()).getJWTClaimsSet().getSubject();
      userRepository.findByKeycloakId(keycloakId).ifPresent(this::recordLastLoginQuietly);
    } catch (ParseException | RuntimeException e) {
      log.warn("구글 로그인의 마지막 로그인 시각 기록 실패: {}", e.getMessage());
    }
  }

  @Override
  public TokenResponseDto refreshToken(String refreshToken) {
    return keycloakService.refreshToken(refreshToken);
  }

  @Override
  public void logout(String refreshToken) {
    keycloakService.logout(refreshToken);
  }

  @Override
  public TokenResponseDto exchangeGoogleCode(String code, String codeVerifier, String redirectUri) {
    TokenResponseDto token = keycloakService.exchangePkceCode(code, codeVerifier, redirectUri);
    recordLastLoginQuietly(token);
    return token;
  }
}
