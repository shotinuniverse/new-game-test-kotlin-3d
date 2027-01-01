const fs=require('fs'),path=require('path')
const root=path.join(__dirname,'../shared/src/main')
const source=fs.readFileSync(path.join(root,'kotlin/game/shared/CityStreets.kt'),'utf8')
const streets=source.split('\n').filter(s=>s.trimStart().startsWith('Street(')).map(s=>
  [...s.matchAll(/CityPoint\((-?[\d.]+)f,(-?[\d.]+)f\)/g)].map(m=>[+m[1],+m[2]]))
const dir=path.join(root,'resources/city-facades'),cells=new Map()
for(const file of fs.readdirSync(dir).filter(f=>f.endsWith('.json')))for(const house of JSON.parse(fs.readFileSync(path.join(dir,file),'utf8'))){
  const q=house.q,xs=q.map(p=>p[0]),zs=q.map(p=>p[1])
  for(let z=Math.floor(Math.min(...zs)/16);z<=Math.floor(Math.max(...zs)/16);z++)
    for(let x=Math.floor(Math.min(...xs)/16);x<=Math.floor(Math.max(...xs)/16);x++){
      const k=x+','+z;if(!cells.has(k))cells.set(k,[]);cells.get(k).push(q)
    }
}
function inside(x,z,q){
  let result=false
  for(let i=0,j=q.length-1;i<q.length;j=i++){
    const [a,b]=q[i],[c,d]=q[j]
    if((b>z)!=(d>z)&&x<(c-a)*(z-b)/(d-b)+a)result=!result
  }
  return result
}
let samples=0,blocked=0
const affected=new Map()
for(const [index,street] of streets.entries())for(let i=1;i<street.length;i++){
  const [a,b]=[street[i-1],street[i]],n=Math.ceil(Math.hypot(b[0]-a[0],b[1]-a[1])/2)
  for(let j=0;j<n;j++){
    const t=(j+.5)/n,x=a[0]+(b[0]-a[0])*t,z=a[1]+(b[1]-a[1])*t
    samples++
    if((cells.get(Math.floor(x/16)+','+Math.floor(z/16))||[]).some(q=>inside(x,z,q))){
      blocked++
      affected.set(index,(affected.get(index)||0)+1)
    }
  }
}
console.log({streets:streets.length,samples,insideHouseFootprints:blocked,affected:[...affected]})
