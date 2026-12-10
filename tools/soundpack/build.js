// Makes an msr3railmod sound pack: bun build.js <folder with mp3/ogg> <out.zip> [pack name]
// The zip holds SoundPack.json and the sounds as mono Ogg Vorbis, which the game plays as they are.
import { readdirSync, readFileSync, writeFileSync, mkdirSync } from 'node:fs';
import { join, extname, basename, dirname } from 'node:path';
import { MPEGDecoder } from 'mpg123-decoder';
import { createOggEncoder } from 'wasm-media-encoders';
import { zipSync, strToU8 } from 'fflate';

const [from, to, name] = process.argv.slice(2);
if (!from || !to) { console.error('usage: bun build.js <folder> <out.zip> [name]'); process.exit(1); }

const category = n => /アナウンス|放送|案内/.test(n) && !/チャイム|曲|舞曲/.test(n) ? 'announcement'
  : /チャイム[0-9０-９]音/.test(n) ? 'chime' : /接近/.test(n) ? 'approach' : /警告/.test(n) ? 'warning'
  : /^bell/i.test(n) ? 'bell' : 'melody';

const decoder = new MPEGDecoder();
await decoder.ready;
const encoder = await createOggEncoder();
const files = {}, sounds = [], used = new Set();
for (const file of readdirSync(from).sort()) {
  const ext = extname(file).toLowerCase();
  if (ext !== '.mp3' && ext !== '.ogg') continue;
  const title = basename(file, extname(file));
  // the leading number is the sound's id, so that renaming the title keeps the speakers' settings
  let id = (/^\d+/.exec(title) || [title])[0].replace(/[^A-Za-z0-9_-]/g, '') || String(sounds.length + 1);
  while (used.has(id)) id += '_';
  used.add(id);
  let data = readFileSync(join(from, file));
  if (ext === '.mp3') {
    await decoder.reset();
    const pcm = decoder.decode(new Uint8Array(data));
    const mono = new Float32Array(pcm.samplesDecoded);
    for (let i = 0; i < mono.length; i++) mono[i] = pcm.channelData.reduce((sum, c) => sum + c[i], 0) / pcm.channelData.length;
    encoder.configure({ sampleRate: pcm.sampleRate, channels: 1, vbrQuality: 3 });
    // the encoder reuses its buffer: copy each piece out
    const head = Uint8Array.from(encoder.encode([mono]));
    const tail = Uint8Array.from(encoder.finalize());
    data = new Uint8Array(head.length + tail.length);
    data.set(head);
    data.set(tail, head.length);
  }
  files['sounds/' + id + '.ogg'] = [new Uint8Array(data), { level: 0 }];
  sounds.push({ id, name: title.replace(/^\d+\s*/, ''), category: category(title), file: 'sounds/' + id + '.ogg' });
}
files['SoundPack.json'] = strToU8(JSON.stringify({ name: name || basename(to, '.zip'), sounds }, null, 2));
mkdirSync(dirname(to), { recursive: true });
writeFileSync(to, zipSync(files));
console.log(sounds.length + ' sounds -> ' + to);
for (const c of new Set(sounds.map(s => s.category))) console.log('  ' + c + ': ' + sounds.filter(s => s.category === c).length);
