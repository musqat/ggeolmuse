package com.muscat.user.domain.account.service;

import com.muscat.user.domain.account.dto.request.CreateAccountRequestDto;
import com.muscat.user.domain.account.entity.Account;
import com.muscat.user.domain.user.entity.User;
import java.util.List;

// 계좌 만들기 · 지우기 · 목록
public interface AccountService {

  // 계좌 생성
  Account createAccount(Long userId, CreateAccountRequestDto request);

  // 가입한 사용자의 기본 계좌(초기 원화 · 기본 수수료율 · 슬리피지율, 가입 트랜잭션 안에서 부름)
  Account createDefaultAccount(User user);

  // 사용자의 모든 계좌 조회
  List<Account> getUserAccounts(Long userId);

  // 사용자 ID로 계좌 목록 조회 (관리자용)
  List<Account> findAccountsByUserId(Long userId);

  // 계좌 삭제
  void deleteAccount(Long accountId, Long userId);
}
