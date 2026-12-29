"""Align 2D images by corresponding landmarks with a similarity transform.

JSON: {"points":[{"name":"...","reference":[x,y],"moving":[x,y]}, ...]}.
Coordinates are top-left pixel coordinates. This does not correct perspective/pose.
"""
import json
import math
from pathlib import Path
import sys
import numpy as np
sys.path.insert(0,str(Path(__file__).resolve().parent))
from compare import read_img, write_png


def fit(moving,reference):
    x=np.asarray(moving,dtype=float); y=np.asarray(reference,dtype=float)
    if x.shape!=y.shape or x.ndim!=2 or x.shape[1]!=2 or len(x)<2:
        raise ValueError('At least two paired 2D points required')
    xc=x-x.mean(0); yc=y-y.mean(0)
    variance=np.sum(xc*xc)
    if variance<1e-8: raise ValueError('Moving points coincide')
    u,s,vt=np.linalg.svd(xc.T @ yc)
    d=np.eye(2); d[-1,-1]=np.sign(np.linalg.det(u@vt))
    rotation=u@d@vt
    scale=float(np.sum(s*np.diag(d))/variance)
    if not np.isfinite(scale) or scale<=1e-8: raise ValueError('Invalid scale')
    translation=y.mean(0)-scale*x.mean(0)@rotation
    predicted=scale*x@rotation+translation
    return scale,rotation,translation,np.linalg.norm(predicted-y,axis=1)


# Verify a known scale, rotation and translation, including no reflection.
sample=np.array([[0.,0.],[1,0],[0,1]])
theta=.3; rot=np.array([[math.cos(theta),-math.sin(theta)],[math.sin(theta),math.cos(theta)]])
target=2.3*sample@rot+np.array([5.,-2.])
s,r,t,res=fit(sample,target)
assert abs(s-2.3)<1e-8 and np.max(res)<1e-8 and np.linalg.det(r)>0

ref,mov,points,out=map(Path,sys.argv[sys.argv.index('--')+1:])
out.mkdir(parents=True,exist_ok=False)
data=json.loads(points.read_text(encoding='utf8'))['points']
a,b=read_img(ref),read_img(mov)
scale,rotation,translation,residual=fit([p['moving'] for p in data],[p['reference'] for p in data])
h,w=a.shape[:2]; mh,mw=b.shape[:2]
yy,xx=np.indices((h,w))
coords=(np.stack((xx,yy),axis=-1)-translation) @ rotation.T / scale
px=np.rint(coords[:,:,0]).astype(int); py=np.rint(coords[:,:,1]).astype(int)
valid=(px>=0)&(px<mw)&(py>=0)&(py<mh)
warped=np.zeros_like(a); warped[valid]=b[py[valid],px[valid]]
overlay=a.copy(); overlay[valid,:3]=.5*a[valid,:3]+.5*warped[valid,:3]; overlay[:,:,3]=1
for p in data:
    x,y=map(lambda z:int(round(z)),p['reference'])
    if 0<=x<w and 0<=y<h:
        overlay[max(0,y-5):min(h,y+6),max(0,x-1):min(w,x+2),:3]=(1,0,0)
        overlay[max(0,y-1):min(h,y+2),max(0,x-5):min(w,x+6),:3]=(1,0,0)
write_png(out/'overlay.png',overlay)
(out/'report.json').write_text(json.dumps({'reference':str(ref),'moving':str(mov),
    'scale':scale,'rotation_row':rotation.tolist(),'translation':translation.tolist(),
    'residual_pixels':{p['name']:float(x) for p,x in zip(data,residual)},
    'rms_pixels':float(np.sqrt(np.mean(residual**2))), 'control_known_transform':'pass',
    'warning':'Similarity alignment only; does not correct perspective, pose, lens distortion or establish anatomy'},indent=2),encoding='utf8')
