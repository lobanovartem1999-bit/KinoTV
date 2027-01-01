const launch=require('./launcher.cjs'),assert=require('node:assert/strict'),test=require('node:test');
function check(label,code,expected){
 test(label,()=>{
 const {run}=launch({episodes(){},profiles(){},profileId:()=>0});
 run(`const x={name:'Море',url:'https://mg.lordfilm.md/a',year:2020,info:'КП 7,5',genre:'Драма'},y={...x,name:'Лес',url:'https://mg.lordfilm.md/b',year:2024,info:'КП 9',finished:true};
 persist('recent',[x,y]);persist('favorites',[x]);library('recent');
 const buttons={};btn=(name,fn)=>{buttons[name]=fn};const press=s=>buttons[Object.keys(buttons).find(k=>k.startsWith(s))]();`);
 assert.equal(run(code),expected)
 })}
check('recent excludes completed',"catalog.entries.length",1)
check('search within recent',"search('Лес',true);catalog.entries.length",0)
check('second local search',"search('Море',true);search('Лес',true);combined===null",true)
check('hide final row',"persist('layout',['Избранное']);layoutMenu();press('Избранное');layoutOrder().length",0)
check('move row',"layoutMenu();buttons['Наверх']();layoutOrder()[0]",'Избранное')
check('queries cap',"for(let i=0;i<15;i++){library('history');search(String(i),true)}readLocal('queries',[]).length",12)
for(const name of ['По рейтингу','Сначала новые','КП от 8','2024'])check(name,`library('history');filters();press('${name}');catalog.entries[0].name`,'Лес')
check('hide watched',"library('history');filters();press('Скрыть');catalog.entries.length",1)
check('baseline',"episodeResults({[x.url]:'С1 · Э2'});newEpisodes().length",0)
check('new season',"episodeResults({[x.url]:'С1 · Э2'});episodeResults({[x.url]:'С2 · Э1'});newEpisodes().length",1)
check('invalid baseline recovery',"for(const s of ['С1 · Эспец','С1 · Э1','С1 · Э2'])episodeResults({[x.url]:s});newEpisodes().length",1)
check('invalid metadata rejected',"restoreBackup(JSON.stringify({recent:[{...x,info:42}],favorites:[],queries:[],layout:[],quick:false}))",false)
check('query overflow rejected',"restoreBackup(JSON.stringify({recent:[],favorites:[],queries:Array(13).fill('a'),layout:[],quick:false}))",false)
check('old mirror on clean device',"restoreBackup(JSON.stringify({recent:[{...x,url:'https://rm.lordfilm5.pro/a'}],favorites:[],queries:[],layout:[],quick:false}))",true)
check('manual scan of 13th show',"let count=0;tv.episodes=s=>count=JSON.parse(s).length;persist('recent',Array.from({length:13},(_,i)=>({...x,url:x.url+i,episode:'С1 · Э1'})));persist('favorites',[]);checkEpisodes(true);count",13)
check('genre',"library('history');filters();press('драма');catalog.entries.length",2)
check('automatic limit',"let count=0;tv.episodes=s=>count=JSON.parse(s).length;persist('recent',Array.from({length:13},(_,i)=>({...x,url:x.url+i,episode:'С1 · Э1'})));checkEpisodes();count",12)
check('stale series removed',"persist('episodes',{gone:{first:'С1 · Э1',last:'С1 · Э2'}});episodeResults({});Object.keys(readLocal('episodes',{})).length",0)
check('reject unrelated host',"restoreBackup(JSON.stringify({recent:[{...x,url:'https://lordfilm.md.example.org/a'}],favorites:[],queries:[],layout:[],quick:false}))",false)
check('restore fallback path',"restoreBackup(JSON.stringify({recent:[{...x,url:'https://rm.lordfilm5.pro/a'}],favorites:[],queries:[],layout:[],quick:false}));readLocal('recent',[])[0].url",'https://mg.lordfilm.md/a')
check('rollback on native write error',"tv.finishRestore=()=>false;restoreBackup(JSON.stringify({recent:[],favorites:[],queries:[],layout:[],quick:true}),'token');readLocal('recent',[]).length",2)
check('interrupted restore',"tv.lastRestore=()=>'';localStorage.setItem(journalKey,JSON.stringify({token:'a',values:backupKeys.map(k=>localStorage.getItem(storageKey(k)))}));persist('recent',[]);recoverLibrary();readLocal('recent',[]).length",2)
check('committed restore survives restart',"tv.lastRestore=()=>'a';localStorage.setItem(journalKey,JSON.stringify({token:'a',values:backupKeys.map(k=>localStorage.getItem(storageKey(k)))}));persist('recent',[]);recoverLibrary();readLocal('recent',[]).length",0)
check('legacy empty layout uses defaults',"persist('layout',[]);layoutOrder().length",4)
