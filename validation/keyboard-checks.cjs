const fs=require('node:fs'),vm=require('node:vm'),assert=require('node:assert/strict');
const source=fs.readFileSync(process.env.CHK_KEYBOARD_SOURCE||'app/src/main/assets/agent_keyboard.js','utf8');
function editorFixture({unsupported=false,reject=false,paragraphs=false}={}){
  const events=[],calls=[],editor={nodeType:1,tagName:'DIV',isConnected:true,isContentEditable:true,
    textContent:'ancien #tag',innerText:'ancien #tag',disabled:false,readOnly:false,
    getClientRects:()=>[{}],getAttribute:k=>k==='aria-label'?'Légende':null,
    focus(){doc.activeElement=this;},scrollIntoView(){},
    addEventListener(type,fn){this.listener=fn;},removeEventListener(){this.listener=null;},
    dispatchEvent(e){events.push(e.type+(e.isTrusted?':native':':synthetic'));
      // Reactive hashtag editors may consume a synthetic beforeinput themselves.
      if(e.type==='beforeinput'&&!e.isTrusted){this.textContent+=e.data||'';this.innerText=this.textContent;}
      if(e.type==='input'&&this.listener)this.listener(e);return true;},
    contains:()=>true};
  let range={selectNodeContents(){},setStart(node,i){this.startContainer=node;this.startOffset=i;},
    setEnd(node,i){this.endContainer=node;this.endOffset=i;}};
  const selection={rangeCount:0,removeAllRanges(){this.rangeCount=0;},addRange(r){range=r;this.rangeCount=1;},getRangeAt:()=>range};
  const doc={activeElement:null,defaultView:null,querySelectorAll:()=>[editor],querySelector:()=>editor,
    createRange:()=>({...range}),getSelection:()=>selection,
    createTreeWalker(){let used=false;return {nextNode(){if(used)return null;used=true;return {length:editor.textContent.length};}};},
    execCommand(command,unused,text){calls.push(command);if(unsupported)return false;
      if(reject)return true;
      editor.textContent=command==='delete'?'':text;editor.innerText=editor.textContent;
      if(paragraphs){
        editor.childNodes=editor.textContent.split('\n').map(line=>element('P',line?txt(line):element('BR')));
        editor.innerText=editor.textContent.replace(/\n/g,'\n\n');
        editor.textContent=editor.textContent.replace(/\n/g,'');
      }
      editor.dispatchEvent({type:'input',isTrusted:true});return true;}};
  class Event {constructor(type,options={}){this.type=type;Object.assign(this,options);this.isTrusted=false;}}
  doc.defaultView={Event,InputEvent:Event};editor.ownerDocument=doc;
  const context={window:{},document:doc,location:{href:'https://fixture.example/',hostname:'fixture.example'},Event,TextEncoder};
  vm.runInNewContext(source,context);
  const run=p=>JSON.parse(context.window.__chkAgentKeyboard.run(p));
  const inspected=run({operation:'inspect'}),control=inspected.controls[0];
  const input=(operation,text)=>run({operation,selector:control.selector,expected_context:inspected.context,text});
  return {input,run,editor,events,calls,context:inspected.context,
    select:(start,end)=>run({operation:'select',selector:control.selector,expected_context:inspected.context,start,end}),
    inspect:()=>run({operation:'inspect'}).controls[0],range:()=>range,
    verify:r=>run({operation:'verify',expected_context:inspected.context,receipt:r.receipt})};
}
let f=editorFixture(),result=f.input('replace','CHK #Brume');
assert.equal(result.ok,true,JSON.stringify(result));assert.equal(f.editor.textContent,'CHK #Brume');
assert.deepEqual(f.events,['input:native']);assert.deepEqual(f.calls,['insertText']);
assert.equal(f.run({operation:'verify',expected_context:f.context,receipt:result.receipt}).ok,true);
result=f.input('clear');assert.equal(result.ok,true,JSON.stringify(result));assert.equal(f.editor.textContent,'');
assert.deepEqual(f.calls,['insertText','delete']);assert.deepEqual(f.events,['input:native','input:native']);
f=editorFixture({unsupported:true});result=f.input('replace','nouveau');assert.equal(result.ok,false);assert.equal(f.editor.textContent,'ancien #tag');assert.deepEqual(f.events,[]);
f=editorFixture({reject:true});result=f.input('replace','nouveau');assert.equal(result.ok,false);assert.equal(f.editor.textContent,'ancien #tag');assert.deepEqual(f.events,[]);
console.log('PASS: one editor transaction, entity replacement/clear, native input only, no forced DOM fallback, rejection and delayed verification');

