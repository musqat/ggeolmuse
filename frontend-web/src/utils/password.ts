const PASSWORD_RULE = /^(?=.*[A-Za-z])(?=.*\d)(?=.*[^A-Za-z0-9]).{8,}$/;
const MAX_PASSWORD_BYTES = 72;

// 서버와 같은 비밀번호 규칙(영문 · 숫자 · 특수문자 하나 이상, 8자 이상 UTF-8 72바이트까지)
export const isValidPassword = (password: string): boolean =>
  PASSWORD_RULE.test(password) && new TextEncoder().encode(password).length <= MAX_PASSWORD_BYTES;

export const PASSWORD_RULE_MESSAGE = '비밀번호는 8 ~ 72자(한글은 한 글자를 3자로 셈)이고 영문, 숫자, 특수문자를 각각 하나 이상 포함해야 합니다.';

// 입력 칸 안내 문구
export const PASSWORD_HINT = '영문, 숫자, 특수문자 포함 8자 이상';
