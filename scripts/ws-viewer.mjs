#!/usr/bin/env node
import {randomBytes} from 'node:crypto';

const [address, duration, ...extra] = process.argv.slice(2);
const seconds = Number(duration);
const usage = '使い方: node scripts/ws-viewer.mjs ws://<AURA>:8080/ws <秒>';
let url;
try {
  url = new URL(address);
  if (url.protocol !== 'ws:' || url.pathname !== '/ws' || extra.length ||
      !Number.isSafeInteger(seconds) || seconds < 1 || seconds * 1000 > 2_147_483_647) {
    throw new Error('invalid arguments');
  }
} catch {
  console.error(usage);
  process.exit(2);
}
if (typeof WebSocket !== 'function') {
  console.error('組み込み WebSocket を使うため、Node.js 24 で実行してください。');
  process.exit(2);
}
if (!url.searchParams.has('page')) url.searchParams.set('page', randomBytes(16).toString('hex'));

let socket;
let connectionTimer;
let retryTimer;
let connectedOnce = false;
let finished = false;
let connections = 0;
let totalFrames = 0;
let totalBytes = 0;
let frames = 0;
let bytes = 0;
let sampledAt = performance.now();

function log(message) {
  console.log(new Date().toISOString(), message);
}

function report() {
  const now = performance.now();
  const elapsed = (now - sampledAt) / 1000;
  if (elapsed < 0.05) return;
  log('受信 ' + (frames / elapsed).toFixed(1) + ' fps / ' +
      (bytes * 8 / elapsed / 1e6).toFixed(2) + ' Mbps / ' + bytes + ' B');
  frames = 0;
  bytes = 0;
  sampledAt = now;
}

function finish(error) {
  if (finished) return;
  finished = true;
  clearTimeout(connectionTimer);
  clearTimeout(retryTimer);
  clearTimeout(deadline);
  clearInterval(interval);
  socket?.close();
  if (error) {
    console.error(error);
    process.exitCode = 1;
    return;
  }
  report();
  log('合計 ' + totalFrames + ' コマ / ' + totalBytes + ' B / 再接続 ' + (connections - 1) + ' 回');
}

const unavailable = 'AURA の WebSocket に接続できません (' + url.host + ')。配信を開始し、URL を確認してください。';
const deadline = setTimeout(() => {
  if (!connectedOnce) finish(unavailable);
  else if (!totalFrames) finish('JPEG を受信できませんでした。AURA の装着状態と画面共有を確認してください。');
  else finish();
}, seconds * 1000);
const interval = setInterval(report, 10_000);

function connect() {
  const peer = new WebSocket(url);
  socket = peer;
  peer.binaryType = 'arraybuffer';
  connectionTimer = setTimeout(() => {
    if (!connectedOnce) finish(unavailable);
    else peer.close();
  }, 5_000);

  peer.addEventListener('open', () => {
    if (finished) return;
    clearTimeout(connectionTimer);
    connectedOnce = true;
    connections++;
    log('接続 ' + url.host);
  });
  peer.addEventListener('message', ({data}) => {
    if (finished || typeof data === 'string' || data.byteLength <= 16) return;
    const seq = Number(new DataView(data).getBigInt64(0, false));
    if (peer.readyState !== WebSocket.OPEN) return;
    peer.send(JSON.stringify({type: 'ack', seq}));
    frames++;
    totalFrames++;
    bytes += data.byteLength;
    totalBytes += data.byteLength;
  });
  peer.addEventListener('error', () => { if (!connectedOnce) finish(unavailable); });
  peer.addEventListener('close', () => {
    if (finished) return;
    clearTimeout(connectionTimer);
    if (!connectedOnce) {
      finish(unavailable);
      return;
    }
    log('切断。1 秒後に再接続します。');
    retryTimer = setTimeout(connect, 1000);
  });
}

connect();
