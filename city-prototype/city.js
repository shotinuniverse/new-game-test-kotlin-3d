// Plan coordinates, north at the top. Vertical dimensions in metres.
const scale=200/366, vertices=[],walls=[],water=[],bridges=[]
function box(x,z,w,d,h,color,base=0,a=0){
 const c=Math.cos(a),s=Math.sin(a)
 const points=Array.from({length:8},(_,i)=>{
  const u=(i&1?.5:-.5)*w,v=(i&2?.5:-.5)*d
  return [x+c*u-s*v,base+(i&4?h:0),z+s*u+c*v]
 })
 if(h)walls.push([x,z,w/2+.6,d/2+.6])
 draw(points,h,color)
}
function solid(p,h,color,base){
 draw([0,h].flatMap(y=>p.map(([x,z])=>[x,y+base,z])),h,color)
}
function draw(points,h,color){
 function face(i,j,k,l,f){
  for(const n of [i,j,k,i,k,l])vertices.push(...points[n],...color.map(t=>t*f/255))
 }
 face(4,5,7,6,1)
 if(h){
  face(0,1,5,4,.83);face(2,3,7,6,.58);face(0,2,6,4,.67);face(1,3,7,5,.91)

 }
}
box(1950,1100,9000,9000,0,[186,174,148])
function river(width,...nodes){
 for(let i=2;i<nodes.length;i+=2){
  const [x,z,X,Z]=nodes.slice(i-2,i+2),u=X-x,v=Z-z,L=Math.hypot(u,v)
  water.push([x,z,u,v,L,width/2])
  box(x+u/2,z+v/2,L+width*.31,width,0,[66,121,131],.035,Math.atan2(v,u))
 }
}
river(73,630,-100,825,240,970,380,1370,610,1610,686,1810,714,2010,700,2320,666,2460,684,2630,757,2770,856,2960,1060,3110,1220,3290,1320,3550,1360,4200,1530)
river(26,1080,490,1015,640,1006,770,1060,900,1170,1000,1370,1080,1570,1115,1800,1126,2000,1115,2220,1094,2400,1110,2550,1140,2790,1195,2940,1230,3150,1240)
river(21,1580,1114,1500,1210,1440,1350,1410,1495,1420,1580,1490,1680,1600,1750,1760,1810,1985,1837,2180,1831,2440,1780,2640,1750,2720,1755,2860,1790,2990,1850,3080,1820,3180,1710,3310,1500,3460,1370)
for(const [x,z,w,d] of [[894,308,124,20],[1320,583,22,115],[1998,701,21,97],[2950,1050,132,20],[3295,1320,20,106],[1370,1080,17,50],[1995,1115,20,49],[2330,1104,18,48],[2790,1195,17,48],[3048,1235,18,49],[1410,1495,45,18],[1985,1837,20,44],[2720,1755,18,46],[3180,1710,53,18]]){
 bridges.push([x,z,w/2,d/2]);box(x,z,w,d,0,[162,108,61],.085)
}
const inside=(x,z,[X,Z,w,d])=>Math.abs(x-X)<w&&Math.abs(z-Z)<d
function wet(x,z){
 return water.some(([X,Z,u,v,L,r])=>{
 const a=x-X,b=z-Z,t=(a*u+b*v)/L
 return t>=-r*.31&&t<=L+r*.31&&Math.abs(a*v-b*u)<L*r
 })&&!bridges.some(b=>inside(x,z,b))
}
const brick=[173,86,56]
for(const [x,z,w,d,h] of [[1900,817,104,26,10],[1859,875,23,26,6],[2010,1966,28,82,12],[2010,1966,73,21,10],[2010,1966,20,20,23],[1456,502,140,55,9],[1465,579,155,55,9],[1565,490,10,10,24],[3579,725,106,83,11],[3554,802,60,50,7],[3665,727,32,60,8],[2595,602,42,43,15],[911,934,100,40,8],[902,1008,80,45,8]])box(x,z,w,d,h,brick)
for(const [x,z,w,d] of [[2077,217,104,78],[1432,915,86,79],[3380,1990,285,148]]){
 box(x,z-d/2,w,20,10,brick)
 for(const i of [-1,1])box(x+i*(w/2-10),z,20,d,9,brick)
}
box(2232,224,130,98,0,[128,143,94],.03)
// Each strip follows two surveyed boundaries. Adjacent lots share party walls.
let count=0,seed=517
function random(){seed=(1664525*seed+1013904223)>>>0;return seed/4294967296}
const lots=[]
const reserved=[...walls,[1900,855,69,61],[2077,240,58,65],[2232,224,66,50],[1985,1950,78,78],[3580,860,50,30],[1260,1350,8,8],...bridges]
function occupied(x,z){
 return lots.some(([l,t,r,b,q])=>x>l&&x<r&&z>t&&z<b&&q.every(([X,Z],i)=>{
 const [u,v]=q[(i+1)%4]
 return (u-X)*(z-Z)-(v-Z)*(x-X)>-.58*Math.hypot(u-X,v-Z)
 }))
}
function bank(width,x){
 for(const [X,Z,u,v,,radius] of water)
  if(radius*2===width&&u>0&&X<=x&&x<=X+u)return Z+(x-X)*v/u
 throw Error('Missing bank '+x)
}
const main=x=>bank(73,x),ink=x=>bank(26,x),south=x=>bank(21,x)
const palette=[[194,175,141],[159,154,137],[174,143,123],[201,186,158],[151,159,151],[184,165,151]]
function strip(xs,top,bottom,rows,wood=false,across=false){
 // Shared junctions keep both sides of a crooked lane aligned.
 const line=(x,j)=>{
  const span=(bottom(x)-top(x))/rows
  const bend=j===0||j===rows?0:Math.sin(x*.013+j*4.2)*Math.min(15,span*.14)
  return top(x)+span*j+bend
 }
 for(let i=1;i<xs.length;i++)for(let j=0;j<rows;j++){
  const left=xs[i-1],right=xs[i],gap=wood?9:6
  const w=right-left-gap*2,h=Math.min(...[left,right].map(x=>line(x,j+1)-line(x,j)))-gap*2
  if(h<46||w<46)continue
  function point(u,v){
   const x=left+gap+u,k=(x-left)/(right-left)
   const y=n=>line(left,n)*(1-k)+line(right,n)*k
   const t=(j+v/h)/rows
   // Keep bridge approaches straight, fan minor streets out towards the water.
   const drift=X=>[1320,1369,1990,2330,2790,2955,3290,2720,667,xs[0],xs.at(-1)].includes(X)?0:Math.sin(X*.017)*Math.sin(Math.PI*t)*Math.min(29,rows*7)
   const position=[x+drift(left)*(1-k)+drift(right)*k,y(j)+gap+(y(j+1)-y(j)-2*gap)*v/h]
   return across?position.reverse():position
  }
  function build(a,b,c,d,ground=false){
   const p=[point(a,b),point(c,b),point(a,d),point(c,d)]
   const X=p.map(t=>t[0]),Z=p.map(t=>t[1])
   const l=Math.min(...X),r=Math.max(...X),t=Math.min(...Z),B=Math.max(...Z)
   if(reserved.some(([x,z,u,v])=>l<x+u+3&&r>x-u-3&&t<z+v+3&&B>z-v-3)||p.some(([x,z])=>wet(x,z)))return
   if(ground){solid(p,0,[166,155,125],.018);return}
   lots.push([l-1,t-1,r+1,B+1,[p[0],p[1],p[3],p[2]]])
   solid(p.map(([x,z],n)=>[x+(n%2?.22:-.22),z+(n<2?-.22:.22)]),.52,[112,104,90],0)
   solid(p,(wood?6.2:random()<.33?6.9:9.7)+random()*.65,wood?[182,139+random()*24,102]:palette[Math.floor(random()*palette.length)],0)
   count++
  }
  build(0,0,w,h,true)
  const depth=Math.min(16+random()*7,w*.26,h*.26)
  const entrance=[random()<.5?0:1,random()<.5?2:3]
  for(const side of [0,1,2,3]){
   const horizontal=side<2,len=horizontal?w:h-depth*2
   const n=Math.max(2,Math.round(len/(25+random()*17)))
   const gateIndex=entrance.includes(side)?1+Math.floor(random()*(n-1)):-1
   const gate=(wood?10:6)+random()*3
   const spacing=(len-(gateIndex>0?gate:0))/n
   let edge=0
   for(let k=0;k<n;k++){
    const a=edge+(k===gateIndex?gate:0)
    edge=k===n-1?len:(k+1)*spacing+(gateIndex>0&&k>=gateIndex?gate:0)+(random()-.5)*spacing*.42
    const b=edge-(wood?1+random()*3:0)
    if(b-a<5)continue
    // Occasional recessed facades, deeper yards in the timber suburbs.
    const setback=Math.min(depth*.4,random()**2*(wood?8:4.5))
    const rear=random()*depth*.23
    if(horizontal)build(a,side?h-depth+rear:setback,b,side?h-setback:depth-rear)
    else build(side===2?setback:w-depth+rear,depth+a,side===2?depth-rear:w-setback,depth+b)
   }
  }
  if(w>94&&h>80&&random()<.73){
   const u=w*(.33+random()*.23),v=h*(.41+random()*.18)
   const north=random()<.5
   build(u,north?depth:v,u+11+random()*6,north?v:h-depth)
  }
 }
}
const center=[1160,1260,1369,1490,1608,1720,1820,1990,2096,2220,2330,2442,2550,2660,2770]
strip(center,x=>main(x)+53,x=>ink(x)-20,3)
strip([2770,2860,2920],x=>main(x)+71,x=>ink(x)-20,1)
strip([1520,1630,1755,1875,1990,2112,2230,2330,2460,2570,2680,2790,2900,3010,3120],x=>ink(x)+20,x=>south(x)-20,5)
strip([1110,1220,1320,1450,1570],x=>160,x=>main(x)-59,3)
// Northern edge slopes from the garden towards the eastern bank.
strip([1570,1690,1810,1930,1990,2150,2290],x=>150+.035*(x-1990),x=>main(x)-55,4)
strip([2290,2410,2530,2650,2770,2890,2955],x=>Math.min(535+(x-2870)*.12,202+(x-2290)*.59),x=>main(x)-58,3)
strip([2955,3070,3190,3290,3400,3500],x=>535+.12*(x-2870),x=>main(x)-72,4)
strip([880,995,1110],x=>151,x=>main(x)-70,1)
strip([740,830,925,1010],x=>main(x)+85,x=>780,3,true)
strip([1590,1720,1850,1990,2130,2260,2390,2510,2620,2720,2840,2960,3080],x=>south(x)+24,x=>2150,3,true)

