package com.chk.agentbrowser;

/** Browser scripts shared by visible and background WebViews. Arguments are JSON-quoted literals. */
public final class BrowserScripts {
    private BrowserScripts() {}

    private static String finder() {
        return "function roots(){if(roots.cached)return roots.cached;var out=[document],seen=[];function scan(root){if(!root||seen.indexOf(root)>=0)return;seen.push(root);"
            +"var all=[];try{all=Array.from(root.querySelectorAll('*'));}catch(e){}"
            +"all.forEach(function(el){try{if(el.shadowRoot){out.push(el.shadowRoot);scan(el.shadowRoot);}}catch(e){}"
            +"if((el.tagName||'').toLowerCase()==='iframe'){try{var d=el.contentDocument;if(d){out.push(d);scan(d);}}catch(e){}}});}"
            +"scan(document);roots.cached=out;return out;}"
            +"function choiceLabel(el){var role=el.getAttribute('role')||'',type=(el.type||'').toLowerCase();"
            +"if(type!=='checkbox'&&type!=='radio'&&role!=='radio'&&role!=='checkbox'&&role!=='switch')return '';"
            +"function labelText(node){return String(node.innerText||node.textContent||'').trim();}"
            +"var refs=(el.getAttribute('aria-labelledby')||'').trim();"
            +"if(refs){var root=el.getRootNode(),names=[];for(var id of refs.split(/\\s+/)){var matches=root.querySelectorAll('#'+CSS.escape(id));if(matches.length!==1)return '';names.push(labelText(matches[0]));}var joined=names.join(' ').trim();if(joined)return joined;}"
            +"return el.getAttribute('aria-label')||Array.from(el.labels||[]).map(labelText).join(' ').trim();}"
            +"function deepFind(sel){if(sel.indexOf('label:')===0){var rs=roots(),label=sel.slice(6).trim().replace(/\\s+/g,' '),hits=[];"
            +"rs.forEach(function(root){Array.from(root.querySelectorAll('button,a,input,textarea,select,[role=button],[role=checkbox],[role=radio],[role=switch],[role=menuitem],[role=option],[role=tab],[contenteditable=true],[contenteditable=\"\"],[contenteditable=plaintext-only]')).forEach(function(e){"
            +"var name=(choiceLabel(e)||e.getAttribute('aria-label')||e.getAttribute('title')||e.getAttribute('placeholder')||e.innerText||'').trim().replace(/\\s+/g,' ');"
            +"if(name===label&&e.getClientRects().length&&hits.indexOf(e)<0)hits.push(e);});});"
            +"if(hits.length>1){var visible=hits.filter(function(e){try{var r=e.getBoundingClientRect(),w=e.ownerDocument.defaultView||window,s=w.getComputedStyle(e);return r.width>0&&r.height>0&&r.bottom>0&&r.right>0&&r.top<w.innerHeight&&r.left<w.innerWidth&&s.visibility!=='hidden'&&s.display!=='none';}catch(x){return false;}});if(visible.length===1)return visible[0];var modal=visible.filter(function(e){return !!(e.closest&&e.closest('[role=dialog],[aria-modal=true],dialog[open]'));});if(modal.length===1)return modal[0];throw Error('Libellé ambigu : '+label+' ('+hits.length+' éléments), utiliser un sélecteur CSS explicite');}return hits.length===1?hits[0]:null;}"
            +"try{var direct=document.querySelector(sel);if(direct)return direct;}catch(x){return null;}"
            +"var rs=roots();for(var i=1;i<rs.length;i++){try{var e=rs[i].querySelector(sel);if(e)return e;}catch(x){}}return null;}"
            +"function selectorFor(el){var parts=[],n=el;function unique(s){var count=0;roots().forEach(function(r){try{count+=r.querySelectorAll(s).length;}catch(e){}});return count===1&&deepFind(s)===n;}"
            +"var t=(el.type||'').toLowerCase();if((t==='radio'||t==='checkbox')&&el.name&&el.value){var stable='input[type='+JSON.stringify(t)+'][name='+JSON.stringify(el.name)+'][value='+JSON.stringify(el.value)+']';if(unique(stable))return stable;}"
            +"var tag=(el.tagName||'').toLowerCase();for(var attr of ['aria-label','data-testid','placeholder','name']){var v=el.getAttribute&&el.getAttribute(attr);if(v&&v.length<=180){var short=tag+'['+attr+'='+JSON.stringify(v)+']';if(unique(short))return short;}}"
            +"while(n&&n.nodeType===1&&parts.length<9){if(n.id&&typeof CSS!=='undefined'&&CSS.escape){var anchor='#'+CSS.escape(n.id);if(unique(anchor)){parts.unshift(anchor);var found=parts.join('>');return deepFind(found)===el?found:'';}}"
            +"var idx=1,sib=n.previousElementSibling;while(sib){if(sib.tagName===n.tagName)idx++;sib=sib.previousElementSibling;}parts.unshift(n.tagName.toLowerCase()+':nth-of-type('+idx+')');n=n.parentElement;}"
            +"var sel=parts.join('>');return deepFind(sel)===el?sel:'';}"
            +"function activeScope(){if(activeScope.checked)return activeScope.cached;activeScope.checked=true;var selected=null;roots().forEach(function(root){var list=[];try{list=Array.from(root.querySelectorAll('[role=dialog],[aria-modal=true],dialog[open]'));}catch(e){}list.forEach(function(e){try{var r=e.getBoundingClientRect(),w=e.ownerDocument.defaultView,st=w.getComputedStyle(e);if(r.width>0&&r.height>0&&r.right>0&&r.bottom>0&&r.left<w.innerWidth&&r.top<w.innerHeight&&st.display!=='none'&&st.visibility!=='hidden'&&e.getAttribute('aria-hidden')!=='true'&&!(e.closest&&e.closest('[inert]'))){if(!selected||!e.contains(selected))selected=e;}}catch(ignore){}});});activeScope.cached=selected;return selected;}function scopeRank(e){var scope=activeScope();return scope&&inScope(e)?1000:0;}function observationText(limit){var scope=activeScope();return String((scope||document.body||{}).innerText||'').slice(0,limit);}function controlRank(e){var tag=(e.tagName||'').toLowerCase();return scopeRank(e)+(tag==='input'||tag==='textarea'||tag==='select'||e.isContentEditable?100:0);}function inScope(e){var scope=activeScope();if(!scope)return true;for(var node=e;node;){if(scope.contains(node))return true;var root=node.getRootNode?node.getRootNode():null;node=root&&root.host;}try{if(!scope.querySelectorAll||typeof CSS==='undefined'||!CSS.escape)return false;var doc=scope.getRootNode(),links=Array.from(scope.querySelectorAll('[aria-controls],[aria-owns]')).slice(0,64);for(var trigger of links){if(trigger.getAttribute('aria-expanded')==='false'||trigger.closest('[aria-hidden=true],[inert]'))continue;var ids=((trigger.getAttribute('aria-controls')||'')+' '+(trigger.getAttribute('aria-owns')||'')).trim().split(/\\s+/).slice(0,8);for(var id of ids){if(!id||id.length>240)continue;var matches=doc.querySelectorAll('#'+CSS.escape(id));if(matches.length!==1)continue;var menu=matches[0];if(menu===scope||menu.contains(scope)||menu.closest('[aria-hidden=true],[inert]'))continue;if((menu.matches('[role=listbox],[role=menu],[role=grid],[role=tree]')||(trigger.getAttribute('aria-expanded')==='true'&&menu.querySelector('[role=option],[role=menuitem],[role=gridcell]')))&&menu.contains(e))return true;}}}catch(ignore){}return false;} ";
    }

    static String finderForUpload(){return finder();}

