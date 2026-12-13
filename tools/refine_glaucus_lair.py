"""Generate one octant, mirror it, then bake connected shapes with Observer.

From the project root (Python 3.10+), run
    python src/tools/refine_glaucus_lair.py
to create the unconnected build/glaucus-lair/draft.bin for inspection.
    python src/tools/refine_glaucus_lair.py --export
requires Observer on localhost:25566 in a disposable flat test world. This
replaces the overworld volume centred at (0,80,0), including empty cells.
Only the validated native export is copied to the game resource.
"""
import argparse
import json
from urllib.parse import urlencode
from urllib.request import urlopen
from array import array
from functools import cache
from math import hypot, sin, cos, pi, atan2
from pathlib import Path
import gzip
import struct
import sys

from export_glaucus_lair import TARGET, BEACON, AIR, index, WIDTH, HEIGHT, EXTENT, BOTTOM, TOP

CYAN, SILVER = "warped_wart_block", "polished_diorite"
Q, B, P = 'smooth_quartz', 'quartz_bricks', 'quartz_pillar'
K, D, T = 'polished_blackstone_bricks', 'polished_deepslate', 'deepslate_tiles'
A, W, L = 'dark_prismarine', 'warped_planks', 'sea_lantern'
C, G = 'cyan_stained_glass', 'light_blue_stained_glass'
F, H = C + '_pane', G + '_pane'
J, V = 'diorite_wall', 'polished_blackstone_brick_wall'
E, S, WEST, N = DIR = ('east', 'south', 'west', 'north')
UP, DOWN = 'end_rod[facing=up]', 'end_rod[facing=down]'
cells = {}


def put(x, y, z, block):
    assert 0 <= z <= x <= EXTENT and BOTTOM <= y <= TOP, (x, y, z)
    cells[x, y, z] = block


def column(x, z, lo, hi, block):
    for y in range(lo, hi + 1):
        put(x, y, z, block)


@cache
def stair(block, facing, top=False):
    return f"{block.rstrip('s')}_stairs[facing={facing},half={'top' if top else 'bottom'}]"


@cache
def slab(block, top=False):
    return f"{block.rstrip('s')}_slab[type={'top' if top else 'bottom'}]"


@cache
def orient(block, sx, sz, swap):
    if 'facing=' not in block:
        return block
    face = block.split('facing=')[1].split(',')[0].split(']')[0]
    if face not in DIR:
        return block
    i = DIR.index(face)
    if (sz if i % 2 else sx) < 0:
        i = (i + 2) % 4
    if swap:
        i = (1 - i) % 4
    return block.replace('facing=' + face, 'facing=' + DIR[i])


def encode():
    palette = {AIR: 0}
    data = array('H', [65535]) * (WIDTH * WIDTH * HEIGHT)
    for (x, y, z), block in cells.items():
        for sx in (-1, 1):
            for sz in (-1, 1):
                for swap in (False, True):
                    u, v = sx*x, sz*z
                    if swap:
                        u, v = v, u
                    state = orient(block, sx, sz, swap)
                    if ':' not in state:
                        state = 'minecraft:' + state
                    i = index(u, y, v)
                    value = palette.setdefault(state, len(palette))
                    assert data[i] in (65535, value), (x, y, z, block)
                    data[i] = value
    # Preserve terrain up to the first solid of each column, clear above it.
    for base in range(0, len(data), HEIGHT):
        occupied = False
        for i in range(base, base + HEIGHT):
            if data[i] != 65535:
                occupied = True
            elif occupied:
                data[i] = 0
    header = struct.pack('>4sBbbH', b'GLA2', EXTENT, BOTTOM, TOP, len(palette))
    for state in palette:
        header += struct.pack('>H', len(state)) + state.encode('ascii')
    if sys.byteorder == 'little':
        data.byteswap()
    return gzip.compress(header + data.tobytes(), compresslevel=3, mtime=0)


