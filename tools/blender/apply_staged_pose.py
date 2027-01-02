"""Apply saved matrix_basis from pose_library report to a new Blender copy."""
import hashlib
import json
from pathlib import Path
import sys
import bpy
from mathutils import Matrix

source,report,name,dest=sys.argv[sys.argv.index('--')+1:]
source,report,dest=map(Path,(source,report,dest))
if dest.exists() or not source.is_file(): raise ValueError('Existing source and new destination required')
data=json.loads(report.read_text(encoding='utf8'))
sha=hashlib.sha256(source.read_bytes()).hexdigest()
if sha!=data['sha256']: raise ValueError('Source hash does not match pose report')
pose=next((x for x in data['poses'] if x['name']==name),None)
if pose is None: raise ValueError('Pose not found')
bpy.ops.wm.open_mainfile(filepath=str(source),load_ui=False,use_scripts=False)
rig=next(o for o in bpy.context.scene.objects if o.type=='ARMATURE')
rig.animation_data_create().action=None
for bone,matrix in pose['matrix_basis'].items(): rig.pose.bones[bone].matrix_basis=Matrix(matrix)
bpy.context.view_layer.update()
dest.parent.mkdir(parents=True,exist_ok=True)
bpy.ops.wm.save_as_mainfile(filepath=str(dest),copy=True)
