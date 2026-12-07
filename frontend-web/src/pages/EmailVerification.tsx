import React, { useEffect, useRef, useState } from 'react';
import { Navigate, useSearchParams } from 'react-router-dom';
import { authApi } from '../services/api';
import { useAuthModal } from '../hooks/useAuthModal';
import { getApiErrorMessage } from '../utils/apiError';

type Status = 'pending' | 'done' | 'failed';

// 메일 링크의 토큰으로 이메일 인증 결과를 보이는 화면
const EmailVerification: React.FC = () => {
  const [searchParams] = useSearchParams();
  const { openLogin } = useAuthModal();
  const token = searchParams.get('token');
  const [status, setStatus] = useState<Status>('pending');
  const [message, setMessage] = useState('');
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

  if (!token) {
    return <Navigate to="/" replace />;
  }

  return (
    <div className="max-w-md mx-auto px-4 py-16 text-center">
      {status === 'pending' && <p className="text-tx-2">이메일을 인증하는 중입니다</p>}
      {status === 'done' && (
        <>
          <h1 className="text-2xl font-bold text-tx-1 mb-3">이메일 인증이 끝났습니다</h1>
          <p className="text-tx-2 mb-6">로그인하면 기본 계좌로 바로 모의 매매를 할 수 있습니다.</p>
          <button
            type="button"
            onClick={openLogin}
            className="px-5 py-2.5 rounded-md bg-brand text-brand-ink font-medium hover:bg-brand-dark"
          >
            로그인
          </button>
        </>
      )}
      {status === 'failed' && (
        <>
          <h1 className="text-2xl font-bold text-tx-1 mb-3">인증하지 못했습니다</h1>
          <p className="text-danger">{message}</p>
        </>
      )}
    </div>
  );
};

export default EmailVerification;
