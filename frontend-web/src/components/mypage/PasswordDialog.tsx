import React, { useState } from 'react';
import { authApi } from '../../services/api';
import { useAuth } from '../../hooks/useAuth';
import { getServerMessage } from '../../utils/apiError';
import { isValidPassword, PASSWORD_HINT, PASSWORD_RULE_MESSAGE } from '../../utils/password';
import { notify } from '../common/notify';
import { DialogActions } from '../common/DialogActions';
import { DialogField } from '../common/DialogField';
import { Modal } from '../common/Modal';

// 마이페이지 비밀번호 변경 창
export const PasswordDialog: React.FC<{ onClose: () => void }> = ({ onClose }) => {
  const { user, login } = useAuth();
  const [currentPassword, setCurrentPassword] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');

  const handleChange = async () => {
    if (!currentPassword || !newPassword || !confirmPassword) {
      notify.error('모든 필드를 입력해주세요.');
      return;
    }

    if (newPassword !== confirmPassword) {
      notify.error('새 비밀번호가 일치하지 않습니다.');
      return;
    }

    if (!isValidPassword(newPassword)) {
      notify.error(PASSWORD_RULE_MESSAGE);
      return;
    }

    try {
      await authApi.changePassword({ currentPassword, newPassword });
    } catch (err: unknown) {
      notify.error(getServerMessage(err) ?? '비밀번호 변경에 실패했습니다.');
      return;
    }

    // 비밀번호를 바꾸면 서버가 모든 로그인을 끝내 이 기기는 새 비밀번호로 다시 로그인
    try {
      await login(user!.email, newPassword);
      notify.success('비밀번호가 변경되었습니다. 다른 기기에서는 다시 로그인해야 합니다.');
    } catch {
      notify.success('비밀번호가 변경되었습니다. 새 비밀번호로 다시 로그인해 주세요.');
    }
    onClose();
  };

  return (
    <Modal
      isOpen
      onClose={onClose}
      title="비밀번호 변경"
      footer={
        <DialogActions
          onCancel={onClose}
          onSubmit={handleChange}
          submitLabel="변경하기"
          disabled={!currentPassword || !newPassword || !confirmPassword}
        />
      }
    >
      <div className="space-y-4">
        <DialogField
          id="mypage-current-password"
          label="현재 비밀번호"
          type="password"
          value={currentPassword}
          autoComplete="current-password"
          onChange={(e) => setCurrentPassword(e.target.value)}
        />
        <DialogField
          id="mypage-new-password"
          label="새 비밀번호"
          hint={PASSWORD_HINT}
          type="password"
          value={newPassword}
          autoComplete="new-password"
          onChange={(e) => setNewPassword(e.target.value)}
        />
        <DialogField
          id="mypage-confirm-password"
          label="새 비밀번호 확인"
          type="password"
          value={confirmPassword}
          autoComplete="new-password"
          onChange={(e) => setConfirmPassword(e.target.value)}
        />
      </div>
    </Modal>
  );
};
