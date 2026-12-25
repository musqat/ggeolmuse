package com.muscat.user.domain.user.controller;

import com.muscat.commonlib.constants.CommonConstants;
import com.muscat.user.common.enums.type.UserRole;
import com.muscat.user.common.validation.ValidNickname;
import com.muscat.user.common.validation.ValidPassword;
import com.muscat.user.domain.account.entity.Account;
import com.muscat.user.domain.account.entity.DividendSettlement;
import com.muscat.user.domain.account.service.AccountLedgerService;
import com.muscat.user.domain.account.service.AccountService;
import com.muscat.user.domain.user.entity.User;
import com.muscat.user.domain.user.service.UserAdminService;
import com.muscat.user.domain.user.service.UserEmailService;
import com.muscat.user.domain.user.service.UserService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

// 관리자용 사용자 관리 API(목록 · 역할 변경 · 계좌 조회)
@Slf4j
@RestController
@RequestMapping("/api/admin/users")
@RequiredArgsConstructor
@Validated
public class AdminUserController {

  // 배당 정산 페이지 크기 상한
  private static final int MAX_SETTLEMENT_PAGE_SIZE = 500;

  private final UserService userService;
  private final UserAdminService userAdminService;
  private final UserEmailService userEmailService;
  private final AccountService accountService;
  private final AccountLedgerService accountLedgerService;

  // 전체 사용자 목록 조회 (페이징)
  @GetMapping
  public ResponseEntity<Page<UserSummary>> getAllUsers(
    @RequestParam(defaultValue = "0") @Min(0) int page,
    @RequestParam(defaultValue = "20") @Min(1) @Max(CommonConstants.MAX_PAGE_SIZE) int size,
    @RequestParam(defaultValue = "createdAt,desc") String[] sort) {

    log.info("전체 사용자 목록 조회: page={}, size={}", page, size);

    // Sort 파라미터 파싱
    Sort.Direction direction = sort.length > 1 && "asc".equalsIgnoreCase(sort[1])
      ? Sort.Direction.ASC
      : Sort.Direction.DESC;
    String property = sort[0];

    Pageable pageable = PageRequest.of(page, size, Sort.by(direction, property));
    Page<User> users = userAdminService.getAllUsers(pageable);

    Page<UserSummary> userSummaries = users.map(UserSummary::from);

    return ResponseEntity.ok(userSummaries);
  }

  // 특정 사용자 상세 조회
  @GetMapping("/{userId}")
  public ResponseEntity<UserDetail> getUser(@PathVariable Long userId) {
    log.info("사용자 상세 조회: userId={}", userId);

    User user = userAdminService.findById(userId);
    List<Account> accounts = accountService.findAccountsByUserId(userId);

    UserDetail detail = UserDetail.builder()
      .userId(user.getId())
      .email(user.getEmail())
      .username(user.getNickname())
      .role(user.getRole())
      .enabled(user.isEnabled())
      .emailVerified(user.isEmailVerified())
      .createdAt(user.getCreatedAt())
      .updatedAt(user.getUpdatedAt())
      .lastLoginAt(user.getLastLoginAt())
      .accounts(accounts.stream()
        .map(account -> AccountSummary.builder()
          .accountId(account.getId())
          .accountName(account.getAccountName())
          .balanceKrw(account.getBalanceKrw())
          .balanceUsd(account.getBalanceUsd())
          .createdAt(account.getCreatedAt())
          .build())
        .toList())
      .build();

    return ResponseEntity.ok(detail);
  }

  // 사용자 역할 변경
  @PatchMapping("/{userId}/role")
  public ResponseEntity<UserSummary> updateUserRole(
    @PathVariable Long userId,
    @Valid @RequestBody UpdateRoleRequest request,
    @AuthenticationPrincipal Jwt jwt) {

    log.info("사용자 역할 변경: userId={}, newRole={}", userId, request.getRole());

    User updatedUser = userAdminService.updateUserRole(userId, request.getRole(), jwt.getSubject());

    return ResponseEntity.ok(UserSummary.from(updatedUser));
  }

  // 사용자 활성화/비활성화
  @PatchMapping("/{userId}/enabled")
  public ResponseEntity<UserSummary> updateUserEnabled(
    @PathVariable Long userId,
    @Valid @RequestBody UpdateEnabledRequest request,
    @AuthenticationPrincipal Jwt jwt) {

    log.info("사용자 활성화 상태 변경: userId={}, enabled={}", userId, request.getEnabled());

    User updatedUser = userAdminService.updateUserEnabled(userId, request.getEnabled(), jwt.getSubject());

    return ResponseEntity.ok(UserSummary.from(updatedUser));
  }

  // 계좌 · 종목 · 배당락일마다 지금까지 넣은 배당
  @GetMapping("/dividend-settlements")
  public ResponseEntity<DividendSettlementPage> getDividendSettlements(
    @RequestParam(defaultValue = "0") @Min(0) int page,
    @RequestParam(defaultValue = "500") @Min(1) @Max(MAX_SETTLEMENT_PAGE_SIZE) int size) {
    Page<DividendSettlement> settlements = accountLedgerService.getDividendSettlements(page, size);
    return ResponseEntity.ok(new DividendSettlementPage(
      settlements.map(DividendSettlementResponse::from).getContent(), settlements.isLast()));
  }

