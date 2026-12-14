import {cleanCode, randomCode} from '../shared/protocol.js';
import {iceServersCached} from '../shared/turn.js';
const json = (data,status=200) => new Response(JSON.stringify(data),{status,headers:{'content-type':'application/json; charset=utf-8','cache-control':'no-store','x-content-type-options':'nosniff'}});
const encoder = new TextEncoder();
const hex = b => Array.from(new Uint8Array(b),x=>x.toString(16).padStart(2,'0')).join('');
const sha256 = async s => hex(await crypto.subtle.digest('SHA-256',encoder.encode(s)));
export async function classApi(request,env){
  const url=new URL(request.url), path=url.pathname;
  if(path==='/api/health' && request.method==='GET') return json({ok:true,app:'hamamooz',turn:!!(env.TURN_KEY_ID&&env.TURN_KEY_API_TOKEN)});
  if(path==='/api/ice' && request.method==='GET') {const ice=await iceServersCached(env);return json({ok:true,...ice,iceServers:ice.servers});}
  if(path==='/api/room' && request.method==='POST') {
    if(request.headers.get('Origin')!==url.origin || !request.headers.get('content-type')?.toLowerCase().startsWith('application/json')) return json({ok:false,error:'درخواست نامعتبر'},403);
    let data; try {const text=await request.text();if(text.length>4096)throw Error();data=JSON.parse(text);if(!data || typeof data!=='object')throw Error();}catch{return json({ok:false,error:'اطلاعات نامعتبر است'},400)}
    if (data.pin && (typeof data.pin !== 'string' || data.pin.length < 8 || data.pin.length > 12)) return json({ok:false,error:'رمز کلاس باید بین ۸ تا ۱۲ نویسه باشد'},400);
    const n=Number(data.maxP), t=Number(data.ttlHours);const maxP=Number.isFinite(n)?Math.max(2,Math.min(8,Math.floor(n))):8;const ttlHours=Number.isFinite(t)?Math.max(1,Math.min(8,t)):8;
    const hostKey=hex(crypto.getRandomValues(new Uint8Array(32))),hostHash=await sha256(hostKey);
    for(let i=0;i<5;i++){
      const code=randomCode(12),stub=env.ROOMS.get(env.ROOMS.idFromName(code));
      const body={name:String(data.name||'کلاس جدید').slice(0,60),pin:String(data.pin||'').slice(0,12),waitingRoom:!!data.waitingRoom,maxP,ttlHours,hostHash};
      const res=await stub.fetch(`https://room/room/${code}?create=1`,{method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify(body)});
      if(res.status===409)continue;if(!res.ok)return json({ok:false,error:'ساخت کلاس ممکن نشد'},500);
      return json({ok:true,code,hostKey,maxP,ttlHours});
    }
    return json({ok:false,error:'ساخت کلاس ممکن نشد'},500);
  }
  if(path.startsWith('/api/room/') && request.method==='GET'){
    const raw=path.slice('/api/room/'.length),code=cleanCode(raw);if(!code || code!==raw.toUpperCase())return json({ok:false,error:'کد نامعتبر'},400);
    const stub=env.ROOMS.get(env.ROOMS.idFromName(code));return stub.fetch(`https://room/room/${code}?info=1`);
  }
  if(path==='/api/ws' && request.method==='GET'){
    if(request.headers.get('Upgrade')?.toLowerCase()!=='websocket') return json({ok:false,error:'websocket required'},426);
    if(request.headers.get('Origin')!==url.origin)return json({ok:false,error:'origin denied'},403);
    const raw=url.searchParams.get('room')||'',code=cleanCode(raw);if(!code || code!==raw.toUpperCase())return json({ok:false,error:'کد نامعتبر'},400);
    return env.ROOMS.get(env.ROOMS.idFromName(code)).fetch(request);
  }
  return json({ok:false,error:'not found'},404);
}