// Follow the banks by latitude around the narrow ends of the islands.
function edge(width,z,from,to){
 for(const [x,y,u,v,,r] of water){
  if(r*2!==width||(z-y)*(z-y-v)>0||v===0)continue
  const X=x+u*(z-y)/v
  if(X>=from&&X<=to)return X
 }
 throw Error('No shoreline at '+z)
}
const canalWest=z=>edge(26,z,990,1200)
const islandWest=z=>edge(21,z,1400,1600)
const cross=(zs,l,r,n,wood=false)=>strip(zs,l,r,n,wood,true)
cross([556,650,770,875,956],z=>canalWest(z)+23,z=>1160,1)
cross([1260,1350,1440,1495,1580,1630],z=>islandWest(z)+20,z=>1520,1)
cross([1295,1380,1480,1580,1680],z=>3120,z=>z<1370?3190:Math.min(3230,edge(21,z,3150,3460)-22),1)
cross([1355,1430,1510],z=>3230,z=>z<1370?3340:edge(21,z,3150,3460)-26,1)

// Timber suburbs wrap the tannery and meet the western crossings.
cross([790,900,1000,1100,1210,1320,1430],z=>765+(z-790)*.37,z=>Math.min(1150,z<=1000?canalWest(z)-30:1150),2,true)
cross([1085,1190,1280,1380,1495],z=>1150,z=>z<1210?1460:islandWest(z)-24,2,true)
cross([1495,1580,1680,1750],z=>1150+(z-1495)*.48,z=>islandWest(z)-32,1,true)
// Rounded outer edge of the timber quarter above the first crossing.
cross([205,305,420,530],z=>[594,533,512,526][[205,305,420,530].indexOf(z)],z=>740,2,true)

