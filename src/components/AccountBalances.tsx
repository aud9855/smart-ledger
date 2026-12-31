import React, { useMemo } from 'react';
import { Transaction, PAYMENT_METHODS } from '../types';
import { Wallet } from 'lucide-react';

interface AccountBalancesProps {
  transactions: Transaction[]; // 지금 보고 있는 기간의 거래
  compact?: boolean; // 모바일용 촘촘한 레이아웃
}

const ACCOUNT_COLORS: Record<string, string> = {
  우체국: 'bg-rose-500',
  신한: 'bg-blue-600',
  카카오페이: 'bg-yellow-400',
  현금: 'bg-emerald-500',
};

/**
 * 계좌별 이번 기간 수입−지출. 기간이 바뀌면 모든 계좌가 0원에서 다시 시작한다.
 * (실제 통장 잔액은 따로 기록하지 않는다)
 */
export const AccountBalances: React.FC<AccountBalancesProps> = ({ transactions, compact }) => {
  const accounts = useMemo(() => {
    const sums = new Map<string, number>(PAYMENT_METHODS.map(name => [name, 0]));
    for (const t of transactions) {
      const sign = t.type === 'income' ? 1 : -1;
      sums.set(t.payment_method, (sums.get(t.payment_method) ?? 0) + sign * t.amount);
    }
    const used = new Set(transactions.map(t => t.payment_method));
    // 현금처럼 이번 기간에 안 쓴 기본 계좌는 0원이어도 보여주되, 목록 밖 계좌는 쓴 경우만
    return [...sums.entries()]
      .filter(([name]) => (PAYMENT_METHODS as readonly string[]).includes(name) || used.has(name))
      .map(([name, amount]) => ({ name, amount }));
  }, [transactions]);

  const total = accounts.reduce((sum, a) => sum + a.amount, 0);
  const money = (n: number) => `${n > 0 ? '+' : n < 0 ? '-' : ''}${Math.abs(n).toLocaleString()}원`;
  const color = (n: number) => (n > 0 ? 'text-emerald-600' : n < 0 ? 'text-rose-600' : 'text-slate-800');

  return (
    <div className={`rounded-3xl bg-white border border-slate-100 shadow-sm ${compact ? 'p-4' : 'p-5'}`}>
      {/* 이번 기간 전체 */}
      <div className="flex items-center gap-3 min-w-0">
        <div className="w-10 h-10 rounded-2xl bg-indigo-50 text-indigo-600 flex items-center justify-center shrink-0">
          <Wallet className="w-5 h-5" />
        </div>
        <div className="min-w-0">
          <span className="text-xs font-bold text-slate-400 block">이번 달 계좌별 (매달 0원부터)</span>
          <span className={`font-black font-mono block truncate ${compact ? 'text-xl' : 'text-2xl'} ${color(total)}`}>
            {money(total)}
          </span>
        </div>
      </div>

      {/* 계좌별 */}
      <div className={`mt-4 grid gap-2 ${compact ? 'grid-cols-2' : 'grid-cols-2 lg:grid-cols-4'}`}>
        {accounts.map(a => (
          <div key={a.name} className="p-3 rounded-2xl bg-slate-50 border border-slate-100 min-w-0">
            <div className="flex items-center gap-1.5">
              <span className={`w-2 h-2 rounded-full shrink-0 ${ACCOUNT_COLORS[a.name] || 'bg-slate-400'}`} />
              <span className="text-xs font-semibold text-slate-500 truncate">{a.name}</span>
            </div>
            <span className={`mt-0.5 text-sm font-bold font-mono block truncate ${color(a.amount)}`}>
              {money(a.amount)}
            </span>
          </div>
        ))}
      </div>
    </div>
  );
};
