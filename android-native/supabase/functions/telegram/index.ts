import { createClient } from "jsr:@supabase/supabase-js@2";

const TOKEN = Deno.env.get("TELEGRAM_BOT_TOKEN") ?? "";
const BASE = Deno.env.get("SUPABASE_URL")!;
const SERVICE = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
const ANON = Deno.env.get("SUPABASE_ANON_KEY")!;
const admin = createClient(BASE, SERVICE, { auth: { persistSession: false } });

const json = (o: unknown, status = 200) =>
  new Response(JSON.stringify(o), { status, headers: { "Content-Type": "application/json" } });

async function secret(): Promise<string> {
  const d = await crypto.subtle.digest("SHA-256", new TextEncoder().encode("wh:" + TOKEN));
  return Array.from(new Uint8Array(d)).map((b) => b.toString(16).padStart(2, "0")).join("").slice(0, 40);
}

async function tg(method: string, body: Record<string, unknown>) {
  const r = await fetch(`https://api.telegram.org/bot${TOKEN}/${method}`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(body),
  });
  return await r.json();
}

const esc = (s: string) => s.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;");
const money = (n: number) => Math.round(n).toString().replace(/\B(?=(\d{3})+(?!\d))/g, ",");
const cur = (c: string) => (!c || c.trim() === "دينار عراقي" ? "د.ع" : c.trim());

function randomCode(): string {
  const chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
  const a = crypto.getRandomValues(new Uint8Array(8));
  return Array.from(a).map((x) => chars[x % chars.length]).join("");
}

async function handleTelegram(update: any) {
  const msg = update?.message;
  const chatId = msg?.chat?.id;
  const text: string = (msg?.text ?? "").toString();
  if (!chatId) return json({ ok: true });
  const m = /([A-Z0-9]{8})/i.exec(text.replace(/\/start/i, "").trim());
  if (!m) {
    await tg("sendMessage", { chat_id: chatId, text: "أهلاً بك 👋\nلربط التنبيهات افتح التطبيق ← الإعدادات ← تلغرام، ثم أرسل لي رمز الربط الظاهر هناك." });
    return json({ ok: true });
  }
  const code = m[1].toUpperCase();
  const { data: row } = await admin.from("telegram_link_codes").select("owner_id, expires_at").eq("code", code).maybeSingle();
  if (!row || new Date(row.expires_at).getTime() < Date.now()) {
    await tg("sendMessage", { chat_id: chatId, text: "الرمز غير صحيح أو انتهت صلاحيته. أنشئ رمزاً جديداً من التطبيق." });
    return json({ ok: true });
  }
  const name = [msg.from?.first_name, msg.from?.last_name].filter(Boolean).join(" ") || msg.from?.username || "";
  await admin.from("shops").update({ telegram_chat_id: String(chatId), telegram_owner_name: name, enable_telegram_alerts: true }).eq("owner_id", row.owner_id);
  await admin.from("telegram_link_codes").delete().eq("owner_id", row.owner_id);
  const { data: shop } = await admin.from("shops").select("store_name").eq("owner_id", row.owner_id).maybeSingle();
  await tg("sendMessage", { chat_id: chatId, parse_mode: "HTML", text: `✅ تم ربط تنبيهات محل <b>${esc(shop?.store_name ?? "")}</b> بنجاح.\nستصلك هنا إشعارات الديون والدفعات.` });
  return json({ ok: true });
}

async function handleCron(req: Request) {
  const { data: s } = await admin.from("app_secrets").select("value").eq("name", "cron").maybeSingle();
  const given = req.headers.get("x-cron-secret") ?? "";
  if (!s?.value || given !== s.value) return json({ error: "forbidden" }, 403);
  const { data: shops } = await admin.from("shops").select("owner_id, store_name, currency, telegram_chat_id").eq("enable_daily_report", true).not("telegram_chat_id", "is", null);
  const now = new Date(Date.now() + 3 * 3600_000);
  const dayStart = new Date(Date.UTC(now.getUTCFullYear(), now.getUTCMonth(), now.getUTCDate()) - 3 * 3600_000).toISOString();
  let sent = 0;
  for (const sh of shops ?? []) {
    const { data: tx } = await admin.from("transactions").select("type, amount, occurred_at").eq("owner_id", sh.owner_id).is("deleted_at", null);
    const { data: stx } = await admin.from("supplier_transactions").select("type, amount").eq("owner_id", sh.owner_id).is("deleted_at", null);
    let debtToday = 0, payToday = 0, cnt = 0, custBal = 0, supBal = 0;
    for (const t of tx ?? []) {
      const a = Number(t.amount);
      custBal += t.type === "DEBT" ? a : -a;
      if (t.occurred_at >= dayStart) { cnt++; if (t.type === "DEBT") debtToday += a; else payToday += a; }
    }
    for (const t of stx ?? []) supBal += t.type === "SUPPLY_BILL" ? Number(t.amount) : -Number(t.amount);
    const c = cur(sh.currency);
    const text = `📊 <b>تقرير اليوم</b> — ${esc(sh.store_name ?? "")}\n\n🔴 ديون اليوم: ${money(debtToday)} ${c}\n🟢 المدفوع اليوم: ${money(payToday)} ${c}\n🔢 عدد حركات الزبائن: ${cnt}\n\n👥 إجمالي ديون الزبائن: <b>${money(custBal)} ${c}</b>\n🚚 إجمالي المستحق للموردين: <b>${money(supBal)} ${c}</b>`;
    const r = await tg("sendMessage", { chat_id: sh.telegram_chat_id, parse_mode: "HTML", text });
    if (r?.ok) sent++;
  }
  return json({ ok: true, sent });
}

