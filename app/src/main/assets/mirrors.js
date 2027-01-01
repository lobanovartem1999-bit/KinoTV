'use strict';
// Only accept one publisher-controlled label. A redirect is a hint, not proof of a catalogue.
function mirrorFamily(host) {
  const match=/^(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)?(lordfilm\.md|hdrezka\.se|hdreskaz\.top)$/.exec(host);
  return match && match[1];
}
function belongs(i,host) {
  if(i>=2)return i===2?host==='filmix.day':i===3&&host==='www.zetflix.club';
  const family=mirrorFamily(host);
  return !!family && (i===0)===(family==='lordfilm.md');
}
function verified(i,host,data) {
  if(!belongs(i,host) || !data || !Array.isArray(data.entries))return false;
  const brand=[/lordfilm|лордфильм/i,/hdrezka|hdreska|хдрезка/i,/filmix|фильмикс/i,/zetflix|зетфликс/i][i];
  const local=url=>typeof url==='string' && url.startsWith('https://'+host+'/');
  return brand.test(data.brand) && local(data.films) && local(data.series)
    && data.entries.filter(x=>x.name && local(x.url)).length>=3;
}
function storageKey(key){
  const id=window.Kino?.profileId?.()||0;
  return id&&['recent','favorites','quick','queries','episodes','layout'].includes(key)?'p'+id+':'+key:key;
}
function readLocal(key,fallback){
  try{return JSON.parse(localStorage.getItem(storageKey(key))) || fallback}catch(e){return fallback}
}
function putLocal(key,value){
  try{localStorage.setItem(storageKey(key),JSON.stringify(value));return true}catch(e){return false}
}
function mirrorState(i){
  const saved=readLocal('mirrors-'+i,{});
  return {ping:{},good:saved.good||{},last:saved.last||'',checked:saved.checked||0,proposals:saved.proposals||{},
    excluded:saved.excluded||[],token:0,pending:0,retryAt:0,bad:new Map()};
}
function saveState(i,m){
  const {last,checked,proposals,excluded,good}=m;
  putLocal('mirrors-'+i,{last,checked,proposals,excluded,good});
}
function ranked(i,configured,m){
  if(i>=2)return configured.slice();
  const first=configured[0],primary=i===0?'mg.lordfilm.md':'hdrezka.se';
  const hints=[].concat(...Object.values(m.proposals)).filter(h=>belongs(i,h)&&!m.excluded.includes(h));
  const announced=(m.proposals[primary]||[]).filter(h=>h!==primary && hints.includes(h));
  const pin=!m.last && first!==(i===0?'mg.lordfilm.md':'serialy.hdrezka.se');
  // The publisher's changed canonical address supersedes the last one in its own family.
  const preferLast=m.last && mirrorFamily(m.last)!==mirrorFamily(primary);
  const list=Array.from(new Set([...(pin?[first]:[]),...(preferLast?[m.last]:[]),...announced,m.last,...configured,...hints]))
    .filter(h=>h && (configured.includes(h)||hints.includes(h)));
  // Only rank recently verified equivalents. Keep the chosen mirror unless another
  // is substantially faster. Never promote unverified replies from a status page.
  if(!pin && !announced.some(h=>h!==m.last && !m.good[h]) && list.length>1){
    const primaryHost=list[0],now=Date.now();
    const eligible=h=>mirrorFamily(h)===mirrorFamily(primaryHost)&&m.ping[h]&&now-m.good[h]<86400000;
    if(eligible(primaryHost)){
      const best=list.filter(eligible).sort((a,b)=>m.ping[a]-m.ping[b])[0];
      if(m.ping[best]+200<m.ping[primaryHost]*.8)list.unshift(...list.splice(list.indexOf(best),1));
    }
  }
  return list.sort((a,b)=>Number(m.bad.get(a)>Date.now())-Number(m.bad.get(b)>Date.now()));
}
// Only public listing pages enter the bounded cache. Never retain searches or form contents.
// Room owns the persistent copy. A second serialized copy of the complete
// catalogue in localStorage used to block navigation on each first-page load.
let listings=[];
function cached(url){
  const item=listings.find(x=>x.url===url);
  const age=item && Date.now()-item.time;
  return item && age>=0 && age<180000 ? item.data : null;
}
function remember(url,data){
  if(!data.entries.length)return;
  listings=[{url,data,time:data.cachedAt||Date.now()},...listings.filter(x=>x.url!==url)].slice(0,typeof light!=='undefined'&&light?3:8);
}
function clearCatalogs(){listings=[]}
