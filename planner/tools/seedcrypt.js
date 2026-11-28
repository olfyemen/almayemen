#!/usr/bin/env node
/* تشفير/فك ملف بيانات النسخة الخاصة.
   التشفير:  node tools/seedcrypt.js enc seed-private.js private/seed-private.enc.js   (يطلب KH_PASS في المتغيرات)
   فك:       node tools/seedcrypt.js dec private/seed-private.enc.js seed-private.js
   الخوارزمية: PBKDF2-SHA256 (٢٥٠ ألف تكرار) + AES-256-GCM — متوافقة مع WebCrypto داخل التطبيق. */
const fs = require('fs'), crypto = require('crypto');
const [, , mode, src, dst] = process.argv, pw = process.env.KH_PASS;
if (!mode || !src || !dst || !pw) { console.error('usage: KH_PASS=... node seedcrypt.js enc|dec <src> <dst>'); process.exit(1); }
if (mode === 'enc') {
  const plain = fs.readFileSync(src), salt = crypto.randomBytes(16), iv = crypto.randomBytes(12), iter = 250000;
  const key = crypto.pbkdf2Sync(pw, salt, iter, 32, 'sha256'), c = crypto.createCipheriv('aes-256-gcm', key, iv);
  const data = Buffer.concat([c.update(plain), c.final(), c.getAuthTag()]);
  const rev = (String(plain).match(/seedRev:\s*(\d+)/) || [])[1];
  fs.writeFileSync(dst, `/* بيانات النسخة الخاصة — مشفّرة */\nwindow.KH_SEED_ENC = ${JSON.stringify({ v: 1, iter, rev: +rev || 0, salt: salt.toString('base64'), iv: iv.toString('base64'), data: data.toString('base64') })};\n`);
  console.log('encrypted ->', dst);
} else {
  global.window = {}; require(require('path').resolve(src)); const E = window.KH_SEED_ENC;
  const key = crypto.pbkdf2Sync(pw, Buffer.from(E.salt, 'base64'), E.iter, 32, 'sha256'), raw = Buffer.from(E.data, 'base64');
  const d = crypto.createDecipheriv('aes-256-gcm', key, Buffer.from(E.iv, 'base64')); d.setAuthTag(raw.subarray(raw.length - 16));
  fs.writeFileSync(dst, Buffer.concat([d.update(raw.subarray(0, raw.length - 16)), d.final()])); console.log('decrypted ->', dst);
}
