-- employees v3 fixes
grant select on public.employee_links to authenticated;
-- (handle_new_user also skips users whose email ends with @employees.invalid)

-- suppliers on/off switch (shop level)
alter table public.shops add column if not exists suppliers_enabled boolean not null default true;
create or replace function public.set_suppliers_enabled(p_on boolean) returns void
language plpgsql security definer set search_path = '' as $$
begin
  if not (private.emp_can('__manager_only__')) then raise exception 'forbidden' using errcode = '42501'; end if;
  update public.shops set suppliers_enabled = p_on, updated_at = now() where owner_id = private.shop_owner();
end $$;
revoke all on function public.set_suppliers_enabled(boolean) from public, anon;
grant execute on function public.set_suppliers_enabled(boolean) to authenticated;
