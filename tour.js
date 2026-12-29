// Mike drives this page: the same control, the same ring, real presses on the demos above.
// It is a script. Nothing here talks to an AI.
import {orb,clock} from './kit.js';
export function tour({btn,bar,ring,A,D,V,resume}){
  const label=bar.querySelector('span'),dot=orb(bar.querySelector('canvas'),'#69a7ff');let run=0,on=false;
  const say=(s,c='#69a7ff')=>{label.textContent=s;dot.color=c};
  const stop=(s='Stopped')=>{if(!on)return;on=false;++run;V.up();say(s);setTimeout(()=>{if(!on)bar.hidden=true},900)};
  bar.querySelector('.stop').addEventListener('click',()=>stop());
  for(const n of['wheel','touchmove','keydown'])addEventListener(n,()=>stop(),{passive:true});
  // rest where the control covers no words
  const free=y=>{const p=bar.getBoundingClientRect(),T=[...document.querySelectorAll('h2,h3,main section p,dt,dd')].map(e=>e.getBoundingClientRect()).filter(r=>r.height&&r.right>p.left&&r.left<p.right).map(r=>[r.top+scrollY,r.bottom+scrollY]);
    for(let d=0;d<=150;d+=6)for(const k of d?[y-d,y+d]:[y])if(!T.some(([a,b])=>a<k+88&&b>k+10))return k;return y};
  async function go(){
    if(on)return;resume();on=true;bar.hidden=false;const id=++run,w=async ms=>{await clock.wait(ms);if(id!==run)throw 'gone'};
    const to=async(el,at=.5)=>{say('Scrolling');const r=el.getBoundingClientRect(),y=Math.max(0,free(scrollY+r.top-(at==='top'?90:(innerHeight-Math.min(r.height,innerHeight*.8))*at))),from=scrollY,d=y-from,ms=Math.min(1500,500+Math.abs(d)*.45);let t=0;while(t<ms){await w(1);t+=16;const k=Math.min(1,t/ms),e=k<.5?4*k*k*k:1-(-2*k+2)**3/2;scrollTo({top:from+d*e,behavior:'instant'})}await w(350)};
    const tap=async el=>{say('Tapping');const r=el.getBoundingClientRect();ring.style.left=r.left+Math.min(r.width/2,260)+'px';ring.style.top=r.top+r.height/2+'px';ring.classList.remove('go');void ring.offsetWidth;ring.classList.add('go');await w(260)};
    try{
      say('Reading the screen');await w(700);
      let b=A.it[3].querySelector('h3 button');await to(b,.35);await tap(b);if(!A.it[3].classList.contains('open'))b.click();await w(900);
      b=A.it[3].querySelector('.when button');await to(A.it[3],.5);await tap(b);b.click();say('Working');await w(3600);
      D.start();await to(D.box.querySelector('.device'),.5);say('Working');for(let i=0;i<60&&D.box.dataset.state!=='ask'&&D.box.dataset.state!=='end';i++)await w(150);
      if(D.box.dataset.state==='ask'){await w(700);b=D.option(0);await to(b,.55);await tap(b);b.click()}say('Working');await w(2600);
      await to(V.btn,.62);await tap(V.btn);say('Working');V.down();await w(3900);V.up();await w(2600);
      await to(document.querySelector('#big'),.5);say('You can stop me here');await w(2200);
      await to(document.querySelector('#get'),'top');say('Done','#78e2b4');await w(1600);on=false;++run;bar.hidden=true;
    }catch(e){if(e!=='gone')throw e}
  }
  btn.addEventListener('click',go);return {go,stop,get on(){return on}};
}
