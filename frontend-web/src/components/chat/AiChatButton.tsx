import React, { Suspense, lazy, useState } from 'react';
import { useLocation, useNavigate } from 'react-router-dom';
import { MessageCircle } from 'lucide-react';
import { useAuth } from '../../hooks/useAuth';
import { useAuthModal } from '../../hooks/useAuthModal';
import { useAiChat } from '../../hooks/useAiChat';
import { LAYER } from '@/styles/layers';

// 대화 창은 처음 열 때 받음
const AiChatModal = lazy(() => import('./AiChatModal'));

// 버튼을 숨길 경로 (admin, 인증 콜백 등) — 모달은 Context라 전역 동작
const HIDDEN_PREFIXES = ['/admin', '/auth/', '/oauth/', '/reset-password', '/unauthorized'];

const AiChatButton: React.FC = () => {
  const { openLogin } = useAuthModal();
  const { user } = useAuth();
  const { isOpen, openChat, closeChat } = useAiChat();
  // 한 번 연 뒤로는 창을 계속 마운트
  const [opened, setOpened] = useState(isOpen);
  if (isOpen && !opened) setOpened(true);
  const location = useLocation();
  const navigate = useNavigate();

  const hideButton = HIDDEN_PREFIXES.some((p) => location.pathname.startsWith(p));

  return (
    <>
      {/* 떠 있는 버튼(관리자 · 콜백 화면에선 숨김, 창은 처음 연 뒤로 계속 마운트) */}
      {!hideButton && (
        <button
          onClick={() => openChat()}
          aria-label="AI 대화"
          style={{ position: 'fixed', right: '24px', bottom: '24px', zIndex: LAYER.chatButton }}
          className="w-14 h-14 rounded-full bg-brand text-brand-ink shadow-lg flex items-center justify-center hover:bg-brand-dark transition-all"
        >
          <MessageCircle className="w-6 h-6" />
        </button>
      )}

      {opened && (
        <Suspense fallback={null}>
          {/* 사용자가 바뀌면 창을 새로 띄움(앞 사용자의 대화 상태를 버림) */}
          <AiChatModal
            key={user?.id ?? 'guest'}
            onRequireLogin={() => {
              closeChat();
              openLogin();
            }}
            onRunSettings={(settings) => {
              closeChat();
              navigate('/backtest', { state: { settings, from: 'recommend' } });
            }}
          />
        </Suspense>
      )}
    </>
  );
};

export default AiChatButton;
