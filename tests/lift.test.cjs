const fs=require('node:fs'),vm=require('node:vm'),assert=require('node:assert/strict');
const requests=[], local=new Map(), elements={};
const element=()=>({focus(){},contains(){return false},appendChild(){},querySelector(){return null}});
const tv={read:()=>null,postHost:()=>'',catalog(){},closeSite(){},
  liftCatalog:(...args)=>requests.push(args)};
const env={window:{Kino:tv},document:{querySelector:s=>elements[s]??=element(),createElement:element},
  localStorage:{getItem:k=>local.get(k),setItem:(k,v)=>local.set(k,v)},setTimeout(){},setInterval(){},URL};
vm.createContext(env);
const run=s=>vm.runInContext(s,env);
for(const file of ['mirrors','app'])run(fs.readFileSync(__dirname+'/../app/src/main/assets/'+file+'.js','utf8'));
run("showCatalog=()=>{page('catalog')}");
const reply=(ids,next=0)=>env.liftResult(requests.at(-1)[0],{entries:ids.map(id=>({url:'https://liftapp.ink/info/'+id,name:'Title',provider:'Lift'})),next});
elements['#lift'].onclick();
assert.equal(requests[0][1],'film');
reply([1,2],2);
env.openLift('film',2);
reply([2,3]);
assert.equal(run('catalog.entries.length'),3);
env.openLift('serial');
reply([4]);
env.search('Звёзды');
assert.equal(requests.at(-1)[3],'Звёзды');
reply([8]);
env.back();
assert.equal(run('catalog.type'),'serial');
env.watched('https://liftapp.ink/info/4','S1E1',true);
env.library('history');
assert.equal(run('catalog.entries[0].provider'),'Lift');
env.back();
assert.equal(run('catalog.type'),'serial');
env.openLift('home');
env.back();
reply([9]);
assert.equal(run('catalog.type'),'serial');
elements['#lift'].onclick();
assert.equal(run('activeHost'),'mg.lordfilm.md');

const watchdogs=[];
env.setTimeout=(fn,ms)=>{if(ms===15000)watchdogs.push(fn)};
env.openLift('film');
env.openLift('serial');
watchdogs[0]();
assert.equal(run('screen'),'liftLoading');
watchdogs[1]();
assert.equal(run('screen'),'liftError');
reply([10]);
assert.equal(run('screen'),'liftError');
env.openLift('serial');
reply([11]);
watchdogs[2]();
assert.equal(run('screen'),'catalog');
const result=env.mergeTitles([
  {name:'Аватар',description:'Аватар',info:'2022',provider:'LordFilm',url:'https://mg.lordfilm.md/a'},
  {name:'Аватар',info:'2022 · КП 8.1',genre:'Драма',description:'Описание',provider:'Lift',url:'https://liftapp.ink/info/5'}
]);
assert.equal(result.length,1);
assert.equal(result[0].rating,8.1);
assert.equal(result[0].description,'Описание');
assert.equal(result[0].genre,'Драма');
assert.equal(result[0].alternatives.length,1);
