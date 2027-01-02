"""Verify a saved applied pose against its stored matrix_basis values."""
import json
import sys
from pathlib import Path
import bpy

source, report, name = sys.argv[sys.argv.index('--')+1:]
pose=next(p for p in json.loads(Path(report).read_text(encoding='utf8'))['poses'] if p['name']==name)
bpy.ops.wm.open_mainfile(filepath=source,load_ui=False,use_scripts=False)
rig=next(o for o in bpy.context.scene.objects if o.type=='ARMATURE')
max_error=max(abs(rig.pose.bones[n].matrix_basis[i][j]-matrix[i][j])
              for n,matrix in pose['matrix_basis'].items() for i in range(4) for j in range(4))
print('maximum matrix error',max_error)
if max_error>1e-5: raise RuntimeError('Pose was not preserved')
