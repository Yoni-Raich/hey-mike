// Mike's face on a wall of dots. Everything is worked out per dot on the GPU from the
// app's own logo shape (viewBox 38 64 180 129), so the eyes can move between dots.
const VS=`
attribute vec2 p;
uniform vec2 res,at,look;uniform float k,pitch,dpr,blink,t,wake;uniform vec4 tap;
uniform vec3 shell,eye,rest;
varying vec3 col;varying float a;
float box(vec2 q,vec2 c,vec2 h,float r){vec2 d=abs(q-c)-h+r;return length(max(d,0.))+min(max(d.x,d.y),0.)-r;}
void main(){
  vec2 q=(p-at)/k+vec2(128.,128.5);           // page px -> logo units
  float s=pitch/k;                             // one dot in logo units
  float outer=box(q,vec2(128.5,128.5),vec2(77.5,64.5),54.);
  float visor=box(q,vec2(128.,125.5),vec2(60.5,38.5),33.);
  float ears=min(box(q,vec2(53.,135.5),vec2(15.,18.5),9.),box(q,vec2(203.,135.5),vec2(15.,18.5),9.));
  float head=max(outer,-visor);
  float open=max(.09,1.-blink);
  vec2 l=look*vec2(9.,6.);
  float eyes=min(box(q,vec2(106.5,125.5)+l,vec2(10.,18.*open),min(10.,18.*open)),box(q,vec2(149.5,125.5)+l,vec2(10.,18.*open),min(10.,18.*open)));
  float inHead=smoothstep(s*.55,-s*.55,head),inEar=smoothstep(s*.55,-s*.55,ears)*step(0.,outer);
  float inEye=smoothstep(s*.34,-s*.5,eyes),inVisor=smoothstep(s*.4,-s*.4,visor);
  // light from the upper left, as a real halftone would print it
  float lit=clamp(.62-.0052*(q.y-128.)-.0022*(q.x-128.),0.,1.);
  float rim=smoothstep(-15.,0.,outer);
  float body=mix(.86,.52,rim*(1.-lit))*(.72+.42*lit);
  float v=max(inHead*body,inEar*(.42+.3*lit));
  float d=distance(p,tap.xy),wave=exp(-pow((d-tap.z)/(pitch*2.6),2.))*tap.w;
  float bg=.1+.035*sin(p.x*.011+t*.5)*sin(p.y*.013-t*.4);
  bg*=1.-inVisor*.45;
  float grow=clamp(wake*2.2-(distance(q,vec2(128.,125.))/150.),0.,1.);
  v*=grow;inEye*=clamp(wake*3.-1.4,0.,1.);
  float z=max(max(v,bg),inEye*.94)+wave*.35*(1.-inEye);
  col=mix(mix(rest,shell,clamp(max(inHead,inEar)*grow+wave*.8,0.,1.)),eye,inEye);a=1.;
  gl_Position=vec4(p/res*2.-1.,0.,1.);gl_Position.y*=-1.;
  gl_PointSize=max(1.,pitch*dpr*min(z,1.08));
}`;
const FS=`precision mediump float;varying vec3 col;varying float a;uniform float px;
void main(){float d=length(gl_PointCoord-.5);gl_FragColor=vec4(col,1.)*smoothstep(.5,.5-px,d);}`;
const rgb=h=>[1,3,5].map(i=>parseInt(h.slice(i,i+2),16)/255);

