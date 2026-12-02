"""Replay the native trader ranking and profile against an isolated test server on AVD 5560."""
import argparse
import json
from hashlib import sha256
from pathlib import Path
import re
from runpy import run_path
from subprocess import CalledProcessError, TimeoutExpired
from time import monotonic, sleep, time
from xml.etree import ElementTree

helpers = run_path(str(Path(__file__).with_name("browse-search-device.py")))
load = helpers["load"]
serve = run_path(str(Path(__file__).with_name("copy-device.py")))["start_server"]


class RankingDevice(helpers["Device"]):
    def __init__(self, adb):
        # The other dedicated AVDs belong to independent catalogue and controls runs.
        self.executable = adb
        self.serial = "emulator-5560"
        self.low_resolution = True
        self.original_preferences = None
        self.fixture_port = None
        self.dex_path = None
        self.console_touch = False

    def hover(self, x, y):
        self.shell(f"CLASSPATH={self.dex_path}", "app_process", "/system/bin", "TraderFixturePointer", x, y)

    def shell(self, *args, timeout=80):
        return super().shell(*args, timeout=timeout)

    def touch(self, x, y, pressed):
        self.adb("emu", "event", "mouse", round(x * 32767 / 412),
                 round(y * 32767 / 838), 0, int(pressed))

    def tap_at(self, x, y):
        if self.console_touch:
            self.touch(x, y, True)
            sleep(.12)
            self.touch(x, y, False)
        else:
            self.shell("input", "tap", x, y)

    def tap(self, label, exact=True):
        self.tap_at(*self.point(label, exact=exact))

    def swipe(self, x1, y1, x2, y2, duration=410):
        if not self.console_touch:
            return super().swipe(x1, y1, x2, y2, duration)
        self.touch(x1, y1, True)
        for step in range(1, 9):
            sleep(duration / 8000)
            self.touch(x1 + (x2 - x1) * step / 8, y1 + (y2 - y1) * step / 8, True)
        self.touch(x2, y2, False)

    def nodes(self):
        for attempt in range(5):
            try:
                if self.dex_path is not None:
                    xml = self.shell(f"CLASSPATH={self.dex_path}", "app_process", "/system/bin", "CopyUiTree")
                    return list(ElementTree.fromstring(xml).iter("node"))
                return super().nodes()
            except (LookupError, ElementTree.ParseError, TimeoutExpired, CalledProcessError):
                if attempt == 4:
                    raise
                sleep(.8)

    def restore(self):
        if self.fixture_port is not None:
            try:
                self.shell("am", "force-stop", "com.kontur.market", timeout=85)
                if self.original_preferences is not None:
                    self.write_preferences(self.original_preferences)
            finally:
                self.adb("reverse", "--remove", f"tcp:{self.fixture_port}")


class RankingFixture:
    def __init__(self):
        self.calls = []
        self.watch = []
        self.account = load("accounts")["accounts"][0]
        self.profile = load("trader")
        self.wallet = self.profile["wallet"]
        self.extra = load("trader_parity")
        self.player = load("ap_parity_player")
        self.positions = [dict(row, avg_price=price) for row, price in zip(load("trader_positions"), [.72, .75, .76, .71, .22, .60])]
        self.rows = [dict(row, rank=index + 1, pnl=26000 - index * 500, name=f"Орион {index + 1}", image="")
                     for index, row in enumerate(load("traders"))]
        self.rows[0]["wallet"] = self.wallet
        known = set()
        for row in self.rows:
            if row["wallet"] in known:
                row["wallet"] = "0x" + str(row["rank"]).zfill(40)
            known.add(row["wallet"])

    def answer(self, method, path, query, body):
        try:
            return 200, self.reply(method, path, query, body)
        except (ValueError, KeyError) as error:
            return 400, {"error": str(error)}

    def reply(self, method, path, query, body):
        self.calls.append({"method": method, "path": path, **({"query": query} if query else {}),
                           **({"body": body} if body is not None else {})})
        match method, path:
            case "GET", "/api/session":
                return {"user": {"id": 1, "username": "Тест рейтинга"}, "account": self.account}
            case "POST", "/api/watchlist":
                self.watch = [row for row in self.watch if (row["kind"], row["key"]) != (body["kind"], body["key"])]
                if body["on"]:
                    self.watch.append(body)
                return {"on": body["on"]}
            case "GET", "/api/watchlist":
                return self.watch
            case "GET", "/api/traders":
                size, page = int(query.get("size", 25)), int(query.get("page", 1))
                return {"rows": self.rows[(page - 1) * size:page * size], "page": page, "size": size,
                        "period": query.get("period", "all"), "sort": query.get("sort", "pnl"),
                        "total": len(self.rows), "ready": len(self.rows), "hist": {"win": list(range(1, 21))},
                        "ranges": {"pnl": [400, 26000]}, "tags": {"whale": "Кит", "active": "Активный"}}
            case "GET", "/api/trader":
                return self.profile
            case "GET", "/api/trader/brief":
                return dict(self.rows[0], known=True, wins=self.rows[0]["pwins"])
            case "GET", "/api/trader/categories":
                return self.extra["categories"]
            case "GET", "/api/trader/positions":
                rows = self.extra["closed"] if query.get("status") == "CLOSED" else self.positions
                return {"data": {"rows": rows, "next": None}, "fetched": int(time())}
            case "GET", "/api/trader/trades":
                return {"data": {"rows": self.extra["trades"], "next": None}, "fetched": int(time())}
            case "GET", "/api/trader/pnl":
                return {"data": self.extra["month"], "fetched": int(time())}
            case "GET", "/api/autopilot/player":
                return self.player
            case "GET", "/api/notifications":
                return {"rows": [], "unread": 0}
            case "GET", "/api/accounts/summary":
                return load("accounts")
            case "GET", "/api/home":
                return {"featured": {"data": []}, "volume": {"data": {}}}
            case _:
                if method != "GET":
                    raise ValueError(f"Unexpected fixture mutation: {path}")
                return []


