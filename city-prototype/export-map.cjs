const fs=require('fs'),vm=require('vm'),crypto=require('crypto'),path=require('path')
const source=fs.readFileSync(path.join(__dirname,'city.js'),'utf8')
const cut=source.indexOf('const gl=view')
if(cut<0)throw Error('Missing renderer boundary')
let code=source.slice(0,cut)
const a=code.indexOf('function draw('),b=code.indexOf('box(1950,1100')
code=code.slice(0,a)+`function draw(points,h,color){
 if(points.some(p=>p[0]<-700||p[0]>6500||p[2]<-1500||p[2]>3500))return
 records.push({points,h,color})
}
`+code.slice(b)
code += '\nfunction free(X,Z){return X>-400&&X<4400&&Z>-650&&Z<3000&&!occupied(X,Z)&&!wet(X,Z)&&!walls.some(b=>inside(X,Z,b))}'
const context={records:[]}
vm.runInNewContext(code,context,{timeout:60000})
const data={version:1,scale:200/366,origin:[1900,893],geometry:context.records}
const json=JSON.stringify(data,(key,value)=>typeof value==='number'&&key!=='scale'?Math.round(value*1000)/1000:value)
fs.writeFileSync(path.join(__dirname,'city-map.json'),json)
console.log(data.geometry.length,'records',Buffer.byteLength(json),'bytes',crypto.createHash('sha256').update(json).digest('hex'))