export class Face{
  constructor(canvas,o){
    Object.assign(this,{canvas,pitch:12,look:[0,0],to:[0,0],blink:0,wake:0,t:0,tap:[0,0,0,0],next:2.4,sleep:false},o);
    const g=this.g=canvas.getContext('webgl',{alpha:true,antialias:false,premultipliedAlpha:true});
    if(!g){this.flat(true);return}
    this.build();
    // a GPU reset or a phone short on memory takes the context away: draw it plainly, then come back
    canvas.addEventListener('webglcontextlost',e=>{e.preventDefault();this.g=null;this.flat(true)});
    canvas.addEventListener('webglcontextrestored',()=>{this.g=g;this.build();this.fit();this.wake=1;this.draw();this.flat(false)});
    new ResizeObserver(()=>{this.fit();this.draw()}).observe(canvas);this.fit();
  }
  build(){
    const g=this.g;if(g.isContextLost())return;
    const mk=(k,s)=>{const x=g.createShader(k);g.shaderSource(x,s);g.compileShader(x);if(!g.getShaderParameter(x,g.COMPILE_STATUS))throw Error(g.getShaderInfoLog(x));return x};
    const pr=this.pr=g.createProgram();g.attachShader(pr,mk(g.VERTEX_SHADER,VS));g.attachShader(pr,mk(g.FRAGMENT_SHADER,FS));g.linkProgram(pr);g.useProgram(pr);
    this.u={};for(let i=0;i<g.getProgramParameter(pr,g.ACTIVE_UNIFORMS);i++){const n=g.getActiveUniform(pr,i).name;this.u[n]=g.getUniformLocation(pr,n)}
    this.buf=g.createBuffer();g.bindBuffer(g.ARRAY_BUFFER,this.buf);g.enableVertexAttribArray(0);g.bindAttribLocation(pr,0,'p');
    g.enable(g.BLEND);g.blendFunc(g.ONE,g.ONE_MINUS_SRC_ALPHA);
  }
  // no WebGL: the same face as a plain drawing
  flat(on){
    const c=this.canvas;c.style.visibility=on?'hidden':'';if(this.still)this.still.hidden=!on;if(!on||this.still)return;
    const d=this.still=document.createElement('div'),svg=`<svg xmlns="http://www.w3.org/2000/svg" viewBox="38 64 180 129"><g fill="${this.shell}"><rect x="38" y="117" width="30" height="37" rx="9"/><rect x="188" y="117" width="30" height="37" rx="9"/><path fill-rule="evenodd" d="M105 64h47a54 54 0 0 1 54 54v21a54 54 0 0 1-54 54h-47a54 54 0 0 1-54-54v-21a54 54 0 0 1 54-54M100.5 87h55a33 33 0 0 1 33 33v11a33 33 0 0 1-33 33h-55a33 33 0 0 1-33-33v-11a33 33 0 0 1 33-33"/></g><g fill="${this.eye}"><rect x="96.5" y="107.5" width="20" height="36" rx="10"/><rect x="139.5" y="107.5" width="20" height="36" rx="10"/></g></svg>`;
    const f=()=>{const [x,y,k]=this.place(c.clientWidth,c.clientHeight);d.style.cssText=`position:absolute;pointer-events:none;left:${c.offsetLeft}px;top:${c.offsetTop}px;width:${c.clientWidth}px;height:${c.clientHeight}px;background:url('data:image/svg+xml,${encodeURIComponent(svg)}') no-repeat ${x-90*k}px ${y-64.5*k}px/${180*k}px ${129*k}px`};
    d.setAttribute('aria-hidden','true');c.after(d);new ResizeObserver(f).observe(c);f();
  }
  fit(){
    const g=this.g;if(!g)return;const c=this.canvas,w=c.clientWidth,h=c.clientHeight;if(!w||!h)return;
    this.dpr=Math.min(2,devicePixelRatio||1);c.width=w*this.dpr;c.height=h*this.dpr;this.w=w;this.h=h;
    g.viewport(0,0,c.width,c.height);const P=this.pitch,V=P*.866,pts=[];
    for(let r=0,y=V/2;y<h+V;y+=V,r++)for(let x=r%2?P:P/2;x<w+P;x+=P)pts.push(x,y);
    this.n=pts.length/2;g.bufferData(g.ARRAY_BUFFER,new Float32Array(pts),g.STATIC_DRAW);g.vertexAttribPointer(g.getAttribLocation(this.pr,'p'),2,g.FLOAT,false,0,0);
  }
  // look at a point given in viewport px
  see(x,y){if(!this.w)return;const r=this.canvas.getBoundingClientRect(),[ax,ay]=this.place(this.w,this.h);this.to=[Math.max(-1,Math.min(1,(x-r.left-ax)/520)),Math.max(-1,Math.min(1,(y-r.top-ay)/380))]}
  poke(x,y){const r=this.canvas.getBoundingClientRect();this.tap=[x-r.left,y-r.top,0,1]}
  step(dt){
    this.t+=dt;this.wake=Math.min(1,this.wake+dt/1.1);
    const f=1-Math.exp(-dt*9);this.look=this.look.map((v,i)=>v+(this.to[i]-v)*f);
    this.next-=dt;if(this.next<-.2)this.next=2.6+Math.random()*3.4;
    const b=this.sleep?1:this.next<0?Math.sin(Math.min(1,-this.next/.2)*Math.PI):0;this.blink+=(b-this.blink)*(1-Math.exp(-dt*(this.sleep?5:40)));
    this.tap[2]+=dt*620;this.tap[3]*=Math.exp(-dt*2.1);this.draw();
  }
  draw(){
    const g=this.g,u=this.u;if(!g||!this.w)return;const [x,y,k]=this.place(this.w,this.h);
    g.uniform2f(u.res,this.w,this.h);g.uniform2f(u.at,x,y);g.uniform1f(u.k,k);g.uniform1f(u.pitch,this.pitch);g.uniform1f(u.dpr,this.dpr);
    g.uniform2f(u.look,...this.look);g.uniform1f(u.blink,this.blink);g.uniform1f(u.t,this.t);g.uniform1f(u.wake,this.wake);g.uniform4f(u.tap,...this.tap);
    g.uniform3f(u.shell,...rgb(this.shell));g.uniform3f(u.eye,...rgb(this.eye));g.uniform3f(u.rest,...rgb(this.rest));g.uniform1f(u.px,1.6/(this.pitch*this.dpr));
    g.clearColor(0,0,0,0);g.clear(g.COLOR_BUFFER_BIT);g.drawArrays(g.POINTS,0,this.n);
  }
}
