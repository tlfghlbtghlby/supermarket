// إرسال إشعار من المدير إلى أصحاب المحلات عبر Firebase Cloud Messaging (HTTP v1).
// السر FCM_SERVICE_ACCOUNT (ملف حساب الخدمة JSON) يُضاف من لوحة Supabase فقط، ولا يوجد في أي تطبيق.
import "jsr:@supabase/functions-js/edge-runtime.d.ts";

const SB_URL = Deno.env.get("SUPABASE_URL")!;
const SERVICE = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
const CORS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, apikey, content-type",
};
const json = (o: unknown, status = 200) =>
  new Response(JSON.stringify(o), { status, headers: { ...CORS, "Content-Type": "application/json" } });

const b64url = (b: ArrayBuffer | string) => {
  const bytes = typeof b === "string" ? new TextEncoder().encode(b) : new Uint8Array(b);
  let s = ""; for (const x of bytes) s += String.fromCharCode(x);
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
};

async function accessToken(sa: { client_email: string; private_key: string; token_uri?: string }) {
  const now = Math.floor(Date.now() / 1000);
  const head = b64url(JSON.stringify({ alg: "RS256", typ: "JWT" }));
  const claim = b64url(JSON.stringify({
    iss: sa.client_email, scope: "https://www.googleapis.com/auth/firebase.messaging",
    aud: sa.token_uri ?? "https://oauth2.googleapis.com/token", iat: now, exp: now + 3300,
  }));
  const pem = sa.private_key.replace(/-----[^-]+-----/g, "").replace(/\s+/g, "");
  const der = Uint8Array.from(atob(pem), (c) => c.charCodeAt(0));
  const key = await crypto.subtle.importKey("pkcs8", der, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["sign"]);
  const sig = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", key, new TextEncoder().encode(`${head}.${claim}`));
  const r = await fetch(sa.token_uri ?? "https://oauth2.googleapis.com/token", {
    method: "POST", headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({ grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer", assertion: `${head}.${claim}.${b64url(sig)}` }),
  });
  const j = await r.json();
  if (!j.access_token) throw new Error("oauth");
  return j.access_token as string;
}

const sbHeaders = { apikey: SERVICE, Authorization: `Bearer ${SERVICE}`, "Content-Type": "application/json" };

Deno.serve(async (req) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: CORS });
  if (req.method !== "POST") return json({ error: "method" }, 405);

  // 1) التحقق أن المتصل مدير (بصلاحيات المتصل نفسه)
  const auth = req.headers.get("Authorization") ?? "";
  const chk = await fetch(`${SB_URL}/rest/v1/rpc/am_i_admin`, {
    method: "POST", headers: { apikey: SERVICE, Authorization: auth, "Content-Type": "application/json" }, body: "{}",
  });
  if (!chk.ok || (await chk.text()).trim() !== "true") return json({ error: "forbidden" }, 403);

  // 2) التحقق من المدخلات
  let p: { title?: string; body?: string; target?: string | null };
  try { p = await req.json(); } catch { return json({ error: "bad_input" }, 400); }
  const title = String(p.title ?? "").trim(), body = String(p.body ?? "").trim();
  const target = p.target ? String(p.target) : null;
  if (!title || title.length > 120 || !body || body.length > 1000) return json({ error: "bad_input" }, 400);
  if (target && !/^[0-9a-f-]{36}$/i.test(target)) return json({ error: "bad_input" }, 400);

  // 3) حفظ الإشعار (صندوق الوارد في التطبيق)
  const ins = await fetch(`${SB_URL}/rest/v1/admin_notifications`, {
    method: "POST", headers: { ...sbHeaders, Prefer: "return=representation" },
    body: JSON.stringify({ title, body, target_user: target }),
  });
  if (!ins.ok) return json({ error: "save_failed" }, 500);
  const saved = (await ins.json())[0];

  // 4) رموز الأجهزة المستهدفة
  const q = target ? `&user_id=eq.${target}` : "";
  const tk = await fetch(`${SB_URL}/rest/v1/push_tokens?select=device_id,token${q}&limit=5000`, { headers: sbHeaders });
  const tokens: { device_id: string; token: string }[] = tk.ok ? await tk.json() : [];
  if (tokens.length === 0) return json({ ok: true, sent: 0, failed: 0, devices: 0 });

  // 5) الإرسال عبر FCM v1
  const raw = Deno.env.get("FCM_SERVICE_ACCOUNT");
  if (!raw) return json({ ok: true, sent: 0, failed: 0, devices: tokens.length, not_configured: true });
  let sent = 0, failed = 0; const dead: string[] = [];
  try {
    const sa = JSON.parse(raw);
    const at = await accessToken(sa);
    const url = `https://fcm.googleapis.com/v1/projects/${sa.project_id}/messages:send`;
    const one = async (t: { device_id: string; token: string }) => {
      const r = await fetch(url, {
        method: "POST", headers: { Authorization: `Bearer ${at}`, "Content-Type": "application/json" },
        body: JSON.stringify({ message: { token: t.token, notification: { title, body }, data: { title, body, id: String(saved.id) }, android: { priority: "HIGH", notification: { channel_id: "admin_notes" } } } }),
      });
      if (r.ok) sent++;
      else {
        failed++;
        const e = await r.json().catch(() => ({}));
        const st = e?.error?.status;
        if (st === "NOT_FOUND" || st === "UNREGISTERED" || r.status === 404) dead.push(t.device_id);
      }
    };
    for (let i = 0; i < tokens.length; i += 20) await Promise.all(tokens.slice(i, i + 20).map(one));
  } catch (_) {
    return json({ ok: true, sent, failed: tokens.length - sent, devices: tokens.length, send_error: true });
  }
  // 6) حذف الرموز الميتة
  // one request per dead token, with the value URL-encoded (never built into a filter list)
  for (const d of dead) {
    await fetch(`${SB_URL}/rest/v1/push_tokens?device_id=eq.${encodeURIComponent(d)}`, { method: "DELETE", headers: sbHeaders });
  }
  return json({ ok: true, sent, failed, devices: tokens.length });
});