    private static String highlight(){return "function mark(el){try{if(document.hidden||document.visibilityState!=='visible')return;var r=el.getBoundingClientRect(),dot=document.createElement('div');dot.setAttribute('data-chk-pointer','true');dot.style.cssText='position:fixed;pointer-events:none!important;z-index:2147483647;border:3px solid #21d4c6;border-radius:50%;width:34px;height:34px;box-shadow:0 0 0 7px #21d4c633;';dot.style.left=(Math.max(20,Math.min(innerWidth-20,r.left+r.width/2))-17)+'px';dot.style.top=(Math.max(20,Math.min(innerHeight-20,r.top+r.height/2))-17)+'px';document.documentElement.appendChild(dot);setTimeout(function(){dot.remove();},900);}catch(ignore){}}";}

    private static String hitTesting(){
        return "function hiddenReason(el){"
            +"if(!el||el.isConnected===false)return 'detached';"
            +"if(!el.getBoundingClientRect)return '';"
            +"var r=el.getBoundingClientRect(),w=el.ownerDocument.defaultView;"
            +"if(r.width<=0||r.height<=0)return 'empty_bounds';"
            +"for(var p=el;p&&p.nodeType===1;p=p.parentElement||(p.getRootNode&&p.getRootNode().host)){"
            +"var s=w.getComputedStyle(p),where=p===el?'target_':'ancestor_';"
            +"if(s.visibility==='hidden'||s.visibility==='collapse')return where+'visibility';"
            +"if(s.display==='none')return where+'display_none';if(s.opacity==='0')return where+'opacity_zero';}"
            +"return '';}function shown(el){return hiddenReason(el)==='';}"
            +"function unobstructed(el,x,y){"
            +"var doc=el.ownerDocument;if(!doc||!doc.elementFromPoint)return true;"
            +"for(;;){"
            +"var root=el.getRootNode?el.getRootNode():doc;"
            +"var over=(root.elementFromPoint?root:doc).elementFromPoint(x,y);"
            +"if(!over||!(over===el||el.contains(over)))return false;"
            // Visibility inside a shadow root alone is insufficient if an outer overlay covers its host.
            +"while(root&&root.host){var host=root.host;root=host.getRootNode();"
            +"if(!root.elementFromPoint||root.elementFromPoint(x,y)!==host)return false;}"
            +"var frame=doc.defaultView.frameElement;if(!frame)return true;"
            +"var box=frame.getBoundingClientRect();x+=box.left+frame.clientLeft;y+=box.top+frame.clientTop;"
            +"el=frame;doc=frame.ownerDocument;}}"
            // Match the visual CSS viewport used by agent_vision.js, including pinch/pan offsets.
            +"function visibleBox(el){var w=el.ownerDocument.defaultView,r=el.getBoundingClientRect(),v=w.visualViewport;"
            +"var zoomed=v&&v.width>0&&v.height>0,x=zoomed?v.offsetLeft||0:0,y=zoomed?v.offsetTop||0:0;"
            +"var l=Math.max(x,r.left),t=Math.max(y,r.top),"
            +"right=Math.min(r.left+r.width,x+(zoomed?v.width:w.innerWidth)),"
            +"bottom=Math.min(r.top+r.height,y+(zoomed?v.height:w.innerHeight));"
            +"return right>l&&bottom>t?{left:l,top:t,width:right-l,height:bottom-t}:null;}"
            +"function accessible(el,allowScroll){"
            +"if(!shown(el))return false;"
            +"if(!el.getBoundingClientRect)return true;"
            +"var b=visibleBox(el);if(!b)return allowScroll;"
            // A sticky toolbar can hide the centre without covering the whole target.
            // Accept only an actual hit on this element or its own child; never dismiss overlays.
            +"for(var p of [[.5,.5],[.5,.2],[.5,.8],[.2,.5],[.8,.5],[.2,.2],[.8,.2],[.2,.8],[.8,.8]])"
            +"if(unobstructed(el,b.left+p[0]*b.width,b.top+p[1]*b.height))return true;return false;}";
    }

    private static String clickChecks(){
        return finder()+hitTesting()
            +"function disabled(el){return el.disabled||(el.matches&&el.matches(':disabled'))"
            +"||el.getAttribute('aria-disabled')==='true'||el.getAttribute('aria-busy')==='true'"
            +"||(el.closest&&el.closest('[inert],[aria-disabled=true],[aria-hidden=true]'));}"
            // Hidden WebViews can suspend a finite opening transition at opacity=0.
            // Only settle a site-declared opening animation of the inspected control's
            // modal/menu ancestor. Never modify styles, remove overlays, or reveal an
            // intentionally hidden element. Recheck the real DOM before dispatch.
            +"function settleOpening(el){try{var d=el.ownerDocument;if(!d||!d.hidden||!el.closest||disabled(el)||!inScope(el))return 0;"
            +"if(!el.closest('[role=dialog],[aria-modal=true],dialog[open],[role=listbox],[role=menu],[role=grid]'))return 0;"
            +"if(!/opacity_zero$/.test(hiddenReason(el)))return 0;var w=d.defaultView,finished=0;"
            +"for(var p=el,depth=0;p&&p!==d.body&&p!==d.documentElement&&depth++<12;p=p.parentElement||(p.getRootNode&&p.getRootNode().host)){"
            +"if(w.getComputedStyle(p).opacity!=='0'||typeof p.getAnimations!=='function')continue;"
            +"for(var a of p.getAnimations()){if(finished>=4)break;var e=a.effect;if(!e||e.target!==p||typeof e.getKeyframes!=='function'||typeof e.getTiming!=='function'||typeof a.finish!=='function')continue;"
            +"var t=e.getTiming(),k=e.getKeyframes();if(a.playState!=='running'||!(a.playbackRate>0)||t.direction!=='normal'||t.iterations!==1||typeof t.duration!=='number'||!(t.duration>0&&t.duration<=2000)||Math.abs(t.delay||0)>2000||k.length<2)continue;"
            +"if(Number(k[0].opacity)!==0||k[k.length-1].opacity==null||!(Number(k[k.length-1].opacity)>0))continue;"
            +"if(k.some(function(f){return Object.keys(f).some(function(key){return !['opacity','transform','translate','scale','rotate','offset','computedOffset','easing','composite'].includes(key);});}))continue;"
            +"a.finish();finished++;}}return finished;}catch(ignore){return 0;}}"
            +"function reveal(el){settleOpening(el);if(!el.scrollIntoView||!shown(el)||accessible(el,false))return;"
            +"el.scrollIntoView({block:'center',inline:'nearest',behavior:'instant'});}"
            +"function identity(el){return JSON.stringify([el.tagName,el.type,el.getAttribute('role'),"
            +"el.getAttribute('aria-label'),el.getAttribute('title'),el.href,el.formAction,"
            +"String(el.innerText||'').trim().slice(0,512)]);}"
            +"function geometry(el){var r=el.getBoundingClientRect(),w=el.ownerDocument.defaultView,v=w.visualViewport;"
            +"return [r.left,r.top,r.width,r.height,w.innerWidth,w.innerHeight,"
            +"v?v.offsetLeft:0,v?v.offsetTop:0,v?v.width:0,v?v.height:0].map(Math.round).join(',');}";
    }

    /**
     * Resolve before scrolling, then require the same live node and two stable samples.
     * The non-enumerable stamp is not a DOM attribute and never triggers a layout or a
     * MutationObserver. Recycled list items must keep the same role, link and label.
     */
    static String prepareClick(String selectorLiteral,String proof,String tokenLiteral,boolean pinned){
        return "(function(){try{var state=("+proof+");if(state!=='WAIT')return state;"
            +clickChecks()+"var el=deepFind("+selectorLiteral+"),key=Symbol.for('com.chk.agentbrowser.click'),token="+tokenLiteral+";"
            +"if(!el)return "+(pinned?"'STALE'":"'MISSING'")+";"
            +"var prior=el[key];"
            +(pinned?"if(!prior||prior.token!==token||prior.identity!==identity(el))return 'STALE';":"")
            +"if(disabled(el))return 'DISABLED';if(!inScope(el))return 'HIDDEN:outside_active_dialog';"
            +(pinned?"":"settleOpening(el);")
            +"var hidden=hiddenReason(el);if(hidden)return 'HIDDEN:'+hidden;"
            +(pinned?"":"prior={token:token,identity:identity(el)};Object.defineProperty(el,key,{value:prior,configurable:true});reveal(el);")
            +"if(el.isConnected===false||identity(el)!==prior.identity)return 'STALE';"
            +"if(!accessible(el,false)){prior.box=null;return 'COVERED';}"
            +"var box=geometry(el),settled=prior.box===box;prior.box=box;return settled?'READY':'MOVING';"
            +"}catch(e){return 'ERROR: '+e.message;}})()";
    }

