"""Experimental underarm weight redistribution on a separate scene copy."""
import hashlib
import json
import math
from pathlib import Path
import sys
import bpy

src, dest = map(Path, sys.argv[sys.argv.index('--')+1:])
src,dest=src.resolve(),dest.resolve()
if not src.is_file() or dest.exists() or src==dest:
    raise ValueError('Use an existing source and a new output file')
dest.parent.mkdir(parents=True,exist_ok=True)
sha=hashlib.sha256(src.read_bytes()).hexdigest()
bpy.ops.wm.open_mainfile(filepath=str(src),load_ui=False,use_scripts=False)
obj=bpy.context.scene.objects['Undershirt']
for name in ('leftArm','rightArm','chest'):
    if obj.vertex_groups.get(name) is None:
        raise ValueError('Missing vertex group '+name)
target=obj.vertex_groups['chest']
changed=[]

def smooth(a,b,x):
    t=max(0,min(1,(x-a)/(b-a)))
    return t*t*(3-2*t)

for v in obj.data.vertices:
    p=obj.matrix_world @ v.co
    # Bone names follow anatomical sides: negative world X is the right side.
    arm=obj.vertex_groups['rightArm' if p.x<0 else 'leftArm']
    # Localised around the worst stretched underarm edges in Idle 0.
    fade=smooth(.08,.115,abs(p.x))*(1-smooth(.18,.23,abs(p.x)))
    fade*=smooth(1.14,1.19,p.z)*(1-smooth(1.30,1.36,p.z))
    if fade<=0:
        continue
    old={g.group:g.weight for g in v.groups}
    delta=old.get(arm.index,0)*.45*fade
    if delta<1e-7:
        continue
    new=dict(old); new[arm.index]-=delta; new[target.index]=new.get(target.index,0)+delta
    # Retain the four strongest influences and renormalise to the original total.
    new=dict(sorted(new.items(),key=lambda kv:kv[1],reverse=True)[:4])
    scale=sum(old.values())/sum(new.values())
    new={k:w*scale for k,w in new.items()}
    changed.append((v.index,old,new))
for i,old,new in changed:
    for g in old: obj.vertex_groups[g].remove([i])
    for g,w in new.items():
        if w>1e-8: obj.vertex_groups[g].add([i],w,'REPLACE')
bpy.ops.wm.save_as_mainfile(filepath=str(dest),copy=True)
if hashlib.sha256(src.read_bytes()).hexdigest()!=sha:
    raise RuntimeError('Input changed')
report={'source':str(src),'source_sha256':sha,'candidate':str(dest),
        'candidate_sha256':hashlib.sha256(dest.read_bytes()).hexdigest(),
        'changed_vertices':len(changed),'method':'transfer up to 45% arm influence to chest, smooth regional falloff, max four groups',
        'max_weight_change':max((abs(new.get(g,0)-old.get(g,0)) for _,old,new in changed for g in set(old)|set(new)),default=0),
        'rationale':'test whether abrupt relative arm/torso motion contributes to worst underarm edge stretch; not a confirmed diagnosis',
        'status':'unapproved experiment'}
dest.with_suffix('.json').write_text(json.dumps(report,indent=2),encoding='utf8')
