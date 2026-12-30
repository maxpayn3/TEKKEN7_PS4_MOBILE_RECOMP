// SPDX-License-Identifier: GPL-2.0-or-later
// Takes the crash reports that players choose to send, and gives them only to the owner.
// It stores no address of the sender. Every report is deleted by itself after 30 days.

const MAX_BYTES = 4 << 20;
const KEEP_SECONDS = 30 * 24 * 3600;

const answer = (status, body) => new Response(JSON.stringify(body) + "\n", {
  status, headers: { "content-type": "application/json", "cache-control": "no-store" },
});

/** Short facts for the list. Anything that is not plain text is left out. */
const fact = (request, name) =>
  (request.headers.get(name) || "").replace(/[^\w .,:()+/-]/g, "").slice(0, 80);

async function isOwner(request, env) {
  const hash = async (text) =>
    new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text)));
  if (!env.OWNER_KEY || env.OWNER_KEY.length < 32) return false;
  const [a, b] = await Promise.all([
    hash(request.headers.get("authorization") || ""), hash("Bearer " + env.OWNER_KEY)]);
  let different = 0;
  for (let i = 0; i < a.length; i++) different |= a[i] ^ b[i];
  return different === 0;
}

/** Reads at most MAX_BYTES, whatever length the sender claims. */
async function readBody(request) {
  if (Number(request.headers.get("content-length") || 0) > MAX_BYTES) return null;
  const parts = [];
  let size = 0;
  if (!request.body) return new Uint8Array();
  const reader = request.body.getReader();
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    size += value.byteLength;
    if (size > MAX_BYTES) { await reader.cancel(); return null; }
    parts.push(value);
  }
  const all = new Uint8Array(size);
  let at = 0;
  for (const part of parts) { all.set(part, at); at += part.byteLength; }
  return all;
}

async function take(request, env) {
  if (env.LIMIT) {
    // Counts per sender for a minute, inside Cloudflare. Nothing of it is stored here.
    const { success } = await env.LIMIT.limit({ key: request.headers.get("cf-connecting-ip") || "?" });
    if (!success) return answer(429, { error: "too many reports, try again later" });
  }
  const zip = await readBody(request);
  if (!zip) return answer(413, { error: "the report is too large" });
  const isZip = zip.length > 100 && zip[0] === 0x50 && zip[1] === 0x4b && zip[2] === 3 && zip[3] === 4;
  if (!isZip) return answer(400, { error: "not a report" });
  const id = [...crypto.getRandomValues(new Uint8Array(4))].map((b) => b.toString(16).padStart(2, "0")).join("");
  const when = new Date().toISOString().slice(0, 19).replace(/[:]/g, "");
  const name = `${when}_${id}.zip`;
  try {
    await env.REPORTS.put(name, zip, {
      expirationTtl: KEEP_SECONDS,
      metadata: {
        app: fact(request, "x-app"), phone: fact(request, "x-phone"), chip: fact(request, "x-chip"),
        crash: fact(request, "x-crash"), size: zip.length,
      },
    });
  } catch {
    return answer(503, { error: "no room for more reports today" });
  }
  return answer(201, { id });
}

export default {
  async fetch(request, env) {
    const { pathname, searchParams } = new URL(request.url);
    if (pathname === "/v1/report" && request.method === "POST") return take(request, env);
    if (!pathname.startsWith("/v1/reports")) return answer(404, { error: "nothing here" });
    if (!(await isOwner(request, env))) return answer(401, { error: "only for the owner" });
    if (pathname === "/v1/reports" && request.method === "GET") {
      const page = await env.REPORTS.list({ cursor: searchParams.get("cursor") || undefined });
      return answer(200, {
        reports: page.keys.map((k) => ({ name: k.name, ...k.metadata })),
        cursor: page.list_complete ? null : page.cursor,
      });
    }
    const name = pathname.slice("/v1/reports/".length);
    if (!/^[\dT-]+_[0-9a-f]{8}\.zip$/.test(name)) return answer(404, { error: "nothing here" });
    if (request.method === "DELETE") {
      await env.REPORTS.delete(name);
      return answer(200, { deleted: name });
    }
    if (request.method !== "GET") return answer(405, { error: "not possible" });
    const zip = await env.REPORTS.get(name, "arrayBuffer");
    if (!zip) return answer(404, { error: "nothing here" });
    return new Response(zip, { headers: { "content-type": "application/zip", "cache-control": "no-store" } });
  },
};
