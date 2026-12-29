// One recognisable task on a phone. The words on the pill, the approval and its buttons
// are the ones version 1.0 shows; the people, the place and the two light apps are made up.
import {icon,mark,orb,clock} from './kit.js';

const keys='<div>'+[...'qwertyuiop'].map(c=>`<b>${c}</b>`).join('')+'</div><div>'+[...'asdfghjkl'].map(c=>`<b>${c}</b>`).join('')+'</div><div><b class="w"></b>'+[...'zxcvbnm'].map(c=>`<b>${c}</b>`).join('')+'<b class="w"></b></div><div><b class="w"></b><b class="sp"></b><b class="w"></b></div>';
const food=(a,b,c)=>`<i style="background:${a}"><svg viewBox="0 0 72 72"><circle cx="36" cy="39" r="24" fill="#fff" opacity=".92"/><circle cx="36" cy="39" r="17" fill="${b}"/><circle cx="30" cy="35" r="4.5" fill="${c}"/><circle cx="42" cy="38" r="4.5" fill="${c}"/><circle cx="34" cy="47" r="4.5" fill="${c}"/></svg></i>`;
export const REPLY='Little Basil, 4 minutes from the station. Open until 23:00. Is 19:30 good?';

export const phoneHTML=()=>`
<div class="ph" data-at="mike">
  <div class="bar"><span>18:12</span><i></i><b></b></div>
  <section class="scr mk on" data-s="mike">
    <header>${icon('Menu',24)}<div><strong>Dinner with Dana</strong>This phone</div>${icon('NewChat',24)}</header>
    <main><div class="ub">Dana asked where we’re eating. Find a place near the station and answer her.</div><div class="work"><canvas data-orb="#69a7ff"></canvas><span>Working on your phone</span></div><div class="re" hidden></div></main>
    <div class="cmp">${icon('Add',24)}<span>Message, or type / for skills</span><em>${icon('Voice',23)}</em></div>
  </section>
  <section class="scr msg" data-s="msg">
    <header><span class="av">D</span>Dana</header>
    <div class="log"><span class="day">Today</span><div class="bb">Just left work</div><div class="bb q">Where are we eating tonight? Somewhere near the station would be great</div></div>
    <div class="typebar"><p></p><i>${icon('Send',22)}</i></div><div class="keys">${keys}</div>
  </section>
  <section class="scr map" data-s="map">
    <svg viewBox="0 0 412 880"><path d="M0 0h412v880H0z" fill="#ebe8dd"/><path d="M-20 300C80 250 120 330 210 300s120-90 230-60v120c-90-20-130 40-220 60S70 380-20 420z" fill="#b9dbe6"/><path d="M250 40h190v130H250zM20 60h110v90H20z" fill="#cfe2bf"/><g fill="none" stroke="#fff" stroke-linecap="round"><path stroke-width="17" d="M-10 215 430 130M170-10l60 480M320-10l40 480"/><path stroke-width="8" d="M-10 110 420 40M70-10l40 480M-10 470 420 400M250-10l30 300M10 190l90 280M390 60l-90 400"/></g><path d="M170-10l60 480" stroke="#f4cf74" stroke-width="9" fill="none"/><g transform="translate(196 232)"><rect x="-17" y="-17" width="34" height="34" rx="9" fill="#26261f"/><path d="M-7-8H7V5H-7zM-7-1H7M-5 9l-3 4M5 9l3 4" stroke="#fff" stroke-width="2.2" fill="none" stroke-linecap="round"/></g></svg>
    <span class="pin a" style="left:262px;top:262px"></span><span class="pin" style="left:120px;top:300px"></span><span class="pin" style="left:336px;top:330px"></span>
    <div class="find">${icon('Search',22)}<q></q></div>
    <div class="list"><div>${food('#cfe2bf','#e9643f','#fbe3a0')}<strong>Little Basil</strong><span>4.7 · Italian · Open until 23:00<br>4 min walk from Central Station</span></div><div>${food('#f4d9b8','#7d9a4d','#f0efe6')}<strong>Green Fork</strong><span>4.4 · Salads · Closes 20:00<br>6 min walk</span></div><div>${food('#d8d3ea','#d9a441','#8c3b2a')}<strong>Noodle Yard</strong><span>4.2 · Asian · Open until 22:00<br>11 min walk</span></div></div>
  </section>
  <div class="pill"><canvas data-orb="#69a7ff"></canvas><span>Starting</span><button class="stop" aria-label="Stop the demo" tabindex="-1"></button></div>
  <div class="note" role="group" aria-label="Mike asks before sending"><small>${mark(18)} Hey Mike · Dinner with Dana</small><strong>Send this Messages message?</strong><p><b>To:</b> Dana<br><b>Message:</b> ${REPLY}</p><div><button data-a="deny">Deny</button><button data-a="allow">Allow</button></div></div>
  <span class="ring"></span>
</div>`;

