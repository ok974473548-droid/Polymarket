"""3.22: the app's two Lottie animations, written as data instead of drawn in an editor.

    python android/tools/lottie_marks.py   → android/app/src/main/res/raw/nb_done.json, nb_wait.json

nb_done — a done order: a soft disc swells, the ring closes, the tick is drawn, six sparks fly out (1 s, once).
nb_wait — an order waiting for its price: a faint ring, an arc running round it and a clock hand (2 s, looped).
Every part is one colour; the app recolours it at run time (green, or the light green on a dark card).
"""
import json
import math
from pathlib import Path

FPS = 60
SIZE = 96
INK = [0.031, 0.49, 0.302, 1]  # Nb.green; replaced in the app through dynamic properties


def still(value):
    return {"a": 0, "k": value}


def moving(*frames, ease=(0.25, 1.0), launch=(0.4, 0.0)):
    """Keyframes [(frame, value), ...]; each but the last eases into the next."""
    keys = []
    for i, (t, v) in enumerate(frames):
        v = v if isinstance(v, list) else [v]
        key = {"t": t, "s": v}
        if i < len(frames) - 1:
            n = len(v)
            key["i"] = {"x": [ease[0]] * n, "y": [ease[1]] * n}
            key["o"] = {"x": [launch[0]] * n, "y": [launch[1]] * n}
        keys.append(key)
    return {"a": 1, "k": keys}


def group(name, items, position=(0, 0), scale=None, rotation=None, opacity=None):
    return {
        "ty": "gr", "nm": name,
        "it": items + [{
            "ty": "tr",
            "p": position if isinstance(position, dict) else still(list(position)),
            "a": still([0, 0]),
            "s": scale or still([100, 100]),
            "r": rotation or still(0),
            "o": opacity or still(100),
            "sk": still(0), "sa": still(0),
        }],
    }


def ellipse(d):
    return {"ty": "el", "d": 1, "p": still([0, 0]), "s": still([d, d])}


def stroke(width, opacity=100):
    return {"ty": "st", "c": still(INK), "o": still(opacity), "w": still(width), "lc": 2, "lj": 2, "ml": 4}


def fill(opacity):
    return {"ty": "fl", "c": still(INK), "o": opacity if isinstance(opacity, dict) else still(opacity), "r": 1}


def trim(start, end):
    return {"ty": "tm", "s": start if isinstance(start, dict) else still(start),
            "e": end if isinstance(end, dict) else still(end), "o": still(0), "m": 1}


def path(points, closed=False):
    zero = [[0, 0] for _ in points]
    return {"ty": "sh", "ks": still({"i": zero, "o": zero, "v": [list(p) for p in points], "c": closed})}


def layer(name, shapes, end):
    return {
        "ddd": 0, "ind": 1, "ty": 4, "nm": name, "sr": 1, "ao": 0, "bm": 0,
        "ks": {"o": still(100), "r": still(0), "p": still([SIZE / 2, SIZE / 2, 0]), "a": still([0, 0, 0]),
               "s": still([100, 100, 100])},
        "shapes": shapes, "ip": 0, "op": end, "st": 0,
    }


def animation(name, end, layers):
    for i, item in enumerate(layers, 1):
        item["ind"] = i
    return {"v": "5.7.4", "fr": FPS, "ip": 0, "op": end, "w": SIZE, "h": SIZE, "nm": name, "ddd": 0,
            "assets": [], "layers": layers}


def done():
    end = 60
    disc = group("disc", [ellipse(84), fill(14)],
                 scale=moving((0, [0, 0]), (14, [108, 108]), (22, [100, 100])))
    ring = group("ring", [ellipse(78), stroke(5), trim(0, moving((0, 0), (22, 100)))],
                 rotation=still(-90))
    tick = group("tick", [path([(-17, 1), (-6, 12), (18, -12)]), stroke(7), trim(0, moving((14, 0), (32, 100)))])
    sparks = []
    for k in range(6):
        angle = math.radians(-90 + 60 * k + 30)
        out = (math.cos(angle) * 46, math.sin(angle) * 46)
        near = (math.cos(angle) * 34, math.sin(angle) * 34)
        sparks.append(group(f"spark{k}", [ellipse(6), fill(100)],
                            position=moving((22, list(near)), (44, list(out))),
                            opacity=moving((22, 0), (26, 100), (44, 0))))
    return animation("nb_done", end, [layer("tick", [tick], end), layer("ring", [ring, disc], end),
                                      layer("sparks", sparks, end)])


def wait():
    end = 120
    faint = group("track", [ellipse(76), stroke(5, 22)])
    # the arc breathes (an eighth of the ring → two thirds → an eighth) while it runs round twice
    arc = group("arc", [ellipse(76), stroke(5), trim(0, moving((0, 12), (60, 64), (120, 12)))],
                rotation=moving((0, -90), (120, 630), ease=(1, 1), launch=(0, 0)))
    hand = group("hand", [path([(0, 0), (0, -20)]), stroke(5)],
                 rotation=moving((0, 0), (120, 360), ease=(1, 1), launch=(0, 0)))
    short = group("short", [path([(0, 0), (12, 0)]), stroke(5)])
    hub = group("hub", [ellipse(9), fill(100)])
    return animation("nb_wait", end, [layer("clock", [hub, hand, short], end), layer("ring", [arc, faint], end)])


def main():
    out = Path(__file__).resolve().parents[1] / "app" / "src" / "main" / "res" / "raw"
    out.mkdir(parents=True, exist_ok=True)
    for name, data in (("nb_done", done()), ("nb_wait", wait())):
        (out / f"{name}.json").write_text(json.dumps(data, separators=(",", ":")) + "\n", encoding="utf-8")
        print(out / f"{name}.json")


if __name__ == "__main__":
    main()
