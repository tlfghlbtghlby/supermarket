-- إشعارات المدير لأصحاب المحلات (FCM). الجداول مغلقة أمام التطبيقات (RLS بلا سياسات)،
-- والوصول عبر دوال محدودة فقط. الإرسال من دالة الخادم send-notification (للمدير فقط).

create table if not exists public.push_tokens (
  device_id  text primary key,
  user_id    uuid not null,
  token      text not null,
  updated_at timestamptz not null default now()
);
create index if not exists push_tokens_user_idx on public.push_tokens(user_id);
alter table public.push_tokens enable row level security;   -- بلا سياسات: لا وصول مباشر
revoke all on public.push_tokens from anon, authenticated;

create table if not exists public.admin_notifications (
  id          uuid primary key default gen_random_uuid(),
  title       text not null check (char_length(title) between 1 and 120),
  body        text not null check (char_length(body)  between 1 and 1000),
  target_user uuid null,                 -- null = لكل المحلات
  created_at  timestamptz not null default now()
);
create index if not exists admin_notifications_created_idx on public.admin_notifications(created_at desc);
alter table public.admin_notifications enable row level security;
revoke all on public.admin_notifications from anon, authenticated;

-- تسجيل رمز هذا الجهاز لحساب المستخدم الحالي فقط
create or replace function public.register_push_token(p_device text, p_token text)
returns void language plpgsql security definer set search_path = public as $$
begin
  if auth.uid() is null then raise exception 'forbidden' using errcode = '42501'; end if;
  if p_device is null or char_length(p_device) not between 3 and 100
     or p_token is null or char_length(p_token) not between 20 and 400 then
    raise exception 'bad_input' using errcode = '22023';
  end if;
  insert into public.push_tokens(device_id, user_id, token, updated_at)
  values (p_device, auth.uid(), p_token, now())
  on conflict (device_id) do update
    set user_id = excluded.user_id, token = excluded.token, updated_at = now();
end $$;

create or replace function public.unregister_push_token(p_device text)
returns void language plpgsql security definer set search_path = public as $$
begin
  if auth.uid() is null then raise exception 'forbidden' using errcode = '42501'; end if;
  delete from public.push_tokens where device_id = p_device and user_id = auth.uid();
end $$;

-- صندوق الوارد: آخر 50 إشعاراً للجميع أو لهذا المستخدم
create or replace function public.my_notifications()
returns table(id uuid, title text, body text, created_at timestamptz)
language sql stable security definer set search_path = public as $$
  select n.id, n.title, n.body, n.created_at
  from public.admin_notifications n
  where auth.uid() is not null and (n.target_user is null or n.target_user = auth.uid())
  order by n.created_at desc
  limit 50;
$$;

revoke all on function public.register_push_token(text, text)   from public, anon;
revoke all on function public.unregister_push_token(text)       from public, anon;
revoke all on function public.my_notifications()                from public, anon;
grant execute on function public.register_push_token(text, text) to authenticated;
grant execute on function public.unregister_push_token(text)     to authenticated;
grant execute on function public.my_notifications()              to authenticated;