    private static String fieldEvents(){
        return "function sensitive(el){return ['password','file','hidden'].includes((el.type||'').toLowerCase());}"
            +"function writable(el){return !el.disabled&&!el.readOnly&&!(el.matches&&el.matches(':disabled'))"
            +"&&!(el.getAttribute&&el.getAttribute('aria-disabled')==='true')"
            +"&&!(el.closest&&el.closest('[inert],[aria-disabled=true]'));}"
            +"function notifyField(el,value){var win=el.ownerDocument&&el.ownerDocument.defaultView,ev;"
            +"if(win&&win.InputEvent&&el.tagName!=='SELECT'){try{ev=new win.InputEvent('input',{bubbles:true,"
            +"composed:true,inputType:value===''?'deleteContentBackward':'insertReplacementText',data:value||null});}catch(ignore){}}"
            +"el.dispatchEvent(ev||new Event('input',{bubbles:true,composed:true}));"
            +"el.dispatchEvent(new Event('change',{bubbles:true,composed:true}));}";
    }

    public static String readPage() {
        return "(function(){"+finder()
            + "var out={text:observationText(5000),elements:[],media:[],forms:0,ready:document.readyState,document_url:(typeof location!=='undefined'?location.href:''),visibility:(document.visibilityState||'unknown')};"
            + "var rs=roots(),nodes=[];rs.forEach(function(r){try{nodes=nodes.concat(Array.from(r.querySelectorAll('input,textarea,select,button,a,[role=button],[role=checkbox],[role=radio],[role=switch],[role=menuitem],[role=option],[role=tab],[contenteditable=true],[contenteditable=\"\"],[contenteditable=plaintext-only],[tabindex=\"0\"]')));}catch(e){}});"
            + "function label(el){return (choiceLabel(el)||el.getAttribute('aria-label')||el.getAttribute('title')||el.placeholder||el.innerText||el.name||'').trim().replace(/\\s+/g,' ').slice(0,120);}"
            + "function score(el){var tag=(el.tagName||'').toLowerCase(),v=label(el).toLowerCase();"
            + "if((el.getAttribute('role')||'')==='menuitem')return 190;if(v.indexOf('add assets')>=0||v.indexOf('add from drive')>=0||v.indexOf('upload')>=0||v.indexOf('importer')>=0||v.indexOf('save as draft')>=0||v.indexOf('enregistrer')>=0)return 180;"
            + "if((el.type||'').toLowerCase()==='file')return 170;if(tag==='input'||tag==='textarea'||tag==='select')return 130;"
            + "if(v.indexOf('icon')>=0||v.indexOf('screenshot')>=0||v.indexOf('description')>=0)return 110;"
            + "if(el.closest&&el.closest('header,nav,footer'))return 5;if(tag==='a')return el.getAttribute('aria-label')?75:20;return 40;}"
            + "nodes=Array.from(new Set(nodes));var ranks=new Map();nodes.forEach(function(el){ranks.set(el,scopeRank(el)+score(el));});nodes.sort(function(a,b){return ranks.get(b)-ranks.get(a);});"
            + "function selector(el){return selectorFor(el);}"
            + "for(var i=0;i<nodes.length&&out.elements.length<40;i++){var el=nodes[i];"
            + "if(['password','hidden'].indexOf((el.type||'').toLowerCase())>=0)continue;"
            + "var visible=true;try{visible=!!el.getClientRects().length||((el.type||'').toLowerCase()==='file');}catch(e){}if(!visible)continue;"
            + "var path=selector(el);if(!path||path.length>340)continue;var item={selector:path,tag:(el.tagName||'').toLowerCase(),type:el.type||'',label:label(el),disabled:!!el.disabled};"
            + "if((el.type||'').toLowerCase()==='checkbox'||(el.type||'').toLowerCase()==='radio')item.checked=!!el.checked;else if(el.getAttribute('aria-checked')!==null)item.checked=el.getAttribute('aria-checked')==='true';"
            + "if((el.type||'').toLowerCase()==='file')item.multiple=!!el.multiple;"
            + "out.elements.push(item);if(JSON.stringify(out).length>9400){out.elements.pop();break;}}"
            + "out.cards=[];out.scrollables=[];try{var seenCards=new Set(),seenScroll=new Set();rs.forEach(function(root){var collection=[];try{collection="
            + "Array.from(root.querySelectorAll('button[aria-label=\"Play\"],[role=listitem],article,[class*=voice],[class*=Voice]')).slice(0,350);}catch(e){"
            + "}for(var c of collection){if(out.cards.length>=28)break;var item=c,name='',rect;for(var hop=0;item&&hop<5;hop++,item=item.parentElement){nam"
            + "e=String(item.innerText||'').trim().replace(/\\s+/g,' ');if(name.length>=3&&name.length<=170)break;}if(!item||!name||seenCards.has(name))cont"
            + "inue;try{rect=item.getBoundingClientRect();if(rect.width<30||rect.height<22||rect.right<=0||rect.bottom<=0||rect.left>=innerWidth||rect.top>"
            + "=innerHeight)continue;seenCards.add(name);out.cards.push({label:name.slice(0,145),bounds:{x:rect.left,y:rect.top,width:rect.width,height:rec"
            + "t.height}});}catch(ignore){}}var all=[];try{all=Array.from(root.querySelectorAll('[role=dialog],div,section,ul,main')).slice(0,1600);}catch("
            + "e){}for(var e of all){if(out.scrollables.length>=12)break;if(seenScroll.has(e)||e.scrollHeight<e.clientHeight+20||e.clientHeight<48)continue"
            + ";var st=getComputedStyle(e);if(st.overflowY!=='auto'&&st.overflowY!=='scroll'&&st.overflowY!=='overlay')continue;var rc=e.getBoundingClientR"
            + "ect();if(rc.width<60||rc.height<50||rc.right<=0||rc.bottom<=0||rc.top>=innerHeight)continue;seenScroll.add(e);out.scrollables.push({label:St"
            + "ring(e.getAttribute('aria-label')||e.getAttribute('role')||e.className||'').slice(0,80),bounds:{x:rc.left,y:rc.top,width:rc.width,height:rc."
            + "height},top:e.scrollTop,max_top:e.scrollHeight-e.clientHeight});}});}catch(error){}"
            + "try{out.forms=roots().reduce(function(n,r){return n+r.querySelectorAll('form').length;},0);}catch(e){}"
            + "try{var seenMedia=[];roots().forEach(function(root){Array.from(root.querySelectorAll('video')).forEach(function(v){"
            + "if(seenMedia.length>=8)return;var src=v.currentSrc||v.src||((v.querySelector('source')||{}).src)||'';"
            + "if(src&&seenMedia.indexOf(src)<0){seenMedia.push(src);out.media.push({tag:'video',src:src.slice(0,2400),duration:isFinite(v.duration)?v.duration:null});}"
            + "});});}catch(e){}"
            + "return JSON.stringify(out);})()";
    }

    /** A read-only postcondition for verified clicks. DONE means every requested condition holds. */
    public static String condition(String selectorLiteral,String textLiteral,String urlLiteral) {
        return "(function(){try{"+finder()
            +"var sel="+selectorLiteral+",text="+textLiteral+",url="+urlLiteral+";"
            +"if(!sel&&!text&&!url)return 'ERROR: condition absente';"
            +"if(sel&&!deepFind(sel))return 'WAIT';"
            +"if(text&&(document.body&&document.body.innerText||'').indexOf(text)<0)return 'WAIT';"
            +"if(url&&location.href.indexOf(url)<0)return 'WAIT';"
            +"return 'DONE';"
            +"}catch(e){return 'ERROR: '+e.message;}})()";
    }


