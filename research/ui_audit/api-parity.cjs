// Pixel 7 screenshots of the reference page. All sample requests terminate in the fixture handler.
const { createServer } = require("node:http");
const { readFile, mkdir } = require("node:fs/promises");
const { join, resolve, sep, extname } = require("node:path");
const assert = require("node:assert/strict");
const { chromium, devices } = require("playwright");

const root = resolve(__dirname, "../..");
const output = join(root, "android/docs/parity/api");
const sample = "/api/markets?order=oi";
const reply = { data: [{title:"Presidential Election Winner 2028",closed:false}],fetched:1796212800 };
async function run() {
  await mkdir(output, {recursive:true});
  const version = (await readFile(join(root, "kontur/__init__.py"), "utf8")).match(/^VERSION\s*=\s*"([^"]+)"/m)[1];
  const types = {".js":"text/javascript",".css":"text/css",".svg":"image/svg+xml",".woff2":"font/woff2",".html":"text/html"};
  const server = createServer(async (req,res) => {
    const path = new URL(req.url,"http://localhost").pathname;
    const file = resolve(root, path.startsWith("/static/") ? path.slice(1) : "static/index.html");
    if (!file.startsWith(root+sep)) return res.writeHead(403).end();
    try {
      const raw = await readFile(file);
      res.writeHead(200,{"Content-Type":types[extname(file)] || "application/octet-stream"});
      res.end(file.endsWith(".html") ? raw.toString().replaceAll("{{VERSION}}",version) : raw);
    } catch { res.writeHead(404).end(); }
  });
  await new Promise(resolve => server.listen(0,"127.0.0.1",resolve));
  const origin = "http://127.0.0.1:" + server.address().port;
  const browser = await chromium.launch({executablePath:process.env.EVENT_CHROMIUM});
  try {
    const ctx = await browser.newContext({...devices["Pixel 7"],timezoneId:"UTC",serviceWorkers:"block"});
    await ctx.addInitScript(() => { window.EventSource = class extends EventTarget {close() {}}; });
    const page = await ctx.newPage();
    let guest=false, mode="", pending, count=0;
    await ctx.route("**/*",async r => {
      const u = new URL(r.request().url());
      if(u.origin!==origin) return r.abort();
      if(!u.pathname.startsWith("/api/")) return r.continue();
      assert.equal(r.request().method(),"GET");
      if(u.pathname==="/api/session") return r.fulfill({json:{user:guest?null:{id:1,username:"Orion"},account:guest?null:{id:1,cash:104.52}}});
      if(u.pathname+u.search===sample){
        count++;
        if(mode==="pending") await new Promise(resolve=>{pending=resolve});
        if(mode==="network") return r.abort("failed");
        if(mode==="blank") return r.fulfill({status:200,contentType:"application/json",body:""});
        return r.fulfill({status:mode==="http"?503:200,json:mode==="long"?{text:"а".repeat(21000)}:mode==="http"?{error:"Сервис временно недоступен"}:mode==="empty"?[]:reply}).catch(()=>{});
      }
      return r.fulfill({json:u.pathname==="/api/notifications"?{rows:[],unread:0}:[]});
    });
    const visit = async()=>{await page.goto(origin+"/api");await page.locator(".api-group").last().waitFor();};
    const shot = async(name, target) => {
      if(target) await page.waitForTimeout(800);
      if(target) await target.evaluate(el=>window.scrollTo({top:Math.max(0,window.scrollY+el.getBoundingClientRect().top-70),behavior:"instant"}));
      await page.waitForTimeout(350);
      await page.screenshot({path:join(output,"web-"+name+".png"),scale:"css"});
    };
    await visit(); await shot("main");
    const groups=page.locator(".api-group");
    const catalog=await groups.evaluateAll(gs=>gs.map(g=>[g.querySelector("h2").textContent,Array.from(g.querySelectorAll("tbody tr"),r=>[
      r.cells[0].innerText,r.cells[1].innerText,r.cells[2].innerText,r.cells[3].innerText,r.querySelector("[data-try]")?.dataset.try || ""])]));
    const asset=JSON.parse(await readFile(join(root,"android/app/src/main/assets/api-guide.json"),"utf8"));
    assert.deepEqual(catalog,asset);
    const columns=await groups.evaluateAll(gs=>gs.map(g=>[...g.querySelectorAll("th")].map(th=>Math.round(th.getBoundingClientRect().width))));
    console.log("Column widths",JSON.stringify(columns));
    for(const [i,name] of ["markets","traders","accounts","copy"].entries()) await shot(name,groups.nth(i));
    await groups.first().locator(".tablewrap").evaluate(el=>{el.scrollLeft=el.scrollWidth});
    await shot("actions",groups.first());
    const button=page.locator('[data-try="'+sample+'"]');
    const box=page.locator("#try-box"), result=page.locator("#try-out");
    for(const name of ["loading","result","empty","http","network","blank","long"]){
      mode=name==="loading"?"pending":name;
      const before=count;
      await button.click();
      await page.waitForFunction(()=>!document.querySelector("#try-box").hidden);
      if(name==="loading"){
        await result.getByText("Загрузка…",{exact:true}).waitFor();
        await shot("loading",box); pending(); await result.getByText("Presidential Election Winner 2028",{exact:false}).waitFor();
      } else {
        await page.waitForFunction(()=>document.querySelector("#try-out").textContent!=="Загрузка…");
        if(name==="blank") assert.equal(await result.textContent(),"SyntaxError: Failed to execute 'json' on 'Response': Unexpected end of JSON input");
        if(name==="network") assert.equal(await result.textContent(),"TypeError: Failed to fetch");
        if(name==="long") assert.equal((await result.textContent()).length,20002);
        if(name==="result") assert.equal(await result.textContent(),JSON.stringify(reply,null,2));
        await shot(name,box);
      }
      assert.equal(count,before+1);
      await page.locator("#try-close").click();
      assert.ok(await box.isHidden());
    }
    guest=true;await visit();await shot("guest");
  } finally { await browser.close(); server.close(); }
}
run().catch(err=>{console.error(err);process.exitCode=1;});
