const fs=require('node:fs'),vm=require('node:vm'),assert=require('node:assert/strict');
const source=fs.readFileSync('app/src/main/assets/agent_vision.js','utf8');
const rect={left:0,top:0,right:300,bottom:300,width:300,height:300};
const control={tagName:'INPUT',disabled:false,value:'Brume',scrollHeight:30,clientHeight:30,
 getAttribute:k=>k==='aria-label'?'Titre actif':null,getBoundingClientRect:()=>rect,
 closest:()=>null,matches:q=>q.includes('button,a,input'),getRootNode:()=>document};
const modal={scrollHeight:300,clientHeight:300,innerText:'Fenêtre de création',
 getAttribute:()=>null,getBoundingClientRect:()=>rect,closest:()=>null,matches:()=>false,
 querySelectorAll:()=>[control],contains:n=>n===control||n===modal};
const background=Array.from({length:6000},()=>({matches:()=>false,scrollHeight:0,clientHeight:0}));
const document={contains:n=>n===modal,body:{innerText:'Bibliothèque derrière'},querySelectorAll:q=>q==='*'?[...background,modal,control]:[modal]};
const result=JSON.parse(vm.runInNewContext(source,{document,performance:{now:()=>0},getComputedStyle:()=>({display:'block',visibility:'visible',opacity:'1'}),innerWidth:400,innerHeight:800,scrollX:0,scrollY:0,location:{href:'https://fixture.example/'}}));
assert.equal(result.observation_scope,'dialog');assert.equal(result.text,'Fenêtre de création');
assert.equal(result.controls.length,1);assert.equal(result.controls[0].label,'Titre actif');assert.equal(result.controls_truncated,false);
console.log('PASS: dialog before bounded scan of 6000 background controls; active text/fields only');

// Closed or unrelated menus must not leak other forms into the dialog scan.
function scenario({open=true,linked=true,checked=false,covered=false,duplicate=false,selected=false}={}){
  const element=(tag,attrs={},label='')=>({
    tagName:tag.toUpperCase(),innerText:label,scrollHeight:30,clientHeight:30,disabled:false,
    getAttribute:key=>attrs[key]??null,closest:()=>null,getBoundingClientRect:()=>rect,
    matches:q=>q.split(',').includes(tag)||q.split(',').includes('[role="'+attrs.role+'"]'),
    contains(node){return node===this;},querySelector:()=>null,querySelectorAll:()=>[]
  });
  const hour=element('div',{role:'combobox','aria-controls':linked?'hours':'unknown','aria-expanded':String(open)},'Heure');
  const state=element('input',{'aria-label':'Programmer'});Object.assign(state,{type:'checkbox',checked,value:'on'});
  const dial=element('div',{role:'spinbutton','aria-label':'Minutes'});
  const day=element('div',{role:'gridcell','aria-selected':String(selected)},'31');
  const option=element('div',{role:'option'},'18:30');
  const panel=element('div',{role:'listbox'},'18:30');
  panel.contains=n=>n===panel||n===option;panel.querySelectorAll=()=>[option];
  const modal=element('div',{role:'dialog'},'Heure');
  const inside=[hour,state,dial,day];
  modal.contains=n=>n===modal||inside.includes(n);
  modal.querySelectorAll=q=>q==='*'?inside:q.includes('aria-controls')?[hour]:[];
  const owner={body:{innerText:'Page privée'},contains:n=>n===modal,
    querySelectorAll:q=>q==='#hours'?duplicate?[panel,panel]:[panel]:q[0]==='#'?[]:[modal],
    elementFromPoint:()=>covered?element('div'):hour};
  for(const node of [hour,state,dial,day,option,panel,modal])node.getRootNode=()=>owner;
  return JSON.parse(vm.runInNewContext(source,{document:owner,CSS:{escape:x=>x},performance:{now:()=>1},
    getComputedStyle:()=>({display:'block',visibility:'visible',opacity:'1'}),innerWidth:390,innerHeight:780,
    scrollX:0,scrollY:0,location:{href:'https://fixture.example/'}}));
}
const portal=scenario(),find=(s,role)=>s.controls.find(e=>e.role===role);
assert.equal(find(portal,'option').label,'18:30');
assert.equal(find(portal,'combobox').expanded,true);
assert.equal(find(portal,'spinbutton').label,'Minutes');
assert.equal(find(portal,'gridcell').selected,false);
assert.equal(find(scenario({selected:true}),'gridcell').selected,true);
assert.equal(find(portal,'input').checked,false);
assert.equal(find(scenario({checked:true}),'input').checked,true);
assert.equal(find(portal,'combobox').obstructed,false);
assert.equal(find(scenario({covered:true}),'combobox').obstructed,true);
assert.equal(find(scenario({covered:true}),'combobox').enabled,false);
for(const cfg of [{open:false},{linked:false},{duplicate:true}])assert.equal(find(scenario(cfg),'option'),undefined);
console.log('PASS: linked external time picker only, calendar roles, checkbox and covered centre');
