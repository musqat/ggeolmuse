import React, { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { closingNotice } from '../../utils/closingNotice';

// 모든 화면 아래의 모의투자 고지 · 운영 시간 · 약관 링크와 종료 예고
const SiteFooter: React.FC<{ now?: Date }> = ({ now }) => {
  const [current, setCurrent] = useState(() => now ?? new Date());

  useEffect(() => {
    if (now) return;
    const timer = setInterval(() => setCurrent(new Date()), 30_000);
    return () => clearInterval(timer);
  }, [now]);

  const notice = closingNotice(now ?? current);

  return (
    <footer className="mt-12 border-t border-line px-4 py-6 text-xs text-tx-2">
      {notice && (
        <p role="status" className="mb-3 rounded-md bg-warning/10 px-3 py-2 text-center text-sm text-warning">
          {notice}
        </p>
      )}
      <div className="mx-auto flex max-w-7xl flex-wrap items-center justify-between gap-2">
        <p>실제 돈이 오가지 않는 모의투자 서비스입니다 · 평일 07:30 ~ 19:00(KST)에만 열려 있습니다</p>
        <nav className="flex gap-4">
          <Link to="/terms" className="hover:text-tx-1">이용약관</Link>
          <Link to="/privacy" className="hover:text-tx-1">개인정보 처리방침</Link>
        </nav>
      </div>
    </footer>
  );
};

export default SiteFooter;
