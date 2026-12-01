"""Money self-check on any copy of the database, read-only (1.38).

    PYTHONPATH=. python research/money_audit.py /path/to/kontur-v1.sqlite3

Prints the totals and every account whose balance does not add up (see kontur/audit.py). Exit code 1 on errors.
The same check runs on the server every 6 hours and is shown on /admin.
"""
import json
import sqlite3
import sys

from kontur import audit


def main(path):
    db = sqlite3.connect(f"file:{path}?mode=ro", uri=True)
    try:
        res = audit.money_check(db, limit=200)
    finally:
        db.close()
    print(json.dumps({k: res[k] for k in ("ok", "accounts", "ledger", "fills", "errors", "drifts", "seconds")}, ensure_ascii=False))
    for i in res["issues"]:
        print(f"  {i['level']:5} счёт {i['account_id']:>5} {i['check']:9} {i['diff']:+.6f}  {i['detail']}")
    return 0 if res["ok"] else 1


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    sys.exit(main(sys.argv[1]))
