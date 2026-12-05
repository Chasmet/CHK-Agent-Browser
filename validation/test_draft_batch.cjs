"use strict";
const assert=require("node:assert/strict"), fs=require("node:fs"), vm=require("node:vm");
const script=fs.readFileSync("app/src/main/assets/batch_draft.js","utf8");
const url="https://draft-batch.example.test/synthetic", nodes=[];
const document={
 querySelectorAll(s){return nodes.filter(n=>n.matches(s));},
 getElementById(id){return nodes.find(n=>n.id===id)||null;},
 defaultView:{getComputedStyle(n){return {display:n.hidden?"none":"block",visibility:"visible"}}}
};
function el(tag,props={},parent=null) {
 const n={tagName:tag.toUpperCase(),children:[],parent,isConnected:true,ownerDocument:document,...props};
 n.getAttribute=k=>({type:n.type,role:n.role,id:n.id,title:n.title,"aria-label":n.label,"data-owner-id":n.owner}[k]??null);
 n.getBoundingClientRect=()=>({width:70,height:30});
 n.matches=s=>s==="article"?n.tagName==="ARTICLE":s.startsWith("#")?"#"+n.id===s:s.startsWith(".")?"."+n.className===s:s.includes("[role=dialog]")?n.role==="dialog":false;
 n.contains=e=>e===n||n.children.some(c=>c.contains(e));
 n.querySelectorAll=s=>nodes.filter(x=>x!==n&&n.contains(x)&&x.matches(s));
 n.querySelector=s=>n.querySelectorAll(s)[0]||null;
 n.closest=s=>s.includes("[hidden]")&&(n.hidden||parent&&parent.closest(s))?n:null;
 if(parent)parent.children.push(n);nodes.push(n);return n;
}
const items=[];
for(let i=1;i<=5;i++){
 const row=el("article");
 el("p",{className:"file",innerText:"vid-"+i+".mp4"},row);
 const caption=el("p",{className:"caption",innerText:"initial"},row),slot=el("p",{className:"slot",innerText:"à régler"},row);
 const ready=el("b",{id:"ready"+i,hidden:true},row);
 const item={media_label:"vid-"+i+".mp4",caption:"Néon d’Andromède "+i,slot_text:"0"+(4+i)+"/12/2026 18:00"};items.push(item);
 el("button",{id:"edit"+i,type:"button",innerText:"Modifier",click(){caption.innerText=item.caption;slot.innerText=item.slot_text;ready.hidden=false;this.clicks=(this.clicks||0)+1}},row);
}
let published=0;
el("button",{id:"publish",type:"submit",innerText:"Publier (5)",click(){published++}});
const globalContext=vm.createContext({document,location:{href:url}});
const common={expected_url:url,row_selector:"article",label_selector:".file",caption_selector:".caption",slot_selector:".slot"};
function invoke(extra){return JSON.parse(vm.runInContext(script+"("+JSON.stringify({...common,...extra})+")",globalContext));}
assert.equal(invoke({kind:"all_proof",items}).verified,false);
for(let i=0;i<5;i++){
 const item=items[i],selector="#edit"+(i+1),expect_selector="#ready"+(i+1);
 const args={item,phase:"open_editor",selector,name:"Modifier",expect_selector};
 assert.equal(invoke({kind:"identity",item}).verified,true);
 assert.equal(invoke({kind:"phase",...args}).applied,true);
 assert.equal(invoke({kind:"phase_proof",...args}).verified,true);
 assert.equal(invoke({kind:"proof",item}).verified,true);
 assert.equal(invoke({kind:"phase",...args}).already_set,true);
 assert.equal(document.querySelectorAll(selector)[0].clicks,1);
}
assert.equal(invoke({kind:"all_proof",items}).count,5);
assert.equal(invoke({kind:"phase",item:items[0],phase:"open_editor",selector:"#publish",name:"Publier (5)",expect_selector:"#ready5"}).ok,false);
assert.equal(published,0);
// Even a clicked-looking label inside the correct draft row cannot authorize final publication.
const first=nodes.find(x=>x.tagName==="ARTICLE");
const firstSlot=first.querySelector(".slot");
el("button",{id:"pretend-calendar",type:"button",innerText:"Publish now",click(){published++}},firstSlot);
assert.match(invoke({kind:"phase",item:items[0],phase:"open_calendar",selector:"#pretend-calendar",name:"Publish now",expect_selector:"#missing"}).error,/déclencheur du calendrier/);
const fakeDialog=el("div",{id:"pretend-picker",role:"dialog"},first);
el("button",{id:"final-schedule",type:"button",innerText:"Schedule",click(){published++}},fakeDialog);
assert.match(invoke({kind:"phase",item:items[0],phase:"save_schedule",selector:"#final-schedule",scope_selector:"#pretend-picker",name:"Schedule",expect_selector:"#missing"}).error,/dialogue de date\/heure/);
assert.equal(published,0);
assert.equal(invoke({kind:"phase",item:items[0],phase:"open_editor",selector:"#edit2",name:"Modifier",expect_selector:"#ready2"}).ok,false);
const prior=nodes.filter(n=>n.className==="slot").at(-1);prior.innerText="09/12/2026 18:05";
assert.equal(invoke({kind:"all_proof",items}).verified,false);
assert.equal(invoke({kind:"identity",item:items[0],expected_url:url+"/wrong"}).verified,false);
const dup=el("article");el("p",{className:"file",innerText:"vid-1.mp4"},dup);
assert.match(invoke({kind:"identity",item:items[0]}).error,/ambigu/);
console.log("PASS: 5 exact draft rows, no double click, no submit, fake calendar/final schedule/wrong-row/wrong-date/duplicate/stale-page refusals.");
