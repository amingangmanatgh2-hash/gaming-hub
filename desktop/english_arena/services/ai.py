"""Provider routing and honest offline-first educational content generation."""
from __future__ import annotations
import json, os, urllib.request, urllib.error, base64
from urllib.parse import urlparse

TEMPLATES={
 'reading':{'A1':'{name} likes {topic}. It is fun. {name} does it with a friend. They smile and have a good day.','A2':'{name} enjoys {topic}. It is an important part of everyday life. Friends can learn new things together and share happy moments.'},
 'story':'One bright morning, a curious child found a small note beside the door. It said, “Your adventure starts here.” What happened next?',
 'speaking':'Talk about {topic}. Say what you like, give one reason, and share a small example.',
 'vocabulary':'{topic}: a useful classroom topic. Example: “I enjoy learning about {topic}.”',
 'grammar':'Grammar focus: simple present. Example: “She plays a game after school.” Add -s or -es with he, she, or it.',
 'listening':'Listening script: Alex visits the library after school. He borrows a book about {topic} and reads it at home.',
 'dialogue':'A: What do you think about {topic}?\nB: I think it is interesting.\nA: Why do you like it?\nB: Because I can learn something new.',
 'questions':'1. What is one thing you know about {topic}?\n2. Why do people enjoy it?\n3. What would you like to learn next?',
 'dictation':'Dictation sentence: I like learning new things about {topic}.',
 'definition':'{topic}: a subject or activity that we can learn about and discuss.',
 'example':'Example: “Our class talked about {topic} and shared ideas.”',
 'exercise':'Complete the sentence: I enjoy {topic} because it is _____.',
 'hint':'Hint: Think of one simple reason why {topic} is useful or fun.',
 'explanation':'Use a clear topic sentence, add one detail about {topic}, and finish with your opinion.'
}
LENGTH_ADD={'Very Short':0,'Short':1,'Medium':2,'Long':4}
class AIProvider:
 def __init__(self, base_url=None, provider='Automatic'):
  self.base_url=(base_url or os.getenv('ENGLISH_ARENA_API_URL','')).rstrip('/'); self.provider=provider
 def status(self):
  if self.provider=='Offline Content Only': return 'Offline Content Available'
  if self.base_url: return 'Cloud AI URL configured · connection not yet tested'
  return 'AI not connected · Offline content ready'
 def check_connection(self):
  url=self.base_url.strip().rstrip('/')
  parsed=urlparse(url)
  if parsed.scheme!='https' or not parsed.netloc:raise RuntimeError('Enter the full HTTPS Worker address, for example https://your-worker.workers.dev')
  req=urllib.request.Request(url+'/health',headers={'Accept':'application/json'})
  try:
   with urllib.request.urlopen(req,timeout=8) as response:data=json.load(response)
  except urllib.error.HTTPError as e:raise RuntimeError(f'Worker returned HTTP {e.code}. Check the URL and Worker deployment.') from e
  except Exception as e:raise RuntimeError(f'Could not reach Worker: {e}') from e
  if not data.get('ok'):raise RuntimeError('The address responded, but it is not the English Arena AI Worker.')
  if not data.get('aiBinding'):raise RuntimeError('Worker is online, but its Cloudflare AI binding is missing.')
  return 'Connected: English Arena Worker and AI binding are ready.'
 def generate(self, kind='reading', topic='school', level='A2', name='Alex', instructions='', length='Short'):
  level='A1' if level not in ('A1','A2','B1','B2') else level
  if self.provider=='Local AI':raise RuntimeError('Local AI is not installed or verified. Choose Automatic or Offline Content Only.')
  if self.provider=='Cloud AI' and not self.base_url:raise RuntimeError('Enter the public Cloudflare Worker URL in Settings first.')
  if self.provider in ('Automatic','Cloud AI') and self.base_url:
   try:
    body=json.dumps({'action':'generate','kind':kind,'topic':topic,'level':level,'learner_name':name,'instructions':instructions,'length':length}).encode()
    req=urllib.request.Request(self.base_url+'/api/generate',data=body,headers={'Content-Type':'application/json'},method='POST')
    with urllib.request.urlopen(req,timeout=25) as r:
     data=json.load(r); text=data.get('text','').strip()
     if text: return {'text':text,'provider':'Cloud AI'}
   except Exception as e:
    if self.provider=='Cloud AI':
     if isinstance(e,urllib.error.HTTPError):detail=f'Worker returned HTTP {e.code}.'
     else:detail=str(e) or 'Network request failed.'
     raise RuntimeError(f'Cloud AI is unavailable: {detail} Check the Worker URL and deployment. No cloud result was invented.') from e
    fallback_reason=str(e) or 'Network request failed.'
  template=TEMPLATES.get(kind,TEMPLATES['speaking'])
  if isinstance(template,dict): template=template.get(level,'A2')
  text=template.format(name=name,topic=topic)
  if kind=='reading':
   extras=['It can be a good way to spend time.','People can share ideas and learn together.','A little practice can help us improve.','Everyone can find something new to enjoy.']
   text += ''.join(' '+x for x in extras[:LENGTH_ADD.get(length,1)])
  if instructions: text += '\n\nTeacher focus: '+instructions.strip()
  result={'text':text,'provider':'Offline Content'}
  if self.provider=='Automatic' and self.base_url and 'fallback_reason' in locals():result['note']='Cloud request failed; used the built-in offline template instead.'
  return result
 def evaluate_reading(self, passage, transcript):
  if not self.base_url:raise RuntimeError('Cloud Worker URL is not configured.')
  body=json.dumps({'passage':passage,'transcript':transcript}).encode()
  req=urllib.request.Request(self.base_url+'/api/evaluate',data=body,headers={'Content-Type':'application/json'},method='POST')
  with urllib.request.urlopen(req,timeout=25) as r:return json.load(r).get('feedback','')
 def transcribe_file(self, path):
  if not self.base_url: raise RuntimeError('Configure the Cloud AI Worker URL to transcribe audio. Offline transcript entry remains available.')
  raw=open(path,'rb').read()
  if len(raw)>8_000_000: raise RuntimeError('Recording exceeds the 8 MB limit.')
  body=json.dumps({'audio_base64':base64.b64encode(raw).decode('ascii')}).encode()
  req=urllib.request.Request(self.base_url+'/api/transcribe',data=body,headers={'Content-Type':'application/json'},method='POST')
  try:
   with urllib.request.urlopen(req,timeout=60) as r: return json.load(r).get('text','')
  except Exception as e: raise RuntimeError('Cloud transcription failed. You can enter the transcript manually.') from e
 def evaluate_text(self, prompt, response):
  # This is a transparent local rubric for typed practice, not an AI assessment.
  count=len(response.split()); relevant=bool(response.strip())
  score=min(100, max(0, count*8 if relevant else 0))
  return {'score':score,'feedback':'Good start. Try adding a clear detail and a complete sentence.' if count<8 else 'Nice effort: your response includes several words. Check grammar and add detail.','provider':'Offline rubric'}
