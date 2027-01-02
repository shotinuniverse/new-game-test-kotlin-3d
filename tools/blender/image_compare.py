"""Compare two rendered PNGs pixel-by-pixel; no claim of anatomical correctness."""
import json
import sys
from pathlib import Path
import numpy as np
sys.path.insert(0, str(Path(__file__).resolve().parent))
from compare import pair, read_img, write_png

old, new, dest = map(Path, sys.argv[sys.argv.index('--')+1:])
if dest.exists():
    raise FileExistsError(dest)
dest.mkdir(parents=True)
a, b = read_img(old), read_img(new)
if a.shape != b.shape:
    raise ValueError('Image dimensions differ')
delta = np.abs(a[:, :, :3]-b[:, :, :3])
pair(old, new, dest/'pair.png')
heat = np.zeros_like(a)
heat[:, :, 0] = np.clip(delta.max(axis=2)*8, 0, 1)
heat[:, :, 3] = 1
write_png(dest/'difference-x8.png', heat)
def foreground(img):
    # Valid only when the corner samples an identical, flat background.
    bg = img[0, 0, :3]
    return np.max(np.abs(img[:, :, :3] - bg), axis=2) > .04

ma, mb = foreground(a), foreground(b)
union = np.logical_or(ma, mb).sum()
silhouette = {'iou': float(np.logical_and(ma, mb).sum()/union) if union else None,
              'old_pixels': int(ma.sum()), 'new_pixels': int(mb.sum()),
              'assumption': 'flat background sampled at top-left; threshold 0.04 linear; shadows and background variation can distort mask'}
report = {'old': str(old), 'new': str(new), 'size': list(a.shape[:2][::-1]),
          'mean_absolute_rgb_linear': float(delta.mean()),
          'max_absolute_rgb_linear': float(delta.max()),
          'changed_fraction_gt_1_255_linear': float((delta.max(axis=2)>1/255).mean()),
          'silhouette': silhouette,
          'note': 'Pixel difference in Blender decoded linear values, not geometric error; camera and light must match.'}
(dest/'report.json').write_text(json.dumps(report, indent=2), encoding='utf-8')
