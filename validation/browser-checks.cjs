const fs=require('node:fs'), vm=require('node:vm'), assert=require('node:assert/strict');
const root=process.argv[2];

const script=fs.readFileSync(root+'/type.js','utf8');
let nativeValue='',events=[];
class Field {set value(value){nativeValue=value;} get value(){return nativeValue;}}
const el=new Field();
Object.defineProperty(el,'value',{set(){throw Error('wrong setter');},get(){return nativeValue;}});
el.focus=()=>{};el.dispatchEvent=e=>events.push(e.type);
const context={document:{querySelector:()=>el},Event:class {constructor(type){this.type=type;}}};
assert.equal(vm.runInNewContext(script,context),'Saisie effectuée');
assert.equal(nativeValue,'hello\nworld');assert.deepEqual(events,['input','change']);
el.type='password';events=[];
assert.equal(vm.runInNewContext(script,context),'Champ sensible bloqué');assert.equal(events.length,0);
el.type='text';el.readOnly=true;
assert.equal(vm.runInNewContext(script,context),'Champ non modifiable');
el.readOnly=false;el.focus=()=>{el.type='password';};
assert.equal(vm.runInNewContext(script,context),'Champ non modifiable');
assert.equal(events.length,0,'Do not fill an input that became sensitive on focus');

const makeNode=(type,label)=>({tagName:'INPUT',nodeType:1,type,name:label,placeholder:'',innerText:'',
    getClientRects:()=>[{}],getAttribute:()=>null,parentElement:null,previousElementSibling:null});
const read=fs.readFileSync(root+'/read.js','utf8');
const nodes=[makeNode('password','secret'),makeNode('hidden','token'),makeNode('text','title')];
const page=JSON.parse(vm.runInNewContext(read,{document:{body:{innerText:'Page'},querySelectorAll:()=>nodes,querySelector:()=>nodes[2]}}));
assert.equal(page.text,'Page');assert.equal(page.elements.length,1);
assert.equal(page.elements[0].selector,'input:nth-of-type(1)');
const many=Array.from({length:100},()=>makeNode('text','x'.repeat(500)));
const bounded=vm.runInNewContext(read,{document:{body:{innerText:'a'.repeat(20000)},querySelectorAll:()=>many,querySelector:()=>many[0]}});
assert.ok(bounded.length<9500);assert.equal(JSON.parse(bounded).text.length,5000);

const Event=class {constructor(type){this.type=type;}};
const selectEvents=[];
const options=[{value:'a',textContent:'A',selected:false},{value:'b',textContent:'B',selected:false}];
const select={tagName:'SELECT',options,value:'a',dispatchEvent:e=>selectEvents.push(e.type)};
const selectDoc={querySelector:s=>s==='#select'?select:null};
assert.equal(vm.runInNewContext(fs.readFileSync(root+'/select.js','utf8'),{document:selectDoc,Event}),'Option sélectionnée : B');
assert.equal(select.value,'b');assert.equal(options[1].selected,true);assert.deepEqual(selectEvents,['input','change']);

const check={tagName:'INPUT',type:'checkbox',checked:false,getAttribute:()=>null,click(){this.checked=!this.checked;}};
assert.equal(vm.runInNewContext(fs.readFileSync(root+'/check.js','utf8'),{document:{querySelector:s=>s==='#check'?check:null}}),'État confirmé');
assert.equal(check.checked,true);

