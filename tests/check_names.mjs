// 1.41 (П21): every name a script uses is defined or imported — the TypeScript compiler reads the plain JS and only
// these error codes count (types are not checked: the code has none). Run: node tests/check_names.mjs
import { execFileSync } from "node:child_process";
import { readdirSync } from "node:fs";
import { createRequire } from "node:module";
import path from "node:path";
import { fileURLToPath } from "node:url";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const req = createRequire(import.meta.url);
let tsc;
try { tsc = req.resolve("typescript/bin/tsc"); } catch { tsc = "/opt/node-tools/node_modules/typescript/bin/tsc"; }
const files = [];
for (const dir of ["static/js", "static/js/pages", "static/js/nav"]) {
  for (const f of readdirSync(path.join(root, dir))) if (f.endsWith(".js")) files.push(path.join(dir, f));
}
const CODES = /TS2304|TS2552|TS2305|TS2614|TS2724|TS2300|TS2393|TS2440/;
let out = "";
try {
  out = execFileSync(process.execPath, [tsc, "--noEmit", "--allowJs", "--checkJs", "--target", "es2022", "--module", "es2022",
    "--moduleResolution", "bundler", "--lib", "es2023,dom,dom.iterable", ...files], { cwd: root, encoding: "utf8" });
} catch (e) { out = String(e.stdout || ""); }
const bad = out.split("\n").filter((l) => CODES.test(l));
if (bad.length) { console.error(bad.join("\n")); process.exit(1); }
console.log(`names: ${files.length} files, every name is defined or imported`);
