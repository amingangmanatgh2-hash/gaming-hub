import {test,before,after} from 'node:test';
import assert from 'node:assert/strict';
import {spawn} from 'node:child_process';
import {mkdtempSync,rmSync} from 'node:fs';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {WebSocket} from 'ws';
const port=18877,base=`http://127.0.0.1:${port}`,dataDir=mkdtempSync(join(tmpdir(),'hamamooz-e2e-'));
let child;
before(async()=>{child=spawn(process.execPath,['node_modules/wrangler/bin/wrangler.js','dev','--config','fanotech-site/wrangler.toml','--ip','127.0.0.1','--port',String(port),'--persist-to',dataDir,'--var','ADMIN_SETUP_KEY:abcdefghijklmnopqrstuvwxyz123456'],{cwd:process.cwd(),stdio:['ignore','pipe','pipe'],env:{...process.env,NO_COLOR:'1'}});let log='';await new Promise((resolve,reject)=>{const timer=setTimeout(()=>reject(Error('Wrangler did not start: '+log.slice(-2000))),30000);child.stdout.on('data',d=>{log+=d;if(log.includes('Ready on')){clearTimeout(timer);resolve()}});child.stderr.on('data',d=>{log+=d});child.on('exit',c=>{clearTimeout(timer);reject(Error('Wrangler exited '+c+': '+log.slice(-2000)))})});});
after(async()=>{if(child){child.kill('SIGTERM');await new Promise(resolve=>{child.once('exit',resolve);setTimeout(resolve,3000).unref()});}rmSync(dataDir,{recursive:true,force:true})});
async function connect(code,payload,origin=base){const ws=new WebSocket(`ws://127.0.0.1:${port}/api/ws?room=${code}`,{origin});let inbox=[],waiters=[];ws.on('message',raw=>{const m=JSON.parse(raw);inbox.push(m);for(const w of [...waiters])if(w.p(m)){waiters=waiters.filter(x=>x!==w);clearTimeout(w.t);w.resolve(m)}});await new Promise((res,rej)=>{ws.once('open',res);ws.once('error',rej)});const obj={ws,inbox,send:m=>ws.send(JSON.stringify(m)),wait:(p,ms=4000)=>{const m=inbox.find(p);if(m)return Promise.resolve(m);return new Promise((resolve,reject)=>{const w={p,resolve,t:setTimeout(()=>{waiters=waiters.filter(x=>x!==w);reject(Error('message timeout'))},ms)};waiters.push(w)})},close:()=>ws.close()};obj.send({t:'join',...payload});return obj;}
test('real Worker: protected creator, waiting room, chat, whiteboard, controls',async()=>{
 const bad=await fetch(base+'/api/room',{method:'POST',headers:{'content-type':'application/json',origin:'https://evil.test'},body:'{}'});assert.equal(bad.status,403);
 const res=await fetch(base+'/api/room',{method:'POST',headers:{'content-type':'application/json',origin:base},body:JSON.stringify({name:'کلاس تست',pin:'longpass',waitingRoom:true,maxP:8,ttlHours:1})});assert.equal(res.status,200);const {code,hostKey}=await res.json();assert.match(code,/^[A-Z2-9]{12}$/);assert.match(hostKey,/^[a-f0-9]{64}$/);
 const info=await (await fetch(base+'/api/room/'+code)).json();assert.equal(info.exists,true);assert.equal(info.pin,true);assert.equal(JSON.stringify(info).includes(hostKey),false);
 const early=await connect(code,{id:'early',name:'student',pin:'longpass'});assert.equal((await early.wait(m=>m.t==='err')).fatal,true);early.close();
 const host=await connect(code,{id:'teacher',name:'teacher',pin:'longpass',hostKey});assert.equal((await host.wait(m=>m.t==='welcome')).you.role,'host');
 const guest=await connect(code,{id:'student',name:'student',pin:'longpass',knock:false});await guest.wait(m=>m.t==='waiting');await host.wait(m=>m.t==='knock');
 guest.send({t:'chat',m:{id:'premature',text:'should not arrive'}});await guest.wait(m=>m.t==='err');assert.equal(host.inbox.some(m=>m.m?.id==='premature'),false);
 host.send({t:'host',op:'approve',id:'student'});assert.equal((await guest.wait(m=>m.t==='welcome')).you.role,'member');guest.send({t:'chat',m:{id:'message1',text:'سلام'}});assert.equal((await host.wait(m=>m.t==='chat'&&m.m?.id==='message1')).m.text,'سلام');
 host.send({t:'wb',ops:[{t:'pen',pts:[{x:1,y:1}],size:3,color:'#fff'}]});await guest.wait(m=>m.t==='wb');host.send({t:'host',op:'mute',id:'student'});await guest.wait(m=>m.t==='room'&&m.host?.op==='mute');
 const dup=await connect(code,{id:'teacher',name:'attacker',pin:'longpass',knock:false});assert.equal((await dup.wait(m=>m.t==='err')).fatal,true);dup.close();
 host.close();await guest.wait(m=>m.t==='pleave'&&m.id==='teacher');
 const attacker=await connect(code,{id:'intruder',name:'intruder',pin:'longpass'});assert.equal((await attacker.wait(m=>m.t==='err')).fatal,true);attacker.close();
 const hostAgain=await connect(code,{id:'teacher2',name:'teacher',pin:'longpass',hostKey});assert.equal((await hostAgain.wait(m=>m.t==='welcome')).you.role,'host');
 guest.close();hostAgain.close();
});

test('real Worker: admin setup and login return JSON',async()=>{
 const headers={'content-type':'application/json',origin:base};
 async function post(path,body,cookie){const r=await fetch(base+path,{method:'POST',headers:{...headers,...(cookie?{cookie}:{})},body:JSON.stringify(body)});assert.match(r.headers.get('content-type')||'',/application\/json/);return [r,await r.json()];}
 let [r,b]=await post('/api/self-test',{setupKey:'abcdefghijklmnopqrstuvwxyz123456'});assert.equal(r.status,200);assert.equal(b.ok,true);
 [r,b]=await post('/api/setup',{username:'amin',password:'secure-password-example',setupKey:'abcdefghijklmnopqrstuvwxyz123456'});assert.equal(r.status,200);assert.equal(b.ok,true);
 [r,b]=await post('/api/login',{username:'amin',password:'secure-password-example'});assert.equal(r.status,200);const cookie=r.headers.get('set-cookie').split(';')[0];
 [r,b]=await post('/api/admins/create',{username:'admin2',password:'second-password-example'},cookie);assert.equal(r.status,201);
});
