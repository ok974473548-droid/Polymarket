"""SQLite storage. One file, created on first start; later versions add tables idempotently."""

import hashlib
import sqlite3
import time
from pathlib import Path

from . import packs

SCHEMA = """
CREATE TABLE IF NOT EXISTS users(
  id INTEGER PRIMARY KEY,
  username TEXT NOT NULL UNIQUE COLLATE NOCASE,
  pw_hash TEXT NOT NULL,
  pw_salt TEXT NOT NULL,
  is_admin INTEGER NOT NULL DEFAULT 0,
  created REAL NOT NULL
);
CREATE TABLE IF NOT EXISTS sessions(
  token_hash TEXT PRIMARY KEY,
  user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  created REAL NOT NULL,
  expires REAL NOT NULL
);
CREATE TABLE IF NOT EXISTS invites(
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
CREATE TABLE IF NOT EXISTS login_attempts(
  ip TEXT NOT NULL, at REAL NOT NULL
);

-- Virtual money. kind: main (one per user) or copy (copy-trading profile).
CREATE TABLE IF NOT EXISTS accounts(
  id INTEGER PRIMARY KEY,
  user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  kind TEXT NOT NULL CHECK(kind IN ('main','copy')),
  name TEXT NOT NULL,
  balance REAL NOT NULL DEFAULT 0,
  paused INTEGER NOT NULL DEFAULT 0,
  created REAL NOT NULL
);
CREATE TABLE IF NOT EXISTS ledger(
  id INTEGER PRIMARY KEY,
  account_id INTEGER NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
  kind TEXT NOT NULL,
  amount REAL NOT NULL,
  balance_after REAL NOT NULL,
  note TEXT NOT NULL DEFAULT '',
  ref INTEGER,
  at REAL NOT NULL
);
CREATE TABLE IF NOT EXISTS orders(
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
CREATE INDEX IF NOT EXISTS orders_open ON orders(status) WHERE status='open';
CREATE TABLE IF NOT EXISTS fills(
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
CREATE TABLE IF NOT EXISTS positions(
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
CREATE TABLE IF NOT EXISTS equity_history(
  account_id INTEGER NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
  at REAL NOT NULL,
  equity REAL NOT NULL,
  PRIMARY KEY(account_id, at)
);

-- Copy trading.
CREATE TABLE IF NOT EXISTS copy_trades(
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
);
CREATE TABLE IF NOT EXISTS copy_events(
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
);

-- 1.3.0: what copy events show about an outcome (market title, outcome name, event, picture), stored once per token.
CREATE TABLE IF NOT EXISTS outcomes(
  id INTEGER PRIMARY KEY,
  token TEXT NOT NULL UNIQUE,
  title TEXT NOT NULL DEFAULT '',
  outcome TEXT NOT NULL DEFAULT '',
  event_slug TEXT NOT NULL DEFAULT '',
  image TEXT NOT NULL DEFAULT ''
);

-- Personal lists and messages.
CREATE TABLE IF NOT EXISTS watchlist(
  user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  kind TEXT NOT NULL CHECK(kind IN ('trader','event','tag')),
  key TEXT NOT NULL,
  label TEXT NOT NULL DEFAULT '',
  image TEXT NOT NULL DEFAULT '',
  created REAL NOT NULL,
  PRIMARY KEY(user_id, kind, key)
);
CREATE TABLE IF NOT EXISTS notifications(
  id INTEGER PRIMARY KEY,
  user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  kind TEXT NOT NULL,
  title TEXT NOT NULL,
  body TEXT NOT NULL DEFAULT '',
  link TEXT NOT NULL DEFAULT '',
  read INTEGER NOT NULL DEFAULT 0,
  at REAL NOT NULL
);

-- Public data caches and background statistics.
CREATE TABLE IF NOT EXISTS cache(
  key TEXT PRIMARY KEY, stamp REAL NOT NULL, body TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS board(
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
CREATE TABLE IF NOT EXISTS wallets(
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
);
CREATE TABLE IF NOT EXISTS event_tags(
  event_slug TEXT PRIMARY KEY, tags TEXT NOT NULL, at REAL NOT NULL
);
CREATE TABLE IF NOT EXISTS series(
  name TEXT NOT NULL, day TEXT NOT NULL, value REAL NOT NULL,
  PRIMARY KEY(name, day)
);
CREATE TABLE IF NOT EXISTS census(
  id INTEGER PRIMARY KEY CHECK(id=1),
  cursor TEXT, seen INTEGER NOT NULL DEFAULT 0, started REAL,
  last_count INTEGER, last_finished REAL
);
INSERT OR IGNORE INTO census(id, seen) VALUES(1, 0);
CREATE TABLE IF NOT EXISTS kv(
  key TEXT PRIMARY KEY, value TEXT NOT NULL
);

-- Autopilot: shared candidate pool and per-user roster (see AUTOPILOT.md).
CREATE TABLE IF NOT EXISTS scout_wallets(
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
-- Closed positions of a rated trader for incremental statistics (1.3.0): token hash -> total P&L, last event.
CREATE TABLE IF NOT EXISTS wallet_closed(
  wallet TEXT PRIMARY KEY,
  synced REAL NOT NULL,
  capped INTEGER NOT NULL DEFAULT 0,
  n INTEGER NOT NULL DEFAULT 0,
  data BLOB NOT NULL
);
-- A wallet's scouted bets, packed column by column into one zlib record (kontur/packs.py; was scout_bets).
CREATE TABLE IF NOT EXISTS scout_packs(
  wallet TEXT PRIMARY KEY,
  n INTEGER NOT NULL,
  latest REAL,
  data BLOB NOT NULL
);
CREATE TABLE IF NOT EXISTS ap_players(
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
CREATE TABLE IF NOT EXISTS ap_bets(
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
CREATE INDEX IF NOT EXISTS ap_bets_open ON ap_bets(user_id, status);
CREATE TABLE IF NOT EXISTS ap_log(
  id INTEGER PRIMARY KEY,
  user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  at REAL NOT NULL,
  kind TEXT NOT NULL,
  wallet TEXT NOT NULL DEFAULT '',
  text TEXT NOT NULL
);
-- Versioned decisions preserve the data and limits known when an action was taken.
-- Existing copy history stays intact; policy v2 starts its risk baselines prospectively.
CREATE TABLE IF NOT EXISTS ap_decisions(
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

-- Smart search (1.2): index, saved searches, recent queries and opened items.
CREATE TABLE IF NOT EXISTS search_items(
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
CREATE VIRTUAL TABLE IF NOT EXISTS search_fts USING fts5(
  title, body, tokenize='unicode61 remove_diacritics 2', prefix='2 3 4'
);
CREATE VIRTUAL TABLE IF NOT EXISTS search_vocab USING fts5vocab(search_fts, 'row');
CREATE TABLE IF NOT EXISTS saved_searches(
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
CREATE TABLE IF NOT EXISTS search_history(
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
-- 1.36: web push subscriptions (one per browser/phone); the push carries no data, see kontur/push.py
CREATE TABLE IF NOT EXISTS push_subs(
  id INTEGER PRIMARY KEY,
  user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  endpoint TEXT NOT NULL UNIQUE,
  origin TEXT NOT NULL DEFAULT '',
  created REAL NOT NULL,
  fails INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS push_subs_user ON push_subs(user_id);
-- 1.38: what the browsers would block under the Content Security Policy (counted per distinct violation)
CREATE TABLE IF NOT EXISTS csp_reports(
  directive TEXT NOT NULL,
  blocked TEXT NOT NULL,
  source TEXT NOT NULL,
  count INTEGER NOT NULL DEFAULT 1,
  first REAL NOT NULL,
  last REAL NOT NULL,
  PRIMARY KEY(directive, blocked, source)
);
-- 1.38: results of the money self-check (kontur/audit.py), the last 60
CREATE TABLE IF NOT EXISTS money_checks(
  at REAL PRIMARY KEY,
  ok INTEGER NOT NULL,
  accounts INTEGER NOT NULL,
  errors INTEGER NOT NULL,
  drifts INTEGER NOT NULL,
  errors_sig TEXT NOT NULL DEFAULT '',
  result TEXT NOT NULL
);
-- 1.38: speed as people see it — counts per bucket only, per day, page, metric and kind of device (kontur/rum.py)
CREATE TABLE IF NOT EXISTS rum(
  day TEXT NOT NULL,
  page TEXT NOT NULL,
  metric TEXT NOT NULL,
  device TEXT NOT NULL,
  counts TEXT NOT NULL,
  n INTEGER NOT NULL,
  PRIMARY KEY(day, page, metric, device)
);
-- 1.38: the numbered migrations applied to this database (see STEPS)
CREATE TABLE IF NOT EXISTS schema_version(
  version INTEGER PRIMARY KEY,
  name TEXT NOT NULL,
  applied REAL NOT NULL,
  seconds REAL NOT NULL,
  info TEXT NOT NULL DEFAULT ''
);
-- 1.38: state that used to be text in kv (kontur/state.py)
CREATE TABLE IF NOT EXISTS ap_state(
  user_id INTEGER PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
  account_id INTEGER,
  settings TEXT NOT NULL DEFAULT '{}',
  policy_started REAL,
  reviewed REAL,
  review_now INTEGER NOT NULL DEFAULT 0,
  bootstrapped INTEGER,
  backtest TEXT,
  backtest_req INTEGER NOT NULL DEFAULT 0,
  risk TEXT
);
CREATE TABLE IF NOT EXISTS ap_player_risk(
  user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  wallet TEXT NOT NULL,
  state TEXT NOT NULL,
  PRIMARY KEY(user_id, wallet)
);
CREATE TABLE IF NOT EXISTS service_state(
  name TEXT PRIMARY KEY,
  value TEXT NOT NULL,
  updated REAL NOT NULL
);
CREATE TABLE IF NOT EXISTS wallet_categories(
  wallet TEXT PRIMARY KEY,
  detail TEXT NOT NULL,
  at REAL NOT NULL
);
-- 1.38: double-entry journal in whole micro-dollars (kontur/journal.py), written next to the tables (shadow mode)
CREATE TABLE IF NOT EXISTS journal_tx(
  id INTEGER PRIMARY KEY,
  at REAL NOT NULL,
  kind TEXT NOT NULL,
  ref INTEGER,
  note TEXT NOT NULL DEFAULT ''
);
CREATE TABLE IF NOT EXISTS journal(
  tx INTEGER NOT NULL REFERENCES journal_tx(id),
  account TEXT NOT NULL,
  amount INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS journal_account ON journal(account);
CREATE INDEX IF NOT EXISTS journal_tx_of ON journal(tx);
-- 1.38: the tape of books and trades of outcomes with resting orders (books.flush_tape), 14 days
CREATE TABLE IF NOT EXISTS book_tape(
  token TEXT NOT NULL,
  at REAL NOT NULL,
  kind TEXT NOT NULL,
  data BLOB NOT NULL
);
CREATE INDEX IF NOT EXISTS book_tape_token ON book_tape(token, at);
-- 1.53: shadow market making (kontur/learn/mm.py): recorded outcomes, per-variant state, fills and day results
CREATE TABLE IF NOT EXISTS mm_markets(
  token TEXT PRIMARY KEY,
  condition TEXT NOT NULL,
  question TEXT NOT NULL DEFAULT '',
  cat TEXT NOT NULL DEFAULT 'other',
  end_ts REAL,
  picked REAL NOT NULL,
  active INTEGER NOT NULL DEFAULT 1
);
CREATE TABLE IF NOT EXISTS mm_state(
  variant TEXT NOT NULL,
  token TEXT NOT NULL,
  state TEXT NOT NULL,
  through REAL NOT NULL,
  PRIMARY KEY(variant, token)
);
CREATE TABLE IF NOT EXISTS mm_fills(
  variant TEXT NOT NULL,
  token TEXT NOT NULL,
  at REAL NOT NULL,
  side TEXT NOT NULL,
  price REAL NOT NULL,
  shares REAL NOT NULL,
  mid REAL,
  markout REAL
);
CREATE INDEX IF NOT EXISTS mm_fills_variant ON mm_fills(variant, at);
CREATE TABLE IF NOT EXISTS mm_days(
  variant TEXT NOT NULL,
  token TEXT NOT NULL,
  day TEXT NOT NULL,
  pnl REAL NOT NULL DEFAULT 0,
  fills INTEGER NOT NULL DEFAULT 0,
  traded REAL NOT NULL DEFAULT 0,
  PRIMARY KEY(variant, token, day)
);
-- 1.41: passkeys (WebAuthn, kontur/passkeys.py): the public half of each key, and one-time challenges
CREATE TABLE IF NOT EXISTS passkeys(
  cred_id TEXT PRIMARY KEY,
  user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  x TEXT NOT NULL,
  y TEXT NOT NULL,
  sign_count INTEGER NOT NULL DEFAULT 0,
  name TEXT NOT NULL DEFAULT '',
  created REAL NOT NULL,
  used REAL
);
CREATE TABLE IF NOT EXISTS passkey_challenges(
  challenge TEXT PRIMARY KEY,
  purpose TEXT NOT NULL,
  user_id INTEGER,
  expires REAL NOT NULL
);
-- 1.40: events from the compute process to the main one (kontur/procs.py), kept two minutes
CREATE TABLE IF NOT EXISTS outbox(
  id INTEGER PRIMARY KEY,
  kind TEXT NOT NULL,
  data TEXT NOT NULL,
  at REAL NOT NULL
);
-- 1.38: background jobs (kontur/jobs.py): the state of each job and its last failures
CREATE TABLE IF NOT EXISTS job_state(
  job TEXT PRIMARY KEY,
  last_start REAL,
  last_ok REAL,
  last_seconds REAL,
  fails INTEGER NOT NULL DEFAULT 0,
  next_due REAL,
  last_error TEXT NOT NULL DEFAULT '',
  updated REAL NOT NULL
);
CREATE TABLE IF NOT EXISTS job_failures(
  id INTEGER PRIMARY KEY,
  job TEXT NOT NULL,
  at REAL NOT NULL,
  seconds REAL,
  result TEXT NOT NULL,
  error TEXT NOT NULL DEFAULT ''
);
CREATE TABLE IF NOT EXISTS wallet_category_requests(
  wallet TEXT PRIMARY KEY,
  at REAL NOT NULL
);
"""