// Selecting a labelled native or ARIA radio must identify the visible option
// and emit one click. A read of its unselected state has no side effects.
for (const native of [true, false]) {
  const document = {};
  const labels = {yes: {textContent: 'Oui'}, no: {textContent: 'Non'}};
  let selected = 'yes', clicks = 0;
  const controls = Object.keys(labels).map(id => {
    const el = {
      tagName: native ? 'INPUT' : 'DIV', type: native ? 'radio' : '', name: 'ads',
      isConnected: true, labels: native ? [labels[id]] : [],
      getAttribute(key) {
        if (native) return null;
        return {role: 'radio', 'aria-labelledby': id, 'aria-checked': String(selected === id)}[key] ?? null;
      },
      getClientRects: () => [{}], getRootNode: () => document,
      click() { selected = id; clicks++; }
    };
    if (native) Object.defineProperty(el, 'checked', {get: () => selected === id});
    return el;
  });
  document.querySelectorAll = selector => {
    if (selector.startsWith('#')) return [labels[selector.slice(1)]];
    return selector === '*' || selector.includes(native ? 'input' : '[role=radio]') ? controls : [];
  };
  const run = (checked, write) => JSON.parse(vm.runInNewContext(
    fs.readFileSync(root + '/radio-' + checked + '-' + write + '.js', 'utf8'),
    {document, CSS: {escape: x => x}}));
  assert.equal(run(false, false).verified, true);
  assert.equal(run(true, true).verified, true);
  assert.equal(run(true, true).verified, true);
  assert.equal(run(false, true).verified, false);
  assert.equal(selected, 'no');
  assert.equal(clicks, 1);
}
console.log('PASS: native label and ARIA radio selection and read-only state verification');

const fileEl={files:[{name:'logo.png',size:1234},{name:'banner.jpg',size:5678}]};
const fileInfo=JSON.parse(vm.runInNewContext(fs.readFileSync(root+'/file.js','utf8'),{document:{querySelector:s=>s==='#file'?fileEl:null}}));
assert.equal(fileInfo.ok,true);assert.equal(fileInfo.count,2);assert.deepEqual(Array.from(fileInfo.names),['logo.png','banner.jpg']);

assert.equal(vm.runInNewContext(fs.readFileSync(root+'/exists.js','utf8'),{document:{querySelector:s=>s==='#target'?{}:null}}),true);

const status=JSON.parse(vm.runInNewContext(fs.readFileSync(root+'/status.js','utf8'),{
    document:{body:{innerText:'Saved successfully\nNo error'},readyState:'complete',title:'Test',forms:{length:1},querySelectorAll:()=>[]},
    location:{href:'https://example.com'}
}));
assert.equal(status.readyState,'complete');assert.equal(status.forms,1);assert.ok(status.messages.length>=1);
const condition=fs.readFileSync(root+'/condition.js','utf8');
const conditionPage={body:{innerText:'Saving...'},querySelector:()=>null,querySelectorAll:()=>[]};
const location={href:'https://example.com/working'};
assert.equal(vm.runInNewContext(condition,{document:conditionPage,location}),'WAIT');
conditionPage.querySelector=s=>s==='#done'?{}:null;
conditionPage.body.innerText='Saved successfully';
location.href='https://example.com/done';
assert.equal(vm.runInNewContext(condition,{document:conditionPage,location}),'DONE');
conditionPage.body.innerText='Saving again';
assert.equal(vm.runInNewContext(condition,{document:conditionPage,location}),'WAIT');


