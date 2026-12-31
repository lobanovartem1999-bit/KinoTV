'use strict';
const $=s=>document.querySelector(s), panel=$('#panel'), tv=window.Kino;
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
  if(catalog?.stale)refreshHome();
  if(screen==='catalog' && catalog?.library){
    const row=readLocal(catalog.library==='favorites'?'favorites':'recent',[]);
    const id=catalog.entries[lastFocus?.slotIndex]?.url;
    const pos=row.filter(x=>catalog.library!=='recent'||!x.finished).findIndex(x=>x.url===id);
    return library(catalog.library,Math.max(0,pos));
  }
  if(lastFocus && lastFocus.offsetWidth) focus(lastFocus) }
function focus(n){
  if(!n)return;
  lastFocus=n;
  n.focus({preventScroll:true});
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
  },{root:panel,rootMargin:light?'60% 0px':'150% 0px'});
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
  if(playing||light||!tv?.prime)return;
  const now=Date.now(),fastScroll=now-movedAt<145;
  movedAt=now;
  primeTimer=setTimeout(()=>{
    primeTimer=null;
    if(playing || document.activeElement!==n || screen!=='catalog' || morePending || document.hidden)return;
    primedUrl=item.url;
    tv.prime(new URL(item.url).hostname,item.url,item.name);
  },fastScroll?165:n.slotIndex===0?0:40);
}
function schedule(item,n){
  preparePoster(item,n);
  if(light)return;
  if(!morePending && catalog.next && n.slotIndex>=catalog.entries.length-10 &&
     !catalog.label.startsWith('Поиск') && catalog.entries.length<300 && tv){
    const id=++request;
    morePending={id,url:catalog.next};
    tv.catalog(activeHost,catalog.next,'',id,false,false);
  }
}
function page(name){
  if(name!=='catalog')lastPlayed='';
  leaveGrid();
  if(posters){posters.disconnect();posters=null;}
  screen=name;$('#library').hidden=name!=='catalog';
  $('#domain').textContent=name==='catalog'?activeHost:'';

  panel.hidden=name==='home'; panel.textContent=''; panel.scrollTop=0;
}
function home(){begin(0)}
function settings(){
  if(screen==='loading'){tv.closeSite();task=null;catalog=null}
  page('settings');el('h1','Аккаунт и адреса LordFilm');
  const pin=tv.postHost();
  el('p',pin?'Последняя проверка зеркала · '+pin:'Проверяем адрес из поста Telegram каждый час');
  if(mirrors[0].last)el('p','Последний рабочий адрес · '+mirrors[0].last);
  focus(btn('+ Добавить адрес',()=>tv.input(0)));
  const accountHost=activeHost||mirrors[0].last||pin||hosts[0][0];
  if(accountHost)btn('Войти в LordFilm',()=>tv.login(accountHost));
  if(tv?.logout)btn('Выйти из всех зеркал',()=>tv.logout());
  for(const host of hosts[0])btn(host,()=>begin(0,host));
  btn('К фильмам',home);
}
$('#settings').onclick=settings;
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
    if(/[а-я]/.test(pattern)&&!words.every(w=>title.includes(w)))continue;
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
  btn('Адреса',()=>settings(source),row);btn('Назад',back,row);
}
function stale(data){return !!data?.cachedAt && Date.now()-data.cachedAt>=180000}
function refreshHome(){
  if(playing||updating||!tv?.refreshHome||screen!=='catalog'||catalog?.label!=='Главная'||cached(base(activeHost)))return;
  updating={id:++request,host:activeHost,source};
  tv.refreshHome(activeHost,updating.id);
}
function result(data,id,hit=false,reason=''){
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
    const seen=new Set(catalog.entries.map(x=>x.url));
    catalog.entries.push(...data.entries.filter(x=>!seen.has(x.url)));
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
    if(task.initial || attempt.openingFilms || attempt.redirect){
      attempt.openingFilms=false;
      attempt.errors.push(activeHost+' · '+task.reason);
      m.bad.set(activeHost,Date.now()+300000);
      return nextHost();
    }
    return failure();
  }
  attempt.openingFilms=false;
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
  if(task.initial && data.films && data.films!==task.url){
    attempt.openingFilms=true;
    return load('Фильмы',data.films,'',false,!!attempt.only||attempt.hops>0);
  }
  if((task.initial||task.label==='Фильмы') && data.entries.length){
    m.last=activeHost;
    saveState(source,m);
    putLocal('checked-pin',attempt.pin);
  }
  const more=task.label==='Ещё';
  if(!more){
    if(catalog.entries && catalog.label==='Главная')previous=catalog;
    catalog={...catalog,label:task.query?'Поиск · '+task.query:task.label,entries:[]};
  }
  const count=catalog.entries.length;
  const seen=new Set(catalog.entries.map(x=>x.url));
  const entries=task.query?matchesFor(task.query,data):data.entries;
  catalog.entries.push(...entries.filter(x=>!seen.has(x.url)));
  catalog.next=data.next!==task.url && catalog.entries.length>count?data.next:'';
  catalog.account=catalog.account||data.account;
  if(more && panel.querySelector('.grid')){screen='catalog';appendCards(count)}else showCatalog(count);
  if(saved)refreshHome();
}
function showCatalog(index=0){
  page('catalog');watchPosters();
  const nav=el('nav');
  const tab=(label,url)=>btn(label,()=>load(label,url,'',false,catalog.label===label),nav,catalog.label===label?'active':'');
  if(catalog.library){
    for(const [id,title] of Object.entries(shelves))
      btn(title,()=>library(id),nav,catalog.library===id?'active':'');
  }else{
  tab('Главная',base(activeHost));
  if(catalog.films)tab('Фильмы',catalog.films);
  if(catalog.series)tab('Сериалы',catalog.series);
  if(catalog.search)btn('Искать здесь',()=>tv.input(-1),nav);
  if(activeHost && tv?.login)btn('Войти',()=>tv.login(activeHost),nav);
  const recent=readLocal('recent',[]).filter(x=>!x.finished && x.url.startsWith(base(activeHost)));
  if(recent.length)btn('Продолжить',showRecent,nav,catalog.label==='Продолжить'?'recent active':'recent');
  }
  el('h2',catalog.label+(activeHost?' · '+activeHost:''));
  el('div','',panel,'grid');
  appendCards(0,index);
}
const shelves={recent:'Продолжить',favorites:'Избранное',history:'История'};
function library(id,index=0){
  previous=null;activeHost='';
  const entries=readLocal(id==='favorites'?id:'recent',[]).filter(x=>id!=='recent'||!x.finished);
  catalog={library:id,label:shelves[id],entries,next:''};
  showCatalog(index);
}
function favorite(){
  const n=document.activeElement;
  if(screen!=='catalog'||!n||!n.classList.contains('poster'))return;
  const item={provider:labels[source],...catalog.entries[n.slotIndex]}, list=readLocal('favorites',[]);
  const rest=list.filter(x=>x.url!==item.url),add=rest.length===list.length;
  if(add)rest.unshift({...item,source:item.source??source});
  putLocal('favorites',rest);
  tv.notice(add?'Добавлено в избранное':'Удалено из избранного');
  if(catalog.library==='favorites')return library('favorites',Math.max(0,Math.min(n.slotIndex,rest.length-1)));
  const art=n.querySelector('.art');
  if(add)el('span','★',art,'star');else art.querySelector('.star')?.remove();
}
function watched(url,episode='',finished=false){
  if(!catalog)return;
  const item=catalog.entries.find(x=>x.url===url);
  if(!item)return;
  putLocal('recent',[{provider:labels[source],...item,source:item.source??source,episode,finished},...readLocal('recent',[]).filter(x=>x.url!==url)].slice(0,100));
  if(catalog.library||catalog.all)return;
  if(finished){
    if(!readLocal('recent',[]).some(x=>!x.finished&&x.url.startsWith(base(activeHost))))panel.querySelector('.recent')?.remove();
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
  const recent=readLocal('recent',[]).filter(x=>!x.finished && x.url.startsWith(base(activeHost)));
  if(catalog.label==='Главная')previous=catalog;
  catalog={...catalog,label:'Продолжить',entries:recent,next:''};
  showCatalog();
}
function appendCards(start,index=start){
  const nav=panel.querySelector('nav'), heading=panel.querySelector('h2'), grid=panel.querySelector('.grid');
  const more=panel.querySelector('.more');
  if(more)more.remove();
  const frag=document.createDocumentFragment();
  const section=catalog.label+(activeHost?' · '+activeHost:'');
  const stars=new Set(readLocal('favorites',[]).map(x=>x.url));
  catalog.entries.slice(start).forEach((item,offset)=>{
    const n=btn('',()=>{
      if(playing)return;
      playing=true;lastPlayed=item.url;
      leaveGrid(true);tv.play(new URL(item.url).hostname,item.url,item.name);
    },frag,'poster');
    n.slotIndex=start+offset;
    n.onfocus=()=>{heading.textContent=item.name+(item.info?'  ·  '+item.info:'');schedule(item,n)};
    n.onblur=()=>{unprime();heading.textContent=section};
    const art=el('div','',n,'art');
    if(item.image && item.image.startsWith('https://')){
      const img=el('img','',art);
      img.alt='';img.loading=n.slotIndex<5?'eager':'lazy';img.decoding='async';
      if(n.slotIndex<5)img.fetchPriority='high';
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
      if(!posters || n.slotIndex<5)img.src=item.image;
    }else art.textContent=item.name[0];
    el('span',item.name,n,'title');
    if(stars.has(item.url))el('span','★',art,'star');
    const provider=item.provider||labels[item.source??(belongs(1,new URL(item.url).hostname)?1:0)];
    el('small',catalog.library?[provider,item.episode,item.finished?'✓':''].filter(Boolean).join(' · '):
      catalog.all?[provider,item.info].filter(Boolean).join(' · '):item.info,n,catalog.all?'source-tag':'');
  });
  grid.appendChild(frag);
  if(!catalog.entries.length&&!catalog.all)el('p',catalog.library?'Пока пусто. Удерживайте OK на постере, чтобы добавить в избранное.':'Ничего не найдено. Попробуйте другое название.');
  if(catalog.next)btn('Показать ещё',()=>load('Ещё',catalog.next),panel,'more');
  if(index>=0)focus(grid.children[index]||grid.lastElementChild||nav.firstChild);
}
function search(query,all=false){
  if(screen!=='catalog'||catalog.library)return;
  load('Поиск',base(activeHost),query);
}
function back(){
  if(screen==='remove')return settings();
  if((screen==='catalog' && ['Главная','Фильмы'].includes(catalog?.label)) || screen==='loading'||screen==='error'){tv.exit();return}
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
    const posts=panel.querySelector('.grid').children;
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
home();
