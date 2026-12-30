-- 16: security hardening, batch 1 (items 1,2,4,5,7,9). Safe to re-run.
-- Old app versions keep working: no column is removed, no signature is changed for the client.

-- ===== 4) Device termination that really ends the session ===================================
-- The Supabase session id of each device lives in a private table (never exposed to the client).
create table if not exists private.device_auth (
  row_id uuid primary key references public.device_sessions(id) on delete cascade,
  auth_session_id uuid
);
alter table private.device_auth enable row level security;

create or replace function private.guard_device_after_insert() returns trigger
language plpgsql security definer set search_path = '' as $$
declare sid uuid := nullif((select auth.jwt()) ->> 'session_id', '')::uuid;
begin
  if (select auth.uid()) = new.owner_id and sid is not null then
    insert into private.device_auth(row_id, auth_session_id) values (new.id, sid)
    on conflict (row_id) do update set auth_session_id = excluded.auth_session_id;
  end if;
  return new;
end $$;

create or replace function private.guard_device_update() returns trigger
language plpgsql security definer set search_path = '' as $$
declare sid uuid := nullif((select auth.jwt()) ->> 'session_id', '')::uuid; cur uuid;
        mine boolean := (select auth.uid()) = old.owner_id;
begin
  select auth_session_id into cur from private.device_auth where row_id = old.id;
  if new.is_terminated is distinct from old.is_terminated then
    if new.is_terminated then
      -- ending a device: not from the same session; its login session is deleted for real
      if sid is not null and sid is not distinct from cur then
        raise exception 'cannot terminate own session' using errcode = '42501'; end if;
      if cur is not null then delete from auth.sessions where id = cur and user_id = old.owner_id; end if;
    elsif mine then
      -- re-enabling: only from a NEW login (the old session is gone), never from the ended one
      if sid is null or sid is not distinct from cur then
        raise exception 'device terminated' using errcode = '42501'; end if;
      insert into private.device_auth(row_id, auth_session_id) values (old.id, sid)
      on conflict (row_id) do update set auth_session_id = excluded.auth_session_id;
    end if;
  elsif mine and not new.is_terminated and sid is not null
        and new.last_active_at is distinct from old.last_active_at then
    insert into private.device_auth(row_id, auth_session_id) values (old.id, sid)
    on conflict (row_id) do update set auth_session_id = excluded.auth_session_id;
  end if;
  return new;
end $$;

drop trigger if exists device_sessions_auth_ins on public.device_sessions;
create trigger device_sessions_auth_ins after insert on public.device_sessions
  for each row execute function private.guard_device_after_insert();
drop trigger if exists device_sessions_guard on public.device_sessions;
create trigger device_sessions_guard before update on public.device_sessions
  for each row execute function private.guard_device_update();

-- ===== 1) WhatsApp queue: an employee can only message the shop's own customers/suppliers =====
create or replace function private.guard_wa_outbox() returns trigger
language plpgsql security definer set search_path = '' as $$
declare l public.employee_links; d text; ok boolean;
begin
  select * into l from public.employee_links where employee_id = (select auth.uid());
  if not found then return new; end if;                 -- owner / web: unchanged
  if not l.active then raise exception 'inactive' using errcode = '42501'; end if;
  d := regexp_replace(coalesce(new.phone, ''), '\D', '', 'g');
  if char_length(d) < 8 or char_length(d) > 15 then raise exception 'bad phone' using errcode = '42501'; end if;
  if char_length(coalesce(new.text, '')) not between 1 and 1500 then raise exception 'bad text' using errcode = '42501'; end if;
  select exists (select 1 from public.debtors x where x.owner_id = l.owner_id and x.deleted_at is null
                   and right(regexp_replace(coalesce(x.phone, ''), '\D', '', 'g'), 8) = right(d, 8))
      or exists (select 1 from public.suppliers x where x.owner_id = l.owner_id and x.deleted_at is null
                   and right(regexp_replace(coalesce(x.phone, ''), '\D', '', 'g'), 8) = right(d, 8))
    into ok;
  if not ok then raise exception 'unknown recipient' using errcode = '42501'; end if;
  if (select count(*) from public.wa_outbox o where o.owner_id = l.owner_id and o.created_at > now() - interval '1 hour') >= 200 then
    raise exception 'rate limit' using errcode = '42501'; end if;
  new.status := 'pending'; new.sent_at := null;
  return new;
end $$;
drop trigger if exists wa_outbox_guard on public.wa_outbox;
create trigger wa_outbox_guard before insert on public.wa_outbox
  for each row execute function private.guard_wa_outbox();

