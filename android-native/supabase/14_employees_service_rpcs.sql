-- Applied 2026-12-26 as migration employees_v2_service_rpcs. Callable ONLY by service_role (edge functions).
create table private.emp_attempts (key text not null, at timestamptz not null default now());
create index emp_attempts_key_idx on private.emp_attempts(key, at);
alter table private.emp_attempts enable row level security;

create or replace function public.emp_throttle(k text) returns boolean
language plpgsql security definer set search_path = '' as $$
declare n int;
begin
  delete from private.emp_attempts where at < now() - interval '1 day';
  select count(*) into n from private.emp_attempts where key = k and at > now() - interval '10 minutes';
  if n >= 8 then return false; end if;
  insert into private.emp_attempts(key) values (k);
  return true;
end $$;

create or replace function public.emp_by_phone(p text) returns table(employee_id uuid, owner_id uuid, email text, active boolean, manager boolean)
language sql stable security definer set search_path = '' as $$
  select l.employee_id, l.owner_id, u.email::text, l.active, l.manager
  from public.employee_links l join auth.users u on u.id = l.employee_id
  where private.norm_phone(l.phone) = private.norm_phone(p) and private.norm_phone(p) is not null;
$$;

create or replace function public.emp_by_code(c text) returns table(employee_id uuid, owner_id uuid, email text, active boolean, manager boolean)
language sql stable security definer set search_path = '' as $$
  select l.employee_id, l.owner_id, u.email::text, l.active, l.manager
  from private.employee_codes k join public.employee_links l on l.employee_id = k.employee_id
  join auth.users u on u.id = l.employee_id
  where k.code = upper(btrim(c));
$$;

create or replace function public.emp_code_get(e uuid) returns text
language sql stable security definer set search_path = '' as $$
  select code from private.employee_codes where employee_id = e;
$$;

create or replace function public.emp_code_set(e uuid, c text) returns void
language sql security definer set search_path = '' as $$
  insert into private.employee_codes(employee_id, code) values (e, upper(btrim(c)))
  on conflict (employee_id) do update set code = excluded.code;
$$;

revoke all on function public.emp_throttle(text), public.emp_by_phone(text), public.emp_by_code(text),
  public.emp_code_get(uuid), public.emp_code_set(uuid, text) from public, anon, authenticated;
grant execute on function public.emp_throttle(text), public.emp_by_phone(text), public.emp_by_code(text),
  public.emp_code_get(uuid), public.emp_code_set(uuid, text) to service_role;
