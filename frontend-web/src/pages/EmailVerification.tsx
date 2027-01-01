import React, { useEffect, useRef, useState } from 'react';
import { Link, Navigate, useSearchParams } from 'react-router-dom';
import { authApi } from '../services/api';
import { useAuth } from '../hooks/useAuth';
import { useAuthModal } from '../hooks/useAuthModal';
import { getApiErrorMessage } from '../utils/apiError';

type Status = 'pending' | 'done' | 'failed';

const BUTTON_CLASS = 'px-5 py-2.5 rounded-md bg-brand text-brand-ink font-medium hover:bg-brand-dark';

// 메일 링크의 토큰으로 이메일 인증 결과를 보이는 화면
const EmailVerification: React.FC = () => {
  const [searchParams] = useSearchParams();
  const { isAuthenticated } = useAuth();
  const { openLogin } = useAuthModal();
  const token = searchParams.get('token');
  const [status, setStatus] = useState<Status>('pending');
  const [message, setMessage] = useState('');
  // 이 화면의 로그인 단추를 눌렀는지
  const [loginOpened, setLoginOpened] = useState(false);
  // 개발 모드의 두 번 실행에도 토큰은 한 번만 씀
  const sent = useRef(false);

  useEffect(() => {
    if (!token || sent.current) return;
    sent.current = true;
    authApi
      .verifyEmail(token)
      .then(() => setStatus('done'))
      .catch((error: unknown) => {
        setMessage(getApiErrorMessage(error, '인증 링크를 다시 확인해 주세요'));
        setStatus('failed');
      });
  }, [token]);

  // 토큰이 없거나 결과를 보고 여기서 로그인했으면 홈으로(로그인한 채 열었으면 결과를 보임)
  if (!token || (isAuthenticated && loginOpened)) {
    return <Navigate to="/" replace />;
  }

  const nextButton = isAuthenticated ? (
    <Link to="/" className={`inline-block ${BUTTON_CLASS}`}>홈으로</Link>
  ) : (
    <button
      type="button"
      onClick={() => {
        setLoginOpened(true);
        openLogin();
      }}
      className={BUTTON_CLASS}
    >
      로그인
    </button>
  );

  return (
    <div className="max-w-md mx-auto px-4 py-16 text-center">
      {status === 'pending' && <p className="text-tx-2">이메일을 인증하는 중입니다</p>}
      {status === 'done' && (
        <>
          <h1 className="text-2xl font-bold text-tx-1 mb-3">이메일 인증이 끝났습니다</h1>
          <p className="text-tx-2 mb-6">
            {isAuthenticated ? '계좌에서' : '로그인한 뒤 계좌에서'} 원화를 달러로 환전하면 모의 매매를 시작할 수 있습니다.
          </p>
          {nextButton}
        </>
      )}
      {status === 'failed' && (
        <>
          <h1 className="text-2xl font-bold text-tx-1 mb-3">인증하지 못했습니다</h1>
          <p className="text-danger mb-2">{message}</p>
          <p className="text-tx-2 mb-6">{isAuthenticated ? '지금 로그인한 상태입니다.' : '이미 인증했다면 바로 로그인할 수 있습니다.'}</p>
          {nextButton}
        </>
      )}
    </div>
  );
};

export default EmailVerification;