-- ===== 2) Reading is also limited by employee permissions (not only in the app screens) =======
drop policy suppliers_select on public.suppliers;
create policy suppliers_select on public.suppliers for select to authenticated
  using (owner_id = (select private.shop_owner()) and (private.emp_can('parties') or private.emp_can('supplier_tx')));
drop policy supplier_transactions_select on public.supplier_transactions;
create policy supplier_transactions_select on public.supplier_transactions for select to authenticated
  using (owner_id = (select private.shop_owner()) and (private.emp_can('supplier_tx') or private.emp_can('del_supplier_debt')));
drop policy records_select on public.records;
create policy records_select on public.records for select to authenticated
  using (owner_id = (select private.shop_owner())
         and (kind not in ('expense', 'purchase') or private.emp_can('reports') or private.emp_can('goods')));

-- ===== 5) A push token of a recently active device cannot be taken over by another account =====
create or replace function public.register_push_token(p_device text, p_token text) returns void
language plpgsql security definer set search_path = 'public' as $$
begin
  if auth.uid() is null then raise exception 'forbidden' using errcode = '42501'; end if;
  if p_device is null or char_length(p_device) not between 3 and 100
     or p_token is null or char_length(p_token) not between 20 and 400 then
    raise exception 'bad_input' using errcode = '22023';
  end if;
  insert into public.push_tokens(device_id, user_id, token, updated_at)
  values (p_device, auth.uid(), p_token, now())
  on conflict (device_id) do update
    set user_id = excluded.user_id, token = excluded.token, updated_at = now()
    where public.push_tokens.user_id = excluded.user_id
       or public.push_tokens.updated_at < now() - interval '30 days';
end $$;

-- ===== 7) Login throttle with an adjustable limit (default unchanged = 8 / 10 min) ============
create or replace function public.emp_throttle(k text, lim int default 8) returns boolean
language plpgsql security definer set search_path = '' as $$
declare n int;
begin
  delete from private.emp_attempts where at < now() - interval '1 day';
  select count(*) into n from private.emp_attempts where key = k and at > now() - interval '10 minutes';
  if n >= lim then return false; end if;
  insert into private.emp_attempts(key) values (k);
  return true;
end $$;
drop function if exists public.emp_throttle(text);
revoke all on function public.emp_throttle(text, int) from public, anon, authenticated;

-- ===== 9) Employee limit per shop, set from the admin app (default 10) ========================
alter table public.licenses add column if not exists max_employees int not null default 10
  check (max_employees between 0 and 500);

create or replace function public.admin_set_max_employees(p_owner uuid, p_max int) returns void
language plpgsql security definer set search_path = '' as $$
begin
  if not private.is_admin() then raise exception 'forbidden' using errcode = '42501'; end if;
  if p_max is null or p_max < 0 or p_max > 500 then raise exception 'bad value'; end if;
  update public.licenses set max_employees = p_max where owner_id = p_owner;
  if not found then raise exception 'license not found'; end if;
end $$;
revoke all on function public.admin_set_max_employees(uuid, int) from public, anon;
grant execute on function public.admin_set_max_employees(uuid, int) to authenticated;

-- admin_shops now also returns the employee limit and the active employee count
create or replace function public.admin_shops() returns jsonb
language plpgsql stable security definer set search_path = '' as $$
begin
  if not private.is_admin() then raise exception 'forbidden' using errcode = '42501'; end if;
  return coalesce((
    select jsonb_agg(q.x order by q.x->>'created_at' desc) from (
      select jsonb_build_object(
        'owner_id', s.owner_id, 'shop_code', s.shop_code, 'store_name', s.store_name,
        'owner_name', s.owner_name, 'phone', s.phone, 'created_at', s.created_at,
        'email', u.email,
        'telegram', coalesce(s.telegram_chat_id, '') <> '',
        'plan', l.plan, 'expires_at', l.expires_at, 'activated_at', l.activated_at,
        'admin_notes', l.admin_notes,
        'max_employees', l.max_employees,
        'employees', (select count(*) from public.employee_links e where e.owner_id = s.owner_id and e.active),
        'debtors', (select count(*) from public.debtors d where d.owner_id = s.owner_id and d.deleted_at is null),
        'devices', (select count(*) from public.device_sessions v where v.owner_id = s.owner_id and v.deleted_at is null and not v.is_terminated),
        'last_active', (select max(v.last_active_at) from public.device_sessions v where v.owner_id = s.owner_id)
      ) as x
      from public.shops s
      left join public.licenses l on l.owner_id = s.owner_id
      left join auth.users u on u.id = s.owner_id
    ) q), '[]'::jsonb);
end $$;

-- ROLLBACK: drop triggers wa_outbox_guard / device_sessions_guard / device_sessions_auth_ins; restore the
-- old *_select policies from 13_employees.sql; restore register_push_token from 12; drop admin_set_max_employees.
