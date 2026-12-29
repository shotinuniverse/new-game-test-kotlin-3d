// Export only surveyed house footprints. The original map remains the collision authority.
const fs=require('fs'), path=require('path'), vm=require('vm')
const root=path.join(__dirname,'../shared/src/main/resources/city-facades')
let source=fs.readFileSync(path.join(__dirname,'city.js'),'utf8')
source=source.slice(0,source.indexOf('const gl=view'))
const a=source.indexOf('function draw('), b=source.indexOf('box(1950,1100')
if(a<0||b<0)throw Error('Missing map exporter boundaries')
source=source.slice(0,a)+'function draw(){}\n'+source.slice(b)
source=source.replace('function box(',`function house(p,h,color,base=0){
  houses.push({p:p.map(([x,z])=>[(x-1900)*200/366,(z-893)*200/366]),h:Math.round(h*1000)/1000,color})
  solid(p,h,color,base)
}
function box(`)
for(const [old,replacement] of [
 ['solid(p,(wood?', 'house(p,(wood?'],
 ['solid(q,wood?', 'house(q,wood?'],
 [' solid(p,h,color,base)\n if(h&&base===0)', ' if(h&&base===0)markRural(p,h,color)\n solid(p,h,color,base)\n if(h&&base===0)']
]){
 if(!source.includes(old))throw Error('Missing house call '+old)
 source=source.replace(old,replacement)
}
source=source.replace('function box(',`function markRural(p,h,color){
 houses.push({p:p.map(([x,z])=>[(x-1900)*200/366,(z-893)*200/366]),h:Math.round(h*1000)/1000,color})
}
function box(`)
const context={houses:[]}
source+='\nfunction free(X,Z){return X>-400&&X<4400&&Z>-650&&Z<3000&&!occupied(X,Z)&&!wet(X,Z)&&!walls.some(b=>inside(X,Z,b))}'
vm.runInNewContext(source,context,{timeout:60000})
const houses=context.houses.map(({p,h,color})=>{
 const q=[p[0],p[1],p[3],p[2]].map(v=>v.map(n=>Math.round(n*1000)/1000))
 const x=q.reduce((s,p)=>s+p[0],0)/4,z=q.reduce((s,p)=>s+p[1],0)/4
 return {q,h,x,z,wood:color[0]>=175&&color[2]<=108}
})
const cells=new Map(), key=(x,z)=>Math.floor(x/32)+','+Math.floor(z/32)
for(const house of houses){
 const xs=house.q.map(p=>p[0]),zs=house.q.map(p=>p[1])
 for(let z=Math.floor((Math.min(...zs)-10)/32);z<=Math.floor((Math.max(...zs)+10)/32);z++)
 for(let x=Math.floor((Math.min(...xs)-10)/32);x<=Math.floor((Math.max(...xs)+10)/32);x++){
  const k=x+','+z;if(!cells.has(k))cells.set(k,[]);cells.get(k).push(house)
 }
}
function distance(x,z,q){
 let inside=false,best=Infinity
 for(let i=0,j=3;i<4;j=i++){
  const [ax,az]=q[j],[bx,bz]=q[i],dx=bx-ax,dz=bz-az
  if((az>z)!=(bz>z)&&x<(bx-ax)*(z-az)/(bz-az)+ax)inside=!inside
  const t=Math.max(0,Math.min(1,((x-ax)*dx+(z-az)*dz)/(dx*dx+dz*dz)))
  best=Math.min(best,Math.hypot(x-ax-t*dx,z-az-t*dz))
 }
 return inside?0:best
}
const chunks=new Map()
for(const house of houses){
 const {q,x,z,h,wood}=house
 const exposed=[],scores=[],open=[]
 for(let i=0;i<4;i++){
  const a=q[i],b=q[(i+1)%4],dx=b[0]-a[0],dz=b[1]-a[1],len=Math.hypot(dx,dz)
  const mx=(a[0]+b[0])/2,mz=(a[1]+b[1])/2
  let nx=dz/len,nz=-dx/len
  if(nx*(mx-x)+nz*(mz-z)<0){nx=-nx;nz=-nz}
  const clear=(X,Z)=>(cells.get(key(X,Z))||[]).every(n=>n===house||distance(X,Z,n.q)>=.40)
  let mask=0,free=0
  for(let j=0;j<32;j++){
   const t=(j+.5)/32
   if(clear(a[0]+dx*t+nx*.55,a[1]+dz*t+nz*.55)){mask|=1<<j;free++}
  }
  open[i]=mask|0
  if(free>=4){
   exposed.push(i)
   let score=len*.12*free/32+free/8
   for(const d of [1,2,4,7])if(clear(mx+nx*d,mz+nz*d))score+=1
   scores[i]=score
  }
 }
 if(!exposed.length)continue
 const front=exposed.reduce((a,b)=>scores[a]>=scores[b]?a:b)
 const id=(Math.imul(Math.round(x*1000),73856093)^Math.imul(Math.round(z*1000),19349663))|0
 const k=Math.floor((Math.min(...q.map(p=>p[0]))+Math.max(...q.map(p=>p[0])))/128)+'_'+
  Math.floor((Math.min(...q.map(p=>p[1]))+Math.max(...q.map(p=>p[1])))/128)
 if(!chunks.has(k))chunks.set(k,[])
 chunks.get(k).push({q,h,wood,front,exposed,open,id})
}
fs.mkdirSync(root,{recursive:true})
for(const [k,items] of chunks)fs.writeFileSync(path.join(root,k+'.json'),JSON.stringify(items))
fs.writeFileSync(path.join(root,'index.txt'),[...chunks.keys()].sort().join('\n')+'\n')
console.log(chunks.size+' chunks, '+[...chunks.values()].reduce((n,a)=>n+a.length,0)+' houses')