# Columns added after 1.0.0: (table, column, definition).
MIGRATIONS = [
    ("copy_trades", "autopilot", "INTEGER NOT NULL DEFAULT 0"),
    ("copy_trades", "mode", "TEXT NOT NULL DEFAULT 'normal'"),
    # 1.2.0: one identity per leader fill (stream and Data API), where it came from, and the copy delay
    ("copy_events", "trade_key", "TEXT NOT NULL DEFAULT ''"),
    ("copy_events", "source", "TEXT NOT NULL DEFAULT 'poll'"),
    ("copy_events", "leader_ts", "REAL"),
    ("copy_events", "detected", "REAL"),
    # 1.3.0: an 8-byte hash of the fill key instead of its ~150-character text, and a link to `outcomes`
    ("copy_events", "key_hash", "INTEGER"),
    ("copy_events", "outcome_id", "INTEGER"),
    # 1.5.0: several people in one app: a blocked person cannot sign in and their copying stops
    ("users", "blocked", "INTEGER NOT NULL DEFAULT 0"),
    ("users", "last_login", "REAL"),
    # 1.13.0: a roster player who no longer passes selection keeps the seat until replaced, but only sells are copied
    ("ap_players", "frozen", "INTEGER NOT NULL DEFAULT 0"),
    # 1.34.0: the trader's own statistics by period (settled positions, ROI, average bet, holding time, last trade)
    ("wallets", "pstats", "TEXT"),
    # 1.36: the rules an autopilot copy went through — «почему скопировано»
    ("copy_events", "checks", "TEXT"),
    # 1.38: PBKDF2 iterations of each password hash; older ones (240 000) are redone at the next sign-in
    ("users", "pw_iter", "INTEGER NOT NULL DEFAULT 240000"),
    # 1.38: an autopilot copy episode counted against the shared trial budget (was the kv key ap:<uid>:trial:<id>)
    ("copy_trades", "ap_trial", "INTEGER"),
    # 1.38: the queue model of resting orders — shares ahead in the queue at our price, displayed liquidity already
    # used by this order, and the time up to which trades were counted
    ("orders", "queue_ahead", "REAL"),
    ("orders", "used", "REAL NOT NULL DEFAULT 0"),
    ("orders", "seen_at", "REAL"),
    # 1.44: a pause of the autopilot for a while (hold the switch): it switches itself back on at this time
    ("ap_state", "resume_at", "REAL"),
]