cross([530,635],z=>526+(z-530)*.99,z=>740,1,true)

// Fit small waterfront wings within the marked pockets. Sample the perimeter
// with clearance so the quay and bridge landings stay open.
function infill(px,py,angle,wood=false){
 const c=Math.cos(angle),s=Math.sin(angle)
 for(const [w,d] of [[38,21],[29,18],[22,15],[16,12]])
 for(let r=0;r<=24;r+=4)for(let i=0;i<(r?12:1);i++){
  const x=740+(px-77)*3.235+r*Math.cos(i*Math.PI/6)
  const z=780+(py-218)*3.18+r*Math.sin(i*Math.PI/6)
  const point=(u,v)=>[x+c*u-s*v,z+s*u+c*v]
  let clear=true
  for(let a=-5;a<=5&&clear;a++)for(let b=-4;b<=4;b++){
   const [X,Z]=point(a*(w/2+5)/5,b*(d/2+5)/4)
   if(!free(X,Z)||bridges.some(q=>inside(X,Z,q))){clear=false;break}
  }
  if(!clear)continue
  const q=[point(-w/2,-d/2),point(w/2,-d/2),point(-w/2,d/2),point(w/2,d/2)]
  lots.push([x-w,z-w,x+w,z+w,[q[0],q[1],q[3],q[2]]])
  solid(q,wood?6.3:7.2,wood?[181,144,105]:palette[count%palette.length],0)
  count++
  return
 }
}
for(const args of [
 [163,137,-1.23,true],[211,305,.4,true],[222,309,.26,true],
 [303,337,-1.04,true],[300,348,-1.04,true],
 [310,380,-1.18],[306,387,-1.18],[304,431,.1],
 [305,473,.12],[310,481,.86],[820,487,-1.05],[856,433,.18],
 [855,442,-.91],[893,411,.2]
])infill(...args)
// Rural approaches. The open polylines stop on either side of the river.
river(73,-60,-1400,450,-460,630,-100)
river(73,4200,1530,4950,1690,6000,2160)
const edges=[
 [[860,150],[1250,154],[1740,138],[2220,156],[2310,204],[2870,529],[3490,603],[3510,920],[3500,1270]],
 [[3140,1750],[3120,1910],[3080,2150],[2470,2150],[1980,2150],[1590,2150],[1570,1850],[1260,1710],[1140,1480],[990,1440],[745,795],[728,657],[501,535],[523,293],[595,204],[728,194]]
]
const roads=[
 [[1320,160],[1305,35],[1230,-145],[1240,-380],[1070,-900]],
 [[1990,152],[2002,30],[2070,-170],[2084,-380],[2290,-920]],
 [[2955,555],[2980,460],[3110,330],[3440,180],[3920,-245]],
 [[3500,920],[3690,943],[3960,857],[4520,840]],
 [[2720,2150],[2700,2260],[2780,2510],[3100,3070]],
 [[1990,2150],[1984,2260],[1900,2420],[1790,2860],[1660,3300]],
 [[1140,1495],[970,1510],[715,1610],[330,1600],[-610,1860]],
 [[750,790],[570,755],[300,775],[-500,490]],
 [[525,420],[330,414],[90,315],[-600,285]]
]
function segments(paths){
 return paths.flatMap(path=>path.slice(1).map(([X,Z],i)=>{
  const [x,z]=path[i],u=X-x,v=Z-z,L=Math.hypot(u,v)
  return {x,z,L,c:u/L,s:v/L}
 }))
}
const routes=segments(roads)
for(const {x,z,L,c,s} of routes)
 box(x+c*L/2,z+s*L/2,L+3,11,0,[209,190,153],.025,Math.atan2(s,c))

