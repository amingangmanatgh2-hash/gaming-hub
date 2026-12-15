const hits=new Map<string,{start:number,count:number}>();
// Per-isolate in-memory guard is best-effort; use a Durable Object for globally consistent production quotas.
export function rateLimited(key:string,limit:number,now=Date.now()) { if(hits.size>5000)for(const [ip,value] of hits)if(now-value.start>=60_000)hits.delete(ip);let entry=hits.get(key);if(!entry||now-entry.start>=60_000)entry={start:now,count:0};entry.count++;hits.set(key,entry);return entry.count>limit; }
