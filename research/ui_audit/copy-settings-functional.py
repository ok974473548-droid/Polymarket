# Intercepted Chromium checks for Copy, Settings, Trades, and PWA. No screenshots or live API calls.
from pathlib import Path
from urllib.parse import urlsplit
from playwright.sync_api import sync_playwright, expect
import mimetypes
import os
import time

root = Path(__file__).resolve().parents[2]
origin = 'http://127.0.0.1:19791'
wallet = '0x' + 'a' * 40
ts = int(time.time())
profile = {'id':37,'name':'Политика','total':500,'cash':400,'invested':100,'positions':100,'unrealized':0,'profit':0,'paused':False}
session = {'user':{'id':1,'username':'Fixture','is_admin':True},'account':{'id':1,'cash':2000}}
activity = {'id':1,'status':'filled','at':ts,'leader':wallet,'leader_ts':ts-2,'source':'stream','title':'Рынок фикстуры','side':'buy','amount':10,'shares':20,'price':.5,'leader_size':20,'leader_price':.49,'checks':'[["Цена","10%",true]]'}
health = {'stream':{'running':True,'connected':False,'leaders':2,'silent':3},'copy_delay':{'stream':None},'jobs':[{'job':'fixture-job','overdue':10,'doc':'Описание задачи'}],'threads':3,'csp':{'mode':'enforce','reports':2},'version':'fixture','uptime':120,'failures':[]}
rum = {'overall':[{'metric':'nav','device':'mobile','p75':1100,'n':2,'good':False}],'before':[],'pages':[]}
paths = []
writes = []

def route(request_route):
    request = request_route.request
    url = urlsplit(request.url)
    if url.netloc != '127.0.0.1:19791':
        return request_route.abort()
    path = url.path
    if path.startswith('/api/'):
        paths.append((path,url.query))
        if request.method == 'POST':
            body = request.post_data_json
            writes.append((path, body))
            if path == '/api/copy/trade': return request_route.fulfill(json={'id':9})
            if path == '/api/copy/profile': return request_route.fulfill(json={'id':39})
            if path == '/api/account/transfer': return request_route.fulfill(status=400,json={'error':'Проверка перевода'})
            if path == '/api/passkey/delete': return request_route.fulfill(json={'ok':True,'keys':[]})
            if path == '/api/quote': return request_route.fulfill(json={'shares':12,'receive':6})
            return request_route.fulfill(json={'ok':True})
        data = {
            '/api/session':session,
            '/api/copy/profiles':[profile],
            '/api/copy/trades':[],
            '/api/traders':{'rows':[{'wallet':wallet,'name':'Fixture Trader','pnl':123}]},
            '/api/trader':{'stats':{'name':'Fixture Trader','win_rate':52.5},'overall':{'pnl':123}},
            '/api/copy/events':[activity],
            '/api/account/positions':[],
            '/api/notifications':{'rows':[],'unread':0},
            '/api/admin/health':health,
            '/api/admin/rum':rum,
            '/api/admin/money-check':{'ok':False,'accounts':9,'errors':1,'ledger':35,'at':ts,'issues':[]},
            '/api/passkeys':[{'id':'fixture','name':'Fixture key','created':ts-600}],
            '/api/push/key':{'key':'AQID'},
        }.get(path,{})
        return request_route.fulfill(json=data)
    if path == '/sw.js' or path == '/favicon.ico': return request_route.fulfill(status=404, body='')
    local = root / (path[1:] if path.startswith('/static/') else 'static/index.html')
    if not local.is_file(): return request_route.fulfill(status=404, body='')
    mime = {'js':'text/javascript','woff2':'font/woff2'}.get(local.suffix[1:],mimetypes.guess_type(local.name)[0] or 'application/octet-stream')
    data = local.read_bytes()
    if local.suffix == '.html':
        data = data.replace(b'{{VERSION}}', b'copy-settings-fixture')
    request_route.fulfill(body=data, content_type=mime)