# Indexes for the hot queries (created after the column migrations above).
INDEXES = [
    "DROP INDEX IF EXISTS copy_events_key",  # 1.2.0 index on the text key; replaced by the hash below
    "CREATE INDEX IF NOT EXISTS copy_events_hash ON copy_events(copy_trade_id, key_hash)",
    "CREATE INDEX IF NOT EXISTS copy_events_account ON copy_events(account_id, id)",
    "CREATE INDEX IF NOT EXISTS copy_events_at ON copy_events(at)",
    "CREATE INDEX IF NOT EXISTS copy_events_out ON copy_events(account_id, leader, title, outcome, side, at)",
    "CREATE INDEX IF NOT EXISTS notifications_user ON notifications(user_id, id)",
    "CREATE INDEX IF NOT EXISTS positions_account ON positions(account_id, status)",
    "CREATE INDEX IF NOT EXISTS positions_token_open ON positions(token_id) WHERE status='open'",
    "CREATE INDEX IF NOT EXISTS orders_account ON orders(account_id, status)",
    "CREATE INDEX IF NOT EXISTS orders_token_open ON orders(token_id) WHERE status='open'",
    "CREATE INDEX IF NOT EXISTS fills_order ON fills(order_id)",
    "CREATE INDEX IF NOT EXISTS ledger_account ON ledger(account_id, id)",
    "CREATE INDEX IF NOT EXISTS copy_trades_leader ON copy_trades(leader)",
    "CREATE INDEX IF NOT EXISTS ap_bets_wallet ON ap_bets(user_id, wallet, status)",
    "CREATE INDEX IF NOT EXISTS ap_bets_episode ON ap_bets(user_id, copy_trade_id, status)",
    "CREATE INDEX IF NOT EXISTS ap_decisions_user ON ap_decisions(user_id, at)",
    "CREATE INDEX IF NOT EXISTS ap_decisions_wallet ON ap_decisions(user_id, wallet, id)",
]


