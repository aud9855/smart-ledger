-- ==============================================================
-- Smart Ledger 계좌별 잔액 (우체국 / 신한 / 카카오페이 / 현금)
-- 잔액 = 기준 잔액(base_balance) + 기준 시각(base_at) 이후의 수입 - 지출
-- 앱에서 "잔액 맞추기"로 실제 잔액을 입력하면 base_balance와 base_at이 갱신된다.
-- 자동 충전: 카카오페이 잔액이 모자라면 모자란 만큼 우체국에서 옮겨온 것으로 계산한다 (수입·지출에는 넣지 않음).
-- Supabase 대시보드 -> SQL Editor -> [Run] 실행 (여러 번 실행해도 안전)
-- ==============================================================

create table if not exists public.accounts (
    name text primary key,               -- transactions.payment_method와 같은 값
    base_balance bigint not null default 0,
    base_at timestamptz not null default '1970-01-01T00:00:00Z',
    order_num integer not null default 0,
    created_at timestamptz default now()
);

insert into public.accounts (name, order_num)
values ('우체국', 1), ('신한', 2), ('카카오페이', 3), ('현금', 4)
on conflict (name) do nothing;

-- 잔액이 모자랄 때 부족한 금액을 자동으로 채워주는 계좌
alter table public.accounts
    add column if not exists auto_charge_from text references public.accounts (name);

update public.accounts set auto_charge_from = '우체국' where name = '카카오페이';

alter table public.accounts enable row level security;

-- 누구나 접근하던 예전 정책은 지우기만 한다. 주인만 허용하는 정책은 마지막에 schema_auth.sql로 만든다.
drop policy if exists "Allow all operations on accounts" on public.accounts;

-- 자동 충전 내역 뷰: 거래마다 잔액이 0 아래로 내려간 만큼을 충전액으로 본다
-- (security_invoker: 조회하는 사람의 RLS 권한으로 실행)
create or replace view public.account_auto_charges
with (security_invoker = true) as
with running as (
    select
        a.name,
        a.auto_charge_from,
        t.id,
        t.type,
        t.transacted_at,
        a.base_balance + sum(case when t.type = 'income' then t.amount else -t.amount end) over w as balance
    from public.accounts a
    join public.transactions t
        on t.payment_method = a.name
       and t.transacted_at >= a.base_at
    where a.auto_charge_from is not null
    -- 같은 시각이면 수입을 먼저 더해 불필요한 충전이 생기지 않게 한다
    window w as (partition by a.name order by t.transacted_at, t.type desc, t.id)
),
charged as (
    -- 지금까지 가장 많이 모자랐던 금액 = 누적 충전액
    select *, greatest(0, -min(balance) over w) as total
    from running
    window w as (partition by name order by transacted_at, type desc, id)
)
select
    name,
    auto_charge_from,
    transacted_at,
    (total - lag(total, 1, 0::numeric) over w)::bigint as amount
from charged
window w as (partition by name order by transacted_at, type desc, id);

-- 계좌별 현재 잔액 뷰
create or replace view public.account_balances
with (security_invoker = true) as
select
    a.name,
    a.base_balance,
    a.base_at,
    a.order_num,
    (
        a.base_balance
        + coalesce(t.total, 0)
        + coalesce((select sum(c.amount) from public.account_auto_charges c where c.name = a.name), 0)
        - coalesce((
            select sum(c.amount)
            from public.account_auto_charges c
            where c.auto_charge_from = a.name
              and c.transacted_at >= a.base_at -- 그 전에 빠진 돈은 기준 잔액에 이미 반영되어 있다
        ), 0)
    )::bigint as balance,
    coalesce(t.tx_count, 0) as tx_count
from public.accounts a
left join lateral (
    select
        sum(case when tx.type = 'income' then tx.amount else -tx.amount end) as total,
        count(*) as tx_count
    from public.transactions tx
    where tx.payment_method = a.name
      and tx.transacted_at >= a.base_at
) t on true;

-- 카카오페이 잔액을 맞추면 그 전의 충전 내역이 계산에서 빠지므로,
-- 우체국에서 이미 나간 충전액을 우체국 기준 잔액에 미리 반영해 둔다
create or replace function public.settle_auto_charges()
returns trigger
language plpgsql
set search_path = ''
as $$
begin
    update public.accounts source
    set base_balance = source.base_balance - coalesce((
        select sum(c.amount)
        from public.account_auto_charges c
        where c.name = old.name
          and c.transacted_at >= source.base_at
          and c.transacted_at < new.base_at
    ), 0)
    where source.name = old.auto_charge_from;
    return new;
end;
$$;

drop trigger if exists trg_settle_auto_charges on public.accounts;
create trigger trg_settle_auto_charges
before update of base_balance, base_at on public.accounts
for each row
when (old.auto_charge_from is not null)
execute function public.settle_auto_charges();

create index if not exists idx_transactions_payment_method on public.transactions (payment_method, transacted_at);

-- 적용 확인: 계좌별 현재 잔액과 자동 충전 계좌
select b.name, b.balance, a.auto_charge_from
from public.account_balances b
join public.accounts a using (name)
order by b.order_num;
