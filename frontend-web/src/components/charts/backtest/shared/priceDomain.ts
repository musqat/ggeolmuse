// 축 끝을 맞추는 자리(폭 4 부터는 1, 좁으면 폭의 앞자리보다 한 자리 아래)
const stepOf = (width: number) => (width >= 4 || width <= 0 ? 1 : 10 ** (Math.floor(Math.log10(width)) - 1));

// 나눗셈에서 생긴 끝자리 오차 없는 배수
const multiple = (count: number, step: number) => Number((count * step).toPrecision(12));

// 주가 축 범위(값 차이의 10% 여백, 차이가 없으면 값의 5%, 아래 끝은 0 에서 자름, 값이 없으면 0 ~ 100)
export const priceDomain = (prices: number[]): [number, number] => {
  if (prices.length === 0) return [0, 100];
  const min = Math.min(...prices);
  const max = Math.max(...prices);
  const margin = max > min ? (max - min) * 0.1 : max * 0.05;
  const step = stepOf(max - min + 2 * margin);
  const count = (value: number) => Number((value / step).toPrecision(12));
  return [Math.max(0, multiple(Math.floor(count(min - margin)), step)), multiple(Math.ceil(count(max + margin)), step)];
};
