(function(){
  'use strict';
  const started=performance.now(),controls=[],cards=[],scrollables=[],roots=[document],seenRoots=new Set(),seenCards=new Set(),seenNodes=new Set();
  let activeDialog=null;
  const popups=new Set();
  function inDialog(el){
    for(let node=el;node;){
      if(activeDialog.contains(node))return true;
      for(const menu of popups)if(menu.contains(node))return true;
      const root=node.getRootNode();node=root&&root.host;
    }
    return false;
  }
  let visits=0,truncated=false;
  // DOM rectangles use layout CSS pixels. A zoomed viewport can show only a
  // slice of that layout, including in desktop mode on a phone.
  const vv=typeof visualViewport!=='undefined'&&visualViewport;
  const useViewport=vv&&vv.width>0&&vv.height>0;
  const vx=useViewport?vv.offsetLeft||0:0,vy=useViewport?vv.offsetTop||0:0;
  const vw=useViewport?vv.width:innerWidth,vh=useViewport?vv.height:innerHeight;
  function bounds(r){
    const x=Math.max(0,r.left-vx),y=Math.max(0,r.top-vy);
    return {x,y,width:Math.max(0,Math.min(vw,r.right-vx)-x),height:Math.max(0,Math.min(vh,r.bottom-vy)-y)};
  }
  function displayed(el){
    const r=el.getBoundingClientRect();
    if(r.width<=0||r.height<=0||r.right<=vx||r.bottom<=vy||r.left>=vx+vw||r.top>=vy+vh)return null;
    const s=getComputedStyle(el);
    return s.display==='none'||s.visibility==='hidden'||s.opacity==='0'||el.closest('[aria-hidden="true"],[inert]')?null:r;
  }
  // The target may be hit-testable while an ancestor is fully transparent.
  // Match BrowserScripts.hiddenReason; report the blocked control rather than
  // advertising it as clickable or changing any site-owned style during a read.
  function ancestorVisibility(el){
    for(let p=el.parentElement||(el.getRootNode&&el.getRootNode().host);p&&p.nodeType===1;p=p.parentElement||(p.getRootNode&&p.getRootNode().host)){
      const s=getComputedStyle(p);
      if(s.visibility==='hidden'||s.visibility==='collapse')return 'ancestor_visibility';
      if(s.display==='none')return 'ancestor_display_none';
      if(s.opacity==='0')return 'ancestor_opacity_zero';
    }
    return '';
  }
  function text(el,n){
    const v=el.getAttribute('aria-label')||el.getAttribute('title')||el.getAttribute('placeholder')||el.innerText||'';
    return String(v).replace(/\s+/g,' ').trim().slice(0,n);
  }
  // An expanded picker can render its options under body, outside its dialog.
  // Follow only unambiguous, explicit links from displayed controls in that dialog.
  function linkedPopups(dialog,root){
    if(typeof CSS==='undefined'||!CSS.escape)return;
    for(const trigger of Array.from(dialog.querySelectorAll('[aria-controls],[aria-owns]')).slice(0,64)){
      if(trigger.getAttribute('aria-expanded')==='false'||!displayed(trigger))continue;
      const ids=(trigger.getAttribute('aria-controls')||'')+' '+(trigger.getAttribute('aria-owns')||'');
      for(const id of ids.trim().split(/\s+/).slice(0,8)){
        if(!id||id.length>240||popups.size>=8)continue;
        const matches=root.querySelectorAll('#'+CSS.escape(id));
        if(matches.length!==1)continue;
        const menu=matches[0];
        if(dialog.contains(menu)||menu.contains(dialog)||!displayed(menu))continue;
        if(menu.matches('[role="listbox"],[role="menu"],[role="grid"],[role="tree"]')||
            (trigger.getAttribute('aria-expanded')==='true'&&menu.querySelector('[role="option"],[role="menuitem"],[role="gridcell"]')))popups.add(menu);
      }
    }
  }
  function centerBlocked(el,box){
    if(typeof document.elementFromPoint!=='function')return undefined;
    const x=vx+box.x+box.width/2,y=vy+box.y+box.height/2;
    let hit=document.elementFromPoint(x,y);
    for(let depth=0;hit&&depth<12;depth++){
      if(hit===el||el.contains(hit))return false;
      if(!hit.shadowRoot||!hit.shadowRoot.elementFromPoint)break;
      const next=hit.shadowRoot.elementFromPoint(x,y);
      if(next===hit)break;
      hit=next;
    }
    return true;
  }
  // Only an isolated, unambiguous, off-screen progress percentage is eligible
  // for a second tap fingerprint. Keep the original text for reads and checks.
  function progressText(scope,raw){
    if(!scope||!scope.querySelectorAll||raw.length>4000||popups.size||truncated||controls.length>=120)return;
    const bars=scope.querySelectorAll('[role="progressbar"],progress');
    if(bars.length!==1)return;
    const bar=bars[0],value=String(bar.innerText||'').trim();
    if(!/^(?:[1-9]?\d)(?:[.,]\d+)?[ \u00a0]*%$/.test(value)||
       bar.closest('button,a,input,select,textarea,[contenteditable=true],[tabindex],[aria-hidden=true],[inert]')||
       bar.querySelector('button,a,input,textarea,select,[tabindex],[contenteditable=true]'))return;
    const r=bar.getBoundingClientRect(),s=getComputedStyle(bar);
    if(!(r.width>0&&r.height>0)||s.visibility!=='visible'||s.opacity==='0'||
       !(r.bottom<=vy||r.right<=vx||r.top>=vy+vh||r.left>=vx+vw))return;
    const start=raw.indexOf(value),end=start+value.length;
    if(start<0||raw.lastIndexOf(value)!==start||(start&&raw[start-1]!=='\n')||
       (end<raw.length&&raw[end]!=='\n'))return;
    return [raw.slice(0,start),raw.slice(end)];
  }
  function card(el){
    let chosen=el;
    for(let n=0;n<4&&chosen;n++,chosen=chosen.parentElement){
      if(seenCards.has(chosen))continue;
      const label=text(chosen,170);
      if(label.length<3||label.length>160||!displayed(chosen))continue;
      if(chosen.querySelector('button[aria-label="Play"],img,[role=img]')||chosen.matches('article,[role=listitem],li')){
        seenCards.add(chosen);
        cards.push({label,bounds:bounds(chosen.getBoundingClientRect()),role:'card'});
        break;
      }
    }
  }
  while(roots.length&&visits<5000){
    const root=roots.shift();
    if(seenRoots.has(root))continue;seenRoots.add(root);
    let nodes;
    try{
      // Portalled dialogs often occur after thousands of library controls.
      // Read them before the bounded background scan, and expose their text.
      const dialogs=Array.from(root.querySelectorAll('[role="dialog"],[aria-modal="true"],dialog[open]')).filter(displayed);
      for(const dialog of dialogs)if(!activeDialog||!dialog.contains(activeDialog)){
        activeDialog=dialog;popups.clear();
      }
      if(activeDialog&&root.contains(activeDialog)){
        linkedPopups(activeDialog,root);
        nodes=[activeDialog];
        for(const menu of popups)nodes=nodes.concat(menu,Array.from(menu.querySelectorAll('*')).slice(0,5000));
        nodes=nodes.concat(Array.from(activeDialog.querySelectorAll('*')).slice(0,5001));
      }else nodes=root.querySelectorAll('*');
    }catch(e){continue;}
    for(const el of nodes){
      if(seenNodes.has(el))continue;seenNodes.add(el);
      if(++visits>5000){truncated=true;break;}
      if(el.shadowRoot)roots.push(el.shadowRoot);
      if(activeDialog&&!inDialog(el))continue;
      if(el.matches('input[type="password"],input[type="hidden"],input[type="file"]'))continue;
      let r=null;
      const actionable=el.matches('button,a,input,textarea,select,summary,[contenteditable="true"],[role="textbox"],[role="button"],[role="checkbox"],[role="menuitem"],[role="switch"],[role="tab"],[role="radio"],[role="option"],[role="link"],[role="combobox"],[role="spinbutton"],[role="gridcell"],canvas');
      const scannable=el.scrollHeight>el.clientHeight+16&&el.clientHeight>50;
      const candidate=el.matches('article,[role="listitem"],li')||el.matches('button[aria-label="Play"]');
      if(!actionable&&!scannable&&!candidate)continue;
      r=displayed(el);if(!r)continue;
      if(actionable&&controls.length<120){
        const box=bounds(r),obstructed=centerBlocked(el,box),visibilityIssue=ancestorVisibility(el);
        const row={role:(el.getAttribute('role')||el.tagName.toLowerCase()),label:text(el,160),
          value:el.matches('input,textarea,select')?String(el.value||'').slice(0,120):'',
          enabled:!visibilityIssue&&!obstructed&&!el.disabled&&!el.closest('[aria-disabled="true"],[aria-busy="true"]')&&!el.matches(':disabled')&&getComputedStyle(el).pointerEvents!=='none',
          obstructed,bounds:box};
        if(visibilityIssue)row.visibility_issue=visibilityIssue;
        const checked=el.getAttribute('aria-checked');
        if(el.type==='checkbox'||el.type==='radio')row.checked=el.indeterminate?'mixed':!!el.checked;
        else if(checked!==null)row.checked=checked==='mixed'?'mixed':checked==='true';
        for(const state of ['expanded','selected','pressed']){
          const v=el.getAttribute('aria-'+state);
          if(v!==null)row[state]=v==='mixed'?'mixed':v==='true';
        }
        controls.push(row);
      }
      if(scannable&&scrollables.length<16){
        const style=getComputedStyle(el);
        if(['auto','scroll','overlay'].includes(style.overflowY)||el.hasAttribute('data-scroll-container')){
          scrollables.push({role:el.getAttribute('role')||el.tagName.toLowerCase(),
            label:text(el,80),bounds:bounds(r),top:el.scrollTop,
            max_top:Math.max(0,el.scrollHeight-el.clientHeight),visible_height:el.clientHeight});
        }
      }
      if(candidate&&cards.length<32)card(el);
    }
  }
  const scope=activeDialog||document.body;
  const raw=[scope,...popups].filter(Boolean).map(e=>e.innerText||'').join('\n');
  return JSON.stringify({
    text:raw.slice(0,4000),progress_text:progressText(scope,raw),
    observation_scope:activeDialog?'dialog':'document',
    controls,cards,scrollables,controls_truncated:truncated||controls.length===120,
    cards_truncated:cards.length===32,css_width:vw,css_height:vh,client_width:document.documentElement?document.documentElement.clientWidth:0,viewport_x:vx,viewport_y:vy,
    scroll_x:scrollX,scroll_y:scrollY,url:location.href,
    observed_duration_ms:Math.round(performance.now()-started)
  });
})()
