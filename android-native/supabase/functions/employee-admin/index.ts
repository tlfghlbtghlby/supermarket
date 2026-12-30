// إدارة الموظفين: إنشاء، كلمة سر، رقم، رمز دائم، صلاحيات، تفعيل، تسجيل خروج.
// يستدعيها المالك أو الموظف «المدير» فقط. مفتاح الخدمة يبقى هنا في الخادم.
import "jsr:@supabase/functions-js/edge-runtime.d.ts";

const SB_URL = Deno.env.get("SUPABASE_URL")!;
const SERVICE = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
const CORS = { "Access-Control-Allow-Origin": "*", "Access-Control-Allow-Headers": "authorization, apikey, content-type" };
const json = (o: unknown, status = 200) =>
  new Response(JSON.stringify(o), { status, headers: { ...CORS, "Content-Type": "application/json" } });
const adm = { apikey: SERVICE, Authorization: `Bearer ${SERVICE}`, "Content-Type": "application/json" };
const rest = (path: string, init: RequestInit = {}) =>
  fetch(`${SB_URL}/rest/v1/${path}`, { ...init, headers: { ...adm, ...((init.headers as Record<string, string>) ?? {}) } });
const rpc = (name: string, body: unknown) =>
  fetch(`${SB_URL}/rest/v1/rpc/${name}`, { method: "POST", headers: adm, body: JSON.stringify(body) });

const PERMS = ["sale", "debt_pay", "parties", "goods", "supplier_tx",
  "del_debt", "del_payment", "del_customer", "del_supplier", "del_supplier_debt", "reports"];
const cleanPerms = (p: unknown) => {
  const o: Record<string, boolean> = {};
  if (p && typeof p === "object") for (const k of PERMS) if ((p as Record<string, unknown>)[k] === true) o[k] = true;
  return o;
};
const ALPHA = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
const newCode = () => {
  const b = crypto.getRandomValues(new Uint8Array(16));
  return Array.from(b, (x) => ALPHA[x % ALPHA.length]).join("");
};
const cleanPhone = (s: unknown) => String(s ?? "").replace(/[\s-]/g, "");
const phoneOk = (s: string) => s === "" || /^[0-9+]{7,15}$/.test(s);

type Caller = { uid: string; owner: string; isOwner: boolean };
async function caller(req: Request): Promise<Caller | null> {
  const auth = req.headers.get("Authorization") ?? "";
  const u = await fetch(`${SB_URL}/auth/v1/user`, { headers: { apikey: SERVICE, Authorization: auth } });
  if (!u.ok) return null;
  const uid = String((await u.json()).id ?? "");
  if (!/^[0-9a-f-]{36}$/i.test(uid)) return null;
  const sh = await rest(`shops?select=owner_id&owner_id=eq.${uid}&limit=1`);
  const sr = sh.ok ? await sh.json() : [];
  if (Array.isArray(sr) && sr.length) return { uid, owner: uid, isOwner: true };
  const l = await rest(`employee_links?select=owner_id,manager,active&employee_id=eq.${uid}&limit=1`);
  const lr = l.ok ? await l.json() : [];
  if (Array.isArray(lr) && lr.length && lr[0].active && lr[0].manager) return { uid, owner: lr[0].owner_id, isOwner: false };
  return null;
}
const killSessions = async (id: string) => {
  try { await fetch(`${SB_URL}/auth/v1/admin/users/${id}/sessions`, { method: "DELETE", headers: adm }); } catch { /* ignore */ }
};
// Employee limit per shop: active employees <= licenses.max_employees (default 10, set from the admin app);
// plus a hard cap on all accounts ever created (active or not), so unused accounts cannot pile up.
const HARD_CAP = 60;
const atLimit = async (owner: string): Promise<boolean> => {
  const lr = await rest(`licenses?select=max_employees&owner_id=eq.${owner}&limit=1`);
  const lj = lr.ok ? await lr.json() : [];
  const max = Array.isArray(lj) && lj.length && Number.isInteger(lj[0].max_employees) ? lj[0].max_employees : 10;
  const er = await rest(`employee_links?select=active&owner_id=eq.${owner}&limit=1000`);
  const rows = er.ok ? await er.json() : [];
  const list = Array.isArray(rows) ? rows : [];
  return list.filter((r: { active: boolean }) => r.active).length >= max || list.length >= HARD_CAP;
};
const patchLink = async (id: string, body: Record<string, unknown>) => {
  const r = await rest(`employee_links?employee_id=eq.${id}`, { method: "PATCH", body: JSON.stringify(body), headers: { Prefer: "return=minimal" } });
  if (r.ok) return null;
  const t = await r.text();
  return t.includes("23505") ? "phone_taken" : "update_failed";
};

