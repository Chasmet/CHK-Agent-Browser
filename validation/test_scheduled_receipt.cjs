/* node validation/test_scheduled_receipt.cjs: test the exact Java-embedded JS against a fake TikTok listing. */
'use strict';
const fs = require('node:fs');
const vm = require('node:vm');
const assert = require('node:assert/strict');
const src = fs.readFileSync('app/src/main/java/com/chk/agentbrowser/ScheduledPublicationProof.java', 'utf8');
const parts = str => str.match(/"(?:[^"\\]|\\.)*"/g).map(s => JSON.parse(s)).join('');
const helpers = parts(src.split('private static String accountFunctions(){')[1].split('static String accountScript')[0]);
const body = src.split('private static String rowScript(JSONObject p){')[1];
const [before, after] = body.split('+p.toString()+');
const [between, end] = after.split('+accountFunctions()');
const proof = {
  url:'https://www.tiktok.com/tiktokstudio/content', account:'@artist',
  account_selector:'#identity', row_selector:'.row', caption_selector:'.caption',
  status_selector:'.status', schedule_selector:'.date', caption:'Une légende unique',
  year:'2026', instant:Date.parse('2026-12-04T21:30:00+01:00'),
  dates:['4 décembre 2026','4 décembre'], times:['21:30']
};
const rowJS = p => parts(before) + JSON.stringify(p) + parts(between) + helpers + parts(end);
const js = "(" + rowJS(proof) + "?'DONE':'WAIT')";
const suffix = parts(src.split('return js.append(')[1].split(').toString();')[0]);
const batch = p => "(function(){const rows=[" + p.map(rowJS).join(",") + suffix;
const el = (innerText, attrs = {}, selectors = {}, hidden = false) => ({
  innerText, getAttribute: key => attrs[key] ?? null, getClientRects: () => hidden ? [] : [{}],
  closest: () => null, matches: () => false, contains: () => false, querySelectorAll: key => selectors[key] || []
});
function row(caption, state, time, datetime) {
  return el('', {}, {'.caption':[el(caption)], '.status':[el(state)], '.date':[el(time, {datetime})]});
}
const good = row('Une légende unique #CHK', 'Programmé', '4 décembre 2026, 21:30');
const run = (rows, handle='@artist', path='/tiktokstudio/content', script=js) => vm.runInNewContext(script, {
  location:{origin:'https://www.tiktok.com', pathname:path},
  document:{querySelectorAll:s => s === '#identity' ? [el(handle)] : rows},
  getComputedStyle:() => ({visibility:'visible'})
});
assert.equal(run([good]), 'DONE');
assert.equal(run([good], '@artist_other'), 'WAIT');
assert.equal(run([good], '@artist', '/tiktokstudio/upload'), 'WAIT');
assert.equal(run([good,good]), 'WAIT');
assert.equal(run([row('Autre vidéo', 'Programmé', '4 décembre 2026, 21:30')]), 'WAIT');
assert.equal(run([row('Une légende unique', 'Non programmé', '4 décembre 2026, 21:30')]), 'WAIT');
assert.equal(run([row('Une légende unique', 'Programmé', '4 décembre 2026, 09:30')]), 'WAIT');
assert.equal(run([row('Une légende unique', 'Programmé', '4 décembre 2027, 21:30')]), 'WAIT');
assert.equal(run([row('Une légende unique', 'Scheduled', '4 décembre 2026, 21:30','2026-12-04T21:30:00Z')]), 'WAIT');
assert.equal(run([row('Une légende unique', 'Scheduled', '', '2026-12-04T20:30:00Z')]), 'DONE');
assert.equal(run([row('Une légende unique', 'Draft', '4 décembre 2026, 21:30'), row('Un autre clip', 'Programmé', '4 décembre 2026, 21:30')]), 'WAIT');
console.log('11 TikTok receipt fixture checks passed.');

const sameTimeOther = {...proof,caption:'Une seconde vidéo'};
const other = row('Une seconde vidéo #CHK', 'Programmé', '4 décembre 2026, 21:30');
assert.deepEqual(JSON.parse(run([good,other],'@artist','/tiktokstudio/content',batch([proof,sameTimeOther]))), ['DONE','DONE']);
assert.deepEqual(JSON.parse(run([good],'@artist','/tiktokstudio/content',batch([proof,sameTimeOther]))), ['DONE','WAIT']);
assert.deepEqual(JSON.parse(run([good],'@artist','/tiktokstudio/content',batch([proof,{...proof,caption:'Une légende'}]))), ['AMBIGUOUS','AMBIGUOUS']);
console.log('3 batch listing fixtures passed.');
