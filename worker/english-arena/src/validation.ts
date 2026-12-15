export const CEFR_LEVELS=new Set(['A1','A2','B1','B2']);
export const CONTENT_KINDS=new Set(['reading','speaking','story','vocabulary','grammar','listening','dialogue','questions','dictation','definition','example','exercise','hint','explanation']);
export const safeString=(value:unknown,max:number)=>typeof value==='string'?value.trim().slice(0,max):'';
export function parseJson(value:unknown):Record<string,unknown>|null{return value&&typeof value==='object'&&!Array.isArray(value)?value as Record<string,unknown>:null}
