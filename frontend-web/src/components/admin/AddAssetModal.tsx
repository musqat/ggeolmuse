import React, { useState } from 'react';
import { Plus, Search } from 'lucide-react';
import type { CompanyOverview } from '@services/adminApi';
import { Modal } from '@/components/common/Modal';
import { SOLID_BUTTON } from '@/styles/buttons';
import { formatUsd } from '../../utils/format';

interface AddAssetModalProps {
  isOpen: boolean;
  onClose: () => void;
  preview: CompanyOverview | null;
  loading: boolean;
  // 티커로 외부 회사정보 조회 (없으면 에러)
  onPreview: (symbol: string) => void;
  // 추가(끝까지 성공하면 true)
  onAdd: () => Promise<boolean>;
  // 조회 · 추가 실패 문구
  error: string | null;
  // preview 초기화 (모달 닫거나 티커 바꿀 때)
  onResetPreview: () => void;
}

const AddAssetModal: React.FC<AddAssetModalProps> = ({
  isOpen,
  onClose,
  preview,
  loading,
  onPreview,
  onAdd,
  error,
  onResetPreview,
}) => {
  const [ticker, setTicker] = useState('');
  // 이번에 연 뒤 조회 · 추가를 해 봤는지(그 전의 오류는 보이지 않음)
  const [attempted, setAttempted] = useState(false);

  const handleClose = () => {
    setTicker('');
    setAttempted(false);
    onResetPreview();
    onClose();
  };

  const handleLookup = () => {
    const t = ticker.trim().toUpperCase();
    if (!t) return;
    setAttempted(true);
    onPreview(t);
  };

  // 추가에 성공했을 때만 닫음
  const handleAdd = async () => {
    setAttempted(true);
    if (await onAdd()) handleClose();
  };

  return (
    <Modal isOpen={isOpen} onClose={handleClose} title="신규 종목 추가" maxWidth="lg" placement="top" closeOnBackdrop>
      <div className="space-y-4">
        <p className="text-sm text-tx-2">
          스크리너에 아직 없는 종목(신규 상장 등)을 티커로 외부에서 조회해 추가합니다.
        </p>

        {/* 티커 입력 */}
        <div className="flex gap-2">
          <input
            type="text"
            aria-label="티커"
            value={ticker}
            onChange={(e) => {
              setTicker(e.target.value.toUpperCase());
              if (preview) onResetPreview();
            }}
            onKeyDown={(e) => e.key === 'Enter' && handleLookup()}
            placeholder="티커 입력 (예: NVDA)"
            className="flex-1 px-3 py-2 border border-line-strong rounded-lg focus:outline-none focus:ring-2 focus:ring-brand"
          />
          <button
            onClick={handleLookup}
            disabled={loading || !ticker.trim()}
            className="px-4 py-2 bg-brand text-brand-ink rounded-lg hover:bg-brand-dark disabled:opacity-50 flex items-center gap-1.5"
          >
            <Search className="w-4 h-4" />
            조회
          </button>
        </div>

        {/* 외부 조회 결과 */}
        {preview && (
          <div className="border border-line rounded-lg p-4 bg-surface/50">
            <div className="grid grid-cols-2 gap-3 text-sm">
              <div>
                <p className="text-tx-2">심볼</p>
                <p className="font-semibold text-brand">{preview.symbol}</p>
              </div>
              <div>
                <p className="text-tx-2">회사명</p>
                <p className="font-semibold text-tx-1">{preview.name}</p>
              </div>
              <div>
                <p className="text-tx-2">국가 · 통화</p>
                <p className="text-tx-1">{preview.country} · {preview.currency}</p>
              </div>
              <div>
                <p className="text-tx-2">유형</p>
                <p className="text-tx-1">{preview.assetType}</p>
              </div>
              <div>
                <p className="text-tx-2">시가총액</p>
                <p className="text-tx-1">
                  {preview.marketCap ? formatUsd(preview.marketCap, 0) : '-'}
                </p>
              </div>
            </div>
            <button
              onClick={handleAdd}
              disabled={loading}
              className={`mt-4 w-full py-2.5 ${SOLID_BUTTON.confirm} rounded-lg disabled:opacity-50 flex items-center justify-center gap-2`}
            >
              <Plus className="w-5 h-5" />
              추가 및 데이터 수집 시작
            </button>
          </div>
        )}

        {attempted && error && (
          <div role="alert" className="p-3 bg-danger/10 border border-danger/25 rounded-lg text-sm text-danger">
            {error}
          </div>
        )}

        {!preview && !loading && (
          <p className="text-xs text-tx-3">
            티커를 입력하고 조회하세요. 외부 데이터 소스에 존재하면 회사 정보가 표시됩니다.
          </p>
        )}
      </div>
    </Modal>
  );
};

export default AddAssetModal;
