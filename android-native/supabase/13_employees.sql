-- Employees (applied 2026-12-26 as migration employees_v1). Every employee is a real auth user created only by the employee-admin edge function.
-- Every employee is a real auth user (created only by an edge function with the service role).
-- Data stays under the owner's owner_id; RLS maps the employee to his shop with private.shop_owner().

-- 1) Employee table (no client writes at all: only the edge function writes) ----------------
create table public.employee_links (
  employee_id uuid primary key references auth.users(id) on delete cascade,
  owner_id    uuid not null references auth.users(id) on delete cascade,
  name        text not null check (char_length(btrim(name)) between 1 and 80),
  phone       text check (phone is null or phone ~ '^[0-9+]{7,15}$'),
  manager     boolean not null default false,
  perms       jsonb   not null default '{}'::jsonb,
  active      boolean not null default true,
  created_at  timestamptz not null default now(),
  updated_at  timestamptz not null default now()
);
-- same number written differently (0770.., +964770.., 964770..) counts as the same number
create or replace function private.norm_phone(p text) returns text
language sql immutable set search_path = '' as $$
  select nullif(regexp_replace(regexp_replace(regexp_replace(coalesce(p,''), '[^0-9]', '', 'g'), '^00?964', ''), '^0+', ''), '');
$$;
create unique index employee_links_phone_uq on public.employee_links(private.norm_phone(phone)) where phone is not null;
create index employee_links_owner_idx on public.employee_links(owner_id);
alter table public.employee_links enable row level security;
create policy employee_links_select on public.employee_links for select to authenticated
  using (owner_id = (select auth.uid()) or employee_id = (select auth.uid()));
create trigger employee_links_updated_at before update on public.employee_links
  for each row execute function private.set_updated_at();

create or replace function private.employee_phone_not_owner() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
  if private.norm_phone(new.phone) is not null and exists
     (select 1 from public.shops s where private.norm_phone(s.phone) = private.norm_phone(new.phone)) then
    raise exception 'phone already used by a shop owner' using errcode = '23505'; end if;
  return new;
end $$;
create trigger employee_links_phone_chk before insert or update of phone on public.employee_links
  for each row execute function private.employee_phone_not_owner();

create or replace function private.shop_phone_not_employee() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
  if private.norm_phone(new.phone) is not null and exists
     (select 1 from public.employee_links l where private.norm_phone(l.phone) = private.norm_phone(new.phone)) then
    raise exception 'phone already used by an employee' using errcode = '23505'; end if;
  return new;
end $$;
create trigger shops_phone_chk before insert or update of phone on public.shops
  for each row execute function private.shop_phone_not_employee();

-- Permanent login code (the owner can view it again) -> readable only by the service role
create table private.employee_codes (
  employee_id uuid primary key references auth.users(id) on delete cascade,
  code text not null unique
);
alter table private.employee_codes enable row level security;

-- 2) Helpers -----------------------------------------------------------------------------------
-- The shop whose data the caller works on: his own id, or his owner's when he is an active employee.
create or replace function private.shop_owner() returns uuid
language sql stable security definer set search_path = '' as $$
  select coalesce(
    (select l.owner_id from public.employee_links l where l.employee_id = (select auth.uid()) and l.active),
    (select auth.uid()));
$$;

-- Owner: always true. Active employee: manager or the permission is on. Inactive employee: false.
create or replace function private.emp_can(p text) returns boolean
language sql stable security definer set search_path = '' as $$
  select case
    when not exists (select 1 from public.employee_links where employee_id = (select auth.uid())) then true
    else exists (select 1 from public.employee_links l
                 where l.employee_id = (select auth.uid()) and l.active
                   and (l.manager or coalesce((l.perms ->> p)::boolean, false)))
  end;
$$;

-- Existing function, changed: the licence checked is the shop's, not the employee's own.
create or replace function private.license_is_active() returns boolean
language sql stable security definer set search_path = '' as $$
  select private.is_admin()
      or coalesce((select l.expires_at > now() from public.licenses l where l.owner_id = private.shop_owner()), false);
$$;

