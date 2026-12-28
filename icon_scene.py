"""Draws a mod menu icon as a small scene of real Minecraft blocks and creatures.

Boxes are textured nearest neighbour from the vanilla jar and the mod's own textures, seen from the
angle where every edge falls on a two-across one-down pixel stair, on a flat colour, with a dark line
round each thing. `generate_icon.py` holds the scene itself.

Pure stdlib and deterministic: re-running gives identical bytes. The jar is the one Loom caches after
a build, or the first argument, or $MINECRAFT_JAR.
"""

import glob
import json
import math
import os
import struct
import sys
import zipfile
import zlib

HERE = os.path.dirname(os.path.abspath(__file__))
RESOURCES = os.path.join(HERE, "src/main/resources/assets")
SIZE = 128
INK = (24, 20, 28, 255)
SKY = (140, 180, 240)
VOID = (66, 46, 96)
GRASS_TINT = (124, 189, 107)
WHOLE = (0, 0, 16, 16)
SIDES = ("up", "down", "north", "south", "east", "west")
NEIGHBOURS = ((1, 0), (-1, 0), (0, 1), (0, -1))
EMPTY = -1e9
STILL = (0, 0, 0)
_cache = {}


def minecraft_version():
    for line in open(os.path.join(HERE, "gradle.properties")):
        key, _, value = line.partition("=")
        if key.strip() == "minecraft_version":
            return value.strip()
    sys.exit("gradle.properties names no minecraft_version")


def find_jar():
    if len(sys.argv) > 1:
        return sys.argv[1]
    if os.environ.get("MINECRAFT_JAR"):
        return os.environ["MINECRAFT_JAR"]
    version = minecraft_version()
    cache = os.path.expanduser("~/.gradle/caches/fabric-loom")
    patterns = (
        os.path.join(cache, version, "minecraft-merged.jar"),
        os.path.join(cache, version, "minecraft-client.jar"),
        os.path.join(cache, "minecraftMaven/net/minecraft/*", version, "minecraft-merged*%s.jar" % version),
    )
    for pattern in patterns:
        found = sorted(glob.glob(pattern))
        if found:
            return found[0]
    sys.exit("no cached Minecraft %s jar: build the mod once, or pass a jar as the first argument" % version)


def from_jar(path):
    if path not in _cache:
        with zipfile.ZipFile(find_jar()) as jar:
            _cache[path] = jar.read("assets/minecraft/" + path)
    return _cache[path]


def vanilla(name):
    return decode_png(from_jar("textures/%s.png" % name))


def block(name):
    """A block's texture, only the first frame of an animated one."""
    texture = vanilla("block/" + name)
    return texture[: len(texture[0])]


def vanilla_model(name):
    return json.loads(from_jar("models/%s.json" % name))


def own(path):
    """One of this mod's own textures or models, by its path under assets."""
    with open(os.path.join(RESOURCES, path), "rb") as file:
        data = file.read()
    return decode_png(data) if path.endswith(".png") else json.loads(data)


def entity_model(path):
    """The parts of one of this mod's own Pandorical entity models, as `Scene.creature` takes them."""
    return [entity_part(part) for part in own(path)["parts"].values()]


def entity_part(part):
    cubes = [(c["uv"], c["origin"], c["size"], c.get("inflate", 0), c.get("mirror", False)) for c in part.get("cubes", [])]
    children = [entity_part(child) for child in part.get("children", {}).values()]
    turned = [math.radians(angle) for angle in part.get("rotation", STILL)]
    return part.get("pivot", STILL), turned, cubes, children, part.get("scale", 1)


def villager_skin(profession):
    layers = ("villager", "type/plains", "profession/" + profession)
    skin, biome, work = (vanilla("entity/villager/" + layer) for layer in layers)
    return over(over(skin, biome), work)


