const fs=require('node:fs'),path=require('node:path'),vm=require('node:vm');
const root=path.resolve(__dirname,'..');
const src=['mirrors','app'].map(n=>fs.readFileSync(path.join(root,'app/src/main/assets',n+'.js'),'utf8')).join('\n');
module.exports=function launch(overrides={}){
 const db=new Map(),notes=[],timers=[];
 const element=()=>({focus(){},contains(){return false},appendChild(){},querySelector(){return null}});
 const tv={read:()=>null,postHost:()=>'',closeSite(){},catalog(){},find(){},stopFind(){},liftCatalog(){},notice:s=>notes.push(s)};
 const env=vm.createContext({window:{Kino:tv},document:{querySelector:element,createElement:element},
 localStorage:{getItem:k=>db.get(k),removeItem:k=>db.delete(k),setItem:(k,v)=>db.set(k,v)},URL,notes,setInterval(){},setTimeout:(fn,ms)=>timers.push({fn,ms}),timers});
 Object.assign(tv,overrides);
 const run=code=>vm.runInContext(code,env);
 run(src.replace('\nhome();',"\nshowCatalog=()=>{page('catalog')};home();"));
 return {run,env,tv,timers};
};
