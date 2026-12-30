// دخول الموظف: بالرمز الدائم، أو برقم الهاتف وكلمة السر. يرجع جلسة جاهزة.
// لا يتطلب JWT (الموظف لم يسجل دخوله بعد) لكنه محمي بحد للمحاولات.
import "jsr:@supabase/functions-js/edge-runtime.d.ts";

const SB_URL = Deno.env.get("SUPABASE_URL")!;
const SERVICE = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
const CORS = { "Access-Control-Allow-Origin": "*", "Access-Control-Allow-Headers": "authorization, apikey, content-type" };
const json = (o: unknown, status = 200) =>
  new Response(JSON.stringify(o), { status, headers: { ...CORS, "Content-Type": "application/json" } });
const adm = { apikey: SERVICE, Authorization: `Bearer ${SERVICE}`, "Content-Type": "application/json" };
const rpc = (name: string, body: unknown) =>
  fetch(`${SB_URL}/rest/v1/rpc/${name}`, { method: "POST", headers: adm, body: JSON.stringify(body) });

const WRONG = "wrong";
Deno.serve(async (req) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: CORS });
  if (req.method !== "POST") return json({ error: "method" }, 405);
  let p: { code?: string; phone?: string; password?: string };
  try { p = await req.json(); } catch { return json({ error: "bad_input" }, 400); }

  // The client address: Cloudflare's own header first (a client cannot forge it), then the first forwarded hop.
  const ip = (req.headers.get("cf-connecting-ip") ?? (req.headers.get("x-forwarded-for") ?? "").split(",")[0]).trim() || "?";
  const code = String(p.code ?? "").toUpperCase().replace(/[^A-Z0-9]/g, "");
  const phone = String(p.phone ?? "").replace(/[\s-]/g, "");
  const password = String(p.password ?? "");
  const byCode = code.length > 0;
  if (!byCode && (!phone || !password)) return json({ error: "bad_input" }, 400);
  if (byCode && code.length !== 16) return json({ error: WRONG }, 401);

  // حد المحاولات: لكل عنوان، ولكل (رقم + عنوان) حتى لا يقفل غريبٌ حسابَ موظف، وحد عام أوسع لكل رقم ضد التخمين الموزع
  const keys: [string, number][] = byCode
    ? [[`ip:${ip}`, 8], [`code:${ip}`, 8]]
    : [[`ip:${ip}`, 8], [`ph:${phone}:${ip}`, 8], [`phg:${phone}`, 40]];
  for (const [k, lim] of keys) {
    const t = await rpc("emp_throttle", { k, lim });
    if (!t.ok || (await t.json()) !== true) return json({ error: "too_many" }, 429);
  }

  const look = await rpc(byCode ? "emp_by_code" : "emp_by_phone", byCode ? { c: code } : { p: phone });
  const rows = look.ok ? await look.json() : [];
  const emp = Array.isArray(rows) && rows.length ? rows[0] : null;
  if (!emp || !emp.active) return json({ error: WRONG }, 401);

  let session: Record<string, unknown>;
  if (!byCode) {
    const r = await fetch(`${SB_URL}/auth/v1/token?grant_type=password`, {
      method: "POST", headers: { apikey: SERVICE, "Content-Type": "application/json" },
      body: JSON.stringify({ email: emp.email, password }),
    });
    if (!r.ok) return json({ error: WRONG }, 401);
    session = await r.json();
  } else {
    const g = await fetch(`${SB_URL}/auth/v1/admin/generate_link`, {
      method: "POST", headers: adm, body: JSON.stringify({ type: "magiclink", email: emp.email }),
    });
    if (!g.ok) return json({ error: "login_failed" }, 500);
    const gj = await g.json();
    const v = await fetch(`${SB_URL}/auth/v1/verify`, {
      method: "POST", headers: { apikey: SERVICE, "Content-Type": "application/json" },
      body: JSON.stringify({ type: gj.verification_type ?? "magiclink", token_hash: gj.hashed_token }),
    });
    if (!v.ok) return json({ error: "login_failed" }, 500);
    session = await v.json();
  }

  const li = await fetch(`${SB_URL}/rest/v1/employee_links?select=name,manager,perms&employee_id=eq.${emp.employee_id}&limit=1`, { headers: adm });
  const info = li.ok ? (await li.json())[0] ?? {} : {};
  return json({
    access_token: session.access_token, refresh_token: session.refresh_token,
    expires_in: session.expires_in, expires_at: session.expires_at,
    user_id: emp.employee_id, owner_id: emp.owner_id,
    name: info.name ?? "", manager: info.manager === true, perms: info.perms ?? {},
  });
});
