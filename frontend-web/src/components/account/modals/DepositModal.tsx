import React, { useState } from 'react';
import { NumberInput } from '@/components/common/NumberInput';
import { Modal } from '@/components/common/Modal';
import { addAmount } from '@/utils/amount';
import { notify } from '@/components/common/notify';
import { DialogActions } from '@/components/common/DialogActions';

interface DepositModalProps {
  isOpen: boolean;
  onClose: () => void;
  onSubmit: (amount: number) =>Promise<void>;
}

// 최소 입금액(원)
const MIN_DEPOSIT = 1000;

// KRW 입금 모달
const DepositModal: React.FC<DepositModalProps> = ({
  isOpen,
  onClose,
  onSubmit,
}) => {
  const [depositAmount, setDepositAmount] = useState('');

  // 빠른 금액 버튼(누를 때마다 더함)
  const quickAmounts = [100000, 1000000, 10000000];

  const handleClose = () => {
    setDepositAmount('');
    onClose();
  };

  const handleSubmit = async () => {
    const amount = parseFloat(depositAmount);
    if (isNaN(amount) || amount <= 0) {
      notify.error('올바른 금액을 입력해주세요.');
      return;
    }
    if (amount < MIN_DEPOSIT) {
      notify.error('1,000원 이상 입력해주세요.');
      return;
    }

    try {
      await onSubmit(amount);
      handleClose();
    } catch {
      // 실패하면 창과 입력을 그대로 둠
    }
  };

  const footer = (
    <DialogActions
      onCancel={handleClose}
      onSubmit={handleSubmit}
      submitLabel="입금하기"
      tone="confirm"
      disabled={!depositAmount || parseFloat(depositAmount) <= 0}
    />
  );

  return (
    <Modal
      isOpen={isOpen}
      onClose={handleClose}
      title="KRW 입금"
      footer={footer}
      maxWidth="md"
    >
      <div className="mb-4 p-3 bg-info/10 rounded-lg">
        <p className="text-sm text-info">
          가상 투자 자금을 추가합니다.
        </p>
      </div>

      <div className="space-y-4">
        <div>
          <label htmlFor="deposit-amount" className="block text-sm font-medium text-tx-1 mb-2">입금 금액 (KRW)</label>
          <NumberInput
            id="deposit-amount"
            value={depositAmount}
            onChange={setDepositAmount}
            placeholder="입금할 금액을 입력하세요"
            className="w-full border border-line-strong rounded-md px-3 py-2 focus:ring-2 focus:ring-brand focus:border-brand"
          />
        </div>

        <div className="grid grid-cols-3 gap-2">
          {quickAmounts.map((amount) => (
            <button
              key={amount}
              onClick={() => setDepositAmount((current) => addAmount(current, amount))}
              className="py-2 px-3 bg-elevated text-tx-1 rounded-md hover:bg-hover transition-colors text-sm"
            >
              +₩{(amount / 10000).toFixed(0)}만
            </button>
          ))}
        </div>
      </div>
    </Modal>
  );
};

export default DepositModal;