# ---------------------------------------------------------------- three files (1.40, wave 3, П16)
# The money and the people stay in the main file. What can be fetched again from Polymarket (caches, boards, trader
# statistics, players' positions, the book tape) lives in <name>.market.sqlite3; the search index in
# <name>.search.sqlite3. Each file has its own write lock, so a background job filling the cache never makes a trade
# wait, and the two side files can be deleted: they are made again and refilled. Queries do not change: the side
# files are ATTACHed, and SQLite finds a table by its name in any of them.
MARKET_TABLES = ("cache", "board", "wallets", "event_tags", "series", "census", "scout_wallets", "wallet_closed",
                 "scout_packs", "book_tape", "mm_markets", "wallet_categories", "wallet_category_requests")
SEARCH_TABLES = ("search_items", "search_fts", "search_vocab")
SIDE = {"market": MARKET_TABLES, "search": SEARCH_TABLES}


def side_paths(path):
    """{"market": ..., "search": ...} next to the main file."""
    p = Path(path)
    stem = p.name[:-len(p.suffix)] if p.suffix else p.name
    return {name: str(p.with_name(f"{stem}.{name}{p.suffix or '.sqlite3'}")) for name in SIDE}


def _statements(script):
    body = "\n".join(line for line in script.splitlines() if not line.strip().startswith("--"))
    return [st.strip() + ";" for st in body.split(";\n") if st.strip()]


