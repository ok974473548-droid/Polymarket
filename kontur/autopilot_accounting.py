"""Attribute manual sales of a shared position to its copied lots at actual net proceeds."""

from . import db as store

EPS = 1e-6


def record_manual_sale(db, order, event, shares, net_proceeds):
    if event != "fill" or order["side"] != "sell" or order["source"] != "manual" or shares <= EPS:
        return
    lots = store.rows(db.execute("""SELECT * FROM ap_bets WHERE account_id=? AND token_id=?
                                   AND status='open' AND shares>0""", (order["account_id"], order["token_id"])))
    if not lots:
        return
    pos = db.execute("SELECT shares FROM positions WHERE account_id=? AND token_id=?",
                     (order["account_id"], order["token_id"])).fetchone()
    before = (pos[0] if pos else 0.0) + shares
    attributed = sum(lot["shares"] for lot in lots)
    # Manual holdings of the same token participate too. Old over-attributed lots must not
    # claim more than the quantity actually sold or the cash received by the account.
    denominator = max(before, attributed)
    fraction = min(1.0, shares / denominator) if denominator > EPS else 0.0
    from .autopilot import _close_part  # local: registered while autopilot itself is importing
    for lot in lots:
        sold = min(lot["shares"], lot["shares"] * fraction)
        if sold > EPS:
            _close_part(db, lot, sold, net_proceeds * sold / shares)
