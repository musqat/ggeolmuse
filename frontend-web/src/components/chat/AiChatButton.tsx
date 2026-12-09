import React from 'react';
import { useLocation, useNavigate } from 'react-router-dom';
import { MessageCircle } from 'lucide-react';
import AiChatModal from './AiChatModal';
import { useAuthModal } from '../../hooks/useAuthModal';
import { useAiChat } from '../../hooks/useAiChat';
import { LAYER } from '@/styles/layers';

// 버튼을 숨길 경로 (admin, 인증 콜백 등) — 모달은 Context라 전역 동작
const HIDDEN_PREFIXES = ['/admin', '/auth/', '/oauth/', '/reset-password', '/unauthorized'];

const AiChatButton: React.FC = () => {
  const { openLogin } = useAuthModal();
  const { openChat, closeChat } = useAiChat();
  const location = useLocation();
  const navigate = useNavigate();

  const hideButton = HIDDEN_PREFIXES.some((p) => location.pathname.startsWith(p));

  return (
    <>
      {/* 떠 있는 버튼(관리자 · 콜백 화면에선 숨김, 창은 항상 마운트) */}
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

      <AiChatModal
        onRequireLogin={() => {
          closeChat();
          openLogin();
        }}
        onRunSettings={(settings) => {
          closeChat();
          navigate('/backtest', { state: { settings, from: 'recommend' } });
        }}
      />
    </>
  );
};

export default AiChatButton;
