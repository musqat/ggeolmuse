import { test, expect } from '@playwright/test';

// 관리자 종목 화면의 목록 탭 · 비활성 사유 칸 · 정비 칸(시드 관리자로 로그인한 상태)

test('관리자 종목 화면은 상장폐지 · 제외 탭에서만 사유 칸을 보이고 두 정비 칸이 있다', async ({ page }) => {
  await page.goto('/admin/market');

  await expect(page.getByRole('heading', { name: '분할 미반영 종목 정비' })).toBeVisible({ timeout: 20_000 });
  await expect(page.getByRole('heading', { name: '일봉 빈 구간 종목 정비' })).toBeVisible();
  await expect(page.getByRole('heading', { name: '등록된 심볼 목록' })).toBeVisible();
  await expect(page.getByRole('columnheader', { name: '사유' })).toHaveCount(0);

  await page.getByRole('button', { name: '상장폐지', exact: true }).click();
  await expect(page.getByRole('heading', { name: '상장폐지 심볼 목록' })).toBeVisible();
  await expect(page.getByRole('columnheader', { name: '사유' })).toBeVisible();

  await page.getByRole('button', { name: '제외(이름 규칙 · 거래량 적음)' }).click();
  await expect(page.getByRole('heading', { name: '제외 심볼 목록' })).toBeVisible();
  await expect(page.getByRole('columnheader', { name: '사유' })).toBeVisible();
});

test('일봉 빈 구간 찾기는 백그라운드 탐색을 돌려 지난 찾기 결과를 보인다', async ({ page }) => {
  await page.goto('/admin/market');
  const gap = page.locator('div.bg-surface', { has: page.getByRole('heading', { name: '일봉 빈 구간 종목 정비' }) });
  await expect(gap).toBeVisible({ timeout: 20_000 });

  await gap.getByRole('button', { name: '찾기' }).click();

  // 결과는 5초마다 받음
  await expect(gap.getByText(/지난 찾기 · \d{4}-\d{2}-\d{2} 이후 \d+개/)).toBeVisible({ timeout: 30_000 });
});
