// Fork-only (mattblueclan): rebrands the Android app's user-visible text from "NOOP" to "Target".
//
//   node Tools/fork/rebrand.mjs            rewrite every Android source file in place
//   node Tools/fork/rebrand.mjs --check    list files that still need it (exit 1 if any)
//   node Tools/fork/rebrand.mjs --merge    during a conflicted `git merge upstream/main`: for each
//                                          conflicted Android file whose only fork change was this
//                                          rebrand, take upstream's version and rebrand it. Files with
//                                          other fork edits are left for a manual merge.
//
// What changes: whole-word NOOP / Noop inside Kotlin string literals (normal and raw, not inside ${}
// templates) and in XML text and attribute values (not inside <!-- comments -->). A literal that is
// exactly "NOOP" (the all-caps wordmark) becomes "TARGET".
// What never changes: code identifiers (e.g. SleepStagePalette.NOOP, FusionSource.NOOP_COMPUTED),
// comments, package names, lowercase "noop" (database names, URLs, preference files).
import { readFileSync, writeFileSync, readdirSync, statSync } from 'node:fs';
import { join, extname, relative } from 'node:path';
import { execFileSync } from 'node:child_process';

const ROOT = 'android/app/src';
const SKIP_DIRS = new Set(['build', 'full', 'fullDebug']); // full/fullDebug are fork-owned already
const WORD = /\bNOOP\b|\bNoop\b/g;

const rebrandText = s => s.replace(WORD, 'Target');

// ---- Score names (decided 2026-12-05): upstream's Charge / Effort / Rest read as WHOOP's own
// Recovery / Strain / Sleep. Applied to the English strings (res/values/, not translations) and to
// Kotlin literals under com/noop/ui and com/noop/widget only, so analytics, logs and stored keys keep
// their words. Battery wording ("Charge it", "Charge your WHOOP"), interval rest, "Rest HR" and the
// changelog's history are left alone.
const SCORE_RULES = [
  [/\bCHARGE\b/g, 'RECOVERY'], [/\bEFFORT\b/g, 'STRAIN'], [/\bREST\b/g, 'SLEEP'],
  [/\bCharge\b(?! (?:it|your|before)\b)/g, 'Recovery'], [/\bEffort\b/g, 'Strain'],
  [/\bRest\b(?! (?:HR|up)\b)/g, 'Sleep'],
  // "Rest and Sleep" style pairs collapse once both read Sleep.
  [/, Sleep( and| or) Sleep\b/g, '$1 Sleep'], [/\bSleep( and| or) Sleep\b/g, 'Sleep'], [/\bSleep, Sleep\b/g, 'Sleep'],
];
const scoreText = s => SCORE_RULES.reduce((t, [re, to]) => t.replace(re, to), s);
const norm = f => f.replace(/\\/g, '/');
const scoreKotlin = f => /\/com\/noop\/(ui|widget)\//.test(norm(f)) && !/\/(AppChangelog|IntervalsScreen|HeaderBatteryDisplayOracleTest)\.kt$/.test(norm(f));
const scoreXml = f => /\/res\/values\/[^/]+\.xml$/.test(norm(f));
const SCORE_SKIP_KEYS = /app_changelog|intervals_screen|rest_hr/;
function scoreStrings(src) {
  return src.replace(/(<string\s+name="([^"]+)"[^>]*>)([\s\S]*?)(<\/string>)/g,
    (m, open, name, body, close) => SCORE_SKIP_KEYS.test(name) ? m : open + scoreText(body) + close);
}

