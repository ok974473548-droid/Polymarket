import { readFileSync, writeFileSync } from 'node:fs';
import { runInNewContext } from 'node:vm';

// Keep the native catalogue tied to the web editor; the Android build consumes the bundled JSON offline.
const root = new URL('../../', import.meta.url);
const read = path => readFileSync(new URL(path, root), 'utf8');
const dialog = read('static/js/pages/autopilot-settings-dialog.js');
const model = await import('data:text/javascript;base64,' + Buffer.from(read('static/js/autopilot-settings-model.js')).toString('base64'));
function literal(name) {
  const match = dialog.match(new RegExp('const ' + name + ' = ([\\s\\S]+?\\n\\s*[\\]\\}]);'));
  if (!match) throw Error('Missing catalogue declaration ' + name);
  return runInNewContext('(' + match[1] + ')', {}, {timeout: 100});
}
const choices = literal('CHOICES'), sections = literal('GROUP_META'), descriptions = literal('groupDescription');
const groups = literal('GROUPS').map(([title, rows], i) => ({
  title, icon: sections[i][0], label: sections[i][1], note: sections[i][2], description: descriptions[i],
  fields: rows.map(([key, label, unit, step, mode]) => ({
    key, label, unit, hint: model.SETTING_GUIDES[key], primary: model.PRIMARY_SETTINGS.has(key),
    dependency: mode || ({early_days:'early', cat_min_events:'category', rotation_margin:'rotation', min_tenure_days:'rotation'})[key] || '',
    ...(step ? {step, range: model.SETTING_RANGES[key], integer: model.INTEGER_SETTINGS.has(key)} : {}),
    ...(choices[key] ? {choices: choices[key]} : {})
  }))
}));
const output = JSON.stringify(groups, null, 2) + '\n';
const file = new URL('android/app/src/main/assets/autopilot-rules.json', root);
if (process.argv.includes('--check')) {
  if (readFileSync(file, 'utf8') !== output) throw Error('Android settings catalogue differs from the web editor');
} else writeFileSync(file, output);