    /** Safe JavaScript string literal without requiring Android's JSON classes. */
    private static String quoteJs(String raw){
        StringBuilder out=new StringBuilder("\"");
        for(int i=0;i<raw.length();i++){
            char c=raw.charAt(i);
            if(c=='\\')out.append("\\\\");
            else if(c=='"')out.append("\\\"");
            else if(c<' ') {
                String h=Integer.toHexString(c);
                out.append("\\u");
                for(int pad=h.length();pad<4;pad++)out.append('0');
                out.append(h);
            }else out.append(c);
        }
        return out.append('"').toString();
    }

    /** Scroll the actual visible inner list (dialog/card grid) instead of only the WebView root.
     * Returns measured movement, never claims success solely because a gesture was sent. */
    public static String scrollContainer(String direction,int pixels,String selector,String untilText){
        return "(function(){try{" + finder()
            + "var dir="
            + quoteJs(direction)
            + ",pixels="
            + Integer.toString(pixels)
            + ",sel="
            + quoteJs(selector)
            + ",wanted="
            + quoteJs(untilText)
            + ";var horizontal=dir==='left'||dir==='right',position=horizontal?'scrollLeft':'scrollTop',extent=horizontal?'scrollWidth':'scrollHeight',viewport=horizontal?'clientWidth':'clientHeight';var modal=activeScope();var scope=sel?deepFind(sel):modal;if"
            + "(sel&&!scope)return JSON.stringify({ok:false,error:'Zone de défilement introuvable',selector:sel});var listRoots=scope?[scope]:[document];var candida"
            + "tes=[],seen=new Set();function visible(e){var r=e.getBoundingClientRect(),s=getComputedStyle(e);return r.height>32&&r.width>35&&r.bottom>0&&r.rig"
            + "ht>0&&r.top<innerHeight&&r.left<innerWidth&&s.display!=='none'&&s.visibility!=='hidden';}function inspect(root){var es=root.nodeType===1?[root]:[];try{es=es.concat(Ar"
            + "ray.from(root.querySelectorAll('*')).slice(0,4000));}catch(ignore){}for(var el of es){if(seen.has(el))continue;seen.add(el);if(!visible(el))conti"
            + "nue;var sty=getComputedStyle(el);var overflow=horizontal?sty.overflowX:sty.overflowY;var scrollable=el[extent]>el[viewport]+10&&(overflow==='auto'||overflow==='scroll'||overflow==='overlay'||el.hasAttribute('data-scroll-container'));if(scrollable){var r=el.getBoundingClientRect();candidates.push({el:el,score:(scope&&s"
            + "cope.contains(el)?5000:0)+(modal&&modal.contains(el)?2000:0)+Math.min(1000,el[extent]-el[viewport])+(Math.min(r.height,900)/5),rect:r});}"
            + "}}for(var root of listRoots)inspect(root);if(!scope||scope===document){if(modal)inspect(modal);}var fallback=document.scrollingElement||document.docu"
            + "mentElement; if(!scope||scope===document)candidates.push({el:fallback,score:1,rect:fallback.getBoundingClientRect()});if(!candidates.length)retur"
            + "n JSON.stringify({ok:true,moved:false,reason:'Aucune zone interne défilable',selector:sel});candidates.sort((a,b)=>b.score-a.score);var delta=(di"
            + "r==='up'||dir==='left'?-1:1)*Math.max(60,Math.min(2400,pixels||Math.round(.6*Math.min(candidates[0].el[viewport]||Infinity,horizontal?((window.visualViewport||{}).width||innerWidth):((window.visualViewport||{}).height||innerHeight)))));var found=false,selected=candidates[0],before=0,after=0;function ha"
            + "sTarget(el){if(!wanted)return false;var nodes=el.querySelectorAll('article,li,[role=listitem],button,[class*=card],[class*=Card]');for(var i=0;i<"
            + "Math.min(nodes.length,250);i++){var e=nodes[i],r=e.getBoundingClientRect();if(r.bottom>0&&r.top<innerHeight&&(e.innerText||'').toLowerCase().incl"
            + "udes(wanted.toLowerCase()))return true;}return false;}if(wanted&&candidates.some(c=>hasTarget(c.el))){found=true;return JSON.stringify({ok:true,m"
            + "oved:false,found:true,matched:wanted,reason:'Element visible',container_count:candidates.length});}for(var c of candidates){var e=c.el,b=e[position];e[position]=Math.max(0,Math.min(e[extent]-e[viewport],b+delta));if(Math.abs(e[position]-b)>1){selected=c;before=b;after=e[position];b"
            + "reak;}}found=hasTarget(selected.el);var r=selected.rect;return JSON.stringify({ok:true,moved:Math.abs(after-before)>1,found:found,axis:horizontal?'horizontal':'vertical',scroll_top_befo"
            + "re:before,scroll_top_after:after,scroll_before:before,scroll_after:after,container_count:candidates.length,container_bounds:{x:r.left,y:r.top,width:r.width,height:r.height},scrollable_h"
            + "eight:selected.el.scrollHeight,visible_height:selected.el.clientHeight,scrollable_extent:selected.el[extent],visible_extent:selected.el[viewport]});"
            + "}catch(e){return JSON.stringify({ok:false,error:String(e.message||e)});}})()";
    }

    /** Same logical lines as agent_keyboard.js, without building any caret positions. */
    private static String richText() {
        return "function lines(t){return String(t).replace(/\\r\\n?/g,'\\n');}"
            +"function richValue(el){var out='',block=/^(P|DIV|LI|UL|OL|H[1-6]|PRE|BLOCKQUOTE|SECTION|ARTICLE|TR)$/;"
            +"function walk(node){var children=node.childNodes,prevBlock=false,seen=false;"
            +"if(!children){out+=node.innerText||node.textContent||'';return;}"
            +"for(var i=0;i<children.length;i++){var child=children[i],tag=child.tagName,isBlock=block.test(tag);"
            +"var data=child.nodeType===3?child.nodeValue:null;"
            +"if((data===null&&child.nodeType!==1)||/^(SCRIPT|STYLE)$/.test(tag))continue;"
            +"if(data!==null&&(!data||(/^\\s+$/.test(data)&&(prevBlock||block.test((children[i+1]||{}).tagName)))))continue;"
            +"if(seen&&(prevBlock||isBlock))out+='\\n';"
            +"if(data!==null)out+=data;else if(tag==='BR'){if(i+1<children.length||(node!==el&&!block.test(node.tagName)))out+='\\n';}else walk(child);"
            +"seen=true;prevBlock=isBlock;}}walk(el);return out;}"
            +"function richMatches(el,want){return lines(richValue(el)).replace(/\\u00a0/g,' ')===lines(want).replace(/\\u00a0/g,' ');}";
    }

    public static String type(String selectorLiteral,String textLiteral) {
        return "(function(){try{"+finder()+highlight()+fieldEvents()+richText()+"var el=deepFind("+selectorLiteral+");"
            + "if(!el)return 'Champ introuvable';if(sensitive(el))return 'Champ sensible bloqué';"
            + "if(!writable(el))return 'Champ non modifiable';if(el.scrollIntoView)el.scrollIntoView({block:'nearest',inline:'nearest',behavior:'instant'});el.focus({preventScroll:true});if(el.isConnected===false||deepFind("+selectorLiteral+")!==el)return 'Champ remplacé';if(sensitive(el)||!writable(el))return 'Champ non modifiable';mark(el);"
            + "var rich=el.isContentEditable;if(rich){var wanted=lines("+textLiteral+");if(wanted&&richMatches(el,wanted))return 'Saisie effectuée';var doc=el.ownerDocument,range=doc.createRange(),s=doc.getSelection();range.selectNodeContents(el);s.removeAllRanges();s.addRange(range);if(!doc.execCommand(wanted===''?'delete':'insertText',false,wanted))return 'Éditeur riche non compatible';}else{if(!('value' in el))return 'Champ non saisissable';"
            + "var proto=Object.getPrototypeOf(el),setter=null;while(proto&&!setter){var desc=Object.getOwnPropertyDescriptor(proto,'value');setter=desc&&desc.set;proto=Object.getPrototypeOf(proto);}"
            + "if(setter)setter.call(el,"+textLiteral+");else el.value="+textLiteral+";}"
            + "if(!rich)notifyField(el,"+textLiteral+");else if(el.isConnected===false||!el.isContentEditable||!richMatches(el,wanted))return 'Saisie riche non confirmée';return 'Saisie effectuée';"
            + "}catch(e){return 'Erreur : '+e.message;}})()";
    }

