// No site scripts. Minimal DOM for lazy HDRezka lists and responsive posters.
const fs=require('node:fs'),vm=require('node:vm'),assert=require('node:assert/strict');
const script=fs.readFileSync(__dirname+'/../app/src/main/assets/extract.js','utf8');
const host='ru3.hdreskaz.top',href='https://'+host+'/';
let scrolled=0;
const placeholder={getAttribute:k=>k==='wire:name'?'cinema.templates.movie-list':null,
  dataset:{},getBoundingClientRect:()=>({top:639}),scrollIntoView(){scrolled++}};
const page=(lazy=[],imgs=[],results=[],path='/')=>{
  const document={body:{innerText:''},readyState:'complete',querySelector:()=>null,
    querySelectorAll:q=>q==='[x-intersect]'?lazy:q==='.sect-items'?results:q.startsWith('img,')?imgs:[]};
  const location={href,origin:'https://'+host,hostname:host,pathname:path};
  return vm.runInNewContext(script,{document,location,URL,window:{innerHeight:540}});
};
assert.equal(page([placeholder]).entries.length,0);
assert.equal(page([placeholder]).empty,false);
assert.equal(scrolled,1);
const result={parentElement:placeholder,children:[]};
assert.equal(page([],[],[result],'/search').empty,true);
assert.equal(page([placeholder],[],[result],'/search').empty,false);
const block={dataset:{},closest:()=>null,querySelector:()=>null};
const pic={querySelector:()=>({srcset:'/poster.webp 1x, /large.webp 2x'})};
const poster={style:{},dataset:{},getAttribute:()=>null,alt:'Название',
  closest:q=>q==='picture'?pic:q==='a[href]'?{href:href+'movie/5'}:block};
const card=page([], [poster]).entries[0];
assert.equal(card.name,'Название');
assert.equal(card.image,href+'poster.webp');
console.log('HDRezka deferred list visibility, empty results and responsive posters passed');