def bounds(node):
    return tuple(map(int, re.findall(r"\d+", node.get("bounds", ""))))


def label_matches(node, text, exact):
    labels = (node.get("text", ""), node.get("content-desc", ""))
    return any(value == text if exact else text in value for value in labels)


def scan(device, text, exact=True, candidates=5, top=100, bottom=730):
    for index in range(candidates):
        nodes = device.nodes()
        if any("isn't responding" in (node.get("text") or "") for node in nodes):
            raise LookupError("Android displayed an application not responding dialog before the action")
        hits = [node for node in nodes if label_matches(node, text, exact) and len(bounds(node)) == 4]
        for node in hits:
            x1, y1, x2, y2 = bounds(node)
            if x2 > x1 and y2 > y1 and top <= (y1 + y2) // 2 <= bottom:
                return node
        if index + 1 < candidates:
            if hits and sum(bounds(hits[0])[1:4:2]) // 2 < top:
                device.swipe(204, 355, 204, 570, 380)
            else:
                device.swipe(207, 690, 207, 300, 430)
            sleep(.28)
    desc = [(node.get("text") or node.get("content-desc"), node.get("bounds")) for node in nodes
            if node.get("text") or node.get("content-desc")]
    raise LookupError(f"{text!r} not visible after scroll. Last AX: {desc}")


def point(node):
    x1, y1, x2, y2 = bounds(node)
    return (x1 + x2) // 2, (y1 + y2) // 2


def selected(device, label):
    for _ in range(3):
        node = device.node(label, seconds=30)
        if node.get("selected") == "true":
            return node
    raise AssertionError(f"{label!r} was not selected after input")


def request(fixture, path, check, after=0):
    deadline = monotonic() + 135
    while True:
        hit = next((call for call in fixture.calls[after:] if call["path"] == path and check(call)), None)
        if hit:
            return hit
        if monotonic() >= deadline:
            break
        sleep(.25)
    raise AssertionError(f"Missing request to {path} after sequence {after}. Tail: {fixture.calls[-12:]}")


def rating(device, data, evidence):
    device.launch("/traders?category=politics&period=month&size=10")
    initial = request(data, "/api/traders", lambda c: c.get("query", {}) ==
                      {"sort": "pnl", "period": "month", "category": "politics", "size": "10"})
    evidence["initial"] = initial
    print("ranking received exact deep-link parameters", flush=True)
    dot = scan(device, "Трейдер 4", candidates=4)
    device.tap_at(*point(dot))
    selected(device, "Трейдер 4")
    fourth = scan(device, "Орион 4", exact=False, candidates=2)
    evidence["rail"] = {"selected": 4, "visible": fourth.get("text") or fourth.get("content-desc")}
    print("rail dot selected 4 through real Android input", flush=True)

    filters = scan(device, "Фильтры", candidates=7)
    device.tap_at(*point(filters))
    device.node("Только с открытыми ставками", exact=False, seconds=20)
    before = len(data.calls)
    x, y = point(device.node("Закрыть", seconds=20))
    x = 204
    device.swipe(x, y, x, y + 230, 520)
    device.node("Фильтры", seconds=20)
    assert all(not label_matches(node, "Только с открытыми ставками", False) for node in device.nodes())
    assert all(call.get("query", {}).get("active") is None for call in data.calls[before:])
    evidence["filters"] = {"opened": True, "dismissed_by_drag": True, "applied": False}
    print("filter sheet dismissed by touch drag", flush=True)

    name = scan(device, "Орион 1", exact=False, top=210, candidates=8)
    _, y = point(name)
    if device.dex_path:
        gain = scan(device, "+$26K", candidates=1, top=190)
        device.hover(*point(gain))
        detail = device.node("000,00", exact=False, seconds=12)
        evidence["rating_tooltip"] = detail.get("text")
        device.hover(8, 145)
        print("rating tooltip opened on Android mouse hover", flush=True)

    before = len(data.calls)
    device.swipe(73, y, 171, y, 520)
    device.tap("★ Избранное")
    posted = request(data, "/api/watchlist", lambda c: c["method"] == "POST" and c["body"].get("key") == data.wallet, before)
    assert posted["body"]["kind"] == "trader" and posted["body"]["on"] is True
    evidence["right_swipe"] = posted
    print("short right swipe and favorite button sent the selected wallet", flush=True)

    name = scan(device, "Орион 1", exact=False, top=210, candidates=3)
    _, y = point(name)
    before = len(data.calls)
    device.swipe(346, y, 55, y, 390)
    device.node("Копировать трейдера", seconds=35)
    leader = request(data, "/api/trader", lambda c: c.get("query", {}).get("wallet") == data.wallet, before)
    evidence["left_swipe"] = {"route": f"/copy-trading/new?leader={data.wallet}", "leader_lookup": leader}
    print("long left swipe opened the copy wizard", flush=True)