Deno.serve(async (req) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: CORS });
  if (req.method !== "POST") return json({ error: "method" }, 405);
  const me = await caller(req);
  if (!me) return json({ error: "forbidden" }, 403);

  let p: Record<string, unknown>;
  try { p = await req.json(); } catch { return json({ error: "bad_input" }, 400); }
  const action = String(p.action ?? "");

  if (action === "create") {
    const name = String(p.name ?? "").trim();
    const phone = cleanPhone(p.phone);
    const pw = String(p.password ?? "");
    const manager = p.manager === true;
    if (name.length < 1 || name.length > 80 || !phoneOk(phone)) return json({ error: "bad_input" }, 400);
    if (pw.length < 8 || pw.length > 72) return json({ error: "weak_password" }, 400);
    if (manager && !me.isOwner) return json({ error: "forbidden" }, 403);
    if (await atLimit(me.owner)) return json({ error: "limit_reached" }, 409);
    const email = `emp-${crypto.randomUUID()}@employees.invalid`;
    const cu = await fetch(`${SB_URL}/auth/v1/admin/users`, {
      method: "POST", headers: adm,
      body: JSON.stringify({ email, password: pw, email_confirm: true, app_metadata: { employee: "1" } }),
    });
    if (!cu.ok) return json({ error: "create_failed" }, 500);
    const id = String((await cu.json()).id);
    const ins = await rest("employee_links", {
      method: "POST", headers: { Prefer: "return=minimal" },
      body: JSON.stringify({ employee_id: id, owner_id: me.owner, name, phone: phone || null, manager, perms: manager ? {} : cleanPerms(p.perms) }),
    });
    if (!ins.ok) {
      const t = await ins.text();
      await fetch(`${SB_URL}/auth/v1/admin/users/${id}`, { method: "DELETE", headers: adm });
      return json({ error: t.includes("23505") ? "phone_taken" : "create_failed" }, t.includes("23505") ? 409 : 500);
    }
    const code = newCode();
    await rpc("emp_code_set", { e: id, c: code });
    return json({ ok: true, id, code });
  }

  // كل ما بعد الإنشاء يخص موظفًا موجودًا في محل المتصل
  const acc = String(p.acc ?? "");
  if (!/^[0-9a-f-]{36}$/i.test(acc)) return json({ error: "bad_input" }, 400);
  const lr = await rest(`employee_links?select=owner_id,manager&employee_id=eq.${acc}&limit=1`);
  const rows = lr.ok ? await lr.json() : [];
  if (!Array.isArray(rows) || !rows.length || rows[0].owner_id !== me.owner) return json({ error: "not_found" }, 404);
  if (rows[0].manager && !me.isOwner && acc !== me.uid) return json({ error: "forbidden" }, 403);

  if (action === "set_password") {
    const pw = String(p.password ?? "");
    if (pw.length < 8 || pw.length > 72) return json({ error: "weak_password" }, 400);
    const r = await fetch(`${SB_URL}/auth/v1/admin/users/${acc}`, { method: "PUT", headers: adm, body: JSON.stringify({ password: pw }) });
    if (!r.ok) return json({ error: "update_failed" }, 500);
    await killSessions(acc);
    return json({ ok: true });
  }
  if (action === "set_phone") {
    const phone = cleanPhone(p.phone);
    if (!phoneOk(phone)) return json({ error: "bad_input" }, 400);
    const e = await patchLink(acc, { phone: phone || null });
    return e ? json({ error: e }, e === "phone_taken" ? 409 : 500) : json({ ok: true });
  }
  if (action === "set_perms") {
    const body: Record<string, unknown> = { perms: cleanPerms(p.perms) };
    if (typeof p.manager === "boolean") {
      if (!me.isOwner) return json({ error: "forbidden" }, 403);
      body.manager = p.manager;
      if (p.manager) body.perms = {};
    }
    const e = await patchLink(acc, body);
    return e ? json({ error: e }, 500) : json({ ok: true });
  }
  if (action === "set_active") {
    if (acc === me.uid) return json({ error: "forbidden" }, 403);
    if (p.active === true) {
      // re-enabling counts against the limit only if this employee is currently inactive
      const cur = await rest(`employee_links?select=active&employee_id=eq.${acc}&limit=1`);
      const cj = cur.ok ? await cur.json() : [];
      if (Array.isArray(cj) && cj.length && cj[0].active === false && await atLimit(me.owner)) return json({ error: "limit_reached" }, 409);
    }
    const e = await patchLink(acc, { active: p.active === true });
    if (e) return json({ error: e }, 500);
    if (p.active !== true) await killSessions(acc);
    return json({ ok: true });
  }
  if (action === "set_name") {
    const name = String(p.name ?? "").trim();
    if (name.length < 1 || name.length > 80) return json({ error: "bad_input" }, 400);
    const e = await patchLink(acc, { name });
    return e ? json({ error: e }, 500) : json({ ok: true });
  }
  if (action === "ensure_code") {
    const r = await rpc("emp_code_get", { e: acc });
    let code = r.ok ? String(await r.json() ?? "") : "";
    if (!code) { code = newCode(); await rpc("emp_code_set", { e: acc, c: code }); }
    return json({ ok: true, code });
  }
  if (action === "rotate_code") {
    const code = newCode();
    await rpc("emp_code_set", { e: acc, c: code });
    if (p.logout_all === true) await killSessions(acc);
    return json({ ok: true, code });
  }
  if (action === "logout") {
    await killSessions(acc);
    return json({ ok: true });
  }
  return json({ error: "bad_action" }, 400);
});
