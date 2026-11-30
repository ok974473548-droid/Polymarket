"""Compare the static import graph, not browser latency. Run from a Git checkout.

Dynamic imports are deliberately excluded: pass a page as an additional entry
to include its initial dependencies. Each file is compressed separately, as HTTP
serves it. No cache, network round trip, fonts or rendering time is modelled.
"""
import argparse
import gzip
import json
import posixpath
import re
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


def graph(entries, ref=None):
    files, pending = {}, list(entries)
    while pending:
        name = pending.pop()
        if name in files:
            continue
        body = subprocess.check_output(["git", "show", f"{ref}:{name}"], cwd=ROOT) if ref else (ROOT / name).read_bytes()
        files[name] = body
        for statement in re.findall(r"^import\s+(?!\()[^;]+;", body.decode(), re.MULTILINE):
            match = re.search(r"[\"'](\.[^\"']+)[\"']", statement)
            if match:
                pending.append(posixpath.normpath(posixpath.join(posixpath.dirname(name), match[1])))
    return files


def sizes(files):
    return {"files": len(files), "bytes": sum(map(len, files.values())),
            "gzip_bytes": sum(len(gzip.compress(body, compresslevel=6)) for body in files.values())}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--before", default="466e15fc92efb76d24e6a3a4e20848ab5fdbb3fc")
    args = parser.parse_args()
    before = graph(["static/js/app.js"], args.before)
    vendor = "static/vendor/lightweight-charts.standalone.production.js"
    before[vendor] = subprocess.check_output(["git", "show", f"{args.before}:{vendor}"], cwd=ROOT)
    print(json.dumps({"before_initial": sizes(before),
                      "after_shell": sizes(graph(["static/js/app.js"])),
                      "after_autopilot": sizes(graph(["static/js/app.js", "static/js/pages/autopilot.js"]))}, indent=2))
