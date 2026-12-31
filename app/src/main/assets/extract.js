// Runs only in the site's WebView. Return bounded catalogue metadata, never form values.
(function () {
  if(!document.body || document.readyState==='loading')return null;
  const clean = s => (s || '').replace(/\s+/g,' ').trim().slice(0,160);
  const title = el => clean(el && el.textContent);
  const link = (url,external) => {
    if (!url) return '';
    try {
      const u = new URL(url, location.href);
      return u.protocol === 'https:' && !u.username && !u.password && (external || u.origin === location.origin)
        && u.href.length < 2048 ? u.href : '';
    } catch (e) {return ''}
  };
  const entries = [], seen = new Set();
  const links = Array.from(document.querySelectorAll('a[href]'));
  function section(pattern) {
    return link((links.find(a => pattern.test(title(a))) || {}).href);
  }
  const search=!!document.querySelector('form input[name="story"],form input[name="q"],form input[type="search"]');
  const region=document.querySelector('#dle-content, main .search-results, .b-search__results, .b-content__inline_items')||document;
  for(const img of region.querySelectorAll('img, [data-poster], .th-img[style*="background"], .poster[style*="background"], .movie-poster[style*="background"]')) {
    if(entries.length >= 100) break;
    const block=img.closest('.th-item,.b-content__inline_item,.shortstory,.poster,.movie-item,.film-item,.short,.card,article,.item,.movie,.movie-card,.catalog-item,.short-item');
    const a=img.closest('a[href]') || (block && (block.querySelector('.movie-title a,.b-content__inline_item-link a,.item-card__title,.item-poster__title,a.th-in')||block.querySelector('a[href]:not([href^="#"])')));
    const url=link((block && (block.dataset.url||block.dataset.href)) || (a && a.href));
    if(!url || seen.has(url) || url===location.href) continue;
    if(!block && !/\/[^/]*\d[^/]*(\.html|\/?$)/i.test(url)) continue;
    const parent=block || a;
    if(!parent || parent.closest('header,footer,.logo,aside,.sidebar,.sb,.advert,.banner')) continue;
    const rawName=title(parent.querySelector('.th-title,.b-content__inline_item-link a,.poster__title,.short-title,.movie-title a,.item-card__title,.item-poster__title,.title,h2,h3')) || clean(img.alt) || clean(a && a.title);
    const name=rawName.replace(/\s+смотреть (онлайн|бесплатно).*$/i,'');
    if(!name || /^(hdrezka|хдрезка|lordfilm|логотип)$/i.test(name))continue;
    const info=title(parent.querySelector('.th-series,.b-content__inline_item-link div,.poster__year,.year,.quality'));
    const bg=(img.style.backgroundImage||'').match(/url\(["']?([^"')]+)/);
    const responsive=img.closest('picture')?.querySelector('source[type="image/webp"][srcset]')?.srcset||img.srcset||'';
    const image=link(img.dataset.src || img.dataset.original || img.dataset.lazySrc || img.dataset.poster || img.getAttribute('src') || responsive.trim().split(/[\s,]/)[0] || (bg && bg[1]),true);
    entries.push({name,info,url,image,
      genre:title(parent.querySelector('.genre,.genres,.poster__genre')),
      rating:title(parent.querySelector('.rating-kp,.kp,.poster__rating-kp')),
      description:title(parent.querySelector('.th-desc,.poster__desc,.short-text,.description')).slice(0,600)});seen.add(url);
  }
  // On TV the deferred lists can all start below the fold. Bring the first
  // placeholder into view once so the site's own visibility handler runs.
  let blankSearch=false;
  if(!entries.length && /(^|\.)hdreskaz\.top$/.test(location.hostname)){
    const list=Array.from(document.querySelectorAll('[x-intersect]')).find(n=>n.getAttribute('wire:name')==='cinema.templates.movie-list');
    if(list && !list.dataset.kinoVisible && list.getBoundingClientRect().top>=window.innerHeight){
      list.dataset.kinoVisible='1';
      list.scrollIntoView({block:'center'});
    }
    // The completed search component has no message when there are no films.
    blankSearch=!list && location.pathname==='/search' && Array.from(document.querySelectorAll('.sect-items'))
      .some(n=>n.parentElement.getAttribute('wire:name')==='cinema.templates.movie-list'&&!n.children.length);
  }
  if(!entries.length && location.hostname==='filmix.day' && document.querySelector('#fullsearch #searchinput[value]'))blankSearch=true;
  const empty=blankSearch||/ничего не (найдено|нашли)|не дал.{0,30}результатов|по вашему запросу.{0,100}(не найдено|нет результатов)|поиск не дал|не найдено ни одного/i.test(document.body.innerText);
  const next=document.querySelector('a[rel="next"],#pagi-load a,.pnext a,.navigation span:not(.nav_ext) + a,.b-navigation .current + a,.b-navigation__next a');
  return {
    brand:clean(document.title).slice(0,100),
    canonical:(document.querySelector('link[rel="canonical"]')||{}).href || '',
    entries, next:link(next && next.href) || section(/^(далее|впер[её]д|следующая|следующая страница|→)$/i),
    films:section(/^(все )?фильмы$/i), series:section(/^(все )?сериалы$/i),
    search,
    check:!entries.length && /включить JavaScript|проверка браузера|captcha|checking your browser|доступ ограничен|just a moment/i.test(document.body.innerText+' '+document.title),
    account:!!document.querySelector('.js-login, .b-tophead__login, .b-tophead__user, input[type="password"], a[href*="logout"]') || links.some(a=>/^(вход|войти|профиль|выход)$/i.test(title(a))),
    empty
  };
})()