  // 사용자 통계 조회
  @GetMapping("/stats")
  public ResponseEntity<UserStats> getUserStats() {
    log.info("사용자 통계 조회");

    long totalUsers = userAdminService.countTotalUsers();
    long activeUsers = userAdminService.countActiveUsers();
    long adminUsers = userAdminService.countAdminUsers();

    UserStats stats = UserStats.builder()
      .totalUsers(totalUsers)
      .activeUsers(activeUsers)
      .adminUsers(adminUsers)
      .inactiveUsers(totalUsers - activeUsers)
      .build();

    return ResponseEntity.ok(stats);
  }

  // 강제 닉네임 변경
  @PatchMapping("/{userId}/nickname")
  public ResponseEntity<UserSummary> updateNickname(
    @PathVariable Long userId,
    @Valid @RequestBody UpdateNicknameRequest request) {

    log.info("Admin이 사용자 닉네임 강제 변경: userId={}, newNickname={}", userId, request.getNickname());

    User updatedUser = userAdminService.adminUpdateNickname(userId, request.getNickname());

    return ResponseEntity.ok(UserSummary.from(updatedUser));
  }

  // 강제 비밀번호 변경
  @PatchMapping("/{userId}/password")
  public ResponseEntity<Void> updatePassword(
    @PathVariable Long userId,
    @Valid @RequestBody UpdatePasswordRequest request) {

    log.info("Admin이 사용자 비밀번호 강제 변경: userId={}", userId);

    userService.adminUpdatePassword(userId, request.getNewPassword());

    return ResponseEntity.ok().build();
  }

  // 이메일 강제 인증
  @PatchMapping("/{userId}/verify-email")
  public ResponseEntity<UserSummary> verifyEmail(@PathVariable Long userId) {
    log.info("Admin이 사용자 이메일 강제 인증: userId={}", userId);

    User updatedUser = userEmailService.adminVerifyEmail(userId);

    return ResponseEntity.ok(UserSummary.from(updatedUser));
  }

  // 강제 탈퇴
  @DeleteMapping("/{userId}")
  public ResponseEntity<Void> deleteUser(@PathVariable Long userId, @AuthenticationPrincipal Jwt jwt) {
    log.info("Admin이 사용자 강제 탈퇴: userId={}", userId);

    userService.adminDeleteUser(userId, jwt.getSubject());

    return ResponseEntity.ok().build();
  }

  @Data
  @Builder
  @NoArgsConstructor
  @AllArgsConstructor
  public static class UserSummary {

    private Long userId;
    private String email;
    private String username;
    private UserRole role;
    private boolean enabled;
    private boolean emailVerified;
    private LocalDateTime createdAt;
    private LocalDateTime lastLoginAt;

    public static UserSummary from(User user) {
      return UserSummary.builder()
        .userId(user.getId())
        .email(user.getEmail())
        .username(user.getNickname())
        .role(user.getRole())
        .enabled(user.isEnabled())
        .emailVerified(user.isEmailVerified())
        .createdAt(user.getCreatedAt())
        .lastLoginAt(user.getLastLoginAt())
        .build();
    }
  }

  @Data
  @Builder
  @NoArgsConstructor
  @AllArgsConstructor
  public static class UserDetail {

    private Long userId;
    private String email;
    private String username;
    private UserRole role;
    private boolean enabled;
    private boolean emailVerified;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private LocalDateTime lastLoginAt;
    private List<AccountSummary> accounts;
  }

  @Data
  @Builder
  @NoArgsConstructor
  @AllArgsConstructor
  public static class AccountSummary {

    private Long accountId;
    private String accountName;
    private BigDecimal balanceKrw;
    private BigDecimal balanceUsd;
    private LocalDateTime createdAt;
  }

  @Data
  @NoArgsConstructor
  @AllArgsConstructor
  public static class UpdateRoleRequest {

    @NotNull
    private UserRole role;
  }

  @Data
  @NoArgsConstructor
  @AllArgsConstructor
  public static class UpdateEnabledRequest {

    @NotNull
    private Boolean enabled;
  }

  @Data
  @NoArgsConstructor
  @AllArgsConstructor
  public static class UpdateNicknameRequest {

    @NotNull(message = "닉네임은 필수입니다")
    @ValidNickname
    private String nickname;
  }

  @Data
  @NoArgsConstructor
  @AllArgsConstructor
  public static class UpdatePasswordRequest {

    @ValidPassword
    private String newPassword;
  }

  @Data
  @Builder
  @NoArgsConstructor
  @AllArgsConstructor
  public static class UserStats {

    private long totalUsers;
    private long activeUsers;
    private long inactiveUsers;
    private long adminUsers;
  }

  public record DividendSettlementResponse(Long accountId, String symbol, LocalDate exDate, BigDecimal amount) {

    static DividendSettlementResponse from(DividendSettlement settlement) {
      return new DividendSettlementResponse(settlement.getAccountId(), settlement.getSymbol(),
        settlement.getExDate(), settlement.getAmount());
    }
  }

  public record DividendSettlementPage(List<DividendSettlementResponse> content, boolean last) {
  }
}
