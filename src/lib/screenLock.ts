import { useCallback, useEffect, useState } from 'react';

// ==========================================
// 화면 잠금 (기기별 설정, 이 기기의 localStorage에만 저장)
// 화면을 가리는 용도이고, 데이터 보호는 로그인과 DB 정책이 맡는다.
// ==========================================

export type LockMethod = 'pin' | 'pattern';

export interface ScreenLock {
  method: LockMethod;
  /** pin: 숫자 4자리, pattern: 지나간 점 번호(왼쪽 위 0 ~ 오른쪽 아래 8)를 이은 문자열 */
  secret: string;
}

/** unlock: 잠금 해제, setup: 처음 설정, change: 기존 잠금 확인 후 변경 */
export type LockView = 'unlock' | 'setup' | 'change';

/** 잠금 해제 유지 시간 선택지(분). 0이면 앱을 벗어날 때마다 잠근다 */
export const KEEP_UNLOCKED_OPTIONS = [0, 1, 5, 10, 30];
const DEFAULT_KEEP_UNLOCKED = 5;

const LOCK_KEY = 'smart_ledger_lock';
const LEGACY_PIN_KEY = 'smart_ledger_pin'; // 패턴 추가 전에 쓰던 PIN 저장 위치
const KEEP_UNLOCKED_KEY = 'smart_ledger_keep_unlocked_min';
const LAST_USED_KEY = 'smart_ledger_last_used_at';
const BIOMETRIC_KEY = 'smart_ledger_biometric'; // '1'이면 지문으로도 연다 (안드로이드 앱)

function loadScreenLock(): ScreenLock | null {
  const saved = localStorage.getItem(LOCK_KEY);
  if (saved) return JSON.parse(saved);
  const legacyPin = localStorage.getItem(LEGACY_PIN_KEY);
  return legacyPin ? { method: 'pin', secret: legacyPin } : null;
}

function saveScreenLock(lock: ScreenLock) {
  localStorage.setItem(LOCK_KEY, JSON.stringify(lock));
  localStorage.removeItem(LEGACY_PIN_KEY);
}

/** 로그아웃할 때 호출. 유지 시간 설정은 남겨둔다 */
export function clearScreenLock() {
  localStorage.removeItem(LOCK_KEY);
  localStorage.removeItem(LEGACY_PIN_KEY);
  localStorage.removeItem(LAST_USED_KEY);
  localStorage.removeItem(BIOMETRIC_KEY);
}

function loadKeepUnlocked(): number {
  const saved = localStorage.getItem(KEEP_UNLOCKED_KEY);
  const minutes = Number(saved);
  return saved !== null && KEEP_UNLOCKED_OPTIONS.includes(minutes) ? minutes : DEFAULT_KEEP_UNLOCKED;
}

const markUsed = () => localStorage.setItem(LAST_USED_KEY, String(Date.now()));

/** 잠금을 푼 상태로 마지막에 쓴 뒤 유지 시간이 지나지 않았는지 */
function isRecentlyUsed(): boolean {
  const lastUsedAt = Number(localStorage.getItem(LAST_USED_KEY));
  const elapsed = Date.now() - lastUsedAt;
  // 기기 시각을 과거로 돌리면 elapsed가 음수가 되므로 잠근다
  return lastUsedAt > 0 && elapsed >= 0 && elapsed < loadKeepUnlocked() * 60_000;
}

export function useScreenLock() {
  const [lock, setLock] = useState<ScreenLock | null>(loadScreenLock);
  const [view, setView] = useState<LockView | null>(() =>
    loadScreenLock() && !isRecentlyUsed() ? 'unlock' : null
  );
  const [keepUnlocked, setKeepUnlockedState] = useState(loadKeepUnlocked);
  const [useBiometric, setUseBiometricState] = useState(() => localStorage.getItem(BIOMETRIC_KEY) === '1');

  useEffect(() => {
    if (!lock) return;
    const isUnlocked = view !== 'unlock';
    const handleLeave = () => {
      if (isUnlocked) markUsed();
    };
    const handleVisibility = () => {
      if (document.visibilityState === 'hidden') handleLeave();
      else if (!isRecentlyUsed()) setView('unlock');
    };
    document.addEventListener('visibilitychange', handleVisibility);
    window.addEventListener('pagehide', handleLeave);
    return () => {
      document.removeEventListener('visibilitychange', handleVisibility);
      window.removeEventListener('pagehide', handleLeave);
    };
  }, [lock, view]);

  const unlock = useCallback(() => {
    markUsed();
    setView(null);
  }, []);

  const save = useCallback(
    (newLock: ScreenLock) => {
      saveScreenLock(newLock);
      setLock(newLock);
      unlock();
    },
    [unlock]
  );

  /** 유지 시간과 관계없이 바로 잠근다 */
  const lockNow = useCallback(() => {
    localStorage.removeItem(LAST_USED_KEY);
    setView('unlock');
  }, []);

  const setKeepUnlocked = useCallback((minutes: number) => {
    localStorage.setItem(KEEP_UNLOCKED_KEY, String(minutes));
    setKeepUnlockedState(minutes);
  }, []);

  const setUseBiometric = useCallback((value: boolean) => {
    if (value) localStorage.setItem(BIOMETRIC_KEY, '1');
    else localStorage.removeItem(BIOMETRIC_KEY);
    setUseBiometricState(value);
  }, []);

  return {
    lock,
    view,
    setView,
    keepUnlocked,
    setKeepUnlocked,
    useBiometric,
    setUseBiometric,
    unlock,
    save,
    lockNow,
  };
}