def bridge():
    """Light the centreline, keep a dark walkable lane either side of it."""
    for x in range(96, 109):
        y = -max(0, (x-100)//2)
        step = x > 100 and x % 2 == 1
        for z in range(9):
            foot = -5 if x >= 106 or (x >= 102 and z >= 6) else -3
            column(x, z, foot, y-1, K if z == 8 else T)
            if z <= 5:
                paving = K if z in (3, 5) else T
                if step:
                    put(x, y, z, stair(paving, WEST))
                else:
                    put(x, y, z, L if z == 0 else slab(paving, True))
            elif z == 6:
                put(x, y, z, L)
                put(x, y+1, z, H)
            elif z == 7:
                put(x, y, z, Q)
                put(x, y+1, z, stair(Q, WEST) if step else slab(Q, True))
            else:
                put(x, y, z, stair(A, WEST) if step else slab(A, True))
                if x in (102, 107):
                    put(x, y+1, z, V)


def gate():
    """Portal centred on x=92. Carry the two blade edges into the arch piers."""
    # Arch profile measured from deck level. Each integer step has a half-step lip.
    spring = (13, 13, 13, 12, 12, 11, 10, 9, 7)
    for z, h in enumerate(spring):
        for x in range(87, 98):
            d = abs(x-92)
            face = E if x < 92 else WEST
            column(x, z, h+1, 16 if d <= 3 else h+2, K if d <= 3 else Q)
            put(x, h, z, bevel(Q, S if z >= 3 else None, True))
            if d == 3:
                put(x, h, z, L)
                put(x, h-1, z, F)
            elif d == 4:
                put(x, h, z, stair(A, S if z else face, True))
                put(x, h+1, z, W)
                put(x, h+3, z, Q)
            elif d == 5:
                put(x, h, z, bevel(Q, S if z >= 3 else None, True))
                put(x, h+1, z, Q)
                put(x, h+2, z, stair(Q, face) if z > 2 else slab(Q))
    # Paired white jambs with one recessed vertical seam on each face.
    for z in range(9, 15):
        height = (15, 16, 17, 17, 14, 11)[z-9]
        for x in range(87, 98):
            d = abs(x-92)
            face = E if x < 92 else WEST
            column(x, z, -5 if 89 <= x <= 95 else -3, 0, K)
            cap = height - max(0, d-3)*2
            mat = B
            if d >= 4:
                mat = (Q, P, K, Q, Q, K)[z-9]
            elif z == 9:
                mat = P if d != 2 else W
            elif z == 14:
                mat = K if d > 1 else Q
            column(x, z, 1, cap, mat)
            if z == 9 and d == 3:
                column(x, z, 1, 8, L)
                column(x, 8, 1, 6, H)
            if d == 5 and z == 11:
                column(x, z, 1, cap-1, A)
                put(x, 1, z, L)
            if d == 5 and z == 14:
                column(x, z, 1, cap, V)
            put(x, cap+1, z, stair(Q, N if d < 4 else face))
    # The face is shallow. In profile the continuous white strip reads as one blade.
    for y in range(15, 59):
        if y < 24:
            edge = 12 - (y-15)//3
        elif y < 34:
            edge = 8 if y < 28 else 7
        else:
            edge = max(2, 6 - max(0, (y-48)//2))
        split = 2 if y >= 34 else 0
        depth = 3 if y < 23 else 2 if y < 34 else 1
        for z in range(split, edge+1):
            for x in range(92-depth, 93+depth):
                d = abs(x-92)
                mat = K
                if y >= 34:
                    mat = K if z == 4 and y <= 50 and d == 1 else Q
                elif z >= edge-1 or z == 2 and y < 28:
                    mat = Q
                elif z == 0:
                    mat = L if d >= depth-1 else W
                elif z == 1:
                    mat = CYAN
                if z == edge and (y < 34 or y >= 49) and z > split:
                    if y < 34 and y%3 == 2 or y >= 49 and y%2:
                        mat = stair(Q, N)
                put(x, y, z, mat)
        for side in (-1, 1):
            if 16 <= y <= 26:
                put(92+side*(depth+1), y, 0, H)
            if 18 <= y <= 25:
                put(92+side*(depth+1), y, edge-1, stair(Q, N, y < 21))
            if 34 <= y <= 50:
                put(92+side, y, 2, P)
            if y in (36, 48, 54):
                put(92, y, 2, L)
    # Recessed circular socket. The glow is framed by black, then by a white chevron.
    for side in (-1, 1):
        for z in range(7):
            for dy in range(-6, 7):
                r = hypot(z, dy)
                if r > 5.7:
                    continue
                y = 30+dy
                if r < 2:
                    mat = L
                elif r < 2.7:
                    mat = CYAN
                elif r < 4.1:
                    mat = K
                else:
                    mat = Q if z >= 2 else K
                for d in (1, 2, 3):
                    put(92+side*d, y, z, mat)
                if 1.6 <= r < 2.6:
                    put(92+side*4, y, z, H)
                elif 4.1 <= r < 5.1 and z >= 3:
                    put(92+side*4, y, z, stair(Q, N, dy < 0))


def local_face(u, v):
    if abs(u) == abs(v):
        return None
    if abs(u) > abs(v):
        return WEST if u > 0 else E
    return N if v > 0 else S


def bevel(block, face, top=False):
    return stair(block, face, top) if face else slab(block, top)


def crystal():
    # The emitter rim is a single white frame around a black reveal and a 7x7 well.
    for u in range(-6, 7):
        for v in range(-6, 7):
            x, z = 89+u, 37+v
            a, b = sorted((abs(u), abs(v)), reverse=True)
            if a+b > 10:
                continue
            face = local_face(u, v)
            column(x, z, -5 if a <= 5 and a+b <= 8 else -3, 0, K)
            rim = a == 6 or a+b == 10
            if rim:
                column(x, z, 1, 8, (P, W, P, Q, K, V)[b])
                if b == 1:
                    put(x, 1, z, L)
                    put(x, 7, z, CYAN)
                if b >= 4:
                    put(x, 2, z, bevel(K, face))
                    put(x, 7, z, bevel(Q, face, True))
                put(x, 9, z, bevel(Q, face, True))
                put(x, 10, z, slab(Q))
            else:
                column(x, z, 1, 8, D)
                put(x, 9, z, L if a <= 3 else K)
                if a <= 3:
                    put(x, 10, z, L if a <= 1 else C if a == 2 else A)
                elif a == 4:
                    put(x, 10, z, slab(K))
                else:
                    put(x, 10, z, slab(Q))
            if a == 0:
                put(x, 11, z, G)
                put(x, 12, z, H)
            elif a == 1:
                put(x, 11, z, F if b == 0 else UP)

    # Align the four lenses and the finial on a half-block axis so that a
    # square 2 x 2 light and its surrounding bezel have a shared centre.
    for i in range(-8, 8):
        for j in range(-8, 8):
            x, z = 90+i, 37+j
            u, v = i+.5, j+.5
            a, b = sorted((int(abs(u)), int(abs(v))), reverse=True)
            face = local_face(u, v)
            for y in range(15, 49):
                t = int(abs(y - 30.5))
                state = facet(a, b, t, face, y <= 30)
                if state:
                    put(x, y, z, state)
    # Centre the last point directly over the emitter. Leave y=13 empty.
    put(89, 14, 37, DOWN)


def facet(a, b, t, face, lower):
    """One eighth of a cross-section. a runs outwards, b along the face.
    The first pair of layers straddles the equator at y=30.5.
    """
    if t >= 14:
        if a > 0:
            return None
        if lower:
            return J if t == 14 else G
        return P
    if t >= 12:
        if a == 0:
            return K
        if a == 1 and (t == 12 or b == 0):
            return bevel(K, face, lower) if t == 13 else K
        if a == 2 and b == 0 and t == 12:
            return slab(K, lower)
        return None

    # Two tiers. The lower pair of glass projections straddles the
    # diagonal seam, offset from the single window under the cap.
    if t >= 8:
        if b == 0 and a <= 3:
            return Q
        if a <= 2:
            return C if a == b == 2 else CYAN
        return None
    if t >= 4:
        if b == 0:
            if a <= 4:
                return Q
            if a == 5:
                return bevel(Q, face, lower) if t == 7 else Q
            if a == 6 and t < 6:
                return bevel(Q, face, lower) if t == 5 else Q
        if a == 5 and t == 4 and b <= 2:
            return Q
        if (a == 4 and b <= 3) or a == b == 3:
            return C
        if a <= 3:
            return K if t == 7 else CYAN
        return None

    # A projecting 2x2 lamp over a cyan glass bezel, inside a black diamond.
    if a == 7:
        if t == b == 0:
            return L
        if t+b == 1:
            return F
        return None
    if a == 6:
        if t+b <= 1:
            return CYAN
        if t == b == 1:
            return C
        if b > 3:
            return None
        if t+b <= 3 or t == 1:
            return K
        if t == 2 or b == 1:
            return Q
        return None
    if a == 5 and t == b == 1:
        return CYAN
    if t <= 1:
        return Q if t == 1 and b >= 4 else K
    if t == 2:
        return Q if b <= 4 else slab(Q, lower)
    if a == b == 4:
        return K
    if a+b <= 8:
        return Q
    return None


def wall():
    """Sculpted dark-cyan-white perimeter wall with a streamlined diagonal resonance crest."""
    for x in range(62, 102):
        for z in range(14, x+1):
            r = hypot(x, z)
            if r < 90.8 or r >= 101:
                continue
            u, v = abs(x-89), abs(z-37)
            if max(u, v) <= 6 and u+v <= 10:
                continue
            dist = (pi/4 - atan2(z, x))*96
            inward = WEST if x != z else None
            outward = E if x != z else None

            # 1) Sleek inner diagonal energy intake & chamfered armor buttresses (r in [90.8, 94.0))
            if r < 94.0:
                # Central glowing conduit intake aligned with the floor's x==z lantern line
                if dist < 1.35:
                    if r >= 92.6:
                        column(x, z, 1, 10, H if r < 93.4 else L)
                        put(x, 11, z, H if r < 93.4 else C)
                    elif r >= 91.2:
                        put(x, 1, z, G if dist < 0.7 else slab(A))
                    continue
                # Paired chamfered quartz + blackstone armor pylons flanking the central conduit
                if dist < 4.1:
                    if r >= 92.2:
                        if dist < 2.65:
                            cap = 10 if r >= 93.1 else 4
                            column(x, z, 1, cap, P if r < 93.1 else Q)
                            if r < 93.1:
                                put(x, 1, z, K)
                                put(x, 5, z, slab(Q))
                            else:
                                put(x, 1, z, K)
                                put(x, 11, z, slab(Q))
                        elif r >= 92.8:
                            cap = 9 if r >= 93.4 else 6
                            column(x, z, 1, cap, V if r < 93.4 else K)
                            if r < 93.4:
                                put(x, 1, z, K)
                                put(x, cap + 1, z, slab(K))
                            else:
                                put(x, 10, z, slab(Q))
                    continue
                # Slim 1-block flanking inner armor ribs echoing the outer wall fluting
                if r >= 93.1 and (abs(dist - 9.2) < 0.62 or abs(dist - 16.5) < 0.62):
                    column(x, z, 1, 8, P)
                    put(x, 1, z, bevel(Q, outward))
                    put(x, 8, z, bevel(Q, outward, True))
                    put(x, 9, z, Q)
                continue

            # 2) Continuous inner perimeter wall face (r in [94.0, 96.0))
            if r < 96.0:
                column(x, z, 1, 8, K)
                for y in (2, 6):
                    put(x, y, z, W)
                    put(x, y+1, z, CYAN if y == 6 else A)
                # Central energy conduit passes cleanly through the inner face
                if dist < 1.35:
                    column(x, z, 1, 10, L if r < 95.0 else CYAN)
                    put(x, 11, z, L if r >= 95.0 else C)
                    put(x, 12, z, C if r >= 95.0 else H)
                elif dist < 3.8:
                    column(x, z, 1, 8, K if dist > 2.4 else Q)
                    put(x, 9, z, Q)
                    put(x, 10, z, K if r >= 95.0 else Q)
                    put(x, 11, z, Q if r >= 95.0 else slab(Q))
                    if r >= 95.1 and dist < 2.6:
                        put(x, 12, z, slab(Q))
                elif dist < 17.5:
                    # Crisp dark-cyan reveal at y=10 separating wall cornice (y=9) from sweeping slab crest (y=11)
                    put(x, 9, z, Q)
                    if dist < 8.5:
                        put(x, 10, z, K if r >= 95.0 else A)
                        put(x, 11, z, slab(Q))
                    elif dist < 13.5:
                        put(x, 10, z, slab(Q) if r < 95.2 else K)
                        if r >= 95.2:
                            put(x, 11, z, slab(Q))
                    else:
                        if r < 95.5:
                            put(x, 10, z, slab(Q))
                else:
                    put(x, 9, z, Q)
                    if r < 95.5:
                        put(x, 10, z, slab(Q))
                continue

            # 3) Wall core & streamlined top armored wing-crest with glowing cyan spine (r in [96.0, 99.55))
            if r < 99.55:
                column(x, z, 1, 9, K)
                if 97.5 <= r < 98.8:
                    put(x, 9, z, W)
                if r >= 98.3:
                    for y in (2, 5):
                        put(x, y, z, L if (x+z)%3 == 0 else W)

                # Central Diagonal Resonance Emitter Core (aligned under crossing overhead arcs)
                if dist < 4.0:
                    if dist < 2.1 and 96.0 <= r < 98.4:
                        put(x, 9, z, L)
                        put(x, 10, z, L if dist < 1.2 and 96.5 <= r < 97.9 else CYAN)
                        put(x, 11, z, G if dist < 1.2 and 96.5 <= r < 97.9 else C)
                        if dist < 1.1 and 96.6 <= r < 97.8:
                            put(x, 12, z, L if r < 97.4 else G)
                            put(x, 13, z, H)
                            if x == z and x == 69:
                                put(x, 14, z, UP)
                    else:
                        # Faceted dark-blackstone & smooth-quartz chevron housing around emitter well
                        put(x, 10, z, K)
                        if r >= 98.5:
                            put(x, 11, z, slab(Q))
                        elif dist < 3.0:
                            put(x, 11, z, Q)
                            put(x, 12, z, slab(Q))
                        else:
                            put(x, 11, z, slab(Q))
                # Sweeping stepped twin armored wing-spines tapering smoothly down to wall height
                elif dist < 17.5:
                    tier = 2 if dist < 8.5 else 1 if dist < 13.5 else 0
                    if tier == 2:
                        if 96.8 <= r < 98.2:
                            # Glowing cyan core channel down the wing spine
                            put(x, 10, z, L if int(dist) % 3 == 0 else A)
                            put(x, 11, z, C if int(dist) % 3 == 0 else W)
                            if 97.1 <= r < 97.9:
                                put(x, 12, z, H if int(dist) % 2 == 0 else F)
                        elif r < 96.8:
                            put(x, 10, z, K)
                            put(x, 11, z, Q)
                            put(x, 12, z, slab(Q))
                        else:
                            put(x, 10, z, K)
                            put(x, 11, z, slab(Q) if r >= 98.5 else Q)
                    elif tier == 1:
                        if 97.0 <= r < 98.3:
                            put(x, 10, z, L if int(dist) % 3 == 0 else CYAN)
                            put(x, 11, z, F)
                        elif r < 97.0:
                            put(x, 10, z, K)
                            put(x, 11, z, slab(Q))
                        else:
                            put(x, 10, z, slab(Q) if r >= 98.6 else K)
                    else:
                        if 97.2 <= r < 98.4:
                            put(x, 10, z, slab(A))
                        elif r >= 98.6:
                            put(x, 10, z, slab(Q))
                continue

            # 4) Outer fluted/double-banded perimeter facade (r >= 99.55)
            column(x, z, -2, 8, K)
            put(x, -1, z, bevel(K, inward, True))
            put(x, 1, z, bevel('polished_diorite', inward))
            put(x, 8, z, bevel(Q, inward, True))
            put(x, 9, z, Q)
            # Fluted bays beside the gates, folded twin stripes across the front.
            for y in (2, 5):
                put(x, y, z, G)
                put(x, y+1, z, W if y == 5 else CYAN)
            if dist < 1.7:
                column(x, z, 0, 7, A)
                put(x, 1, z, K)
                column(x, z, 2, 5, C)
                put(x, 3, z, CYAN)
            elif dist < 3:
                column(x, z, 0, 7, K)
            elif (abs(dist - 8.5) < 0.62 or abs(dist - 14.5) < 0.62
                  or (dist > 19 and abs(dist-4*round(dist/4)) < .72)):
                column(x, z, 0, 7, P)
                put(x, 0, z, bevel(Q, inward))
                put(x, 7, z, bevel(Q, inward, True))


def trace(x, z, r):
    """A compass rose, four broad axial tracks and four narrow diagonal tracks."""
    diag = x-z
    if r <= 24.5:
        if r <= 5:
            return L if r == 0 else CYAN
        if abs(r-23.9) < .64:
            return SILVER
        if z == 0:
            return CYAN if x % 6 else L
        if abs(r-6.25) < .8:
            return CYAN
        if abs(x-15)+z <= 2:
            return L if x == 15 and z == 1 else CYAN
        if abs(r-15)+diag*.68 < 2.5:
            return L if diag == 0 and x == 11 else W
        if abs(r-17.6) < .75 or abs(r-12.6) < .65:
            return CYAN if diag and z != 1 else G
        if abs(x+.55*z-12) < .62 and r < 12.1:
            return W
        return K if r < 21 else T
    if z == 0:
        return L if x < 96 else G
    if z == 1:
        return W
    if diag == 0:
        return L if r <= 90 else K
    if diag <= 5:
        return W if diag == 3 else K
    if z in (3, 6):
        return SILVER if x < 88 else D
    if z == 4:
        return W
    if z < 8 or r >= 89:
        return K
    # Paired returns step around each other. Each pad has a clear two-block margin.
    for i in range(6):
        lane = 11 + 7*i
        start = (27, 31, 37, 44, 51, 58)[i]
        join = start + (23 if i % 2 == 0 else 14)
        pad = max(abs(x-start), abs(z-lane))
        if pad <= 1:
            return L if pad == 0 else W
        if x >= start and (z == lane and x <= join or
                           z == lane+3 and x >= join or x == join and lane <= z <= lane+3):
            return W if i % 2 else CYAN
        if z == lane+2 and start+4 <= x <= join-3:
            return SILVER
        if z == lane+5 and x >= join-7:
            return Q if i in (1, 4) else SILVER
        if z == lane-2 and x >= start+5:
            return SILVER if i % 2 else W
    return T if int(r//12) % 2 else K


def deck():
    for x in range(101):
        for z in range(x+1):
            r = hypot(x, z)
            if r > 100:
                continue
            material = trace(x, z, r)
            put(x, -3, z, K)
            put(x, -2, z, T)
            under = L if material in (G, C) else T
            put(x, -1, z, under)
            put(x, 0, z, material)
            if r <= 5:
                face = local_face(x, z)
                if r == 0:
                    put(x, 1, z, 'lodestone')
                    put(x, 2, z, BEACON)
                elif r < 2:
                    put(x, 1, z, G if x == z else CYAN)
                    put(x, 0, z, L)
                elif r < 3.5:
                    put(x, 1, z, bevel(A, face) if z == 0 else G)
                    put(x, 0, z, L)
                else:
                    put(x, 1, z, slab(Q if x == z else A if r < 4.4 else T))


def arcs():
    """Thread the two shoulder rails through an inclined orbit, then cross above
    the stands. Single-thickness glass keeps the near arc transparent in plan."""
    center = 89, 37

    def stroke(points, body, trim=None):
        prev = None
        for point in points:
            p = tuple(round(c) for c in point)
            if prev == p:
                continue
            # Resolve simultaneous grid crossings into face-connected steps.
            if prev is not None:
                for axis in (0, 2, 1):
                    if p[axis] != prev[axis]:
                        joint = list(prev)
                        joint[axis] = p[axis]
                        prev = tuple(joint)
                        if prev not in cells:
                            put(*prev, body)
            elif p not in cells:
                put(*p, body)
            if trim:
                x, y, z = p
                if z in (18, 25, 50, 58, 65) and z not in lights:
                    lights.add(z)
                    fringe.add((x, y+1, z, UP))
                else:
                    fringe.add((x, y+1, z, trim))
            prev = p

    # Where the orbit passes a lens, bury the glass behind the armour.
    # Keep the four tangents to the long spans on the original circle.
    def orbit(a, inset=False):
        u, v = 8.4*cos(a), 8.4*sin(a)
        k = 1-.38*cos(2*a)**2 if inset else 1
        return center[0]+k*u, 31+.54*u+.23*v, center[1]+k*v

    def rail(p, q, rise):
        for i in range(401):
            t = i/400
            yield (p[0] + (q[0]-p[0])*t,
                   p[1] + (q[1]-p[1])*t + rise*t*(1-t),
                   p[2] + (q[2]-p[2])*t)

    fringe, lights = set(), set()
    stroke((orbit(i*pi/400, True) for i in range(801)), F)
    for angle in (-1.95, -1.1, 2.35, 1.35):
        stroke(rail(orbit(angle, True), orbit(angle), 0), F)
    stroke(rail((90, 17, 11), orbit(-1.95), 6), C, F)
    stroke(rail((94, 17, 11), orbit(-1.1), 10), G, H)
    # A mirrored pair of tangents meets at the diagonal. Neither cuts across the deck.
    stroke(rail(orbit(2.35), (67, 40, 67), 2), G)
    stroke(rail(orbit(1.35), (67, 40, 67), 17), G, F)
    for x, y, z, block in sorted(fringe):
        if (x,y,z) not in cells:
            put(x, y, z, block)


def check_layout():
    for x in range(101):
        for z in range(x+1):
            if x*x+z*z <= 10000 and (x, 0, z) not in cells:
                raise ValueError(f'Deck hole at {x}, {z}')
    if cells.get((0, 0, 0)) != L or cells.get((0, 1, 0)) != 'lodestone':
        raise ValueError('Missing glowing base or lodestone')
    if [p for p, block in cells.items() if block == BEACON] != [(0, 2, 0)]:
        raise ValueError('Invalid beacon')
    for (x, y, z), block in cells.items():
        if y > 0 and 36 < x*x+z*z <= 86**2:
            raise ValueError(f'Obstructed arena at {x}, {y}, {z}')
        if y < -3 and not (89 <= x <= 95 and 9 <= z <= 14 or
                           x >= 102 and z <= 8 or
                           max(abs(x-89), abs(z-37)) <= 5 and abs(x-89)+abs(z-37) <= 8):
            raise ValueError(f'Unexpected footing at {x}, {y}, {z}')
    # Check face connectivity, including the glass, before reflecting the octant.
    unseen = set(cells)
    unseen.remove((0, 0, 0))
    todo = [(0, 0, 0)]
    while todo:
        x, y, z = todo.pop()
        for p in ((x+1,y,z), (x-1,y,z), (x,y+1,z), (x,y-1,z), (x,y,z+1), (x,y,z-1)):
            if p in unseen:
                unseen.remove(p)
                todo.append(p)
    if unseen:
        raise ValueError(f'Disconnected geometry at {unseen.pop()}')


def transform(state, mirror):
    """Reflect z or rotate clockwise, including wall heights and stair chirality."""
    block, _, props = state.partition('[')
    if not props:
        return block
    directions = dict(zip(DIR, (E, N, WEST, S) if mirror else (S, WEST, N, E)))
    result = []
    for item in props.rstrip(']').split(','):
        key, value = item.split('=')
        if key == 'shape' and mirror:
            value = value.replace('left', 'R').replace('right', 'left').replace('R', 'right')
        result.append(directions.get(key, key) + '=' + directions.get(value, value))
    return block + '[' + ','.join(sorted(result)) + ']'


def as_gla2(export):
    """Observer automatically selects GLA1 for <=255 entries. Keep the native
    palette byte-for-byte and widen only the count, indices and skip sentinel.
    """
    raw = gzip.decompress(export)
    if raw[:4] == b'GLA2':
        return export
    if raw[:4] != b'GLA1':
        raise ValueError('Unknown Observer format')
    size = WIDTH * WIDTH * HEIGHT
    head = b'GLA2' + raw[4:7] + b'\x00' + raw[7:-size]
    ids = raw[-size:]
    expanded = bytearray(size*2)
    expanded[::2] = ids.translate(bytes(255) + b'\xff')
    expanded[1::2] = ids
    return gzip.compress(head + expanded, compresslevel=6, mtime=0)


def verify_native(blob):
    raw = gzip.decompress(blob)
    magic, extent, low, high, size = struct.unpack_from('>4sBbbH', raw)
    if (magic, extent, low, high) != (b'GLA2', EXTENT, BOTTOM, TOP):
        raise ValueError('Expected GLA2 and the original dimensions')
    p = 9
    palette = []
    for _ in range(size):
        n = int.from_bytes(raw[p:p+2], 'big')
        p += 2
        palette.append(raw[p:p+n].decode('ascii'))
        p += n
    data = array('H', raw[p:])
    if sys.byteorder == 'little':
        data.byteswap()
    if len(data) != WIDTH*WIDTH*HEIGHT or palette[0] != AIR:
        raise ValueError('Invalid cell count or air state')
    # Both generators of D4 must map the complete, connected state to its peer.
    ids = {state: i for i, state in enumerate(palette)}
    rot, flip = [{i: ids.get(transform(state, mirror)) for i, state in enumerate(palette)}
                 for mirror in (False, True)]
    count = 0
    for i, mat in enumerate(data):
        if mat in (0, 65535):
            continue
        count += 1
        col, y = divmod(i, HEIGHT)
        x, z = divmod(col, WIDTH)
        x, y, z = x-EXTENT, y+BOTTOM, z-EXTENT
        if data[index(-z, y, x)] != rot[mat] or data[index(x, y, -z)] != flip[mat]:
            raise ValueError(f'Asymmetric native state at {x}, {y}, {z}: {palette[mat]}')
        if 0 <= z <= x:
            expected = cells.get((x, y, z), '').split('[')[0]
            if palette[mat].split('[')[0].removeprefix('minecraft:') != expected:
                raise ValueError(f'Unexpected block at {x}, {y}, {z}')
    if count != sum(1 if x == 0 else 4 if z == 0 or z == x else 8 for x, _, z in cells):
        raise ValueError('Block count changed during export')
    for z in range(6):
        for x in range(87, 109):
            y = -max(0, (x-100)//2)
            surface = palette[data[index(x, y, z)]]
            if x > 100 and x % 2:
                if '_stairs[facing=west,half=bottom,shape=straight' not in surface:
                    raise ValueError(f'Ramp step at {x}, {y}, {z}: {surface}')
            elif '_slab' in surface and 'type=top' not in surface:
                raise ValueError(f'Low landing at {x}, {y}, {z}')
            if any(data[index(x, y+j, z)] != 0 for j in (1, 2, 3)):
                raise ValueError(f'Low clearance at {x}, {y}, {z}')
    print(f'Checked {count} blocks, native symmetry and ramp profiles')


def observer(action, **params):
    args = urlencode(dict(dim='minecraft:overworld', cx=0, cy=80, cz=0,
                          fixShapes='true', **params))
    with urlopen(f'http://127.0.0.1:25566/lair/{action}?{args}', timeout=90) as response:
        result = json.load(response)
    print(result)
    if not result.get('ok'):
        raise RuntimeError(result)
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--export', action='store_true',
                        help='Clear and place in the test world, then export via Observer')
    parser.add_argument('--output', type=Path, default=TARGET, help='Native export destination')
    args = parser.parse_args()
    deck()
    wall()
    crystal()
    gate()
    bridge()
    arcs()
    check_layout()
    work = Path(__file__).resolve().parents[2] / 'build/glaucus-lair'
    work.mkdir(parents=True, exist_ok=True)
    draft = work / 'draft.bin'
    draft.write_bytes(encode())
    print(draft)
    if args.export:
        observer('place', file=draft, clear='true')
        native = work / 'observer.bin'
        report = observer('export', out=native, strict='true')
        if report['fixedShapes']:
            raise ValueError('Shape updates have not converged')
        blob = as_gla2(native.read_bytes())
        verify_native(blob)
        # Re-reading the actual GLA2 must be a no-op, including every shape.
        baked = work / 'connected.bin'
        baked.write_bytes(blob)
        replay = observer('place', file=baked, clear='true')
        if replay['changed'] or replay['fixedShapes']:
            raise ValueError('Connected template differs from the native export')
        args.output.write_bytes(blob)
        print(args.output)


if __name__ == '__main__':
    main()

