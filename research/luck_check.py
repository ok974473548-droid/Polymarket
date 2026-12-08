"""How much of the autopilot's result is luck (1.49): the figures of /api/autopilot/luck on a copy of the database.

    PYTHONPATH=. python research/luck_check.py /path/to/kontur-v1.sqlite3 gleb [days]

The owner asked for these figures without a panel: they live only in the API and here. Read the copy, not the live
file (the script does not write, but it opens the database the usual way, with its side files attached).
"""
import json
import sys

from kontur import autopilot
from kontur import db as store


def main(path, login, days=None):
    db = store.connect(path)
    try:
        row = db.execute("SELECT id FROM users WHERE username=?", (login,)).fetchone()
        if not row:
            sys.exit(f"Нет пользователя {login}")
        res = autopilot.luck_check(db, row[0], days)
    finally:
        db.close()
    print(json.dumps(res, ensure_ascii=False, indent=1))
    b = res["bootstrap"]
    print(f"\nИтог ${res['result']:,.2f} по {res['copies']} закрытым копиям в {res['events']} событиях")
    print("Без лучших 1/3/5 копий: " + " / ".join(f"${res['without_best'][k]:,.2f}" for k in ("1", "3", "5")))
    if b:
        print(f"Перевыборка по событиям: убыток в {b['loss_share'] * 100:.1f}% случаев, 5–95%: ${b['p5']:,.2f} … ${b['p95']:,.2f}")
    if res["top2_share"] is not None:
        print(f"Двое лучших игроков дали {res['top2_share'] * 100:.0f}% прибыли")
    if res["win_rate"] is not None:
        print(f"Выиграно {res['win_rate'] * 100:.1f}% при обещанных ценой {res['price_promised'] * 100:.1f}%")
    ec = res["entry_cost"]
    if ec["total_per_dollar"] is not None:
        print(f"Вход: {ec['total_per_dollar'] * 100:.2f}% на $1 (комиссия {ec['fee_per_dollar'] * 100:.2f}%, "
              f"дороже игрока {ec['over_player_per_dollar'] * 100:.2f}%) по {ec['copies']} копиям")


if __name__ == "__main__":
    if len(sys.argv) not in (3, 4):
        sys.exit(__doc__)
    main(sys.argv[1], sys.argv[2], int(sys.argv[3]) if len(sys.argv) == 4 else None)