with sync_playwright() as runtime:
    browser = runtime.chromium.launch(executable_path=os.environ.get('PARITY_CHROMIUM', '/usr/bin/chromium'),args=['--no-sandbox'])
    context = browser.new_context(viewport={'width':393,'height':852},is_mobile=True,has_touch=True,service_workers='block')
    context.add_init_script('window.EventSource = class extends EventTarget { close() {} }; localStorage.setItem("nb:lock", "off");')
    context.route('**/*', route)
    page = context.new_page()
    page.set_default_timeout(7000)
    page.on("pageerror", lambda error: print("PAGE ERROR", error))
    page.goto(origin+'/copy-trading/new?account=37')
    expect(page.locator('#wz-top [data-w]')).to_have_count(1)
    page.locator('#wz-top [data-w]').click()
    page.locator('[name=nickname]').fill('Фикстура')
    page.get_by_role('button',name='Далее').click()
    page.locator('[data-sz=percent]').click()
    page.locator('[data-v="25"]').click()
    page.get_by_role('button',name='Далее').click()
    expect(page.locator('[data-range]')).to_have_count(6)
    page.locator('[data-range=custom]').click()
    page.locator('[name=pmin]').fill('0.12')
    page.locator('[name=pmax]').fill('0.81')
    page.locator('[data-slip="0"]').click()
    page.locator('[name=max]').fill('12.34')
    page.locator('[name=daily]').fill('56.78')
    page.locator('label.toggle').click()
    page.locator('#wz3').evaluate('(form) => { form.requestSubmit(); form.requestSubmit(); }')
    expect(page.locator('.copy-head h1')).to_have_text('Копирование')
    submit = [body for path,body in writes if path == '/api/copy/trade']
    assert submit == [{'account':37,'leader':wallet,'nickname':'Фикстура','sizing':'percent','amount':10,'percent':25,'max_per_trade':12.34,'daily_limit':56.78,'price_min':.12,'price_max':.81,'slippage':0,'notify':False}], submit
    page.locator('.prof-switch > button').click()
    page.locator('#new-prof').click()
    page.locator('#np-form [name=name]').fill('Профиль фикстуры')
    page.locator('#np-form [name=amount]').fill('8.20')
    page.get_by_role('button',name='Создать профиль').click()
    expect(page.locator('#np-form .form-error')).to_contain_text('Профиль уже создан')
    expect(page.locator('#np-form [name=name]')).not_to_be_editable()
    page.locator('#np-form [name=amount]').fill('0')
    page.get_by_role('button',name='Продолжить с созданным профилем').click()
    expect(page.locator('.copy-head h1')).to_have_text('Копирование')
    assert len([body for path,body in writes if path == '/api/copy/profile']) == 1
    assert [body for path,body in writes if path == '/api/account/transfer'] == [{'id':39,'amount':8.2}]
    page.goto(origin+'/copy-trading?tab=activity&status=filled')
    page.locator('.tx-toggle').first.click()
    expect(page.locator('.tx-detail')).to_contain_text('живой поток сделок')
    expect(page.locator('.tx-detail')).to_contain_text('Почему скопировано')
    page.evaluate('history.back()')
    expect(page.locator('.tx-toggle').first).to_have_attribute('aria-expanded','false')
    page.goto(origin+'/settings')
    expect(page.locator('#svc-box')).to_contain_text('нет связи')
    expect(page.locator('.svc-jobs')).to_have_attribute('open','')
    expect(page.locator('#rum-box')).to_contain_text('1,1 с')
    privacy = page.locator('#main [data-privacy]')
    expect(privacy.locator('[data-privacy-state]')).to_have_text('выкл')
    privacy.click()
    expect(privacy.locator('[data-privacy-state]')).to_have_text('вкл')
    privacy.click()
    expect(privacy.locator('[data-privacy-state]')).to_have_text('выкл')
    page.locator('#svc-money').click()
    expect(page.locator('#svc-box')).to_contain_text('1 расхожд.')
    assert ('/api/admin/money-check','run=1') in paths
    page.locator('[data-pk-del="fixture"]').click()
    expect(page.locator('#pk-lock')).to_have_count(0)
    assert [body for path,body in writes if path == '/api/passkey/delete'] == [{'id':'fixture'}]
    page.locator('#main [data-password]').click()
    page.locator('#pw-form [name=current]').fill('oldPassword')
    page.locator('#pw-form [name=password]').fill('newPassword')
    page.locator('#pw-form [name=again]').fill('differentPassword')
    page.get_by_role('button',name='Сохранить пароль').click()
    expect(page.locator('#pw-form .form-error')).to_contain_text('Пароли не совпадают')
    page.locator('#pw-form [name=again]').fill('newPassword')
    page.get_by_role('button',name='Сохранить пароль').click()
    expect(page.locator('#pw-form')).to_have_count(0)
    assert [body for path,body in writes if path == '/api/auth/password'] == [{'current':'oldPassword','password':'newPassword'}]
    page.evaluate("""async () => {
        const t = await import('/static/js/trades.js');
        const rows = [{id:9,status:'open',condition_id:'condition-fixture',token_id:'token-fixture',bought:20,shares:20,value:10}];
        const container = document.createElement('div');
        container.id = 'fixture-stakes';
        container.innerHTML = t.betsTable(rows);
        document.body.append(container);
        t.bindRows(container,t.loadExit(rows));
        container.querySelector('.tx-toggle').click();
    }""")
    expect(page.locator('#fixture-stakes .tx-exit')).to_contain_text('покупателей хватает на 12 акций')
    assert [body for path,body in writes if path == '/api/quote'] == [
        {'side':'sell','type':'market','condition':'condition-fixture','token':'token-fixture','shares':20}
    ]
    states = page.evaluate("""async () => {
        const pwa = await import('/static/js/pwa.js');
        let subscription = null;
        let permission = 'default';
        Object.defineProperty(Notification, 'permission', {get: () => permission});
        Notification.requestPermission = async () => permission = 'granted';
        const ready = {
            pushManager: {
                getSubscription: async () => subscription,
                subscribe: async options => {
                    if (!options.userVisibleOnly || String(options.applicationServerKey) !== '1,2,3') throw Error('VAPID fixture mismatch');
                    return subscription = {endpoint:'https://fcm.googleapis.com/fcm/send/fixture',unsubscribe: async () => { subscription = null; }};
                }
            }
        };
        Object.defineProperty(navigator, 'serviceWorker', {value:{ready:Promise.resolve(ready),getRegistration:async()=>ready}});
        const states = [await pwa.pushState(), await pwa.setPush(true), await pwa.pushState(), await pwa.setPush(false)];
        permission = 'denied';
        states.push(await pwa.pushState());
        return states;
    }""")
    assert states == ['off','on','on','off','denied'], states
    assert [path for path,_ in writes if path.startswith('/api/push/')] == ['/api/push/subscribe','/api/push/unsubscribe']
    offer = page.evaluate("""async () => {
        const pwa = await import('/static/js/pwa.js');
        const event = new Event('beforeinstallprompt', { cancelable: true });
        window.installPrompts = 0;
        event.prompt = () => { window.installPrompts++; };
        event.userChoice = Promise.resolve({ outcome: 'accepted' });
        dispatchEvent(event);
        (await import('/static/js/core.js')).render();
        return { queued: pwa.canInstall(), prevented: event.defaultPrevented, prompts: window.installPrompts };
    }""")
    assert offer == {'queued':True,'prevented':True,'prompts':0}, offer
    page.locator('#main [data-install]').click()
    expect(page.get_by_text('Устанавливаем Nebula…', exact=True)).to_be_visible()
    assert page.evaluate("window.installPrompts") == 1
    assert not page.evaluate("async () => (await import('/static/js/pwa.js')).canInstall()")

    safari = browser.new_context(
        viewport={'width':390,'height':844}, is_mobile=True, has_touch=True, service_workers='block',
        user_agent='Mozilla/5.0 (iPhone; CPU iPhone OS 17_5 like Mac OS X) AppleWebKit/605.1.15 Version/17.5 Mobile/15E148 Safari/604.1',
    )
    safari.add_init_script('window.EventSource = class extends EventTarget { close() {} }; localStorage.setItem("nb:lock", "off");')
    safari.route('**/*', route)
    iphone = safari.new_page()
    iphone.goto(origin+'/settings')
    expect(iphone.locator('#main [data-push-state]')).to_have_text('из приложения')
    iphone.locator('#main [data-install]').click()
    instruction = iphone.get_by_role('dialog', name='Nebula на главный экран')
    expect(instruction).to_contain_text('На экран „Домой“')
    expect(instruction).to_contain_text('так приходят и пуш-уведомления')
    assert iphone.evaluate("""async () => {
        const pwa = await import('/static/js/pwa.js');
        Object.defineProperty(navigator, 'standalone', { value: true });
        return pwa.standalone() && !pwa.canInstall();
    }""")
    assert [path for path,_ in writes if path.startswith('/api/push/')] == ['/api/push/subscribe','/api/push/unsubscribe']
    safari.close()
    browser.close()
    print('Chromium fixtures passed for Copy, Settings, Trades, and PWA install and push.')
