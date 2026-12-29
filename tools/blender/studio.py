"""Isolated asset checks and fixed Workbench previews. See run.ps1."""
import hashlib
import json
import math
from pathlib import Path
import sys
import time

import bpy
from mathutils import Vector
import numpy as np

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
sys.path.insert(0, str(HERE))


def bounds(obj, graph):
    evaluated = obj.evaluated_get(graph)
    coords = np.empty(len(evaluated.data.vertices)*3, dtype=np.float32)
    evaluated.data.vertices.foreach_get('co', coords)
    matrix = np.array(evaluated.matrix_world)
    world = coords.reshape(-1, 3) @ matrix[:3, :3].T + matrix[:3, 3]
    return np.array([world.min(0), world.max(0)])


def islands(mesh):
    parents = list(range(len(mesh.vertices)))

    def root(i):
        while i != parents[i]:
            parents[i] = parents[parents[i]]
            i = parents[i]
        return i

    for edge in mesh.edges:
        i, j = edge.vertices
        parents[root(i)] = root(j)
    return len({root(i) for i in range(len(parents))})


def inspect(scene, cfg):
    graph = bpy.context.evaluated_depsgraph_get()
    meshes = [t for t in scene.objects if t.type == 'MESH' and not t.hide_render
              and t.visible_get() and len(t.data.polygons)]
    if not meshes:
        raise ValueError('No renderable meshes')
    boxes = {t.name: bounds(t, graph) for t in meshes}
    all_boxes = np.array(list(boxes.values()))
    box = np.array([all_boxes[:, 0].min(0), all_boxes[:, 1].max(0)])
    if not np.isfinite(box).all() or np.any(box[1] <= box[0]):
        raise ValueError('Invalid scene bounds')
    rigs = {o.name: len(o.data.bones) for o in scene.objects if o.type == 'ARMATURE'}
    actions = {a.name: list(a.frame_range) for a in bpy.data.actions}
    warnings = []
    parts = {}
    for name, count in cfg.get('parts', {}).items():
        mesh = scene.objects[name].data
        n = islands(mesh)
        parts[name] = dict(islands=n, vertices=len(mesh.vertices), bounds=boxes[name].tolist())
        if count != n:
            warnings.append(f'{name}: {n} islands, expected {count}')
    if 'shirt' in cfg:
        belt = boxes['High waist']
        if belt[1, 0]-belt[0, 0] > .55*(box[1, 0]-box[0, 0]):
            warnings.append('Waist spans arms')
        if boxes[cfg['shirt']][0, 2] > belt[1, 2]:
            warnings.append('Shirt above belt')
    anchors = {}
    for name in cfg.get('anchors', []):
        node = scene.objects.get(name)
        if node:
            anchors[name] = list(node.matrix_world.translation)
        else:
            warnings.append('Missing node '+name)
    if cfg.get('rig') and not rigs:
        warnings.append('Missing rig')
    if len(actions) < cfg.get('clips_min', 0):
        warnings.append('Missing clips')
    return dict(bounds=box.tolist(), meshes=len(meshes), mesh_names=list(boxes), rigs=rigs, actions=actions,
                parts=parts, anchors=anchors, warnings=warnings)


def render(scene, box, out, views):
    scene.render.engine = 'BLENDER_WORKBENCH'
    scene.world = bpy.data.worlds.new('Review')
    scene.world.color = (.052, .064, .084)
    sh = scene.display.shading
    sh.light = 'STUDIO'
    sh.color_type = 'MATERIAL'
    sh.show_specular_highlight = False
    sh.show_cavity = True
    sh.cavity_type = 'WORLD'
    sh.show_shadows = False
    scene.view_settings.view_transform = 'Standard'
    scene.render.image_settings.file_format = 'PNG'
    scene.render.resolution_percentage = 100
    cam = bpy.data.objects.new('Review', bpy.data.cameras.new('Review'))
    scene.collection.objects.link(cam)
    scene.camera = cam
    cam.data.type = 'ORTHO'
    center = Vector(np.mean(box, axis=0))
    span = float(np.linalg.norm(np.subtract(box[1], box[0])))
    for name, angle, height, scale, width, pixels in views:
        target = center if height is None else Vector((0, 0, height))
        cam.location = target + Vector((math.sin(angle), -math.cos(angle), 0))*max(5, span*2)
        cam.rotation_euler = (math.pi/2, 0, angle)
        cam.data.ortho_scale = scale or span*1.06
        scene.render.resolution_x = width
        scene.render.resolution_y = pixels
        scene.render.filepath = str(out/(name+'.png'))
        bpy.ops.render.render(write_still=True)


