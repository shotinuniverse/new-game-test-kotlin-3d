"""Report base and Idle coordinates and weights for specified vertex indices."""
import json
from pathlib import Path
import sys
import bpy

source,out,*ids=sys.argv[sys.argv.index('--')+1:]
out=Path(out)
if out.exists(): raise FileExistsError(out)
bpy.ops.wm.open_mainfile(filepath=source,load_ui=False,use_scripts=False)
obj=bpy.context.scene.objects['Undershirt']
rig=next(o for o in bpy.context.scene.objects if o.type=='ARMATURE')
rig.animation_data_create().action=bpy.data.actions['Idle']; bpy.context.scene.frame_set(0)
ev=obj.evaluated_get(bpy.context.evaluated_depsgraph_get()); mesh=ev.to_mesh()
rows=[]
for s in ids:
    i=int(s); v=obj.data.vertices[i]
    rows.append({'index':i,'base_world':list(obj.matrix_world@v.co),
                 'idle_world':list(ev.matrix_world@mesh.vertices[i].co),
                 'groups':{obj.vertex_groups[g.group].name:g.weight for g in v.groups}})
ev.to_mesh_clear()
out.write_text(json.dumps(rows,indent=2),encoding='utf8')