    /** Validate every target before editing, then return values read from the actual controls. */
    public static String formFields(String fieldsLiteral,boolean write){
        return "(function(){try{"+finder()+fieldEvents()+richText()+"var fields="+fieldsLiteral+",targets=[],out=[];"
            +"for(var i=0;i<fields.length;i++){var f=fields[i],el=deepFind(f.selector),k=f.kind||'text';"
            +"if(!el||!writable(el))throw Error('Champ absent ou non modifiable : '+f.selector);"
            +"var t=(el.type||'').toLowerCase(),role=el.getAttribute('role')||'';"
            +"if(sensitive(el))throw Error('Champ sensible ou fichier : utiliser la commande adaptée');"
            +"if(k==='text'&&!el.isContentEditable&&['input','textarea'].indexOf((el.tagName||'').toLowerCase())<0)throw Error('Champ texte attendu');"
            +"if(k==='select'&&((el.tagName||'').toLowerCase()!=='select'||!Array.from(el.options).some(function(o){return o.value===f.value&&!o.disabled;})))throw Error('Option sélectionnable absente');"
            +"if(k==='check'&&['checkbox','radio'].indexOf(t)<0&&['checkbox','radio','switch'].indexOf(role)<0)throw Error('Case ou bouton radio attendu');"
            +(write?"if(k==='check'&&(t==='radio'||role==='radio')&&f.value===false)throw Error('Choisir une autre option radio explicitement');":"")
            +"targets.push(el);}"
            +"function val(el,k){return k==='check'?('checked' in el?(el.indeterminate?null:!!el.checked):el.getAttribute('aria-checked')==='true'?true:el.getAttribute('aria-checked')==='false'?false:null):String(el.isContentEditable?richValue(el):el.value);}"
            +"function eq(el,k,v){return k!=='check'&&el.isContentEditable?richMatches(el,v):val(el,k)===v;}"
            +"for(var i=0;i<fields.length;i++){var f=fields[i],el=targets[i],k=f.kind||'text';"
            + (write?"if(!eq(el,k,f.value)){if(k==='text'&&el.focus)el.focus({preventScroll:true});if(!el.isConnected||deepFind(f.selector)!==el||!writable(el)||sensitive(el))throw Error('Champ remplacé ou bloqué');if(k==='check')el.click();else{if(el.isContentEditable){var doc=el.ownerDocument,range=doc.createRange(),sel=doc.getSelection();range.selectNodeContents(el);sel.removeAllRanges();sel.addRange(range);var command=f.value===''?'delete':'insertText';if(!doc.execCommand(command,false,lines(f.value)))throw Error('Saisie éditable non confirmée par le navigateur');}else{var proto=Object.getPrototypeOf(el),setter=null;while(proto&&!setter){var d=Object.getOwnPropertyDescriptor(proto,'value');setter=d&&d.set;proto=Object.getPrototypeOf(proto);}if(setter)setter.call(el,f.value);else el.value=f.value;}if(!el.isContentEditable)notifyField(el,f.value);}}":"")
            +"var ok=el.isConnected&&eq(el,k,f.value);out.push({selector:f.selector,kind:k,matches:ok});"
            +"if(!ok)return JSON.stringify({ok:false,verified:false,fields:out,error:'Valeur refusée par la page'});}"
            +"return JSON.stringify({ok:true,verified:true,fields:out,count:out.length});"
            +"}catch(e){return JSON.stringify({ok:false,verified:false,error:e.message});}})()";
    }

    public static String click(String selectorLiteral) {return click(selectorLiteral,null);}
    // predicate is generated internally by BrowserSemanticSelectors, never supplied as JavaScript by the caller.
    static String click(String selectorLiteral,String predicate) {
        return click(selectorLiteral,predicate,null,null);
    }

    static String click(String selectorLiteral,String predicate,String tokenLiteral,String proof) {
        String guard=predicate==null?"":"if(!("+predicate+")(el))return 'Cible sémantique non confirmée';";
        String check=tokenLiteral==null?"reveal(el);":
            "var key=Symbol.for('com.chk.agentbrowser.click'),stamp=el[key];"
            +"if(!stamp||stamp.token!=="+tokenLiteral+"||stamp.identity!==identity(el)||stamp.box!==geometry(el))"
            +"return 'Cible déplacée ou remplacée';delete el[key];";
        return "(function(){try{"+clickChecks()+highlight()
            +(proof==null?"":"var state=("+proof+");if(state==='DONE')return 'Déjà satisfait';if(state!=='WAIT')return 'Condition illisible';")
            +"var el=deepFind("+selectorLiteral+");if(!el)return 'Élément introuvable';"
            +"if(disabled(el))return 'Élément désactivé';"
            +guard+check+"if(!accessible(el,false)){var reason=hiddenReason(el);return 'Élément masqué ou recouvert'+(reason?' : '+reason:'');}"
            +"if(deepFind("+selectorLiteral+")!==el||disabled(el))return 'Cible déplacée ou remplacée';"
            +guard+"mark(el);el.click();return 'Clic effectué';"
            +"}catch(e){return 'Erreur : '+e.message;}})()";
    }
    /** A background pointer tap on one live semantic control. Uses the same
     * visibility, modal and obstruction rules as a selector click. Never tries
     * a second dispatch, simulates a trusted event, or activates a file picker. */
    public static String backgroundTap(double x,double y,double width,double height,double offsetX,double offsetY,String role,String label){
        return "(function(){try{"+clickChecks()+"var v=window.visualViewport,w=v&&v.width>0?v.width:innerWidth,h=v&&v.height>0?v.height:innerHeight,"
            +"ox=v&&v.width>0?v.offsetLeft||0:0,oy=v&&v.height>0?v.offsetTop||0:0;"
            +"function stop(s){return JSON.stringify({ok:false,action_sent:false,reason:s});}"
            +"if(!document.hidden)return stop('window_became_visible');"
            +"if(Math.abs(w-"+width+")>1||Math.abs(h-"+height+")>1||Math.abs(ox-"+offsetX+")>1||Math.abs(oy-"+offsetY+")>1)return stop('viewport_changed');"
            +"var cx="+x+"+ox,cy="+y+"+oy;if(cx<ox||cy<oy||cx>=ox+w||cy>=oy+h)return stop('outside_viewport');"
            +"var hit=document.elementFromPoint(cx,cy);if(!hit)return stop('no_hit');"
            +"for(var n=0;hit.shadowRoot&&hit.shadowRoot.elementFromPoint&&n<12;n++){var next=hit.shadowRoot.elementFromPoint(cx,cy);if(!next||next===hit)break;hit=next;}"
            +"var el=hit.closest('button,a[href],input[type=button],input[type=radio],input[type=checkbox],[role=button],[role=link],[role=menuitem],[role=tab],[role=radio],[role=checkbox],[role=option]');"
            +"if(!el||!el.click||el.matches('input[type=file]')||el.form&&el.type==='submit')return stop('native_or_submit_control');"
            +"var name=String(el.getAttribute('aria-label')||el.getAttribute('title')||el.getAttribute('placeholder')||el.innerText||'').replace(/\\s+/g,' ').trim().slice(0,160);"
            +"if((el.getAttribute('role')||el.tagName.toLowerCase())!=="+role+"||name!=="+label+")return stop('target_changed');"
            +"if(disabled(el)||!inScope(el)||!shown(el)||!unobstructed(el,cx,cy))return stop('target_not_accessible');"
            +"el.click();return JSON.stringify({ok:true,action_sent:true,method:'background_dom_tap'});"
            +"}catch(e){return JSON.stringify({ok:false,action_sent:null,reason:'dom_tap_error'});}})()";
    }

