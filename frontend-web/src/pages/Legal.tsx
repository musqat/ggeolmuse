import React from 'react';

// 약관 · 처리방침 화면의 제목과 절
const Section: React.FC<{ title: string; children: React.ReactNode }> = ({ title, children }) => (
  <section className="mb-6">
    <h2 className="text-lg font-semibold text-tx-1 mb-2">{title}</h2>
    <div className="space-y-1 text-sm text-tx-2 leading-relaxed">{children}</div>
  </section>
);

const Page: React.FC<{ title: string; children: React.ReactNode }> = ({ title, children }) => (
  <div className="max-w-3xl mx-auto px-4 py-10">
    <h1 className="text-2xl font-bold text-tx-1 mb-6">{title}</h1>
    {children}
  </div>
);

export const Terms: React.FC = () => (
  <Page title="이용약관">
    <Section title="서비스">
      <p>개인이 만든 학습용 모의투자 서비스입니다. 가상 원화 · 달러로만 거래하고 실제 주문 · 입출금은 없습니다.</p>
    </Section>
    <Section title="시세와 결과">
      <p>시세는 공개 자료를 평일 아침에 받은 값이라 늦거나 틀릴 수 있습니다. 모의 매매 · 백테스트 결과는 투자 권유가 아닙니다.</p>
    </Section>
    <Section title="운영">
      <p>평일 07:30 ~ 19:00(KST)에만 열려 있습니다. 운영자가 데이터를 초기화하거나 서비스를 닫을 수 있습니다.</p>
    </Section>
    <Section title="이용 제한">
      <p>남의 계정을 쓰거나 서비스에 부담을 주는 자동 요청을 보내면 이용을 막을 수 있습니다.</p>
    </Section>
  </Page>
);

export const Privacy: React.FC = () => (
  <Page title="개인정보 처리방침">
    <Section title="모으는 항목">
      <p>가입 때 이메일 · 닉네임 · 비밀번호(해시로만 저장), 구글 로그인이면 구글이 주는 이메일 · 이름을 받습니다.</p>
      <p>모의 계좌 · 체결 · 백테스트 기록과 접속 로그(IP · 요청 경로 · 시각)가 남습니다.</p>
    </Section>
    <Section title="쓰는 곳">
      <p>로그인, 이메일 인증 · 비밀번호 재설정 메일, 서비스 운영과 오류 확인에만 씁니다.</p>
    </Section>
    <Section title="보관 기간">
      <p>탈퇴하면 계정과 계좌 · 체결 · 백테스트 기록을 지웁니다. 접속 로그는 7일, 요청 추적은 하루 뒤 지워집니다.</p>
    </Section>
    <Section title="맡기는 곳">
      <p>서버 · DB 는 AWS 서울 리전, 접속 경로는 Cloudflare, 메일 발송은 Gmail SMTP 를 씁니다.</p>
    </Section>
    <Section title="문의 · 삭제 요청">
      <p>계정 화면에서 바로 탈퇴할 수 있고, 그 밖의 요청은 저장소의 이슈로 남겨 주세요.</p>
    </Section>
  </Page>
);
