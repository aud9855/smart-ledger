-- ==============================================================
-- Smart Ledger 접근 제한 되돌리기 (schema_auth.sql 취소)
--
-- 주의: 실행하면 앱에 들어 있는 공개 키만으로 누구나 거래 내역을
-- 읽고 고칠 수 있다. 로그인이 안 될 때 잠깐만 쓰고, 원인을 해결하면
-- schema_auth.sql을 다시 실행한다. 거래 데이터는 바뀌지 않는다.
-- ==============================================================

begin;

do $$
declare
  v_table text;
begin
  foreach v_table in array array['categories', 'transactions', 'budgets', 'accounts', 'payday_overrides'] loop
    continue when to_regclass('public.' || v_table) is null;
    execute format('drop policy if exists "Ledger owner only" on public.%I', v_table);
    execute format('drop policy if exists "Allow all operations on %s" on public.%I', v_table, v_table);
    execute format(
      'create policy "Allow all operations on %s" on public.%I for all using (true) with check (true)',
      v_table, v_table
    );
  end loop;
end $$;

commit;
