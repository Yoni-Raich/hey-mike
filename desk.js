// One chat on two screens. Answer it on either one and the work goes on.
import {icon,mark,orb,clock,calm} from './kit.js';
const Q='The two forms ask for a phone number differently. Which one should I keep?';
const OPT=['Keep one field, with country code','Keep the short one','Keep both, with clear labels'];
const END=['One phone field, with the country code. Old bookings still open.','One short phone field. Old bookings still open.','Both fields stay, now labelled “Mobile” and “Landline”.'];
const row=(ic,t,time,sub,c,sel)=>`<div class="row${sel?' sel':''}"${c?` style="--c:${c}"`:''}><i>${icon(ic,15)}</i><b>${t}</b><time>${time}</time><small>${sub}</small></div>`;
const win=`<div class="win" role="group" aria-label="Mike on Windows">
<div class="tb">${mark(14)}Mike<i><svg height="12" viewBox="0 0 46 12"><path d="M18 6h10" stroke="currentColor"/></svg><svg height="12" viewBox="0 0 46 12"><path d="M18.5 1.5h9v9h-9z" fill="none" stroke="currentColor"/></svg><svg height="12" viewBox="0 0 46 12"><path d="m18 1 10 10M28 1 18 11" stroke="currentColor"/></svg></i></div>
<div class="rail"><div><b>${icon('Layers')}</b>All</div><div><b>${icon('Pin')}</b>Pinned</div><div><b>${icon('Files')}</b>Projects</div><div><b>${icon('Laptop')}</b>This PC</div><div><b>${icon('Add')}</b>Add</div></div>
<div class="side"><h4>Everything</h4><small>9 chats</small><div class="nc">${icon('NewChat',19)}New chat<kbd>Ctrl N</kbd></div>
<div class="grp" data-g></div><div data-me></div>
<div class="grp">TODAY</div>${row('Check','Rename the holiday photos','40 min','214 files renamed')}${row('Check','Dinner with Dana','1 h','On the phone')}${row('Check','Summarise the meeting','2 h','3 decisions, 5 tasks')}
<div class="grp">YESTERDAY</div>${row('Check','Slides for Monday','1 d','12 slides')}${row('Check','Why the build is slow','1 d','Two steps ran twice')}</div>
<div class="pane"><div class="ph-h"><canvas data-o width="36" height="36"></canvas><div><b>One booking form</b><small>C:\\work\\garden-cafe · Codex</small></div><span class="st"></span></div><div class="flow"></div><div class="comp">${icon('Add')}Add an instruction…</div></div></div>`;
const phone=`<div class="device" role="group" aria-label="The same chat on the phone"><div class="ph" data-at="mike"><div class="bar"><span>18:40</span><i></i><b></b></div><section class="scr mk on"><header>${icon('Menu',24)}<div><strong>One booking form</strong><span data-sub></span></div>${icon('NewChat',24)}</header><main></main><div class="cmp" style="margin-bottom:26px">${icon('Add',24)}<span>Add an instruction…</span><em>${icon('Voice',23)}</em></div></section></div></div>`;

export function desk(box,again){
  box.innerHTML=win+phone;const $=s=>box.querySelector(s),flow=$('.flow'),main=$('main'),st=$('.st'),head=orb($('[data-o]'),'#69a7ff');
  let run=0,answer=null;
  const both=f=>[flow,main].forEach((e,i)=>f(e,i));
  const state=(s,c,col)=>{st.textContent=s;st.dataset.c=c;head.color=col;$('[data-sub]').textContent='On your PC · '+s;const g=$('[data-g]');g.className='grp '+(c==='needs'?'n':c==='done'?'':'w');g.textContent=c==='needs'?'NEEDS YOU 1':c==='done'?'JUST NOW':'WORKING 1';
    $('[data-me]').innerHTML=row(c==='needs'?'Info':c==='done'?'Check':'Autorenew','One booking form','now',c==='needs'?'Asks: Which one should I keep?':c==='done'?'Done':'garden-cafe',c==='needs'?'#f6b86a':c==='done'?'#83d9ca':'#69a7ff',true)};
  const steps=()=>{const e=[];both(b=>{const s=document.createElement('div');s.className='steps';b.append(s);e.push(s)});return t=>e.forEach(s=>{s.querySelector('.now')?.classList.remove('now');if(t)s.insertAdjacentHTML('beforeend',`<div class="now">${t}</div>`)})};
  async function play(){
    const id=++run,w=async ms=>{if(!calm)await clock.wait(ms);if(id!==run)throw 'gone'};again.hidden=true;box.dataset.state='run';
    try{
      both(b=>b.innerHTML='<div class="ub">Merge the two booking forms into one page, then check it in the browser.</div>');state('Working','work','#69a7ff');
      let s=steps();s('Read both booking pages');await w(1100);s('Compared 14 fields');await w(1200);s('Started <code>booking.html</code>');await w(1300);s();
      state('Asks you','needs','#f6b86a');
      both(b=>b.insertAdjacentHTML('beforeend',`<div class="askc pop"><small>${icon('Assistant',18)}Mike is asking</small><strong>${Q}</strong>${OPT.map((o,i)=>`<button type="button" data-n="${i}"><b>${i+1}</b>${o}</button>`).join('')}</div>`));
      box.dataset.state='ask';const n=await new Promise(r=>answer=r);if(id!==run)throw 'gone';box.dataset.state='run';
      both(b=>{b.querySelector('.askc').remove();b.insertAdjacentHTML('beforeend',`<div class="ansd">You answered<b>${OPT[n]}</b></div>`)});state('Working','work','#69a7ff');await w(700);
      s=steps();s('Wrote the phone field');await w(1100);s('Opened the page in the browser');await w(1300);s('Sent a test booking');await w(1300);s();
      state('Done','done','#83d9ca');both(b=>b.insertAdjacentHTML('beforeend',`<div class="re">The booking form is one page now. ${END[n]} A test booking went through.</div>`));box.dataset.state='end';again.hidden=false;
    }catch(e){if(e!=='gone')throw e}
  }
  box.addEventListener('click',e=>{const b=e.target.closest('[data-n]');if(b)answer?.(+b.dataset.n)});again.addEventListener('click',play);
  let on=false;const start=()=>{if(!on){on=true;play()}};
  new IntersectionObserver(e=>e.at(-1).isIntersecting&&start(),{rootMargin:'-25% 0px'}).observe(box);
  state('Working','work','#69a7ff');both(b=>b.innerHTML='<div class="ub">Merge the two booking forms into one page, then check it in the browser.</div>');
  return {start,box,option:i=>box.querySelectorAll('.device [data-n]')[i]};
}
