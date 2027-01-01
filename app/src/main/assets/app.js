'use strict';
const $=s=>document.querySelector(s), panel=$('#panel'), tv=window.Kino;
const kids=tv?.profileId?.()===-1;
const labels=['LordFilm'], defaults=[['mg.lordfilm.md']];
const oldHosts=tv?JSON.parse(tv.read()):null;
let hosts=[oldHosts?.[0]?.length?oldHosts[0]:defaults[0].slice()];
let source=0, screen='home', previous=null, catalog=null, activeHost='', task=null;
const mirrors=hosts.map((_,i)=>mirrorState(i));

let light=!!(tv && tv.light && tv.light());
if(light)document.body.classList.add('light');
let metrics={}, opened=0, playing=false, updating=null, lastPlayed='';
function metric(k,t){metrics[k]=Math.max(0,Date.now()-t)}
function diagnostics(){
  page('diagnostics');el('h1','Диагностика');
  el('p','Последние замеры за этот запуск. Данные остаются на телевизоре.');
  for(const [k,v] of Object.entries(metrics))el('h2',k+'   ·   '+v+' мс');
  const stats=el('p',tv.stats());
  stats.style.whiteSpace='pre-line';
  stats.style.maxWidth='86vw';
  stats.style.marginBottom='1.5vh';
  focus(btn('Назад',()=>settings()));
}
let attempt=null, request=0;
const base=host=>'https://'+host+'/';
const save=()=>tv.store(JSON.stringify(hosts),'{}');
function redirectHint(id,host){
  if(screen!=='loading'||task?.id!==id||!attempt||attempt.hops>=5)return;
  if(!attempt.tried.has(host))attempt.redirect=host;
}
function mirrorReady(token){
  if(attempt?.token!==token||screen!=='loading')return;
  attempt.pending=false;
  if(attempt.waiting)nextHost();
}
function published(){}
function clock(){
  const d=new Date();
  $('time').textContent=[d.getHours(),d.getMinutes()].map(n=>('0'+n).slice(-2)).join(':');
}
clock();setInterval(clock,10000);
function el(tag,text,parent=panel,cls=''){
  const n=document.createElement(tag); n.className=cls;
  if(text)n.textContent=text;
  parent.appendChild(n);return n;
}
function btn(text,click,parent=panel,cls=''){
  const n=el('button',text,parent,cls); n.onclick=click;return n;
}
let lastFocus;
function restore(){
  playing=false;
  panel.querySelectorAll('img[data-paused]').forEach(img=>{
    delete img.dataset.paused;
    if(img.isConnected)img.src=img.dataset.url;
  });
  if(screen==='catalog'&&catalog?.dashboard)return showCatalog(lastFocus?.slotIndex||0);
  if(catalog?.stale)refreshHome();
  if(screen==='catalog' && catalog?.library){
    const row=readLocal(catalog.library==='favorites'?'favorites':'recent',[]);
    const id=catalog.entries[lastFocus?.slotIndex]?.url;
    const pos=row.filter(x=>catalog.library!=='recent'||!x.finished).findIndex(x=>x.url===id);
    return library(catalog.library,Math.max(0,pos));
  }
  if(screen==='catalog'&&lastPlayed)return showCatalog(lastFocus?.slotIndex||0);
  if(lastFocus && lastFocus.offsetWidth) focus(lastFocus) }
