export async function transcribe(ai:Ai,b64:string,maxBytes:number) {
 const raw=atob(b64);if(raw.length>maxBytes)throw new Error('Audio exceeds size limit');
 const result=await ai.run('@cf/openai/whisper',{audio:Array.from(raw,c=>c.charCodeAt(0))});
 return (result as {text?:string}).text||'';
}
