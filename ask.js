// Five things people ask, and what each one gives back. The data is invented.
import {icon,orb,clock,calm} from './kit.js';
const $=(e,s)=>e.querySelector(s);
const once=()=>{let n=0;return{next(){const id=++n;return async ms=>{if(!calm)await clock.wait(ms);if(id!==n)throw 'gone'}},end(){n++}}};
const quiet=p=>p.catch(e=>{if(e!=='gone')throw e});

const bill={q:'Split a 340 dinner between four of us, with a tip.',
  html:`<div class="out bill"><div class="sum"><span>Each of you pays</span><b></b><span data-t></span></div><div class="ctl">
    <label>Bill<output></output><input type="range" min="40" max="800" step="5" value="340" data-i="bill"></label>
    <label>Tip<output></output><input type="range" min="0" max="30" value="12" data-i="tip"></label>
    <label>People<output></output><input type="range" min="1" max="12" value="4" data-i="n"></label></div></div>`,
  init(el){const i=[...el.querySelectorAll('input')],o=[...el.querySelectorAll('output')],f=()=>{const [b,t,n]=i.map(x=>+x.value),all=b*(1+t/100);
    i.forEach(x=>x.style.setProperty('--at',(x.value-x.min)/(x.max-x.min)*100+'%'));o[0].textContent='$'+b;o[1].textContent=t+'%';o[2].textContent=n;
    $(el,'.sum b').textContent='$'+(all/n).toFixed(2);$(el,'[data-t]').textContent=`$${all.toFixed(2)} in total. The sliders work in the chat too.`};
    i.forEach(x=>x.addEventListener('input',f));f()}};

const night={q:'Silence my phone every night at 22:00, and turn the sound back on at 7:00.',
  html:`<div class="out night"><div class="now"><b>21:30</b><span></span></div><canvas aria-hidden="true"></canvas><div class="lab"><span>20:00</span><span>22:00</span><span>1:00</span><span>4:00</span><span>7:00</span><span>9:00</span></div></div>`,
  init(el){const cv=$(el,'canvas'),b=$(el,'.now b'),s=$(el,'.now span');let t=1.2,W=0;const H0=20,L=13;
    // the labels sit at the hours they name
    el.querySelectorAll('.lab span').forEach((x,i)=>{const h=[0,2,5,8,11,13][i];x.dataset.h=h;x.style.cssText=`position:absolute;left:${h/L*100}%;transform:translateX(${i===0?0:i===5?-100:-50}%)`});$(el,'.lab').style.cssText='position:relative;height:24px;display:block';
    const draw=()=>{const w=cv.clientWidth,h=cv.clientHeight,d=Math.min(2,devicePixelRatio||1);if(!w)return;if(W!==w){W=w;cv.width=w*d;cv.height=h*d}
      const g=cv.getContext('2d');g.setTransform(d,0,0,d,0,0);g.clearRect(0,0,w,h);const p=w<500?9:13,cols=Math.floor(w/p),rows=Math.floor(h/p/2)*2+1;
      for(let x=0;x<cols;x++){const u=(x+.5)/cols*L,off=u>=2&&u<11,past=u<=t,n=Math.sin(x*1.7)*.5+Math.sin(x*.61+2)*.5,a=off?.04:.38+.42*Math.abs(n);
        for(let y=0;y<rows;y++){const m=Math.abs((y+.5)/rows*2-1),on=m<a;g.fillStyle=on?(past?(off?'#6f82c4':'#83d9ca'):(off?'#4a5a94':'#3c6b69')):(off?'#1b2444':'#1a2239');g.beginPath();g.arc((x+.5)*w/cols,(y+.5)*h/rows,p*(on?.4:.22),0,7);g.fill()}}
      g.fillStyle='#fff';g.fillRect(t/L*w-1.5,0,3,h);
      const m=Math.floor((H0+t)*60/5)*5%1440;b.textContent=Math.floor(m/60)+':'+String(m%60).padStart(2,'0');s.textContent=t<2?'Sound on':t<11?'Silent':'Sound on again'};
    if(calm)t=5;this.draw=draw;new ResizeObserver(draw).observe(cv);
    if(!calm)clock.every(cv,dt=>{if(!this.live)return;t+=dt*(t>2&&t<11?1.5:.8);if(t>L)t=0;draw()})},
  open(){this.live=true;this.draw()},close(){this.live=false}};

const app=(c,i,n)=>`<small><i style="background:${c}">${icon(i,19)}</i>${n}</small>`;
const miss={q:'What did I miss this morning?',
  html:`<div class="out miss"><div>${app('#1f5fd0','Message','Messages, 9:12')}<b>Dana moved lunch to 13:30.</b>She asks if you can bring the charger.</div><div>${app('#b4522f','Document','Mail, 10:05')}<b>The electricity bill is due on Thursday.</b>It’s 212, a little less than last month.</div><div>${app('#7a4bc2','Files','Parcel, 11:40')}<b>Your parcel is at the pickup point.</b>It’s kept there until Sunday, 20:00.</div><div class="rest"><i>${'<u></u>'.repeat(14)}</i>14 more: sales, app updates and game invites. Nothing in them needs you.</div></div>`};

