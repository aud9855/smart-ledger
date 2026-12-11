import { createClient, isAuthApiError, isAuthRetryableFetchError } from '@supabase/supabase-js';
import { supabase, supabaseUrl, supabaseAnonKey } from './supabase';
import { AutoRecord, isAutoRecordSupported, syncAutoRecordConnection } from './autoRecord';

export const PIN_KEY = 'smart_ledger_pin';

function toMessage(error: unknown): string {
  if (isAuthRetryableFetchError(error)) return '인터넷 연결을 확인한 뒤 다시 시도해주세요.';
  if (isAuthApiError(error)) {
    if (error.code === 'invalid_credentials') return '이메일 또는 비밀번호가 맞지 않습니다.';
    if (error.code === 'email_not_confirmed') return '이메일 인증이 끝나지 않은 계정입니다.';
    if (error.status === 429) return '시도가 너무 많습니다. 잠시 후 다시 시도해주세요.';
  }
  return '로그인하지 못했습니다. 잠시 후 다시 시도해주세요.';
}

/** 실패하면 화면에 보여줄 한국어 메시지를 담은 Error를 던진다 */
export async function signIn(email: string, password: string): Promise<void> {
  // 화면이 가계부로 넘어가기 전에 알림 서비스부터 연결한다
  const { error } = isAutoRecordSupported
    ? await signInWithAutoRecord(email, password)
    : await supabase.auth.signInWithPassword({ email, password });
  if (error) {
    console.error('로그인 실패:', error);
    throw new Error(toMessage(error));
  }
}

/**
 * 알림 서비스에는 화면과 별도의 로그인 세션을 준다.
 * 갱신 토큰은 한 번만 쓸 수 있어서, 같은 세션을 나눠 쓰면 서로 로그아웃시킬 수 있다.
 */
async function signInWithAutoRecord(email: string, password: string) {
  const serviceClient = createClient(supabaseUrl, supabaseAnonKey, {
    auth: {
      persistSession: false,
      autoRefreshToken: false,
      detectSessionInUrl: false,
      storageKey: 'smart-ledger-auto-record',
    },
  });
  const { data, error } = await serviceClient.auth.signInWithPassword({ email, password });
  if (error) return { error };
  try {
    await syncAutoRecordConnection();
    await AutoRecord.setSession({
      accessToken: data.session.access_token,
      refreshToken: data.session.refresh_token,
      expiresAt: data.session.expires_at ?? 0,
    });
  } catch (err) {
    // 가계부 사용은 막지 않는다. 자동 등록 화면에 다시 로그인하라는 안내가 나온다
    console.error('알림 자동 등록 로그인 연결 실패:', err);
  }
  return supabase.auth.signInWithPassword({ email, password });
}

/**
 * 이 기기에서만 로그아웃하고 PIN도 지운다 (다시 들어오려면 비밀번호가 필요).
 * 오프라인 등으로 실패하면 알려주고 로그인과 PIN을 모두 그대로 둔다.
 */
export async function signOut(): Promise<void> {
  // 기본값(global)은 다른 기기까지 모두 로그아웃시키므로 local을 쓴다
  // 서버 오류가 나도 기기의 로그인은 지워질 수 있어, 오류 대신 SIGNED_OUT 이벤트로 판단한다
  let isSignedOut = false;
  const { data } = supabase.auth.onAuthStateChange(event => {
    if (event === 'SIGNED_OUT') isSignedOut = true;
  });
  const { error } = await supabase.auth.signOut({ scope: 'local' });
  data.subscription.unsubscribe();
  if (error) console.error('로그아웃 오류:', error);
  if (!isSignedOut) {
    alert('로그아웃하지 못했습니다. 인터넷 연결을 확인한 뒤 다시 시도해주세요.');
    return;
  }
  // 로그인이 유지된 채 PIN만 지워지면 잠금을 우회할 수 있으므로 반드시 로그아웃 성공 후에 지운다
  localStorage.removeItem(PIN_KEY);
  if (!isAutoRecordSupported) return;
  try {
    await AutoRecord.clearSession();
  } catch (err) {
    console.error('알림 자동 등록 로그아웃 실패:', err);
  }
}