/** Modern upload controls are often outside HTML forms (Google Play Console). */
function uploadFixture(labels) {
  const doc={};
  const win={getComputedStyle:()=>({display:'block',visibility:'visible',opacity:'1'})};
  doc.defaultView=win;
  const buttons=labels.map((text,i)=>({
    nodeType:1,tagName:'BUTTON',type:'button',innerText:text,ownerDocument:doc,
    id:'',getAttribute:()=>null,getClientRects:()=>[{}],hasAttribute:()=>false,
    getBoundingClientRect:()=>({left:10+i*150,top:40,width:140,height:44}),
    scrollIntoView(){},contains:()=>false,closest:()=>null
  }));
  const scope={parentElement:null,querySelectorAll:()=>buttons};
  const input={
    nodeType:1,tagName:'INPUT',type:'file',disabled:false,multiple:false,
    ownerDocument:doc,parentElement:scope,labels:[],getAttribute:()=>null,
    getBoundingClientRect:()=>({left:0,top:0,width:0,height:0}),
    getClientRects:()=>[],closest:()=>null,getRootNode:()=>doc,
    id:'media',hasAttribute:()=>false,addEventListener(type,callback){this.changeListener=callback;}
  };
  doc.fileListeners={};
  doc.addEventListener=(type,fn,capture)=>{assert.equal(capture,true);doc.fileListeners[type]=fn;};
  doc.removeEventListener=(type,fn,capture)=>{if(doc.fileListeners[type]===fn)delete doc.fileListeners[type];};
  doc.querySelector=s=>s==='#media'?input:null;
  doc.querySelectorAll=s=>s==='*'?[input,...buttons]:
    s==='form'?[]:[input,...buttons];
  return {document:doc,window:win,innerWidth:430,innerHeight:800,CSS:{escape:s=>s},buttons,input};
}
const nativeTarget=fs.readFileSync(root+'/native-target.js','utf8');
let upload=JSON.parse(vm.runInNewContext(nativeTarget,uploadFixture(['Upload APK'])));
assert.equal(upload.ok,true);
assert.equal(upload.multiple,false);
assert.ok(upload.x>0&&upload.x<430);
assert.equal(upload.method,'button');
upload=JSON.parse(vm.runInNewContext(nativeTarget,uploadFixture(['Importer un fichier'])));
assert.equal(upload.ok,true);
upload=JSON.parse(vm.runInNewContext(nativeTarget,uploadFixture(['Upload','Upload'])));
assert.equal(upload.ok,false);assert.match(upload.error,/Plusieurs/);
upload=JSON.parse(vm.runInNewContext(nativeTarget,uploadFixture(['Publier'])));
assert.equal(upload.ok,false);assert.match(upload.error,/introuvable/);
const dynamicForm=JSON.parse(vm.runInNewContext(
  fs.readFileSync(root+'/form-dynamic.js','utf8'),uploadFixture(['Upload APK'])));
assert.equal(dynamicForm.count,0);
assert.ok(dynamicForm.dynamic_controls.some(x=>x.label==='Upload APK'));
assert.ok(dynamicForm.dynamic_controls.some(x=>x.type==='file'));

// Reactive submit arrows must not be clicked while unavailable.
const clickState=fs.readFileSync(root+'/click-state.js','utf8');
const semanticClick=fs.readFileSync(root+'/semantic-click.js','utf8');
let semanticClicks=0;
const sendButton={tagName:'BUTTON',getAttribute:k=>k==='aria-label'?'Envoyer':null,
    getClientRects:()=>[{}],scrollIntoView(){},click(){semanticClicks++;}};
const semanticDocument={querySelectorAll:()=>[sendButton],querySelector:()=>null};
assert.equal(vm.runInNewContext(semanticClick,{document:semanticDocument}),'Clic effectué');
assert.equal(semanticClicks,1);
semanticDocument.querySelectorAll=()=>[sendButton,{...sendButton}];
assert.match(vm.runInNewContext(semanticClick,{document:semanticDocument}),/Libellé ambigu/);
assert.equal(semanticClicks,1);
// A zoomed viewport uses CSS coordinates. A sticky transparent layer can intercept
// the centre without covering the whole button, or it can block every point.
{
  let scrolls=0,clicks=0,covered=false;
  const view={innerWidth:1366,innerHeight:697,
    visualViewport:{offsetLeft:140,offsetTop:200,width:384,height:360}};
  const doc={defaultView:view,querySelectorAll:()=>[target]};
  const target={...sendButton,ownerDocument:doc,contains:()=>false,
    getBoundingClientRect:()=>({left:110,top:190,width:140,height:60}),
    scrollIntoView(options){assert.equal(options.behavior,'instant');scrolls++;},
    click(){clicks++;}};
  const points=[];
  doc.elementFromPoint=(x,y)=>{points.push([x,y]);return !covered&&y>230?target:{};};
  assert.equal(vm.runInNewContext(semanticClick,{document:doc}),'Clic effectué');
  assert.ok(points.length>1&&points.every(([x,y])=>x>=140&&y>=200&&x<250&&y<250));
  assert.equal(clicks,1);assert.equal(scrolls,0);
  covered=true;
  assert.equal(vm.runInNewContext(semanticClick,{document:doc}),'Élément masqué ou recouvert');
  assert.equal(clicks,1);assert.equal(scrolls,1);
}
// YouTube Studio uses role=menuitem (not a button). A stable semantic label
// must target exactly the observed menu item, never an unrelated item.
const menuDoc={};
let uploadsOpened=0;
const uploadMenu={tagName:'DIV',nodeType:1,innerText:'Importer des vidéos',disabled:false,
  getAttribute:k=>k==='role'?'menuitem':null,
  getClientRects:()=>[{}],scrollIntoView(){},click(){uploadsOpened++;}};
