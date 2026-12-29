const fs=require('fs'),path=require('path')
const root=path.join(__dirname,'../client/src/main/resources/city-test')
const map=JSON.parse(fs.readFileSync(path.join(__dirname,'city-map.json'),'utf8'))
fs.mkdirSync(root,{recursive:true})
const chunks=new Map(),size=64
for(const item of map.geometry){
 const pts=item.points.map(([x,y,z])=>[(x-map.origin[0])*map.scale,y,(z-map.origin[1])*map.scale])
 const xs=pts.map(p=>p[0]),zs=pts.map(p=>p[2])
 const l=Math.min(...xs),r=Math.max(...xs),t=Math.min(...zs),b=Math.max(...zs)
 // The test section covers the market and neighbouring streets.
 if(r < -256 || l > 256 || b < -256 || t > 256 || r-l>180 || b-t>180)continue
 const x=Math.floor((l+r)/2/size),z=Math.floor((t+b)/2/size),key=x+'_'+z
 if(!chunks.has(key))chunks.set(key,[])
 chunks.get(key).push({points:pts,color:item.color,h:item.h})
}
for(const [key,items] of chunks)fs.writeFileSync(path.join(root,key+'.json'),JSON.stringify(items))
fs.writeFileSync(path.join(root,'index.json'),JSON.stringify([...chunks.keys()]))
console.log(chunks.size,'chunks')