    /** Inspects a live button without clicking it; disabled is not a failure. */
    public static String clickState(String selectorLiteral) {
        return "(function(){try{"+finder()+hitTesting()
            +"var el=deepFind("+selectorLiteral+");if(!el)return 'MISSING';"
            +"var aria=(el.getAttribute('aria-disabled')||'').toLowerCase();"
            +"if(el.disabled||aria==='true'||el.closest('[inert]'))return 'WAIT';"
            +"if(el.getAttribute('aria-busy')==='true'||(el.matches&&el.matches(':disabled'))||el.closest('[aria-disabled=true]')||!accessible(el,true))return 'WAIT';"
            +"return 'READY';}catch(e){return 'ERROR:'+e.message;}})()";
    }

    public static String valueMatches(String selectorLiteral,String expectedLiteral){
        return "(function(){try{"+finder()+richText()+"var el=deepFind("+selectorLiteral+"),expected="+expectedLiteral+";"
            +"if(!el||el.isConnected===false||['password','hidden','file'].includes((el.type||'').toLowerCase()))return false;"
            +"return el.isContentEditable?richMatches(el,expected):String(el.value)===expected;"
            +"}catch(e){return false;}})()";
    }

    private static String optionLookup(String selector,String value,String label,int index) {
        return finder()+"var el=deepFind("+selector+"),opt=null;"
            +"var value="+value+",label="+label+",idx="+index+";"
            +"if(el&&(el.tagName||'').toLowerCase()==='select'){var list=Array.from(el.options);"
            +"if(value)opt=list.find(o=>o.value===value);"
            +"else if(label){var matches=list.filter(o=>(o.textContent||'').trim()===label);if(matches.length===1)opt=matches[0];}"
            +"else if(idx>=0&&idx<list.length)opt=list[idx];}";
    }

    public static String select(String selectorLiteral,String valueLiteral,String labelLiteral,int index) {
        return "(function(){try{"+optionLookup(selectorLiteral,valueLiteral,labelLiteral,index)
            +"if(!opt)return 'Option introuvable ou ambiguë';"
            +"if(el.disabled||opt.disabled||(opt.matches&&opt.matches(':disabled'))||el.getAttribute&&el.getAttribute('aria-disabled')==='true')return 'Menu désactivé';"
            +"if(!opt.selected){el.value=opt.value;opt.selected=true;el.dispatchEvent(new Event('input',{bubbles:true}));el.dispatchEvent(new Event('change',{bubbles:true}));}"
            +"return 'Option sélectionnée : '+(opt.textContent||opt.value);"
            +"}catch(e){return 'Erreur : '+e.message;}})()";
    }

    public static String selectedMatches(String selector,String value,String label,int index) {
        return "(function(){try{"+optionLookup(selector,value,label,index)
            +"return !!(opt&&opt.selected&&el.isConnected!==false);}catch(e){return false;}})()";
    }

    private static String choice(String selector,boolean wanted){
        return finder()+"var el=deepFind("+selector+"),wanted="+wanted+";"
            +"var type=el&&(el.type||'').toLowerCase(),role=el&&el.getAttribute('role');"
            +"var nativeChoice=type==='checkbox'||type==='radio';"
            +"function state(){if(!el||el.isConnected===false)return null;"
            +"if(nativeChoice)return el.indeterminate?null:!!el.checked;"
            +"if(!['radio','checkbox','switch'].includes(role))return null;"
            +"var v=el.getAttribute('aria-checked');return v==='true'?true:v==='false'?false:null;}";
    }

    public static String check(String selectorLiteral,boolean checked) {
        return "(function(){try{"+choice(selectorLiteral,checked)
            +"if(!el)return 'Option introuvable';"
            +"if(!nativeChoice&&!['radio','checkbox','switch'].includes(role))return 'Élément non cochable';"
            +"if(state()===wanted)return 'État confirmé';"
            +"if(!wanted&&(type==='radio'||role==='radio'))return 'Choisir une autre option radio explicitement';"
            +"if(el.disabled||el.getAttribute('aria-disabled')==='true'||(el.matches&&el.matches(':disabled'))||(el.closest&&el.closest('[inert],[aria-disabled=true]')))return 'Option désactivée';"
            +"if(!nativeChoice&&state()===null)return 'État de départ indéterminé';"
            +"el.click();return state()===wanted?'État confirmé':'État non confirmé';"
            +"}catch(e){return 'Erreur : '+e.message;}})()";
    }

    public static String checkedMatches(String selector,boolean wanted){
        return "(function(){try{"+choice(selector,wanted)+"return state()===wanted;}catch(e){return false;}})()";
    }

    /** Read-only account identity guard before a publication. */
    public static String accountMatches(String selectorLiteral,String accountLiteral) {
        return "(function(){try{"+finder()
            +"var el=deepFind("+selectorLiteral+");if(!el)return 'ACCOUNT_MISSING';"
            +"var expected=("+accountLiteral+").trim().toLowerCase();"
            +"if(!expected)return 'ACCOUNT_UNSET';"
            +"var text=[el.innerText||'',el.textContent||'',el.getAttribute('aria-label')||'',"
            +"el.getAttribute('title')||'',el.getAttribute('alt')||''].join(' ').toLowerCase();"
            +"return text.indexOf(expected)>=0?'MATCH':'ACCOUNT_MISMATCH';"
            +"}catch(e){return 'ACCOUNT_CHECK_FAILED';}})()";
    }

    public static String exists(String selectorLiteral) {
        return "(function(){try{"+finder()+"var el=deepFind("+selectorLiteral+");return !!el;}catch(e){return false;}})()";
    }