const otherMenu={...uploadMenu,innerText:'Créer un post',click(){throw Error('wrong menu item');}};
menuDoc.querySelectorAll=()=>[uploadMenu,otherMenu];menuDoc.querySelector=()=>null;
const clickUpload=fs.readFileSync(root+'/youtube-menu-click.js','utf8');
assert.equal(vm.runInNewContext(clickUpload,{document:menuDoc}),'Clic effectué');
assert.equal(uploadsOpened,1);
menuDoc.querySelectorAll=()=>[uploadMenu,{...uploadMenu}];
assert.match(vm.runInNewContext(clickUpload,{document:menuDoc}),/Libellé ambigu/);
assert.equal(uploadsOpened,1);
// Suno / ProseMirror: paragraphs carry visible line breaks that textContent omits.
const richDoc={},richSelection={removeAllRanges(){},addRange(){}};
const richField={nodeType:1,tagName:'DIV',isContentEditable:true,isConnected:true,disabled:false,readOnly:false,
  innerText:'',textContent:'',getAttribute:k=>k==='aria-label'?'Lyrics editor':null,
  getClientRects:()=>[{}],scrollIntoView(){},focus(){},dispatchEvent(){},
  ownerDocument:richDoc};
richDoc.querySelectorAll=()=>[richField];richDoc.querySelector=()=>null;
richDoc.createRange=()=>({selectNodeContents(){}});
richDoc.getSelection=()=>richSelection;
richDoc.execCommand=(operation,unused,txt)=>{
  richField.textContent=txt.replace(/\n/g,'');richField.innerText=txt;return true;
};
const richScript=fs.readFileSync(root+'/rich-lyrics-type.js','utf8');
assert.equal(vm.runInNewContext(richScript,{document:richDoc,Event}), 'Saisie effectuée');
richField.innerText=richField.textContent='champ modifié';
richDoc.execCommand=()=>{richField.textContent='ancien';richField.innerText='ancien';return true;};
assert.equal(vm.runInNewContext(richScript,{document:richDoc,Event}), 'Saisie riche non confirmée');
// TinyMCE: each paragraph adds a logical break, irrespective of innerText spacing.
const runLyrics=op=>vm.runInNewContext(fs.readFileSync(root+'/rich-lyrics-'+op+'.js','utf8'),{document:richDoc,Event});
const richNode=(tagName,...childNodes)=>({nodeType:1,tagName,childNodes});
const richTextNode=nodeValue=>({nodeType:3,nodeValue});
let richCalls=0;
richDoc.execCommand=(command,unused,text)=>{
  richCalls++;assert.equal(command,'insertText');assert.equal(text,'ligne 1\nligne 2');
  richField.childNodes=[richNode('P',richTextNode('ligne\u00a0'),richNode('B',richTextNode('1'))),
    richTextNode('\n'),richNode('P',richTextNode('ligne 2'))];
  richField.textContent='ligne 1ligne 2';richField.innerText='ligne 1\n\nligne 2';return true;
};
assert.equal(runLyrics('type'),'Saisie effectuée');
assert.equal(runLyrics('match'),true);
assert.equal(JSON.parse(runLyrics('verify')).verified,true);
assert.equal(JSON.parse(runLyrics('fill')).verified,true);
assert.equal(runLyrics('type'),'Saisie effectuée');
assert.equal(richCalls,1);
richField.childNodes=[richNode('P',richTextNode('ligne 1')),richNode('P',richNode('BR')),richNode('P',richTextNode('ligne 2'))];
assert.equal(runLyrics('match'),false,'A missing blank line is a real mismatch');
assert.equal(JSON.parse(runLyrics('verify')).verified,false);
richField.childNodes=[richNode('SPAN',richTextNode('ligne 1')),richNode('SPAN',richTextNode('ligne 2'))];
assert.equal(runLyrics('match'),false,'Adjacent inline nodes are not a line break');
assert.equal(JSON.parse(runLyrics('fill')).verified,true);
assert.equal(richCalls,2);
richField.childNodes=[richNode('DIV',richTextNode('ligne 1'),richNode('BR'),richTextNode('ligne 2'))];
assert.equal(runLyrics('match'),true);
const submit={disabled:true,getAttribute:()=>null,closest:()=>null};
const clickDoc={querySelector:s=>s==='#submit'?submit:null,querySelectorAll:()=>[]};
let rootScans=0;
clickDoc.querySelectorAll=()=>{rootScans++;return [];};
assert.equal(vm.runInNewContext(clickState,{document:clickDoc}),'WAIT');
assert.equal(rootScans,0,'A direct CSS hit must not traverse every element of the page');
const shadow={querySelector:s=>s==='#submit'?submit:null,querySelectorAll:()=>[]};
const shadowHost={tagName:'SECTION',shadowRoot:shadow};
const shadowDoc={querySelector:()=>null,querySelectorAll:s=>s==='*'?[shadowHost]:[]};
assert.equal(vm.runInNewContext(clickState,{document:shadowDoc}),'WAIT');
submit.disabled=false;
assert.equal(vm.runInNewContext(clickState,{document:clickDoc}),'READY');
submit.getAttribute=key=>key==='aria-disabled'?'true':null;
assert.equal(vm.runInNewContext(clickState,{document:clickDoc}),'WAIT');
assert.equal(vm.runInNewContext(clickState,{document:{querySelector:()=>null,querySelectorAll:()=>[]}}),'MISSING');
console.log('PASS: reactive button readiness before single verified click');

