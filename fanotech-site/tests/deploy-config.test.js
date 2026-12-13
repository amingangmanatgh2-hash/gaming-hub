import {test} from 'node:test';
import assert from 'node:assert/strict';
import {spawnSync} from 'node:child_process';
import {mkdtempSync, readFileSync, rmSync} from 'node:fs';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
const account='0123456789abcdef0123456789abcdef', token='abcdefghijklmnopqrstuvwxyz012345';
function run(extra){const dir=mkdtempSync(join(tmpdir(),'fan-config-')),file=join(dir,'env');const result=spawnSync(process.execPath,['fanotech-site/prepare-deploy.cjs'],{encoding:'utf8',env:{PATH:process.env.PATH,GITHUB_ENV:file,...extra}});const output=result.status===0?readFileSync(file,'utf8'):'';rmSync(dir,{recursive:true});return {...result,output};}
test('accepts separate Cloudflare secrets and a setup key',()=>{const r=run({CF_ACCOUNT_ID:account,CF_API_TOKEN:token,SETUP_KEY:'x'.repeat(24)});assert.equal(r.status,0);assert.match(r.output,/SETUP_AVAILABLE=true/)});
test('accepts SEC with assignment lines and leaves setup locked',()=>{const r=run({SEC:`CF_ACCOUNT_ID=${account}\nCF_API_TOKEN=${token}`});assert.equal(r.status,0);assert.match(r.output,/SETUP_AVAILABLE=false/);assert.match(r.stdout,/setup will remain locked/)});
test('accepts assignment lines in named secrets',()=>{const r=run({CF_ACCOUNT_ID:`CF_ACCOUNT_ID=${account}`,CF_API_TOKEN:`CF_API_TOKEN=${token}`});assert.equal(r.status,0)});
test('reports missing secrets without their contents',()=>{const r=run({});assert.notEqual(r.status,0);assert.match(r.stderr,/CF_ACCOUNT_ID is absent; SEC is absent/)});
test('rejects conflicting values',()=>{const r=run({SEC:`CF_ACCOUNT_ID=${account}`,CF_ACCOUNT_ID:'CF_ACCOUNT_ID=ffffffffffffffffffffffffffffffff',CF_API_TOKEN:token});assert.notEqual(r.status,0);assert.match(r.stderr,/Conflicting/)});
