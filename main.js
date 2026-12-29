import {Face} from './face.js';
import {heroPhone} from './phone.js';
import {asks} from './ask.js';
import {desk} from './desk.js';
import {voice} from './voice.js';
import {tour} from './tour.js';
import {clock,orb,calm} from './kit.js';
const $=s=>document.querySelector(s),root=document.documentElement;

// the face: eyes follow what Mike does on the phone, or your pointer when he waits
const place=(w,h)=>w<=760?[w/2,664,1.95]:w<1100?[w*.5+70+133,232,w<900?2.15:2.35]:w<1360?[w/2+104+158,238,2.9]:[w/2+348,250,3.55];
const small=innerWidth<=760;
const face=new Face($('#face'),{shell:'#05211d',eye:'#05211d',rest:'#69bfb0',pitch:small?9:12,place});
const again=$('#again');
const hero=heroPhone($('#heroPhone'),{look:(x,y)=>face.see(x,y),tap:(x,y)=>{face.see(x,y);face.poke(x,y)},end(){again.hidden=false}});
again.addEventListener('click',()=>{again.hidden=true;hero.play()});
const low=(w,h)=>w<=760?[w/2,h*.36,1.8]:[w/2,h*.45,3.3];
const face2=new Face($('#face2'),{shell:'#7fd4c1',eye:'#ffffff',rest:'#1d4a42',pitch:small?9:12,place:low});
addEventListener('pointermove',e=>{if(e.pointerType!=='mouse')return;if(hero.box.dataset.state!=='run')face.see(e.clientX,e.clientY);face2.see(e.clientX,e.clientY)},{passive:true});
for(const f of[face,face2])f.canvas.parentElement.addEventListener('pointerdown',e=>{if(!e.target.closest('.device,a,button'))f.poke(e.clientX,e.clientY)});
if(calm){for(const f of[face,face2]){f.wake=1;f.draw()}hero.skip()}
else{clock.every(face.canvas,dt=>face.step(dt));clock.every(face2.canvas,dt=>{face2.sleep=innerHeight+scrollY>root.scrollHeight-40&&performance.now()-moved>2600;face2.step(dt)});
  document.fonts.ready.then(()=>hero.play())}
let moved=0;addEventListener('pointermove',()=>moved=performance.now(),{passive:true});addEventListener('scroll',()=>moved=performance.now(),{passive:true});

const A=asks($('#asks')),D=desk($('#desk'),$('#deskAgain')),V=voice($('#hold'),$('#holdText'),$('#say'),$('#wave'));

// the Stop control: it really holds the clock everything here runs on
const big=$('#big'),label=big.querySelector('span'),bo=orb(big.querySelector('canvas'),'#69a7ff'),S=['Reading the screen','Opening an app','Typing','Tapping','Scrolling','Working'];
let si=0,left=1.5;clock.every(big,dt=>{if(calm)return;left-=dt;if(left<0){left=1.5;label.textContent=S[si=(si+1)%S.length]}});
const hold=on=>{clock.held=on;if(on)$('#reel').pause();root.classList.toggle('held',on);big.classList.toggle('off',on);label.textContent=on?'Stopped':S[si];big.querySelector('.stop').setAttribute('aria-label',on?'Start the page again':'Stop all movement on this page')};
big.querySelector('.stop').addEventListener('click',()=>{if(!clock.held)T.stop();hold(!clock.held)});

// using a demo starts the page again; only looking at it does not
const wakes='.hero .device button,#again,#asks button,#desk button,#deskAgain,#hold,#say button';
for(const n of['click','pointerdown','keydown'])document.addEventListener(n,e=>{if(!clock.held||!e.target.closest)return;if(n==='click'?e.target.closest(wakes):e.target.closest('#hold')&&(n==='pointerdown'||e.key===' '||e.key==='Enter'))hold(false)},true);

// the film: plays only when asked, and Stop pauses it too
const reel=$('#reel'),play=$('#play'),roll=()=>{T.stop();reel.controls=true;reel.play().catch(()=>{});reel.focus({preventScroll:true})};
play.addEventListener('click',roll);reel.addEventListener('click',()=>{if(!reel.controls)roll()});
reel.addEventListener('play',()=>play.classList.add('gone'));reel.addEventListener('ended',()=>{play.classList.remove('gone');reel.controls=false;reel.load()});

const T=tour({btn:$('#tour'),bar:$('#guide'),ring:$('#ring'),A,D,V,resume:()=>{$('#reel').pause();if(clock.held)hold(false)}});
document.querySelectorAll('#tour canvas').forEach(c=>orb(c,'#83d9ca'));
if(!calm)$('#tour').hidden=false;
// put the download for this device first
if(/Windows/.test(navigator.userAgent)){const d=$('.dl'),w=d.lastElementChild,a=d.firstElementChild;w.classList.remove('line');a.classList.add('line');d.prepend(w);const t=$('.two');t.prepend(t.lastElementChild)}
if(new URLSearchParams(location.search).has('qa'))window.Q={hero,A,D,V,T,face,face2,clock};
