import React, { useCallback, useEffect, useRef, useState } from 'react';
import { X, BellRing, Plus, Trash2, RefreshCw, Copy, AlertTriangle, CheckCircle2 } from 'lucide-react';
import {
  AUTO_RECORD_ACCOUNTS,
  AutoRecord,
  AutoRecordAccount,
  AutoRecordLogStatus,
  AutoRecordSettings,
  AutoRecordStatus,
  guessAccount,
  maskNumbers,
} from '../lib/autoRecord';
import { signOut } from '../lib/auth';

interface AutoRecordModalProps {
  isOpen: boolean;
  onClose: () => void;
}

const STATUS_LABELS: Record<AutoRecordLogStatus, { label: string; className: string }> = {
  saved: { label: '등록됨', className: 'bg-emerald-50 text-emerald-600' },
  duplicate: { label: '중복', className: 'bg-slate-100 text-slate-500' },
  pending: { label: '전송 대기', className: 'bg-amber-100 text-amber-700' },
  failed: { label: '전송 실패', className: 'bg-rose-50 text-rose-600' },
  transfer: { label: '내 계좌 이체', className: 'bg-slate-100 text-slate-500' },
  canceled: { label: '취소 · 확인 필요', className: 'bg-amber-100 text-amber-700' },
  ignored: { label: '거래 아님', className: 'bg-slate-100 text-slate-500' },
  unknown: { label: '해석 못함', className: 'bg-rose-50 text-rose-600' },
};

