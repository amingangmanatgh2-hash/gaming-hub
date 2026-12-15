import {generateContent,improveFeedback} from './ai';
import {transcribe} from './speech';
import {validateReading} from './scoring';
import {CONTENT_KINDS,CEFR_LEVELS,parseJson,safeString} from './validation';
import {rateLimited} from './rate_limit';
interface Env {AI:Ai;ALLOWED_ORIGIN?:string;MAX_AUDIO_BYTES?:string;RATE_LIMIT_PER_MINUTE?:string}
const json=(data:unknown,status=200,origin='*')=>new Response(JSON.stringify(data),{status,headers:{'content-type':'application/json; charset=utf-8','access-control-allow-origin':origin,'access-control-allow-methods':'POST,GET,OPTIONS','access-control-allow-headers':'content-type','cache-control':'no-store'}});
export default {async fetch(req:Request,env:Env):Promise<Response>{
 const origin=env.ALLOWED_ORIGIN||'*';if(req.method==='OPTIONS')return new Response(null,{status:204,headers:{'access-control-allow-origin':origin,'access-control-allow-methods':'POST,GET,OPTIONS','access-control-allow-headers':'content-type'}});
 const url=new URL(req.url);if(req.method==='GET'&&url.pathname==='/health')return json({ok:true,service:'English Arena AI',aiBinding:!!env.AI},200,origin);if(req.method!=='POST')return json({error:'Method not allowed'},405,origin);
 if(rateLimited(req.headers.get('CF-Connecting-IP')||'unknown',Number(env.RATE_LIMIT_PER_MINUTE)||30))return json({error:'Rate limit exceeded'},429,origin);
 if(url.pathname==='/api/generate'){
  if(Number(req.headers.get('content-length')||0)>1_000_000)return json({error:'Request too large'},413,origin);let d:Record<string,unknown>|null;try{d=parseJson(await req.json())}catch{return json({error:'Invalid JSON'},400,origin)}if(!d)return json({error:'JSON object required'},400,origin);
  const kind=safeString(d.kind,32),level=safeString(d.level,2);if(!CONTENT_KINDS.has(kind)||!CEFR_LEVELS.has(level))return json({error:'Unsupported content kind or CEFR level'},400,origin);
  try{return json({text:await generateContent(env.AI,d),provider:'Cloudflare Workers AI',kind,level},200,origin)}catch{return json({error:'Text generation failed'},502,origin)}
 }
 if(url.pathname==='/api/transcribe'){
  const max=Number(env.MAX_AUDIO_BYTES)||8_000_000;if(Number(req.headers.get('content-length')||0)>max*1.5)return json({error:'Audio request too large'},413,origin);let d:Record<string,unknown>|null;try{d=parseJson(await req.json())}catch{return json({error:'Expected JSON with base64 audio'},400,origin)}if(!d)return json({error:'JSON object required'},400,origin);
  const audio=safeString(d.audio_base64,Math.ceil(max*1.4));if(!audio)return json({error:'Missing audio'},400,origin);try{return json({text:await transcribe(env.AI,audio,max),provider:'Cloudflare Whisper transcription',pronunciation:'Transcript only; no phoneme-level pronunciation score'},200,origin)}catch(e){return json({error:e instanceof Error?e.message:'Speech transcription failed'},502,origin)}
 }
 if(url.pathname==='/api/evaluate'){
  let d:Record<string,unknown>|null;try{d=parseJson(await req.json())}catch{return json({error:'Invalid JSON'},400,origin)}if(!d)return json({error:'JSON object required'},400,origin);const passage=safeString(d.passage,5000),transcript=safeString(d.transcript,5000);if(!validateReading(passage,transcript))return json({error:'Passage and transcript are required'},400,origin);
  try{return json({feedback:await improveFeedback(env.AI,passage,transcript),provider:'Cloudflare Workers AI'},200,origin)}catch{return json({error:'Evaluation feedback failed'},502,origin)}
 }
 return json({error:'Not found'},404,origin);
}};