    /**
     * Locate the real visible upload control associated with an inspected
     * input[type=file]. Returns only geometry; native Android delivers the tap.
     * Hidden inputs are supported only when a clearly labelled file picker
     * button is found in the same upload dialog or form.
     */
    public static String nativeFileTarget(String selectorLiteral) {
        return "(function(){try{"+finder()+hitTesting()
            +"var input=deepFind("+selectorLiteral+");"
            +"if(!input||(input.type||'').toLowerCase()!=='file'||input.disabled)"
            +"return JSON.stringify({ok:false,error:'Champ fichier invalide'});"
            +"var previous=window.__chkFileReceipt;if(previous&&previous.cleanup)previous.cleanup();"
            +"var receipt={selector:"+selectorLiteral+",input:input,event_observed:false,count:0,names:[],sizes:[]};window.__chkFileReceipt=receipt;"
            +"var receiptRoot=input.getRootNode?input.getRootNode():input.ownerDocument;"
            +"function observeFile(event){if(window.__chkFileReceipt!==receipt||event.target!==input)return;var fs=Array.from(input.files||[]);receipt.event_observed=true;"
            +"if(!fs.length)return;receipt.count=fs.length;receipt.names=fs.map(function(f){return f.name;});receipt.sizes=fs.map(function(f){return f.size;});receipt.cleanup();}"
            +"receipt.cleanup=function(){receiptRoot.removeEventListener('input',observeFile,true);receiptRoot.removeEventListener('change',observeFile,true);};"
            +"receiptRoot.addEventListener('input',observeFile,true);receiptRoot.addEventListener('change',observeFile,true);"
            +"function visible(e){if(!e||!e.getBoundingClientRect)return false;"
            +"var r=e.getBoundingClientRect(),w=e.ownerDocument.defaultView||window,cs=w.getComputedStyle(e);"
            +"return r.width>4&&r.height>4&&cs.display!=='none'&&cs.visibility!=='hidden'&&cs.opacity!=='0';}"
            +"function label(e){return [e.innerText||'',e.getAttribute('aria-label')||'',e.getAttribute('title')||'',"
            +"e.getAttribute('data-tooltip')||'',e.getAttribute('value')||''].join(' ').trim().replace(/\\s+/g,' ').slice(0,180);}"
            +"var target=visible(input)?input:null,method=target?'visible-input':'button';"
            +"if(!target){"
            +"var linked=[];try{if(input.labels)linked=Array.from(input.labels);}catch(ignore){}"
            +"if(input.closest&&input.closest('label'))linked.unshift(input.closest('label'));"
            +"target=linked.find(function(e){return visible(e);})||null;if(target)method='associated-label';"
            +"}"
            +"if(!target){"
            +"var scopes=[],p=input.parentElement;for(var depth=0;p&&depth<5;depth++,p=p.parentElement)scopes.push(p);"
            +"var dialog=input.closest&&input.closest('[role=dialog],dialog,form,ytcp-uploads-dialog');"
            +"if(dialog&&scopes.indexOf(dialog)<0)scopes.push(dialog);"
            +"var root=input.getRootNode&&input.getRootNode();"
            +"if(root&&root.host&&root.host.parentElement)scopes.push(root.host.parentElement);"
            +"var choices=[],seen=[];"
            +"var video=/video\\/|\\.mp4|\\.mov|\\.webm/i.test(input.accept||'');"
            +"scopes.forEach(function(scope,level){"
            +"var buttons=[];try{buttons=Array.from(scope.querySelectorAll('button,[role=button],label,[type=button],[type=submit]'));}catch(ignore){}"
            +"buttons.forEach(function(b){if(seen.indexOf(b)>=0)return;seen.push(b);"
            +"if(!visible(b)||!shown(b)||b.disabled||b.closest('[inert],[aria-disabled=true]'))return;"
            +"var name=label(b),text=name.normalize('NFD').replace(/[\\u0300-\\u036f]/g,'').toLowerCase();"
            +"var controls=b.getAttribute('aria-controls')||'',forId=b.getAttribute('for');"
            +"var linked=!!(input.id&&(forId===input.id||controls.split(/\\s+/).includes(input.id)))||b.contains(input);"
            +"if(!linked){"
            +"if(forId||controls||b.querySelector&&b.querySelector('input[type=file]'))return;"
            +"if(/\\b(produits?|products?|couverture|cover|miniature|thumbnail|vignette|playlist|boutique|shop|catalogue|date|heure|horaire|time|publish|publier|programmer|schedule)\\b/.test(text))return;"
            +"if(video&&/\\b(images?|photos?|audio|music|musique)\\b/.test(text)&&!/\\bvideos?\\b/.test(text))return;"
            +"var action=/\\b(upload|import|importer|televerser|selectionner|select|choisir|choose|browse|parcourir|ajouter|add|pick)\\b/.test(text);"
            +"var file=/\\b(files?|fichiers?|videos?|media[s]?|assets?|images?|photos?|audio|apk|aab|documents?)\\b/.test(text);"
            +"if(!action||(!file&&!/^(upload|import|importer|televerser|parcourir|browse)$/.test(text)))return;}"
            +"var score=(linked?1000:100)-level*12;"
            +"if(/\\b(videos?|files?|fichiers?|assets?)\\b/.test(text))score+=20;"
            +"if(video&&/\\bvideos?\\b/.test(text))score+=40;"
            +"choices.push({element:b,score:score,label:name});"
            +"});});"
            +"choices.sort(function(a,b){return b.score-a.score;});"
            +"if(choices.length>1&&choices[0].score===choices[1].score)"
            +"return JSON.stringify({ok:false,blocked:true,error:'Plusieurs boutons d’importation possibles : précise le dialogue ou le champ.'});"
            +"target=choices.length?choices[0].element:null;"
            +"if(!target)return JSON.stringify({ok:false,error:'Bouton de sélection des fichiers introuvable près du champ'});"
            +"}"
            +"target.scrollIntoView({block:'center',inline:'center'});"
            +"var r=target.getBoundingClientRect(),x=r.left+r.width/2,y=r.top+r.height/2;"
            +"if(!shown(target)||!unobstructed(target,x,y))return JSON.stringify({ok:false,blocked:true,error:'Bouton recouvert ou invisible. Aucun envoi.'});"
            +"var w=target.ownerDocument.defaultView||window;"
            +"while(w!==window){try{var frame=w.frameElement;if(!frame)break;"
            +"var box=frame.getBoundingClientRect();x+=box.left+frame.clientLeft;y+=box.top+frame.clientTop;w=w.parent;}catch(ignore){break;}}"
            +"var vv=window.visualViewport,width=innerWidth,height=innerHeight;if(vv&&vv.width>0&&vv.height>0){x-=vv.offsetLeft;y-=vv.offsetTop;width=vv.width;height=vv.height;}"
            +"if(!(x>0&&x<width&&y>0&&y<height))return JSON.stringify({ok:false,blocked:true,error:'Bouton hors écran'});"
            +"return JSON.stringify({ok:true,x:x,y:y,viewportWidth:width,viewportHeight:height,multiple:!!input.multiple,method:method});"
            +"}catch(e){return JSON.stringify({ok:false,error:String(e.message)});}})()";
    }

    public static String fileClick(String selectorLiteral) {
        return "(function(){try{"+finder()+highlight()+"var el=deepFind("+selectorLiteral+");if(!el)return 'Champ fichier introuvable';"
            +"if((el.type||'').toLowerCase()!=='file')return 'Le sélecteur ne cible pas input[type=file]';if(el.disabled)return 'Champ fichier désactivé';"
            +"el.click();return 'Sélecteur fichier ouvert';}catch(e){return 'Erreur : '+e.message;}})()";
    }

    public static String fileInfo(String selectorLiteral) {
        return "(function(){try{"+finder()+"var el=deepFind("+selectorLiteral+");if(!el||!el.files)return JSON.stringify({ok:false,count:0});"
            +"return JSON.stringify({ok:el.files.length>0,count:el.files.length,names:Array.from(el.files).map(function(f){return f.name;}),sizes:Array.from(el.files).map(function(f){return f.size;})});"
            +"}catch(e){return JSON.stringify({ok:false,error:e.message,count:0});}})()";
    }

    public static String fileReceipt(String selectorLiteral){
        return "(function(){try{"+finder()+"var input=deepFind("+selectorLiteral+"),r=window.__chkFileReceipt;"
            +"if(r&&r.selector==="+selectorLiteral+"&&r.event_observed)return JSON.stringify({ok:r.count>0,event_observed:true,count:r.count,names:r.names,sizes:r.sizes});"
            +"var f=Array.from(input&&input.files||[]);return JSON.stringify({ok:f.length>0,event_observed:false,count:f.length,names:f.map(function(x){return x.name;}),sizes:f.map(function(x){return x.size;})});"
            +"}catch(e){return JSON.stringify({ok:false,count:0});}})()";
    }

