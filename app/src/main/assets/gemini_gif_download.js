/* A Gemini page may revoke the download blob URL before the WebView callback. */
(() => {
  if (location.origin !== 'https://gemini.google.com' || self !== top ||
      Object.prototype.hasOwnProperty.call(window, '__chkGifExport')) return;
  const maxBytes = 24 * 1024 * 1024;
  const cache = new Map(), pending = new Map();
  const nativeCreate = URL.createObjectURL;
  let retainedBytes = 0;
  function drop(key) {
    const row = cache.get(key);
    if (!row) return;
    retainedBytes -= row.blob.size;
    clearTimeout(row.timer);
    cache.delete(key);
  }
  URL.createObjectURL = function(blob) {
    const url = Reflect.apply(nativeCreate, this, arguments);
    if (blob instanceof Blob && /^(image\/gif|application\/octet-stream)?$/i.test(blob.type) &&
        blob.size >= 14 && blob.size <= maxBytes) {
      while (cache.size >= 3 || retainedBytes + blob.size > maxBytes) drop(cache.keys().next().value);
      retainedBytes += blob.size;
      cache.set(url, {blob, timer: setTimeout(() => drop(url), 120000)});
    }
    return url;
  };
  Object.defineProperty(window, '__chkGifExport', {value: function(op, id, url, step, size) {
    if (!/^[a-f0-9-]{36}$/.test(id)) return null;
    if (op === 'stop') { pending.delete(id); return true; }
    if (op === 'begin') {
      if (!/^blob:https:\/\/gemini\.google\.com\/[a-f0-9-]{36}$/i.test(url) || pending.size >= 2) return null;
      const slot = {};
      pending.set(id, slot);
      (async () => { try {
        const cached = cache.get(url);
        const blob = cached ? cached.blob : await (await fetch(url)).blob();
        drop(url);
        if (!pending.has(id)) return false;
        if (blob.size < 14 || blob.size > maxBytes) throw new Error('size');
        const magic = new Uint8Array(await blob.slice(0, 6).arrayBuffer());
        if (!/^GIF8[79]a$/.test(String.fromCharCode(...magic))) throw new Error('format');
        slot.blob = blob;
      } catch (_) { slot.error = true; } })();
      return true;
    }
    const slot = pending.get(id);
    if (!slot) return null;
    if (op === 'status') return slot.error ? -1 : slot.blob ? slot.blob.size : 0;
    if (op === 'read' && slot.blob && Number.isInteger(step) && Number.isInteger(size) &&
        step >= 0 && size > 0 && size <= 49152 && step + size <= slot.blob.size) {
      // The JavaScript binding reads this result via polling, not a JS-to-native bridge.
      slot.part = null;
      (async () => { try {
        const bytes = new Uint8Array(await slot.blob.slice(step, step + size).arrayBuffer());
        slot.part = [step, btoa(String.fromCharCode(...bytes))];
      } catch (_) { slot.error = true; } })();
      return true;
    }
    if (op === 'part' && slot.part?.[0] === step) {
      const part = slot.part[1];
      slot.part = null;
      return part;
    }
    return null;
  }});
})();
