const launch=require('./launcher.cjs');
let failed=0;
function test(name,scenario){
 const {run}=launch();
 try{
 const pass=run(`

 const a={url:'https://mg.lordfilm.md/1',name:'Аватар',info:'2009',provider:'LordFilm'};
 const b={...a,url:'https://liftapp.ink/info/7',provider:'Lift'};
 result({entries:[a]},task.id);
 `+scenario);
 if(!pass)failed++;
 console.log(pass?'PASS':'FAIL',name);
 }catch(e){++failed;console.error(name,e)}
}
test('Частичный ответ и поздний Lift',`
 search('Аватар',true); const job=combined;result({entries:[a]},job.lord);
 timers.find(x=>x.ms===12000).fn();liftResult(job.lift,{entries:[b]});
 catalog.all&&catalog.entries.length===1&&!catalog.entries[0].alternatives.length&&catalog.status.includes('Lift')`);
test('Отмена поиска и два поздних ответа',`
 search('Аватар',true); const job=combined;back();
 result({entries:[a]},job.lord);liftResult(job.lift,{entries:[b]});catalog.dashboard&&screen==='catalog'`);
test('Повтор внутри одной страницы не дублирует постер',`
 load('Фильмы',base(activeHost)+'films');result({entries:[a,a]},task.id);catalog.entries.length===1`);
test('Поиск по названию и году из info',`matchesFor('Аватар 2009',{entries:[a]}).length===1`);
test('Фильтр по году не принимает название «1917» за дату при отсутствии года',`yearOf({name:'1917',info:''})===''`);
test('При отказе хранилища нет ложного сообщения об успехе',`
 localStorage.setItem=()=>{throw Error('quota')};toggleFavorite(a);!notes.includes('Добавлено в избранное')`);
test('Отмена Lift возвращает на прежний список LordFilm',`
 load('Фильмы',base(activeHost)+'films');result({entries:[a]},task.id);openLift();back();
 screen==='catalog'&&catalog.label==='Фильмы'`);
test('Лимит истории и удаление дублей зеркал',`
 for(let i=0;i<302;i++){const x={...a,url:a.url+'/'+i};catalog.entries=[x];watched(x.url)}
 const x={...a,url:'https://new.lordfilm.md/1/301'};catalog.entries=[x];watched(x.url);
 const r=readLocal('recent',[]);r.length===300&&r[0].url===x.url&&r[1].url.endsWith('/300')`);
test('После просмотра через Lift объединённая карточка находит прогресс',`
 catalog={all:true,entries:mergeTitles([a,b])};
 watched(b.url);progressFor(b.url,40);
 const progress=new Map(readLocal('recent',[]).map(x=>[identity(x),x]));
 progressState(catalog.entries[0],progress)?.percent===40`);
test('Новая страница Lift с повторами не дублирует постер',`
 openLift();liftResult(liftPending.id,{entries:[b,b],next:2});catalog.entries.length===1`);
process.exitCode=failed?1:0;
