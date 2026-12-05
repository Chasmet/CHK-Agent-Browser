(function(p,mode){
  'use strict';
  const compact=s=>String(s??'').replace(/[\u00a0\u202f]/g,' ').replace(/\s+/g,' ').trim();
  const normalized=s=>String(s??'').replace(/\r\n?/g,'\n').replace(/[\u200b-\u200d\ufeff]/g,'').trim();
  const report=(state,extra={})=>JSON.stringify({state,verified:false,publication_submitted:false,retry_command:false,...extra});
  const visible=e=>e&&e.isConnected&&e.getClientRects().length>0&&!e.closest('[hidden],[inert],[aria-hidden=true]')&&getComputedStyle(e).visibility==='visible';
  const one=(root,sel)=>{const a=[...root.querySelectorAll(sel)].filter(visible);return a.length===1?a[0]:null};
  const text=e=>compact(e?.innerText??e?.textContent);
  const short=a=>{try{const u=new URL(a?.href);return u.protocol==='https:'&&['youtube.com','www.youtube.com'].includes(u.hostname)&&!u.username&&!u.password&&!u.port&&u.pathname==='/shorts/'+p.video_id}catch(_){return false}};
  const here=()=>{const u=new URL(location.href);return u.origin==='https://studio.youtube.com'&&u.pathname==='/channel/'+p.channel_id+'/videos/short'
      &&u.searchParams.getAll('udvid').length===1&&u.searchParams.get('udvid')===p.video_id};
  const receiptPage=()=>{const u=new URL(location.href);return u.origin==='https://studio.youtube.com'
      &&[('/channel/'+p.channel_id),('/channel/'+p.channel_id+'/videos/short')].includes(u.pathname)
      &&(!u.searchParams.has('udvid')||u.searchParams.getAll('udvid').length===1&&u.searchParams.get('udvid')===p.video_id)};
  const link=()=>short(one(document,'a#video-link'));
  const meta=()=>{
    if(!here()||!link())return null;
    const title=one(document,'#title-textarea [contenteditable=true]');
    const caption=one(document,'#description-textarea [contenteditable=true]');
    if(!title||!caption||title===caption)return null;
    return {title,caption};
  };
  const same=(e,v)=>normalized(e.innerText??e.textContent)===v;
  const set=(e,v)=>{
    if(same(e,v))return true;
    e.focus();
    const range=document.createRange(),selection=document.getSelection();
    range.selectNodeContents(e);selection.removeAllRanges();selection.addRange(range);
    return document.execCommand(v?'insertText':'delete',false,v);
  };
  const dateNorm=s=>compact(s).toLowerCase().replace(/\./g,'');
  const matchesDate=s=>p.dates.some(d=>dateNorm(d)===dateNorm(s));
  const matchesTime=s=>p.times.some(t=>compact(t).toLowerCase()===compact(s).toLowerCase());
  const clock=()=>{
    const date=one(document,'#datepicker-trigger ytcp-dropdown-trigger');
    const time=one(document,'#textbox input');
    const zone=one(document,'yt-icon[aria-label^="Default set to local time zone"]');
    return date&&time&&zone&&time!==document.activeElement&&matchesDate(text(date))&&matchesTime(time.value)
       &&compact(zone.getAttribute('aria-label'))==='Default set to local time zone (GMT'+p.offset+')';
  };
  try{
    if(mode==='receipt'){
      if(!receiptPage())return report('unverified_page');
      const dialog=one(document,'ytcp-video-share-dialog tp-yt-paper-dialog');
      if(!dialog||!short(one(dialog,'a[href*="/shorts/"]')))return report('awaiting_receipt');
      const lines=String(dialog.innerText??'').split(/\r?\n/).map(compact);
      if(!lines.some(s=>s==='Video scheduled'||s==='Vidéo programmée')||!lines.includes(p.title))return report('awaiting_receipt');
      const evidence=lines.filter(s=>/^(?:Your video will be set to public on |Votre vidéo sera rendue publique le )/.test(s));
      if(evidence.length!==1)return report('awaiting_receipt');
      const value=evidence[0].match(/^(?:Your video will be set to public on (.+) at (.+)|Votre vidéo sera rendue publique le (.+) à (.+))\.?$/);
      if(!value)return report('awaiting_receipt');
      const date=value[1]??value[3],time=(value[2]??value[4]).replace(/\.$/,'');
      return report(matchesDate(date)&&matchesTime(time)?'scheduled':'schedule_mismatch',
          {verified:matchesDate(date)&&matchesTime(time),observed_date:date,observed_time:time});
    }
    if(mode==='submit_preflight'||mode==='submit_click'){
      if(!here()||!link()||!clock())return report('unverified_schedule');
      const panel=one(document,'ytcp-uploads-review');
      const action=one(document,'button[aria-label="Schedule"],button[aria-label="Programmer"]');
      const linkBox=panel&&short(one(panel,'a#video-link'));
      const exactTitle=panel&&String(panel.innerText??'').split(/\r?\n/).map(compact).includes(p.title);
      const review=text(panel);
      const checks=one(document,'yt-icon[aria-label="Checks complete. No issues found."]');
      if(!panel||!linkBox||!exactTitle||!checks||!/\bSchedule as public\b/.test(review)||!action||action.type!=='submit'
          ||action.disabled||action.getAttribute('aria-disabled')==='true'||one(document,'ytcp-video-share-dialog tp-yt-paper-dialog'))return report('unverified_draft');
      if(mode==='submit_click')action.click();
      return report(mode==='submit_click'?'click_sent':'ready',{publication_submitted:mode==='submit_click'});
    }
    const fields=meta();
    if(!fields)return report('unverified_draft');
    if(mode==='prepare'&&(!set(fields.title,p.title)||!set(fields.caption,p.description)))return report('write_uncertain');
    const verified=same(fields.title,p.title)&&same(fields.caption,p.description);
    return report(verified?'metadata_ready':'metadata_not_verified',{verified});
  }catch(_){return report('unverified_page');}
})
