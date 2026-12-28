"""Compare cached renders without reopening the reference scene."""
import struct
import sys
import zlib
from pathlib import Path

import bpy as B
import numpy as np

def read_img(path):
    im = B.data.images.load(str(path), check_existing=False)
    w, h = im.size
    px = np.empty(w * h * 4, dtype=np.float32)
    im.pixels.foreach_get(px)
    B.data.images.remove(im)
    arr = px.reshape((h, w, 4))[::-1].copy()
    return arr


def write_png(path, arr_top_down):
    h, w, _ = arr_top_down.shape
    rgb = np.clip(np.round(arr_top_down[:, :, :3] * 255.0), 0, 255).astype(np.uint8)
    raw = b''.join(b'\x00' + rgb[y].tobytes() for y in range(h))

    def chunk(tag, data):
        return (struct.pack('>I', len(data)) + tag + data +
                struct.pack('>I', zlib.crc32(tag + data) & 0xffffffff))

    ihdr = struct.pack('>IIBBBBB', w, h, 8, 2, 0, 0, 0)
    png = b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', ihdr) + chunk(b'IDAT', zlib.compress(raw, 6)) + chunk(b'IEND', b'')
    Path(path).write_bytes(png)



def pair(left, right, dest):
    a, b = read_img(left), read_img(right)
    if a.shape != b.shape:
        raise ValueError('Render both views with the same dimensions')
    if dest.exists():
        raise FileExistsError(dest)
    write_png(dest, np.concatenate((a, b), axis=1))


if __name__ == '__main__':
    pair(*(Path(s) for s in sys.argv[sys.argv.index('--')+1:]))
