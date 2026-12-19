const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const script = fs.readFileSync('app/src/main/assets/gemini_gif_download.js', 'utf8');
const gif = Buffer.from('R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7', 'base64');
const id = 'a4d49013-f7b5-48a6-9fea-70317295198a';

function setup(origin, iframe = false) {
  let seq = 0;
  const urls = new Map(), timers = new Map(), win = {};
  const context = {
    Blob, location: {origin}, window: win, self: win, top: iframe ? {} : win,
    URL: {
      createObjectURL(blob) {
        const url = 'blob:' + origin + '/00000000-0000-0000-0000-' + (++seq).toString().padStart(12, '0');
        urls.set(url,blob); return url;
      },
      revokeObjectURL(url) { urls.delete(url); }
    },
    setTimeout(fn) { const i = timers.size+1; timers.set(i,fn); return i; },
    clearTimeout(i) { timers.delete(i); },
    fetch: async url => { if (!urls.has(url)) throw new Error('revoked'); return {blob: () => urls.get(url)}; },
    btoa: s => Buffer.from(s, 'latin1').toString('base64')
  };
  vm.runInNewContext(script,context);
  return context;
}
async function waitFor(fn, ready) {
  for (let i=0;i<20;i++) {
    const v=fn(); if (ready(v)) return v;
    await new Promise(resolve=>setImmediate(resolve));
  }
  throw Error('operation did not settle');
}

(async () => {
  const page = setup('https://gemini.google.com');
  const get = page.window.__chkGifExport;
  const url = page.URL.createObjectURL(new Blob([gif], {type:'image/gif'}));
  page.URL.revokeObjectURL(url);
  assert.equal(get('begin', id, url), true);
  assert.equal(await waitFor(() => get('status',id), n=>n!==0), gif.length);
  assert.equal(get('read',id,url,0,9),true);
  const a = await waitFor(() => get('part',id,url,0), x=>x!==null);
  assert.equal(get('read',id,url,9,gif.length-9),true);
  const b = await waitFor(() => get('part',id,url,9), x=>x!==null);
  assert.deepEqual(Buffer.concat([Buffer.from(a,'base64'), Buffer.from(b,'base64')]), gif);
  assert.equal(get('read',id,url,0,49153),null);
  assert.equal(get('stop',id),true);
  assert.equal(get('status',id),null);
  assert.equal(get('begin',id,'blob:https://example.org/00000000-0000-0000-0000-000000000001'),null);

  const fake=page.URL.createObjectURL(new Blob(['not a gif '.repeat(5)],{type:'image/gif'}));
  assert.equal(get('begin',id,fake),true);
  assert.equal(await waitFor(()=>get('status',id),n=>n!==0),-1);
  assert.equal(setup('https://example.org').window.__chkGifExport,undefined);
  assert.equal(setup('https://gemini.google.com',true).window.__chkGifExport,undefined);
  console.log('Gemini GIF: same-origin, revoked blob, chunk reads, malformed bytes and frame isolation passed.');
})().catch(err=>{console.error(err);process.exit(1);});