console.log('PASS: retry bounds, native forms, dynamic controls, upload confirmation helpers and bounded page extraction and verified-click postconditions');

// A website may clear/remove its file input immediately after consuming change.
const receiptContext=uploadFixture(['Upload APK']);
vm.runInNewContext(nativeTarget,receiptContext);
receiptContext.input.files=[{name:'fixture.mp4',size:35651584}];
receiptContext.document.fileListeners.change({target:receiptContext.input});receiptContext.input.files=[];
const receipt=JSON.parse(vm.runInNewContext(fs.readFileSync(root+'/file-receipt.js','utf8'),receiptContext));
assert.equal(receipt.event_observed,true);assert.equal(receipt.count,1);assert.equal(receipt.sizes[0],35651584);
const field={tagName:'INPUT',type:'text',value:'old',isConnected:true,getAttribute:()=>null,dispatchEvent(){}};
const formContext={document:{querySelector:()=>field,querySelectorAll:()=>[]},Event};
assert.equal(JSON.parse(vm.runInNewContext(fs.readFileSync(root+'/form-verify.js','utf8'),formContext)).ok,false);
assert.equal(JSON.parse(vm.runInNewContext(fs.readFileSync(root+'/form-fill.js','utf8'),formContext)).ok,true);
assert.equal(field.value,'verified');
assert.equal(JSON.parse(vm.runInNewContext(fs.readFileSync(root+'/form-verify.js','utf8'),formContext)).verified,true);
field.value='old';field.focus=()=>{field.readOnly=true;};
assert.equal(JSON.parse(vm.runInNewContext(fs.readFileSync(root+'/form-fill.js','utf8'),formContext)).ok,false);
assert.equal(field.value,'old');field.readOnly=false;
field.type='password';
assert.equal(JSON.parse(vm.runInNewContext(fs.readFileSync(root+'/form-fill.js','utf8'),formContext)).ok,false);
console.log('PASS: form readback, sensitive-field rejection and file-change receipt survives input reset');


