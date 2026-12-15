// Verify the deployed Worker without ever logging the room code or host key.
import {WebSocket} from 'ws';
import assert from 'node:assert/strict';
const base=process.env.SITE_URL;
if(!/^https:\/\/fanotech-inspired\.[a-z0-9-]+\.workers\.dev$/i.test(base||'')) throw Error('Invalid deployed Worker URL');
const sockets=[];
function open(code, join){return new Promise((resolve,reject)=>{const ws=new WebSocket(base.replace(/^https:/,'wss:')+'/api/ws?room='+code,{origin:base});sockets.push(ws);const queue=[];let waiters=[];const timer=setTimeout(()=>reject(Error('WebSocket timed out')),12000);ws.on('error',()=>reject(Error('WebSocket connection failed')));ws.on('message',raw=>{const m=JSON.parse(raw);queue.push(m);for(const w of [...waiters])if(w.pred(m)){clearTimeout(w.timer);waiters=waiters.filter(x=>x!==w);w.resolve(m)}});ws.on('open',()=>{clearTimeout(timer);const api={send:m=>ws.send(JSON.stringify(m)),wait:pred=>{const found=queue.find(pred);if(found)return Promise.resolve(found);return new Promise((resolve,reject)=>{const w={pred,resolve,timer:setTimeout(()=>reject(Error('Classroom message timed out')),10000)};waiters.push(w)})}};api.send({t:'join',...join});resolve(api)});});}
try {
  const health=await fetch(base+'/api/health').then(r=>r.json());assert.equal(health.ok,true);
  if(process.env.SETUP_KEY){
    const probe=await fetch(base+'/api/self-test',{method:'POST',headers:{origin:base,'content-type':'application/json'},body:JSON.stringify({setupKey:process.env.SETUP_KEY})});
    if(probe.status!==200) throw Error(`Admin password hashing self-test failed with HTTP ${probe.status}`);
    const result=await probe.json();if(result.ok!==true) throw Error('Admin password hashing self-test failed');
    console.log('Live admin password hashing self-test passed without changing accounts.');
  }
  const res=await fetch(base+'/api/room',{method:'POST',headers:{origin:base,'content-type':'application/json'},body:JSON.stringify({name:'Smoke test',maxP:2,ttlHours:1,waitingRoom:true})});assert.equal(res.status,200);const {code,hostKey}=await res.json();assert.ok(code && hostKey);
  const host=await open(code,{id:'smokehost',name:'Host',hostKey});assert.equal((await host.wait(m=>m.t==='welcome')).you.role,'host');
  const guest=await open(code,{id:'smokeguest',name:'Guest'});await guest.wait(m=>m.t==='waiting');await host.wait(m=>m.t==='knock');host.send({t:'host',op:'approve',id:'smokeguest'});await guest.wait(m=>m.t==='welcome');guest.send({t:'chat',m:{id:'smoketest',text:'test'}});await host.wait(m=>m.t==='chat'&&m.m?.id==='smoketest');host.send({t:'host',op:'end'});await guest.wait(m=>m.t==='bye');
  console.log('Live classroom creation, waiting room and chat passed.');
} catch (error) {
  console.error('::error::Live verification failed: ' + String(error.message || 'unknown error').replace(/[\r\n]/g, ' ').slice(0, 300));
  process.exitCode = 1;
} finally {for(const ws of sockets)ws.terminate();}
