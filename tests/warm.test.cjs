const assert=require('node:assert/strict'), vm=require('node:vm'),fs=require('node:fs');
const run=fs.readFileSync(__dirname+'/../app/src/main/assets/mirrors.js','utf8')+'\n'+fs.readFileSync(__dirname+'/../app/src/main/assets/app.js','utf8');
function launcher(light=false,metered=false) {
  let timer;
  const calls=[];
  const tv={read:()=>null,canWarm:()=>!metered,discover:()=>0,catalog:(...args)=>calls.push(args),closeSite(){},store(){}};
  const el={focus(){},contains(){return false},appendChild(){},querySelector(){return this}};
  const env={window:{Kino:tv},document:{querySelector:()=>el,querySelectorAll:()=>[el,el],createElement:()=>el},
    localStorage:{getItem(){},setItem(){}},setTimeout(fn,delay){if(delay===180)timer=fn;return 1},clearTimeout(){},setInterval(){},URL};
  vm.createContext(env);
  vm.runInContext(run,env);
  vm.runInContext('showCatalog=()=>{screen="catalog"};light='+light,env);
  env.prepareSource(0);
  if(timer)timer();
  return {env,calls,state:()=>vm.runInContext('screen',env)};
}
const base='https://mg.lordfilm.md/';
const data={brand:'LordFilm',films:base+'films',series:base+'series',entries:[1,2,3].map(n=>({name:'Title',url:base+n}))};
for(const early of [true,false]){
  const {env,calls,state}=launcher();
  assert.equal(calls.length,1);
  if(early)env.result(data,calls[0][3]);
  assert.equal(state(),'home');
  env.begin(0);
  if(!early)env.result(data,calls[0][3]);
  assert.equal(calls.length,1);
  assert.equal(state(),'catalog');
}
assert.equal(launcher(true).calls.length,0);
assert.equal(launcher(false,true).calls.length,0);
const {env,calls,state}=launcher();
env.begin(1);env.result(data,calls[0][3]);
assert.equal(state(),'loading');
assert.equal(calls[1][0],'serialy.hdrezka.se');
env.back();env.result(data,calls[1][3]);assert.equal(state(),'home');
for (const enabled of [true,false]){
  const {env,calls}=launcher(),requests=[];
  Object.assign(env.window.Kino,{
    instant:()=>enabled,prime:(h,url,name)=>requests.push([url,name]),
    unprime:url=>requests.push([url,'cancel'])
  });
  env.result(data,calls[0][3]);
  assert.deepEqual(requests,enabled?[[base+'1','']]:[]);
  env.stopPreview();
  if(enabled)assert.deepEqual(requests.at(-1),[base+'1','cancel']);
}
console.log('Warm source adoption, metered mode, cancellation and source switching passed');