def _table_of(statement):
    words = statement.replace("(", " ").split()
    up = [w.upper() for w in words]
    if up[:2] == ["CREATE", "INDEX"]:
        return words[up.index("ON") + 1]
    if up[:2] == ["INSERT", "OR"] or up[:2] == ["INSERT", "INTO"]:
        return words[up.index("INTO") + 1]
    return words[up.index("EXISTS") + 1] if "EXISTS" in up else words[2]


def _scripts():
    out = {"main": [], "market": [], "search": []}
    for st in _statements(SCHEMA):
        t = _table_of(st)
        out["market" if t in MARKET_TABLES else "search" if t in SEARCH_TABLES else "main"].append(st)
    out["market"] += ["CREATE INDEX IF NOT EXISTS cache_stamp ON cache(stamp);",
                      "CREATE INDEX IF NOT EXISTS scout_wallets_profiled ON scout_wallets(profiled);"]
    return {k: "\n".join(v) for k, v in out.items()}


def connect(path, shared=False, attach=True):
    """Autocommit connection. shared=True lets a pool hand it to different threads (one at a time).
    attach=False: this file alone (used to set up the side files themselves)."""
    db = sqlite3.connect(path, timeout=15, isolation_level=None, check_same_thread=not shared)
    db.row_factory = sqlite3.Row
    db.execute("PRAGMA foreign_keys=ON")
    db.execute("PRAGMA busy_timeout=15000")
    # WAL + synchronous=NORMAL: a commit no longer waits for the disk flush (safe in WAL: at worst the last
    # commits before a power cut are lost, the database is never corrupted). Bigger page cache, temp in memory.
    db.execute("PRAGMA synchronous=NORMAL")
    db.execute("PRAGMA cache_size=-32000")
    db.execute("PRAGMA temp_store=MEMORY")
    db.execute("PRAGMA mmap_size=268435456")
    if attach:
        for name, side in side_paths(path).items():
            db.execute("ATTACH DATABASE ? AS " + name, (side,))
            db.execute(f"PRAGMA {name}.synchronous=NORMAL")
    return db