function focus(n){
  if(!n)return;
  lastFocus=n;
  n.focus({preventScroll:true});
  if(n.parentNode?.classList?.contains('rail')){
    const rail=n.parentNode;
    const edge=n.offsetLeft-rail.scrollLeft;
    if(edge<0)rail.scrollLeft=n.offsetLeft;
    else if(edge+n.offsetWidth>rail.clientWidth)rail.scrollLeft=n.offsetLeft+n.offsetWidth-rail.clientWidth;
  }
  if(panel.contains(n)){
    const r=n.getBoundingClientRect(), top=panel.getBoundingClientRect().top, pad=innerHeight*.05;
    if(r.top<top+pad)panel.scrollTop+=r.top-top-pad;
    else if(r.bottom>innerHeight-pad)panel.scrollTop+=r.bottom-innerHeight+pad;
  }
}
let primeTimer, morePending=null, posters, movedAt=0;
function watchPosters(){
  if(typeof IntersectionObserver==='undefined')return;
  posters=new IntersectionObserver(changes=>{
    for(const {target:img,isIntersecting} of changes){
      if(!img.isConnected || playing)continue;
      if(isIntersecting){
        if(!img.hasAttribute('src'))img.src=img.dataset.url;
      }else if(img.hasAttribute('src'))img.removeAttribute('src');
    }
  },{root:panel,rootMargin:light?'25% 0px':'100% 0px'});
}
// Keep only the current poster eligible for preparation. Clicking OK transfers
// ownership to the player before the WebView can lose focus.
let primedUrl='';
function unprime(keep=false){
  if(primeTimer){clearTimeout(primeTimer);primeTimer=null}
  if(!keep && primedUrl && tv?.unprime)tv.unprime(primedUrl);
  primedUrl='';
}
function leaveGrid(playing=false){
  if(updating && tv?.stopRefreshHome)tv.stopRefreshHome(updating.id);
  updating=null;
  unprime(playing);
  if(morePending && tv)tv.closeSite();
  morePending=null;
}
function preparePoster(item,n){
  unprime();
  // Restoring focus after Back must not fetch the movie that just closed.
  if(item.url===lastPlayed)return;
  lastPlayed='';
  if(playing||light||combined||!tv?.prime)return;
  const now=Date.now(),fastScroll=now-movedAt<145;
  movedAt=now;
  primeTimer=setTimeout(()=>{
    primeTimer=null;
    if(playing || document.activeElement!==n || screen!=='catalog' || morePending || document.hidden)return;
    primedUrl=item.url;
    tv.prime(new URL(item.url).hostname,item.url,item.name);
  },fastScroll?340:n.slotIndex===0?100:160);
}
function schedule(item,n){
  preparePoster(item,n);
  if(light||catalog.lift||catalog.dashboard)return;
  if(!morePending && catalog.next && n.slotIndex>=catalog.entries.length-10 &&
     !catalog.label.startsWith('Поиск') && catalog.entries.length<300 && tv){
    const id=++request;
    morePending={id,url:catalog.next};
    tv.catalog(activeHost,catalog.next,'',id,false,false);
  }
}
function page(name){
  if(tv?.liftCatalog)$('#lift').textContent=activeHost===liftHost?'LordFilm':'Lift';
  if(name!=='catalog')lastPlayed='';
  leaveGrid();
  if(posters){posters.disconnect();posters=null;}
  screen=name;$('#library').hidden=kids||name!=='catalog';
  $('#domain').textContent='';

  panel.hidden=name==='home'; panel.textContent=''; panel.scrollTop=0;
}
let returnGrid=null, exitAt=0;
function home(){if(kids)return library('children');returnGrid=null;begin(0)}
function identity(item){
  const u=new URL(item.url);
  return u.hostname===liftHost?item.url:u.pathname+u.search;
}
let historyWarning=false;
function persist(key,value){
  if(putLocal(key,value))return true;
  if(key!=='recent'||!historyWarning)tv?.notice?.('Не удалось сохранить изменения. Проверьте свободное место');
  if(key==='recent')historyWarning=true;
  return false;
}
function forget(item){
  persist('recent',readLocal('recent',[]).filter(x=>identity(x)!==identity(item)));
  library(catalog.library);
}
function settings(){
  if(kids)return tv.profiles();
  if(combined){combined=null;tv.stopFind();tv.closeSite()}
  if(liftPending){tv.closeSite();restoreLiftOrigin()}
  if(screen==='loading'){tv.closeSite();task=null;if(!catalog?.entries)catalog=null}
  page('settings');el('h1','Настройки');
  el('h2','Экран и профили');
  focus(btn('Лёгкий режим · '+(light?'Вкл':'Выкл'),()=>{
    light=!light;tv.setLight(light);document.body.classList.toggle('light',light);settings();
  }));
  if(tv?.profiles){
    btn('Профиль · '+tv.profileName(),()=>tv.profiles());
    btn('Детский режим',()=>tv.childMode());
    btn('Ряды главной',layoutMenu);
    el('h2','Данные профиля');
    btn('Сохранить копию профиля',()=>tv.exportProfile(JSON.stringify(Object.fromEntries(
      ['favorites','recent','quick','queries','layout'].map(k=>[k,readLocal(k,k==='quick'?false:[])])))));
    btn('Восстановить профиль',()=>tv.importProfile());
  }
  btn('Диагностика',diagnostics);
  el('h2','Аккаунт и адреса LordFilm');
  const pin=tv.postHost();
  el('p',pin?'Последняя проверка зеркала · '+pin:'Проверяем адрес из поста Telegram каждый час');
  if(mirrors[0].last)el('p','Последний рабочий адрес · '+mirrors[0].last);
  btn('+ Добавить адрес',()=>tv.input(0));
  const accountHost=(activeHost!==liftHost&&activeHost)||mirrors[0].last||pin||hosts[0][0];
  if(accountHost)btn('Войти в LordFilm',()=>tv.login(accountHost));
  if(tv?.logout)btn('Выйти из всех зеркал',()=>tv.logout());
  for(const host of hosts[0])btn(host,()=>begin(0,host));
  const quick=readLocal('quick',false);
  btn('Сразу воспроизводить · '+(quick?'Да':'Нет'),()=>{persist('quick',!quick);settings()});
  btn('К фильмам',home);
}
$('#settings').onclick=settings;
let liftPending=null;
const liftHost='liftapp.ink';
if(tv?.liftCatalog)$('#lift').onclick=()=>combined?back():activeHost===liftHost?home():openLift();
function restoreLiftOrigin(){
  const origin=liftPending.origin;
  ({catalog,activeHost,previous,returnGrid}=origin);
  liftPending=null;
  return origin.index;
}
function openLift(type='film',number=1,query=''){
  if(playing)return;
  tv.closeSite();
  attempt=null;task=null;
  const id=++request;
  const label=query?'Поиск · '+query:type==='serial'?'Сериалы':type==='home'?'Новинки':'Фильмы';
  const from=catalog?.lift?catalog:null;
  const origin=liftPending?.origin||{catalog,activeHost,previous,returnGrid,index:lastFocus?.slotIndex||0};
  activeHost=liftHost;
  liftPending={id,type,number,query,label,from,origin};
  page('liftLoading');
  el('h1','Lift · '+label);
  focus(btn('Отмена',back));
  tv.liftCatalog(id,type,number,query);
  setTimeout(()=>{
    if(screen!=='liftLoading'||liftPending?.id!==id)return;
    tv.closeSite();
    liftResult(id,null);
  },15000);
}
function liftResult(id,data){
  if(combined?.lift===id)return collect('Lift',data);
  if(screen!=='liftLoading'||id!==liftPending?.id)return;
  const {type,number,query,label,from}=liftPending;
  if(!data){
    page('liftError');
    el('h1','Не удалось загрузить каталог Lift');
    focus(btn('Повторить',()=>openLift(type,number,query)));
    btn('Назад',back);
    return;
  }
  liftPending=null;
  if(!from)returnGrid=null;
  if(number===1)previous=query?from:null;
  const entries=number>1?from.entries.slice():[];
  const start=entries.length;
  appendUnique(entries,data.entries);
  catalog={lift:true,type,query,label,entries,next:entries.length>start?data.next:0};
  showCatalog(start);
}
$('#library').onclick=()=>library('recent');
function matchesFor(query,data){
  if(data.empty)return [];
  const normalize=s=>s.toLowerCase().replace(/ё/g,'е').replace(/[^a-zа-я0-9]+/g,' ').trim();
  const pattern=normalize(query), words=pattern.split(' ');
  // Some pages replace an empty result with popular films. Preserve searches
  // by original (Latin) title where cards may only show the localized name.
  const ranked=[];
  for(const item of data.entries){
    const title=normalize(item.name);
    const year=yearOf(item);
    if(/[а-я]/.test(pattern)&&!words.every(w=>title.includes(w)||(words.length>1&&w===year)))continue;
    const score=title===pattern?0:title.startsWith(pattern+' ')?1:title.includes(pattern)?2:3;
    ranked.push({item,score});
  }
  return ranked.sort((a,b)=>a.score-b.score).map(x=>x.item);
}
function added(i,host){
  hosts[0]=[host,...hosts[0].filter(h=>h!==host)];
  save();begin(0,host);
}
function begin(i,only=null){
  liftPending=null;returnGrid=null;activeHost='';
  opened=Date.now();source=0;previous=null;catalog=null;task=null;
  const token=++request;
  attempt={only,token,tried:new Set(),errors:[],hops:0,waiting:false,pending:false,forced:false};
  if(!only && tv.refreshMirror){
    checkPost(false);
    if(!tv.postHost() && !mirrors[0].last && hosts[0][0]===defaults[0][0]){
      waitForPost();
      setTimeout(()=>{
        if(attempt?.token===token && attempt.waiting && screen==='loading')nextHost();
      },3500);
      return;
    }
  }
  nextHost();
}
function checkPost(force){
  const token=attempt.token;
  attempt.pending=true;
  attempt.forced=force;
  tv.refreshMirror(token,force);
  setTimeout(()=>mirrorReady(token),12000);
}
function waitForPost(){
  attempt.waiting=true;
  page('loading');
  el('h1','Ищем актуальный адрес LordFilm');
  focus(btn('Добавить адрес',settings));
}
function nextHost(){
  const pin=tv.postHost(),last=mirrors[0].last;
  const preferred=pin && pin!==readLocal('checked-pin','')?[pin,last]:[last,pin];
  const options=attempt.only?[attempt.only]:[...preferred,...hosts[0]];
  // Link published in post 4. Resolve it again if a cached endpoint is offline.
  if(!attempt.only && tv.postEntry){
    const entry=tv.postEntry();
    if(!pin && !last && hosts[0][0]===defaults[0][0])options.unshift(entry);
    else options.splice(2,0,entry);
  }
  if(attempt.redirect){
    options.unshift(attempt.redirect);
    attempt.redirect=null;
    attempt.hops++;
  }
  const host=options.find(h=>h&&!attempt.tried.has(h));
  if(!host){
    if(!attempt.only && tv.refreshMirror && !attempt.forced && !attempt.pending)checkPost(true);
    if(attempt.pending)return waitForPost();
    return failure();
  }
  attempt.waiting=false;
  attempt.pin=pin;
  activeHost=host;
  attempt.tried.add(host);
  load('Главная',base(host),'',true,!!attempt.only||attempt.hops>0);
}
function load(label,url,query='',initial=false,fresh=false){
  const id=++request;
  leaveGrid();
  task={label,url,query,initial,id,time:initial?opened:Date.now()};
  const hit=!fresh && !query && label!=='Ещё' && cached(url);
  if(hit){
    screen='loading';
    result(hit,id,true);
    return;
  }
  if(label==='Ещё' && panel.querySelector('.more')){
    screen='loading';
    panel.querySelector('.more').textContent='Загружаем…';
  } else {
    page('loading');
    el('div','',panel,'loading');
    el('h1',query?'Ищем «'+query+'»':labels[source]+' · '+label);
    el('p','Загружаем каталог с '+activeHost);
    focus(btn('Отмена',back));
  }
  if(tv)tv.catalog(activeHost,url,query,id,initial,fresh);
}
function failure(){
  page('error');
  el('h1',labels[source]+' · Каталог недоступен');
  for(const error of attempt?.errors?.slice(-4)||[])el('p',error);
  if(!attempt?.errors?.length)el('p',task?.reason||'Проверьте подключение к интернету и повторите попытку.');
  const row=el('div','',panel,'row');
  focus(btn('Повторить',home,row));
  btn('Моя коллекция',()=>library('recent'),row);
  btn('Адреса',()=>settings(source),row);btn('Назад',back,row);
}
function stale(data){return !!data?.cachedAt && Date.now()-data.cachedAt>=180000}
function refreshHome(){
  if(playing||updating||!tv?.refreshHome||screen!=='catalog'||catalog?.label!=='Главная'||cached(base(activeHost)))return;
  updating={id:++request,host:activeHost,source};
  tv.refreshHome(activeHost,updating.id);
}
function appendUnique(entries,items){
  const seen=new Set(entries.map(x=>x.url));
  for(const item of items){
    if(seen.has(item.url))continue;
    seen.add(item.url);
    entries.push(item);
  }
}
function result(data,id,hit=false,reason=''){
  if(combined?.lord===id)return collect('LordFilm',data);
  if(updating && id===updating.id){
    const {host,source:i}=updating;updating=null;
    if(playing || screen!=='catalog' || host!==activeHost || i!==source ||
       data?.cachedAt || !verified(i,host,data))return;
    // Avoid reordering the row under the remote. Show the update on next open.
    remember(base(host),data);
    if(tv.storePage)tv.storePage(base(host),JSON.stringify(data));
    const m=mirrors[i];
    m.good[host]=Date.now();m.bad.delete(host);m.last=host;saveState(i,m);
    return;
  }
  if(morePending && id===morePending.id){
    const url=morePending.url;morePending=null;
    const focused=document.activeElement;
    if(screen==='catalog' && focused?.classList.contains('poster') && !primeTimer)
      preparePoster(catalog.entries[focused.slotIndex],focused);
    if(screen!=='catalog'||!catalog||catalog.next!==url||!data||!data.entries.length)return;
    const count=catalog.entries.length;
    appendUnique(catalog.entries,data.entries);
    catalog.next=count<catalog.entries.length && data.next!==url?data.next:'';
    const onMore=document.activeElement===panel.querySelector('.more');
    appendCards(count,onMore?count:-1);
    if(!data.cachedAt && tv.storePage)tv.storePage(url,JSON.stringify(data));
    return;
  }
  if(screen!=='loading' || !task || id!==task.id || (attempt && attempt.waiting))return;
  const m=mirrors[source], configured=hosts[source].includes(activeHost);
  const discovered=task.initial && !configured;
  const saved=stale(data);
  if(saved && (!task.initial || !configured || !verified(source,activeHost,data) ||
      Date.now()-data.cachedAt>=86400000)){
    return load(task.label,task.url,task.query,task.initial,true);
  }
  if(!data || (!data.entries.length && (task.initial || !data.empty)) ||
        (discovered && !(/lordfilm|лордфильм/i.test(data.brand) && data.entries.filter(x=>x.url?.startsWith(base(activeHost))).length>=3))){
    task.reason=reason||'Не удалось распознать каталог';
    if(task.initial || attempt.redirect){
      attempt.errors.push(activeHost+' · '+task.reason);
      m.bad.set(activeHost,Date.now()+300000);
      return nextHost();
    }
    return failure();
  }
  metric(task.query?'Поиск':hit?'Каталог из памяти':data.cachedAt?'Каталог с диска':'Получение каталога',task.time);
  if(task.initial && !hit && !data.cachedAt){
    if(verified(source,activeHost,data))m.good[activeHost]=Date.now();
    
    m.bad.delete(activeHost);
    if(data.canonical && belongs(source,activeHost)){
      try{
        const u=new URL(data.canonical);
        if(u.protocol==='https:' && !u.username && !u.password && !u.port &&
           u.hostname!==activeHost && mirrorFamily(activeHost)===mirrorFamily(u.hostname)){
          m.proposals.canonical=[u.hostname];saveState(source,m);
        }
      }catch(e){}
    }
  }
  if(!hit && !task.query && task.label!=='Ещё'){
    remember(task.url,data);
    if(!data.cachedAt && tv && tv.storePage)tv.storePage(task.url,JSON.stringify(data));
  }
  if(task.initial || !catalog){
    catalog={films:data.films,series:data.series,account:data.account,search:data.search,stale:saved};
  }
  if(!saved&&(task.initial||task.label==='Фильмы') && data.entries.length){
    m.last=activeHost;
    saveState(source,m);
    putLocal('checked-pin',attempt.pin);
  }
  const more=task.label==='Ещё';
  if(!more){
    if(task.label==='Главная')previous=null;
    else if(catalog.entries && catalog.dashboard)previous=catalog;
    catalog={...catalog,fresh:null,freshNext:null,dashboard:task.label==='Главная'&&!task.query,label:task.query?'Поиск · '+task.query:task.label,entries:[]};
  }
  const count=catalog.entries.length;
  const entries=task.query?matchesFor(task.query,data):data.entries;
  appendUnique(catalog.entries,entries);
  catalog.next=data.next!==task.url && catalog.entries.length>count?data.next:'';
  catalog.account=catalog.account||data.account;
  if(more && panel.querySelector('.grid')){screen='catalog';appendCards(count)}else showCatalog(count);
  if(saved)refreshHome();
}
function dashboard(index){
  const anchor=catalog.entries[index];
  const rail=catalog.rails?.[index];
  const fresh=catalog.fresh||catalog.entries;
  if(fresh.length>(light?6:12)||catalog.next||catalog.freshNext){
    const from=catalog;
    btn('Весь список',()=>{
      previous=catalog;
      catalog={...from,dashboard:false,label:'Каталог',entries:fresh.slice(),next:from.freshNext||from.next};
      showCatalog();
    },panel.querySelector('nav'));
  }
  const limit=light?6:12;
  const order=layoutOrder();
  const rows=[
    ['Продолжить',readLocal('recent',[]).filter(x=>!x.finished)],
    ['Новые серии',newEpisodes()],
    ['Сейчас в каталоге',fresh],
    ['Избранное',readLocal('favorites',[])]
  ].filter(row=>row[1].length&&order.includes(row[0])).sort((a,b)=>order.indexOf(a[0])-order.indexOf(b[0]));
  if(!rows.length)rows.push(['Сейчас в каталоге',fresh]);
  catalog={...catalog,fresh,freshNext:catalog.freshNext||catalog.next,next:'',entries:rows.flatMap(row=>row[1].slice(0,limit))};
  catalog.rails=rows.flatMap(([label,items])=>items.slice(0,limit).map(()=>label));
  const grid=el('div','',panel,'grid');
  appendCards(0,-1);
  const cards=Array.from(grid.children);
  grid.className='shelves';
  rows.forEach(([label,items])=>{
    el('h3',label,grid);
    const line=el('div','',grid,'rail');
    for(const card of cards.splice(0,Math.min(items.length,limit)))line.appendChild(card);
  });
  const targets=grid.querySelectorAll('.poster');
  if(rail&&anchor){
    const same=x=>identity(x)===identity(anchor);
    const exact=catalog.entries.findIndex((x,i)=>catalog.rails[i]===rail&&same(x));
    const fallback=exact<0?catalog.entries.findIndex(same):exact;
    index=fallback<0?Math.min(index,targets.length-1):fallback;
  }
  focus(targets[index]||targets[0]||panel.querySelector('nav button'));
}
function showCatalog(index=0){
  page('catalog');watchPosters();
  const nav=el('nav');
  const tab=(label,url)=>btn(label,()=>load(label,url,'',false,catalog.label===label),nav,catalog.label===label?'active':'');
  if(kids){
    btn('Для детей',home,nav);
    btn('Выйти с PIN',()=>tv.profiles(),nav);
    el('h2','Для детей');el('div','',panel,'grid');appendCards(0,index);return;
  }
  btn('Поиск',()=>tv.input(-2),nav);
  if(tv?.voice)btn('Голос',()=>tv.voice(),nav);
  if(readLocal('queries',[]).length)btn('Запросы',queries,nav);
  if(!catalog.dashboard&&!catalog.filtered&&!catalog.library&&catalog.entries.length)btn('Фильтры',filters,nav);
  if(catalog.filtered)btn('Сбросить',back,nav);
  else if(catalog.all){
    el('small',catalog.status+' · '+catalog.entries.length,nav);
    btn('Назад',back,nav);
  }else if(catalog.library){
    for(const [id,title] of Object.entries(shelves))
      btn(title,()=>library(id),nav,catalog.library===id?'active':'');
    if(tv?.episodes)btn('Проверить серии',()=>checkEpisodes(true),nav);
  }else{
  if(catalog.lift){
    for(const [type,label] of [['home','Новинки'],['film','Фильмы'],['serial','Сериалы']])
      btn(label,()=>openLift(type),nav,label===catalog.label?'active':'');

  }else{
  tab('Главная',base(activeHost));
  if(catalog.films)tab('Фильмы',catalog.films);
  if(catalog.series)tab('Сериалы',catalog.series);

  if(!readLocal('favorites',[]).length)el('small','Удерживайте OK для ★',nav);
  }
  const recent=readLocal('recent',[]).filter(x=>!x.finished);
  if(recent.length&&!catalog.dashboard)btn('Продолжить',showRecent,nav,catalog.label==='Продолжить'?'recent active':'recent');
  }
  el('h2',catalog.label);
  if(catalog.dashboard)return dashboard(index);
  el('div','',panel,'grid');
  appendCards(0,index);
}
const shelves={recent:'Продолжить',favorites:'Избранное',history:'История'};
function shelfEntries(id){
  return readLocal(['favorites','children'].includes(id)?id:'recent',[]).filter(x=>id!=='recent'||!x.finished);
}
function library(id,index=0){
  if(kids)id='children';
  if(catalog?.entries&&!catalog.library)returnGrid={catalog,activeHost,previous,index:lastFocus?.slotIndex||0};
  previous=null;activeHost='';
  const entries=shelfEntries(id);
  catalog={library:id,label:shelves[id]||'Для детей',entries,next:''};
  showCatalog(index);
}
function favorite(){
  if(kids)return;
  const n=document.activeElement;
  if(screen!=='catalog'||!n||!n.classList.contains('poster'))return;
  toggleFavorite(catalog.entries[n.slotIndex],n);
}
function toggleFavorite(item,n){
  const list=readLocal('favorites',[]);
  const rest=list.filter(x=>identity(x)!==identity(item)),add=rest.length===list.length;
  if(add)rest.unshift({...item,source:item.source??source});
  if(!persist('favorites',rest))return;
  tv.notice(add?'Добавлено в избранное':'Удалено из избранного');
  if(!n)return;
  if(catalog.dashboard)return showCatalog(n.slotIndex);
  if(catalog.library==='favorites')return library('favorites',Math.max(0,Math.min(n.slotIndex,rest.length-1)));
  const art=n.querySelector('.art');
  if(add)el('span','★',art,'star');else art.querySelector('.star')?.remove();
}
function progressFor(url,percent){
  const list=readLocal('recent',[]);
  const item=list.find(x=>x.url===url);
  if(!item||item.finished)return;
  if(item.percent===percent)return;
  item.percent=percent;persist('recent',list);
}
function chooseSource(url){
  if(kids)return home();
  if(!catalog)return;
  const i=catalog.entries.findIndex(x=>x.url===url||x.alternatives?.some(y=>y.url===url));
  if(i<0)return;
  if(catalog.entries[i].alternatives?.length)return details(i);
  if(screen!=='catalog')showCatalog(i);
  search(catalog.entries[i].name,true);
}
function watched(url,episode='',finished=false){
  if(!catalog?.entries)return;
  const parent=catalog.entries.find(x=>x.url===url||x.alternatives?.some(y=>y.url===url));
  const item=parent?.url===url?parent:parent?.alternatives?.find(x=>x.url===url);
  if(!item)return;
  const recent=readLocal('recent',[]);
  const old=recent.find(x=>identity(x)===identity(item));
  const percent=finished?100:old?.episode===episode&&!old.finished?old.percent:0;
  persist('recent',[{provider:labels[source],...item,source:item.source??source,episode,finished,percent},
    ...recent.filter(x=>identity(x)!==identity(item))].slice(0,300));
  if(screen!=='catalog'||catalog.library||catalog.all||catalog.dashboard)return;
  if(finished){
    if(!readLocal('recent',[]).some(x=>!x.finished))panel.querySelector('.recent')?.remove();
    return;
  }
  if(!panel.querySelector('.recent') && screen==='catalog'){
    const nav=panel.querySelector('nav');
    if(nav){
      btn('Продолжить',()=>showRecent(),nav,'recent');
    }
  }
}
function showRecent(){
  library('recent');
}
let detailIndex=0;
function playItem(item){
  if(playing)return;
  playing=true;lastPlayed=item.url;
  leaveGrid(true);
  const backup=item.alternatives?.find(x=>x.provider==='Lift');
  if(backup&&tv.playWithBackup)return tv.playWithBackup(item.url,item.name,backup.url);
  tv.play(new URL(item.url).hostname,item.url,item.name);
}
function ratingOf(x){
  const value=parseFloat(String(x.rating||x.info?.match(/КП\s*([\d.,]+)/)?.[1]||'').replace(',','.'));
  return value>0&&value<=10?value:0;
}
function details(index){
  detailIndex=index;
  const item=catalog.entries[index];
  page('details');
  const box=el('div','',panel,'detail');
  if(item.image?.startsWith('https://'))el('img','',box).src=item.image;
  const body=el('div','',box);
  el('h1',item.name,body);
  const rating=ratingOf(item);
  el('small',[item.info,item.genre,rating&&!item.info?.includes('КП')?'КП '+rating:'',item.episode].filter(Boolean).join(' · '),body);
  const row=el('div','',body,'row');
  const opts=[item,...(item.alternatives||[])];
  opts.forEach((x,i)=>{
    const b=btn('▶ '+(opts.length===1?'Смотреть':x.provider),()=>playItem(x),row);
    if(!i)focus(b);
  });
  if(kids){btn('Назад',back,row);return}
  const children=readLocal('children',[]);
  const rest=children.filter(x=>x.url!==item.url);
  const allow=rest.length===children.length;
  if(tv?.profiles)btn(allow?'Разрешить детям':'Убрать у детей',()=>{
    if(persist('children',allow?[{...item,alternatives:[]},...rest]:rest))details(index);
  },row);
  const starred=readLocal('favorites',[]).some(x=>identity(x)===identity(item));
  btn(starred?'★ Убрать':'☆ В избранное',()=>{
    toggleFavorite(item);
    if(catalog.library==='favorites')return library('favorites',index);
    details(index);
  },row);
  if(['history','recent'].includes(catalog.library))btn('Убрать из истории',()=>forget(item),row);
  btn('Назад',back,row);
  if(item.description&&item.description.trim()!==item.name.trim())el('p',item.description.slice(0,600),body);
}
function filters(){
  page('filters');el('h1','Фильтры по загруженным карточкам');
  focus(btn('Все',back));
  const select=(title,entries)=>{
    btn(title+' · '+entries.length,()=>{
      catalog={filtered:true,from:catalog,label:title,entries};showCatalog();
    });
  };
  const rows=catalog.entries;
  const seen=new Set(readLocal('recent',[]).filter(x=>x.finished).map(identity));
  select('Скрыть просмотренные',rows.filter(x=>!seen.has(identity(x))));
  for(const [name,value] of [['Сначала новые',yearOf],['По рейтингу',ratingOf]]){
    btn(name,()=>{catalog={filtered:true,from:catalog,label:name,entries:rows.slice().sort((a,b)=>(+value(b)||0)-(+value(a)||0))};showCatalog()});
  }
  const years=new Map(),genres=new Map(),rated=[[],[]];
  const add=(groups,key,x)=>{
    if(!key)return;
    if(!groups.has(key))groups.set(key,[]);
    groups.get(key).push(x);
  };
  let hasRatings=false;
  for(const x of rows){
    add(years,yearOf(x),x);
    for(const genre of new Set((x.genre||'').toLowerCase().split(/[,/]/).map(g=>g.trim())))add(genres,genre,x);
    const rating=ratingOf(x);
    if(rating)hasRatings=true;
    if(rating>=7)rated[0].push(x);
    if(rating>=8)rated[1].push(x);
  }
  if(hasRatings)rated.forEach((items,i)=>select('КП от '+(7+i),items));
  for(const year of [...years.keys()].sort().reverse())select(year,years.get(year));
  for(const genre of [...genres.keys()].sort())select(genre,genres.get(genre));
  if(!years.size&&!genres.size&&!hasRatings)el('p','Источник не указал год, жанр или рейтинг.');
}
function progressState(item,progress){
  for(const candidate of [item,...(item.alternatives||[])]){
    const state=progress.get(identity(candidate));
    if(state?.finished||state?.percent)return state;
  }
}
function appendCards(start,index=start){
  const nav=panel.querySelector('nav'), heading=panel.querySelector('h2'), grid=panel.querySelector('.grid');
  const more=panel.querySelector('.more');
  if(more)more.remove();
  const frag=document.createDocumentFragment();
  const section=catalog.label;
  const stars=new Set(readLocal('favorites',[]).map(identity));
  const progress=new Map(readLocal('recent',[]).map(x=>[identity(x),x]));
  catalog.entries.slice(start).forEach((item,offset)=>{
    const n=btn('',()=>{
      if(playing)return;
      if(!catalog.library&&!catalog.localSearch&&readLocal('quick',false))return playItem(item);
      details(n.slotIndex);
    },frag,'poster');
    n.slotIndex=start+offset;
    n.onfocus=()=>{heading.textContent=item.name+(item.info?'  ·  '+item.info:'');schedule(item,n)};
    n.onblur=()=>{unprime();heading.textContent=section};
    const art=el('div','',n,'art');
    if(item.image && item.image.startsWith('https://')){
      const img=el('img','',art);
      img.alt='';img.loading=n.slotIndex<(light?2:5)?'eager':'lazy';img.decoding='async';
      if(n.slotIndex<(light?2:5))img.fetchPriority='high';
      let retried=false;
      img.onerror=()=>{
        if(playing){img.dataset.paused='1';return}
        if(retried){img.onerror=null;img.replaceWith(document.createTextNode(item.name[0]));return}
        retried=true;
        setTimeout(()=>{
          if(!img.isConnected)return;
          if(playing)img.dataset.paused='1';else img.src=item.image;
        },900);
      };
      img.dataset.url=item.image;
      if(posters)posters.observe(img);
      if(!posters || n.slotIndex<(light?2:5))img.src=item.image;
    }else art.textContent=item.name[0];
    el('span',item.name,n,'title');
    const state=progressState(item,progress);
    if(state?.finished||state?.percent){
      const bar=el('span','',art,'progress');
      bar.style.width=(state.finished?100:state.percent)+'%';
    }
    if(stars.has(identity(item)))el('span','★',art,'star');
    const provider=item.provider||labels[item.source??(belongs(1,new URL(item.url).hostname)?1:0)];
    el('small',catalog.library?[provider,item.episode,item.finished?'✓':''].filter(Boolean).join(' · '):
      catalog.all?[provider,item.info].filter(Boolean).join(' · '):item.info,n,catalog.all?'source-tag':'');
  });
  grid.appendChild(frag);
  if(!catalog.entries.length)el('p',kids?'Взрослый может открыть карточку фильма и выбрать «Разрешить детям».':catalog.library?'Пока пусто. Удерживайте OK на постере, чтобы добавить в избранное.':'Ничего не найдено. Попробуйте другое название.');
  if(catalog.next)btn('Показать ещё',()=>catalog.lift?openLift(catalog.type,catalog.next,catalog.query):load('Ещё',catalog.next),panel,'more');
  if(index>=0)focus(grid.children[index]||grid.lastElementChild||nav.firstChild);
}
let combined=null;
function yearOf(x){
  return String(x.year||x.info||'').match(/\b(?:19|20)\d{2}\b/)?.[0]
    || x.name?.match(/\(((?:19|20)\d{2})\)\s*$/)?.[1]||'';
}
function mergeTitles(items){
  const map=new Map();
  for(const item of items){
    const year=yearOf(item);
    const title=item.name.toLowerCase().replace(/ё/g,'е').replace(/\s*\(\d{4}\)$/,'').trim();
    const key=year?title+'|'+year:identity(item);
    const match=map.get(key);
    if(!match)map.set(key,{...item,alternatives:[]});
    else if(match.provider===item.provider&&match.url!==item.url)map.set(item.url,{...item,alternatives:[]});
    else if(match.provider!==item.provider&&!match.alternatives.some(x=>x.url===item.url)){
      match.alternatives.push(item);
      if(!ratingOf(match)&&ratingOf(item))match.rating=ratingOf(item);
      if(!match.genre)match.genre=item.genre;
      if(!match.image)match.image=item.image;
      if(!match.description||match.description.trim()===match.name.trim())match.description=item.description;
    }
  }
  return [...map.values()];
}
function collect(provider,data){
  const job=combined;
  job.rows[provider]=data?.entries?matchesFor(job.query,data).map(x=>({...x,provider})):null;
  if(Object.keys(job.rows).length===2)return finishSearch(job);
  if(job.rows[provider]?.length){
    job.preview=catalog={all:true,originIndex:job.index,label:'Поиск · '+job.query,entries:mergeTitles(job.rows[provider]),
      from:job.from,status:provider+' · ищем ещё…'};
    showCatalog();
  }
}
function finishSearch(job){
  if(combined!==job)return;
  combined=null;tv.stopFind();tv.closeSite();
  const names=['LordFilm','Lift'];
  const missing=names.filter(name=>!job.rows[name]);
  const entries=mergeTitles(names.flatMap(name=>job.rows[name]||[]));
  if(job.preview&&(catalog!==job.preview||screen!=='catalog'||playing)){
    job.preview.status='Результаты первого источника';return;
  }
  const positions=new Map((job.preview?.entries||[]).map((x,i)=>[x.url,i]));
  const rank=x=>Math.min(...[x,...x.alternatives].map(y=>positions.get(y.url)??entries.length));
  entries.sort((a,b)=>rank(a)-rank(b));
  catalog={all:true,originIndex:job.index,label:'Поиск · '+job.query,entries,from:job.from,
    status:missing.length?'Нет ответа от '+missing.join(', '):'LordFilm и Lift'};
  showCatalog(job.preview?lastFocus?.slotIndex||0:0);
}
function search(query,all=false){
  if(kids)return;
  query=query.trim().slice(0,100);
  if(!query)return;
  if(combined){combined=null;tv.stopFind();tv.closeSite()}
  persist('queries',[query,...readLocal('queries',[]).filter(x=>x!==query)].slice(0,12));
  const origin=catalog?.localSearch?catalog.from:catalog;
  if(origin?.library){
    const term=query.toLowerCase();
    const entries=shelfEntries(origin.library).filter(x=>x.name.toLowerCase().includes(term));
    catalog={filtered:true,localSearch:true,from:origin,label:query,entries};return showCatalog();
  }
  if(all&&screen==='catalog'){
    const job=combined={from:catalog,index:lastFocus?.slotIndex||0,query,lord:++request,lift:++request,rows:{}};
    page('finding');el('h1','Ищем «'+query+'»');focus(btn('Отмена',back));
    tv.liftCatalog(job.lift,'film',1,query);
    tv.find(activeHost&&activeHost!==liftHost?activeHost:mirrors[0].last||hosts[0][0],query,job.lord);
    setTimeout(()=>finishSearch(job),12000);return;
  }
  if(screen!=='catalog'||catalog.library)return;
  if(catalog.lift)return openLift(catalog.type,1,query);
  load('Поиск',base(activeHost),query);
}
function back(){
  if(kids&&screen==='catalog')return tv.exit();
  if(screen==='layout')return settings();
  if(screen==='details'){
    if(catalog.library)return library(catalog.library,detailIndex);
    return showCatalog(detailIndex);
  }
  if(screen==='catalog'&&catalog?.filtered){catalog=catalog.from;return showCatalog()}
  if(combined){catalog=combined.from;const index=combined.index;combined=null;tv.stopFind();tv.closeSite();return showCatalog(index)}
  if(screen==='catalog'&&catalog?.all){const index=catalog.originIndex;catalog=catalog.from;return showCatalog(index)}
  if(screen==='liftLoading'||screen==='liftError'){
    tv.closeSite();
    const index=restoreLiftOrigin();
    if(!catalog)return home();
    return showCatalog(index);
  }
  if(screen==='catalog'&&catalog?.library&&returnGrid){
    const r=returnGrid;returnGrid=null;catalog=r.catalog;activeHost=r.activeHost;previous=r.previous;return showCatalog(r.index);
  }
  if(screen==='catalog'&&catalog?.lift){
    if(previous){catalog=previous;previous=null;return showCatalog()}
    return home();
  }
  if(screen==='remove')return settings();
  if(screen==='loading'&&task?.label!=='Ещё'){
    tv.closeSite();task=null;if(!catalog)attempt=null;
    if(catalog)return showCatalog();
    page('error');focus(btn('Загрузить каталог',home));btn('Моя коллекция',()=>library('recent'));return;
  }
  if(screen==='error'||(screen==='catalog'&&!previous&&!catalog.library&&['Главная','Фильмы'].includes(catalog.label))){
    if(Date.now()-exitAt<2000)return tv.exit();
    exitAt=Date.now();return tv.notice('Нажмите Назад ещё раз для выхода');
  }
  if(screen==='diagnostics')return settings();

  if(tv && screen==='loading'){
    tv.closeSite();
    if(task && task.label==='Ещё' && panel.querySelector('.more')){
      screen='catalog';panel.querySelector('.more').textContent='Показать ещё';return;
    }
  }
  if(screen==='catalog' && previous && catalog.label!=='Главная'){
    catalog=previous; previous=null;showCatalog();
  }else if(catalog && screen!=='catalog')showCatalog();
  else home();
}
function key(code){
  const cur=document.activeElement;
  if(screen==='loading' && task && task.label==='Ещё')return;
  if(cur && cur.classList.contains('poster')){
    if(code===23){lastFocus=cur;return cur.click()}
    const cells=cur.parentNode.children, cols=matchMedia('(max-aspect-ratio:3/2)').matches?4:5;
    if(catalog.dashboard){
      const lines=Array.from(panel.querySelectorAll('.rail'));
      const row=lines.indexOf(cur.parentNode), col=Array.from(cells).indexOf(cur);
      if(code===21||code===22)return focus(cells[col+(code===21?-1:1)]);
      if(code===19&&row===0)return focus(panel.querySelector('nav button'));
      const line=lines[row+(code===19?-1:1)];
      if(line)return focus(line.children[Math.min(col,line.children.length-1)]);
      return;
    }
    const pos=cur.slotIndex, col=pos%cols;
    if(code===21 && col)return focus(cells[pos-1]);
    if(code===22 && col<cols-1)return focus(cells[pos+1]);
    if(code===19 && pos>=cols)return focus(cells[pos-cols]);
    if(code===20){
      if(pos+cols-col<cells.length)return focus(cells[Math.min(pos+cols,cells.length-1)]);
      return focus(panel.querySelector('.more'));
    }
    if(code!==19)return;
  }
  const all=Array.from(document.querySelectorAll('button:not(.poster)')).filter(b=>b.offsetWidth);
  if(screen==='catalog'){
    const posts=panel.querySelector('.grid,.rail')?.children||[];
    const cols=matchMedia('(max-aspect-ratio:3/2)').matches?4:5;
    if(cur.classList.contains('more') && code===19)return focus(posts[Math.floor((posts.length-1)/cols)*cols]);
    for(let i=0;i<Math.min(cols,posts.length);i++)all.push(posts[i]);
  }
  if(!all.includes(cur))return focus(all[1]||all[0]);
  if(code===23){lastFocus=cur;return cur.click()}
  const vertical=code===19||code===20,sign=code===19||code===21?-1:1;
  const rect=n=>{
    const r=n.getBoundingClientRect();return [r.left+r.width/2,r.top+r.height/2];
  };
  const [x,y]=rect(cur);let best,score=Infinity;
  // Do not jump to the fixed gear icon through a scrolled row of posters.
  const insideList=panel.contains(cur) && panel.scrollTop>1;

  for(const b of all){
    if(b.id==='settings' && (insideList || screen==='loading' || cur.classList.contains('poster')))continue;
    const [tx,ty]=rect(b);
    const along=sign*(vertical?ty-y:tx-x), across=Math.abs(vertical?tx-x:ty-y);
    if(along<innerHeight*.04 || (!vertical && across>innerHeight*.055))continue;
    const weight=along+across*(vertical ? .68 : 2);
    if(weight<score){score=weight;best=b}
  }
  if(best){
    focus(best);
  }
}
document.onkeydown=e=>{
  const code={ArrowUp:19,ArrowDown:20,ArrowLeft:21,ArrowRight:22,Enter:23}[e.key];
  if(code){e.preventDefault();key(code)}
  if(e.key==='Escape')back();
};

