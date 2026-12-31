// Disk catalogue adoption, background validation and races with navigation.
const fs=require('node:fs'),vm=require('node:vm'),assert=require('node:assert/strict');
const src=name=>fs.readFileSync(__dirname+'/../app/src/main/assets/'+name+'.js','utf8');
const host='mg.lordfilm.md',base='https://'+host+'/';
function rows(name,age=0){
  return {brand:'LordFilm',films:base+'films',series:base+'series',
    entries:[1,2,3].map(n=>({name:name+n,url:base+n})),...(age?{cachedAt:Date.now()-age}:{})};
}
function context(age=3600000,brand='LordFilm'){
  const saved=[],refresh=[],network=[],canceled=[];
  const tv={postHost:()=>'',read:()=>null,store(){},discover:()=>0,catalog:(...a)=>network.push(a),
    refreshHome:(h,id)=>refresh.push(id),storePage:(url,json)=>saved.push(JSON.parse(json)),
    stopRefreshHome:id=>canceled.push(id)};
  const el={focus(){},contains(){return false},appendChild(){},querySelector(){return this}};
  const env={window:{Kino:tv},document:{querySelector:()=>el,querySelectorAll:()=>[el,el],createElement:()=>el},
    localStorage:{getItem(){},setItem(){}},setTimeout(){},clearTimeout(){},setInterval(){},URL};
  vm.createContext(env);
  const run=s=>vm.runInContext(s,env);
  run(src('mirrors')+'\n'+src('app'));
  run("showCatalog=()=>{screen='catalog'}");
  env.result({...rows('old',age),brand},network[0][3]);
  return {env,saved,refresh,network,canceled,run};
}
{
  const {env,run,saved,refresh}=context();
  assert.equal(run('screen'),'catalog');
  assert.equal(refresh.length,1);
  assert.equal(saved.length,0);
  assert.equal(run('mirrors[0].last'),'');
  env.result(rows('new'),refresh[0]);
  assert.equal(run('catalog.entries[0].name'),'old1');
  assert.equal(env.cached(base).entries[0].name,'new1');
  assert.equal(saved.length,1);
  assert.equal(run('mirrors[0].last'),host);
}
for(const bad of [null,{...rows('wrong'),brand:'Ads'},rows('wrong',500000)]){
  const {env,run,saved,refresh}=context();
  env.result(bad,refresh[0]);
  assert.equal(saved.length,0);
  assert.equal(run('catalog.entries[0].name'),'old1');
}
{
  const {env,saved,refresh,canceled}=context();
  env.leaveGrid(true);env.result(rows('late'),refresh[0]);
  assert.deepEqual(canceled,refresh);
  assert.equal(saved.length,0);
}
assert.equal(context(5000).refresh.length,0);
assert.equal(context(86400001).network[1][5],true);
assert.equal(context(300000,'Ads').network[1][5],true);
console.log('Saved home, stale age, background refresh validation and cancellation passed');
