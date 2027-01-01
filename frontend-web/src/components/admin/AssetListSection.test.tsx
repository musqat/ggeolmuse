import { describe, it, expect, vi } from 'vitest'
import { useState, type ComponentProps } from 'react'
import { fireEvent, cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import AssetListSection from './AssetListSection'

const ASSETS = [
  { symbol: 'AAPL', name: 'Apple Inc.', country: 'US', currency: 'USD', assetType: 'STOCK', currentPrice: 190.5, marketCap: 3e12, latestDataDate: '2026-10-23' },
  { symbol: 'SPY', name: 'SPDR S&P 500', country: 'US', currency: 'USD', assetType: 'ETF', currentPrice: 580, latestDataDate: '2026-10-23' },
]

type Props = ComponentProps<typeof AssetListSection>

function propsOf(over: Partial<Props> = {}): Props {
  return {
    assets: ASSETS, loading: false, listStatus: 'LISTED',
    onRefresh: vi.fn(), onDelete: vi.fn(), onRestore: vi.fn(), onListStatusChange: vi.fn(), onBulkDelete: vi.fn(), onBulkRestore: vi.fn(),
    onUpdatePrice: vi.fn(), onUpdateMarketCap: vi.fn(), onUpdateName: vi.fn().mockResolvedValue(true),
    onUpdateAllPrices: vi.fn(), onUpdateAllMarketCaps: vi.fn(), onCollectNewSymbols: vi.fn(),
    currentPage: 0, pageSize: 20, totalPages: 3, totalElements: 50, sortBy: 'marketCap', sortDirection: 'desc',
    onPageChange: vi.fn(), onPageSizeChange: vi.fn(), onSortChange: vi.fn(),
    selected: new Set<string>(), onToggleOne: vi.fn(), onToggleAll: vi.fn(),
    ...over,
  }
}

function renderList(over: Partial<Props> = {}) {
  const props = propsOf(over)
  render(<AssetListSection {...props} />)
  return props
}

// 정렬 상태를 들고 있는 관리자 화면
function SortableList() {
  const [sort, setSort] = useState<{ by: string; direction: 'asc' | 'desc' }>({ by: 'marketCap', direction: 'desc' })
  return (
    <AssetListSection
      {...propsOf()}
      sortBy={sort.by}
      sortDirection={sort.direction}
      onSortChange={(by, direction) => setSort({ by, direction })}
    />
  )
}

const rowOf = (symbol: string) => within(screen.getByText(symbol).closest('tr')!)
const sortButton = (name: string) => within(screen.getByRole('columnheader', { name })).getByRole('button')

describe('AssetListSection', () => {
  it('상장 목록은 가격 · 시총 · 삭제를 그 종목으로 부른다', async () => {
    const user = userEvent.setup()
    const props = renderList()

    await user.click(rowOf('AAPL').getByRole('button', { name: '가격' }))
    await user.click(rowOf('AAPL').getByRole('button', { name: '시총' }))
    await user.click(rowOf('AAPL').getByRole('button', { name: '삭제' }))

    expect(props.onUpdatePrice).toHaveBeenCalledWith('AAPL')
    expect(props.onUpdateMarketCap).toHaveBeenCalledWith('AAPL')
    expect(props.onDelete).toHaveBeenCalledWith('AAPL')
  })

  it('가격 · 시총 · 최신 데이터 날짜가 없으면 같은 빈 값 글자', () => {
    renderList({ assets: [{ symbol: 'NEW', name: 'New Co', country: 'US', currency: 'USD', assetType: 'STOCK' }] as never })

    expect(rowOf('NEW').getAllByText('-')).toHaveLength(3)
  })

  it.each(['DELISTED', 'EXCLUDED'] as const)('%s 탭은 삭제 대신 복구를 부른다', async (listStatus) => {
    const user = userEvent.setup()
    const props = renderList({ listStatus })

    expect(rowOf('AAPL').queryByRole('button', { name: '삭제' })).toBeNull()
    await user.click(rowOf('AAPL').getByRole('button', { name: '복구' }))

    expect(props.onRestore).toHaveBeenCalledWith('AAPL')
  })

  it('상장폐지 · 제외 탭은 비활성 사유 칸을 보이고, 상장 탭에는 그 칸이 없다', () => {
    const reasons = [
      { ...ASSETS[0], symbol: 'GONE', inactiveReason: 'DELISTED' as const },
      { ...ASSETS[0], symbol: 'COLA', inactiveReason: 'NO_CANDLES' as const },
      { ...ASSETS[0], symbol: 'GAPS', inactiveReason: 'ADMIN_DELETED' as const },
      { ...ASSETS[0], symbol: 'EVOXW', inactiveReason: 'NAME_RULE' as const },
      { ...ASSETS[1], symbol: 'THIN', inactiveReason: 'LOW_VOLUME' as const },
      { ...ASSETS[0], symbol: 'OLD' },
    ]
    renderList({ listStatus: 'DELISTED', assets: reasons })

    expect(screen.getByRole('columnheader', { name: '사유' })).toBeInTheDocument()
    expect(rowOf('GONE').getByText('상장폐지')).toBeInTheDocument()
    expect(rowOf('COLA').getByText('시세 끊김')).toBeInTheDocument()
    expect(rowOf('GAPS').getByText('관리자 삭제')).toBeInTheDocument()
    expect(rowOf('EVOXW').getByText('이름 규칙')).toBeInTheDocument()
    expect(rowOf('THIN').getByText('거래량 적음')).toBeInTheDocument()
    expect(rowOf('OLD').getAllByText('-').length).toBeGreaterThan(0)
    cleanup()

    renderList()
    expect(screen.queryByRole('columnheader', { name: '사유' })).toBeNull()
  })

  it('탭은 셋이고 누른 탭을 넘기며 지금 탭만 눌린 상태', async () => {
    const user = userEvent.setup()
    const props = renderList({ listStatus: 'DELISTED' })

    expect(screen.getByRole('heading', { name: '상장폐지 심볼 목록' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '상장폐지' })).toHaveAttribute('aria-pressed', 'true')
    expect(screen.getByRole('button', { name: '상장' })).toHaveAttribute('aria-pressed', 'false')
    await user.click(screen.getByRole('button', { name: '제외(이름 규칙 · 거래량 적음)' }))

    expect(props.onListStatusChange).toHaveBeenCalledWith('EXCLUDED')
  })

  it('고른 것이 있으면 상장 탭은 선택 삭제, 다른 탭은 선택 복구', async () => {
    const user = userEvent.setup()
    const listed = renderList({ selected: new Set(['AAPL']) })
    await user.click(screen.getByRole('button', { name: '선택 삭제 (1)' }))
    expect(listed.onBulkDelete).toHaveBeenCalledWith(['AAPL'])
    cleanup()

    const excluded = renderList({ listStatus: 'EXCLUDED', selected: new Set(['AAPL']) })
    expect(screen.queryByRole('button', { name: /선택 삭제/ })).toBeNull()
    await user.click(screen.getByRole('button', { name: '선택 복구 (1)' }))
    expect(excluded.onBulkRestore).toHaveBeenCalledWith(['AAPL'])
  })

  // 검색은 탭과 상관없이 상장 · 폐지 종목을 함께 돌려줌
  const FOUND = [
    { ...ASSETS[0], active: true },
    { ...ASSETS[0], symbol: 'GONE', active: false, inactiveReason: 'DELISTED' as const },
  ]

  it.each(['LISTED', 'DELISTED'] as const)('검색 결과는 %s 탭에서도 종목마다 상장이면 삭제, 아니면 복구를 보인다', (listStatus) => {
    renderList({ searchMode: true, listStatus, assets: FOUND })

    expect(rowOf('AAPL').getByRole('button', { name: '삭제' })).toBeInTheDocument()
    expect(rowOf('AAPL').queryByRole('button', { name: '복구' })).toBeNull()
    expect(rowOf('GONE').getByRole('button', { name: '복구' })).toBeInTheDocument()
    expect(rowOf('GONE').queryByRole('button', { name: '삭제' })).toBeNull()
    expect(rowOf('GONE').getByText('상장폐지')).toBeInTheDocument()
  })

  it('검색 결과에서 섞어 고르면 상장 종목만 삭제하고 나머지만 복구한다', async () => {
    const user = userEvent.setup()
    const props = renderList({ searchMode: true, assets: FOUND, selected: new Set(['AAPL', 'GONE']) })

    await user.click(screen.getByRole('button', { name: '선택 삭제 (1)' }))
    await user.click(screen.getByRole('button', { name: '선택 복구 (1)' }))

    expect(props.onBulkDelete).toHaveBeenCalledWith(['AAPL'])
    expect(props.onBulkRestore).toHaveBeenCalledWith(['GONE'])
  })

  it('검색 결과가 모두 상장 종목이면 사유 칸이 없다', () => {
    renderList({ searchMode: true, listStatus: 'DELISTED', assets: [FOUND[0]] })

    expect(screen.queryByRole('columnheader', { name: '사유' })).toBeNull()
  })

  it('열 헤더를 누르면 오름차순, 같은 열을 다시 누르면 방향이 바뀐다', async () => {
    const user = userEvent.setup()
    const props = renderList()

    await user.click(sortButton('가격'))
    await user.click(sortButton('시가총액'))

    expect(props.onSortChange).toHaveBeenNthCalledWith(1, 'currentPrice', 'asc')
    expect(props.onSortChange).toHaveBeenNthCalledWith(2, 'marketCap', 'asc')
  })

  it('키보드로 정렬하면 방향을 알리고 그 머리칸 단추에 포커스가 남는다', async () => {
    const user = userEvent.setup()
    render(<SortableList />)
    const price = sortButton('가격')

    price.focus()
    await user.keyboard('{Enter}')

    expect(screen.getByRole('columnheader', { name: '가격' })).toHaveAttribute('aria-sort', 'ascending')
    expect(price).toHaveFocus()
    await user.keyboard(' ')
    expect(screen.getByRole('columnheader', { name: '가격' })).toHaveAttribute('aria-sort', 'descending')
    expect(price).toHaveFocus()
  })

  it('지금 정렬한 열 머리칸만 정렬 방향을 알린다', () => {
    renderList({ sortBy: 'marketCap', sortDirection: 'desc' })

    expect(screen.getByRole('columnheader', { name: '시가총액' })).toHaveAttribute('aria-sort', 'descending')
    expect(screen.getByRole('columnheader', { name: '가격' })).not.toHaveAttribute('aria-sort')
  })

  it('종목이 없으면 표시 범위 없이 전체 0개', () => {
    renderList({ assets: [], totalPages: 0, totalElements: 0 })

    expect(screen.getByText('전체 0개')).toBeInTheDocument()
  })

  it('페이지당 개수 칸은 이름표로 찾을 수 있다', () => {
    renderList()

    expect(screen.getByLabelText('페이지당:')).toHaveValue('20')
  })

  it('전체 고르기는 이 페이지 종목을 넘긴다', async () => {
    const user = userEvent.setup()
    const props = renderList()

    await user.click(screen.getAllByRole('checkbox')[0])

    expect(props.onToggleAll).toHaveBeenCalledWith(['AAPL', 'SPY'])
  })

  it('이름 수정은 Enter 면 저장, Escape 면 취소', async () => {
    const user = userEvent.setup()
    const props = renderList()

    await user.click(rowOf('AAPL').getByRole('button', { name: '이름 수정' }))
    const input = rowOf('AAPL').getByDisplayValue('Apple Inc.')
    await user.clear(input)
    await user.type(input, '애플')
    fireEvent.keyDown(input, { key: 'Enter', isComposing: true })
    expect(props.onUpdateName).not.toHaveBeenCalled()
    await user.keyboard('{Enter}')
    expect(props.onUpdateName).toHaveBeenCalledWith('AAPL', '애플')

    await user.click(rowOf('SPY').getByRole('button', { name: '이름 수정' }))
    await user.type(rowOf('SPY').getByDisplayValue('SPDR S&P 500'), '!{Escape}')
    expect(props.onUpdateName).toHaveBeenCalledTimes(1)
    expect(rowOf('SPY').queryByDisplayValue('SPDR S&P 500!')).toBeNull()
  })

  it('다음 페이지를 누르면 그 페이지를 부른다', async () => {
    const user = userEvent.setup()
    const props = renderList()

    await user.click(screen.getByRole('button', { name: '다음 페이지' }))

    expect(props.onPageChange).toHaveBeenCalledWith(1)
  })
})
