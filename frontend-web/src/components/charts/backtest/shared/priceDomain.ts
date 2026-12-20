// 주가 축 범위(값 차이의 10% 여백, 차이가 없으면 값의 5%, 아래 끝은 0 에서 자름, 값이 없으면 0 ~ 100)
export const priceDomain = (prices: number[]): [number, number] => {
  if (prices.length === 0) return [0, 100];
  const min = Math.min(...prices);
  const max = Math.max(...prices);
  const margin = max > min ? (max - min) * 0.1 : max * 0.05;
  return [Math.max(0, Math.floor(min - margin)), Math.ceil(max + margin)];
};