const rule={q:'When Dana texts that she landed, start navigation to the airport.',
  html:`<div class="out rule"><div class="when"><p>When<b>Dana texts you, and it says “landed”</b></p><p>Then<b>Start navigation to the airport</b></p><button type="button">Send the text as Dana</button></div>
  <div class="way" aria-live="polite"><svg viewBox="0 0 800 420" preserveAspectRatio="xMidYMid slice" aria-hidden="true"><path d="M-20 330C160 250 240 410 420 340s260-60 420-20v120H-20z" fill="#b9dbe6"/><path d="M60 40h150v110H60zM560 40h130v90H560z" fill="#cfe2bf"/><g fill="none" stroke="#fff" stroke-linecap="round"><path stroke-width="17" d="M-10 200 820 130M280-20l60 460M610-20l-40 460"/><path stroke-width="8" d="M-10 70 820 20M130-20l50 460M-10 290 820 230M450-20l20 460M740-20l-30 460"/></g><path class="road" pathLength="1" d="M156 186 306 173 322 268 588 247 600 148 720 138" fill="none" stroke="#1f5fd0" stroke-width="13" stroke-linecap="round" stroke-linejoin="round"/><circle cx="156" cy="186" r="15" fill="#fff" stroke="#1f5fd0" stroke-width="8"/><g transform="translate(720 138)"><circle r="27" fill="#26261f"/><path d="M0-15c2 0 3 2 3 4v6l12 8v4L3 4v7l4 3v3l-7-2-7 2v-3l4-3V4l-12 3V3l12-8v-6c0-2 1-4 3-4z" fill="#fff"/></g></svg><div class="txt1"><small>Dana</small>Just landed! Waiting for my bag</div><div class="eta">To the airport<b>34 min</b></div></div></div>`,
  init(el){const b=$(el,'button');this.fire=()=>{el.classList.remove('go');void el.offsetWidth;el.classList.add('go');b.textContent='Send it again'};b.addEventListener('click',this.fire)}};

const F=[['Full name','Noa Levin'],['Phone','555 0142'],['Date','Thursday 14 January'],['Guests','6'],['Occasion','Birthday'],['Notes','A table by the window, please']];
const form={q:'Fill in this booking form, and ask me before you submit it.',
  html:`<div class="out form"><div class="page"><h4>Book a table</h4>${F.map(f=>`<div>${f[0]}<p></p></div>`).join('')}<em>Send booking</em></div><div class="side" aria-live="polite"><div class="work"><canvas data-orb width="28" height="28"></canvas><span>Filling in the form</span></div></div></div>`,
  init(el){const p=[...el.querySelectorAll('.page div')],side=$(el,'.side'),run=once(),start=side.innerHTML;
    this.stop=()=>run.end();
    this.play=()=>quiet((async()=>{const w=run.next();el.classList.remove('sent');side.innerHTML=start;const cv=$(side,'canvas');orb(cv,'#69a7ff');p.forEach(x=>{x.className='';x.lastElementChild.textContent=''});await w(350);
      for(let i=0;i<p.length;i++){p[i].className='now';const t=p[i].lastElementChild;for(let n=1;n<=F[i][1].length;n++){t.textContent=F[i][1].slice(0,n);await w(30)}await w(130);p[i].className=''}
      side.innerHTML=`<div class="askc pop"><small>${icon('Assistant',18)}Mike is asking</small><strong>The form is filled in. Submit it?</strong><button type="button" data-y><b>1</b>Yes, submit it</button><button type="button"><b>2</b>Not yet</button></div>`;
      side.onclick=e=>{const b=e.target.closest('button');if(!b)return;const y='y' in b.dataset;side.onclick=null;el.classList.toggle('sent',y);side.innerHTML=`<div class="ansd">You answered<b>${y?'Yes, submit it':'Not yet'}</b></div><div class="re">${y?'Submitted. The table is booked for six on Thursday 14 January.':'OK. I left it filled in and didn’t submit it.'}</div>`}})())},
  open(){this.play()},close(){this.stop()}};

const A=[bill,night,miss,rule,form];
export function asks(box){
  box.innerHTML=A.map((a,i)=>`<article class="it" id="ask${i}"><h3><button aria-expanded="false" aria-controls="res${i}"><span>${a.q}</span><i></i></button></h3><div class="body" id="res${i}" role="region" aria-label="${a.q}"><div><div class="res">${a.html}</div></div></div></article>`).join('');
  const it=[...box.children];it.forEach((e,i)=>A[i].init?.($(e,'.out')));
  const show=(i,on)=>{const e=it[i];if(e.classList.contains('open')===on)return;e.classList.toggle('open',on);$(e,'h3 button').setAttribute('aria-expanded',on);on?A[i].open?.():A[i].close?.()};
  const open=i=>it.forEach((_,j)=>show(j,j===i));
  it.forEach((e,i)=>$(e,'h3 button').addEventListener('click',()=>{const was=e.classList.contains('open');
    // closing the one above moves the page: keep the line you pressed under your finger
    const y=e.getBoundingClientRect().top;if(was)show(i,false);else{open(i);const t0=performance.now();const keep=()=>{const d=e.getBoundingClientRect().top-y;if(Math.abs(d)>.5)scrollBy({top:d,behavior:'instant'});if(performance.now()-t0<520)requestAnimationFrame(keep)};keep()}}));
  open(0);return {open,it,fire:()=>rule.fire()};
}
