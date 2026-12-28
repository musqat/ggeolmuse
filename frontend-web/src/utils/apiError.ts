import { isAxiosError } from 'axios';

// catch 에서 서버 오류 문구 · 코드 꺼내기(ProblemDetail 의 detail · validationErrors · errorCode · traceId)

interface ServerErrorBody {
  detail?: string;
  // 본문 검증 실패의 칸 이름 → 문구
  validationErrors?: Record<string, string>;
  errorCode?: string;
  traceId?: string;
}

const NETWORK_MESSAGE = '서버에 연결하지 못했습니다. 네트워크를 확인하고 다시 시도해 주세요';
const TIMEOUT_MESSAGE = '응답이 늦어 요청을 멈췄습니다. 잠시 뒤 다시 시도해 주세요';
const UNAVAILABLE_MESSAGE = '서비스가 잠시 응답하지 않습니다. 평일 07:30 ~ 19:00(KST)에만 열려 있습니다';

// 문의 코드로 보이는 traceId 앞자리 수
const TRACE_PREFIX = 8;

function bodyOf(error: unknown): ServerErrorBody | undefined {
  if (!isAxiosError<ServerErrorBody>(error)) return undefined;
  const body = error.response?.data;
  return typeof body === 'object' && body !== null ? body : undefined;
}

// 한글로 온 첫 칸 검증 문구, 없으면 detail
const messageOf = (body: ServerErrorBody | undefined): string | undefined =>
  Object.values(body?.validationErrors ?? {}).find((text) => /[가-힣]/.test(text)) || body?.detail || undefined;

/** 서버가 준 메시지(없으면 응답 상태로 정한 한글 안내, 그것도 없으면 fallback), 5xx 는 문의 코드를 붙임 */
export function getApiErrorMessage(error: unknown, fallback: string): string {
  if (isAxiosError<ServerErrorBody>(error)) {
    const status = error.response?.status;
    const message = messageOf(bodyOf(error))
      || (!error.response ? (error.code === 'ECONNABORTED' ? TIMEOUT_MESSAGE : NETWORK_MESSAGE) : undefined)
      || (status === 502 || status === 503 || status === 504 ? UNAVAILABLE_MESSAGE : undefined)
      || fallback;
    const traceId = getApiErrorTraceId(error);
    return status !== undefined && status >= 500 && traceId
      ? `${message} (문의 코드 ${traceId.slice(0, TRACE_PREFIX)})`
      : message;
  }
  if (error instanceof Error) {
    return error.message || fallback;
  }
  return fallback;
}

/** 서버가 준 문구만(없으면 undefined, axios 자체 문구는 안 씀) */
export function getServerMessage(error: unknown): string | undefined {
  return messageOf(bodyOf(error));
}

/** 서버가 준 오류 코드(ProblemDetail 의 errorCode, 없으면 undefined) */
export function getApiErrorCode(error: unknown): string | undefined {
  return bodyOf(error)?.errorCode;
}

/** 서버가 준 traceId(로그 · 트레이스를 찾는 값, 없으면 undefined) */
export function getApiErrorTraceId(error: unknown): string | undefined {
  return bodyOf(error)?.traceId || undefined;
}

/** HTTP 상태 코드(axios 오류가 아니거나 응답이 없으면 undefined) */
export function getApiErrorStatus(error: unknown): number | undefined {
  return isAxiosError(error) ? error.response?.status : undefined;
}

/** 조회 재시도 한 번(4xx 는 다시 물어도 같아 그대로 실패) */
export function retryOnce(failureCount: number, error: unknown): boolean {
  const status = getApiErrorStatus(error);
  return failureCount < 1 && !(status !== undefined && status >= 400 && status < 500);
}
