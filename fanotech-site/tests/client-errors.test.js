import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {JSDOM} from 'jsdom';
const tick=()=>new Promise(resolve=>setTimeout(resolve,20));
test('admin setup shows readable error for non-JSON server response',async()=>{
 const dom=new JSDOM(readFileSync('fanotech-site/public/admin.html','utf8'),{url:'https://example.test/adminp',runScripts:'outside-only'});
 const w=dom.window;w.fetch=async path=>path==='/api/status'?new Response('{"initialized":false}',{headers:{'content-type':'application/json'}}):new Response('<html>server error</html>',{status:500,headers:{'content-type':'text/html'}});
 w.eval(readFileSync('fanotech-site/public/admin.js','utf8'));await tick();
 const form=w.document.querySelector('#setup-form');form.elements.setupKey.value='mysetupkey';form.elements.password.value='longpassword123';form.dispatchEvent(new w.Event('submit',{bubbles:true,cancelable:true}));await tick();
 assert.match(w.document.querySelector('#message').textContent,/پاسخ سرور نامعتبر است/);assert.doesNotMatch(w.document.querySelector('#message').textContent,/JSON.parse|Unexpected/);dom.window.close();
});
test('class creation shows readable error for non-JSON server response',async()=>{
 const dom=new JSDOM(readFileSync('fanotech-site/public/index.html','utf8'),{url:'https://example.test/',runScripts:'outside-only'});
 const w=dom.window;w.fetch=async()=>new Response('Internal Server Error',{status:500});w.eval(readFileSync('fanotech-site/public/class-home.js','utf8'));
 const form=w.document.querySelector('#create-class');form.elements.name.value='test';form.dispatchEvent(new w.Event('submit',{bubbles:true,cancelable:true}));await tick();
 assert.match(w.document.querySelector('#class-message').textContent,/پاسخ سرور نامعتبر است/);assert.equal(form.querySelector('button').disabled,false);dom.window.close();
});
