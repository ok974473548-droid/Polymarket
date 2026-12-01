"""1.38 route registry: every route of 1.37 is still there with the same method; unknown methods answer 405;
every private route refuses an anonymous call; the list of routes is public and complete."""
import json
import unittest
import urllib.error
import urllib.request

import app
from test_ops import Server

# the /api routes of 1.37.0 (taken from its chain of conditions), besides the two event streams
GET_137 = ['/api/account', '/api/account/activity', '/api/account/history', '/api/account/orders', '/api/account/positions',
           '/api/accounts/summary', '/api/admin/invites', '/api/admin/users', '/api/auth/invite', '/api/autopilot',
           '/api/autopilot/backtest', '/api/autopilot/bets', '/api/autopilot/candidates', '/api/autopilot/decisions',
           '/api/autopilot/events', '/api/autopilot/log', '/api/autopilot/player', '/api/autopilot/summary', '/api/book',
           '/api/copy/events', '/api/copy/profiles', '/api/copy/trade', '/api/copy/trades', '/api/crypto-round', '/api/event',
           '/api/event-trades', '/api/first-steps', '/api/health', '/api/holders', '/api/home', '/api/hot', '/api/markets', '/api/me',
           '/api/news', '/api/notifications', '/api/prices', '/api/push/key', '/api/push/latest', '/api/search', '/api/search/full',
           '/api/search/home', '/api/search/saved', '/api/search/status', '/api/session', '/api/status', '/api/tags', '/api/trader',
           '/api/trader/brief', '/api/trader/categories', '/api/trader/pnl', '/api/trader/positions', '/api/trader/trades',
           '/api/traders', '/api/watchlist']
POST_137 = ['/api/account/deposit', '/api/account/transfer', '/api/account/withdraw', '/api/admin/invite', '/api/admin/invite/revoke',
            '/api/admin/user/block', '/api/admin/user/delete', '/api/auth/login', '/api/auth/logout', '/api/auth/password',
            '/api/auth/register', '/api/auth/setup', '/api/autopilot/action', '/api/autopilot/backtest', '/api/autopilot/enable',
            '/api/autopilot/review', '/api/autopilot/risk/reset', '/api/autopilot/settings', '/api/copy/profile',
            '/api/copy/profile/delete', '/api/copy/profile/pause', '/api/copy/profile/rename', '/api/copy/trade',
            '/api/copy/trade/delete', '/api/copy/trade/pause', '/api/copy/trade/update', '/api/notifications/hide',
            '/api/notifications/read', '/api/order', '/api/order/cancel', '/api/push/subscribe', '/api/push/unsubscribe', '/api/quote',
            '/api/search/recent/clear', '/api/search/recent/forget', '/api/search/saved', '/api/search/saved/delete',
            '/api/search/saved/update', '/api/search/visit', '/api/watchlist']
# routes that worked without signing in in 1.37 and still must
PUBLIC_137 = {'/api/auth/invite', '/api/book', '/api/crypto-round', '/api/event', '/api/event-trades', '/api/health', '/api/holders',
              '/api/home', '/api/hot', '/api/markets', '/api/news', '/api/prices', '/api/push/key', '/api/search', '/api/search/full',
              '/api/search/home', '/api/search/status', '/api/session', '/api/status', '/api/tags', '/api/trader', '/api/trader/brief',
              '/api/trader/categories', '/api/trader/pnl', '/api/trader/positions', '/api/trader/trades', '/api/traders'}


class RegistryTest(unittest.TestCase):
    def test_every_137_route_is_registered_with_its_method(self):
        missing = [("GET", p) for p in GET_137 if ("GET", p) not in app.ROUTES]
        missing += [("POST", p) for p in POST_137 if ("POST", p) not in app.ROUTES]
        self.assertEqual(missing, [])
        self.assertEqual(len(GET_137) + len(POST_137), 94)

    def test_access_did_not_change(self):
        for p in GET_137:
            want = "public" if p in PUBLIC_137 else ("admin" if p.startswith("/api/admin/") else "user")
            self.assertEqual(app.ROUTES[("GET", p)].access, want, p)

    def test_every_route_says_what_it_does(self):
        for r in app.ROUTES.values():
            self.assertTrue(r.doc, f"{r.method} {r.path}")
            self.assertIn(r.access, app.ACCESS)

    def test_a_route_cannot_be_registered_twice(self):
        with self.assertRaises(ValueError):
            app.api("GET", "/api/health")(lambda c: None)


class DispatchTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.s = Server()
        cls.s.call("/api/auth/setup", {"username": "owner", "password": "password123"})

    @classmethod
    def tearDownClass(cls):
        cls.s.close()

    def test_private_routes_refuse_anonymous_calls(self):
        for (method, path), r in sorted(app.ROUTES.items()):
            if r.access == "public" or method != "GET":
                continue
            status, data, _ = self.s.call(path)
            self.assertEqual(status, 401, path)
            self.assertIn("error", data)

    def test_private_posts_refuse_anonymous_calls(self):
        for (method, path), r in sorted(app.ROUTES.items()):
            if r.access == "public" or method != "POST":
                continue
            self.assertEqual(self.s.call(path, {})[0], 401, path)

    def test_wrong_method_is_405_with_allow(self):
        req = urllib.request.Request(self.s.base + "/api/order")       # POST only
        with self.assertRaises(urllib.error.HTTPError) as err:
            urllib.request.urlopen(req)
        self.assertEqual(err.exception.code, 405)
        self.assertEqual(err.exception.headers["Allow"], "POST")
        self.assertIn("error", json.loads(err.exception.read()))

    def test_unknown_route_is_404(self):
        self.assertEqual(self.s.call("/api/no-such-thing")[0], 404)
        self.assertEqual(self.s.call("/api/no-such-thing", {})[0], 404)

    def test_route_list_is_public(self):
        status, data, _ = self.s.call("/api/routes")
        self.assertEqual(status, 200)
        listed = {(r["method"], r["path"]) for r in data["routes"]}
        self.assertEqual(listed, set(app.ROUTES))


if __name__ == "__main__":
    unittest.main()