// Regression: Suno-style voice picker scrolls inside its own modal, never the page.
const rect=()=>({left:25,right:680,top:180,bottom:850,width:655,height:670});
const cards=[{innerText:'Paname offi',getBoundingClientRect:()=>rect()}];
const innerList={scrollHeight:1600,clientHeight:350,scrollTop:0,getBoundingClientRect:()=>rect(),
  querySelectorAll:(selector)=>selector==='*'?[]:selector.includes('article')?cards:[],
  getAttribute:()=>null,hasAttribute:()=>false};
const modal={scrollHeight:700,clientHeight:700,scrollTop:0,getBoundingClientRect:()=>rect(),
  querySelectorAll:(selector)=>selector==='*'?[innerList]:[],
  contains:element=>element===innerList,getAttribute:()=>null,hasAttribute:()=>false};
const backgroundPage={scrollHeight:2300,clientHeight:700,scrollTop:0,getBoundingClientRect:()=>rect()};
const scrollDoc={querySelector:(selector)=>selector.includes('dialog')?modal:null,
  querySelectorAll:selector=>selector.includes('[role=dialog]')?[modal]:[],scrollingElement:backgroundPage,documentElement:backgroundPage};
modal.ownerDocument={defaultView:{innerWidth:900,innerHeight:1400,getComputedStyle:()=>({display:'block',visibility:'visible'})}};modal.closest=()=>null;modal.contains=e=>e===innerList||e===modal;
const scrollContext={document:scrollDoc,innerWidth:900,innerHeight:1400,
  getComputedStyle:e=>({display:'block',visibility:'visible',overflowY:e===innerList?'auto':'visible'})};
const scrollOutcome=JSON.parse(vm.runInNewContext(fs.readFileSync(root+'/scroll-list.js','utf8'),scrollContext));
assert.equal(scrollOutcome.ok,true,JSON.stringify(scrollOutcome));
assert.equal(scrollOutcome.moved,true);
assert.equal(innerList.scrollTop,420);
assert.equal(backgroundPage.scrollTop,0);
const matched=JSON.parse(vm.runInNewContext(fs.readFileSync(root+'/scroll-until.js','utf8'),scrollContext));
assert.equal(matched.found,true,JSON.stringify(matched));
assert.equal(matched.moved,false);
assert.equal(innerList.scrollTop,420);
console.log('PASS: nested voice picker moved 420 px, page unchanged, target visible without redundant scroll');

const horizontal={nodeType:1,scrollWidth:1200,clientWidth:180,scrollLeft:0,scrollHeight:80,clientHeight:80,
 getBoundingClientRect:()=>({left:0,right:180,top:0,bottom:80,width:180,height:80}),getAttribute:()=>null,hasAttribute:()=>false,
 querySelectorAll:()=>[],contains:e=>e===horizontal};
const horizontalDoc={body:{},querySelector:s=>s==='#horizontal'?horizontal:null,querySelectorAll:s=>s==='*'?[horizontal]:[]};
const horizontalContext={document:horizontalDoc,innerWidth:400,innerHeight:800,getComputedStyle:()=>({display:'block',visibility:'visible',overflowX:'auto',overflowY:'hidden'})};
let h=JSON.parse(vm.runInNewContext(fs.readFileSync(root+'/scroll-right.js','utf8'),horizontalContext));
assert.equal(h.axis,'horizontal');assert.equal(h.scroll_after,200);assert.equal(horizontal.scrollLeft,200);
h=JSON.parse(vm.runInNewContext(fs.readFileSync(root+'/scroll-left.js','utf8'),horizontalContext));assert.equal(h.scroll_after,0);
console.log('PASS: measured horizontal scroll and reverse without vertical movement');