function ruralSite(x,z,r){
 if(Math.abs(x-3380)<145+r&&Math.abs(z-1990)<85+r)return false
 if(routes.some(p=>{
  const dx=x-p.x,dz=z-p.z,t=Math.max(0,Math.min(p.L,dx*p.c+dz*p.s))
  return Math.hypot(dx-t*p.c,dz-t*p.s)<r+7
 }))return false
 if(water.some(([X,Z,u,v,L,w])=>{
  const t=Math.max(0,Math.min(1,((x-X)*u+(z-Z)*v)/(L*L)))
  return Math.hypot(x-X-t*u,z-Z-t*v)<r+w+12
 }))return false
 return !walls.some(([X,Z,w,d])=>Math.abs(x-X)<w+r&&Math.abs(z-Z)<d+r)
  &&!lots.some(([l,t,R,b])=>x>l-r&&x<R+r&&z>t-r&&z<b+r)
}
function ruralBox(x,z,w,d,a,h,color,base=0){
 const c=Math.cos(a),s=Math.sin(a)
 const p=[0,1,2,3].map(i=>{
  const u=(i&1?.5:-.5)*w,v=(i&2?.5:-.5)*d
  return [x+c*u-s*v,z+s*u+c*v]
 })
 solid(p,h,color,base)
 if(h&&base===0){
  const r=Math.hypot(w,d)/2+1
  lots.push([x-r,z-r,x+r,z+r,[p[0],p[1],p[3],p[2]]])
  count++
 }
}
function grove(x,z,n){
 for(let i=0;i<n;i++){
  const X=x+(random()-.5)*45,Z=z+(random()-.5)*40
  if(!ruralSite(X,Z,6))continue
  const size=6+random()*6
  box(X,Z,1,1,2.4,[98,78,55])
  ruralBox(X,Z,size,size*.91,random(),size*.45,[98+random()*28,119+random()*22,81],2.2)
 }
}
for(const {x,z,L,c,s} of segments(edges)){
 const angle=Math.atan2(s,c)
 for(let band=0;band<4;band++){
  for(let t=12+random()*26;t<L;t+=30+random()*23+band*11){
   const offset=21+band*66+random()*(32+band*15)+12*Math.sin(t*.035)
   const X=x+c*t+s*offset,Z=z+s*t-c*offset
   const a=angle+(random()-.5)*(.25+band*.16)
   if(!ruralSite(X,Z,18))continue
   if(random()<[.87,.57,.24,.055][band]){
    ruralBox(X,Z,17+random()*12,12+random()*6,a,4+random()*2.6,[181,132+random()*32,99])
    const gx=X+s*29,gz=Z-c*29
    if(ruralSite(gx,gz,18))ruralBox(gx,gz,26,28,a,0,[151,151+random()*17,107],.012)
   }else if(random()<.48)grove(X,Z,2+Math.floor(random()*6))
   else if(ruralSite(X,Z,35))ruralBox(X,Z,42+random()*17,36,a,0,[171+random()*18,166,116],.009)
  }
 }
}
// Isolated homesteads continue along the roads beyond the last blocks.
for(const {x,z,L,c,s} of routes)for(let t=40;t<L;t+=68+random()*130){
 const offset=(random()<.5?1:-1)*(26+random()*22),X=x+t*c+s*offset,Z=z+t*s-c*offset
 if(!ruralSite(X,Z,21))continue
 if(random()<.55)ruralBox(X,Z,23,14,Math.atan2(s,c),4.6,[176,139,100])
 else grove(X,Z,6)
}
for(const {x,z,L,c,s} of segments(edges)){
 for(let t=50;t<L;t+=95+random()*230){
  const d=260+random()*235
  for(let i=0;i<4;i++)grove(x+c*t+s*d+random()*90,z+s*t-c*d+random()*95,7)
 }
}
const gl=view.getContext('webgl'),program=gl.createProgram()
function shader(type,src){
 const sh=gl.createShader(type)
 gl.shaderSource(sh,src);gl.compileShader(sh)
 if(!gl.getShaderParameter(sh,gl.COMPILE_STATUS))throw Error(gl.getShaderInfoLog(sh))
 gl.attachShader(program,sh)
}
shader(gl.VERTEX_SHADER,`
attribute vec3 p,col;
uniform vec4 cam;
uniform vec3 lens;
varying vec3 tint;
void main(){
 vec3 v=(p-vec3(cam.x,0.,cam.y))*vec3(.546448,1.,.546448);
 float c=cos(cam.z),s=sin(cam.z),f=v.x*s-v.z*c;
 float a=cos(cam.w),b=sin(cam.w),y=v.y-lens.z;
 float depth=f*a+y*b;
 gl_Position=vec4((v.x*c+v.z*s)*1.35/lens.x,(y*a-f*b)*1.35,depth*1.00004-.16,depth);
 tint=mix(col,vec3(.81,.85,.84),smoothstep(35.+lens.z*1.5,370.+lens.z*5.,depth));
 if(lens.y>0.){
 gl_Position=vec4(v.x/lens.y/lens.x,(-v.z+v.y*.76)/lens.y,(-v.y-v.z*.01)/100.,1.);
 tint=col*(p.y>0.?1.0:.78);
 }
}`)
shader(gl.FRAGMENT_SHADER,'precision mediump float; varying vec3 tint; void main(){gl_FragColor=vec4(tint,1.);}')
gl.linkProgram(program);gl.useProgram(program)
gl.bindBuffer(gl.ARRAY_BUFFER,gl.createBuffer())
gl.bufferData(gl.ARRAY_BUFFER,new Float32Array(vertices),gl.STATIC_DRAW)
for(const [i,name] of ['p','col'].entries()){
 const loc=gl.getAttribLocation(program,name)
 gl.enableVertexAttribArray(loc);gl.vertexAttribPointer(loc,3,gl.FLOAT,false,24,i*12)
}
gl.enable(gl.DEPTH_TEST);gl.clearColor(.81,.85,.84,1)
const starts=[[1900,893,0],[2077,290,0],[1985,1890,Math.PI],[3580,860,0],[1260,1350,0]]
let x,z,yaw,pitch=0,map=true,meters=0,seconds=0,running=false,last=performance.now()
let flying=false,height=1.68,takeoff
const keys=new Set()
function reset(){meters=seconds=0;running=false}
function start(i){flying=false;height=1.68;[x,z,yaw]=starts[i];pitch=0;reset()}
start(0)
onkeydown=e=>{
 if(e.code==='F12'){
  e.preventDefault()
  if(e.repeat)return
  map=false
  if(!flying){
   takeoff=[x,z]
   height=22
   pitch=-.55
  }else{
   if(!free(x,z))[x,z]=takeoff
   height=1.68
   pitch=0
  }
  flying=!flying
  return
 }
 keys.add(e.code)
 if(e.repeat)return
 if(e.code==='KeyM'||e.code==='Enter')map=!map
 if(e.code==='KeyR')reset()
 if(/^Digit[1-5]$/.test(e.code)){start(+e.code.slice(-1)-1);map=false}
}
onkeyup=e=>keys.delete(e.code)
onblur=()=>keys.clear()
view.onclick=()=>{map=false;view.requestPointerLock()}
onmousemove=e=>{if(document.pointerLockElement&&!map){
 yaw+=e.movementX*.0025;pitch=Math.max(-1.35,Math.min(1.35,pitch-e.movementY*.0025))
}}
function free(X,Z){
 return X>-400&&X<4400&&Z> -650&&Z<3000&&!occupied(X,Z)&&!wet(X,Z)&&!walls.some(b=>inside(X,Z,b))
}
function frame(now){
 const previous=last,dt=Math.min(.08,(now-last)/1000);last=now
 const aspect=innerWidth/innerHeight
 if(view.width!==innerWidth||view.height!==innerHeight){
 view.width=innerWidth;view.height=innerHeight;gl.viewport(0,0,innerWidth,innerHeight)
 }
 if(!map){
 const key=k=>+keys.has(k)
 yaw+=(key('ArrowRight')-key('ArrowLeft'))*dt*2
 const f=key('KeyW')-key('KeyS'),r=key('KeyD')-key('KeyA')
 if(flying){
  const speed=dt*(key('ShiftLeft')||key('ShiftRight')?65:16)
  const step=speed/scale/Math.max(1,Math.hypot(f,r))
  x=Math.max(-400,Math.min(4400,x+step*(f*Math.sin(yaw)+r*Math.cos(yaw))))
  z=Math.max(-650,Math.min(3000,z+step*(r*Math.sin(yaw)-f*Math.cos(yaw))))
  height=Math.max(1.68,Math.min(600,height+speed*(key('Space')-key('KeyQ'))))
  pitch=Math.max(-1.56,Math.min(1.56,pitch+dt*(key('ArrowUp')-key('ArrowDown'))))
 }else if(f||r){
 running=true
 const l=dt*(key('ShiftLeft')||key('ShiftRight')?5.4:2.25)/scale/Math.hypot(f,r)
 const X=x+l*(f*Math.sin(yaw)+r*Math.cos(yaw)),Z=z+l*(r*Math.sin(yaw)-f*Math.cos(yaw))
 const old=x
 if(free(X,z))x=X
 if(free(x,Z)){meters+=scale*Math.hypot(x-old,Z-z);z=Z}
 else meters+=scale*Math.abs(x-old)
 }
 if(running&&!flying)seconds+=(now-previous)/1000
 }
 stats.textContent=map?'Река Смутная  ·  Корпуса — '+count+'':flying?'Полёт · '+height.toFixed(1)+' м':meters.toFixed(1)+' м　'+seconds.toFixed(1)+' с　·　R сброс'
 help.textContent=map?'Щелчок — прогулка　·　F12 полёт':flying?'WASD　Пробел ↑　Q ↓　Shift быстрее　F12 посадка':'WASD шаг　Shift бег　Мышь или ← → обзор　M план　F12 полёт'
 gl.clear(gl.COLOR_BUFFER_BIT|gl.DEPTH_BUFFER_BIT)
 gl.uniform4f(gl.getUniformLocation(program,'cam'),map?1960:x,map?1180:z,yaw,pitch)
 gl.uniform3f(gl.getUniformLocation(program,'lens'),aspect,map?Math.max(840,1270/aspect):0,height)
 gl.drawArrays(gl.TRIANGLES,0,vertices.length/6)
 requestAnimationFrame(frame)
}
requestAnimationFrame(frame)