async function handleApp(req: Request) {
  const auth = req.headers.get("Authorization") ?? "";
  const jwt = auth.replace(/^Bearer\s+/i, "");
  if (!jwt) return json({ error: "unauthorized" }, 401);
  const userClient = createClient(BASE, ANON, { global: { headers: { Authorization: `Bearer ${jwt}` } }, auth: { persistSession: false } });
  const { data: u, error } = await userClient.auth.getUser(jwt);
  if (error || !u?.user) return json({ error: "unauthorized" }, 401);
  const uid = u.user.id;
  let body: any = {};
  try { body = await req.json(); } catch { /* empty */ }

  if (body.action === "link_code") {
    await admin.from("telegram_link_codes").delete().eq("owner_id", uid);
    const code = randomCode();
    const { error: e2 } = await admin.from("telegram_link_codes").insert({ code, owner_id: uid });
    if (e2) return json({ error: "failed" }, 500);
    return json({ code });
  }

  if (body.action === "unlink") {
    await admin.from("shops").update({ telegram_chat_id: null, telegram_owner_name: "", enable_telegram_alerts: false }).eq("owner_id", uid);
    return json({ ok: true });
  }

  if (body.action === "delete_account") {
    if (body.confirm !== "DELETE") return json({ error: "bad_request" }, 400);
    // the password is checked here on the server too (a stolen login token alone is not enough)
    const pw = typeof body.password === "string" ? body.password : "";
    const email = u.user.email ?? "";
    if (!pw || !email) return json({ error: "password_required" }, 400);
    const chk = await fetch(`${BASE}/auth/v1/token?grant_type=password`, {
      method: "POST", headers: { apikey: ANON, "Content-Type": "application/json" }, body: JSON.stringify({ email, password: pw }),
    });
    if (!chk.ok) return json({ error: "wrong_password" }, 403);
    const { error: de } = await admin.auth.admin.deleteUser(uid);
    if (de) return json({ error: "failed" }, 500);
    return json({ ok: true });
  }

  if (body.action === "notify" && typeof body.tx_id === "string") {
    const { data: shop } = await admin.from("shops").select("telegram_chat_id, enable_telegram_alerts, store_name, currency").eq("owner_id", uid).maybeSingle();
    if (!shop?.telegram_chat_id || !shop.enable_telegram_alerts) return json({ ok: true, skipped: true });
    const { data: tx } = await userClient.from("transactions").select("id, type, amount, debtor_id, payment_method").eq("id", body.tx_id).maybeSingle();
    if (!tx) return json({ error: "not_found" }, 404);
    const { data: d } = await userClient.from("debtors").select("name").eq("id", tx.debtor_id).maybeSingle();
    const { data: all } = await userClient.from("transactions").select("type, amount").eq("debtor_id", tx.debtor_id).is("deleted_at", null);
    const balance = (all ?? []).reduce((s: number, t: any) => s + (t.type === "DEBT" ? Number(t.amount) : -Number(t.amount)), 0);
    const c = cur(shop.currency);
    const isDebt = tx.type === "DEBT";
    const text = `${isDebt ? "🔴 دين جديد" : "🟢 دفعة جديدة"}\n👤 <b>${esc(d?.name ?? "")}</b>\n💰 ${money(Number(tx.amount))} ${c}\n📊 الرصيد الحالي: <b>${money(balance)} ${c}</b>\n🏪 ${esc(shop.store_name ?? "")}`;
    await tg("sendMessage", { chat_id: shop.telegram_chat_id, parse_mode: "HTML", text });
    return json({ ok: true });
  }
  return json({ error: "bad_request" }, 400);
}

Deno.serve(async (req) => {
  try {
    if (req.method === "POST" && req.headers.get("x-cron-secret")) return await handleCron(req);
    if (!TOKEN) return json({ error: "not_configured" }, 503);
    // (the open ?setup=1 webhook route was removed: it needed no sign-in. Re-register the webhook from a trusted script when needed.)
    if (req.method !== "POST") return new Response("ok");
    const hdr = req.headers.get("x-telegram-bot-api-secret-token");
    if (hdr) {
      if (hdr !== (await secret())) return new Response("forbidden", { status: 403 });
      return await handleTelegram(await req.json());
    }
    return await handleApp(req);
  } catch (e) {
    console.error(e);
    return json({ error: "server_error" }, 500);
  }
});