def init(path):
    Path(path).parent.mkdir(parents=True, exist_ok=True)
    scripts = _scripts()
    for name, side in side_paths(path).items():
        sdb = connect(side, attach=False)
        try:
            sdb.execute("PRAGMA journal_mode=WAL")
            sdb.executescript(scripts[name])
        finally:
            sdb.close()
    db = connect(path)
    try:
        db.execute("PRAGMA journal_mode=WAL")
        db.executescript(scripts["main"])
        for table, column, definition in MIGRATIONS:
            have = {r[1] for r in db.execute(f"PRAGMA table_info({table})")}
            if column not in have:
                db.execute(f"ALTER TABLE {table} ADD COLUMN {column} {definition}")
        _allow_waiting_copies(db)
        _hash_copy_keys(db)
        for sql in INDEXES:
            db.execute(sql)
        if packs.migrate(db):        # 1.3.0: bets moved from one row per bet into packed records
            db.execute("VACUUM")     # give the freed space back to the disk
        migrate(db)
        db.execute("PRAGMA optimize")
    finally:
        db.close()


# ---------------------------------------------------------------- numbered migrations (1.38)

def _step_kv(db):
    from . import state
    res = state.from_kv(db)
    return f"перенесено {res['moved']}, оставлено в kv {len(res['skipped'])}"


