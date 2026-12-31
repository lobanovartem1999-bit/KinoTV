// Fixed-seed, offline illustrations for the source chooser.
function landscape(canvas, night) {
  const c = canvas.getContext('2d'), w = canvas.width, h = canvas.height;
  let seed = night ? 422 : 817;
  const rand = () => (seed = seed * 16807 % 2147483647) / 2147483647;
  function paint(g, colors) {
    colors.forEach((v,i)=>g.addColorStop(i/(colors.length-1),v));
    return g;
  }
  function gradient(y,end,...colors) {
    return paint(c.createLinearGradient(0,y,0,end),colors);
  }
  function poly(color, points) {
    c.fillStyle=color;
    c.beginPath();
    for(let i=0;i<points.length;i+=2)c.lineTo(points[i],points[i+1]);
    c.closePath(); c.fill();
  }
  function disc(x,y,r,color) {
    c.fillStyle=color;
    c.beginPath(); c.arc(x,y,r,0,Math.PI*2); c.fill();
  }
  function glow(x,y,r,color) {
    disc(x,y,r,paint(c.createRadialGradient(x,y,0,x,y,r),[color,'rgba(255,235,180,0)']));
  }
  function ridge(points, color, roughness, trees) {
    const path = [0,h];
    let jitter=0;
    for(let x=0;x<w;x+=2){
      const f=x/w*(points.length-1), i=Math.floor(f);
      jitter=jitter*.93+(rand()-.5)*roughness;
      let y=points[i]+(points[i+1]-points[i])*(f-i)+jitter;
      path.push(x,y);
      if(trees && rand()<.4){
        const t=trees*(.12+rand()**3)*(1+Math.abs(x-500)*.002);
        for(let j=0;j<5;j++){
          let b=y-t*(.55-j*.15), d=t*(.06+j*.022);
          poly(color,[x-d,b,x,b-t*.43,x+d,b]);
        }
      }
    }
    poly(color,path.concat([w,h]));
  }
  c.fillStyle=night?gradient(0,395,'#10173e','#265299','#619ed2','#efb6ac'):gradient(0,385,'#bb5057','#f88154','#ffbd6f','#fee89c');
  c.fillRect(0,0,w,h);
  if(night)for(let i=0;i<360;i++)disc(rand()*w,rand()*300,rand()**3*1.9+.3,'#e1faffaf');
  let sx=night?390:664, sy=night?161:218;
  glow(sx,sy,night?219:424,night?'#bfebff8a':'#ffe77c');
  disc(sx,sy,night?67:124,night?'#e1f8ff':'#fff3b1');
  for(let i=0;i<44;i++) {
    const x=rand()*w,y=rand()*235+65, l=22+rand()*245;
    poly(night?'#92beff24':'#ffeba44a',[x-l,y,x-l*.19,y-5,x,y-2,x+l*.4,y-8,x+l,y]);
  }
  if(!night){
    ridge([258,218,153,242,285,234,302,271,314,285,249,221,272,168,123],gradient(130,355,'#b14b48','#f69655'),7);
    ridge([180,213,286,267,322,357,320,333,281,307,244,218],gradient(220,380,'#993949','#db6150'),5);
    ridge([190,243,302,325,387,419,364,348,311,288,197],gradient(200,460,'#56213b','#a34244'),4,11);
    ridge([270,332,359,403,422,477,448,452,434,367,349,301],'#411e33',4,22);
    ridge([390,395,444,515,527,566,533,484,402,349],'#1b1426',3,53);
    for(const [x,y,t] of [[288,144,24],[344,128,16],[385,167,11],[428,139,8],[332,179,11]]){
      poly('#502437',[x-t,y-t*.36,x-t*.4,y-t*.3,x,y,x+t*.28,y-t*.42,x+t,y-t*.67,x+t*.42,y-t*.24,x,y+t*.22,x-t*.44,y-t*.14]);
    }
  } else {
    ridge([285,255,288,319,333,352,345,322,289,279,232,276,258],'#38659c',4);
    ridge([274,302,323,353,366,363,342,313,282,306,274,236],'#224479',3);
    c.fillStyle=gradient(363,590,'#6099d4','#1d498b','#101638');c.fillRect(0,363,w,310);
    for(let i=0;i<1100;i++){
      const y=rand()*260,x=rand()*w;
      c.fillStyle=Math.abs(x-sx)<(26+y*.58)*rand()?'#dcf7ff99':rand()<.52?'#131a5133':'#98d7ff40';
      c.fillRect(x,363+y,rand()*39+5,1+rand()*3);
    }
    ridge([348,390,423,452,482,404,379,307,295,250],'#142449',6);
    ridge([391,434,460,502,519,487,432,359,321,277],'#0e1835',5);
    poly('#172247',[760,342,778,179,811,179,830,342]);
    poly('#5977ac',[760,330,778,179,788,179,785,326]);
    c.fillStyle='#131c3b';c.fillRect(766,173,56,10);c.fillRect(774,142,40,33);
    poly('#101737',[764,144,794,123,824,144]);c.fillRect(792,111,4,22);
    poly(paint(c.createLinearGradient(480,0,791,0),['#ffebc500','#ffebb78a']),[791,151,430,163,440,265,791,165]);
    c.fillStyle='#ffecac';c.fillRect(780,148,27,22);c.fillRect(785,218,6,13);c.fillRect(782,266,7,15);
    glow(791,158,70,'#ffcb71e0');
    ridge([368,401,485,536,549,495,423,333,312,331,290],'#101530',5,9);
  }
  // Fine dither keeps gradients smooth on large TVs.
  const pixels=c.getImageData(0,0,w,h);
  for(let i=0;i<pixels.data.length;i+=4) {
    const n=(rand()-.5)*13;
    for(let j=0;j<3;j++)pixels.data[i+j]+=n;
  }
  c.putImageData(pixels,0,0);
}
document.querySelectorAll('canvas').forEach((canvas,i)=>landscape(canvas,i===1));
