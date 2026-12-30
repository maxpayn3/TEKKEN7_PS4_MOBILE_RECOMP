// Runs the Worker in Node, with stand-ins for the parts of Cloudflare that it uses.
import http from "node:http";
import { pathToFileURL } from "node:url";
const worker = (await import(pathToFileURL(process.argv[2]))).default;
const stores = new Map(), kept = [], count = new Map();
let env = null;
const kv = (map) => ({
  async put(k, v, o) {
    if (o.expirationTtl !== 2592000) throw Error("kept too long");
    if (JSON.stringify(o.metadata).length > 1024) throw Error("metadata too long");
    map.set(k, { v, o }); kept.push(JSON.stringify([k, o]));
  },
  async get(k) { return map.get(k)?.v ?? null; },
  async delete(k) { map.delete(k); },
  async list() { return { keys: [...map].map(([name, e]) => ({ name, metadata: e.o.metadata })), list_complete: true }; },
});
async function api(req, path) {
  const ok = (result) => Response.json({ success: true, result, errors: [] });
  if (req.headers.get("authorization") !== "Bearer right")
    return Response.json({ success: false, result: null, errors: [{ message: "Invalid token" }] }, { status: 403 });
  if (path === "/accounts") return ok([{ id: "acc" }]);
  if (path === "/accounts/acc/storage/kv/namespaces") {
    if (req.method === "GET") return ok([...stores].map(([id, s]) => ({ id, title: s.title })));
    const id = "store" + stores.size;
    stores.set(id, { title: (await req.json()).title, map: new Map() });
    return ok({ id });
  }
  if (path === "/accounts/acc/workers/scripts/tekken7-reports") {
    const form = await req.formData();
    const text = form.get("metadata");
    const meta = JSON.parse(typeof text === "string" ? text : await text.text());
    const code = form.get(meta.main_module);
    if (code.type !== "application/javascript+module" || !(await code.text()).includes("export default")) throw Error("module");
    const bind = Object.fromEntries(meta.bindings.map((b) => [b.name, b]));
    env = {
      REPORTS: kv(stores.get(bind.REPORTS.namespace_id).map), OWNER_KEY: bind.OWNER_KEY.text,
      LIMIT: { async limit({ key }) { count.set(key, (count.get(key) || 0) + 1); return { success: count.get(key) <= bind.LIMIT.simple.limit }; } },
    };
    return ok({});
  }
  if (path === "/accounts/acc/workers/domains") {
    const d = await req.json();
    if (d.hostname !== "reports.catonix.in" || d.service !== "tekken7-reports") throw Error("domain");
    return ok({});
  }
  throw Error("unknown " + path);
}
const server = http.createServer(async (q, s) => {
  try {
    const url = new URL(q.url, "http://127.0.0.1");
    const has = q.method !== "GET" && q.method !== "HEAD" && q.method !== "DELETE";
    const headers = { ...q.headers, "cf-connecting-ip": "127.0.0.1" };
    delete headers["transfer-encoding"];
    const req = new Request(url, { method: q.method, headers, ...(has ? { body: q, duplex: "half" } : {}) });
    let r;
    if (url.pathname === "/stores") r = new Response(String(stores.size));
    else if (url.pathname === "/kept") r = new Response(kept.join("\n"));
    else if (url.pathname.startsWith("/api/")) r = await api(req, url.pathname.slice(4));
    else r = await worker.fetch(req, env);
    s.writeHead(r.status, Object.fromEntries(r.headers));
    s.end(Buffer.from(await r.arrayBuffer()));
  } catch (e) { console.error(e); s.writeHead(500).end(); }
});
server.listen(0, "127.0.0.1", () => console.log(server.address().port));
