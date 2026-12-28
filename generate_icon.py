#!/usr/bin/env python3
"""Generate Big Boats' mod menu icon: a ship built of blocks, under sail on open water.

Usage: python3 generate_icon.py [path/to/minecraft.jar]
"""

from icon_scene import SKY, Scene, block, bright, flat, water

MOD = "big-boats-justfatlard"
PENNANT = (214, 48, 48)
SLICE = 0.5
# The hull from one end to the other, a slice at a time: left, right, bottom, height.
HULL = (
    (0.6, 1.4, 0.25, 0.75),
    (0.25, 1.75, 0, 1),
    (0.15, 1.85, -0.1, 1.0),
    (0.15, 1.85, -0.1, 1.0),
    (0.15, 1.85, -0.1, 1.0),
    (0.25, 1.75, 0, 0.95),
    (0.55, 1.45, 0.2, 0.95),
    (0.8, 1.2, 0.55, 0.75),
)
# The sail from the yard down: width, and how far the wind pushes it out.
SAIL = ((2.3, 0.0), (2.45, 0.12), (2.45, 0.18), (2.3, 0.1))


def draw_hull(scene):
    planks, deck = bright(block("oak_planks"), 1.1), bright(block("spruce_planks"), 1.2)
    scene.begin()
    for n, (left, right, bottom, height) in enumerate(HULL):
        scene.cut_box(left, bottom, n * SLICE, right - left, height, SLICE, planks)
    scene.cut_box(0.25, 0.95, 0, 1.5, 0.65, 1.0, planks, deck)
    for z in (1.0, 1.5, 2.0):
        scene.cut_box(0.35, 0.9, z, 1.3, 0.03, 0.5, planks, deck)
    for rail in (1.72, 0.15):
        scene.cut_box(rail, 0.9, 1.0, 0.13, 0.22, 2.0, planks)
    scene.outline()


def draw_rigging(scene):
    timber, cloth = bright(block("stripped_spruce_log"), 1.1), bright(block("white_wool"), 1.05)
    scene.begin()
    scene.cut_box(0.9, 0.9, 1.8, 0.2, 3.2, 0.2, timber)
    scene.cut_box(-0.35, 3.55, 1.95, 2.7, 0.14, 0.14, timber)
    scene.outline()
    scene.begin()
    for n, (width, belly) in enumerate(SAIL):
        scene.cut_box(1 - width / 2, 3.05 - n * 0.5, 2.1 + belly, width, 0.5, 0.12, cloth)
    scene.outline()
    scene.begin()
    scene.cut_box(1.0, 3.9, 1.2, 0.05, 0.4, 0.65, flat(PENNANT))
    scene.outline()


def main():
    scene = Scene(16, 64, 76, SKY, (1, 1, 1.75))
    sea = water()
    depths = bright(sea, 0.8)
    for x in range(-1, 3):
        for z in range(4):
            scene.tile(x, z, sea, depths, 0.5, y=-0.05)
    draw_hull(scene)
    draw_rigging(scene)
    scene.rim()
    scene.save(MOD)


if __name__ == "__main__":
    main()
