/**
 * 가격 관련 유틸리티 함수
 */

import { formatUsdPrice } from './format';

export type PriceType = 'open' | 'high' | 'low' | 'close' | 'limit';

export interface OHLCData {
  open: number;
  high: number;
  low: number;
  close: number;
}

// 주문 유형에 따른 체결 가격
export function calculateExecutionPrice(
  priceType: PriceType,
  ohlcData: OHLCData | null,
  limitPrice?: number
): number {
  if (!ohlcData) return 0;

  switch (priceType) {
    case 'open': return ohlcData.open;
    case 'high': return ohlcData.high;
    case 'low': return ohlcData.low;
    case 'close': return ohlcData.close;
    case 'limit': return limitPrice || 0;
    default: return ohlcData.close;
  }
}

// 가격이 저가 ~ 고가 안이고 소수 6자리 이하인지 검사
export function validatePriceRange(
  price: number,
  ohlcData: OHLCData | null
): { isValid: boolean; message?: string } {
  if (!ohlcData) {
    return {
      isValid: false,
      message: '날짜를 먼저 선택해주세요.',
    };
  }

  const { high, low } = ohlcData;

  if (price < low || price > high) {
    return {
      isValid: false,
      message: `가격이 범위를 벗어났습니다.\n선택 가능 범위: ${formatUsdPrice(low)} ~ ${formatUsdPrice(high)}\n입력한 가격: ${formatUsdPrice(price)}`,
    };
  }

  if (Number(price.toFixed(6)) !== price) {
    return {
      isValid: false,
      message: '지정가는 소수 6자리까지 넣을 수 있습니다.',
    };
  }

  return { isValid: true };
}

export type BackendPriceType = 'OPEN' | 'HIGH' | 'LOW' | 'CLOSE' | 'MANUAL';

// 화면 가격 유형을 서버 값으로(지정가는 MANUAL)
export function toBackendPriceType(priceType: PriceType): BackendPriceType {
  return priceType === 'limit' ? 'MANUAL' : (priceType.toUpperCase() as BackendPriceType);
}
