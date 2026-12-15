import {classApi} from './class-api.js';
export {Room as Classroom} from './room.js';
const enc = new TextEncoder();
const json = (data, status = 200, extra = {}) => new Response(JSON.stringify(data), {status, headers: {'Content-Type':'application/json; charset=utf-8','Cache-Control':'no-store','X-Content-Type-Options':'nosniff', ...extra}});
const hex = bytes => Array.from(new Uint8Array(bytes), n => n.toString(16).padStart(2,'0')).join('');
const random = n => hex(crypto.getRandomValues(new Uint8Array(n)));
const digest = async value => hex(await crypto.subtle.digest('SHA-256',enc.encode(value)));
// Production Workers cap a single WebCrypto PBKDF2 operation at 100,000 iterations.
const PASSWORD_ITERATIONS = 100000;
const LEGACY_ITERATIONS = 210000;
async function passwordHash(password, salt, iterations = PASSWORD_ITERATIONS) {
  const key = await crypto.subtle.importKey('raw', enc.encode(password), 'PBKDF2', false, ['deriveBits']);
  return hex(await crypto.subtle.deriveBits({name:'PBKDF2', hash:'SHA-256', salt:enc.encode(salt), iterations}, key, 256));
}
function equal(a,b) { if (typeof a !== 'string' || typeof b !== 'string' || a.length !== b.length) return false; let n=0; for(let i=0;i<a.length;i++) n |= a.charCodeAt(i)^b.charCodeAt(i); return n===0; }
function cookie(request) { return (request.headers.get('Cookie') || '').match(/(?:^|;\s*)fan_session=([a-f0-9]{64})(?:;|$)/)?.[1]; }
function validName(s) { return typeof s==='string' && /^[a-zA-Z0-9_.-]{3,32}$/.test(s); }
function validPassword(s) { return typeof s==='string' && s.length>=12 && s.length<=128; }
export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (url.pathname.startsWith('/api/')) {
      try {
        if (url.pathname === '/api/room' || url.pathname.startsWith('/api/room/') || ['/api/ws','/api/ice','/api/health'].includes(url.pathname)) return await classApi(request, env);
        return await env.ADMIN.get(env.ADMIN.idFromName('admins')).fetch(request);
      } catch { return json({error:'خطای داخلی سرور؛ لطفاً دوباره تلاش کنید.'}, 500); }
    }
    if (url.pathname === '/r' || url.pathname.startsWith('/r/')) return env.ASSETS.fetch(new Request(new URL('/room/',url),request));
    if (url.pathname === '/adminp' || url.pathname === '/adminp/') return env.ASSETS.fetch(new Request(new URL('/admin',url), request));
    return env.ASSETS.fetch(request);
  }
};
export class AdminStore {
  constructor(state, env) { this.state=state; this.env=env; }
  fetch(request) { return this.state.blockConcurrencyWhile(async () => {
    try { return await this.handle(request); }
    catch { return json({error:'خطای داخلی سرور؛ لطفاً دوباره تلاش کنید.'}, 500); }
  }); }
  async handle(request) {
    const url=new URL(request.url), path=url.pathname;
    if(path==='/api/status' && request.method==='GET') return json({initialized: !!(await this.state.storage.get('user:amin'))});
    if(request.method!=='POST') return json({error:'درخواست نامعتبر است.'},405);
    if(request.headers.get('Origin')!==url.origin || !request.headers.get('Content-Type')?.toLowerCase().startsWith('application/json')) return json({error:'درخواست نامعتبر است.'},403);
    if(Number(request.headers.get('Content-Length') || 0)>4096) return json({error:'درخواست بیش از حد بزرگ است.'},413);
    let data; try { const text=await request.text(); if(text.length>4096) throw Error(); data=JSON.parse(text); if(!data || typeof data!=='object') throw Error(); } catch {return json({error:'درخواست نامعتبر است.'},400)}
    const ip=request.headers.get('CF-Connecting-IP') || 'unknown';
    if(path==='/api/setup' || path==='/api/login' || path==='/api/self-test') {
      const rateKey='rate:'+await digest(ip), now=Date.now();
      let rate=await this.state.storage.get(rateKey) || {count:0, until:now+15*60*1000};
      if(rate.until<=now) rate={count:0,until:now+15*60*1000};
      if(rate.count>=8) return json({error:'تعداد تلاش‌ها بیش از حد است؛ ۱۵ دقیقه بعد دوباره تلاش کنید.'},429);
      rate.count++; await this.state.storage.put(rateKey,rate);
      if(path==='/api/self-test') {
        if(!this.env.ADMIN_SETUP_KEY || this.env.ADMIN_SETUP_KEY.length<24) return json({error:'کلید نصب روی سرور تنظیم نشده است.'},503);
        if(!equal(data.setupKey,this.env.ADMIN_SETUP_KEY)) return json({error:'درخواست نامعتبر است.'},403);
        const hash = await passwordHash('hamamooz-self-test', 'fixed-public-test-salt');
        return json({ok: hash === '80e2b6577e216c62412df9425f9900f5bd2da6ab95d8bcee014aeb55f60cd22a'});
      }
      if(path==='/api/setup') {
        if(await this.state.storage.get('user:amin')) return json({error:'راه‌اندازی قبلاً انجام شده است.'},409);
        if(!this.env.ADMIN_SETUP_KEY || this.env.ADMIN_SETUP_KEY.length<24) return json({error:'کلید نصب روی سرور تنظیم نشده است.'},503);
        if(!equal(data.setupKey,this.env.ADMIN_SETUP_KEY)) return json({error:'کلید نصب نادرست است.'},403);
        if(data.username!=='amin' || !validPassword(data.password)) return json({error:'نام باید amin و رمز حداقل ۱۲ نویسه باشد.'},400);
        const salt=random(16), hash=await passwordHash(data.password,salt);
        await this.state.storage.put('user:amin',{username:'amin',salt,hash,iterations:PASSWORD_ITERATIONS,created:Date.now()});
        await this.state.storage.delete(rateKey);
        return json({ok:true});
      }
      const username=typeof data.username==='string'?data.username.toLowerCase():'';
      const user=validName(username)?await this.state.storage.get('user:'+username):null;
      if(!user || typeof data.password!=='string' || data.password.length>128) return json({error:'نام کاربری یا رمز عبور نادرست است.'},401);
      const iterations = user.iterations ?? LEGACY_ITERATIONS;
      if (!Number.isInteger(iterations) || iterations < 1 || iterations > LEGACY_ITERATIONS) return json({error:'تنظیمات رمز حساب نامعتبر است.'},503);
      let suppliedHash;
      try { suppliedHash = await passwordHash(data.password,user.salt,iterations); }
      catch { return json({error:'رمز این حساب با محدودیت سرور سازگار نیست؛ بازیابی حساب لازم است.'},503); }
      if(!equal(suppliedHash,user.hash)) return json({error:'نام کاربری یا رمز عبور نادرست است.'},401);
      await this.state.storage.delete(rateKey);
      const token=random(32); await this.state.storage.put('session:'+await digest(token),{username,expires:Date.now()+8*60*60*1000});
      return json({ok:true},200,{'Set-Cookie':`fan_session=${token}; Path=/; HttpOnly; Secure; SameSite=Strict; Max-Age=28800`});
    }
    const token=cookie(request), sessionKey=token && 'session:'+await digest(token);
    const session=sessionKey && await this.state.storage.get(sessionKey);
    if(!session || session.expires<Date.now()) {if(sessionKey && session) await this.state.storage.delete(sessionKey); return json({error:'ابتدا وارد شوید.'},401)}
    if(path==='/api/logout') {await this.state.storage.delete(sessionKey);return json({ok:true},200,{'Set-Cookie':'fan_session=; Path=/; HttpOnly; Secure; SameSite=Strict; Max-Age=0'});}
    if(path==='/api/admins') {
      const list=await this.state.storage.list({prefix:'user:'});
      return json({username:session.username,admins:[...list.values()].map(u=>({username:u.username,created:u.created}))});
    }
    if(path==='/api/admins/create') {
      if(session.username!=='amin') return json({error:'فقط مدیر اصلی می‌تواند مدیر اضافه کند.'},403);
      const username=typeof data.username==='string'?data.username.toLowerCase():'';
      if(!validName(username) || !validPassword(data.password)) return json({error:'نام کاربری باید ۳ تا ۳۲ حرف انگلیسی، عدد یا . _ - و رمز حداقل ۱۲ نویسه باشد.'},400);
      if(await this.state.storage.get('user:'+username)) return json({error:'این نام کاربری قبلاً ثبت شده است.'},409);
      const salt=random(16),hash=await passwordHash(data.password,salt);
      await this.state.storage.put('user:'+username,{username,salt,hash,iterations:PASSWORD_ITERATIONS,created:Date.now()});
      return json({ok:true},201);
    }
    return json({error:'مسیر پیدا نشد.'},404);
  }
}