// ---- Kotlin: rewrite only string-literal text ----
export function rebrandKotlin(src, scores = false) {
  const rebrandText = scores ? s => scoreText(s.replace(WORD, 'Target')) : s => s.replace(WORD, 'Target');
  let out = '', i = 0;
  const n = src.length;
  const peek = (k = 0) => src[i + k];

  function readTemplateExpr() {        // after "${": copy code (with nested strings) up to the matching }
    let depth = 1, code = '';
    while (i < n && depth > 0) {
      const c = src[i];
      if (c === '"') { code += readString(); continue; }
      if (c === '{') depth++;
      if (c === '}') { depth--; if (depth === 0) { i++; code += '}'; break; } }
      code += c; i++;
    }
    return code;
  }
  function readString() {               // at a '"': returns the whole literal, rebranded
    const raw = src.startsWith('"""', i);
    const q = raw ? '"""' : '"';
    i += q.length;
    let text = '', res = q;
    const flush = () => { res += rebrandText(text); text = ''; };
    while (i < n) {
      if (raw ? src.startsWith('"""', i) : src[i] === '"') {
        if (raw) { while (src[i + 3] === '"') { text += '"'; i++; } }   // """"" edge: extra quotes are content
        flush(); i += q.length; res += q;
        return res;
      }
      if (!raw && src[i] === '\\') { text += src[i] + src[i + 1]; i += 2; continue; }
      if (src[i] === '$' && src[i + 1] === '{') { flush(); i += 2; res += '${' + readTemplateExpr(); continue; }
      text += src[i]; i++;
    }
    flush();
    return res;
  }

  while (i < n) {
    const c = src[i];
    if (c === '/' && peek(1) === '/') {                       // line comment
      const e = src.indexOf('\n', i); const end = e < 0 ? n : e;
      out += src.slice(i, end); i = end; continue;
    }
    if (c === '/' && peek(1) === '*') {                       // block comment (Kotlin nests them)
      let depth = 0, j = i;
      do {
        if (src.startsWith('/*', j)) { depth++; j += 2; }
        else if (src.startsWith('*/', j)) { depth--; j += 2; }
        else j++;
      } while (depth > 0 && j < n);
      out += src.slice(i, j); i = j; continue;
    }
    if (c === "'") {                                          // char literal
      const m = /^'(?:\\.|\\u[0-9a-fA-F]{4}|[^'\\])'/.exec(src.slice(i, i + 9));
      if (m) { out += m[0]; i += m[0].length; continue; }
    }
    if (c === '"') {
      const start = i;
      let lit = readString();
      if (src.slice(start, i) === '"NOOP"') lit = '"TARGET"';
      out += lit; continue;
    }
    out += c; i++;
  }
  return out;
}

// ---- XML: rewrite text and display attributes; never comments, resource names or @references ----
export function rebrandXml(src) {
  return src.split(/(<!--[\s\S]*?-->|<[^>]*>)/).map(part => {
    if (part.startsWith('<!--')) return part;
    if (part.startsWith('<')) {
      // Inside a tag: only attribute values that are plain display text.
      return part.replace(/(\s[\w:.-]+)=(["'])(.*?)\2/g, (m, attr, q, val) => {
        const name = attr.trim();
        if (name === 'name' || name.endsWith(':name') || name === 'parent' || /^[@?]/.test(val)) return m;
        return `${attr}=${q}${rebrandText(val)}${q}`;
      });
    }
    return rebrandText(part);
  }).join('');
}

export function rebrand(file, text) {
  const ext = extname(file);
  if (ext === '.kt') return rebrandKotlin(text, scoreKotlin(file));
  if (ext === '.xml') return scoreXml(file) ? scoreStrings(rebrandXml(text)) : rebrandXml(text);
  return text;
}

function* walk(dir) {
  for (const name of readdirSync(dir)) {
    const p = join(dir, name);
    if (statSync(p).isDirectory()) { if (!SKIP_DIRS.has(name)) yield* walk(p); }
    else if (['.kt', '.xml'].includes(extname(p))) yield p;
  }
}

const git = (...args) => execFileSync('git', args, { encoding: 'utf8', maxBuffer: 64 << 20 });
const inScope = f => f.replace(/\\/g, '/').startsWith(ROOT + '/') &&
  !f.split(/[\\/]/).some(d => SKIP_DIRS.has(d)) && ['.kt', '.xml'].includes(extname(f));

const mode = process.argv[2] || '--write';
if (mode === '--merge') {
  const conflicted = git('diff', '--name-only', '--diff-filter=U').split('\n').filter(Boolean).filter(inScope);
  let taken = 0;
  for (const f of conflicted) {
    const stage = s => { try { return git('show', `:${s}:${f}`); } catch { return null; } };
    const base = stage(1), ours = stage(2), theirs = stage(3);
    if (base !== null && ours !== null && theirs !== null && rebrand(f, base) === ours) {
      writeFileSync(f, rebrand(f, theirs)); git('add', f); taken++;
      console.log('resolved (upstream + rebrand):', f);
    } else console.log('needs a manual merge:', f);
  }
  console.log(`${taken} of ${conflicted.length} conflicted Android files resolved automatically.`);
} else {
  let changed = 0;
  for (const f of walk(ROOT)) {
    const before = readFileSync(f, 'utf8');
    const after = rebrand(f, before);
    if (after !== before) {
      changed++;
      if (mode === '--check') console.log('needs rebrand:', relative('.', f));
      else writeFileSync(f, after);
    }
  }
  console.log(`${changed} file(s) ${mode === '--check' ? 'still need' : 'rebranded'}.`);
  if (mode === '--check' && changed) process.exit(1);
}
