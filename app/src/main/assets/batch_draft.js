(function browserDraftBatch(p) {
  "use strict";
  var answer={ok:false,verified:false,draft_only:true};
  function result(extra) {return JSON.stringify(Object.assign(answer,extra));}
  function norm(v) {return String(v==null?"":v).normalize("NFC").replace(/[\s\u00a0\u202f]+/g," ").trim();}
  function bounded(root,s) {var all=Array.from(root.querySelectorAll(s));if(all.length>200)throw Error("Trop de contrôles correspondants.");return all;}
  function visible(e){
    if(!e||!e.isConnected||e.closest('[hidden],[inert],[aria-hidden=true]'))return false;
    var box=e.getBoundingClientRect(),css=e.ownerDocument.defaultView.getComputedStyle(e);
    return box.width>0&&box.height>0&&css.display!=="none"&&css.visibility!=="hidden";
  }
  function unique(root,s) {var xs=bounded(root,s).filter(visible);return xs.length===1?xs[0]:null;}
  function value(e) {return norm(e&&/^(INPUT|TEXTAREA)$/.test(e.tagName)?e.value:e&&e.innerText);}
  function label(e) {return norm(e.getAttribute("aria-label")||e.getAttribute("title")||e.innerText);}
  function readRow(item,proof){
    var rows=bounded(document,p.row_selector).filter(visible);
    var matches=rows.filter(function(r){var f=unique(r,p.label_selector);return f&&value(f)===norm(item.media_label);});
    if(matches.length!==1)throw Error(matches.length?"Identité de brouillon ambiguë.":"Brouillon introuvable.");
    var row=matches[0];
    if(proof){
      var l=unique(row,p.label_selector),c=unique(row,p.caption_selector),s=unique(row,p.slot_selector);
      if(!l||!c||!s||new Set([l,c,s]).size!==3||value(c)!==norm(item.caption)||value(s)!==norm(item.slot_text))
        throw Error("La légende et le créneau exacts ne sont pas confirmés sur ce brouillon.");
    }
    return row;
  }
  function permittedName(phase,n) {
    var forms={
      open_editor:/^(modifier|éditer|edit|edit draft|modifier le brouillon|modifier la vidéo)$/,
      open_calendar:/^(programmer|programmé|schedule|scheduled|publier maintenant|publish now|\d{2}\/\d{2}\/\d{4} \d{2}:\d{2})$/,
      choose_day:/^(?:mon(?:day)?|tue(?:sday)?|wed(?:nesday)?|thu(?:rsday)?|fri(?:day)?|sat(?:urday)?|sun(?:day)?|lundi|mardi|mercredi|jeudi|vendredi|samedi|dimanche)[ a-zàâéèêëîïôöûùü0-9,.-]{6,45}$/,
      choose_hour:/^(?:hours?|heures?) (?:[01]\d|2[0-3])$/,
      choose_minute:/^minutes? [0-5]\d$/,
      save_schedule:/^(programmé|schedule|apply date|enregistrer le créneau|set schedule)$/,
      save_editor:/^(enregistre et retourne à la liste|enregistrer le brouillon|save draft|save and return to list|save changes)$/
    };
    return forms[phase]&&forms[phase].test(n.toLowerCase());
  }
  function permittedControl(e,phase) {
    if(e.disabled||e.getAttribute("aria-disabled")==="true"||e.closest('[inert]'))return false;
    if(phase==="choose_hour"||phase==="choose_minute")return e.getAttribute("role")==="option"&&!e.matches('a,button,input');
    // Explicit type=button: never submit a form, follow a link, or trigger a general publication action.
    return e.tagName==="BUTTON"&&e.getAttribute("type")==="button";
  }
  try{
    if(location.href!==p.expected_url)throw Error("URL de préparation remplacée.");
    if(p.kind==="all_proof"){
      var used=new Set();
      p.items.forEach(function(i){var row=readRow(i,true);if(used.has(row))throw Error("Deux éléments ciblent le même brouillon.");used.add(row);});
      return result({ok:true,verified:true,count:used.size});
    }
    var row=readRow(p.item,p.kind==="proof"), phase=p.phase;
    if(p.kind==="proof"||p.kind==="identity")return result({ok:true,verified:true});
    if(p.kind==="phase_proof"){
      var after=unique(document,p.expect_selector);
      if(!after)throw Error("Le changement préparatoire n'est pas encore visible.");
      if(phase==="caption"&&value(after)!==norm(p.item.caption))throw Error("Légende non confirmée dans le champ.");
      return result({ok:true,verified:true});
    }
    var e=unique(document,p.selector);
    if(!e)throw Error("Contrôle préparatoire absent ou ambigu.");
    var scope;
    if(phase==="open_editor")scope=row;
    else if(phase==="open_calendar")scope=unique(row,p.slot_selector);
    else {
      scope=unique(document,p.scope_selector);
      if(!scope||!scope.matches('[role=dialog],[aria-modal=true],dialog[open]'))
        throw Error("Le dialogue ciblé ne correspond pas au brouillon.");
      var owner=e.ownerDocument.getElementById(scope.getAttribute("data-owner-id")||"");
      if(!owner&&scope.id)owner=Array.from(row.querySelectorAll("[aria-controls]"))
        .find(function(x){return x.getAttribute("aria-controls")===scope.id&&x.getAttribute("aria-expanded")!=="false";});
      var namedBy=e.ownerDocument.getElementById(scope.getAttribute("aria-labelledby")||"");
      if(!row.contains(scope)&&!(owner&&row.contains(owner))&&!(namedBy&&row.contains(namedBy)))
        throw Error("Le dialogue n'est pas relié à cette ligne.");
    }
    if(!scope||!scope.contains(e)||!visible(e))throw Error("Le contrôle n'appartient pas au brouillon ciblé.");
    function hasClock(dialog){
      return dialog&&dialog.matches('[role=dialog],[aria-modal=true],dialog')&&
        dialog.querySelector('[role=listbox][aria-label="Hours"],[role=listbox][aria-label="Heures"]')&&
        dialog.querySelector('[role=listbox][aria-label="Minutes"]');
    }
    if(phase==="open_calendar"){
      var opener=e.matches('[aria-haspopup=dialog],[aria-haspopup=true],[aria-controls][aria-expanded]');
      // "Publish now" is also a real submit label. It is never enough to trust
      // its row placement or an ARIA popup flag; require the linked clock itself.
      var ambiguous=/^(publier maintenant|publish now)$/i.test(label(e));
      var owned=e.ownerDocument.getElementById(e.getAttribute("aria-controls")||"");
      if(!opener||(ambiguous&&!hasClock(owned)))
        throw Error("Le déclencheur du calendrier n’est pas reconnu : aucun clic.");
    }
    if(phase==="save_schedule"&&!hasClock(scope))
      throw Error("Le dialogue de date/heure n’est pas reconnu : aucun clic.");
    if(phase==="caption"){
      if(e.disabled||e.readOnly||e.getAttribute("aria-disabled")==="true"||e.closest('[inert]')||
         !e.matches("textarea,input[type=text],input:not([type]),[contenteditable=true]")||
         /(?:current-password|new-password|one-time-code|cc-)/i.test(e.getAttribute("autocomplete")||""))
        throw Error("Le champ de légende ne peut pas être modifié.");
      if(value(e)===norm(p.item.caption)) return result({ok:true,applied:false,already_set:true});
      e.focus();
      if(e.isContentEditable){
        var sel=e.ownerDocument.getSelection(), range=e.ownerDocument.createRange();
        range.selectNodeContents(e);sel.removeAllRanges();sel.addRange(range);
      }else e.select();
      if(!e.ownerDocument.execCommand("insertText",false,p.item.caption))
        throw Error("L’éditeur n’a pas accepté l’entrée native.");
      return result({ok:true,applied:true});
    }
    var name=label(e);
    if(!permittedName(phase,name)||name!==norm(p.name)||!permittedControl(e,phase))
      throw Error("Contrôle de brouillon non reconnu ; publication exclue de ce lot.");
    // Preserve idempotence for selectors whose independently visible proof is already present.
    if(unique(document,p.expect_selector))return result({ok:true,applied:false,already_set:true});
    e.click();
    return result({ok:true,applied:true});
  }catch(e){return result({error:String(e.message||"Lot de brouillons interrompu.").slice(0,200)});}
})