-- Existing function, changed: an employee account must not create a shop and a trial licence.
create or replace function private.handle_new_user() returns trigger
language plpgsql security definer set search_path = '' as $$
declare v_store text; v_owner text;
begin
  if coalesce(new.raw_app_meta_data ->> 'employee', '') = '1' then return new; end if;
  v_store := left(btrim(coalesce(new.raw_user_meta_data ->> 'store_name', '')), 150);
  v_owner := left(btrim(coalesce(new.raw_user_meta_data ->> 'owner_name', '')), 100);
  if v_store = '' then v_store := 'سوبرماركت'; end if;
  insert into public.shops (owner_id, store_name, owner_name, shop_code)
    values (new.id, v_store, v_owner, private.generate_shop_code());
  insert into public.licenses (owner_id) values (new.id);
  return new;
end $$;

-- 3) "Who did it" column on the five data tables (existing rows stay NULL = shown as the manager) --
alter table public.debtors               add column created_by uuid;
alter table public.suppliers             add column created_by uuid;
alter table public.transactions          add column created_by uuid;
alter table public.supplier_transactions add column created_by uuid;
alter table public.records               add column created_by uuid;

create or replace function private.stamp_created_by() returns trigger
language plpgsql set search_path = '' as $$
begin
  new.created_by := coalesce((select auth.uid()), new.created_by);  -- cannot be forged by the client
  return new;
end $$;

-- Employee rules on UPDATE (RLS cannot see which columns changed)
create or replace function private.guard_employee_write() returns trigger
language plpgsql security definer set search_path = '' as $$
declare l public.employee_links; v_perm text; j_old jsonb := to_jsonb(old); j_new jsonb := to_jsonb(new);
        v_kind text := coalesce(to_jsonb(old) ->> 'kind', '');
begin
  new.created_by := old.created_by;                       -- never editable
  if pg_trigger_depth() > 1 then return new; end if;     -- cascade from customer/supplier trash
  select * into l from public.employee_links where employee_id = (select auth.uid());
  if not found then return new; end if;                   -- owner / admin / service role
  if not l.active then raise exception 'inactive' using errcode = '42501'; end if;

  if new.deleted_at is distinct from old.deleted_at then
    if new.deleted_at is null then                         -- restore from trash: managers only
      if not l.manager then raise exception 'forbidden' using errcode = '42501'; end if;
    else                                                   -- soft delete only, never permanent
      v_perm := case tg_table_name
        when 'debtors' then 'del_customer'
        when 'suppliers' then 'del_supplier'
        when 'supplier_transactions' then 'del_supplier_debt'
        when 'transactions' then case when j_old ->> 'type' = 'PAYMENT' then 'del_payment' else 'del_debt' end
        else case when v_kind = 'sale' then 'sale' else 'goods' end end;
      if not (l.manager or coalesce((l.perms ->> v_perm)::boolean, false)) then
        raise exception 'forbidden' using errcode = '42501'; end if;
    end if;
  end if;

  if (j_new - 'updated_at' - 'deleted_at') is distinct from (j_old - 'updated_at' - 'deleted_at') then
    if tg_table_name in ('transactions', 'supplier_transactions') then
      raise exception 'transactions are immutable for employees' using errcode = '42501';
    end if;
    v_perm := case tg_table_name when 'debtors' then 'parties' when 'suppliers' then 'parties'
                else case when v_kind = 'sale' then 'sale' else 'goods' end end;
    if not (l.manager or coalesce((l.perms ->> v_perm)::boolean, false)) then
      raise exception 'forbidden' using errcode = '42501'; end if;
  end if;
  return new;
end $$;

do $$ declare t text; begin
  foreach t in array array['debtors','suppliers','transactions','supplier_transactions','records'] loop
    execute format('create trigger %I before insert on public.%I for each row execute function private.stamp_created_by()', t||'_stamp', t);
    execute format('create trigger %I before update on public.%I for each row execute function private.guard_employee_write()', t||'_guard', t);
  end loop; end $$;

-- 4) RLS: same shop for owner and employees; the write permission is checked on INSERT ----------
do $$ declare t text; begin
  foreach t in array array['debtors','suppliers','transactions','supplier_transactions','records'] loop
    execute format('drop policy %I on public.%I', t||'_select', t);
    execute format('drop policy %I on public.%I', t||'_insert', t);
    execute format('drop policy %I on public.%I', t||'_update', t);
    execute format('create policy %I on public.%I for select to authenticated using (owner_id = (select private.shop_owner()))', t||'_select', t);
    execute format('create policy %I on public.%I for update to authenticated using (owner_id = (select private.shop_owner()) and (select private.license_is_active())) with check (owner_id = (select private.shop_owner()) and (select private.license_is_active()))', t||'_update', t);
  end loop; end $$;

