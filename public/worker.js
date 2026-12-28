// One worker for each job, closed by the page when the job ends: nothing of a document stays in memory here.
importScripts('/vendor/pdf-lib.min.js?v=1', '/vendor/qpdf.js?v=1', '/core.js?v=1', '/textedit.js?v=1', '/engine.js?v=1');
PdfEngine.env.qpdf = (o) => self.Module(Object.assign({ locateFile: () => '/vendor/qpdf.wasm?v=1' }, o));
PdfEngine.env.canvas = (w, h) => new OffscreenCanvas(w, h);
self.onmessage = async (e) => {
  const { op, args } = e.data;
  try {
    const out = await PdfEngine[op](...args, op === 'build' ? (step) => self.postMessage({ step }) : undefined), move = [];
    if (out instanceof Uint8Array) move.push(out.buffer); else if (out.bytes) move.push(out.bytes.buffer); else if (out.files && op === 'build') out.files.forEach((f) => move.push(f.bytes.buffer));
    self.postMessage({ out }, [...new Set(move)]);
  } catch (err) { self.postMessage({ error: err && err.code && typeof err.code === 'string' ? err.code : /memory|allocat|array buffer/i.test(String(err && err.message)) ? 'memory' : 'damaged', detail: String((err && err.message) || err).slice(0, 200) }); }
};
