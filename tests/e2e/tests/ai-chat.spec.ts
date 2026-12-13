import { test, expect, type Page } from '@playwright/test';

// AI 대화 · 추천은 E2E 스택의 가짜 OpenAI(tests/e2e/fake-openai)가 정해진 답을 줌(고정 시세 종목 FQA)

async function openChat(page: Page, start: '주식 검색' | '백테스트 추천') {
  await page.goto('/');
  await page.getByRole('button', { name: 'AI 대화' }).click();
  await page.getByRole('button', { name: start }).click();
}

test('종목 대화를 열고 물으면 모델 답과 투자 조언이 아니라는 안내가 나온다', async ({ page }) => {
  await openChat(page, '주식 검색');
  await page.getByRole('textbox', { name: '종목 코드' }).fill('FQA');
  await page.getByRole('button', { name: '보내기' }).click();

  const question = page.getByRole('textbox', { name: '질문' });
  await expect(question).toBeVisible();
  await question.fill('지금까지 흐름은?');
  await page.getByRole('button', { name: '보내기' }).click();

  // 라우터 → 일봉으로 흐름 자료 → 답변 모델까지 지남(자료가 없으면 거절 문구가 나옴)
  await expect(page.getByText(/가짜 모델 답변입니다/)).toBeVisible({ timeout: 30_000 });
  await expect(page.getByText(/투자 조언이 아니며/)).toBeVisible();
});

test('추천 대화가 채운 설정으로 백테스트 화면을 열고 돌리면 수익률이 나온다', async ({ page }) => {
  await openChat(page, '백테스트 추천');
  await page.getByRole('textbox', { name: '추천 요청' }).fill('FQA 를 매달 100만 원씩 샀다면?');
  await page.getByRole('button', { name: '보내기' }).click();

  await page.getByRole('button', { name: '이 설정으로 돌려 보기' }).click({ timeout: 30_000 });

  await expect(page).toHaveURL(/\/backtest$/);
  await expect(page.getByText('AI 추천 설정을 불러옴')).toBeVisible();
  await expect(page.getByRole('radio', { name: '적립식', exact: true })).toHaveAttribute('aria-checked', 'true');

  await page.getByTestId('backtest-run').click();
  await expect(page.getByTestId('backtest-return-rate')).toHaveText(/^[+-]?\d+\.\d{2}%$/, { timeout: 60_000 });
});
