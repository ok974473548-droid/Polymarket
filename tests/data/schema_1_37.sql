-- Schema of a 1.37.0 database (made by kontur/db.py of 1.37.0), for tests/test_migrations.py
CREATE TABLE accounts(
  id INTEGER PRIMARY KEY,
  user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  kind TEXT NOT NULL CHECK(kind IN ('main','copy')),
  name TEXT NOT NULL,
  balance REAL NOT NULL DEFAULT 0,
  paused INTEGER NOT NULL DEFAULT 0,
  created REAL NOT NULL
);
CREATE TABLE ap_bets(
  id INTEGER PRIMARY KEY,
  user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  account_id INTEGER NOT NULL,
  wallet TEXT NOT NULL,
  copy_trade_id INTEGER,
  token_id TEXT NOT NULL,
  condition_id TEXT NOT NULL,
  title TEXT NOT NULL DEFAULT '',
  outcome TEXT NOT NULL DEFAULT '',
  event_slug TEXT NOT NULL DEFAULT '',
  image TEXT NOT NULL DEFAULT '',
  opened REAL NOT NULL,
  shares REAL NOT NULL DEFAULT 0,
  bought REAL NOT NULL DEFAULT 0,
  cost REAL NOT NULL DEFAULT 0,
  proceeds REAL NOT NULL DEFAULT 0,
  status TEXT NOT NULL DEFAULT 'open' CHECK(status IN ('open','closed')),
  closed REAL,
  pnl REAL
);
CREATE TABLE ap_decisions(
  id INTEGER PRIMARY KEY,
  user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  wallet TEXT NOT NULL DEFAULT '',
  copy_trade_id INTEGER,
  at REAL NOT NULL,
  kind TEXT NOT NULL,
  policy_version INTEGER NOT NULL,
  reason TEXT NOT NULL,
  snapshot TEXT NOT NULL DEFAULT '{}'
);
CREATE TABLE ap_log(
  id INTEGER PRIMARY KEY,
  user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  at REAL NOT NULL,
  kind TEXT NOT NULL,
  wallet TEXT NOT NULL DEFAULT '',
  text TEXT NOT NULL
);
CREATE TABLE ap_players(
  user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  wallet TEXT NOT NULL,
  state TEXT NOT NULL CHECK(state IN ('active','bench','retired','banned')),
  since REAL NOT NULL,
  bench_since REAL,
  active_since REAL,
  pinned INTEGER NOT NULL DEFAULT 0,
  manual INTEGER NOT NULL DEFAULT 0,
  early INTEGER NOT NULL DEFAULT 0,
  copy_trade_id INTEGER,
  reason TEXT NOT NULL DEFAULT '',
  until REAL,
  checked REAL,
  shadow TEXT,
  frozen INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY(user_id, wallet)
);
CREATE TABLE board(
  board TEXT NOT NULL,
  rank INTEGER NOT NULL,
  wallet TEXT NOT NULL,
  name TEXT NOT NULL DEFAULT '',
  image TEXT NOT NULL DEFAULT '',
  pnl REAL,
  volume REAL,
  synced REAL NOT NULL,
  PRIMARY KEY(board, wallet)
);
CREATE TABLE cache(
  key TEXT PRIMARY KEY, stamp REAL NOT NULL, body TEXT NOT NULL
);
CREATE TABLE census(
  id INTEGER PRIMARY KEY CHECK(id=1),
  cursor TEXT, seen INTEGER NOT NULL DEFAULT 0, started REAL,
  last_count INTEGER, last_finished REAL
);
CREATE TABLE copy_events(
  id INTEGER PRIMARY KEY,
  copy_trade_id INTEGER NOT NULL REFERENCES copy_trades(id) ON DELETE CASCADE,
  account_id INTEGER NOT NULL,
  leader TEXT NOT NULL,
  status TEXT NOT NULL CHECK(status IN ('filled','skipped','failed','waiting')),
  reason TEXT NOT NULL DEFAULT '',
  side TEXT NOT NULL,
  title TEXT NOT NULL DEFAULT '',
  outcome TEXT NOT NULL DEFAULT '',
  event_slug TEXT NOT NULL DEFAULT '',
  image TEXT NOT NULL DEFAULT '',
  leader_price REAL,
  leader_size REAL,
  amount REAL,
  shares REAL,
  price REAL,
  order_id INTEGER,
  leader_tx TEXT NOT NULL DEFAULT '',
  at REAL NOT NULL
, trade_key TEXT NOT NULL DEFAULT '', source TEXT NOT NULL DEFAULT 'poll', leader_ts REAL, detected REAL, key_hash INTEGER, outcome_id INTEGER, checks TEXT);
CREATE TABLE copy_trades(
  id INTEGER PRIMARY KEY,
  account_id INTEGER NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
  leader TEXT NOT NULL,
  nickname TEXT NOT NULL DEFAULT '',
  sizing TEXT NOT NULL CHECK(sizing IN ('fixed','percent')),
  amount REAL,
  percent REAL,
  max_per_trade REAL,
  daily_limit REAL,
  price_min REAL,
  price_max REAL,
  slippage REAL,
  notify INTEGER NOT NULL DEFAULT 1,
  paused INTEGER NOT NULL DEFAULT 0,
  cursor_ts INTEGER NOT NULL DEFAULT 0,
  cursor_keys TEXT NOT NULL DEFAULT '[]',
  last_check REAL,
  last_error TEXT NOT NULL DEFAULT '',
  created REAL NOT NULL
, autopilot INTEGER NOT NULL DEFAULT 0, mode TEXT NOT NULL DEFAULT 'normal');
CREATE TABLE equity_history(
  account_id INTEGER NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
  at REAL NOT NULL,
  equity REAL NOT NULL,
  PRIMARY KEY(account_id, at)
);
CREATE TABLE event_tags(
  event_slug TEXT PRIMARY KEY, tags TEXT NOT NULL, at REAL NOT NULL
);
CREATE TABLE fills(
  id INTEGER PRIMARY KEY,
  order_id INTEGER NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
  account_id INTEGER NOT NULL,
  token_id TEXT NOT NULL,
  side TEXT NOT NULL,
  price REAL NOT NULL,
  shares REAL NOT NULL,
  fee REAL NOT NULL,
  liquidity TEXT NOT NULL,
  at REAL NOT NULL
);
CREATE TABLE invites(
  id INTEGER PRIMARY KEY,
  token_hash TEXT NOT NULL UNIQUE,
  created_by INTEGER REFERENCES users(id) ON DELETE SET NULL,
  note TEXT NOT NULL DEFAULT '',
  created REAL NOT NULL,
  expires REAL NOT NULL,
  used_by INTEGER REFERENCES users(id) ON DELETE SET NULL,
  used_at REAL,
  revoked INTEGER NOT NULL DEFAULT 0
);
CREATE TABLE kv(
  key TEXT PRIMARY KEY, value TEXT NOT NULL
);
CREATE TABLE ledger(
  id INTEGER PRIMARY KEY,
  account_id INTEGER NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
  kind TEXT NOT NULL,
  amount REAL NOT NULL,
  balance_after REAL NOT NULL,
  note TEXT NOT NULL DEFAULT '',
  ref INTEGER,
  at REAL NOT NULL
);
CREATE TABLE login_attempts(
  ip TEXT NOT NULL, at REAL NOT NULL
);
CREATE TABLE notifications(
  id INTEGER PRIMARY KEY,
  user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  kind TEXT NOT NULL,
  title TEXT NOT NULL,
  body TEXT NOT NULL DEFAULT '',
  link TEXT NOT NULL DEFAULT '',
  read INTEGER NOT NULL DEFAULT 0,
  at REAL NOT NULL
);
CREATE TABLE orders(
  id INTEGER PRIMARY KEY,
  account_id INTEGER NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
  token_id TEXT NOT NULL,
  condition_id TEXT NOT NULL,
  event_slug TEXT NOT NULL DEFAULT '',
  title TEXT NOT NULL DEFAULT '',
  outcome TEXT NOT NULL DEFAULT '',
  image TEXT NOT NULL DEFAULT '',
  side TEXT NOT NULL CHECK(side IN ('buy','sell')),
  type TEXT NOT NULL CHECK(type IN ('market','limit')),
  amount REAL,
  shares REAL,
  limit_price REAL,
  fee_rate REAL NOT NULL DEFAULT 0,
  fee_exponent REAL NOT NULL DEFAULT 1,
  taker_only INTEGER NOT NULL DEFAULT 1,
  reserved REAL NOT NULL DEFAULT 0,
  filled_shares REAL NOT NULL DEFAULT 0,
  filled_cost REAL NOT NULL DEFAULT 0,
  fees REAL NOT NULL DEFAULT 0,
  status TEXT NOT NULL,
  reason TEXT NOT NULL DEFAULT '',
  source TEXT NOT NULL DEFAULT 'manual',
  copy_trade_id INTEGER,
  expires REAL,
  created REAL NOT NULL,
  updated REAL NOT NULL
);
CREATE TABLE outcomes(
  id INTEGER PRIMARY KEY,
  token TEXT NOT NULL UNIQUE,
  title TEXT NOT NULL DEFAULT '',
  outcome TEXT NOT NULL DEFAULT '',
  event_slug TEXT NOT NULL DEFAULT '',
  image TEXT NOT NULL DEFAULT ''
);
CREATE TABLE positions(
  account_id INTEGER NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
  token_id TEXT NOT NULL,
  condition_id TEXT NOT NULL,
  event_slug TEXT NOT NULL DEFAULT '',
  title TEXT NOT NULL DEFAULT '',
  outcome TEXT NOT NULL DEFAULT '',
  outcome_index INTEGER,
  image TEXT NOT NULL DEFAULT '',
  shares REAL NOT NULL DEFAULT 0,
  cost REAL NOT NULL DEFAULT 0,
  bought REAL NOT NULL DEFAULT 0,
  realized REAL NOT NULL DEFAULT 0,
  last_price REAL,
  price_at REAL,
  status TEXT NOT NULL DEFAULT 'open',
  payout REAL,
  updated REAL NOT NULL,
  PRIMARY KEY(account_id, token_id)
);
CREATE TABLE push_subs(
  id INTEGER PRIMARY KEY,
  user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  endpoint TEXT NOT NULL UNIQUE,
  origin TEXT NOT NULL DEFAULT '',
  created REAL NOT NULL,
  fails INTEGER NOT NULL DEFAULT 0
);
CREATE TABLE saved_searches(
  id INTEGER PRIMARY KEY,
  user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  name TEXT NOT NULL,
  query TEXT NOT NULL DEFAULT '',
  kind TEXT NOT NULL DEFAULT 'all',
  params TEXT NOT NULL DEFAULT '{}',
  pinned INTEGER NOT NULL DEFAULT 1,
  notify INTEGER NOT NULL DEFAULT 0,
  seen TEXT NOT NULL DEFAULT '[]',
  created REAL NOT NULL,
  checked REAL,
  hits INTEGER NOT NULL DEFAULT 0
);
CREATE TABLE scout_packs(
  wallet TEXT PRIMARY KEY,
  n INTEGER NOT NULL,
  latest REAL,
  data BLOB NOT NULL
);
CREATE TABLE scout_wallets(
  wallet TEXT PRIMARY KEY,
  name TEXT NOT NULL DEFAULT '',
  image TEXT NOT NULL DEFAULT '',
  sources TEXT NOT NULL DEFAULT '[]',
  added REAL NOT NULL,
  priority INTEGER NOT NULL DEFAULT 0,
  profiled REAL,
  kind TEXT,
  facts TEXT,
  metrics TEXT,
  score REAL,
  error TEXT NOT NULL DEFAULT ''
);
CREATE VIRTUAL TABLE search_fts USING fts5(
  title, body, tokenize='unicode61 remove_diacritics 2', prefix='2 3 4'
);
CREATE TABLE search_history(
  user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  kind TEXT NOT NULL CHECK(kind IN ('query','open')),
  key TEXT NOT NULL,
  title TEXT NOT NULL DEFAULT '',
  subtitle TEXT NOT NULL DEFAULT '',
  image TEXT NOT NULL DEFAULT '',
  url TEXT NOT NULL DEFAULT '',
  at REAL NOT NULL,
  PRIMARY KEY(user_id, kind, key)
);
CREATE TABLE search_items(
  id INTEGER PRIMARY KEY,
  kind TEXT NOT NULL,
  key TEXT NOT NULL,
  title TEXT NOT NULL,
  image TEXT NOT NULL DEFAULT '',
  pop REAL NOT NULL DEFAULT 0,
  data TEXT NOT NULL DEFAULT '{}',
  updated REAL NOT NULL,
  UNIQUE(kind, key)
);
CREATE VIRTUAL TABLE search_vocab USING fts5vocab(search_fts, 'row');
CREATE TABLE series(
  name TEXT NOT NULL, day TEXT NOT NULL, value REAL NOT NULL,
  PRIMARY KEY(name, day)
);
CREATE TABLE sessions(
  token_hash TEXT PRIMARY KEY,
  user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  created REAL NOT NULL,
  expires REAL NOT NULL
);
CREATE TABLE users(
  id INTEGER PRIMARY KEY,
  username TEXT NOT NULL UNIQUE COLLATE NOCASE,
  pw_hash TEXT NOT NULL,
  pw_salt TEXT NOT NULL,
  is_admin INTEGER NOT NULL DEFAULT 0,
  created REAL NOT NULL
, blocked INTEGER NOT NULL DEFAULT 0, last_login REAL);
CREATE TABLE wallet_closed(
  wallet TEXT PRIMARY KEY,
  synced REAL NOT NULL,
  capped INTEGER NOT NULL DEFAULT 0,
  n INTEGER NOT NULL DEFAULT 0,
  data BLOB NOT NULL
);
CREATE TABLE wallets(
  wallet TEXT PRIMARY KEY,
  name TEXT NOT NULL DEFAULT '',
  image TEXT NOT NULL DEFAULT '',
  positions INTEGER,
  active INTEGER,
  gains REAL,
  losses REAL,
  wins INTEGER,
  win_rate REAL,
  networth REAL,
  pnl REAL,
  volume REAL,
  pnl_15d REAL,
  pct_15d REAL,
  cap_eff_30d REAL,
  streak INTEGER,
  join_date REAL,
  partial INTEGER NOT NULL DEFAULT 0,
  priority INTEGER NOT NULL DEFAULT 0,
  stats_at REAL,
  hot_at REAL,
  error TEXT NOT NULL DEFAULT ''
, pstats TEXT);
CREATE TABLE watchlist(
  user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  kind TEXT NOT NULL CHECK(kind IN ('trader','event','tag')),
  key TEXT NOT NULL,
  label TEXT NOT NULL DEFAULT '',
  image TEXT NOT NULL DEFAULT '',
  created REAL NOT NULL,
  PRIMARY KEY(user_id, kind, key)
);
CREATE INDEX ap_bets_episode ON ap_bets(user_id, copy_trade_id, status);
CREATE INDEX ap_bets_open ON ap_bets(user_id, status);
CREATE INDEX ap_bets_wallet ON ap_bets(user_id, wallet, status);
CREATE INDEX ap_decisions_user ON ap_decisions(user_id, at);
CREATE INDEX ap_decisions_wallet ON ap_decisions(user_id, wallet, id);
CREATE INDEX cache_stamp ON cache(stamp);
CREATE INDEX copy_events_account ON copy_events(account_id, id);
CREATE INDEX copy_events_at ON copy_events(at);
CREATE INDEX copy_events_hash ON copy_events(copy_trade_id, key_hash);
CREATE INDEX copy_trades_leader ON copy_trades(leader);
CREATE INDEX fills_order ON fills(order_id);
CREATE INDEX ledger_account ON ledger(account_id, id);
CREATE INDEX notifications_user ON notifications(user_id, id);
CREATE INDEX orders_account ON orders(account_id, status);
CREATE INDEX orders_open ON orders(status) WHERE status='open';
CREATE INDEX orders_token_open ON orders(token_id) WHERE status='open';
CREATE INDEX positions_account ON positions(account_id, status);
CREATE INDEX positions_token_open ON positions(token_id) WHERE status='open';
CREATE INDEX push_subs_user ON push_subs(user_id);
CREATE INDEX scout_wallets_profiled ON scout_wallets(profiled);
