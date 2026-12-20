create table if not exists private.app_settings(
  key text primary key,
  value text not null default '',
  updated_at timestamptz not null default now()
);
alter table private.app_settings enable row level security;

create or replace function public.app_setting(p_key text)
returns text language sql stable security definer set search_path = ''
as $$ select coalesce((select value from private.app_settings where key = p_key and p_key in ('telegram_channel')), '') $$;
revoke all on function public.app_setting(text) from public, anon;
grant execute on function public.app_setting(text) to authenticated;

create or replace function public.admin_set_setting(p_key text, p_value text)
returns void language plpgsql security definer set search_path = ''
as $$
begin
  if not private.is_admin() then raise exception 'forbidden' using errcode = '42501'; end if;
  if p_key not in ('telegram_channel') then raise exception 'bad key'; end if;
  p_value := btrim(coalesce(p_value, ''));
  if p_value <> '' and p_value !~ '^https://(t|telegram)\.me/[A-Za-z0-9_+/-]{3,64}$' then
    raise exception 'invalid link';
  end if;
  insert into private.app_settings(key, value, updated_at) values (p_key, p_value, now())
  on conflict (key) do update set value = excluded.value, updated_at = now();
end $$;
revoke all on function public.admin_set_setting(text, text) from public, anon;
grant execute on function public.admin_set_setting(text, text) to authenticated;
