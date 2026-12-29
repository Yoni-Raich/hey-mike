// Hold to talk. No microphone here: the words are a script that follows your finger.
import {icon,clock,calm} from './kit.js';
const SAY='Tell Mum I’ll be ten minutes late, and remind me to buy milk on the way.'.split(' ');
export function voice(btn,hint,say,wave){
  btn.innerHTML=icon('Voice',62);let rec=false,t=0,amp=0,seen=0;
  const g=wave.getContext('2d');let W=0,H=0,d=1,T=0;
  const words=()=>{say.innerHTML=SAY.map(w=>`<w>${w}</w>`).join(' ')};words();
  const draw=()=>{const w=wave.clientWidth,h=wave.clientHeight;if(!w)return;d=Math.min(2,devicePixelRatio||1);if(w!==W||h!==H){W=w;H=h;wave.width=w*d;wave.height=h*d}
    g.setTransform(d,0,0,d,0,0);g.clearRect(0,0,w,h);const p=w<700?10:15,cols=Math.ceil(w/p/2),rows=Math.floor(h/p/2),hole=(w<700?74:98)+amp*30;
    for(let i=-cols;i<=cols;i++){const x=i*p,u=Math.abs(x)/w*2,o=Math.abs(i)*.42-T*(rec?7:1.1);
      const v=(.5+.5*Math.sin(o))*(.45+.55*Math.sin(o*.37+1.3)**2)*(1-u*.55),A=(.06+.13*v)*(1-amp)+amp*(.1+.86*v);
      for(let j=-rows;j<=rows;j++){const y=j*p;if(x*x+y*y<hole*hole)continue;const m=Math.abs(j)/rows,on=m<=A;const r=on?p*.4*(1-.45*m):p*.09;g.fillStyle=on?(amp>.5?'#69a7ff':'#3f7fd8'):'#2b3444';g.beginPath();g.arc(w/2+x,h/2+y,r,0,7);g.fill()}}};
  new ResizeObserver(draw).observe(wave);
  const time=s=>'0:'+String(Math.floor(s)).padStart(2,'0');
  clock.every(wave,dt=>{T+=calm?0:dt;amp+=((rec?1:0)-amp)*(1-Math.exp(-dt*8));if(rec){t+=dt;const n=Math.min(SAY.length,Math.floor(t*4.6));if(n>seen){seen=n;say.querySelectorAll('w').forEach((e,i)=>e.classList.toggle('on',i<n))}hint.textContent=n>=SAY.length?`${time(t)}  Let go to send`:time(t)}if(!calm||rec||amp>.01)draw()});
  const down=()=>{if(rec)return;words();t=0;seen=0;rec=true;btn.classList.add('on')};
  const up=()=>{if(!rec)return;rec=false;btn.classList.remove('on');
    if(t<1){hint.textContent='In the app, a short tap starts a live call. Here, hold it.';words();return}
    hint.textContent='Press and hold';const bars=Array.from({length:26},(_,i)=>`<u style="height:${Math.round(6+22*Math.abs(Math.sin(i*1.3)*Math.sin(i*.37+.6)))}px"></u>`).join('');
    say.innerHTML=`<div class="vb"><i>${icon('Play',22)}</i><span>${bars}</span>${time(t)}</div>`;
    if(seen<9){say.insertAdjacentHTML('beforeend','<div class="rp">That was short. Hold a little longer and Mike hears all of it.</div>');return}
    const milk=seen>=SAY.length?' The milk reminder is set.':'';
    clock.wait(calm?0:900).then(()=>{if(rec)return;say.insertAdjacentHTML('beforeend',`<div class="rp">The message to Mum is ready: “I’ll be ten minutes late.” Send it?</div><div class="act"><button type="button">Allow</button><button type="button">Deny</button></div>`);
      say.querySelector('.act').onclick=e=>{const b=e.target.closest('button');if(!b)return;const ok=b.textContent==='Allow';say.querySelector('.act').remove();say.querySelector('.rp').textContent=(ok?'Sent to Mum.':'I didn’t send it.')+milk}})};
  btn.addEventListener('pointerdown',e=>{if(e.button)return;btn.setPointerCapture(e.pointerId);down()});for(const n of['pointerup','pointercancel','lostpointercapture'])btn.addEventListener(n,up);
  btn.addEventListener('contextmenu',e=>e.preventDefault());
  btn.addEventListener('keydown',e=>{if(e.key===' '||e.key==='Enter'){e.preventDefault();down()}});btn.addEventListener('keyup',e=>{if(e.key===' '||e.key==='Enter')up()});btn.addEventListener('blur',up);
  return {down,up,btn};
}
