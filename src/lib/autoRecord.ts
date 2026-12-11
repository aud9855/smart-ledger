import { Capacitor, registerPlugin } from '@capacitor/core';
import { PaymentMethod } from '../types';

// ==========================================
// 알림 자동 등록 (안드로이드 앱 전용)
// 실제 감지와 전송은 android/.../autorecord 의 네이티브 서비스가 하고,
// 여기서는 설정과 처리 기록만 주고받는다.
// ==========================================

/** 'auto'는 문자·카카오톡·토스·삼성 월렛처럼 여러 은행 알림이 섞여 오는 앱 (문구를 보고 계좌 판별) */
export type AutoRecordAccount = Exclude<PaymentMethod, '현금'> | 'auto';

export const AUTO_RECORD_ACCOUNTS: { value: AutoRecordAccount; label: string }[] = [
  { value: '우체국', label: '우체국' },
  { value: '신한', label: '신한' },
  { value: '카카오페이', label: '카카오페이' },
  { value: 'auto', label: '문구로 판별' },
];

export interface AutoRecordApp {
  packageName: string;
  label: string;
  account: AutoRecordAccount;
}

export type AutoRecordLogStatus =
  | 'saved'
  | 'duplicate'
  | 'pending'
  | 'failed'
  | 'transfer'
  | 'canceled'
  | 'ignored'
  | 'unknown';

export interface AutoRecordLogEntry {
  id: string;
  postedAt: number;
  appLabel: string;
  account: string;
  title: string;
  text: string;
  type: 'income' | 'expense';
  amount: number;
  memo: string;
  status: AutoRecordLogStatus;
  detail: string;
}

export interface AutoRecordSettings {
  enabled: boolean;
  apps: AutoRecordApp[];
  transferWords: string[];
}

export interface AutoRecordStatus extends AutoRecordSettings {
  hasAccess: boolean;
  hasSession: boolean; // false면 다시 로그인해야 전송됨
  log: AutoRecordLogEntry[];
}

interface AutoRecordPlugin {
  setConnection(options: { url: string; apiKey: string }): Promise<void>;
  setSession(options: { accessToken: string; refreshToken: string; expiresAt: number }): Promise<void>;
  clearSession(): Promise<void>;
  getStatus(): Promise<AutoRecordStatus>;
  saveSettings(settings: AutoRecordSettings): Promise<void>;
  listApps(): Promise<{ apps: { packageName: string; label: string }[] }>;
  openAccessSettings(): Promise<void>;
  retry(): Promise<void>;
  clearLog(): Promise<void>;
}

export const AutoRecord = registerPlugin<AutoRecordPlugin>('AutoRecord');

/** 안드로이드 앱(APK)에서만 true. 웹·PWA·PC에서는 알림을 읽을 수 없다 */
export const isAutoRecordSupported = Capacitor.isPluginAvailable('AutoRecord');

/** 알림 서비스가 화면 없이도 저장할 수 있도록 Supabase 연결 정보를 넘긴다 */
export async function syncAutoRecordConnection(): Promise<void> {
  if (!isAutoRecordSupported) return;
  try {
    await AutoRecord.setConnection({
      url: import.meta.env.VITE_SUPABASE_URL || '',
      apiKey: import.meta.env.VITE_SUPABASE_ANON_KEY || '',
    });
  } catch (err) {
    console.error('자동 등록 연결 정보 전달 실패:', err);
  }
}

/** 앱 이름으로 연결할 계좌를 추측 (틀리면 사용자가 바꾼다) */
export function guessAccount(appLabel: string): AutoRecordAccount {
  if (appLabel.includes('우체국')) return '우체국';
  if (appLabel.includes('신한')) return '신한';
  if (appLabel.includes('카카오페이')) return '카카오페이';
  return 'auto';
}

/** 다른 곳에 붙여넣을 수 있도록 계좌번호·전화번호처럼 보이는 숫자를 가린다 (쉼표가 있는 금액은 유지) */
export function maskNumbers(text: string): string {
  return text.replace(/[0-9*xX]+(?:-[0-9*xX]+)+|(?<![0-9,])[0-9]{7,}(?!원)/g, match =>
    match.replace(/[0-9]/g, '*')
  );
}
