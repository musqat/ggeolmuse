import React, { useState } from 'react';
import { useAuth } from '../../hooks/useAuth';
import { getApiErrorMessage } from '../../utils/apiError';
import { isEmailNotVerified, loginErrorMessage } from '../../utils/authErrors';
import { Modal } from '../common/Modal';
import {
  AuthTextField,
  FormError,
  GoogleButton,
  LegalLinks,
  OrDivider,
  PasswordField,
  SubmitButton,
  SwitchPrompt,
} from './AuthModalParts';

interface LoginModalProps {
  onClose: () => void;
  onSwitchToSignup: () => void;
  onLogin: (email: string, password: string) =>Promise<void>;
}

const LoginModal: React.FC<LoginModalProps> = ({ onClose, onSwitchToSignup, onLogin }) => {
  const { forgotPassword, resendVerificationEmail } = useAuth();
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [isLoading, setIsLoading] = useState(false);
  const [error, setError] = useState('');
  const [showForgotPassword, setShowForgotPassword] = useState(false);
  const [forgotPasswordSuccess, setForgotPasswordSuccess] = useState(false);
  // 인증 전 계정으로 막힌 로그인 뒤의 인증 메일 다시 받기
  const [unverified, setUnverified] = useState(false);
  const [resend, setResend] = useState<'idle' | 'sending' | 'sent'>('idle');

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setIsLoading(true);
    setError('');

    try {
      await onLogin(email, password);
      onClose();
    } catch (err: unknown) {
      setError(loginErrorMessage(err));
      setUnverified(isEmailNotVerified(err));
      setResend('idle');
    } finally {
      setIsLoading(false);
    }
  };

  const handleResendVerification = async () => {
    setResend('sending');
    try {
      await resendVerificationEmail(email);
      setResend('sent');
    } catch (err: unknown) {
      setResend('idle');
      setError(getApiErrorMessage(err, '인증 메일을 다시 보내지 못했습니다.'));
    }
  };

  const handleLoginEmailChange = (value: string) => {
    setEmail(value);
    setUnverified(false);
  };

  const handleForgotPassword = async (e: React.FormEvent) => {
    e.preventDefault();
    setIsLoading(true);
    setError('');

    try {
      await forgotPassword(email);
      setForgotPasswordSuccess(true);
    } catch (err: unknown) {
      const errorMessage = getApiErrorMessage(err, '비밀번호 재설정 이메일 발송에 실패했습니다.');
      setError(errorMessage);
    } finally {
      setIsLoading(false);
    }
  };

  const handleBackToLogin = () => {
    setShowForgotPassword(false);
    setForgotPasswordSuccess(false);
    setError('');
    setEmail('');
  };

  return (
    <Modal isOpen onClose={onClose} title={showForgotPassword ? '비밀번호 찾기' : '로그인'}>
      {showForgotPassword ? (
        // 비밀번호 찾기 모드
        forgotPasswordSuccess ? (
          // 성공 메시지
          <div className="text-center py-8">
            <h3 className="text-lg font-semibold text-tx-1 mb-2">요청을 접수했습니다</h3>
            <p className="text-sm text-tx-2 mb-6">
              가입된 이메일이면 비밀번호 재설정 링크를 보냈습니다.<br />
              메일이 오지 않으면 주소를 확인해주세요.
            </p>
            <button
              onClick={handleBackToLogin}
              className="w-full bg-brand text-brand-ink py-2 px-4 rounded-md hover:bg-brand-dark transition-colors"
            >
              로그인으로 돌아가기
            </button>
          </div>
        ) : (
          // 비밀번호 찾기 폼
          <>
            <p className="text-sm text-tx-2 mb-4">
              가입하신 이메일 주소를 입력하시면 비밀번호 재설정 링크를 보내드립니다.
            </p>
            <form onSubmit={handleForgotPassword} className="space-y-4">
              <AuthTextField id="email" label="이메일" type="email" value={email} onChange={setEmail} placeholder="your@email.com" autoComplete="username" />
              <FormError message={error} />
              <SubmitButton loading={isLoading} loadingText="발송 중...">재설정 이메일 보내기</SubmitButton>
              <button
                type="button"
                onClick={handleBackToLogin}
                className="w-full text-tx-2 hover:text-tx-1 text-sm transition-colors"
              >
                로그인으로 돌아가기
              </button>
            </form>
          </>
        )
      ) : (
        // 로그인 모드
        <>
          <form onSubmit={handleSubmit} className="space-y-4">
            <AuthTextField id="email" label="이메일" type="email" value={email} onChange={handleLoginEmailChange} placeholder="your@email.com" autoComplete="username" />
            <PasswordField id="password" label="비밀번호" value={password} onChange={setPassword} placeholder="비밀번호를 입력하세요" autoComplete="current-password" />

            {/* 비밀번호 찾기 링크 */}
            <div className="text-right -mt-2">
              <button
                type="button"
                onClick={() => { setShowForgotPassword(true); setError(''); }}
                className="text-sm text-brand hover:text-brand"
              >
                비밀번호를 잊으셨나요?
              </button>
            </div>

            <FormError message={error} />
            {unverified && (resend === 'sent' ? (
              <p role="status" className="text-sm text-tx-2">{email} 로 인증 메일을 다시 보냈습니다.</p>
            ) : (
              <button
                type="button"
                onClick={handleResendVerification}
                disabled={resend === 'sending'}
                className="text-sm text-brand hover:text-brand disabled:opacity-60"
              >
                {resend === 'sending' ? '보내는 중...' : '인증 메일 다시 받기'}
              </button>
            ))}
            <SubmitButton loading={isLoading} loadingText="로그인 중...">로그인</SubmitButton>
          </form>

          <OrDivider />
          <GoogleButton
            label="구글로 로그인"
            loadingLabel="로그인 중..."
            failMessage="Google 로그인에 실패했습니다. 다시 시도해주세요."
            onError={setError}
          />
          <p className="mt-2 text-center text-xs text-tx-3">
            구글로 처음 로그인하면 <LegalLinks />에 동의하고 가입합니다
          </p>
          <SwitchPrompt question="계정이 없으신가요?" action="회원가입" onClick={onSwitchToSignup} />
        </>
      )}
    </Modal>
  );
};

export default LoginModal;
