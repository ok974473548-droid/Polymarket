"""Autopilot: keeps a roster of auto-selected players, copies them from one shared budget and
replaces those who fall behind with the best player who passed probation on the bench.

States of a player for a user: bench (probation without money) → active (copied with money)
→ retired (cooldown) or banned. The rules are documented in AUTOPILOT.md.

1.39 (wave 2, П14): one module of 1 660 lines became a package. Every name of every part is also available here
(`autopilot.settings`, `autopilot._promote`, …), so callers did not change; a part calls another part through it
(`evaluation._probation`), so a test patches the part where the function lives.
"""

from . import config, risk, execution, evaluation, roster, views, reporting

PARTS = (config, risk, execution, evaluation, roster, views, reporting)
for _part in PARTS:
    globals().update({k: v for k, v in vars(_part).items() if not k.startswith("__") and k not in {p.__name__.rsplit(".", 1)[1] for p in PARTS}})
del _part
