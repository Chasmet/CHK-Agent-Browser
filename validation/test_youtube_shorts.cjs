const assert=require('node:assert/strict');
const fs=require('node:fs');
const runSource=fs.readFileSync('app/src/main/assets/youtube_shorts.js','utf8');
const channel='UC'+'a'.repeat(22), id='A123456789B', title='Néon d’Andromède | La ville après minuit';
const draft='https://studio.youtube.com/channel/'+channel+'/videos/short?d=ud&udvid='+id;
const params={channel_id:channel,video_id:id,title,description:'Ambiance rap.',offset:'+0100',dates:['Dec 5, 2026','December 5, 2026'],times:['18:00','6:00 PM']};
let clicks=0,selected=null;
function elm(txt='',attrs={}){
  return {isConnected:true,innerText:txt,href:attrs.href,value:attrs.value,type:attrs.type,disabled:false,
    getClientRects:()=>[{}],closest:()=>null,getAttribute:k=>attrs[k]??null,focus(){},click(){clicks++}};
}
const short=elm('',{href:'https://youtube.com/shorts/'+id+'?feature=share'});
const scope=(container,map)=>Object.assign(container,{querySelectorAll:s=>map[s]??[]});
const share='ytcp-video-share-dialog tp-yt-paper-dialog';
const finalButton='button[aria-label="Schedule"],button[aria-label="Programmer"]';
function call(mode,map,url=draft,active=null){
  const document=scope({activeElement:active,createRange:()=>({selectNodeContents:e=>selected=e}),
     getSelection:()=>({removeAllRanges(){},addRange(){}}),
     execCommand:(command,_ui,value)=>{selected.innerText=command==='delete'?'':value;return true}},map);
  const fn=new Function('document','location','getComputedStyle','p','mode','return ('+runSource+')(p,mode)');
  return JSON.parse(fn(document,{href:url},()=>({visibility:'visible'}),params,mode));
}
const t=elm('01 - fichier'),d=elm('vieux texte');
const fields={'a#video-link':[short],'#title-textarea [contenteditable=true]':[t],'#description-textarea [contenteditable=true]':[d]};
assert.equal(call('prepare',fields).state,'metadata_ready');assert.equal(t.innerText,title);assert.equal(d.innerText,params.description);
assert.equal(call('verify',fields).verified,true);
assert.equal(call('prepare',fields,draft+'0').verified,false);
assert.equal(call('prepare',fields,draft+'&udvid='+id).verified,false);
assert.equal(call('prepare',{...fields,'a#video-link':[elm('',{href:'https://www.youtube.com/watch?v='+id})]}).verified,false);
assert.equal(call('prepare',{...fields,'#description-textarea [contenteditable=true]':[d,elm()]}).verified,false);
assert.equal(clicks,0);
const stmt=s=>scope(elm('Video scheduled\nYour video will be set to public on December 5, 2026 at '+s+'\n'+title),{'a[href*="/shorts/"]':[short]});
assert.equal(call('receipt',fields).state,'awaiting_receipt');
assert.equal(call('receipt',{[share]:[stmt('6:30\u202fPM')]}).state,'schedule_mismatch');
assert.equal(call('receipt',{[share]:[stmt('6:00\u202fPM')]}).state,'scheduled');
assert.equal(call('receipt',{[share]:[stmt('6:00\u202fPM')]},draft.replace(channel,'UC'+'b'.repeat(22))).verified,false);
assert.equal(call('receipt',{[share]:[stmt('6:00\u202fPM'),stmt('6:00 PM')]}).verified,false);
const submit={
 'a#video-link':[short],
 '#datepicker-trigger ytcp-dropdown-trigger':[elm('Dec 5, 2026')],
 '#textbox input':[elm('',{value:'6:00\u202fPM'})],
 'yt-icon[aria-label^="Default set to local time zone"]':[elm('',{'aria-label':'Default set to local time zone (GMT+0100) '})],
 'ytcp-uploads-review':[scope(elm('Schedule as public\n'+title),{'a#video-link':[short]})],
 'yt-icon[aria-label="Checks complete. No issues found."]':[elm('')],
 [finalButton]:[elm('',{type:'submit'})]
};
assert.equal(call('submit_preflight',submit).state,'ready');assert.equal(clicks,0);
assert.equal(call('submit_click',submit,draft,submit['#textbox input'][0]).state,'unverified_schedule');assert.equal(clicks,0);
assert.equal(call('submit_click',{...submit,'#textbox input':[elm('',{value:'6:30 PM'})]}).state,'unverified_schedule');assert.equal(clicks,0);
assert.equal(call('submit_click',{...submit,[finalButton]:[elm('',{type:'button'})]}).state,'unverified_draft');assert.equal(clicks,0);
assert.equal(call('submit_click',submit).publication_submitted,true);assert.equal(clicks,1);
console.log('YouTube Shorts: 18:30 rejection, exact Shorts identity, read-only receipt and one gated fixture click pass.');
