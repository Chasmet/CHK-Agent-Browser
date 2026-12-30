// One temporary observer per document. No network hooks, request bodies, URL or page
// excerpts are exported. The site already has the selected input before its name is read.
(function (token) {
  'use strict';
  const key = '__chkTransferWatch';
  if (window[key] && typeof window[key].close === 'function') window[key].close();
  const play = location.hostname === 'play.google.com';
  const tidy = s => String(s || '').replace(/\s+/g, ' ').trim();
  const visible = () => tidy((document.body && document.body.innerText || '').slice(0, 96000));
  const baseline = visible();
  let name = '', seen = false, batch = false, initial = '', closed = false;
  function detach() {
    window.removeEventListener('change', capture, true);
    window.removeEventListener('input', capture, true);
  }
  function capture(event) {
    const target = event.composedPath ? event.composedPath()[0] : event.target;
    if (!target || target.type !== 'file' || !target.files || !target.files.length) return;
    detach();
    batch = target.files.length !== 1;
    if (!batch) {
      name = tidy(target.files[0].name).slice(0, 255);
      initial = JSON.stringify(evidence(baseline, true));
    }
  }
  function close() {
    closed = true;
    detach();
    if (window[key] && window[key].token === token) delete window[key];
  }
  function meter() {
    const bars = document.querySelectorAll('progress,[role="progressbar"]');
    for (let i=0; i<Math.min(16,bars.length); i++) {
      const node = bars[i];
      if (!node.getClientRects().length || getComputedStyle(node).visibility !== 'visible') continue;
      const label = tidy(node.getAttribute('aria-label'));
      const row = node.closest('li,tr,[role=row],[role=listitem]') || node.parentElement;
      const text = tidy(row && row.innerText);
      if (!label.includes(name) && (!row || text.length > 360 || !text.includes(name) ||
          row.querySelectorAll('progress,[role="progressbar"]').length !== 1)) continue;
      const native = node.tagName === 'PROGRESS';
      const attr = node.getAttribute(native ? 'value' : 'aria-valuenow');
      if (attr == null || !attr.trim()) continue;
      const min = native ? 0 : Number(node.getAttribute('aria-valuemin') || 0);
      const max = native ? node.max : Number(node.getAttribute('aria-valuemax') || 100);
      if (max > min && +attr >= min && +attr <= max) return Math.floor(100*(+attr-min)/(max-min));
    }
    return -1;
  }
  function evidence(text, live) {
    const i = text.indexOf(name);
    if (name.length >= 3 && i >= 0 && text.indexOf(name,i+name.length) < 0) {
      const before = text.slice(Math.max(0,i-75),i);
      const after = text.slice(i+name.length,i+name.length+210);
      // Reject a substring of a different file and mixed transfer rows.
      if (/[a-z0-9._-]$/i.test(before) || /^[a-z0-9._-]/i.test(after)) return [];
      const nearby = after.split(/(?:uploading|téléversement de|importation de)\s+\S+\./i)[0];
      const uploading = /(?:uploading|upload in progress|envoi en cours|importation de|téléversement de)\s*$/i.test(before)
          || /^\s*[-:·–—]?\s*(uploading|envoi en cours|importation en cours|téléversement)/i.test(after);
      // Check the status attached to this file before interpreting "processing",
      // "téléversement" or a stale percentage as evidence of progress.
      const status = nearby.normalize('NFD').replace(/[\u0300-\u036f]/g,'').toLowerCase()
          .replace(/^[\s:·–—-]+/,'')
          .replace(/^(?:(?:uploading|envoi en cours|televersement en cours|importation en cours)\s*[:–—-]?\s*)?\d{1,3}(?:[.,]\d+)?\s*%[\s:·–—-]*/,'');
      const finalStatus = status.replace(/^(?:uploaded successfully|upload (?:completed?|successful)|(?:envoi|televersement) (?:reussi|termine)|importation reussie)[\s.:·–—-]+/,'');
      if (/^(?:(?:upload|processing) (?:failed|error|cancell?ed)|(?:echec|erreur) (?:du |de |de l['’])(?:televersement|traitement|envoi|importation|telechargement)|(?:le |l['’])?(?:televersement|traitement|envoi|importation|telechargement) (?:a )?(?:annulee?|echouee?))\b/.test(finalStatus)
          || (play && /error uploading the android app bundle|erreur (?:s['’]est produite )?lors de l['’]importation/i.test(after))) return ['failed'];
      if (/^(?:upload is (?:being )?optimized|processing|traitement en cours|optimisation en cours)\b/.test(finalStatus)
          || /(?:processing|optimisation de|traitement de)\s*$/i.test(before)) return ['processing'];
      if (/^(?:uploaded successfully|upload (?:completed?|successful)|(?:envoi|televersement) (?:reussi|termine)|importation reussie)(?=\s|[.!]|$)/.test(status)
          || /(?:successfully uploaded|upload completed for)\s*[:\-]?\s*$/i.test(before)) return ['completed'];
      if (uploading) {
        const pair = nearby.match(/(\d+(?:[.,]\d+)?)\s*([KMGT][oB])\s*(?:of|sur|\/)\s*(\d+(?:[.,]\d+)?)\s*([KMGT][oB])/i);
        if (pair) {
          const size = (n,u) => Number(n.replace(',','.')) * Math.pow(1000, 'KMGT'.indexOf(u[0].toUpperCase()));
          const done = size(pair[1], pair[2]), total = size(pair[3],pair[4]);
          if (total>0 && done<=total) return ['uploading',Math.floor(100*done/total)];
        }
        const percent = nearby.match(/\b(\d{1,3}(?:[.,]\d+)?)\s*%/);
        if (percent && Number(percent[1].replace(',','.')) <= 100) return ['uploading',parseInt(percent[1],10)];
      }
      if (live) {
        const progress = meter();
        if (progress >= 0) return ['uploading',progress];
      }
      if (uploading) return ['uploading',-1];
    }
    // A previous release, a generic "saved" message, and 100% alone never count.
    if (play && seen && i < 0 && /\.aab$/i.test(name) &&
        /changes saved|modifications enregistrées/i.test(text) &&
        !/uploading |optimi[sz]ation en cours|error uploading|upload is optimized/i.test(text)) {
      const row = text.match(/app bundle\s+(?:info\s+)?(?:enhanced|amélioré)\s+(\d+)\s*\([^)]+\)/i);
      const expected = name.match(/(?:^|[-_])(\d+)(?:[-_]interne)?(?:\s*\(\d+\))?\.aab$/i);
      if (row && expected && row[1]===expected[1] &&
          !new RegExp('(?:^|\\s)'+row[1]+'\\s*\\(').test(baseline)) return ['completed'];
    }
    return [];
  }
  function read() {
    if (closed || batch || !name) return {};
    const state = evidence(visible(),true);
    if (state.length===0 || (!seen && JSON.stringify(state)===initial)) return {name};
    if (state[0]==='uploading' || state[0]==='processing') seen = true;
    return {name,phase:state[0],percent:state[1]};
  }
  window[key] = {token,read,close};
  window.addEventListener('input', capture, true);
  window.addEventListener('change', capture, true);
})(/*TOKEN*/)
