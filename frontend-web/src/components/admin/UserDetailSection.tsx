import { useState } from 'react';
import { Edit2, Lock, CheckCircle, Trash2 } from 'lucide-react';
import type { UserDetail } from '@services/adminApi';
import { notify } from '@/components/common/notify';
import { DialogActions } from '@/components/common/DialogActions';
import { DialogField } from '@/components/common/DialogField';
import { Modal } from '@/components/common/Modal';
import { SOLID_BUTTON } from '@/styles/buttons';
import { NICKNAME_RULE, NICKNAME_RULE_MESSAGE } from '@/utils/nickname';
import { isValidPassword, PASSWORD_RULE_MESSAGE } from '@/utils/password';
import { formatKrw, formatUsd } from '../../utils/format';

interface UserDetailSectionProps {
  user: UserDetail | null;
  loading: boolean;
  // 방금 실패한 작업의 문구
  actionError: string | null;
  onUpdateRole: (userId: number, role: 'USER' | 'ADMIN') => void;
  onUpdateEnabled: (userId: number, enabled: boolean) => void;
  // 닉네임 · 비밀번호 변경(끝까지 성공하면 true)
  onUpdateNickname: (userId: number, nickname: string) => Promise<boolean>;
  onUpdatePassword: (userId: number, newPassword: string) => Promise<boolean>;
  onVerifyEmail: (userId: number) => void;
  onDeleteUser: (userId: number) => void;
}

