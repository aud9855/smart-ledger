import React, { useEffect, useState } from 'react';
import { X, Lock, KeyRound, LogOut, Fingerprint } from 'lucide-react';
import { KEEP_UNLOCKED_OPTIONS, ScreenLock } from '../lib/screenLock';
import { BiometricReason, checkBiometric, isBiometricSupported, verifyFingerprint } from '../lib/biometric';

interface LockSettingsModalProps {
  isOpen: boolean;
  onClose: () => void;
  lock: ScreenLock | null;
  keepUnlocked: number; // 분
  onChangeKeepUnlocked: (minutes: number) => void;
  useBiometric: boolean;
  onChangeUseBiometric: (value: boolean) => void;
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
  useBiometric,
  onChangeUseBiometric,
  onLockNow,
  onEditLock,
  onSignOut,
}) => {
  const [biometric, setBiometric] = useState<BiometricReason | null>(null);
  const [biometricNotice, setBiometricNotice] = useState('');

  // 휴대폰 설정에서 지문을 등록하고 돌아올 수 있으므로 열 때마다 확인한다
  useEffect(() => {
    if (!isOpen || !isBiometricSupported) return;
    setBiometricNotice('');
    checkBiometric().then(setBiometric);
  }, [isOpen]);

  if (!isOpen) return null;

  const toggleBiometric = async () => {
    if (useBiometric) {
      onChangeUseBiometric(false);
      return;
    }
    // 켜기 전에 이 휴대폰의 지문으로 실제 열리는지 확인한다
    const result = await verifyFingerprint('취소');
    if (result.verified) {
      onChangeUseBiometric(true);
      setBiometricNotice('');
    } else if (!result.canceled) {
      setBiometricNotice(result.message || '지문을 확인하지 못했습니다.');
    }
  };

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

            {isBiometricSupported && biometric !== null && biometric !== 'no_hardware' && (
              <section className="space-y-2">
                <button
                  role="switch"
                  aria-checked={useBiometric}
                  onClick={toggleBiometric}
                  disabled={biometric !== 'ok' && !useBiometric}
                  className={`w-full flex items-center justify-between gap-3 p-4 rounded-2xl border text-left transition disabled:opacity-50 ${
                    useBiometric ? 'bg-indigo-50 border-indigo-100' : 'bg-slate-50 border-slate-200'
                  }`}
                >
                  <span className="flex items-center gap-3">
                    <Fingerprint className={`w-6 h-6 shrink-0 ${useBiometric ? 'text-indigo-600' : 'text-slate-400'}`} />
                    <span>
                      <span className={`block text-sm font-bold ${useBiometric ? 'text-indigo-700' : 'text-slate-700'}`}>
                        지문으로 열기 {useBiometric ? '켜짐' : '꺼짐'}
                      </span>
                      <span className="block mt-0.5 text-[11px] text-slate-500">
                        {biometric === 'none_enrolled'
                          ? '휴대폰 설정에서 지문을 먼저 등록해주세요'
                          : biometric !== 'ok'
                            ? '지금은 지문을 쓸 수 없습니다'
                            : useBiometric
                              ? `지문이 안 되면 ${lock.method === 'pin' ? 'PIN' : '패턴'}으로 열 수 있어요`
                              : '누르면 지문을 한 번 확인한 뒤 켜집니다'}
                      </span>
                    </span>
                  </span>
                  <span
                    className={`relative w-12 h-7 rounded-full shrink-0 transition-colors ${
                      useBiometric ? 'bg-indigo-600' : 'bg-slate-300'
                    }`}
                  >
                    <span
                      className={`absolute top-1 left-1 w-5 h-5 rounded-full bg-white shadow-sm transition-transform ${
                        useBiometric ? 'translate-x-5' : ''
                      }`}
                    />
                  </span>
                </button>
                {biometricNotice && <p role="alert" className="text-[11px] font-semibold text-rose-600">{biometricNotice}</p>}
              </section>
            )}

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
