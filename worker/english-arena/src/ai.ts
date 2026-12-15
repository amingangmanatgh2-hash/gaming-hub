import {generationPrompt} from './prompts';
export async function generateContent(ai:Ai,input:Record<string,unknown>) {
 const result=await ai.run('@cf/meta/llama-3.1-8b-instruct',{messages:[{role:'system',content:'You are a careful English-language classroom content assistant. Output only the requested content.'},{role:'user',content:generationPrompt(input)}],max_tokens:650});
 const text=typeof result==='string'?result:(result as {response?:string}).response;if(!text)throw new Error('AI returned no text');return text;
}
export async function improveFeedback(ai:Ai,passage:string,transcript:string) {
 const result=await ai.run('@cf/meta/llama-3.1-8b-instruct',{messages:[{role:'system',content:'Give supportive English learning feedback. Never invent evaluation evidence.'},{role:'user',content:`Give concise suggestions for this reading transcript. Passage: ${passage}\nTranscript: ${transcript}`}],max_tokens:250});return (result as {response?:string}).response||'';
}