const formatTime = (ms: number) => {
  const d = new Date(ms);
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${d.getMonth() + 1}/${d.getDate()} ${pad(d.getHours())}:${pad(d.getMinutes())}`;
};

export const AutoRecordModal: React.FC<AutoRecordModalProps> = ({ isOpen, onClose }) => {
  const [status, setStatus] = useState<AutoRecordStatus | null>(null);
  const [installedApps, setInstalledApps] = useState<{ packageName: string; label: string }[]>([]);
  const [wordsInput, setWordsInput] = useState('');
  const [isWordsSaved, setIsWordsSaved] = useState(false); // 저장 직후 완료 표시
  const [notice, setNotice] = useState('');
  // 여러 설정을 연달아 바꿔도 서로 덮어쓰지 않도록 최신 설정을 따로 들고 있는다
  const settingsRef = useRef<AutoRecordSettings | null>(null);

  const reload = useCallback(async () => {
    try {
      const loaded = await AutoRecord.getStatus();
      settingsRef.current = loaded;
      setStatus(loaded);
    } catch (err) {
      console.error('자동 등록 상태 조회 실패:', err);
      setNotice('자동 등록 상태를 불러오지 못했습니다.');
    }
  }, []);

  useEffect(() => {
    if (!isOpen) return;
    setNotice('');
    setIsWordsSaved(false);
    AutoRecord.getStatus()
      .then(loaded => {
        settingsRef.current = loaded;
        setStatus(loaded);
        setWordsInput(loaded.transferWords.join(', '));
      })
      .catch(err => {
        console.error('자동 등록 상태 조회 실패:', err);
        setNotice('자동 등록 상태를 불러오지 못했습니다.');
      });
    AutoRecord.listApps()
      .then(({ apps }) => setInstalledApps(apps.sort((a, b) => a.label.localeCompare(b.label, 'ko'))))
      .catch(err => console.error('앱 목록 조회 실패:', err));

    // 알림 접근 설정 화면에서 돌아왔을 때 권한 상태를 다시 확인
    const handleVisible = () => {
      if (document.visibilityState === 'visible') reload();
    };
    document.addEventListener('visibilitychange', handleVisible);
    return () => document.removeEventListener('visibilitychange', handleVisible);
  }, [isOpen, reload]);

  if (!isOpen) return null;

  /** @returns 저장에 성공했으면 true */
  const save = async (changes: Partial<AutoRecordSettings>): Promise<boolean> => {
    if (!settingsRef.current) return false;
    let isSaved = true;
    const { enabled, apps, transferWords } = { ...settingsRef.current, ...changes };
    settingsRef.current = { enabled, apps, transferWords };
    try {
      await AutoRecord.saveSettings({ enabled, apps, transferWords });
      setNotice('');
    } catch (err) {
      console.error('자동 등록 설정 저장 실패:', err);
      setNotice('설정을 저장하지 못했습니다.');
      isSaved = false;
    }
    await reload();
    return isSaved;
  };

  const addApp = (packageName: string) => {
    const app = installedApps.find(a => a.packageName === packageName);
    if (!app || !status) return;
    save({ apps: [...status.apps, { ...app, account: guessAccount(app.label) }] });
  };

  const changeAccount = (packageName: string, account: AutoRecordAccount) => {
    if (!status) return;
    save({ apps: status.apps.map(a => (a.packageName === packageName ? { ...a, account } : a)) });
  };

  const transferWords = wordsInput
    .split(',')
    .map(w => w.trim())
    .filter(Boolean);
  const hasUnsavedWords = !!status && transferWords.join() !== status.transferWords.join();

  const saveWords = async () => {
    if (hasUnsavedWords && (await save({ transferWords }))) setIsWordsSaved(true);
  };

  const copyLog = async () => {
    if (!status) return;
    const text = status.log
      .map(e => `[${STATUS_LABELS[e.status].label}] ${e.appLabel}\n제목: ${e.title}\n내용: ${e.text}`)
      .join('\n\n');
    try {
      await navigator.clipboard.writeText(maskNumbers(text));
      setNotice('복사했습니다. 계좌번호는 가렸지만 이름은 남아 있으니 공유 전에 확인해주세요.');
    } catch {
      setNotice('복사하지 못했습니다.');
    }
  };

  const clearLog = async () => {
    if (!confirm('처리 기록을 모두 지울까요? 이미 등록된 거래는 지워지지 않습니다.')) return;
    await AutoRecord.clearLog();
    await reload();
  };

  const retry = async () => {
    setNotice('다시 전송하는 중...');
    await AutoRecord.retry();
    setNotice('');
    await reload();
  };

  const addableApps = installedApps.filter(
    app => !status?.apps.some(selected => selected.packageName === app.packageName)
  );
  const hasUnsent = status?.log.some(e => e.status === 'failed' || e.status === 'pending');

  return (
    <div
      className="fixed inset-0 z-50 bg-slate-900/60 backdrop-blur-sm flex items-end sm:items-center justify-center p-4"
      onClick={onClose}
    >
      <div
        className="bg-white rounded-3xl max-w-sm w-full max-h-[85vh] overflow-y-auto p-6 shadow-2xl border border-slate-100 animate-in fade-in zoom-in-95 duration-150"
        onClick={e => e.stopPropagation()}
      >
        <div className="flex justify-between items-center mb-5">
          <h3 className="text-lg font-bold text-slate-800 flex items-center gap-2">
            <BellRing className="w-5 h-5 text-indigo-600" />
            알림 자동 등록
          </h3>
          <button
            onClick={onClose}
            className="p-1.5 rounded-xl text-slate-400 hover:text-slate-600 hover:bg-slate-100 transition"
            title="닫기"
          >
            <X className="w-5 h-5" />
          </button>
        </div>

        {notice && (
          <p className="mb-4 p-3 rounded-xl bg-slate-50 text-xs font-semibold text-slate-600">{notice}</p>
        )}

        {status && (
          <div className="space-y-5">
            {/* 1. 알림 접근 권한 */}
            {status.hasAccess ? (
              <div className="flex items-center gap-2 text-xs font-bold text-emerald-600">
                <CheckCircle2 className="w-4 h-4" />
                알림 접근이 허용되어 있습니다
              </div>
            ) : (
              <div className="p-4 rounded-2xl bg-amber-50 border border-amber-100 space-y-3">
                <p className="flex items-start gap-2 text-xs font-semibold text-amber-800">
                  <AlertTriangle className="w-4 h-4 shrink-0" />
                  알림 접근을 허용해야 동작합니다. 아래에서 고른 앱의 알림만 읽습니다.
                </p>
                <button
                  onClick={() => AutoRecord.openAccessSettings()}
                  className="w-full py-2 rounded-xl bg-indigo-600 hover:bg-indigo-700 text-white font-bold text-xs transition"
                >
                  알림 접근 허용하러 가기
                </button>
              </div>
            )}

            {!status.hasSession && (
              <div className="p-4 rounded-2xl bg-amber-50 border border-amber-100 space-y-3">
                <p className="flex items-start gap-2 text-xs font-semibold text-amber-800">
                  <AlertTriangle className="w-4 h-4 shrink-0" />
                  자동 등록용 로그인이 풀렸습니다. 다시 로그인하면 밀린 거래까지 등록됩니다.
                </p>
                <button
                  onClick={signOut}
                  className="w-full py-2 rounded-xl bg-indigo-600 hover:bg-indigo-700 text-white font-bold text-xs transition"
                >
                  다시 로그인하기
                </button>
              </div>
            )}

            {/* 2. 켜기/끄기 */}
            <button
              role="switch"
              aria-checked={status.enabled}
              onClick={() => save({ enabled: !status.enabled })}
              disabled={!status.enabled && status.apps.length === 0}
              className={`w-full flex items-center justify-between gap-3 p-4 rounded-2xl border text-left transition disabled:opacity-50 ${
                status.enabled ? 'bg-indigo-50 border-indigo-100' : 'bg-slate-50 border-slate-200'
              }`}
            >
              <span>
                <span className={`block text-sm font-bold ${status.enabled ? 'text-indigo-700' : 'text-slate-700'}`}>
                  {status.enabled ? '자동 등록 켜짐' : '자동 등록 꺼짐'}
                </span>
                <span className="block mt-0.5 text-[11px] text-slate-500">
                  {status.enabled
                    ? '고른 앱의 알림을 가계부에 등록합니다'
                    : status.apps.length === 0
                      ? '아래에서 감지할 앱을 먼저 추가해주세요'
                      : '누르면 켜집니다. 지금은 등록하지 않습니다'}
                </span>
              </span>
              <span
                className={`relative w-12 h-7 rounded-full shrink-0 transition-colors ${
                  status.enabled ? 'bg-indigo-600' : 'bg-slate-300'
                }`}
              >
                <span
                  className={`absolute top-1 left-1 w-5 h-5 rounded-full bg-white shadow-sm transition-transform ${
                    status.enabled ? 'translate-x-5' : ''
                  }`}
                />
              </span>
            </button>

            {/* 3. 감지할 앱 */}
            <section className="space-y-2">
              <h4 className="text-xs font-bold text-slate-600">감지할 앱과 계좌</h4>
              {status.apps.map(app => (
                <div key={app.packageName} className="flex items-center gap-2">
                  <span className="flex-1 min-w-0 truncate text-sm font-semibold text-slate-800">
                    {app.label}
                  </span>
                  <select
                    value={app.account}
                    onChange={e => changeAccount(app.packageName, e.target.value as AutoRecordAccount)}
                    className="px-2 py-1.5 rounded-lg bg-slate-50 border border-slate-200 text-xs font-semibold text-slate-700"
                  >
                    {AUTO_RECORD_ACCOUNTS.map(a => (
                      <option key={a.value} value={a.value}>
                        {a.label}
                      </option>
                    ))}
                  </select>
                  <button
                    onClick={() => save({ apps: status.apps.filter(a => a.packageName !== app.packageName) })}
                    className="p-1.5 rounded-lg text-slate-400 hover:text-rose-600 hover:bg-rose-50 transition"
                    title={`${app.label} 빼기`}
                  >
                    <Trash2 className="w-4 h-4" />
                  </button>
                </div>
              ))}
              <div className="flex items-center gap-2 px-3 py-2 rounded-xl border border-dashed border-slate-300">
                <Plus className="w-4 h-4 text-slate-400 shrink-0" />
                <select
                  value=""
                  onChange={e => addApp(e.target.value)}
                  className="flex-1 min-w-0 bg-transparent text-xs font-semibold text-slate-600 outline-none"
                >
                  <option value="">앱 추가</option>
                  {addableApps.map(app => (
                    <option key={app.packageName} value={app.packageName}>
                      {app.label}
                    </option>
                  ))}
                </select>
              </div>
              <p className="text-[11px] text-slate-400">
                문자·카카오톡은 &lsquo;문구로 판별&rsquo;로 두세요. 은행 알림만 골라 읽고 대화는 저장하지 않습니다.
                토스·삼성 월렛은 한 계좌에만 연결해 쓴다면 그 계좌를 직접 고르는 편이 정확합니다.
              </p>
            </section>

            {/* 4. 내 계좌 간 이체 */}
            <section className="space-y-2">
              <h4 className="text-xs font-bold text-slate-600">내 계좌 이체로 볼 단어 (쉼표로 구분)</h4>
              <form
                onSubmit={e => {
                  e.preventDefault();
                  saveWords();
                }}
                className="space-y-2"
              >
                <input
                  value={wordsInput}
                  onChange={e => {
                    setWordsInput(e.target.value);
                    setIsWordsSaved(false);
                  }}
                  enterKeyHint="done"
                  className="w-full px-3 py-2 rounded-xl bg-white border border-slate-200 text-slate-800 text-sm outline-none focus:border-indigo-500"
                />
                <div className="flex items-center justify-between gap-3">
                  <p
                    role="status"
                    className={`text-[11px] ${
                      hasUnsavedWords
                        ? 'font-semibold text-amber-700'
                        : isWordsSaved
                          ? 'font-semibold text-emerald-600'
                          : 'text-slate-400'
                    }`}
                  >
                    {hasUnsavedWords
                      ? '아직 저장하지 않았습니다. 저장을 눌러주세요.'
                      : isWordsSaved
                        ? '저장했습니다.'
                        : '상대방에 이 단어가 있으면 등록하지 않습니다. 본인 이름을 추가해두세요.'}
                  </p>
                  <button
                    type="submit"
                    disabled={!hasUnsavedWords}
                    className="px-4 py-2 rounded-xl bg-indigo-600 text-white text-xs font-bold shrink-0 transition disabled:bg-slate-100 disabled:text-slate-400"
                  >
                    저장
                  </button>
                </div>
              </form>
            </section>

            {/* 5. 처리 기록 */}
            <section className="space-y-2">
              <div className="flex justify-between items-center">
                <h4 className="text-xs font-bold text-slate-600">처리 기록 (이 휴대폰에만 저장)</h4>
                <div className="flex gap-1">
                  {hasUnsent && (
                    <button onClick={retry} className="p-1.5 rounded-lg text-indigo-600" title="다시 전송">
                      <RefreshCw className="w-4 h-4" />
                    </button>
                  )}
                  {status.log.length > 0 && (
                    <>
                      <button onClick={copyLog} className="p-1.5 rounded-lg text-slate-500" title="기록 복사">
                        <Copy className="w-4 h-4" />
                      </button>
                      <button onClick={clearLog} className="p-1.5 rounded-lg text-slate-500" title="기록 지우기">
                        <Trash2 className="w-4 h-4" />
                      </button>
                    </>
                  )}
                </div>
              </div>
              {status.log.length === 0 && (
                <p className="text-xs text-slate-400">아직 처리한 알림이 없습니다.</p>
              )}
              {status.log.map(entry => (
                <details key={entry.id} className="p-3 rounded-xl bg-slate-50 text-xs">
                  <summary className="flex items-center gap-2 cursor-pointer list-none">
                    <span
                      className={`px-2 py-0.5 rounded-full text-[10px] font-bold shrink-0 ${STATUS_LABELS[entry.status].className}`}
                    >
                      {STATUS_LABELS[entry.status].label}
                    </span>
                    <span className="flex-1 min-w-0 truncate font-semibold text-slate-700">
                      {entry.memo || entry.title || entry.appLabel}
                    </span>
                    {entry.amount > 0 && (
                      <span className="font-mono font-bold text-slate-800 shrink-0">
                        {(entry.status === 'saved' || entry.status === 'pending') &&
                          (entry.type === 'income' ? '+' : '-')}
                        {entry.amount.toLocaleString()}원
                      </span>
                    )}
                  </summary>
                  <div className="mt-2 space-y-1 text-slate-500 break-words">
                    <p>
                      {formatTime(entry.postedAt)} · {entry.appLabel} · {entry.account}
                      {entry.detail && ` · ${entry.detail}`}
                    </p>
                    <p className="whitespace-pre-wrap">
                      {entry.title}
                      {'\n'}
                      {entry.text}
                    </p>
                  </div>
                </details>
              ))}
            </section>
          </div>
        )}
      </div>
    </div>
  );
};
