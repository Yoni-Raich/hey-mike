import ICONS from './icons.js';
export const calm=matchMedia('(prefers-reduced-motion: reduce)').matches;
export const icon=(name,size=20)=>`<svg width="${size}" height="${size}" viewBox="0 0 24 24" aria-hidden="true">${ICONS[name].map(s=>s.k==='dot'?`<circle cx="${s.x}" cy="${s.y}" r="${s.r}" fill="${s.tone==='accent'?'var(--dot)':'currentColor'}"/>`:s.k==='fill'?`<path d="${s.d}" fill="currentColor" fill-rule="${s.eo?'evenodd':'nonzero'}"/>`:`<path d="${s.d}" fill="none" stroke="${s.tone==='accent'?'var(--dot)':'currentColor'}" stroke-width="${s.w}" stroke-linecap="round" stroke-linejoin="round"/>`).join('')}</svg>`;
export const mark=h=>`<svg width="${Math.round(h*1.395)}" height="${h}" viewBox="38 64 180 129" fill="currentColor" aria-hidden="true"><use href="#mike"/></svg>`;

// One clock for the whole page. Stop holds it, and everything that waits on it holds too.
export const clock={held:false,jobs:new Set(),each:new Set(),
  wait(ms){return new Promise(r=>this.jobs.add({left:ms,r}))},
  every(el,f){const j={f,seen:false};new IntersectionObserver(e=>{j.seen=e.at(-1).isIntersecting},{rootMargin:'80px'}).observe(el);this.each.add(j);return j}};
let last=0;
function tick(now){const dt=Math.min(.05,(now-last)/1000);last=now;
  if(!clock.held){for(const j of clock.jobs)if((j.left-=dt*1000)<=0){clock.jobs.delete(j);j.r()}for(const j of clock.each)if(j.seen)j.f(dt)}
  requestAnimationFrame(tick)}
requestAnimationFrame(tick);

// The orb from the app: a small sphere of dots that turns while Mike works.
const PTS=Array.from({length:96},(_,i)=>{const y=1-i/95*2,r=Math.sqrt(1-y*y),a=i*2.399963;return[Math.cos(a)*r,y,Math.sin(a)*r]});
export function orb(cv,color='#83d9ca'){
  const s=cv.clientWidth||+cv.getAttribute('width')||32,d=Math.min(3,(devicePixelRatio||1)*1.2);cv.width=cv.height=s*d;const g=cv.getContext('2d'),me={color,t:Math.random()*9};
  const draw=dt=>{me.t+=dt;const R=s*d*.42,c=s*d/2,co=Math.cos(me.t*.9),si=Math.sin(me.t*.9);g.clearRect(0,0,s*d,s*d);g.fillStyle=me.color;
    for(const [x,y,z] of PTS){const X=x*co+z*si,Z=z*co-x*si,Y=y*.93-Z*.37,D=(y*.37+Z*.93+1)/2,k=1+.07*Math.sin(3*x+me.t*2.1)*Math.sin(3*y-me.t*1.6);g.globalAlpha=.15+.85*D*D;g.beginPath();g.arc(c+X*R*k,c+Y*R*k,R*(.035+.062*D),0,7);g.fill()}};
  draw(0);cv.addEventListener('contextrestored',()=>draw(0));if(!calm)clock.every(cv,draw);return me}