// A responsive shop layout may have several nearby verbs with unrelated targets.
for(const [labels,idx] of [
  [['Sélectionner un produit','Importer une vidéo'],1],
  [['Importer une vidéo','Choisir une couverture'],0],
  [['Choisir une miniature','Importer une vidéo'],1],
  [['Select a product','Upload video'],1],
  [['Choose cover','Upload video'],1]
]){
  const fixture=uploadFixture(labels);
  fixture.input.accept='video/*';
  const target=JSON.parse(vm.runInNewContext(nativeTarget,fixture));
  assert.equal(target.ok,true);assert.equal(target.x,80+idx*150);
}
for(const label of ['Sélectionner un produit','Choisir une couverture','Ajouter un produit','Schedule','Choisir une date']){
  assert.equal(JSON.parse(vm.runInNewContext(nativeTarget,uploadFixture([label]))).ok,false);
}
const covered=uploadFixture(['Importer une vidéo']);
covered.document.elementFromPoint=()=>({});
assert.equal(JSON.parse(vm.runInNewContext(nativeTarget,covered)).blocked,true);
const checkScript=fs.readFileSync(root+'/check.js','utf8');
const readCheck=fs.readFileSync(root+'/checked.js','utf8');
let attempts=0,actual='false';
const reactBox={getAttribute:k=>k==='role'?'checkbox':k==='aria-checked'?actual:null,click(){attempts++}};
const reactPage={document:{querySelector:()=>reactBox}};
assert.equal(vm.runInNewContext(checkScript,reactPage),'État non confirmé');
assert.equal(vm.runInNewContext(readCheck,reactPage),false);
actual='true';
assert.equal(vm.runInNewContext(readCheck,reactPage),true);
assert.equal(vm.runInNewContext(checkScript,reactPage),'État confirmé');
assert.equal(attempts,1);
actual='mixed';
assert.equal(vm.runInNewContext(readCheck,reactPage),false);
const readSelect=fs.readFileSync(root+'/selected.js','utf8');
assert.equal(vm.runInNewContext(readSelect,{document:selectDoc}),true);
options[1].selected=false;
assert.equal(vm.runInNewContext(readSelect,{document:selectDoc}),false);
const statusJS=fs.readFileSync(root+'/status.js','utf8');
function statusExample(extra={},top=10,overlay=false){
 const rect={left:0,top,right:overlay?360:18,bottom:top+(overlay?600:18),height:overlay?600:18,width:overlay?360:18};
 const busy={nodeType:1,getBoundingClientRect:()=>rect,contains:e=>e===busy,querySelectorAll:()=>[]};
 const style={display:'block',position:overlay?'fixed':'static',opacity:'1',visibility:'visible',...extra};
 const document={body:{innerText:''},readyState:'complete',title:'Form',forms:[],
  elementFromPoint:()=>busy,querySelectorAll:s=>s.includes('spinner')?[busy]:[],defaultView:{getComputedStyle:()=>style}};
 busy.ownerDocument=document;
 return JSON.parse(vm.runInNewContext(statusJS,{document,location,innerWidth:360,innerHeight:600,getComputedStyle:()=>style}));
}
assert.equal(statusExample({visibility:'hidden'}).busy_indicators,0);
assert.equal(statusExample({opacity:'0'}).busy_indicators,0);
assert.equal(statusExample({},1200).busy_indicators,0);
assert.equal(statusExample().busy_indicators,1);
assert.equal(statusExample().dom_blocked_suspected,false);
assert.equal(statusExample({},0,true).dom_blocked_suspected,true);
console.log('PASS: web overlays, product vs video, checkbox and menu readbacks');

