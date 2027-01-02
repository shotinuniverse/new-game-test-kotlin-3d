"""Stage an approximate grip for inspection, never touching game assets."""
import hashlib
import json
import math
from pathlib import Path
import sys
import bpy
from mathutils import Matrix, Vector, Quaternion
from mathutils.bvhtree import BVHTree

hero,weapon,out=map(Path,sys.argv[sys.argv.index('--')+1:])
hero,weapon,out=hero.resolve(),weapon.resolve(),out.resolve()
out.mkdir(parents=True,exist_ok=False)
hashes={str(p):hashlib.sha256(p.read_bytes()).hexdigest() for p in (hero,weapon)}
bpy.ops.wm.open_mainfile(filepath=str(hero),load_ui=False,use_scripts=False)
scene=bpy.context.scene
rig=next(o for o in scene.objects if o.type=='ARMATURE')
rig.animation_data_create().action=bpy.data.actions['Idle']; scene.frame_set(0)
# Explicit test pose, not the game animator's grip. Bend finger bones in local X.
fingers=[p for p in rig.pose.bones if p.name.startswith(('rightIndex','rightMiddle','rightRing','rightLittle','rightThumb'))]
for p in fingers:
    p.rotation_mode='QUATERNION'
    p.rotation_quaternion=Quaternion((1,0,0),math.radians(45 if 'Thumb' in p.name else 65))
bpy.context.view_layer.update()
head=lambda name: rig.matrix_world @ rig.pose.bones[name].head
wrist=head('wrist'); index=head('rightIndex1'); little=head('rightLittle1'); middle=head('rightMiddle1')
center=(wrist+middle)*.5
axis=(index-little).normalized()
existing=set(scene.objects)
bpy.ops.import_scene.gltf(filepath=str(weapon))
imported=[o for o in scene.objects if o not in existing]
root=bpy.data.objects.new('TrialGripAnchor',None); scene.collection.objects.link(root)
for o in imported:
    if o.parent is None: o.parent=root
root.location=center
root.rotation_euler=Vector((0,0,1)).rotation_difference(axis).to_euler()
bpy.context.view_layer.update()

def mesh_world(obj):
    ev=obj.evaluated_get(bpy.context.evaluated_depsgraph_get()); m=ev.to_mesh()
    verts=[ev.matrix_world @ v.co for v in m.vertices]; faces=[tuple(p.vertices) for p in m.polygons]
    ev.to_mesh_clear(); return verts,faces

body=scene.objects['HeroBody']; bv,bf=mesh_world(body)
body_bvh=BVHTree.FromPolygons(bv,bf)
pairs=0
for obj in imported:
    if obj.type=='MESH' and obj.data.polygons:
        v,f=mesh_world(obj); pairs+=len(body_bvh.overlap(BVHTree.FromPolygons(v,f)))
scene.render.engine='BLENDER_WORKBENCH'; scene.display.shading.light='STUDIO'
scene.display.shading.color_type='MATERIAL'; scene.display.shading.show_cavity=True
scene.world=bpy.data.worlds.new('Grip review'); scene.world.color=(.052,.064,.084)
scene.view_settings.view_transform='Standard'
scene.render.resolution_x=800; scene.render.resolution_y=800; scene.render.resolution_percentage=100
cam=bpy.data.objects.new('Grip review',bpy.data.cameras.new('Grip review')); scene.collection.objects.link(cam)
cam.data.type='ORTHO'; cam.data.ortho_scale=.38; scene.camera=cam
for name,offset in [('front',Vector((0,-2,0))),('side',Vector((2,0,0))),('top',Vector((0,0,2)))]:
    cam.location=center+offset; cam.rotation_euler=(center-cam.location).to_track_quat('-Z','Y').to_euler()
    scene.render.filepath=str(out/(name+'.png')); bpy.ops.render.render(write_still=True)
bpy.ops.wm.save_as_mainfile(filepath=str(out/'grip-trial.blend'),copy=True)
for p,h in hashes.items():
    if hashlib.sha256(Path(p).read_bytes()).hexdigest()!=h: raise RuntimeError('Input changed')
(out/'report.json').write_text(json.dumps({'inputs':hashes,'position':list(center),'weapon_axis':list(axis),
    'finger_bones':len(fingers),'finger_rotation_local_x_deg':65,'thumb_rotation_local_x_deg':45,
    'body_weapon_surface_face_overlap_candidates':pairs,
    'warning':'staged grip, not runtime; entire masked body mesh checked, BVH surface intersections only; contact not established'},indent=2),encoding='utf8')
