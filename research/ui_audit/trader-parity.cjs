// Trader profile checks in Chromium. Sample reads and mutations stay on the local fixture server.
const {createServer}=require("node:http");
const {readFile,mkdir,writeFile}=require("node:fs/promises");
const {join,resolve,sep,extname}=require("node:path");
const {chromium,devices}=require("playwright");
const assert=require("node:assert/strict");
const root = resolve(__dirname, "../..");
const output = join(root, "android/docs/parity/trader");
const actionsOnly = process.argv.includes("--remaining-actions");


async function run() {
  if (!actionsOnly) await mkdir(output, {recursive:true});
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
    const fixture=async name=>JSON.parse(await readFile(join(root,"android/app/src/test/resources/fixtures",name+".json"),"utf8"));
    const [me,ranking,positions,inputs,player,decisions]=await Promise.all([
      "trader","traders","trader_positions","trader_parity","ap_parity_player","ap_parity_decisions"
    ].map(fixture));
    const other=ranking.find(r=>r.wallet!==me.wallet);
    let mode="",session=true,watched=false,rosterAction="";const requests=[];
    const respond=async r=>{
      const u=new URL(r.request().url());
      if(u.origin!==origin) return r.abort();
      if(!u.pathname.startsWith("/api/"))return r.continue();
      const q=u.searchParams,key=u.pathname.slice(5);requests.push([r.request().method(),key,u.search]);
      const json=async(x,status=200)=>r.fulfill({status,json:x}).catch(()=>{});
      if(key==="watchlist"){
        if(r.request().method()==="POST"){const body=r.request().postDataJSON();assert.equal(body.key,me.wallet);watched=typeof body.on==="boolean"?body.on:!watched;return json({on:watched});}
        return json(watched?[{kind:"trader",key:me.wallet}]:[]);
      }
      if(key==="autopilot/action"){const body=r.request().postDataJSON();assert.equal(body.wallet,me.wallet);rosterAction=body.action;return json({card:{state:rosterAction==="restore"?"active":"bench"}});}
      if(key==="session")return json({user:session?{id:1,username:"Orion"}:null,account:session?{id:1,cash:104.52}:null});
      if(key==="trader"&&mode==="loading")await new Promise(resolve=>setTimeout(resolve,2500));
      if(key==="trader"&&mode==="error")return json({error:"Нет связи с сервером"},503);
      if(key==="trader"&&q.get("wallet")===other.wallet){
        if(mode==="compare-loading")await new Promise(resolve=>setTimeout(resolve,2000));
        if(mode==="compare-error")return json({error:"Нет связи"},503);
      }
      if(key==="trader")return json(q.get("wallet")===other.wallet?{...me,wallet:other.wallet,stats:{...me.stats,...other},overall:{pnl:other.pnl},profile:{pnl:other.pnl},scout:{score:other.score}}:me);
      if(key==="trader/pnl")return json({fetched:1796083200,data:mode==="empty"?[]:inputs.month});
      if(key==="autopilot/player")return json({...player,wallet:me.wallet,name:me.stats.name,card:mode==="restore"?{...player.card,state:"retired"}:mode==="bench"?null:player.card});
      if(key==="autopilot/decisions")return json(decisions.map(decision=>({...decision,wallet:me.wallet})));
      if(key==="trader/categories")return json(mode==="empty"?{rows:[],detail_ready:false}:inputs.categories);
      if(key==="trader/trades")return json({fetched:1796083200,data:{rows:mode==="empty"?[]:inputs.trades.filter(t=>!q.get("side")||t.side===q.get("side")),next:null}});
      if(key==="trader/positions"){
        const closed=q.get("status")==="CLOSED",next=q.get("cursor"),rows=closed?inputs.closed:next?inputs.extraPositions:positions.slice(0,5);
        const list = mode === "empty" ? [] : rows.filter(t=>!q.get("title")||t.title.toLowerCase().includes(q.get("title").toLowerCase()));
        const prices = [.72, .75, .76, .71, .22];
        return json({fetched:1796083200,data:{rows:actionsOnly && !closed ? list.map((row, i) => ({...row, avg_price: prices[i] ?? row.avg_price})) : list,next:!closed&&!next&&mode!=="empty"?"more":null}});
      }
      if(key==="traders")return json({rows:q.get("search")==="nomatch"?[]:ranking, tags:{}, ranges:{}, hist:{}, sort:q.get("sort")||"pnl",period:q.get("period")||"all",dir:"desc",total:ranking.length,ready:ranking.length,size:25,page:1});
      return json(key==="notifications"?{rows:[],unread:0}:key==="autopilot/action"?{card:{state:"active"}}:[]);
    };
    const context=async device=>{
      const ctx=await browser.newContext({...devices[device],timezoneId:"UTC",serviceWorkers:"block"});
      await ctx.addInitScript(()=>{window.EventSource=class extends EventTarget {close(){}}});
      await ctx.route("**/*",respond);
      return ctx;
    };
    const ctx=await context(actionsOnly ? "Desktop Chrome" : "Pixel 7");
    const page=await ctx.newPage();
    const visit=async(query="",variant="",targetPage=page)=>{
      mode=variant;
      await targetPage.goto(origin+"/traders/"+me.wallet+query,{waitUntil:"domcontentloaded"});
      const target=variant==="loading"?"#pside .sk-block":variant==="error"?"#pside .error-box":"#pside .tp-verdict";
      await targetPage.locator(target).first().waitFor();
    };
    const openWhy=async(targetPage,touch)=>{
      const before=requests.length;
      const button=targetPage.getByRole("button",{name:"Почему так",exact:true});
      if(touch)await button.tap();else await button.click();
      const dialog=targetPage.getByRole("dialog",{name:"Оценка игрока"});
      await dialog.getByRole("link",{name:me.stats.name,exact:true}).waitFor();
      await dialog.locator(".ap-decision-list").getByText(decisions[0].reason,{exact:true}).waitFor();
      assert.equal(await dialog.getAttribute("data-detent"),touch?"half":null);
      const sent=requests.slice(before);
      assert.ok(sent.every(([method])=>method==="GET"));
      assert.deepEqual(sent.filter(([,key])=>key==="autopilot/decisions"||key==="autopilot/player").sort((a,b)=>a[1].localeCompare(b[1])),[
        ["GET","autopilot/decisions",`?wallet=${me.wallet}&limit=10`],
        ["GET","autopilot/player",`?wallet=${me.wallet}`],
      ]);
      return dialog;
    };
    const closeWhy=async(targetPage,dialog,touch)=>{
      const profileUrl=targetPage.url();
      const close=dialog.locator(".modal-head").getByRole("button",{name:"Закрыть"});
      if(touch)await close.tap();else await close.click();
      await dialog.waitFor({state:"detached"});
      assert.equal(targetPage.url(),profileUrl);
      await targetPage.getByRole("button",{name:"Почему так",exact:true}).waitFor();
    };
    const shot=async(name,anchor)=>{
      if(anchor) await page.locator(anchor).first().evaluate(el=>window.scrollTo({top:window.scrollY+el.getBoundingClientRect().top-66,behavior:"instant"}));
      await page.waitForTimeout(name==="loading"?80:420);
      await page.screenshot({path:join(output,"web-"+name+".png"),scale:"css"});
    };
    if (actionsOnly) {
      await visit("?tab=positions");
      const band = page.locator('.tp-entry-bars [data-tip="70–80¢: 4"]');
      await band.hover();
      const tip = page.locator("#nb-tip.on");
      await tip.waitFor();
      assert.equal(await tip.textContent(), "70–80¢: 4");
      await page.mouse.move(4, 4);
      await tip.waitFor({ state: "hidden" });

      for (const width of [1280, 412]) {
        await page.setViewportSize({width, height: 900});
        await visit("?tab=trades");
        await page.locator("#tr-table .tpt").first().waitFor();
        assert.equal(await page.locator("#tr-table .trades-table, #tr-table .val-cell").count(), 0);
      }

      await page.setViewportSize({width:1280,height:900});
      await visit();
      await closeWhy(page,await openWhy(page,false),false);

      const phone=await context("Pixel 7");
      const phonePage=await phone.newPage();
      await visit("","",phonePage);
      await closeWhy(phonePage,await openWhy(phonePage,true),true);
      await phone.close();
      console.log("Profile: mouse tooltip 70–80¢: 4; compact trades at 1280 and 412 CSS px; Why opens player and decisions then closes on desktop and Pixel 7.");
      return;
    }
    if (process.argv.includes("--shared-gestures")) {
      await visit("?w=1m");
      await require("./nav-shared-parity.cjs")(page, ctx, origin, requests);
      return;
    }
    await visit();await shot("main");
    const star=page.locator(".tp-actions [data-star]");await star.click();await page.waitForFunction(()=>document.querySelector(".tp-actions [data-star]").getAttribute("aria-pressed")==="true");await shot("watched");await star.click();

    await page.locator(".crumb-sib summary").click();await shot("crumbs");await page.locator(".crumb-sib summary").click();
    await page.locator(".tp-stats").evaluate(el=>window.scrollTo({top:window.scrollY+el.getBoundingClientRect().top-66,behavior:"instant"}));
    await page.waitForTimeout(400);
    await page.locator(".tp-stats [data-q]").first().click();
    await page.locator(".qh-bubble").waitFor();await shot("hint");
    await page.locator(".tp-stats [data-q]").first().click();
    await page.locator("#wif").fill("45");await shot("slider",".tp-verdict");assert.equal(await page.locator("#wif-a").textContent(),"$45");await page.locator("#wif").fill("20");
    const why=await openWhy(page,true);
    await shot("why");await closeWhy(page,why,true);await visit();
    await shot("stats",".tp-stats");await shot("verdict",".tp-verdict");await shot("chart",".p-tabs");await shot("returns","#dd-host");
    const returns=await page.locator("#returns .tp-ribbon div").evaluateAll(ds=>Object.fromEntries(ds.map(d=>[d.querySelector("span").textContent,d.querySelector("b").textContent])));
    assert.equal(returns["месяц"].replace(/\s/g,""),"+$2536");
    console.log("Returns",JSON.stringify(returns));
    await page.locator("[data-compare]").first().click();await page.locator("#cmp-list [data-w]").first().waitFor();await shot("compare");
    await page.locator("#cmp-list [data-w]").first().click();await page.locator("#cmp-diff").waitFor();await shot("compare-result","#cmp-out");await page.locator("#cmp-diff").check();await shot("compare-diff");
    for (const state of ["compare-empty","compare-error","compare-loading"]){
      await visit("",state);await page.locator("[data-compare]").first().click();
      const first=page.locator("#cmp-list [data-w]").first();await first.waitFor();
      if(state==="compare-empty"){await page.locator("#cmp-q").fill("nomatch");await page.getByText("Никого не нашли").waitFor();}
      else {await first.click();await page.locator(state==="compare-loading"?"#cmp-out .sk-rows":"#cmp-out p").first().waitFor();}
      await shot(state);
    }
    await visit("?tab=positions");await page.locator(".tpb").first().waitFor();await shot("positions",".p-tabs");await shot("bets",".tp-bets");
    await shot("load-more","#pos-more");await page.locator("#pos-more").click();await page.waitForFunction(()=>document.querySelectorAll(".tpb").length===6);assert.equal(await page.locator(".tpb").count(),6);await shot("more","#pos-summary");
    await visit("?tab=positions&status=closed");await page.locator(".tpb").first().waitFor();await shot("closed",".p-tabs");
    await visit("?tab=positions&title=nomatch","empty");await shot("empty-positions",".p-tabs");
    await visit("?tab=categories");await page.locator(".tp-cat").first().waitFor();await shot("categories",".p-tabs");
    await visit("?tab=trades");await page.locator(".tpt").first().waitFor();await shot("trades",".p-tabs");
    await visit("?tab=trades&side=SELL");await shot("sells",".p-tabs");
    await visit("?w=1m&series=realized");await shot("realized",".p-tabs");
    await visit("","empty");await shot("empty-chart",".p-tabs");await visit("?tab=categories","empty");await shot("empty-categories",".p-tabs");
    await visit("?tab=trades","empty");await shot("empty-trades",".p-tabs");
    await visit("","bench");await shot("bench",".tp-verdict");
    await Promise.all([page.waitForResponse(r=>r.url().includes("/api/autopilot/action")),page.locator("#ap-bench").click()]);assert.equal(rosterAction,"bench");
    await visit("","restore");await shot("restore",".tp-verdict");
    await Promise.all([page.waitForResponse(r=>r.url().includes("/api/autopilot/action")),page.locator("#ap-restore").click()]);assert.equal(rosterAction,"restore");
    session=false;await visit();await shot("guest",".tp-verdict");
    await visit("","error");await shot("error");await visit("","loading");await shot("loading");
    await writeFile(join(output,"web-values.json"),JSON.stringify({wallet:me.wallet,fixture:"trader_parity.json",returns,points:inputs.month.length,first:inputs.month[0],last:inputs.month.at(-1)},null,2)+"\n");
  } finally {await browser.close();server.close();}
}
run().catch(e=>{console.error(e);process.exitCode=1});
