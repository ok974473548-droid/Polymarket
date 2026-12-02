import { readFileSync, writeFileSync } from "node:fs";
import { runInNewContext } from "node:vm";
const root = new URL("../../", import.meta.url);
const read = file => readFileSync(new URL("static/js/" + file, root), "utf8");
const declaration = (file, name) => read(file).match(new RegExp("const " + name + " = ([\\s\\S]*?);\\n"))[1];
const value = (file, name, context = {}) => runInNewContext("(" + declaration(file, name) + ")", context);
const ctx = { CATEGORY_NAMES: value("core.js", "CATEGORY_NAMES"), BEHAVIOUR: value("palette.js", "BEHAVIOUR"), CATS: value("pages/search.js", "CATS") };
const facets = value("pages/search.js", "FACETS", ctx);
const sorts = value("pages/search.js", "SORTS");
const out = {};
for (const [group, fields] of Object.entries(facets)) {
  const all = sorts[group] ? [...fields, ["sort", "Сортировка", sorts[group]]] : fields;
  out[group] = all.map(([key, label, options, alternate]) => ({ label, options: [[key, options], ...(alternate ? [alternate] : [])]
    .flatMap(([key, values]) => values.map(([value, label]) => ({key, value, label}))) }));
}
for (const [file, data] of [["search-facets", out], ["api-guide", value("pages/api.js", "GROUPS")]]) {
  const target = new URL("android/app/src/main/assets/" + file + ".json", root);
  const body = JSON.stringify(data, null, 2) + "\n";
  if (process.argv.includes("--check")) { if (readFileSync(target, "utf8") !== body) throw Error(file + " differs from the site"); }
  else writeFileSync(target, body);
}
