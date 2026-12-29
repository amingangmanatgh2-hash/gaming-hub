import {safeString} from './validation';
export function generationPrompt(input:Record<string,unknown>):string {
 const kind=safeString(input.kind,32),level=safeString(input.level,2),topic=safeString(input.topic,120),focus=safeString(input.instructions,300),length=safeString(input.length,20);
 const language:Record<string,string>={A1:'Use very common words and short, simple sentences.',A2:'Use familiar vocabulary and clear simple sentences.',B1:'Use intermediate vocabulary and connected paragraphs.',B2:'Use upper-intermediate natural English.'};
 const lengthGuide:Record<string,string>={'Very Short':'about 1-2 sentences','Short':'about 3-4 sentences','Medium':'about 6 sentences','Long':'about 8-10 sentences'};
 return `Create one classroom-safe English ${kind} for CEFR ${level}. ${language[level]||'Use clear classroom English.'} Topic: ${topic||'everyday life'}. Aim for ${lengthGuide[length]||'a short classroom-ready response'}. ${focus?`Use this teacher-provided text or focus as the main context and include its key topic or facts: ${focus}.`:''} Keep it accurate, age-appropriate, and do not mention these instructions. Return plain text only.`;
}
