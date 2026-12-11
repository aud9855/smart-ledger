import React from 'react';
import { X, Lock, KeyRound, LogOut } from 'lucide-react';
import { KEEP_UNLOCKED_OPTIONS, ScreenLock } from '../lib/screenLock';

interface LockSettingsModalProps {
  isOpen: boolean;
  onClose: () => void;
  lock: ScreenLock | null;
  keepUnlocked: number; // 분
  onChangeKeepUnlocked: (minutes: number) => void;
  onLockNow: () => void;
  onEditLock: () => void;
  onSignOut: () => Promise<void>;
}

export const LockSettingsModal: React.FC<LockSettingsModalProps> = ({
  isOpen,
  onClose,
  lock,
  keepUnlocked,
  onChangeKeepUnlocked,
  onLockNow,
  onEditLock,
  onSignOut,
}) => {
  if (!isOpen) return null;

  const rowButton =
    'w-full flex items-center justify-center gap-2 py-3 rounded-xl font-bold text-sm transition active:scale-[0.98]';

  return (
    <div
      className="fixed inset-0 z-50 bg-slate-900/60 backdrop-blur-sm flex items-end sm:items-center justify-center p-4"
      onClick={onClose}
    >
      <div
        className="bg-white rounded-3xl max-w-sm w-full p-6 shadow-2xl border border-slate-100 animate-in fade-in zoom-in-95 duration-150 space-y-4"
        onClick={e => e.stopPropagation()}
      >
        <div className="flex justify-between items-center">
          <h3 className="text-lg font-bold text-slate-800 flex items-center gap-2">
            <Lock className="w-5 h-5 text-indigo-600" />
            화면 잠금
          </h3>
          <button
            onClick={onClose}
            className="p-1.5 rounded-xl text-slate-400 hover:text-slate-600 hover:bg-slate-100 transition"
            title="닫기"
          >
            <X className="w-5 h-5" />
          </button>
        </div>

        {lock ? (
          <>
            <button onClick={onLockNow} className={`${rowButton} bg-indigo-600 hover:bg-indigo-700 text-white`}>
              <Lock className="w-4 h-4" />
              지금 잠그기
            </button>

            <section className="space-y-2">
              <h4 className="text-xs font-bold text-slate-600">잠금 해제 유지 시간</h4>
              <div className="flex bg-slate-100 p-1 rounded-xl">
                {KEEP_UNLOCKED_OPTIONS.map(minutes => (
                  <button
                    key={minutes}
                    onClick={() => onChangeKeepUnlocked(minutes)}
                    className={`flex-1 py-2 rounded-lg text-xs font-bold whitespace-nowrap transition ${
                      keepUnlocked === minutes ? 'bg-indigo-600 text-white shadow-sm' : 'text-slate-600'
                    }`}
                  >
                    {minutes === 0 ? '매번' : `${minutes}분`}
                  </button>
                ))}
              </div>
              <p className="text-[11px] text-slate-400">
                {keepUnlocked === 0
                  ? '앱을 벗어났다가 돌아올 때마다 잠금을 풀어야 합니다.'
                  : `앱을 벗어난 뒤 ${keepUnlocked}분 안에 돌아오면 바로 열립니다. 앱을 껐다 켜도 같아요.`}
              </p>
            </section>

            <button onClick={onEditLock} className={`${rowButton} bg-slate-100 hover:bg-slate-200 text-slate-700`}>
              <KeyRound className="w-4 h-4" />
              잠금 변경 (지금은 {lock.method === 'pin' ? 'PIN' : '패턴'})
            </button>
          </>
        ) : (
          <>
            <p className="text-sm text-slate-500">
              패턴이나 PIN을 정해두면 다른 사람이 이 기기에서 가계부를 열어볼 수 없습니다.
            </p>
            <button onClick={onEditLock} className={`${rowButton} bg-indigo-600 hover:bg-indigo-700 text-white`}>
              <KeyRound className="w-4 h-4" />
              화면 잠금 설정하기
            </button>
          </>
        )}

        <button
          onClick={() => {
            if (confirm('이 기기에서 로그아웃할까요? 화면 잠금도 함께 지워지고, 다시 들어오려면 비밀번호가 필요합니다.')) {
              onSignOut();
            }
          }}
          className="w-full flex items-center justify-center gap-1.5 text-xs font-semibold text-slate-400 hover:text-slate-600"
        >
          <LogOut className="w-3.5 h-3.5" />
          로그아웃
        </button>
      </div>
    </div>
  );
};
