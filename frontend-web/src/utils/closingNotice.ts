// 한국 시간 평일 저녁 종료 시각(분)과 예고를 띄우기 시작하는 시각(분)
const CLOSE_MINUTE = 19 * 60;
const NOTICE_FROM_MINUTE = 18 * 60 + 30;
const KST_OFFSET_MINUTES = 9 * 60;

/** 평일 18:30 ~ 19:00(KST) 이면 종료까지 남은 분의 예고, 아니면 null */
export function closingNotice(now: Date): string | null {
  const kst = new Date(now.getTime() + KST_OFFSET_MINUTES * 60_000);
  const day = kst.getUTCDay();
  if (day === 0 || day === 6) return null;
  const minute = kst.getUTCHours() * 60 + kst.getUTCMinutes() + kst.getUTCSeconds() / 60;
  if (minute < NOTICE_FROM_MINUTE || minute >= CLOSE_MINUTE) return null;
  return `${Math.ceil(CLOSE_MINUTE - minute)}분 뒤 19:00 에 서비스가 꺼집니다`;
}