def _step_journal(db):
    from . import journal
    if db.execute("SELECT 1 FROM journal LIMIT 1").fetchone():
        return "журнал уже ведётся"
    return f"открыто счетов: {journal.open_balances(db)}"


def _columns(db, schema, table):
    return {r[1]: r for r in db.execute(f"PRAGMA {schema}.table_info({table})")}


def _exists(db, schema, table):
    return db.execute(f"SELECT 1 FROM {schema}.sqlite_master WHERE name=?", (table,)).fetchone() is not None


def _step_side_files(db):
    """Move the market and search tables out of the main file. Each table: copy (one transaction), then drop from
    main (another). If the server stops between the two, the next start copies again over the copy — nothing is lost
    and nothing is doubled. The main file is compacted afterwards."""
    moved = []
    for schema, tables in SIDE.items():
        for table in tables:
            if table == "search_vocab" or not _exists(db, "main", table):
                continue
            with tx(db):
                if table == "search_fts":
                    db.execute("DELETE FROM search.search_fts")
                    db.execute("INSERT INTO search.search_fts(rowid, title, body) SELECT rowid, title, body FROM main.search_fts")
                else:
                    src, dst = _columns(db, "main", table), _columns(db, schema, table)
                    for col, info in src.items():
                        if col not in dst:      # a column the old file got by a later migration
                            db.execute(f"ALTER TABLE {schema}.{table} ADD COLUMN {col} {info[2]}")
                    cols = ", ".join(src)
                    db.execute(f"DELETE FROM {schema}.{table}")
                    db.execute(f"INSERT INTO {schema}.{table}({cols}) SELECT {cols} FROM main.{table}")
                n = db.execute(f"SELECT COUNT(*) FROM {schema}.{table}").fetchone()[0]
                if n != db.execute(f"SELECT COUNT(*) FROM main.{table}").fetchone()[0]:
                    raise RuntimeError(f"Перенос таблицы {table} не сошёлся — основной файл не изменён")
            with tx(db):
                if table == "search_fts" and _exists(db, "main", "search_vocab"):
                    db.execute("DROP TABLE main.search_vocab")
                db.execute(f"DROP TABLE main.{table}")
            moved.append(f"{table} {n}")
    if moved:
        db.execute("VACUUM main")
    return ("перенесено: " + ", ".join(moved)) if moved else "уже в своих файлах"


_step_side_files.own_tx = True


# (version, what it does, function(db) -> short note or None). A step runs once, in one transaction, and is recorded
# in schema_version. Tables and columns are still created by SCHEMA and MIGRATIONS above (idempotent, so any older
# database reaches the same shape); steps move or change data. Never edit a released step: add the next one.
STEPS = [
    (1, "1.37: исходная схема (таблицы, столбцы и индексы до 1.38)", None),
    (2, "1.38: состояние автопилота и служб из kv в свои таблицы", _step_kv),
    (3, "1.38: журнал проводок — остатки до журнала", _step_journal),
    (4, "1.40: данные Polymarket и индекс поиска — в свои файлы", _step_side_files),
]


def migrate(db, steps=None):
    done = {r[0] for r in db.execute("SELECT version FROM schema_version")}
    for version, name, step in steps or STEPS:
        if version in done:
            continue
        started = time.perf_counter()
        if getattr(step, "own_tx", False):     # a step that commits in parts itself (and is safe to run again)
            info = step(db)
            with tx(db):
                db.execute("INSERT INTO schema_version(version, name, applied, seconds, info) VALUES(?,?,?,?,?)",
                           (version, name, time.time(), round(time.perf_counter() - started, 3), info or ""))
            continue
        with tx(db):
            info = step(db) if step else ""
            db.execute("INSERT INTO schema_version(version, name, applied, seconds, info) VALUES(?,?,?,?,?)",
                       (version, name, time.time(), round(time.perf_counter() - started, 3), info or ""))