def cat_ground(scene):
    rig = scene.objects['CatRig']
    actions = rig.animation_data_create()
    original, frame = actions.action, scene.frame_current
    result = {}
    for clip in bpy.data.actions:
        actions.action = clip
        start, end = map(int, clip.frame_range)
        samples = []
        for f in sorted({start, (start+end)//2, end}):
            scene.frame_set(f)
            graph = bpy.context.evaluated_depsgraph_get()
            samples.append(min(bounds(t, graph)[0, 2] for t in scene.objects
                               if t.type == 'MESH' and t.visible_get() and not t.hide_render))
        result[clip.name] = [float(z) for z in samples]
    actions.action = original
    scene.frame_set(frame)
    return result


def main():
    start = time.monotonic()
    key, mode, dest, frames, *override = sys.argv[sys.argv.index('--')+1:]
    out = Path(dest)
    cfg = json.loads((HERE/'models.json').read_text(encoding='utf8'))[key]
    src = Path(override[0]) if override else ROOT/cfg['file']
    if not bpy.app.background or not src.is_file():
        raise ValueError(f'Background Blender and existing input required: {src}')
    digest = hashlib.sha256(src.read_bytes()).hexdigest()
    if src.suffix.lower() == '.blend':
        bpy.ops.wm.open_mainfile(filepath=str(src), load_ui=False, use_scripts=False)
    elif src.suffix.lower() == '.glb':
        bpy.ops.wm.read_factory_settings(use_empty=True)
        bpy.ops.import_scene.gltf(filepath=str(src), disable_bone_shape=True,
                                  guess_original_bind_pose='frame_mesh' not in cfg)
    else:
        raise ValueError('Expected .blend or .glb')
    scene = bpy.context.scene
    report = inspect(scene, cfg)
    if 'frame_mesh' in cfg:
        report['camera_bounds'] = bounds(scene.objects[cfg['frame_mesh']],
                                         bpy.context.evaluated_depsgraph_get()).tolist()
        report['client_scale'] = cfg['client_scale']
        report['warnings'].append('Check tack in HorseModelRenderTest: Blender GLB import can distort Object_115')
    if key == 'cat' and mode == 'inspect' and 'CatRig' in report['rigs']:
        report['ground_z'] = cat_ground(scene)
    report.update(source=str(src), sha256=digest, mode=mode, blender=bpy.app.version_string)
    if mode == 'cloth':
        if key != 'hero':
            raise ValueError('Cloth trial requires the 02 hero')
        from cloth_trial import simulate
        render(scene, report['bounds'], out, [('before', .38, 1.204, .72, 800, 700)])
        report['trial'] = simulate(scene, cfg, out, int(frames))
        bpy.ops.wm.save_as_mainfile(filepath=str(out/'drape.blend'), copy=True)
        report['after'] = inspect(scene, cfg)
    if mode != 'inspect':
        if key == 'hero':
            views = [('front', 0, .845, 1.82, 640, 1100),
                     ('chest', .38, 1.204, .72, 800, 700)]
            if mode == 'full':
                views.extend([('quarter', .67, .845, 1.82, 640, 1100),
                              ('side', math.pi/2, .845, 1.82, 640, 1100),
                              ('back', math.pi, .845, 1.82, 640, 1100),
                              ('knees', .14, .505, .46, 800, 900)])
        else:
            angles = [0, math.pi/2] if mode == 'quick' else [0, .67, math.pi/2, math.pi]
            views = [(f'view{i}', a, None, None, 720, 720) for i,a in enumerate(angles)]
        render(scene, report.get('camera_bounds', report['bounds']), out, views)
        if mode == 'cloth':
            from compare import pair
            pair(out/'before.png', out/'chest.png', out/'comparison.png')
    if hashlib.sha256(src.read_bytes()).hexdigest() != digest:
        raise RuntimeError('Source changed during run')
    report['seconds'] = round(time.monotonic()-start, 2)
    report['summary'] = {k: report[k] for k in ('meshes','rigs','seconds','warnings','trial') if k in report}
    (out/'report.json').write_text(json.dumps(report, indent=2), encoding='utf8')


if __name__ == '__main__':
    main()