const txt=nodeValue=>({nodeType:3,nodeValue});
const element=(tagName,...childNodes)=>({nodeType:1,tagName,childNodes});
assert.equal(f.verify(result).ok,false,'Permanent rejection must fail the delayed read');
assert.deepEqual(f.calls,['insertText']);
f=editorFixture({reject:true});result=f.input('replace','rendu différé');
assert.equal(result.ok,false);assert.ok(result.receipt);
f.editor.childNodes=[element('P',txt('rendu différé'))];
assert.equal(f.verify(result).ok,true);assert.deepEqual(f.calls,['insertText']);
assert.equal(f.verify(result).ok,false,'A receipt cannot be used twice');
f=editorFixture({paragraphs:true});
const line1='Été 👩‍💻 #Test ✨', caption=line1+'\nLigne 2';
result=f.input('replace',caption.replace('\n','\r\n'));
assert.equal(result.ok,true,JSON.stringify(result));assert.equal(f.verify(result).ok,true);
assert.equal(f.inspect().value,caption);assert.equal(f.inspect().length,Array.from(caption).length);
assert.equal(f.inspect().selection_end,Array.from(caption).length);
const start2=Array.from(line1).length+1;
assert.equal(f.select(start2,start2+5).ok,true);assert.equal(f.range().startContainer,f.editor.childNodes[1].childNodes[0]);
assert.equal(f.range().startOffset,0);assert.equal(f.range().endOffset,5);
assert.equal(f.inspect().selection_start,start2);assert.equal(f.inspect().selection_end,start2+5);
assert.equal(f.verify(f.input('replace',caption)).ok,true);
assert.deepEqual(f.calls,['insertText'],'Replacing identical text must not trigger another editor transaction');
assert.deepEqual(f.events,['input:native']);
result=f.input('replace','A\n\nB');
assert.equal(f.inspect().value,'A\n\nB');assert.equal(f.verify(result).ok,true);
assert.equal(f.select(2,2).ok,true);assert.equal(f.range().startContainer,f.editor.childNodes[1]);
assert.equal(f.inspect().selection_start,2);
result=f.input('replace','AB');
f.editor.childNodes=[element('P',txt('A')),element('P',txt('B'))];
assert.equal(f.editor.textContent,'AB');assert.equal(f.verify(result).ok,false,'Equal textContent must not mask a paragraph break');
f.editor.childNodes=[element('DIV',txt('A'),element('B',txt('B')),element('BR'),txt('C')),element('DIV',element('BR'))];
assert.equal(f.inspect().value,'AB\nC\n');
assert.equal(f.select(3,3).ok,true);assert.equal(f.range().startContainer.nodeValue,'C');
assert.equal(f.inspect().selection_start,3);
f.editor.childNodes=[element('P',element('SPAN',txt('A'),element('BR')),element('B',txt('B')))];
assert.equal(f.inspect().value,'A\nB');
f=editorFixture();f.editor.focus=()=>{f.editor.isConnected=false;};
assert.equal(f.input('replace','discard').ok,false);assert.equal(f.calls.length,0);
console.log('PASS: rich paragraphs, blank lines, Unicode caret, native breaks, delayed render, no duplicate write or false match');
