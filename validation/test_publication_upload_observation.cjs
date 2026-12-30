/* node validation/test_publication_upload_observation.cjs */
'use strict';
const fs = require('node:fs');
const vm = require('node:vm');
const assert = require('node:assert/strict');
const src = fs.readFileSync('app/src/main/java/com/chk/agentbrowser/PublicationReceipt.java','utf8');
const parts = str => str.match(/"(?:[^"\\]|\\.)*"/g).map(s => JSON.parse(s)).join('');
const [start,end] = src.split('static String uploadObservationScript(String selector){')[1]
  .split('static JSONObject status')[0].split('+JSONObject.quote(selector)+');
const js = parts(start) + '"#progress"' + parts(end);
const el = (innerText,attrs={},hidden=false) => ({
  innerText,tagName:'DIV',getClientRects:()=>hidden?[]:[{}],closest:()=>null,
  getAttribute:k=>attrs[k]??null,hasAttribute:k=>Object.hasOwn(attrs,k)
});
const run=(elems,visibilityState='visible')=> JSON.parse(vm.runInNewContext(js,{
  document:{querySelectorAll:s=>s==='#progress'?elems:[],visibilityState},
  getComputedStyle:()=>({visibility:'visible'})
}));
assert.equal(run([el('0 %')]).state,'zero_percent_observed');
assert.equal(run([el('0 %')],'hidden').page_visibility,'hidden');
assert.equal(run([el('',{'aria-valuenow':'0','aria-valuemax':'100'})]).percent,0);
assert.equal(run([el('Importation en cours')]).state,'processing_observed');
assert.equal(run([el('14,5 %')]).percent,14.5);
assert.equal(run([el('100 %')]).state,'progress_completed_displayed');
assert.equal(run([el('110 %')]).state,'not_observed');
assert.equal(run([el('Echec du téléversement : connexion')]).state,'error_observed');
assert.equal(run([el('0 %'),el('0 %')]).state,'ambiguous');
assert.equal(run([el('0 %',{},true)]).state,'not_observed');
assert.equal(run([el('Importé')]).state,'not_observed');
console.log('11 visible upload evidence fixtures passed.');
for (const msg of ['100 % — Échec du traitement','100 % — Processing failed','100 % — Upload failed',
    'Téléversement échoué','Erreur de téléversement','Le traitement a échoué', 'Importation échouée']) {
  assert.equal(run([el(msg)]).state,'error_observed',msg);
}
assert.equal(run([el('100 %', {'aria-valuetext':'Échec du traitement','aria-valuenow':'100'})]).state,'error_observed');
assert.equal(run([el('Envoi en cours')]).state,'processing_observed');
assert.equal(run([el('Upload complete 100 %')]).state,'progress_completed_displayed');
assert.equal(run([el('50 %'),el('Upload failed')]).state,'ambiguous');
assert.equal(run([el('No upload error')]).state,'not_observed');
assert.equal(run([el('Aucune erreur de téléversement')]).state,'not_observed');
assert.equal(run([el('L’importation a échoué')]).state,'error_observed');
console.log('14 upload failure and progress priority checks passed.');
