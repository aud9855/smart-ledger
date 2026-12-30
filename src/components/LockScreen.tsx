import React, { useCallback, useEffect, useRef, useState } from 'react';
import { Lock, KeyRound, Fingerprint } from 'lucide-react';
import { verifyFingerprint } from '../lib/biometric';
import { LockMethod, LockView, ScreenLock } from '../lib/screenLock';
import { PinPad } from './PinPad';
import { PatternPad } from './PatternPad';

interface LockScreenProps {
  view: LockView;
  lock: ScreenLock | null;
  useBiometric: boolean; // 잠금 해제 화면에서 지문 확인 창을 먼저 띄운다
  onUnlock: () => void;
  onSave: (lock: ScreenLock) => void;
  onCancel: () => void; // 설정·변경을 그만둘 때 (잠금 해제 화면에서는 쓰지 않음)
  onSignOut: () => Promise<void>;
}

const METHOD_NAMES: Record<LockMethod, string> = { pin: 'PIN', pattern: '패턴' };
const MIN_PATTERN_DOTS = 4;

/**
 * 잠금 해제·설정·변경 화면. 열 때마다 새로 마운트해서(key) 이전 단계가 남지 않게 한다.
 * (단계가 남으면 틀린 번호로 새 잠금을 설정해 우회할 수 있다)
 */
export const LockScreen: React.FC<LockScreenProps> = ({
  view,
  lock,
  useBiometric,
  onUnlock,
  onSave,
  onCancel,
  onSignOut,
}) => {
  const [step, setStep] = useState<'verify' | 'set' | 'confirm'>(view === 'setup' ? 'set' : 'verify');
  const [newMethod, setNewMethod] = useState<LockMethod>(lock?.method ?? 'pattern');
  const [firstInput, setFirstInput] = useState('');
  const [errorMsg, setErrorMsg] = useState('');
  const [isWrong, setIsWrong] = useState(false); // 틀린 입력을 잠깐 보여주는 중
  const [round, setRound] = useState(0); // 바뀌면 입력판이 비워진다

  const method = step === 'verify' && lock ? lock.method : newMethod;
  const name = METHOD_NAMES[method];
  const canUseFingerprint = useBiometric && view === 'unlock';
  const promptedRef = useRef(false);

  const askFingerprint = useCallback(async () => {
    const result = await verifyFingerprint(`${METHOD_NAMES[lock?.method ?? 'pattern']}으로 열기`);
    if (result.verified) onUnlock();
    else if (!result.canceled) setErrorMsg(result.message || '지문을 확인하지 못했습니다.');
  }, [lock?.method, onUnlock]);

  // 잠금 화면이 뜨면 지문 확인 창을 바로 띄운다 (한 번만)
  useEffect(() => {
    if (!canUseFingerprint || promptedRef.current) return;
    promptedRef.current = true;
    askFingerprint();
  }, [canUseFingerprint, askFingerprint]);

  const nextRound = () => {
    setIsWrong(false);
    setRound(prev => prev + 1);
  };

  const goTo = (nextStep: 'set' | 'confirm') => {
    setStep(nextStep);
    setErrorMsg('');
    nextRound();
  };

  const showError = (message: string) => {
    setErrorMsg(message);
    setIsWrong(true);
    setTimeout(nextRound, 600);
  };

  const handleComplete = (input: string) => {
    if (step === 'verify') {
      if (input !== lock?.secret) showError(`${name}이 맞지 않습니다.`);
      else if (view === 'change') goTo('set');
      else onUnlock();
    } else if (step === 'set') {
      if (method === 'pattern' && input.length < MIN_PATTERN_DOTS) {
        showError(`점을 ${MIN_PATTERN_DOTS}개 이상 이어주세요.`);
        return;
      }
      setFirstInput(input);
      goTo('confirm');
    } else if (input === firstInput) {
      onSave({ method, secret: input });
    } else {
      setStep('set');
      showError('처음 입력과 다릅니다. 처음부터 다시 해주세요.');
    }
  };

  const title = {
    verify: view === 'change' ? `현재 ${name} 확인` : `${name} 입력`,
    set: `새 ${name} 설정`,
    confirm: `${name} 다시 입력`,
  }[step];

  const description = {
    verify: view === 'change' ? '잠금 방식을 바꾸려면 지금 쓰는 잠금을 먼저 풀어주세요' : '가계부 잠금을 해제해주세요',
    set: method === 'pin' ? '사용할 숫자 4자리를 눌러주세요' : `점을 ${MIN_PATTERN_DOTS}개 이상 이어 그려주세요`,
    confirm: '확인을 위해 한 번 더 입력해주세요',
  }[step];

  const handleSignOut = () => {
    if (confirm('이 기기에서 로그아웃할까요? 화면 잠금도 함께 지워지고, 다시 들어오려면 비밀번호가 필요합니다.')) {
      onSignOut();
    }
  };

  return (
    <div className="fixed inset-0 z-[100] bg-slate-900/80 backdrop-blur-sm flex items-center justify-center p-4">
      <div className="bg-white rounded-3xl p-8 max-w-sm w-full shadow-2xl text-center border border-slate-100 animate-in fade-in zoom-in-95 duration-200">
        <div className="w-16 h-16 mx-auto mb-4 bg-indigo-50 text-indigo-600 rounded-2xl flex items-center justify-center shadow-inner">
          {step === 'verify' ? <Lock className="w-8 h-8" /> : <KeyRound className="w-8 h-8" />}
        </div>

        <h2 className="text-xl font-bold text-slate-800 mb-1">{title}</h2>
        <p className="text-sm text-slate-500 mb-4">{description}</p>

        {step === 'set' && (
          <div className="flex bg-slate-100 p-1 rounded-xl mb-4">
            {(['pattern', 'pin'] as const).map(value => (
              <button
                key={value}
                onClick={() => {
                  setNewMethod(value);
                  goTo('set');
                }}
                className={`flex-1 py-2 rounded-lg text-xs font-bold transition ${
                  newMethod === value ? 'bg-indigo-600 text-white shadow-sm' : 'text-slate-600'
                }`}
              >
                {value === 'pattern' ? '9점 패턴' : 'PIN 4자리'}
              </button>
            ))}
          </div>
        )}

        <p role="alert" className="h-5 mb-3 text-sm text-red-500 font-medium">
          {errorMsg}
        </p>

        {method === 'pin' ? (
          <PinPad key={round} onComplete={handleComplete} />
        ) : (
          <PatternPad key={round} onComplete={handleComplete} isError={isWrong} />
        )}

        {canUseFingerprint && (
          <button
            onClick={() => {
              setErrorMsg('');
              askFingerprint();
            }}
            className="mt-5 w-full flex items-center justify-center gap-2 py-3 rounded-xl bg-indigo-50 hover:bg-indigo-100 text-indigo-700 font-bold text-sm transition"
          >
            <Fingerprint className="w-5 h-5" />
            지문으로 열기
          </button>
        )}

        <button
          onClick={view === 'unlock' ? handleSignOut : onCancel}
          className="mt-6 text-xs font-semibold text-slate-400 hover:text-slate-600 underline underline-offset-2"
        >
          {view === 'unlock' ? `${name}을 잊었어요 · 로그아웃` : '취소'}
        </button>
      </div>
    </div>
  );
};
