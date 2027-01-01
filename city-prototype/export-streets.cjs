// Derive street axes from the same strip boundaries that place the houses.
const fs=require('fs'),vm=require('vm'),path=require('path')
const source=fs.readFileSync(path.join(__dirname,'city.js'),'utf8')
let code=source.slice(0,source.indexOf('const gl=view'))
const start=code.indexOf('function draw('),end=code.indexOf('box(1950,1100')
code=code.slice(0,start)+'function draw(){}\n'+code.slice(end)
const marker=' for(let i=1;i<xs.length;i++)for(let j=0;j<rows;j++){'
if(!code.includes(marker))throw Error('Strip definition changed')
code=code.replace(marker,`
 const drift=(X,t)=>[1320,1369,1990,2330,2790,2955,3290,2720,667,xs[0],xs.at(-1)].includes(X)?0:Math.sin(X*.017)*Math.sin(Math.PI*t)*Math.min(29,rows*7)
 const swap=([x,z])=>across?[z,x]:[x,z]
 const add=(points,primary)=>streets.push({points:points.map(swap),primary,wood})
 for(let j=0;j<=rows;j++){
  const t=j/rows
  const primary=!across && j>0 && j<rows && xs.length>=10
  add(xs.map(x=>[x+drift(x,t),line(x,j)]),primary)
 }
 for(let i=0;i<xs.length;i++){
  const x=xs[i]
  const primary=!across && [1320,1369,1990,2330,2790,2955,3290,2720].includes(x)
  add(Array.from({length:rows+1},(_,j)=>[x+drift(x,j/rows),line(x,j)]),primary)
 }
`+marker)
const gateMarker='    if(b-a<5)continue'
if(!code.includes(gateMarker))throw Error('Gate definition changed')
code=code.replace(gateMarker,`
    if(k===gateIndex){
     const m=a-gate/2
     const pts=horizontal
      ?[point(m,side===0?-gap:h+gap),point(m,side===0?depth:h-depth)]
      :[point(side===2?-gap:w+gap,depth+m),point(side===2?depth:w-depth,depth+m)]
     yards.push(pts)
    }
`+gateMarker)
const context={streets:[],yards:[]}
code+='\nfunction free(X,Z){return X>-400&&X<4400&&Z>-650&&Z<3000&&!occupied(X,Z)&&!wet(X,Z)&&!walls.some(b=>inside(X,Z,b))}\n'
code+=`
for(const points of roads)streets.push({points,primary:true,wood:false})
// Join the surveyed bridge ends to the street axes on their respective banks.
for(const [x,z,w,d] of bridges){
 const alongX=w>d
 for(const sign of [-1,1]){
  const end=alongX?[x+sign*w,z]:[x,z+sign*d]
  let best=null,score=Infinity
  for(const street of streets)for(let i=1;i<street.points.length;i++){
   const a=street.points[i-1],b=street.points[i]
   const dx=b[0]-a[0],dz=b[1]-a[1],len=dx*dx+dz*dz
   if(!len)continue
   const t=Math.max(0,Math.min(1,((end[0]-a[0])*dx+(end[1]-a[1])*dz)/len))
   const p=[a[0]+t*dx,a[1]+t*dz]
   const forward=sign*(alongX?p[0]-end[0]:p[1]-end[1])
   if(forward<0)continue
   const dist=Math.hypot(p[0]-end[0],p[1]-end[1])
   if(dist<score){score=dist;best=p}
  }
  if(best&&score<100&&score>1)streets.push({points:[end,best],primary:true,wood:false})
 }
}
`
vm.runInNewContext(code,context,{timeout:60000})
const scale=200/366
const f=n=>n.toFixed(4)+'f'
const point=([x,z])=>'CityPoint('+f((x-1900)*scale)+','+f((z-893)*scale)+')'
const roads=context.streets.filter(s=>s.points.length>=2)
const out='package game.shared\n\n// Generated from the block boundaries in city.js.\nobject CityStreets {\n'+
 '    data class Street(val points: List<CityPoint>, val primary: Boolean, val halfWidth: Float)\n'+
 '    val streets = listOf(\n'+roads.map(s=>'        Street(listOf('+s.points.map(point).join(',')+'),'+s.primary+','+f((s.wood?9:6)*scale)+')').join(',\n')+
 '\n    )\n    val yards = listOf(\n'+context.yards.map(p=>'        listOf('+p.map(point).join(',')+')').join(',\n')+
 '\n    )\n    val routes get() = streets.map { it.points }\n}\n'
fs.writeFileSync(path.join(__dirname,'../shared/src/main/kotlin/game/shared/CityStreets.kt'),out)
console.log(roads.length+' block boundary streets')