def profile(device, data, evidence):
    device.shell("am", "force-stop", "com.kontur.market", timeout=85)
    device.launch(f"/traders/{data.wallet}?tab=positions")
    first = request(data, "/api/trader/positions", lambda c: c.get("query", {}).get("wallet") == data.wallet)
    evidence["positions"] = first
    print("profile received the native positions request", flush=True)
    heading = scan(device, "Цена входа ·", exact=False, candidates=10, top=130, bottom=650)
    if device.dex_path:
        band = scan(device, "70–80¢", top=140, bottom=705, candidates=2)
        device.hover(*point(band))
        detail = device.node("70–80¢: 4", seconds=20)
        evidence["histogram_tooltip"] = detail.get("text")
        device.hover(7, 132)
        print("position price band showed 70–80¢: 4 on Android hover", flush=True)
    _, y = point(heading)
    before = len(data.calls)
    device.swipe(345, y, 68, y, 450)
    visited = request(data, "/api/trader/categories", lambda c: c.get("query", {}).get("wallet") == data.wallet, before)
    evidence["swipe_to_categories"] = visited
    print("profile swipe switched from positions to categories", flush=True)

    tab = scan(device, "Сделки", candidates=3)
    before = len(data.calls)
    device.tap_at(*point(tab))
    trade_request = request(data, "/api/trader/trades", lambda c: c.get("query", {}).get("wallet") == data.wallet, before)
    scan(device, data.extra["trades"][0]["title"], exact=False, candidates=3)
    evidence["compact_trades"] = {"request": trade_request, "card": data.extra["trades"][0]["title"]}
    print("profile trades used the compact card data", flush=True)


def parse_args():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--apk", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--case", choices=("rating", "profile", "all"), default="all")
    parser.add_argument("--already-installed", action="store_true")
    parser.add_argument("--device-dex", type=Path, help="DEX containing CopyUiTree and TraderFixturePointer")
    parser.add_argument("--console-touch", action="store_true", help="Inject touch through the emulator console")
    return parser.parse_args()


def main():
    args = parse_args()
    device, fixture = RankingDevice(args.adb), RankingFixture()
    server = serve(fixture)
    evidence = {"serial": device.serial, "runtime": "AOSP API 28 · 412×838 px at 160 dpi",
                "apk_sha256": sha256(args.apk.read_bytes()).hexdigest()}
    try:
        device.provision(args.apk, server.server_port, already_installed=args.already_installed)
        if args.console_touch:
            device.console_touch = True
            device.shell("cmd", "statusbar", "collapse")
        if args.device_dex is not None:
            device.dex_path = "/data/local/tmp/trader-fixture.dex"
            device.adb("push", args.device_dex, device.dex_path)
        failures = []
        for name, run in (("rating", rating), ("profile", profile)):
            if args.case in ("all", name):
                evidence[name] = {}
                try:
                    run(device, fixture, evidence[name])
                except (AssertionError, LookupError, TimeoutExpired, CalledProcessError) as error:
                    evidence[name]["error"] = str(error)
                    failures.append(name)
                    print(f"{name}: {error}", flush=True)
        if failures:
            raise AssertionError("Fixture checks failed: " + ", ".join(failures))
    finally:
        args.output.write_text(json.dumps(evidence, ensure_ascii=False, indent=2) + "\n")
        try:
            device.restore()
        finally:
            server.shutdown()
            server.server_close()


if __name__ == "__main__":
    main()
