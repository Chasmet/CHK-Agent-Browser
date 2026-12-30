'use strict';
const fs = require('node:fs');
const vm = require('node:vm');
const assert = require('node:assert/strict');
const script = fs.readFileSync('app/src/main/assets/browser_upload_watch.js','utf8');
const aab = 'Sync3D-6.19.1-84-interne (1).aab';
const success = 'App bundle\ninfo\nEnhanced\n84 (6.19.1)\nChanges saved. You can now preview your release.';
function fixture(initial='',host='play.google.com',file=aab,count=1) {
  const events={}, window={
    addEventListener:(key,fn)=>events[key]=fn,
    removeEventListener:(key,fn)=>{if(events[key]===fn)delete events[key];}
  };
  const doc = {body:{innerText:initial},querySelectorAll:()=>[]};
  const page = {document:doc,window,location:{hostname:host},getComputedStyle:()=>({visibility:'visible'})};
  function install(id){vm.runInNewContext(script.replace('/*TOKEN*/',JSON.stringify(id)),page);}
  install('a');
  const watch = window.__chkTransferWatch;
  assert.equal(watch.read().phase,undefined);
  events.input({target:{type:'file',files:Array(count).fill({name:file})}});
  assert.equal(Object.keys(events).length,0);
  return {watch,window,install,doc,read(text){doc.body.innerText=text;return watch.read();}};
}
let checks=0;
function expect(f,text,phase,percent){
  const res = f.read(text);
  assert.equal(res.phase,phase,text);
  assert.equal(res.percent,percent,text);
  assert.equal(JSON.stringify(res).includes('secret'),false);
  checks++;
}
const uploading = 'Uploading '+aab+'\nCancel\nwarning\nLeaving this page will cancel your upload\n';
const play=fixture();
expect(play,'secret '+aab,undefined);
expect(play,success,undefined);
expect(play,uploading+'89.2 MB of 488 MB','uploading',18);
expect(play,uploading+'0 MB of 488 MB','uploading',0);
expect(play,uploading+'39 MB of 488 MB','uploading',7);
expect(play,uploading+'100 %','uploading',100);
expect(play,'You can leave this page while your '+aab+' upload is optimized for distribution','processing');
expect(play,'Changes saved',undefined);
expect(play,success.replace('84','83'),undefined);
expect(play,success,'completed');
expect(fixture(),aab+' There was an error uploading the Android App Bundle. Try again later.','failed');
const old=fixture(success);
expect(old,uploading+'10%','uploading',10);
expect(old,success,undefined);
const other=fixture('','example.org');
expect(other,uploading+'10 %','uploading',10);
expect(other,success,undefined);
expect(other,'Upload complete',undefined);
expect(other,'Uploading another.aab 33%',undefined);
expect(other,'Téléversement de '+aab+' 128,5 Mo sur 256 Mo','uploading',50);
expect(other,'Uploading '+aab+' 150%','uploading',-1);
expect(other,aab+' — upload failed','failed');
expect(other,aab+' uploaded successfully','completed');
expect(fixture(aab+' uploaded successfully'),aab+' uploaded successfully',undefined);
expect(fixture('','example.org',aab,2),uploading+'20%',undefined);
expect(other,aab+' — envoi terminé','completed');
expect(other,'prefix-'+aab+' uploaded successfully',undefined);
expect(other,'Uploading '+aab+' Uploading second.aab 62%', 'uploading',-1);
const video=fixture('','www.tiktok.com','clip.mp4');
expect(video,'clip.mp4 — Processing failed','failed');
expect(video,'clip.mp4 — Upload complete — Processing failed','failed');
expect(video,'clip.mp4 — Upload complete — Processing','processing');
expect(video,'clip.mp4 — Téléversement terminé — Échec du traitement','failed');
expect(video,'clip.mp4 — No upload error',undefined);
expect(video,'clip.mp4 — Échec du traitement','failed');
expect(video,'clip.mp4 — Téléversement échoué','failed');
expect(video,'clip.mp4 — Le traitement a échoué','failed');
expect(video,'clip.mp4 — L’importation a échoué','failed');
expect(video,'clip.mp4 — Upload canceled','failed');
expect(video,'clip.mp4 — 100 % — Échec du traitement','failed');
expect(video,'clip.mp4 — Uploading 100% Processing failed','failed');
expect(video,'clip.mp4 — Téléversement terminé','completed');
expect(video,'clip.mp4 — Téléversement en cours 62%','uploading',62);
expect(video,'clip.mp4 — Processing','processing');
expect(video,'clip.mp4 — Uploading 21% Uploading other.mp4 — Processing failed','uploading',21);
expect(video,'other.mp4 — Processing failed',undefined);
const oldRow=fixture('App bundle 84 (6.19.1)');
expect(oldRow,uploading+'12 %','uploading',12);
expect(oldRow,success,undefined);
const bar=fixture();
bar.doc.querySelectorAll=()=>[{getClientRects:()=>[{}],closest:()=>null,
  getAttribute:k=>({'aria-label':aab,'aria-valuenow':'3','aria-valuemax':'4'})[k]}];
expect(bar,aab,'uploading',75);
bar.doc.querySelectorAll=()=>[{getClientRects:()=>[]}];
expect(bar,aab,undefined);
bar.install('b');
assert.equal(bar.window.__chkTransferWatch.token,'b');
assert.equal(bar.watch.read().phase,undefined);
bar.window.__chkTransferWatch.close();
assert.equal(bar.window.__chkTransferWatch,undefined);
console.log(checks+' browser upload observations and listener cleanup passed.');
