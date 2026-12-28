import { describe, it, expect } from 'vitest'
import { AxiosError, AxiosHeaders } from 'axios'
import { getApiErrorCode, getApiErrorMessage, getApiErrorStatus, getApiErrorTraceId, getServerMessage, retryOnce } from './apiError'

/** axios 오류 생성(isAxiosError 가 참이 되게 AxiosError 인스턴스) */
function axiosErrorWith(status: number, data: unknown, message = 'Request failed') {
  const config = { headers: new AxiosHeaders() }
  return new AxiosError(message, 'ERR_BAD_RESPONSE', config, null, {
    status,
    statusText: '',
    headers: {},
    config,
    data,
  })
}

describe('getServerMessage', () => {
  it('서버가 준 detail 만 쓰고 없으면 비운다', () => {
    expect(getServerMessage(axiosErrorWith(409, { detail: '이미 사용 중인 닉네임입니다.' }))).toBe('이미 사용 중인 닉네임입니다.')
    expect(getServerMessage(axiosErrorWith(409, { message: '이미 사용 중인 이메일입니다.' }))).toBeUndefined()
    expect(getServerMessage(axiosErrorWith(409, {}, 'Request failed with status code 409'))).toBeUndefined()
    expect(getServerMessage(new Error('boom'))).toBeUndefined()
  })
})

describe('getApiErrorMessage', () => {
  it('서버가 준 detail 을 쓴다', () => {
    const err = axiosErrorWith(400, { detail: '매수일이 매도일보다 뒤입니다' })
    expect(getApiErrorMessage(err, '기본값')).toBe('매수일이 매도일보다 뒤입니다')
  })

  it('칸 검증에 걸리면 detail 대신 한글로 온 첫 칸의 문구를 쓴다', () => {
    const err = axiosErrorWith(400, { detail: '입력값 검증에 실패했습니다', validationErrors: { amount: '최소 입금액은 1,000원입니다' } })

    expect(getApiErrorMessage(err, '기본값')).toBe('최소 입금액은 1,000원입니다')
    expect(getServerMessage(err)).toBe('최소 입금액은 1,000원입니다')
    for (const validationErrors of [{}, { symbol: 'too long' }]) {
      expect(getApiErrorMessage(axiosErrorWith(400, { detail: '입력값 검증에 실패했습니다', validationErrors }), '기본값'))
        .toBe('입력값 검증에 실패했습니다')
    }
  })

  it('서버 문구가 없으면 axios 의 영어 문구 대신 기본값을 쓴다', () => {
    expect(getApiErrorMessage(axiosErrorWith(400, { message: '이름은 비워둘 수 없습니다' }), '기본값')).toBe('기본값')
    expect(getApiErrorMessage(axiosErrorWith(500, {}, 'Request failed with status code 500'), '기본값')).toBe('기본값')
  })

  it('응답이 없으면(연결 실패 · 시간 초과) 연결 안내를 쓴다', () => {
    const config = { headers: new AxiosHeaders() }
    expect(getApiErrorMessage(new AxiosError('Network Error', 'ERR_NETWORK', config), '기본값'))
      .toBe('서버에 연결하지 못했습니다. 네트워크를 확인하고 다시 시도해 주세요')
    expect(getApiErrorMessage(new AxiosError('timeout of 30000ms exceeded', 'ECONNABORTED', config), '기본값'))
      .toBe('응답이 늦어 요청을 멈췄습니다. 잠시 뒤 다시 시도해 주세요')
  })

  it('502 · 503 · 504 는 운영 시간 안내를 쓴다', () => {
    for (const status of [502, 503, 504]) {
      expect(getApiErrorMessage(axiosErrorWith(status, '<html>bad gateway</html>'), '기본값'))
        .toBe('서비스가 잠시 응답하지 않습니다. 평일 07:30 ~ 19:00(KST)에만 열려 있습니다')
    }
  })

  it('5xx 에 traceId 가 있으면 문구 끝에 문의 코드(앞 8자리)를 붙인다', () => {
    const err = axiosErrorWith(500, { detail: '서비스에 문제가 발생했습니다', traceId: '4bf92f3577b34da6a3ce929d0e0e4736' })
    expect(getApiErrorMessage(err, '기본값')).toBe('서비스에 문제가 발생했습니다 (문의 코드 4bf92f35)')
    expect(getApiErrorMessage(axiosErrorWith(409, { detail: '이미 있음', traceId: 'abc' }), '기본값')).toBe('이미 있음')
  })

  it('axios 오류가 아닌 Error 는 그 message 를 쓴다', () => {
    expect(getApiErrorMessage(new Error('JSON 파싱 실패'), '기본값')).toBe('JSON 파싱 실패')
  })

  it('Error 가 아닌 값으로 실패하면 기본값을 쓴다', () => {
    // catch 는 무엇이든 잡음(문자열이나 undefined 도)
    expect(getApiErrorMessage('그냥 문자열', '기본값')).toBe('기본값')
    expect(getApiErrorMessage(undefined, '기본값')).toBe('기본값')
    expect(getApiErrorMessage(null, '기본값')).toBe('기본값')
  })

  it('message 가 빈 문자열이면 기본값을 쓴다', () => {
    expect(getApiErrorMessage(new Error(''), '기본값')).toBe('기본값')
  })
})

describe('getApiErrorCode', () => {
  it('본문의 errorCode 를 준다', () => {
    expect(getApiErrorCode(axiosErrorWith(404, { errorCode: 'SYMBOL_NOT_FOUND', detail: '없음' }))).toBe('SYMBOL_NOT_FOUND')
  })

  it('errorCode 가 없거나 본문이 객체가 아니면 undefined', () => {
    expect(getApiErrorCode(axiosErrorWith(503, { error: '서비스 사용 불가' }))).toBeUndefined()
    expect(getApiErrorCode(axiosErrorWith(404, { code: 'symbol_not_found' }))).toBeUndefined()
    expect(getApiErrorCode(axiosErrorWith(502, '<html>'))).toBeUndefined()
    expect(getApiErrorCode(new Error('boom'))).toBeUndefined()
  })
})

describe('getApiErrorStatus', () => {
  it('응답이 있으면 상태 코드를 준다', () => {
    expect(getApiErrorStatus(axiosErrorWith(403, {}))).toBe(403)
  })

  it('axios 오류가 아니면 undefined 를 준다', () => {
    // 상태가 없으면 undefined(로그인 화면이 401 · 403 을 갈라 써서 0 같은 값은 오판)
    expect(getApiErrorStatus(new Error('boom'))).toBeUndefined()
    expect(getApiErrorStatus('문자열')).toBeUndefined()
  })
})

describe('retryOnce', () => {
  it('서버 오류 · 연결 실패만 한 번 다시 묻고 4xx 는 바로 실패', () => {
    expect(retryOnce(0, axiosErrorWith(503, {}))).toBe(true)
    expect(retryOnce(0, new Error('끊김'))).toBe(true)
    expect(retryOnce(1, axiosErrorWith(503, {}))).toBe(false)
    expect(retryOnce(0, axiosErrorWith(400, {}))).toBe(false)
  })
})

describe('getApiErrorTraceId', () => {
  it('본문의 traceId 를 주고 없으면 비운다', () => {
    expect(getApiErrorTraceId(axiosErrorWith(500, { traceId: 'abc123' }))).toBe('abc123')
    expect(getApiErrorTraceId(axiosErrorWith(500, 'html'))).toBeUndefined()
    expect(getApiErrorTraceId(new Error('x'))).toBeUndefined()
  })
})
