'use strict';
const fs = require('node:fs');
const vm = require('node:vm');
const assert = require('node:assert/strict');

const source = fs.readFileSync('app/src/main/assets/agent_vision.js','utf8');
function run({rect, viewport, disabled=false, hidden=false, busy=false, ignorePointer=false,ancestorOpacity='1'}) {
  const parent={nodeType:1,parentElement:null};
  const button = {
    parentElement:parent,
    tagName: 'BUTTON', disabled, innerText:'Importer', scrollHeight:20, clientHeight:20,
    getAttribute:()=>null, getBoundingClientRect:()=>({...rect,right:rect.left+rect.width,bottom:rect.top+rect.height}),
    matches:q=>q.includes('button,a,input'),
    closest:q=>(q.includes('aria-busy')&&busy)||(q.includes('aria-hidden')&&hidden)?button:null
  };
  const doc = {body:{innerText:button.innerText},querySelectorAll:q=>q==='*'?[button]:[]};
  const context = {
    document:doc,performance:{now:()=>1},innerWidth:1000,innerHeight:1200,
    getComputedStyle:el=>({display:'block',visibility:'visible',opacity:el===parent?ancestorOpacity:'1',pointerEvents:ignorePointer?'none':'auto'}),
    location:{href:'https://fixture.example/'},scrollX:0,scrollY:0
  };
  if(viewport!==undefined) context.visualViewport=viewport;
  return JSON.parse(vm.runInNewContext(source,context));
}
const rect = {left:225, top:320, width:100, height:50};
const viewport = {offsetLeft:200, offsetTop:300,width:400,height:500};
assert.deepEqual(run({rect}).controls[0].bounds,{x:225,y:320,width:100,height:50});
assert.deepEqual(run({rect,viewport}).controls[0].bounds,{x:25,y:20,width:100,height:50});
assert.equal(run({rect,viewport}).css_width,400);
assert.equal(run({rect,viewport}).css_height,500);
assert.deepEqual(run({rect:{...rect,left:150,top:280},viewport}).controls[0].bounds,{x:0,y:0,width:50,height:30});
assert.deepEqual(run({rect:{...rect,left:590,top:795},viewport}).controls[0].bounds,{x:390,y:495,width:10,height:5});
for(const hiddenRect of [{left:100},{top:250},{left:600},{top:800}])
  assert.equal(run({rect:{...rect,...hiddenRect},viewport}).controls.length,0);
for(const property of ['disabled','busy','ignorePointer'])
  assert.equal(run({rect,viewport,[property]:true}).controls[0].enabled,false);
assert.equal(run({rect,viewport,hidden:true}).controls.length,0);
assert.deepEqual(run({rect,viewport:{width:0,height:0}}).controls[0].bounds,{x:225,y:320,width:100,height:50});
const transparent=run({rect,viewport,ancestorOpacity:'0'}).controls[0];
assert.equal(transparent.enabled,false);
assert.equal(transparent.visibility_issue,'ancestor_opacity_zero');
console.log('PASS: zoomed desktop/mobile viewport, visible clipping, disabled and hidden controls, legacy fallback');

function fingerprint({n=72,visible=false,duplicate=false,interactive=false,caption='Heure',semantic=true}={}){
  const label=n+' %';
  const bar={innerText:label,getBoundingClientRect:()=>({width:50,height:25,top:visible?20:840,bottom:visible?45:865,left:0,right:50}),
    closest:()=>interactive?{}:null,querySelector:()=>null};
  const body={innerText:caption+'\n'+label+(duplicate?'\n'+label:''),querySelectorAll:q=>semantic&&q.includes('progressbar')?[bar]:[]};
  const document={body,querySelectorAll:()=>[]};
  return JSON.parse(vm.runInNewContext(source,{document,performance:{now:()=>1},innerWidth:390,innerHeight:780,
    getComputedStyle:()=>({visibility:'visible',opacity:'1'}),scrollX:0,scrollY:0,location:{href:'https://fixture.example/'}}));
}
assert.deepEqual(fingerprint().progress_text,['Heure\n','']);
assert.deepEqual(fingerprint().progress_text,fingerprint({n:73}).progress_text);
assert.notEqual(fingerprint().text,fingerprint({n:73}).text);
assert.notDeepEqual(fingerprint().progress_text,fingerprint({caption:'Annuler'}).progress_text);
for(const cfg of [{visible:true},{duplicate:true},{interactive:true},{n:100},{semantic:false}])
  assert.equal(fingerprint(cfg).progress_text,undefined);
console.log('PASS: only isolated off-screen progress may vary, real text and completion remain strict');
