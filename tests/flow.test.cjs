const assert=require('node:assert/strict');
const calls=[],refresh=[];
const {env,run,tv}=require('./launcher.cjs')({
 refreshMirror:(...a)=>refresh.push(a),catalog:(...a)=>calls.push(a)
});
assert.equal(calls.length,0);
const first=refresh[0][0];
env.begin(0);
env.mirrorReady(first);
assert.equal(calls.length,0);
tv.postHost=()=> 'new.lordfilm.md';
env.mirrorReady(refresh.at(-1)[0]);
assert.equal(calls[0][0],tv.postHost());
env.result(null,calls[0][3]);
assert.equal(calls[1][0],'mg.lordfilm.md');
env.result({entries:[{}]},calls[0][3]);
assert.equal(run('screen'),'loading');
env.result(null,calls[1][3]);
assert.equal(refresh.at(-1)[1],true);
env.mirrorReady(refresh.at(-1)[0]);
assert.equal(run('screen'),'error');
