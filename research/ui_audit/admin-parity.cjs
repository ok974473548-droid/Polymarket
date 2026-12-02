// Capture the mobile administrator and invitation pages with an isolated, stateful API.
const { createServer } = require("node:http");
const { readFile, mkdir, writeFile } = require("node:fs/promises");
const { join, resolve, sep, extname } = require("node:path");
const { chromium, devices } = require("playwright");
const assert = require("node:assert/strict");

const root = resolve(__dirname, "../..");
const output = join(root, "android/docs/parity/admin");
const types = { ".html":"text/html", ".js":"text/javascript", ".css":"text/css", ".woff2":"font/woff2", ".svg":"image/svg+xml" };

async function run() {
  await mkdir(output, {recursive:true});
  const source = JSON.parse(await readFile(join(root,"android/app/src/test/resources/fixtures/admin_parity.json")));
  const version = (await readFile(join(root,"kontur/__init__.py"),"utf8")).match(/^VERSION\s*=\s*"([^"]+)"/m)[1];
  const server = createServer(async (req,res) => {
    const path = new URL(req.url,"http://localhost").pathname;
    const file = resolve(root,path.startsWith("/static/") ? path.slice(1) : "static/index.html");
    if (!file.startsWith(root + sep)) return res.writeHead(403).end();
    try {
      const raw = await readFile(file);
      res.writeHead(200, {"Content-Type":types[extname(file)] || "application/octet-stream"});
      res.end(file.endsWith(".html") ? raw.toString().replaceAll("{{VERSION}}",version) : raw);
    } catch { res.writeHead(404).end(); }
  });
  await new Promise(resolve => server.listen(0,"127.0.0.1",resolve));
  const origin = "http://127.0.0.1:" + server.address().port;
  const browser = await chromium.launch({executablePath: process.env.EVENT_CHROMIUM});
  try {
    const ctx = await browser.newContext({...devices["Pixel 7"],timezoneId:"UTC",serviceWorkers:"block"});
    await ctx.grantPermissions(["clipboard-read","clipboard-write"],{origin});
    await ctx.addInitScript(() => { window.EventSource = class extends EventTarget { close() {} }; });
    const page = await ctx.newPage();
    page.setDefaultTimeout(6500);
    await page.clock.setFixedTime(new Date(source.now*1000));
    let role = "admin", mode = "";
    const invites = structuredClone(source.invites), users = structuredClone(source.users), journal = [];
    await ctx.route("**/*", async r => {
      const req = r.request(), u = new URL(req.url()), path = u.pathname;
      if (u.origin !== origin) return r.abort();
      if (!path.startsWith("/api/")) return r.continue();
      const answer = (json,status=200) => r.fulfill({status,json}).catch(()=>{});
      if (path === "/api/session") return answer({user:role==="guest"?null:{id:1,username:role==="admin"?"Orion":"Vega",is_admin:role==="admin"},account:null});
      if (path === "/api/auth/invite") {
        if (mode==="loading") await new Promise(resolve=>setTimeout(resolve,1800));
        return mode==="invalid" ? answer({error:"Срок приглашения истёк"},400) : answer({ok:true});
      }
      if (req.method() === "POST") {
        const body=req.postDataJSON();
        if (path==="/api/auth/register") {
          assert.equal(body.invite,source.issued.token);
          assert.equal(body.username,"Polaris");
          journal.push({path,username:body.username});
          if (mode==="reject") return answer({error:"Логин уже занят"},400);
          role="member";
          return answer({ok:true});
        }
        if (!path.startsWith("/api/admin/")) return answer({});
        assert.equal(role,"admin");
        journal.push({path,body});
        if (mode==="write-error") return answer({error:"Не удалось создать приглашение"},503);
        if (path.endsWith("/invite")) {
          assert.equal(body.days,3);
          assert.equal(body.note,"Для команды");
          return answer(source.issued);
        }
        if (path.endsWith("/revoke")) invites.find(i=>i.id===body.id).status="revoked";
        if (path.endsWith("/block")) users.find(i=>i.id===body.id).blocked=body.blocked;
        if (path.endsWith("/delete")) users.splice(users.findIndex(i=>i.id===body.id),1);
        return answer({ok:true});
      }
      if (path==="/api/admin/users" || path==="/api/admin/invites") {
        assert.equal(role,"admin");
        if (mode==="loading") await new Promise(resolve=>setTimeout(resolve,1800));
        if (mode==="error") return answer({error:"Раздел временно недоступен"},503);
        return answer(mode==="empty"?[]:path.endsWith("users")?users:invites);
      }
      return answer(path==="/api/notifications"?{rows:[],unread:0}:[]);
    });
    const enter = async (url, state="", who="admin") => {
      mode=state; role=who;
      await page.goto(origin+url,{waitUntil:"domcontentloaded"});
    };
    const shot = async (name, anchor) => {
      if (anchor) await page.locator(anchor).first().evaluate(el=>scrollTo({top:scrollY+el.getBoundingClientRect().top-72,behavior:"instant"}));
      await page.waitForTimeout(name.includes("loading")?75:300);
      await page.screenshot({path:join(output,"web-"+name+".png"),scale:"css"});
    };
    for (const s of ["loading","empty","error","main"]) {
      await enter("/admin",s);
      await page.locator({loading:"#inv-list .sk-block",empty:"#usr-list .empty-box",error:"#usr-list .error-box",main:"#usr-list [data-block]"}[s]).first().waitFor();
      await shot(s);
      if (s==="empty" || s==="error") await shot(s+"-users","#usr-list");
    }
    await shot("users","#usr-list");
    await page.locator("#inv-new").click();
    await page.locator("#inv-form").waitFor(); await shot("invite");
    const select = page.locator("#inv-form select");
    assert.deepEqual(await select.locator("option").allTextContents(),["1 день","3 дня","7 дней","30 дней"]);
    await select.focus();await select.press("Space");await shot("invite-options");await page.keyboard.press("Escape");
    await select.selectOption("3");await page.locator("#inv-form input").fill("Для команды");await shot("invite-days");
    mode="write-error";await page.locator("#inv-form button").click();await page.locator("#inv-form .form-error:not([hidden])").waitFor();await shot("invite-error");
    mode="";await page.locator("#inv-form button").click();const link=page.locator("#inv-url");await link.waitFor();
    const invited=await link.inputValue();assert.equal(new URL(invited).searchParams.get("invite"),source.issued.token);await shot("invite-link");
    await page.locator("#inv-copy").click();assert.equal(await page.evaluate(()=>navigator.clipboard.readText()),invited);await shot("copied");
    await enter("/admin");
    const confirm = page.locator("dialog[open]");
    await page.locator("[data-revoke]").first().click();await confirm.waitFor();await shot("revoke");
    await confirm.locator(".modal-actions [data-close]").click();assert.ok(!journal.some(e=>e.path.endsWith("/revoke")));
    await page.locator("[data-revoke]").first().click();await confirm.locator("[data-ok]").click();
    await page.waitForFunction(()=>!document.querySelector("[data-revoke]"));await shot("revoked","#inv-list");
    await page.locator('[data-block="2"]').click();await confirm.waitFor();await shot("block");await confirm.locator("[data-ok]").click();
    await page.locator('[data-block="2"][data-on="0"]').waitFor();await shot("blocked","#usr-list");
    await page.locator('[data-block="2"]').click();await page.locator('[data-block="2"][data-on="1"]').waitFor();await shot("unblocked","#usr-list");
    await page.locator('[data-delete="3"]').click();await confirm.waitFor();await shot("delete");await confirm.locator("[data-ok]").click();
    await page.waitForFunction(()=>!document.querySelector('[data-delete="3"]'));await shot("deleted","#usr-list");
    for (const who of ["member","guest"]) {
      await enter("/admin","",who);await page.locator(".gate").waitFor();await shot(who);
    }
    await page.locator(".gate [data-login]").click();await page.locator("#login-form").waitFor();await shot("login");
    const joinPath="/join?invite="+encodeURIComponent(source.issued.token);
    await enter(joinPath,"","member");await page.locator(".gate").waitFor();await shot("joined");
    await enter(joinPath,"loading","guest");await page.locator("#main .sk-block").waitFor();await shot("join-loading");
    await enter(joinPath,"invalid","guest");await page.locator(".gate").waitFor();await shot("invalid");
    await enter(joinPath,"","guest");await page.locator("#join-form").waitFor();await shot("join");
    const form=page.locator("#join-form");
    await form.locator("[name=username]").fill("Polaris");
    await form.locator("[name=password]").fill("test-only-sample");
    await form.locator("[name=again]").fill("test-only-other");
    await form.locator("button").click();await form.getByText("Пароли не совпадают").waitFor();await shot("join-mismatch");
    assert.ok(!journal.some(e=>e.path.endsWith("/register")));
    await form.locator("[name=again]").fill("test-only-sample");mode="reject";await form.locator("button").click();await form.getByText("Логин уже занят").waitFor();await shot("join-rejected");
    mode="";await form.locator("button").click();await page.waitForURL(url=>url.pathname==="/");
    await writeFile(join(output,"web-actions.json"),JSON.stringify(journal,null,2)+"\n");
  } finally { await browser.close();server.close(); }
}
run().catch(e=>{console.error(e);process.exitCode=1;});