// A real background opening transition at opacity=0 is distinct from an
// intentionally invisible ancestor. Only the finite opening effect may settle.
function backgroundPicker({hidden=true,opacity='0',endOpacity='1',duration=160,playState='running',animation=true,covered=false,disabled=false,extraKeyframe=false}={}){
  let finishes=0, clicks=0, parentOpacity=opacity;
  const rect={left:40,top:40,right:140,bottom:90,width:100,height:50};
  const modal={nodeType:1,parentElement:null,getBoundingClientRect:()=>rect,getAttribute:()=>null,
    closest:()=>null,contains:x=>x===target||x===parent||x===modal,querySelectorAll:()=>[]};
  const parent={nodeType:1,parentElement:modal,getAnimations:()=>animation?[effect]:[]};
  const target={nodeType:1,parentElement:parent,tagName:'BUTTON',disabled,isConnected:true,
    getAttribute:k=>k==='aria-label'?'Envoyer':null, getClientRects:()=>[rect],getBoundingClientRect:()=>rect,
    getRootNode:()=>doc,closest:q=>q.includes('[role=dialog]')?modal:null,matches:()=>false,
    contains:()=>false,scrollIntoView(){},click(){clicks++;}};
  const effect={playState,playbackRate:1,effect:{target:parent,getTiming:()=>({duration,iterations:1,direction:'normal',delay:0}),
    getKeyframes:()=>[{opacity:'0'},{opacity:endOpacity,...(extraKeyframe?{height:'400px'}:{})}]},finish(){finishes++;parentOpacity=endOpacity;}};
  let doc={hidden,visibilityState:hidden?'hidden':'visible',body:{},documentElement:{},
    querySelector:()=>null,querySelectorAll:q=>q==='*'?[target,parent,modal]:q.includes('[role=dialog]')?[modal]:[target],
    elementFromPoint:()=>covered?{}:target};
  doc.defaultView={innerWidth:1000,innerHeight:1000,frameElement:null,
    getComputedStyle:e=>({visibility:'visible',display:'block',opacity:e===parent?parentOpacity:'1'})};
  target.ownerDocument=doc;modal.ownerDocument=doc;
  const result=vm.runInNewContext(semanticClick,{document:doc});
  return {result,finishes,clicks};
}
assert.deepEqual(backgroundPicker(),{result:'Clic effectué',finishes:1,clicks:1});
assert.deepEqual(backgroundPicker({opacity:'1'}),{result:'Clic effectué',finishes:0,clicks:1});
for(const cfg of [{animation:false},{hidden:false},{endOpacity:'0'},{duration:10000},{playState:'paused'},{extraKeyframe:true},{disabled:true}]){
  const state=backgroundPicker(cfg);assert.equal(state.finishes,0,JSON.stringify(cfg));assert.equal(state.clicks,0,JSON.stringify(cfg));
}
const coveredPicker=backgroundPicker({covered:true});assert.equal(coveredPicker.finishes,1);assert.equal(coveredPicker.clicks,0);
console.log('PASS: background opening animation settles only when finite and permitted; hidden, disabled and covered controls stay blocked');

// A coordinate tap in a concealed WebView resolves one accessible HTML control,
// never falls back to another click or treats an unverified outcome as success.
function backgroundPointer({hidden=true,name='Envoyer',covered=false,disabled=false,submit=false,changedViewport=false}={}){
  let clicks=0;const r={left:40,top:40,right:140,bottom:90,width:100,height:50};
  const view={innerWidth:1000,innerHeight:1000,frameElement:null,visualViewport:{width:changedViewport?980:1000,height:1000,offsetLeft:0,offsetTop:0},getComputedStyle:()=>({display:'block',visibility:'visible',opacity:'1'})};
  const doc={hidden,visibilityState:hidden?'hidden':'visible',defaultView:view,querySelectorAll:()=>[],elementFromPoint:()=>covered?{closest:()=>null}:target};
  const target={tagName:'BUTTON',nodeType:1,type:submit?'submit':'button',form:submit?{}:null,disabled,isConnected:true,parentElement:null,ownerDocument:doc,
    getAttribute:k=>k==='aria-label'?name:null,getBoundingClientRect:()=>r,getRootNode:()=>doc,contains:()=>false,
    matches:()=>false,closest:q=>q.startsWith('button,')?target:null,click(){clicks++;}};
  const result=JSON.parse(vm.runInNewContext(fs.readFileSync(root+'/background-tap.js','utf8'),{document:doc,window:view,innerWidth:1000,innerHeight:1000}));
  return {result,clicks};
}
assert.deepEqual(backgroundPointer(),{result:{ok:true,action_sent:true,method:'background_dom_tap'},clicks:1});
for(const cfg of [{hidden:false},{name:'Autre'},{covered:true},{disabled:true},{submit:true},{changedViewport:true}]){
  const state=backgroundPointer(cfg);assert.equal(state.result.action_sent,false,JSON.stringify(cfg));assert.equal(state.clicks,0,JSON.stringify(cfg));
}
console.log('PASS: background semantic tap once; stale, covered, disabled, submit and changed viewport rejected');
