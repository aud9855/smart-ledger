import React, { useEffect, useState } from 'react';
import { Loader2 } from 'lucide-react';
import { supabase } from '../lib/supabase';
import { signIn } from '../lib/auth';

/** 로그인한 경우에만 가계부(children)를 보여준다. 실제 차단은 DB의 RLS 정책(schema_auth.sql)이 한다 */
export const AuthGate: React.FC<{ children: React.ReactNode }> = ({ children }) => {
  const [isLoggedIn, setIsLoggedIn] = useState<boolean | null>(null); // null: 확인 중

  useEffect(() => {
    const { data } = supabase.auth.onAuthStateChange((_event, session) => setIsLoggedIn(!!session));
    return () => data.subscription.unsubscribe();
  }, []);

  if (isLoggedIn === null) {
    return (
      <div className="min-h-screen bg-slate-50 flex items-center justify-center">
        <Loader2 className="w-8 h-8 animate-spin text-indigo-600" />
      </div>
    );
  }
  return isLoggedIn ? <>{children}</> : <LoginScreen />;
};

const LoginScreen: React.FC = () => {
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [errorMsg, setErrorMsg] = useState('');
  const [isSubmitting, setIsSubmitting] = useState(false);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setIsSubmitting(true);
    setErrorMsg('');
    try {
      await signIn(email.trim(), password);
    } catch (err) {
      setErrorMsg((err as Error).message);
      setIsSubmitting(false);
    }
  };

  const inputClass =
    'w-full px-4 py-3 rounded-xl bg-white border border-slate-200 text-slate-800 text-base outline-none focus:border-indigo-500';

  return (
    <div className="min-h-screen bg-slate-50 flex items-center justify-center p-4">
      <form
        onSubmit={handleSubmit}
        className="bg-white rounded-3xl p-8 max-w-sm w-full shadow-xl border border-slate-100 space-y-4"
      >
        <div className="text-center mb-2">
          <img src="./icon.png" alt="" className="w-16 h-16 mx-auto mb-4 rounded-2xl" />
          <h1 className="text-xl font-bold text-slate-800">스마트 가계부</h1>
          <p className="text-sm text-slate-500 mt-1">로그인하면 이 기기에서 계속 유지됩니다</p>
        </div>

        <label className="block">
          <span className="block text-xs font-bold text-slate-600 mb-1">이메일</span>
          <input
            type="email"
            autoComplete="username"
            required
            value={email}
            onChange={e => setEmail(e.target.value)}
            className={inputClass}
          />
        </label>
        <label className="block">
          <span className="block text-xs font-bold text-slate-600 mb-1">비밀번호</span>
          <input
            type="password"
            autoComplete="current-password"
            required
            value={password}
            onChange={e => setPassword(e.target.value)}
            className={inputClass}
          />
        </label>

        {errorMsg && (
          <p role="alert" className="text-sm text-red-500 font-medium">
            {errorMsg}
          </p>
        )}

        <button
          type="submit"
          disabled={isSubmitting}
          className="w-full py-3 rounded-xl bg-indigo-600 hover:bg-indigo-700 text-white font-bold text-sm transition disabled:opacity-50"
        >
          {isSubmitting ? '로그인하는 중...' : '로그인'}
        </button>
      </form>
    </div>
  );
};
