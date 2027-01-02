"""Create staged diagnostic poses on a copy; no runtime animation claims."""
import hashlib
import json
import math
import sys
from pathlib import Path
import bpy
from mathutils import Matrix, Vector
sys.path.insert(0,str(Path(__file__).resolve().parent))
from studio import render

src,out=map(Path,sys.argv[sys.argv.index('--')+1:])
src,out=src.resolve(),out.resolve()
out.mkdir(parents=True,exist_ok=False)
sha=hashlib.sha256(src.read_bytes()).hexdigest()
bpy.ops.wm.open_mainfile(filepath=str(src),load_ui=False,use_scripts=False)
scene=bpy.context.scene
rig=next(o for o in scene.objects if o.type=='ARMATURE')
rig.animation_data_create().action=None
scene.frame_set(0)
arm_names=['leftArm','rightArm']
for n in arm_names+['leftLeg','rightLeg','leftKnee','rightKnee','spine','chest']:
    if n not in rig.pose.bones: raise ValueError('Missing bone '+n)

def reset():
    for pb in rig.pose.bones:
        pb.matrix_basis=Matrix.Identity(4)
    bpy.context.view_layer.update()

def rotate_world(name, axis, degrees):
    pb=rig.pose.bones[name]
    h=pb.head.copy()
    rot=Matrix.Rotation(math.radians(degrees),4,axis)
    pb.matrix=Matrix.Translation(h) @ rot @ Matrix.Translation(-h) @ pb.matrix
    bpy.context.view_layer.update()

def target_arm(name, sign, degrees):
    pb=rig.pose.bones[name]
    current=(pb.tail-pb.head).normalized()
    angle=math.radians(degrees)
    target=Vector((sign*math.sin(angle),0,-math.cos(angle))).normalized()
    rot=current.rotation_difference(target).to_matrix().to_4x4()
    h=pb.head.copy()
    pb.matrix=Matrix.Translation(h) @ rot @ Matrix.Translation(-h) @ pb.matrix
    bpy.context.view_layer.update()

poses=[('rest',[]),('arms45',[('arms',45)]),('arms90',[('arms',90)]),
       ('arms135',[('arms',135)]),('arms180',[('arms',180)]),
       ('wide_step',[('leftLeg','X',35),('rightLeg','X',-25)]),
       ('crouch',[('leftLeg','X',55),('rightLeg','X',55),('leftKnee','X',-80),('rightKnee','X',-80)]),
       ('lean',[('spine','X',25)]),('twist',[('spine','Z',25),('chest','Z',15)]),
       ('ride_diagnostic',[('leftLeg','Y',-35),('rightLeg','Y',35),('leftKnee','X',-65),('rightKnee','X',-65)]),
       ('ride_lean',[('leftLeg','Y',-35),('rightLeg','Y',35),('leftKnee','X',-65),('rightKnee','X',-65),('spine','X',20)]),
       ('weapon_windup',[('arms',45),('rightArm','X',-55),('elbow','X',-60),('chest','Z',-20)]),
       ('weapon_strike',[('arms',90),('rightArm','X',45),('elbow','X',-30),('chest','Z',20)]),
       ('weapon_guard',[('arms',45),('rightArm','X',30),('elbow','X',-75)])]
saved=[]
for label,ops in poses:
    reset()
    for op in ops:
        if op[0]=='arms':
            target_arm('leftArm',1,op[1]); target_arm('rightArm',-1,op[1])
        else:
            rotate_world(op[0],op[1],op[2])
    actual={}
    for name in arm_names:
        pb=rig.pose.bones[name]; direction=(pb.tail-pb.head).normalized()
        actual[name]=math.degrees(math.acos(max(-1,min(1,direction.dot(Vector((0,0,-1)))))))
    # Save complete pose matrices for exact reproduction without modifying original actions.
    mats={p.name:[[float(x) for x in row] for row in p.matrix_basis] for p in rig.pose.bones}
    saved.append({'name':label,'operations':ops,'arm_angle_from_down_deg':actual,'matrix_basis':mats})
    render(scene,[[-1,-.5,-.1],[1,.5,1.8]],out,
           [(label+'-front',0,.85,2.5,640,800),(label+'-side',math.pi/2,.85,2.5,640,800),
            (label+'-back',math.pi,.85,2.5,640,800)])
reset()
bpy.ops.wm.save_as_mainfile(filepath=str(out/'pose-library.blend'),copy=True)
if hashlib.sha256(src.read_bytes()).hexdigest()!=sha: raise RuntimeError('source changed')
(out/'report.json').write_text(json.dumps({'source':str(src),'sha256':sha,'poses':saved,
    'status':'staged diagnostic poses, not game actions; no ground, saddle, hand or motion validation',
    'camera':'orthographic, centre z=.85 scale=2.5 640x800 front/side/back'},indent=2),encoding='utf8')