def decode_png(data):
    """Minimal PNG reader: no interlacing, every colour type and bit depth
    vanilla actually ships. Returns rows of RGBA tuples."""
    pos = 8
    idat = b""
    width = height = depth = ctype = None
    palette = trns = None
    while pos < len(data):
        (length,) = struct.unpack(">I", data[pos : pos + 4])
        tag = data[pos + 4 : pos + 8]
        body = data[pos + 8 : pos + 8 + length]
        pos += 12 + length
        if tag == b"IHDR":
            width, height, depth, ctype, _, _, interlace = struct.unpack(">IIBBBBB", body)
            assert interlace == 0, "interlaced PNG not supported"
        elif tag == b"PLTE":
            palette = body
        elif tag == b"tRNS":
            trns = body
        elif tag == b"IDAT":
            idat += body
        elif tag == b"IEND":
            break

    channels = {0: 1, 2: 3, 3: 1, 4: 2, 6: 4}[ctype]
    stride = (width * channels * depth + 7) // 8
    step = max(1, (channels * depth) // 8)
    raw = zlib.decompress(idat)
    out = bytearray(stride * height)
    prev = bytearray(stride)
    p = 0
    for y in range(height):
        filt = raw[p]
        p += 1
        line = bytearray(raw[p : p + stride])
        p += stride
        if filt == 1:
            for i in range(step, stride):
                line[i] = (line[i] + line[i - step]) & 0xFF
        elif filt == 2:
            for i in range(stride):
                line[i] = (line[i] + prev[i]) & 0xFF
        elif filt == 3:
            for i in range(stride):
                a = line[i - step] if i >= step else 0
                line[i] = (line[i] + ((a + prev[i]) >> 1)) & 0xFF
        elif filt == 4:
            for i in range(stride):
                a = line[i - step] if i >= step else 0
                b = prev[i]
                c = prev[i - step] if i >= step else 0
                pa, pb, pc = abs(b - c), abs(a - c), abs(a + b - 2 * c)
                pr = a if (pa <= pb and pa <= pc) else (b if pb <= pc else c)
                line[i] = (line[i] + pr) & 0xFF
        out[y * stride : (y + 1) * stride] = line
        prev = line

    pixels = []
    if depth < 8:
        per = 8 // depth
        mask = (1 << depth) - 1
        for y in range(height):
            base = y * stride
            row = []
            for x in range(width):
                i = x * channels
                value = (out[base + i // per] >> (8 - depth * (i % per + 1))) & mask
                if ctype == 3:
                    r, g, b = palette[value * 3 : value * 3 + 3]
                    a = trns[value] if trns and value < len(trns) else 255
                    row.append((r, g, b, a))
                else:
                    v = value * 255 // mask
                    row.append((v, v, v, 255))
            pixels.append(row)
        return pixels

    for y in range(height):
        base = y * stride
        row = []
        for x in range(width):
            i = base + x * channels
            if ctype == 6:
                row.append(tuple(out[i : i + 4]))
            elif ctype == 2:
                row.append((out[i], out[i + 1], out[i + 2], 255))
            elif ctype == 4:
                row.append((out[i], out[i], out[i], out[i + 1]))
            elif ctype == 0:
                row.append((out[i], out[i], out[i], 255))
            else:
                r, g, b = palette[out[i] * 3 : out[i] * 3 + 3]
                a = trns[out[i]] if trns and out[i] < len(trns) else 255
                row.append((r, g, b, a))
        pixels.append(row)
    return pixels


def write_png(path, pixels):
    """pixels: rows of RGBA tuples."""
    height = len(pixels)
    width = len(pixels[0])
    raw = b"".join(b"\x00" + b"".join(bytes(px) for px in row) for row in pixels)

    def chunk(tag, body):
        c = tag + body
        return struct.pack(">I", len(body)) + c + struct.pack(">I", zlib.crc32(c))

    ihdr = struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0)
    png = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr) + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b"")
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "wb") as f:
        f.write(png)
    print("wrote %s (%dx%d)" % (path, width, height))


def bright(texture, factor, lift=0):
    return [[tuple(min(255, int(v * factor + lift)) for v in p[:3]) + (p[3],) for p in row] for row in texture]


