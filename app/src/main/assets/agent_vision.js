(function(){
  'use strict';
  const started=performance.now(),controls=[],cards=[],scrollables=[],roots=[document],seenRoots=new Set(),seenCards=new Set(),seenNodes=new Set();
  let activeDialog=null;
  function inDialog(el){
    for(let node=el;node;){
      if(activeDialog.contains(node))return true;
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
  function text(el,n){
    const v=el.getAttribute('aria-label')||el.getAttribute('title')||el.getAttribute('placeholder')||el.innerText||'';
    return String(v).replace(/\s+/g,' ').trim().slice(0,n);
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
      for(const dialog of dialogs)if(!activeDialog||!dialog.contains(activeDialog))activeDialog=dialog;
      nodes=activeDialog&&root.contains(activeDialog)?[activeDialog,...activeDialog.querySelectorAll('*')]:root.querySelectorAll('*');
    }catch(e){continue;}
    for(const el of nodes){
      if(seenNodes.has(el))continue;seenNodes.add(el);
      if(++visits>5000){truncated=true;break;}
      if(el.shadowRoot)roots.push(el.shadowRoot);
      if(activeDialog&&!inDialog(el))continue;
      if(el.matches('input[type="password"],input[type="hidden"],input[type="file"]'))continue;
      let r=null;
      const actionable=el.matches('button,a,input,textarea,select,summary,[contenteditable="true"],[role="textbox"],[role="button"],[role="checkbox"],[role="menuitem"],[role="switch"],[role="tab"],[role="radio"],[role="option"],[role="link"],canvas');
      const scannable=el.scrollHeight>el.clientHeight+16&&el.clientHeight>50;
      const candidate=el.matches('article,[role="listitem"],li')||el.matches('button[aria-label="Play"]');
      if(!actionable&&!scannable&&!candidate)continue;
      r=displayed(el);if(!r)continue;
      if(actionable&&controls.length<120){
        controls.push({role:(el.getAttribute('role')||el.tagName.toLowerCase()),label:text(el,160),
          value:el.matches('input,textarea,select')?String(el.value||'').slice(0,120):'',
          enabled:!el.disabled&&!el.closest('[aria-disabled="true"],[aria-busy="true"]')&&!el.matches(':disabled')&&getComputedStyle(el).pointerEvents!=='none',
          bounds:bounds(r)});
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
  return JSON.stringify({
    text:((activeDialog||document.body)?(activeDialog||document.body).innerText:'').slice(0,4000),
    observation_scope:activeDialog?'dialog':'document',
    controls,cards,scrollables,controls_truncated:truncated||controls.length===120,
    cards_truncated:cards.length===32,css_width:vw,css_height:vh,viewport_x:vx,viewport_y:vy,
    scroll_x:scrollX,scroll_y:scrollY,url:location.href,
    observed_duration_ms:Math.round(performance.now()-started)
  });
})()
