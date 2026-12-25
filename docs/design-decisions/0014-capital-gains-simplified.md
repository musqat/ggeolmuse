# 설계 결정 0014 — 백테스트 양도세는 산 날 · 결제일 환율과 이동평균 원가로 센다

기록 2026-12-04 · 상태 채택

## 일반적인 방식

해외 주식 양도세 신고는 산 거래 · 판 거래를 각각 결제일 환율로 원화로 바꾼다. 판 몫의 원가는 신고 방식에 따라 먼저 산 주식부터 판
것으로 보는 선입선출로 계산하기도 한다. 귀속 연도는 판 거래의 결제일이 속한 해다.

![양도세 원화 계산 — 일반적인 방식과 이 프로젝트](images/0014-capital-gains-simplified.svg)

## 이 프로젝트

- 산 거래의 원가는 산 날 환율로 넣은 원화다. 판 돈은 결제일 환율로 바꾸고, 기간 안에 결제일 환율이 없으면 판 날 환율로 바꾼다.
  연말 정리로 판 돈은 판 날 환율로 바꾼다
- 수동 환율을 넣은 기간 끝 매도는 평가일 환율로 바꾼다. 산 날 환율이 없으면 앞 날짜의 가장 늦은 환율, 그것도 없으면
  기본 환율로 계산하고 응답에 그 날짜를 남긴다
- 판 몫의 원가는 이동평균이다. 종목마다 주식 수와 원화 원가 둘만 쌓고, 팔 때 판 수량 비율만큼 원가를 덜어 낸다. 익절 · 손절의
  기준인 평균 단가와 같은 값이다
- 귀속 연도와 연말 정리 날은 결제일로 센다. 체결일 뒤 미국 거래일 수는 시기마다 다르다(2024-05-28 부터 1, 2017-09-05 부터 2,
  1995-06-07 부터 3, 그 전 5). 미국 휴장 · 한국 연말 휴장 · 1월 1일은 건너뛴다

## 이유

- 산 거래까지 결제일 환율로 바꾸면 넣은 원화와 원가가 달라져 투자금 합계와 양도세 원가를 따로 보여야 한다. 체결일과 결제일은
  하루 이틀 차이라 원화 금액 차이가 작다
- 연말 정리는 팔 수량을 판 날 환율로 정한다. 결제일 환율로 세면 채운 공제가 연 공제와 어긋난다
- 이동평균은 보유마다 값 둘이면 된다. 선입선출은 매수 묶음마다 남은 수량과 원가를 들고 다녀야 하고, 배당 재투자 · 연말 정리 · 납부용
  매도가 묶음을 쪼갠다
- 귀속 연도만은 결제일로 센다. 연말 마지막 며칠의 매도가 어느 해 공제를 채우는지에 따라 연말 정리 결과가 달라진다

## 트레이드오프

- 환율이 크게 움직인 날 가까이 사거나 연말 정리한 거래는 신고 기준과 원화 이익이 다르다
- 같은 종목을 여러 번 나눠 사고 일부만 판 기간은 선입선출로 계산하는 신고와 세액이 다를 수 있다. 보유를 모두 같은 해에 팔면 그해 이익은 같다
- 결과는 공제 · 세율 · 납부 시점을 보여 주는 어림값이고 신고 금액이 아니다

## 일반적인 방식으로 바꿀 때

- 결과를 신고 참고 자료로 내보내는 기능을 둘 때 — 산 거래에도 결제일 환율을 받고, 원가 계산법을 요청에서 고르게 한다

## 코드

- 원화 이익 · 이동평균 원가: [CapitalGainsTaxCalculator.java](../../backend/backtest-service/src/main/java/com/muscat/backtest/domain/calculation/CapitalGainsTaxCalculator.java)
- 결제일: [Settlement.java](../../backend/backtest-service/src/main/java/com/muscat/backtest/common/util/Settlement.java) ·
  [UsMarketHolidays.java](../../backend/backtest-service/src/main/java/com/muscat/backtest/common/util/UsMarketHolidays.java)
- 기간 끝 매도 환율: [PeriodEndSale.java](../../backend/backtest-service/src/main/java/com/muscat/backtest/domain/engine/PeriodEndSale.java)
- 연말 정리 날: [YearEndHarvest.java](../../backend/backtest-service/src/main/java/com/muscat/backtest/domain/engine/YearEndHarvest.java)
- 환율 없는 날: [BacktestDataLookups.java](../../backend/backtest-service/src/main/java/com/muscat/backtest/domain/service/support/BacktestDataLookups.java)