def tint(texture, colour):
    r, g, b = colour
    return [[(p[0] * r // 255, p[1] * g // 255, p[2] * b // 255, p[3]) for p in row] for row in texture]


def over(below, above):
    return [[a if a[3] else b for b, a in zip(low, high)] for low, high in zip(below, above)]


def flat(colour):
    return [[tuple(colour) + (255,)] * 16] * 16


def grass():
    """The top and the side of a grass block, tinted."""
    overlay = [[(0, 0, 0, 0) if p[:3] == (0, 0, 0) else p for p in row] for row in block("grass_block_side_overlay")]
    return tint(block("grass_block_top"), GRASS_TINT), over(block("grass_block_side"), tint(overlay, GRASS_TINT))


def water(factor=1.2, colour=(80, 160, 255)):
    return bright([[p[:3] + (255,) for p in row] for row in tint(block("water_still"), colour)], factor)


def all_sides(texture, uv=WHOLE):
    return {side: (texture, uv) for side in SIDES}


# The game's own creatures, as `Scene.creature` takes them.

VILLAGER = [
    (STILL, STILL, [((0, 0), (-4, -10, -4), (8, 10, 8))], [((0, -2, 0), STILL, [((24, 0), (-1, -1, -6), (2, 4, 2))])]),
    (STILL, STILL, [((16, 20), (-4, 0, -3), (8, 12, 6)), ((0, 38), (-4, 0, -3), (8, 20, 6), 0.5)]),
    (
        (0, 3, -1),
        (-0.75, 0, 0),
        [((44, 22), (-8, -2, -2), (4, 8, 4)), ((44, 22), (4, -2, -2), (4, 8, 4), 0, True), ((40, 38), (-4, 2, -2), (8, 4, 4))],
    ),
    ((-2, 12, 0), STILL, [((0, 22), (-2, 0, -2), (4, 12, 4))]),
    ((2, 12, 0), STILL, [((0, 22), (-2, 0, -2), (4, 12, 4), 0, True)]),
]


def player(right_arm=STILL, left_arm=STILL, right_leg=STILL, left_leg=STILL):
    """Each limb by how far it is turned about its joint, in radians."""
    return [
        (STILL, STILL, [((0, 0), (-4, -8, -4), (8, 8, 8)), ((32, 0), (-4, -8, -4), (8, 8, 8), 0.5)]),
        (STILL, STILL, [((16, 16), (-4, 0, -2), (8, 12, 4))]),
        ((-5, 2, 0), right_arm, [((40, 16), (-3, -2, -2), (4, 12, 4))]),
        ((5, 2, 0), left_arm, [((32, 48), (-1, -2, -2), (4, 12, 4))]),
        ((-1.9, 12, 0), right_leg, [((0, 16), (-2, 0, -2), (4, 12, 4))]),
        ((1.9, 12, 0), left_leg, [((16, 48), (-2, 0, -2), (4, 12, 4))]),
    ]


# A placement is a 3x3 matrix and an offset.


def place(outer, inner):
    (a, offset), (b, inner_offset) = outer, inner
    turned = [[sum(a[i][k] * b[k][j] for k in range(3)) for j in range(3)] for i in range(3)]
    return turned, [sum(a[i][k] * inner_offset[k] for k in range(3)) + offset[i] for i in range(3)]


def chain(*placements):
    result = placements[0]
    for placement in placements[1:]:
        result = place(result, placement)
    return result


def move(x, y, z):
    return [[1, 0, 0], [0, 1, 0], [0, 0, 1]], [x, y, z]


def grow(x, y=None, z=None):
    y, z = (x, x) if y is None else (y, z)
    return [[x, 0, 0], [0, y, 0], [0, 0, z]], [0, 0, 0]


def turn(axis, angle):
    c, s = math.cos(angle), math.sin(angle)
    rows = {"x": [[1, 0, 0], [0, c, -s], [0, s, c]], "y": [[c, 0, s], [0, 1, 0], [-s, 0, c]], "z": [[c, -s, 0], [s, c, 0], [0, 0, 1]]}
    return rows[axis], [0, 0, 0]


def point_at(placement, p):
    rows, offset = placement
    return [sum(rows[i][k] * p[k] for k in range(3)) + offset[i] for i in range(3)]


def along(placement, v):
    return [sum(placement[0][i][k] * v[k] for k in range(3)) for i in range(3)]


class Scene:
    """y is up, south and east face the viewer. `half` is half a block's width in pixels, and `look`
    is the point in the world drawn at (x, y)."""

    def __init__(self, half, x, y, background, look=(0, 0, 0)):
        yaw, pitch = math.radians(45), math.radians(30)
        self.scale = half / math.sqrt(0.5)
        self.x, self.y, self.look = x, y, look
        self.towards = (math.sin(yaw) * math.cos(pitch), math.sin(pitch), math.cos(yaw) * math.cos(pitch))
        self.right = (math.cos(yaw), 0, -math.sin(yaw))
        self.up = (-math.sin(yaw) * math.sin(pitch), round(1.2 * half) / self.scale, -math.cos(yaw) * math.sin(pitch))
        self.pixels = [[tuple(background) + (255,)] * SIZE for _ in range(SIZE)]
        self.depth = [[EMPTY] * SIZE for _ in range(SIZE)]
        self.owner = [[0] * SIZE for _ in range(SIZE)]
        self.thing = 0
        self.nudge = 0.0

    def layer(self, half, x, y, look):
        """Another view on the same picture, everything in it in front of what is drawn so far."""
        view = Scene(half, x, y, SKY, look)
        view.pixels = self.pixels
        return view

    def project(self, p):
        q = [p[i] - self.look[i] for i in range(3)]
        x, y, z = (sum(a * b for a, b in zip(q, axis)) for axis in (self.right, self.up, self.towards))
        return self.x + x * self.scale, self.y - y * self.scale, z

    def quad(self, corner, across, down, texture, uv, light=1.0, nudge=0.0):
        origin = self.project(corner)
        ends = [self.project([corner[i] + edge[i] for i in range(3)]) for edge in (across, down)]
        u, v = ([end[i] - origin[i] for i in range(3)] for end in ends)
        area = u[0] * v[1] - u[1] * v[0]
        if abs(area) < 1e-6:
            return
        xs = [origin[0], ends[0][0], ends[1][0], ends[0][0] + v[0]]
        ys = [origin[1], ends[0][1], ends[1][1], ends[0][1] + v[1]]
        height, width = len(texture), len(texture[0])
        for y in range(max(0, int(min(ys))), min(SIZE, int(max(ys)) + 1)):
            for x in range(max(0, int(min(xs))), min(SIZE, int(max(xs)) + 1)):
                dx, dy = x + 0.5 - origin[0], y + 0.5 - origin[1]
                a, b = (dx * v[1] - dy * v[0]) / area, (u[0] * dy - u[1] * dx) / area
                if not (0 <= a < 1 and 0 <= b < 1):
                    continue
                depth = origin[2] + a * u[2] + b * v[2] + nudge
                if depth <= self.depth[y][x]:
                    continue
                row = min(height - 1, max(0, int(uv[1] + b * (uv[3] - uv[1]))))
                column = min(width - 1, max(0, int(uv[0] + a * (uv[2] - uv[0]))))
                texel = texture[row][column]
                if texel[3] < 40:
                    continue
                colour = tuple(min(255, int(c * light)) for c in texel[:3])
                if texel[3] < 250:
                    alpha, behind = texel[3] / 255, self.pixels[y][x]
                    colour = tuple(int(c * alpha + behind[i] * (1 - alpha)) for i, c in enumerate(colour))
                self.pixels[y][x] = colour + (255,)
                self.depth[y][x] = depth
                self.owner[y][x] = self.thing

    def box(self, placement, low, high, faces, light=None):
        """faces: side -> (texture, uv)."""
        x0, y0, z0 = low
        x1, y1, z1 = high
        w, h, d = x1 - x0, y1 - y0, z1 - z0
        sides = {
            "up": ((x0, y1, z0), (w, 0, 0), (0, 0, d), (0, 1, 0)),
            "down": ((x0, y0, z1), (w, 0, 0), (0, 0, -d), (0, -1, 0)),
            "south": ((x0, y1, z1), (w, 0, 0), (0, -h, 0), (0, 0, 1)),
            "north": ((x1, y1, z0), (-w, 0, 0), (0, -h, 0), (0, 0, -1)),
            "east": ((x1, y1, z1), (0, 0, -d), (0, -h, 0), (1, 0, 0)),
            "west": ((x0, y1, z0), (0, 0, d), (0, -h, 0), (-1, 0, 0)),
        }
        for side, (texture, uv) in faces.items():
            corner, across, down, facing = sides[side]
            facing = along(placement, facing)
            if w * h * d and sum(a * b for a, b in zip(facing, self.towards)) <= 1e-9:
                continue
            shade = light or shaded(facing)
            self.quad(point_at(placement, corner), along(placement, across), along(placement, down), texture, uv, shade, self.nudge)

    def cube(self, x, y, z, top, side=None, light=None):
        side = side or top
        faces = {name: (side, WHOLE) for name in ("south", "east", "north", "west")}
        self.box(move(x, y, z), (0, 0, 0), (1, 1, 1), {"up": (top, WHOLE), **faces}, light)

    def cut_box(self, x, y, z, width, height, depth, side, top=None, light=None):
        """A box from its least corner, its textures cut to its size and not squeezed into it."""
        w, h, d = (max(1, min(16, 16 * length)) for length in (width, height, depth))
        faces = {"up": (top or side, (0, 0, w, d)), "south": (side, (0, 0, w, h)), "east": (side, (0, 0, d, h))}
        self.box(move(x, y, z), (0, 0, 0), (width, height, depth), faces, light)

    def tile(self, x, z, top, side, height=0.4, y=0):
        """A piece of ground whose top is at y."""
        uv = (0, 0, 16, len(side) * height)
        self.box(move(x, y - height, z), (0, 0, 0), (1, height, 1), {"up": (top, WHOLE), "south": (side, uv), "east": (side, uv)})

    def ground(self, across, top, side, height=0.4):
        """A square of tiles from the origin."""
        for x in range(across):
            for z in range(across):
                self.tile(x, z, top, side, height)

    def card(self, x, z, texture, width, height, base=0, light=1.0, nudge=0.0):
        """A flat texture standing on `base`, square to the viewer."""
        self.quad((x - width / 2, base + height, z + width / 2), (width, 0, -width), (0, -height, 0), texture, WHOLE, light, nudge)

    def model(self, placement, elements, textures, light=None):
        """A block model's elements. textures: the model's texture names -> pixels."""
        placement = place(placement, grow(1 / 16))
        for element in elements:
            low, high, turned = element["from"], element["to"], element.get("rotation")
            at = placement
            if turned:
                origin = turned["origin"]
                at = chain(at, move(*origin), turn(turned["axis"], math.radians(turned["angle"])), move(*[-v for v in origin]))
            implied = {
                "up": (low[0], low[2], high[0], high[2]),
                "down": (low[0], 16 - high[2], high[0], 16 - low[2]),
                "north": (16 - high[0], 16 - high[1], 16 - low[0], 16 - low[1]),
                "south": (low[0], 16 - high[1], high[0], 16 - low[1]),
                "west": (low[2], 16 - high[1], high[2], 16 - low[1]),
                "east": (16 - high[2], 16 - high[1], 16 - low[2], 16 - low[1]),
            }
            for side, face in element["faces"].items():
                texture = textures[face["texture"].lstrip("#")]
                uv = [v * len(texture[0]) / 16 for v in face.get("uv", implied[side])]
                if face.get("rotation") == 90:
                    texture = [list(row) for row in zip(*texture)]
                    uv = [uv[1], uv[0], uv[3], uv[2]]
                self.box(at, low, high, {side: (texture, uv)}, light)

    def creature(self, x, y, z, facing, size, texture, parts, feet=24, light=None, reared=0):
        """An entity model standing at x, y, z, its front lifted by `reared` radians. parts: (pivot, rotation,
        cubes, children, scale), a cube being (texture corner, origin, size, inflation, mirrored); y runs down,
        as the game's models have it."""
        at = chain(
            move(x, y, z),
            turn("y", math.radians(facing + 180)),
            turn("x", reared),
            grow(size / 16),
            ([[-1, 0, 0], [0, -1, 0], [0, 0, 1]], [0, 0, 0]),
            move(0, -feet, 0),
        )
        self._parts(at, texture, parts, light)

    def _parts(self, placement, texture, parts, light):
        for pivot, (rx, ry, rz), cubes, *more in parts:
            children = more[0] if more else ()
            scale = more[1] if len(more) > 1 else 1
            at = chain(placement, move(*pivot), turn("z", rz), turn("y", ry), turn("x", rx), grow(scale))
            for (u, v), (x, y, z), (w, h, d), *extra in cubes:
                inflate = extra[0] if extra else 0
                mirrored = len(extra) > 1 and extra[1]
                faces = {
                    "down": (u + d, v, u + d + w, v + d),
                    "up": (u + d + w, v + d, u + d + 2 * w, v),
                    "north": (u + d + w, v + d + h, u + d, v + d),
                    "south": (u + 2 * d + 2 * w, v + d + h, u + 2 * d + w, v + d),
                    "west": (u + d, v + d + h, u, v + d),
                    "east": (u + 2 * d + w, v + d + h, u + d + w, v + d),
                }
                if mirrored:
                    faces = {k: (c, b, a, e) if k not in ("west", "east") else (a, b, c, e) for k, (a, b, c, e) in faces.items()}
                low = (x - inflate, y - inflate, z - inflate)
                high = (x + w + inflate, y + h + inflate, z + d + inflate)
                self.box(at, low, high, {k: (texture, uv) for k, uv in faces.items()}, light)
            self._parts(at, texture, children, light)

    def begin(self):
        """What is drawn from here to `outline` is one thing."""
        self.thing += 1

    def outline(self, colour=INK):
        """A line round the thing just drawn, over whatever stands behind it."""
        line = []
        for y in range(SIZE):
            for x in range(SIZE):
                if self.owner[y][x] == self.thing:
                    continue
                for i, j in around(x, y):
                    if self.owner[j][i] == self.thing and self.depth[j][i] > self.depth[y][x]:
                        line.append((x, y))
                        break
        for x, y in line:
            self.pixels[y][x] = colour

    def rim(self):
        """A line round the whole scene, where it meets the background."""
        drawn = [[depth > EMPTY / 10 for depth in row] for row in self.depth]
        for y in range(SIZE):
            for x in range(SIZE):
                if not drawn[y][x] and any(drawn[j][i] for i, j in around(x, y)):
                    self.pixels[y][x] = INK

    def rectangle(self, left, top, right, bottom, colour, border=0):
        """A flat patch in front of everything, with a line `border` pixels wide outside it."""
        if border:
            self.rectangle(left - border, top - border, right + border, bottom + border, INK[:3])
        for y in range(max(0, top), min(SIZE, bottom)):
            for x in range(max(0, left), min(SIZE, right)):
                self.pixels[y][x] = colour + (255,)

    def sprite(self, texture, x, y, scale, outlined=True):
        """A flat picture in front of everything, `scale` pixels to the texel, with a line round it."""
        filled = {}
        for row, texels in enumerate(texture):
            for column, texel in enumerate(texels):
                if texel[3] > 40:
                    for i in range(scale):
                        for j in range(scale):
                            filled[x + column * scale + i, y + row * scale + j] = texel[:3] + (255,)
        edge = {(i, j): INK for at in filled for i, j in around(*at) if (i, j) not in filled} if outlined else {}
        for (i, j), colour in {**edge, **filled}.items():
            if 0 <= i < SIZE and 0 <= j < SIZE:
                self.pixels[j][i] = colour

    def save(self, mod):
        write_png(os.path.join(RESOURCES, mod, "icon.png"), self.pixels)


class Front(Scene):
    """Seen straight on: x runs right, y runs up, and a block is `block_width` pixels across."""

    def __init__(self, block_width, x, y, background):
        super().__init__(block_width, x, y, background)
        self.scale = block_width
        self.towards, self.right, self.up = (0, 0, 1), (1, 0, 0), (0, 1, 0)


def shaded(facing):
    length = math.sqrt(sum(v * v for v in facing)) or 1
    x, y, z = (v / length for v in facing)
    return (1.0 if y > 0 else 0.5) * y * y + 0.82 * z * z + 0.62 * x * x


def around(x, y):
    return [(x + i, y + j) for i, j in NEIGHBOURS if 0 <= x + i < SIZE and 0 <= y + j < SIZE]
