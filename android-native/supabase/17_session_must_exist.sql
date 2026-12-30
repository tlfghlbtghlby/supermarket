-- 17: a login token stops working the moment its session is deleted (device terminated, employee stopped,
-- password reset, sign-out everywhere). Before this, the token kept working until it expired (about an hour).
-- A token without a session_id claim keeps the old behaviour. Tested on live sessions inside a rolled-back transaction.

create or replace function private.shop_owner() returns uuid
language sql stable security definer set search_path = '' as $$
  select case
    when nullif((select auth.jwt()) ->> 'session_id', '') is not null
         and not exists (select 1 from auth.sessions s where s.id = nullif((select auth.jwt()) ->> 'session_id', '')::uuid)
    then null
    else coalesce(
      (select l.owner_id from public.employee_links l where l.employee_id = (select auth.uid()) and l.active),
      (select auth.uid()))
  end;
$$;

create or replace function private.is_admin() returns boolean
language sql stable security definer set search_path = '' as $$
  select exists (select 1 from private.app_admins where user_id = (select auth.uid()))
     and not (nullif((select auth.jwt()) ->> 'session_id', '') is not null
              and not exists (select 1 from auth.sessions s where s.id = nullif((select auth.jwt()) ->> 'session_id', '')::uuid));
$$;

-- ROLLBACK: restore the two definitions from 13_employees.sql / the original app_admins check:
--   shop_owner: select coalesce((select l.owner_id from public.employee_links l where l.employee_id = (select auth.uid()) and l.active), (select auth.uid()));
--   is_admin:   select exists (select 1 from private.app_admins where user_id = (select auth.uid()));
