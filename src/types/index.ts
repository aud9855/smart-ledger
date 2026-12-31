export type TransactionType = 'expense' | 'income';

/** 돈이 나가고 들어오는 계좌 (계좌별 이번 달 합계 단위). 순서가 화면 표시 순서 */
export const PAYMENT_METHODS = ['우체국', '신한', '카카오페이', '현금'] as const;

export type PaymentMethod = (typeof PAYMENT_METHODS)[number];

/**
 * 내 계좌끼리 옮긴 돈: 보낸 계좌에는 지출, 받은 계좌에는 수입으로 넣는다.
 * 계좌 카드에만 반영하고 총 수입·지출·예산·분류별 합계에서는 뺀다.
 */
export const TRANSFER_CATEGORIES = { expense: '계좌 이체(보냄)', income: '계좌 이체(받음)' } as const;

export function isTransfer(t: { category_name: string }): boolean {
  return t.category_name === TRANSFER_CATEGORIES.expense || t.category_name === TRANSFER_CATEGORIES.income;
}

export interface Category {
  id: string;
  name: string;
  type: TransactionType;
  icon: string;
  color: string;
  order_num: number;
  created_at?: string;
}

export interface Transaction {
  id: string;
  type: TransactionType;
  amount: number;
  category_id?: string | null;
  category_name: string;
  payment_method: string; // 새 거래는 PaymentMethod, 예전 거래는 '토스'·'체크카드' 등이 남아 있을 수 있음
  memo: string;
  transacted_at: string;
  created_at?: string;
}

export interface Budget {
  id: string;
  month: string; // 'YYYY-MM'
  target_amount: number;
  created_at?: string;
}

export interface MonthlyStats {
  totalExpense: number;
  totalIncome: number;
  netSavings: number;
  dailyAverageExpense: number;
  categoryBreakdown: {
    categoryName: string;
    amount: number;
    color: string;
    percentage: number;
  }[];
  dailyTrend: {
    day: string; // 'YYYY-MM-DD' or 'DD일'
    expense: number;
    income: number;
  }[];
}
