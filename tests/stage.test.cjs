// Poster focus, cancellation and ownership transfer, without network or a decoder.
const vm=require('node:vm'),fs=require('node:fs'),assert=require('node:assert/strict');
const script=name=>fs.readFileSync(__dirname+'/../app/src/main/assets/'+name+'.js','utf8');
const calls=[],timers=new Map();
let next=0;
const tv={
  read:()=>null,postHost:()=>'',catalog(){},
  prime:(...args)=>calls.push(['prepare',...args]),
  unprime:url=>calls.push(['cancel',url]),
  play:(host,url)=>calls.push(['play',url]),
};
const element={focus(){},contains(){return false},appendChild(){},querySelector(){return this}};
const env={window:{Kino:tv},document:{querySelector:()=>element,querySelectorAll:()=>[element,element],createElement:()=>element},
  localStorage:{getItem(){},setItem(){}},
  setTimeout(fn,delay){timers.set(++next,{fn,delay});return next},
  clearTimeout(id){timers.delete(id)},setInterval(){},URL};
vm.createContext(env);
vm.runInContext(script('mirrors')+'\n'+script('app'),env);
timers.clear();
const run=s=>vm.runInContext(s,env);
run("screen='catalog';catalog={entries:[]}");
const a={slotIndex:0},b={slotIndex:1};
const first={name:'One',url:'https://mg.lordfilm.md/one'};
const last={name:'Two',url:'https://serialy.hdrezka.se/two'};
function focus(n,item){
  env.document.activeElement=n;
  env.schedule(item,n);
}
function advance(){
  for(const [id,t] of timers){timers.delete(id);t.fn()}
}
focus(a,first);focus(b,last);advance();
assert.deepEqual(calls,[['prepare','serialy.hdrezka.se',last.url,last.name]]);
env.unprime();env.unprime();
assert.deepEqual(calls.splice(1),[['cancel',last.url]]);
calls.length=0;
focus(a,first);advance();
env.leaveGrid(true);tv.play('mg.lordfilm.md',first.url);env.unprime();
assert.deepEqual(calls,[['prepare','mg.lordfilm.md',first.url,first.name],['play',first.url]]);
calls.length=0;
focus(b,last);env.leaveGrid();advance();
run('light=true');focus(b,last);advance();
run('light=false');focus(a,first);env.document.hidden=true;advance();
env.document.hidden=false;focus(a,first);env.document.activeElement=b;advance();
assert.deepEqual(calls,[]);
run("lastPlayed='https://mg.lordfilm.md/one'");
focus(a,first);advance();
assert.deepEqual(calls,[],'Back must not restart the movie download');
focus(b,last);advance();env.unprime();
focus(a,first);advance();
assert.equal(calls.at(-1)[2],first.url);
console.log('Fast scroll, handoff on OK, blur, light mode, hidden and stale poster passed');