export function heroPhone(box,on={}){
  box.innerHTML=phoneHTML();const ph=box.firstElementChild,$=s=>ph.querySelector(s);
  const pill=$('.pill'),label=pill.querySelector('span'),dot=orb(pill.querySelector('canvas'),'#69a7ff');orb($('.work canvas'),'#69a7ff');
  let run=0;
  const go=s=>{ph.dataset.at=s;ph.querySelectorAll('.scr').forEach(e=>e.classList.toggle('on',e.dataset.s===s))};
  const say=(s,c='#69a7ff')=>{label.textContent=s;dot.color=c};
  const tap=(el,dx=.5,dy=.5)=>{const k=ph.getBoundingClientRect().width/ph.offsetWidth,a=ph.getBoundingClientRect(),b=el.getBoundingClientRect(),r=$('.ring');r.style.left=((b.left-a.left+b.width*dx)/k-8)+'px';r.style.top=((b.top-a.top+b.height*dy)/k-8)+'px';r.classList.remove('go');void r.offsetWidth;r.classList.add('go');on.tap?.(b.left+b.width*dx,b.top+b.height*dy)};
  const type=async(el,s,w,ms)=>{for(let i=1;i<=s.length;i++){el.textContent=s.slice(0,i);if(i%9===0){const r=el.getBoundingClientRect();on.look?.(r.left+r.width*.6,r.top+r.height)}await w(ms)}};
  const reset=()=>{$('.typebar p').textContent='';$('.find q').textContent='';$('.map').classList.remove('found','picked');$('.q').classList.remove('seen');ph.querySelectorAll('.new').forEach(e=>e.remove());$('.note').classList.remove('on');pill.classList.remove('on');$('.work').hidden=false;$('.re').hidden=true;box.dataset.state='run'};
  const add=(cls,t)=>{const e=document.createElement('div');e.className='bb pop new '+cls;e.textContent=t;$('.log').append(e);return e};
  const guard=id=>async ms=>{await clock.wait(ms);if(id!==run)throw 'gone'};
  async function play(fast){
    const id=++run,w=guard(id);reset();
    try{
      go('mike');if(!fast)await w(1700);
      say('Reading the screen');go('msg');pill.classList.add('on');await w(800);
      $('.q').classList.add('seen');{const r=$('.q').getBoundingClientRect();on.look?.(r.left+r.width/2,r.top)}await w(1500);
      say('Opening an app');await w(500);go('map');await w(650);
      tap($('.find'),.5);say('Typing');await w(450);await type($('.find q'),'dinner near Central Station',w,34);await w(260);
      $('.map').classList.add('found');say('Reading the screen');await w(1500);
      tap($('.list>div'));say('Tapping');$('.map').classList.add('picked');await w(1150);
      say('Opening an app');go('msg');$('.q').classList.remove('seen');await w(700);
      tap($('.typebar p'));say('Typing');await w(420);await type($('.typebar p'),REPLY,w,26);await w(350);
      ask();
    }catch(e){if(e!=='gone')throw e}
  }
  function ask(){say('Approve in Hey Mike','#f6b86a');$('.note').classList.add('on');box.dataset.state='ask';const r=$('.note').getBoundingClientRect();on.look?.(r.left+r.width*.7,r.top+r.height)}
  async function answer(ok){
    if(box.dataset.state!=='ask')return;const id=++run,w=guard(id);box.dataset.state='run';
    try{
      $('.note').classList.remove('on');
      if(ok){say('Tapping');await w(520);tap($('.typebar i'));await w(240);const t=$('.typebar p');t.textContent='';add('me',REPLY);await w(1300);say('Reading the screen');add('','Perfect, see you there!');await w(1500)}
      else{say('Working');await w(900)}
      say('Done','#78e2b4');await w(900);pill.classList.remove('on');go('mike');$('.work').hidden=true;const r=$('.re');r.hidden=false;
      r.textContent=ok?'Done. I suggested Little Basil at 19:30, and Dana said yes.':'Nothing was sent. The reply is still typed in the chat with Dana, if you want to change it.';
      box.dataset.state='end';on.end?.(ok);
    }catch(e){if(e!=='gone')throw e}
  }
  function skip(){++run;reset();go('msg');pill.classList.add('on');$('.typebar p').textContent=REPLY;ask()}
  function halt(){if(box.dataset.state==='end')return;++run;$('.note').classList.remove('on');say('Stopping');setTimeout(()=>{pill.classList.remove('on');go('mike');$('.work').hidden=true;$('.re').hidden=false;$('.re').textContent='Stopped. Nothing was sent.';box.dataset.state='end';on.end?.(false)},420)}
  ph.addEventListener('click',e=>{const a=e.target.closest('[data-a]');if(a)answer(a.dataset.a==='allow');else if(e.target.closest('.stop'))halt()});
  return {play,answer,skip,halt,box};
}