create policy debtors_insert on public.debtors for insert to authenticated
  with check (owner_id = (select private.shop_owner()) and (select private.license_is_active()) and private.emp_can('parties'));
create policy suppliers_insert on public.suppliers for insert to authenticated
  with check (owner_id = (select private.shop_owner()) and (select private.license_is_active()) and private.emp_can('parties'));
create policy transactions_insert on public.transactions for insert to authenticated
  with check (owner_id = (select private.shop_owner()) and (select private.license_is_active()) and private.emp_can('debt_pay'));
create policy supplier_transactions_insert on public.supplier_transactions for insert to authenticated
  with check (owner_id = (select private.shop_owner()) and (select private.license_is_active()) and private.emp_can('supplier_tx'));
create policy records_insert on public.records for insert to authenticated
  with check (owner_id = (select private.shop_owner()) and (select private.license_is_active())
              and private.emp_can(case when kind = 'sale' then 'sale' else 'goods' end));

-- the shop's own row and licence are readable by its employees (update stays owner-only)
drop policy shops_select on public.shops;
create policy shops_select on public.shops for select to authenticated using (owner_id = (select private.shop_owner()));
drop policy licenses_select on public.licenses;
create policy licenses_select on public.licenses for select to authenticated using (owner_id = (select private.shop_owner()));

-- WhatsApp: an employee only QUEUES a plain-text send request for his shop; the owner's phone
-- (where WhatsApp is linked) reads and sends it. Employees cannot read, edit or delete the queue.
drop policy wa_outbox_insert on public.wa_outbox;
create policy wa_outbox_insert on public.wa_outbox for insert to authenticated
  with check (owner_id = (select private.shop_owner()));

-- 5) Read-only RPCs ----------------------------------------------------------------------------
-- id -> name for "who did it" (any signed-in member of the shop)
create or replace function public.shop_staff_names() returns table(id uuid, name text)
language sql stable security definer set search_path = '' as $$
  select l.employee_id, l.name from public.employee_links l where l.owner_id = private.shop_owner();
$$;

-- Full list with settings: owner or manager-employee only
create or replace function public.list_employees() returns setof public.employee_links
language plpgsql stable security definer set search_path = '' as $$
begin
  if not private.emp_can('__staff__') and not exists
     (select 1 from public.employee_links where employee_id = (select auth.uid()) and active and manager) then
    raise exception 'forbidden' using errcode = '42501'; end if;
  return query select * from public.employee_links where owner_id = private.shop_owner() order by created_at;
end $$;

-- How much each employee collected in a period (owner or manager-employee only)
create or replace function public.employee_collection(p_from timestamptz, p_to timestamptz)
returns table(created_by uuid, name text, currency text, total numeric, cnt bigint)
language plpgsql stable security definer set search_path = '' as $$
begin
  if exists (select 1 from public.employee_links where employee_id = (select auth.uid()) and not (active and manager)) then
    raise exception 'forbidden' using errcode = '42501'; end if;
  return query
    select t.created_by, coalesce(l.name, 'المدير'), t.currency, sum(t.amount), count(*)
    from public.transactions t left join public.employee_links l on l.employee_id = t.created_by
    where t.owner_id = private.shop_owner() and t.type = 'PAYMENT' and t.deleted_at is null
      and t.occurred_at >= p_from and t.occurred_at < p_to
    group by 1, 2, 3;
end $$;

revoke all on function public.shop_staff_names(), public.list_employees(), public.employee_collection(timestamptz, timestamptz) from public, anon;
grant execute on function public.shop_staff_names(), public.list_employees(), public.employee_collection(timestamptz, timestamptz) to authenticated;

-- ROLLBACK (reverse order): drop the three RPCs, the *_stamp/*_guard triggers, restore the old policies
-- (owner_id = auth.uid()), restore old license_is_active/handle_new_user, drop created_by columns,
-- drop employee_codes and employee_links.