function queries(){
  page('queries');el('h1','Последние запросы');
  for(const q of readLocal('queries',[]))btn(q,()=>{back();search(q,true)});
  btn('Очистить',()=>{persist('queries',[]);back()});focus(panel.querySelector('button'));
}
const rowsAvailable=['Продолжить','Новые серии','Сейчас в каталоге','Избранное'];
function layoutOrder(){
  const order=readLocal('layout',[]);
  return order[0]==='@none'?[]:order.length?order:rowsAvailable;
}
function layoutMenu(){
  page('layout');el('h1','Ряды главной');
  const order=layoutOrder();
  const saveOrder=a=>{persist('layout',a.length?a:['@none']);layoutMenu()};
  for(const name of [...order,...rowsAvailable.filter(n=>!order.includes(n))]){
    const rest=order.filter(x=>x!==name);
    const row=el('div','',panel,'row');
    btn(name+' · '+(order.includes(name)?'Скрыть':'Показать'),()=>saveOrder(order.includes(name)?rest:[...order,name]),row);
    btn('Наверх',()=>saveOrder([name,...rest]),row);
  }
  btn('Сбросить',()=>saveOrder(rowsAvailable));focus(panel.querySelector('button'));
}
function trackedShows(){
  const watched=readLocal('recent',[]).filter(x=>x.episode);
  const known=new Set(watched.map(identity));
  return watched.concat(readLocal('favorites',[]).filter(x=>!known.has(identity(x))));
}
function episodeNumber(label){
  const pair=/^С(\d+) · Э(\d+)$/.exec(label);
  return pair?Number(pair[1])*100000+Number(pair[2]):-1;
}
function newEpisodes(rows=trackedShows(),updates=readLocal('episodes',{})){
  return rows.filter(x=>{
    const row=updates[x.url];
    if(!row)return false;
    const watched=episodeNumber(x.episode),base=watched>=0?watched:episodeNumber(row.first);
    return base>=0&&episodeNumber(row.last)>base;
  }).map(x=>({...x,info:'Доступна '+updates[x.url].last}));
}
function checkEpisodes(force=false){
  if(!tv?.episodes||kids)return;
  const tracked=trackedShows();
  const rows=force?tracked:tracked.slice(0,12);
  if(!rows.length){if(force)tv.notice('Нет сериалов в истории или избранном');return}
  tv.episodes(JSON.stringify(rows.map(x=>x.url)),force);
}
function episodeResults(data,force){
  const updates=readLocal('episodes',{});
  const rows=trackedShows(),tracked=new Set(rows.map(x=>x.url));
  const visible=!playing&&screen==='catalog'&&catalog.dashboard&&layoutOrder().includes('Новые серии');
  const signature=()=>JSON.stringify(newEpisodes(rows,updates).slice(0,light?6:12).map(x=>[x.url,x.info]));
  const before=visible&&signature();
  let changed=false;
  for(const url of Object.keys(updates))if(!tracked.has(url)){delete updates[url];changed=true}
  for(const [url,last] of Object.entries(data)){
    if(!tracked.has(url)||episodeNumber(last)<0)continue;
    const old=updates[url];
    const first=episodeNumber(old?.first)>=0?old.first:last;
    if(old?.first!==first||old.last!==last){updates[url]={first,last};changed=true}
  }
  if(changed&&!persist('episodes',updates))return;
  if(force)tv.notice('Получены серии · '+Object.keys(data).length+' из '+tracked.size+'   Новые серии · '+newEpisodes(rows,updates).length);
  if(visible&&changed&&before!==signature())showCatalog(lastFocus?.slotIndex||0);
}
const backupKeys=['recent','favorites','quick','queries','layout','episodes'];
const journalKey=storageKey('recent')+':restore';
function rollbackLibrary(values){
  backupKeys.forEach((name,i)=>{
    const key=storageKey(name);
    if(values[i]==null)localStorage.removeItem(key);else localStorage.setItem(key,values[i]);
  });
}
function recoverLibrary(){
  const raw=localStorage.getItem(journalKey);
  if(!raw)return;
  const {token,values}=JSON.parse(raw);
  if(tv.lastRestore()!==token)rollbackLibrary(values);
  localStorage.removeItem(journalKey);
}
if(!kids&&tv?.lastRestore){
  try{recoverLibrary()}catch(e){tv.notice('Не удалось завершить восстановление')}
}
if(kids){
  $('#lift').hidden=true;$('#lift').onclick=null;
  $('#settings').onclick=()=>tv.profiles();
}
home();
if(tv?.episodes&&!kids){
  const refresh=()=>{if(!playing&&!document.hidden)checkEpisodes()};
  setTimeout(refresh,15000);setInterval(refresh,6*3600000);
}
function restoreBackup(raw,token){
  if(kids)return false;
  let values;
  try{
    const data=JSON.parse(raw);
    const trusted=new Set([...hosts[0],mirrors[0].last,tv?.postHost?.()].filter(Boolean));
    const replacement=mirrors[0].last||tv?.postHost?.()||defaults[0][0];
    const safe=(item,nested=false)=>{
      if(!item||typeof item.name!=='string'||!item.name.trim()||typeof item.url!=='string')return false;
      if(['info','genre','image','episode','provider'].some(k=>item[k]!=null&&typeof item[k]!=='string'))return false;
      if(['year','rating'].some(k=>item[k]!=null&&!['string','number'].includes(typeof item[k])))return false;
      if(item.finished!=null&&typeof item.finished!=='boolean'||item.percent!=null&&
         (!Number.isFinite(item.percent)||item.percent<0||item.percent>100))return false;
      if(item.alternatives!=null&&(nested||!Array.isArray(item.alternatives)||!item.alternatives.every(x=>safe(x,true))))return false;
      const u=new URL(item.url);
      if(!item.url.startsWith('https://')||u.username||u.password||u.port)return false;
      if(u.hostname===liftHost||belongs(0,u.hostname)||trusted.has(u.hostname))return true;
      // Preserve the path, never contact an unknown host supplied by a backup.
      if(!/^(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?[.])?lordfilm[0-9]*[.][a-z]{2,20}$/.test(u.hostname))return false;
      u.hostname=replacement;
      item.url=u.href;
      return true;
    };
    for(const key of ['recent','favorites']){
      if(!Array.isArray(data[key])||!data[key].every(x=>safe(x)))return false;
    }
    if(!Array.isArray(data.queries)||data.queries.length>12||
       !data.queries.every(x=>typeof x==='string'&&x.trim()&&x.length<=100)||
       !Array.isArray(data.layout)||new Set(data.layout).size!==data.layout.length||
       !(data.layout.length===1&&data.layout[0]==='@none'||data.layout.every(x=>rowsAvailable.includes(x)))||
       typeof data.quick!=='boolean')return false;
    values=backupKeys.map(k=>localStorage.getItem(storageKey(k)));
    // Keep an undo record until Android has committed the matching player state.
    if(token)localStorage.setItem(journalKey,JSON.stringify({token,values}));
    for(const k of backupKeys)localStorage.setItem(storageKey(k),JSON.stringify(k==='episodes'?{}:data[k]));
    if(token&&!tv.finishRestore(token))throw Error('player');
  }catch(e){
    try{
      if(values)rollbackLibrary(values);
      if(token)localStorage.removeItem(journalKey);
    }catch(ignore){} // Recover from the journal on the next launch.
    return false;
  }
  if(token)try{localStorage.removeItem(journalKey)}catch(ignore){}
  return true;
}