export default function UserDetailSection({
  user,
  loading,
  actionError,
  onUpdateRole,
  onUpdateEnabled,
  onUpdateNickname,
  onUpdatePassword,
  onVerifyEmail,
  onDeleteUser,
}: UserDetailSectionProps) {
  const [showNicknameModal, setShowNicknameModal] = useState(false);
  const [showPasswordModal, setShowPasswordModal] = useState(false);
  const [newNickname, setNewNickname] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  // 열려 있는 창에서 저장이 실패했는지
  const [saveFailed, setSaveFailed] = useState(false);

  if (!user) {
    return (
      <div className="bg-surface rounded-lg shadow-md p-6">
        <h2 className="text-xl font-semibold mb-4">사용자 상세</h2>
        <div className="text-center py-12 text-tx-2">
          사용자를 선택하세요
        </div>
      </div>
    );
  }

  const closeNicknameModal = () => {
    setShowNicknameModal(false);
    setNewNickname('');
    setSaveFailed(false);
  };

  const closePasswordModal = () => {
    setShowPasswordModal(false);
    setNewPassword('');
    setConfirmPassword('');
    setSaveFailed(false);
  };

  // 저장에 성공했을 때만 닫음
  const handleUpdateNickname = async () => {
    if (!newNickname.trim()) {
      notify.error('닉네임을 입력하세요.');
      return;
    }
    if (!NICKNAME_RULE.test(newNickname)) {
      notify.error(NICKNAME_RULE_MESSAGE);
      return;
    }
    if (await onUpdateNickname(user.userId, newNickname)) {
      closeNicknameModal();
    } else {
      setSaveFailed(true);
    }
  };

  const handleUpdatePassword = async () => {
    if (!newPassword || !confirmPassword) {
      notify.error('모든 필드를 입력하세요.');
      return;
    }
    if (newPassword !== confirmPassword) {
      notify.error('비밀번호가 일치하지 않습니다.');
      return;
    }
    if (!isValidPassword(newPassword)) {
      notify.error(PASSWORD_RULE_MESSAGE);
      return;
    }
    if (await onUpdatePassword(user.userId, newPassword)) {
      closePasswordModal();
    } else {
      setSaveFailed(true);
    }
  };

  // 열린 창 안에 보이는 저장 실패 문구
  const saveError = saveFailed && actionError && (
    <div role="alert" className="mt-4 p-3 bg-danger/10 border border-danger/25 rounded-lg text-sm text-danger">
      {actionError}
    </div>
  );

  const handleVerifyEmail = async () => {
    if (!(await notify.confirm('이 사용자의 이메일을 강제로 인증하시겠습니까?'))) {
      return;
    }
    onVerifyEmail(user.userId);
  };

  const handleUpdateRole = async (role: 'USER' | 'ADMIN') => {
    const label = role === 'ADMIN' ? '관리자' : '일반 사용자';
    if (await notify.confirm(`${user.email} 사용자의 역할을 ${label}(으)로 바꾸시겠습니까?`)) {
      onUpdateRole(user.userId, role);
    }
  };

  const handleDisable = async () => {
    if (await notify.confirm(`${user.email} 사용자를 비활성화하시겠습니까?\n\n바로 로그아웃되고 다시 로그인할 수 없습니다.`, { danger: true })) {
      onUpdateEnabled(user.userId, false);
    }
  };

  const handleDeleteUser = async () => {
    if (!(await notify.confirm(`정말로 ${user.email} 사용자를 삭제하시겠습니까?\n\n이 작업은 되돌릴 수 없으며, 모든 계좌와 데이터가 삭제됩니다.`, { danger: true }))) {
      return;
    }
    onDeleteUser(user.userId);
  };

  return (
    <div className="bg-surface rounded-lg shadow-md p-6">
      <h2 className="text-xl font-semibold mb-4">사용자 상세</h2>

      <div className="space-y-6">
        {/* 기본 정보 */}
        <div className="space-y-3">
          <div>
            <p className="text-sm text-tx-2">이메일</p>
            <p className="font-semibold">{user.email}</p>
          </div>
          <div className="flex items-center justify-between">
            <div>
              <p className="text-sm text-tx-2">닉네임</p>
              <p className="font-semibold">{user.username ?? '없음'}</p>
            </div>
            <button
              onClick={() => {
                setNewNickname(user.username ?? '');
                setShowNicknameModal(true);
              }}
              disabled={loading}
              className="px-3 py-1 text-sm bg-brand-bg text-brand-dark rounded hover:bg-brand/20 disabled:opacity-50 flex items-center gap-1"
            >
              <Edit2 className="w-4 h-4" />
              변경
            </button>
          </div>
          <div>
            <p className="text-sm text-tx-2">이메일 인증 상태</p>
            <div className="flex items-center justify-between">
              <p className={user.emailVerified ? 'text-success font-semibold' : 'text-danger font-semibold'}>
                {user.emailVerified ? '인증됨' : '미인증'}
              </p>
              {!user.emailVerified && (
                <button
                  onClick={handleVerifyEmail}
                  disabled={loading}
                  className="px-3 py-1 text-sm bg-success/10 text-success rounded hover:bg-success/15 disabled:opacity-50 flex items-center gap-1"
                >
                  <CheckCircle className="w-4 h-4" />
                  강제 인증
                </button>
              )}
            </div>
          </div>
          <div>
            <p className="text-sm text-tx-2">가입일</p>
            <p>{new Date(user.createdAt).toLocaleString('ko-KR')}</p>
          </div>
          {user.lastLoginAt && (
            <div>
              <p className="text-sm text-tx-2">마지막 로그인</p>
              <p>{new Date(user.lastLoginAt).toLocaleString('ko-KR')}</p>
            </div>
          )}
        </div>

        <div className="border-t pt-4">
          <p className="text-sm text-tx-2 mb-2">비밀번호 관리</p>
          <button
            onClick={() => setShowPasswordModal(true)}
            disabled={loading}
            className="w-full px-4 py-2 bg-warning-soft/10 text-warning rounded-lg hover:bg-warning-soft/20 disabled:opacity-50 flex items-center justify-center gap-2"
          >
            <Lock className="w-4 h-4" />
            비밀번호 강제 변경
          </button>
        </div>

        <div className="border-t pt-4">
          <p className="text-sm text-tx-2 mb-2">역할 관리</p>
          <div className="flex gap-2">
            <button
              onClick={() => handleUpdateRole('USER')}
              disabled={user.role === 'USER' || loading}
              className="flex-1 px-4 py-2 bg-elevated text-tx-1 rounded-lg disabled:opacity-50 hover:bg-hover transition"
            >
              일반 사용자
            </button>
            <button
              onClick={() => handleUpdateRole('ADMIN')}
              disabled={user.role === 'ADMIN' || loading}
              className="flex-1 px-4 py-2 bg-brand text-brand-ink rounded-lg disabled:opacity-50 hover:bg-brand-dark transition"
            >
              관리자
            </button>
          </div>
        </div>

        <div className="border-t pt-4">
          <p className="text-sm text-tx-2 mb-2">계정 상태</p>
          <div className="flex gap-2">
            <button
              onClick={() => onUpdateEnabled(user.userId, true)}
              disabled={user.enabled || loading}
              className={`flex-1 px-4 py-2 ${SOLID_BUTTON.confirm} rounded-lg disabled:opacity-50 transition`}
            >
              활성화
            </button>
            <button
              onClick={handleDisable}
              disabled={!user.enabled || loading}
              className={`flex-1 px-4 py-2 ${SOLID_BUTTON.danger} rounded-lg disabled:opacity-50 transition`}
            >
              비활성화
            </button>
          </div>
        </div>

        <div className="border-t pt-4">
          <p className="text-sm text-tx-2 mb-2">계좌 정보</p>
          {user.accounts.length > 0 ? (
            <div className="space-y-2">
              {user.accounts.map((account) => (
                <div key={account.accountId} className="p-3 bg-surface/50 rounded-lg">
                  <p className="font-semibold text-sm">{account.accountName}</p>
                  <div className="grid grid-cols-2 gap-2 mt-2 text-sm">
                    <div>
                      <p className="text-tx-2">KRW 잔액</p>
                      <p className="font-semibold">
                        {formatKrw(account.balanceKrw)}
                      </p>
                    </div>
                    <div>
                      <p className="text-tx-2">USD 잔액</p>
                      <p className="font-semibold">
                        {formatUsd(account.balanceUsd)}
                      </p>
                    </div>
                  </div>
                </div>
              ))}
            </div>
          ) : (
            <p className="text-sm text-tx-2">계좌가 없습니다.</p>
          )}
        </div>

        <div className="border-t border-danger/25 pt-4">
          <p className="text-sm text-danger font-semibold mb-2">위험 구역</p>
          <button
            onClick={handleDeleteUser}
            disabled={loading}
            className={`w-full px-4 py-2 ${SOLID_BUTTON.danger} rounded-lg disabled:opacity-50 flex items-center justify-center gap-2`}
          >
            <Trash2 className="w-4 h-4" />
            사용자 강제 탈퇴
          </button>
        </div>
      </div>

      {showNicknameModal && (
        <Modal
          isOpen
          onClose={closeNicknameModal}
          title="닉네임 변경"
          footer={
            <DialogActions
              onCancel={closeNicknameModal}
              onSubmit={handleUpdateNickname}
              submitLabel="변경하기"
              disabled={!newNickname.trim()}
            />
          }
        >
          <DialogField
            id="admin-nickname"
            label="새 닉네임"
            type="text"
            value={newNickname}
            onChange={(e) => setNewNickname(e.target.value)}
            placeholder="새 닉네임 입력"
          />
          {saveError}
        </Modal>
      )}

      {showPasswordModal && (
        <Modal
          isOpen
          onClose={closePasswordModal}
          title="비밀번호 강제 변경"
          footer={
            <DialogActions
              onCancel={closePasswordModal}
              onSubmit={handleUpdatePassword}
              submitLabel="변경하기"
              disabled={!newPassword || !confirmPassword}
            />
          }
        >
          <div className="space-y-4">
            <DialogField
              id="admin-new-password"
              label="새 비밀번호"
              hint="최소 8자 이상"
              type="password"
              value={newPassword}
              autoComplete="new-password"
              onChange={(e) => setNewPassword(e.target.value)}
            />
            <DialogField
              id="admin-confirm-password"
              label="새 비밀번호 확인"
              type="password"
              value={confirmPassword}
              autoComplete="new-password"
              onChange={(e) => setConfirmPassword(e.target.value)}
            />
          </div>
          {saveError}
        </Modal>
      )}
    </div>
  );
}