def version(db):
    return db.execute("SELECT COALESCE(MAX(version), 0) FROM schema_version").fetchone()[0]


def versions(db):
    return rows(db.execute("SELECT * FROM schema_version ORDER BY version"))


def _allow_waiting_copies(db):
    """1.10.0: a copy may wait for the player's price ('waiting'). SQLite cannot change a CHECK in place, so a
    copy_events table of an older version is rebuilt once with every row kept (the documented way: new table,
    copy, drop, rename; indexes are made again by INDEXES)."""
    sql = db.execute("SELECT sql FROM sqlite_master WHERE type='table' AND name='copy_events'").fetchone()[0]
    if "'waiting'" in sql:
        return
    start = SCHEMA.index("CREATE TABLE IF NOT EXISTS copy_events(")
    create = SCHEMA[start:SCHEMA.index(");", start) + 2].replace("copy_events(", "copy_events_new(", 1)
    old_cols = [r[1] for r in db.execute("PRAGMA table_info(copy_events)")]
    db.execute("PRAGMA foreign_keys=OFF")
    try:
        with tx(db):
            db.execute("DROP TABLE IF EXISTS copy_events_new")
            db.execute(create)
            for table, column, definition in MIGRATIONS:
                if table == "copy_events":
                    db.execute(f"ALTER TABLE copy_events_new ADD COLUMN {column} {definition}")
            new_cols = {r[1] for r in db.execute("PRAGMA table_info(copy_events_new)")}
            cols = ", ".join(c for c in old_cols if c in new_cols)
            db.execute(f"INSERT INTO copy_events_new({cols}) SELECT {cols} FROM copy_events")
            moved = db.execute("SELECT COUNT(*) FROM copy_events_new").fetchone()[0]
            if moved != db.execute("SELECT COUNT(*) FROM copy_events").fetchone()[0]:
                raise RuntimeError("Перенос журнала копий не сошёлся — база не изменена")
            db.execute("DROP TABLE copy_events")
            db.execute("ALTER TABLE copy_events_new RENAME TO copy_events")
    finally:
        db.execute("PRAGMA foreign_keys=ON")


def key_hash(key):
    """Signed 64-bit hash of a copied fill's key (copytrade.trade_key), stored instead of the text."""
    return int.from_bytes(hashlib.blake2b(key.encode(), digest_size=8).digest(), "big", signed=True)


def _hash_copy_keys(db):
    """1.2.0 rows kept the text key: hash it and free the text (once)."""
    rows = db.execute("SELECT id, trade_key FROM copy_events WHERE trade_key!='' AND key_hash IS NULL").fetchall()
    if rows:
        db.executemany("UPDATE copy_events SET key_hash=?, trade_key='' WHERE id=?", [(key_hash(k), i) for i, k in rows])


class tx:
    """BEGIN IMMEDIATE ... COMMIT/ROLLBACK as a context manager (autocommit connection)."""

    def __init__(self, db):
        self.db = db

    def __enter__(self):
        self.db.execute("BEGIN IMMEDIATE")
        return self.db

    def __exit__(self, kind, value, trace):
        self.db.execute("COMMIT" if kind is None else "ROLLBACK")
        return False


def now():
    return time.time()


def rows(cursor):
    return [dict(r) for r in cursor]


def one(cursor):
    r = cursor.fetchone()
    return dict(r) if r else None


def kv_get(db, key, default=None):
    r = db.execute("SELECT value FROM kv WHERE key=?", (key,)).fetchone()
    return r[0] if r else default


def kv_set(db, key, value):
    db.execute("INSERT INTO kv VALUES(?,?) ON CONFLICT(key) DO UPDATE SET value=excluded.value", (key, str(value)))
