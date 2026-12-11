-- ==============================================================
-- Smart Ledger 접근 제한: 로그인한 가계부 주인만 읽고 쓸 수 있게 잠근다
--
-- 실행 전 (LOGIN_GUIDE.md 참고):
--   1) Supabase -> Authentication -> Users에서 내 계정 1개를 만든다
--   2) 로그인 기능이 들어간 새 앱을 모든 기기에 설치하고 로그인해 본다
-- 그다음 Supabase 대시보드 -> SQL Editor -> [Run] 실행
--
-- * 다른 schema_*.sql을 모두 실행한 뒤 마지막에 실행한다 (여러 번 실행해도 안전)
-- * 계정이 없거나 2개 이상이면 아무것도 바꾸지 않고 오류로 멈춘다
-- * 되돌리기: schema_auth_rollback.sql
-- ==============================================================

begin;

-- API로 노출되지 않는 스키마에 주인 정보를 둔다
create schema if not exists private;
revoke all on schema private from public;
grant usage on schema private to authenticated;

create table if not exists private.ledger_owner (
    only_one boolean primary key default true check (only_one), -- 주인은 한 명만
    user_id uuid not null references auth.users(id) on delete cascade
);

-- 주인 등록: 이미 있으면 그대로 두고, 없으면 유일한 계정을 주인으로 정한다
do $$
declare
  v_user_count integer;
begin
  if exists (select 1 from private.ledger_owner) then
    return;
  end if;

  select count(*) into v_user_count from auth.users;
  if v_user_count = 0 then
    raise exception '계정이 없습니다. Authentication -> Users에서 내 계정을 먼저 만든 뒤 다시 실행하세요. (변경된 내용 없음)';
  elsif v_user_count > 1 then
    raise exception '계정이 %개라 주인을 정할 수 없습니다. 내 계정만 남기고 다시 실행하세요. (변경된 내용 없음)', v_user_count;
  end if;

  insert into private.ledger_owner (user_id) select id from auth.users;
end $$;

-- 지금 요청한 사람이 주인인지 확인 (정책에서 사용)
create or replace function private.is_ledger_owner()
returns boolean
language sql
stable
security definer
set search_path = ''
as $$
  select exists (
    select 1 from private.ledger_owner where user_id = (select auth.uid())
  );
$$;
revoke all on function private.is_ledger_owner() from public;
grant execute on function private.is_ledger_owner() to authenticated;

-- 기존 정책을 모두 지우고(하나라도 남으면 그쪽으로 열림) 주인 전용 정책만 만든다
do $$
declare
  v_table text;
  v_policy record;
begin
  foreach v_table in array array['categories', 'transactions', 'budgets', 'accounts', 'payday_overrides'] loop
    -- 아직 실행하지 않은 선택 스키마의 테이블은 건너뛴다
    continue when to_regclass('public.' || v_table) is null;

    execute format('alter table public.%I enable row level security', v_table);
    for v_policy in
      select policyname from pg_policies where schemaname = 'public' and tablename = v_table
    loop
      execute format('drop policy %I on public.%I', v_policy.policyname, v_table);
    end loop;
    execute format(
      'create policy "Ledger owner only" on public.%I for all to authenticated '
      'using ((select private.is_ledger_owner())) with check ((select private.is_ledger_owner()))',
      v_table
    );
  end loop;

  -- 뷰가 조회하는 사람의 권한으로 실행되도록 보장 (아니면 잠금을 우회함)
  if to_regclass('public.account_balances') is not null then
    execute 'alter view public.account_balances set (security_invoker = true)';
  end if;
end $$;

commit;

-- 결과 확인: 모든 줄의 policy가 "Ledger owner only"이고 roles가 {authenticated}여야 한다
select tablename, policyname as policy, roles
from pg_policies
where schemaname = 'public'
order by tablename;