    /** Inspect forms plus modern dynamic controls outside <form> (Google Play-like wizards). */
    public static String getForm() {
        return "(function(){try{"+finder()+richText()+"var rs=roots(),forms=[],seen=[];"
            +"function selector(el){return selectorFor(el);}"
            +"rs.forEach(function(r){var list=[];try{list=Array.from(r.querySelectorAll('form'));}catch(e){}list=list.filter(inScope);list.forEach(function(form){if(seen.indexOf(form)>=0)return;seen.push(form);"
            +"var item={action:(form.action||'').slice(0,500),method:(form.method||'get').toLowerCase(),controls:[]};"
            +"Array.from(form.querySelectorAll('input,textarea,select,button,[role=radio],[role=checkbox],[role=switch],[role=combobox],[contenteditable=true],[contenteditable=\"\"],[contenteditable=plaintext-only]')).sort(function(a,b){return controlRank(b)-controlRank(a);}).slice(0,25).forEach(function(el){var t=(el.type||'').toLowerCase();if(t==='password'||t==='hidden')return;"
            +"item.controls.push({selector:selector(el),tag:(el.tagName||'').toLowerCase(),type:t,value:String(el.isContentEditable?richValue(el):el.value||'').slice(0,8000),name:(el.name||'').slice(0,120),label:(choiceLabel(el)||el.getAttribute('aria-label')||el.placeholder||el.innerText||'').trim().slice(0,120),required:!!el.required||el.getAttribute('aria-required')==='true',invalid:el.getAttribute('aria-invalid')==='true',disabled:!!el.disabled,checked:('checked' in el)?!!el.checked:el.getAttribute('aria-checked')==='true'});});"
            +"forms.push(item);});});"
            +"var dynamic=[],errors=[],taken=[];"
            +"function describe(el){var t=(el.type||'').toLowerCase(),role=el.getAttribute('role')||'';"
            +"if(t==='password'||t==='hidden'||el.getAttribute('aria-hidden')==='true'||!inScope(el))return;"
            +"if(el.closest&&el.closest('form'))return;"
            +"if(el.getClientRects&&el.getClientRects().length===0&&t!=='file')return;"
            +"if(taken.indexOf(el)>=0)return;taken.push(el);"
            +"var name=(choiceLabel(el)||el.getAttribute('aria-label')||el.getAttribute('title')||el.placeholder||el.innerText||el.name||'').trim().replace(/\\s+/g,' ').slice(0,120);"
            +"var ctrl={selector:selector(el),tag:(el.tagName||'').toLowerCase(),type:t,role:role,value:String(el.isContentEditable?richValue(el):el.value||'').slice(0,8000),label:name,required:!!el.required||el.getAttribute('aria-required')==='true',invalid:el.getAttribute('aria-invalid')==='true',disabled:!!el.disabled};"
            +"if('checked' in el&&(t==='radio'||t==='checkbox'))ctrl.checked=!!el.checked;"
            +"else if(el.hasAttribute('aria-checked'))ctrl.checked=el.getAttribute('aria-checked')==='true';"
            +"if(ctrl.invalid&&errors.length<12)errors.push({label:name,role:role});"
            +"dynamic.push(ctrl);}"
            +"rs.forEach(function(root){var controls=[];try{controls=Array.from(root.querySelectorAll('input,textarea,select,button,[role=radio],[role=checkbox],[role=switch],[role=combobox],[role=menuitem],[role=option],[contenteditable=true],[contenteditable=\"\"],[contenteditable=plaintext-only],[aria-invalid=true]'));}catch(e){}"
            +"controls.sort(function(a,b){return controlRank(b)-controlRank(a);}).forEach(describe);});"
            +"return JSON.stringify({forms:forms.slice(0,8),count:forms.length,dynamic_controls:dynamic.slice(0,35),dynamic_total:dynamic.length,dynamic_truncated:dynamic.length>35,forms_truncated:forms.length>8,validation_errors:errors});"
            +"}catch(e){return JSON.stringify({forms:[],count:0,dynamic_controls:[],validation_errors:[],error:e.message});}})()";
    }

    /** Full-document DOM inventory, not a stitched pixel screenshot. */
    public static String fullPageScan(){
        return "(function(){try{var body=document.body,doc=document.documentElement;"
            +"var height=Math.max(body?body.scrollHeight:0,doc.scrollHeight),width=Math.max(doc.scrollWidth,innerWidth);"
            +"var nodes=Array.from(document.querySelectorAll('h1,h2,h3,[role=heading],button,[role=button],input,select,textarea,table,[role=dialog]'));"
            +"var controls=nodes.slice(0,260).map(function(el){var r=el.getBoundingClientRect();"
            +"return {type:(el.getAttribute('role')||el.tagName||'').toLowerCase(),label:(el.getAttribute('aria-label')||el.innerText||el.placeholder||'').trim().slice(0,110),"
            +"x:Math.round(r.left+window.scrollX),y:Math.round(r.top+window.scrollY),disabled:!!el.disabled||el.getAttribute('aria-disabled')==='true'};});"
            +"return JSON.stringify({url:location.href,title:document.title,document_width:width,document_height:height,"
            +"viewport_width:innerWidth,viewport_height:innerHeight,controls:controls,total_controls:nodes.length,truncated:nodes.length>260,"
            +"capture_type:'dom_full_page',pixel_screenshot:false});"
            +"}catch(e){return JSON.stringify({error:e.message,capture_type:'dom_full_page',pixel_screenshot:false});}})()";
    }
    public static String pageStatus() {
        return "(function(){try{"+hitTesting()
            +"var text=(document.body&&document.body.innerText||'').slice(0,12000);"
            +"var messages=text.split(/\\n+/).filter(function(x){return /error|erreur|failed|échec|invalid|invalide|required|obligatoire|saved|enregistr|success|réussi/i.test(x);}).slice(0,20);"
            +"var w=typeof innerWidth==='undefined'?0:innerWidth,h=typeof innerHeight==='undefined'?0:innerHeight;"
            +"var vv=typeof visualViewport==='undefined'?null:visualViewport,l=0,t=0;"
            +"if(vv&&vv.width>0&&vv.height>0){l=vv.offsetLeft;t=vv.offsetTop;w=vv.width;h=vv.height;}"
            +"function onScreen(el){"
            +"var r=el.getBoundingClientRect();"
            +"return r.left<l+w&&r.top<t+h&&r.right>l&&r.bottom>t&&shown(el);}"
            +"var buttons=Array.from(document.querySelectorAll('button,[role=button]')).filter(onScreen);"
            +"var disabled=buttons.filter(function(el){return !!el.disabled||el.matches(':disabled')||el.closest('[inert],[aria-disabled=true]');});"
            +"var busy=Array.from(document.querySelectorAll('[aria-busy=true],[role=progressbar],progress,[class*=spinner],[class*=loading]')).filter(onScreen);"
            +"var dialogs=Array.from(document.querySelectorAll('[role=dialog],dialog[open],[aria-modal=true]')).filter(onScreen);"
            +"var blocking=busy.filter(function(el){"
            +"for(var p=el;p&&p!==document.body&&p!==document.documentElement;p=p.parentElement){"
            +"var r=p.getBoundingClientRect(),s=getComputedStyle(p);"
            +"if((s.position==='fixed'||s.position==='absolute')&&r.width>=w*.85&&r.height>=h*.85&&"
            +"[[.2,.2],[.8,.2],[.5,.5],[.2,.8],[.8,.8]].every(function(pt){return p.contains(document.elementFromPoint(l+w*pt[0],t+h*pt[1]));})"
            +"&&!Array.from(p.querySelectorAll('button:not(:disabled),[role=button],a[href],input:not(:disabled)')).some(function(e){return onScreen(e)&&accessible(e,false);}))return true;}"
            +"return false;});"
            +"return JSON.stringify({readyState:document.readyState,url:location.href,title:document.title,forms:document.forms.length,dialogs:dialogs.length,messages:messages,"
            +"viewport_css_width:w,viewport_css_height:h,disabled_buttons:disabled.length,disabled_labels:disabled.slice(0,12).map(function(el){return (el.innerText||el.getAttribute('aria-label')||'').trim().slice(0,100);}),"
            +"busy_indicators:busy.length,blocking_indicators:blocking.length,dom_blocked_suspected:blocking.length>0,"
            +"obscured_buttons:buttons.filter(function(el){return disabled.indexOf(el)<0&&!accessible(el,false);}).length});"
            +"}catch(e){return JSON.stringify({readyState:'unknown',error:e.message});}})()";
    }

    public static String linkUrl(String selectorLiteral) {
        return "(function(){try{"+finder()+highlight()+"var el=deepFind("+selectorLiteral+");if(!el)return '';var u=el.href||el.getAttribute('data-href')||'';"
            +"if(!u&&el.closest){var a=el.closest('a');if(a)u=a.href||'';}"
            +"if(!u){var tag=(el.tagName||'').toLowerCase(),v=tag==='video'?el:((el.querySelector&&el.querySelector('video'))||null);"
            +"if(v)u=v.currentSrc||v.src||((v.querySelector('source')||{}).src)||'';"
            +"if(!u&&tag==='source')u=el.src||'';}"
            +"return u;}catch(e){return '';}})()";
    }
}
