const $ = s => document.querySelector(s);
const sections = ['loading','setup','login','dashboard'];
function show(name) { sections.forEach(s => $('#'+s).hidden = s !== name); message(''); }
function message(text, success = false) { $('#message').textContent = text; $('#message').classList.toggle('success', success); }
async function readJson(response) {
  let value;
  try { value = await response.json(); }
  catch { throw Error(`پاسخ سرور نامعتبر است (وضعیت ${response.status}). لطفاً دوباره تلاش کنید.`); }
  if (!value || typeof value !== 'object') throw Error('پاسخ سرور نامعتبر است.');
  if (!response.ok) throw Error(typeof value.error === 'string' ? value.error : `خطای سرور (${response.status}).`);
  return value;
}
async function api(path,data) { return readJson(await fetch(path,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(data||{})})); }
async function dashboard() {
  const data=await api('/api/admins'); show('dashboard'); $('#current-user').textContent=data.username;
  $('#create-form').hidden=data.username!=='amin'; const list=$('#admins'); list.replaceChildren();
  for(const admin of data.admins){const li=document.createElement('li'),name=document.createElement('bdi'),role=document.createElement('span');name.textContent=admin.username;role.textContent=admin.username==='amin'?'مدیر اصلی':'مدیر';li.append(name,role);list.append(li)}
}
async function init() {
  try { const status=await readJson(await fetch('/api/status')); if(!status.initialized){show('setup');return} try{await dashboard()}catch{show('login')} }
  catch(err){$('#loading').hidden=true;message(err.message||'امکان اتصال به سرور وجود ندارد.')}
}
function values(form){return Object.fromEntries(new FormData(form))}
$('#setup-form').addEventListener('submit',async e=>{e.preventDefault();try{await api('/api/setup',values(e.target));e.target.reset();show('login');message('حساب ساخته شد؛ حالا وارد شوید.',true)}catch(err){message(err.message)}});
$('#login-form').addEventListener('submit',async e=>{e.preventDefault();try{await api('/api/login',values(e.target));e.target.elements.password.value='';await dashboard()}catch(err){message(err.message)}});
$('#create-form').addEventListener('submit',async e=>{e.preventDefault();try{await api('/api/admins/create',values(e.target));e.target.reset();await dashboard();message('مدیر جدید ثبت شد.',true)}catch(err){message(err.message)}});
$('#logout').addEventListener('click',async()=>{try{await api('/api/logout');show('login')}catch(err){message(err.message)}});
init();
