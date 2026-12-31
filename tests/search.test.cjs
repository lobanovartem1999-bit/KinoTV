// Exercise the actual search queue with deterministic, out-of-order replies.
const fs=require('node:fs'),vm=require('node:vm'),assert=require('node:assert/strict');
const script=name=>fs.readFileSync(__dirname+'/../app/src/main/assets/'+name+'.js','utf8');
const lord='mg.lordfilm.md',hd='serialy.hdrezka.se',backup='ru3.hdreskaz.top',film='filmix.day',zet='www.zetflix.club';
function context(light=false,saved={}){
  const calls=[],checks=[],notices=[];
  let stops=0;
  const tv={read:()=>null,sourceOptions:()=>saved.options||'null',light:()=>light,store:(_,opts)=>saved.options=opts,find:(...a)=>calls.push(a),stopFind(){stops++},
    closeSite(){},catalog:(...a)=>checks.push(a),notice:s=>notices.push(s)};
  const node=()=>({classList:{add(){},contains(){return false}},focus(){},contains(){return false},
    appendChild(){},querySelector(){return this},querySelectorAll(){return []}});
  const el=node();
  const env={window:{Kino:tv},document:{body:el,querySelector:()=>el,querySelectorAll:s=>s==='.source'?[el,el,el,el]:[],createElement:node},
    localStorage:{getItem:k=>saved[k],setItem:(k,v)=>saved[k]=v},clearTimeout(){},setTimeout(){},setInterval(){},URL};
  vm.createContext(env);
  const run=s=>vm.runInContext(s,env);
  run(script('mirrors')+'\n'+script('app'));
  run('appendCards=()=>{}');
  const reply=(num,data)=>env.result(data,calls[num][2],false,data?'':'Нет соединения');
  return {env,run,calls,checks,notices,saved,reply,stops:()=>stops};
}
const card=(host,id,name='Аватар')=>({url:'https://'+host+'/'+id,name});
{
  const {env,run,calls,reply}=context();
  env.universal('  Аватар  ');
  assert.deepEqual(calls.map(x=>x[0]),[lord,hd]);
  assert.equal(calls[0][1],'Аватар');
  reply(1,null); // A failed address must not end the entire search.
  assert.equal(calls[2][0],backup);
  const exact=card(lord,1);
  reply(0,{entries:[card(lord,2,'Аватар: Вода'),exact,exact,card('other.example',3),card(lord,4,'Варкрафт')]});
  assert.equal(run('catalog.entries.length'),2);
  assert.equal(run('catalog.entries[0].name'),'Аватар');
  assert.equal(run('globalSearch.pending.size'),2);
  assert.equal(calls[3][0],film);
  reply(3,{entries:[card(film,5)],empty:true});
  assert.equal(calls[4][0],zet);
  reply(2,{entries:[card(backup,6)]});
  reply(4,null);
  assert.equal(run('globalSearch.finished'),true);
  assert.equal(run('catalog.entries.length'),3);
  assert.equal(run('catalog.entries[2].provider'),'HDRezka');
  assert.equal(run('globalSearch.rows[1].button.textContent'),'HDRezka · 1');
  assert.equal(run('globalSearch.rows[2].button.textContent'),'Filmix · 0');
  assert.match(run('globalSearch.status.textContent'),/Zetflix/);
  run('showResults(globalSearch,1)');
  assert.equal(run('catalog.entries.length'),1);
  assert.equal(run('catalog.entries[0].url'),card(backup,6).url);
  assert.equal(env.matchesFor('Ёлки',{entries:[card(lord,7,'Елки')]}).length,1);
  assert.equal(env.matchesFor('Avatar',{entries:[exact]}).length,1);
}
{
  const {env,run,calls,reply,stops}=context(true,{'search-off':JSON.stringify([film])});
  env.alternatives('Аватар (2009)',lord);
  assert.deepEqual(calls.map(x=>x[0]),[hd]);
  assert.equal(calls[0][1],'Аватар');
  reply(0,{entries:[],empty:true});
  assert.equal(calls[1][0],zet);
  env.back();reply(1,{entries:[card(zet,2)]});
  assert.equal(stops(),1);assert.equal(run('screen'),'home');assert.equal(run('catalog'),null);
}
{
  const {env,run,calls,reply,stops}=context();
  env.universal('Аватар');
  env.pauseGlobal();
  assert.equal(stops(),1);
  run('pump(globalSearch)');
  assert.equal(calls.length,4);
  reply(0,{entries:[card(lord,1)]});
  assert.equal(run('catalog.entries.length'),0);
  env.universal('Другой');
  reply(2,{entries:[card(hd,2)]});
  assert.equal(run('globalSearch.query'),'Другой');
  assert.equal(run('catalog.entries.length'),0);
}
{
  const {env,run,checks,notices,saved}=context();
  const host='catalog.example',entries=[1,2,3].map(i=>card(host,i));
  env.checkSource('Test',lord);assert.equal(checks.length,0);
  env.checkSource('Test',host);env.result({search:false,entries},checks[0][3]);
  assert.equal(run('hosts.length'),4);
  env.checkSource('Test',host);env.result({search:true,entries},checks[1][3]);
  assert.equal(run('hosts.length'),5);
  assert.equal(run('source'),4);
  assert.match(notices.at(-1),/добавлен/);
  run('excludedSearch.add(sourceKey(0));save()');
  const next=context(false,saved);
  next.env.universal('test');
  assert.equal(next.run('globalSearch.rows[3].options[0]'),host);
  assert.equal(next.run('globalSearch.rows.some(r=>r.i===0)'),false);
}
assert.doesNotMatch(script('app'),/Голос|tv\.voice/);
console.log('Parallel results, empty queries, filtering, retries, cancellation and extra sources passed');
