// تعيين كلمة مرور جديدة لصاحب محل نسيها. يستدعيها المدير فقط من تطبيق الإدارة.
// المدير يكتب الكلمة الجديدة ولا يستطيع رؤية القديمة (غير مخزنة أصلًا). مفتاح الخدمة يبقى هنا في الخادم فقط.
import "jsr:@supabase/functions-js/edge-runtime.d.ts";

const SB_URL = Deno.env.get("SUPABASE_URL")!;
const SERVICE = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
const CORS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, apikey, content-type",
};
const json = (o: unknown, status = 200) =>
  new Response(JSON.stringify(o), { status, headers: { ...CORS, "Content-Type": "application/json" } });
const sb = { apikey: SERVICE, Authorization: `Bearer ${SERVICE}`, "Content-Type": "application/json" };

Deno.serve(async (req) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: CORS });
  if (req.method !== "POST") return json({ error: "method" }, 405);

  // 1) المتصل يجب أن يكون مديرًا (يُفحص بصلاحيات المتصل نفسه)
  const auth = req.headers.get("Authorization") ?? "";
  const chk = await fetch(`${SB_URL}/rest/v1/rpc/am_i_admin`, {
    method: "POST", headers: { apikey: SERVICE, Authorization: auth, "Content-Type": "application/json" }, body: "{}",
  });
  if (!chk.ok || (await chk.text()).trim() !== "true") return json({ error: "forbidden" }, 403);

  // 2) المدخلات
  let p: { owner?: string; password?: string };
  try { p = await req.json(); } catch { return json({ error: "bad_input" }, 400); }
  const owner = String(p.owner ?? ""), pw = String(p.password ?? "");
  if (!/^[0-9a-f-]{36}$/i.test(owner)) return json({ error: "bad_input" }, 400);
  if (pw.length < 8 || pw.length > 72) return json({ error: "weak_password" }, 400);

  // 3) الهدف يجب أن يكون صاحب محل مسجّل (لا حسابات المديرين ولا غيرها)
  const sh = await fetch(`${SB_URL}/rest/v1/shops?select=owner_id&owner_id=eq.${owner}&limit=1`, { headers: sb });
  const rows = sh.ok ? await sh.json() : [];
  if (!Array.isArray(rows) || rows.length === 0) return json({ error: "not_a_shop" }, 404);

  // 4) تغيير كلمة المرور (الخادم يخزّن بصمتها المشفّرة فقط)
  const r = await fetch(`${SB_URL}/auth/v1/admin/users/${owner}`, {
    method: "PUT", headers: sb, body: JSON.stringify({ password: pw }),
  });
  if (!r.ok) return json({ error: "update_failed" }, 500);

  // 5) إنهاء جلسات الحساب القديمة (محاولة، لا تفشل العملية إن لم تنجح)
  try { await fetch(`${SB_URL}/auth/v1/admin/users/${owner}/sessions`, { method: "DELETE", headers: sb }); } catch { /* تجاهل */ }

  return json({ ok: true });
});
