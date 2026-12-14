"""Paint the level 2 hook's two wakes, edge light and crystal flash into one atlas."""
from pathlib import Path

import numpy as np
from PIL import Image


def ramp(a, b, x):
    p = np.clip((x - a) / (b - a), 0, 1)
    return p * p * (3 - 2 * p)


def glow(d, width):
    return np.exp(-np.square(d / width))


class Tile:
    def __init__(self, w, h):
        self.p = np.zeros((h, w, 4))
        self.v, self.u = np.mgrid[0:1:h*1j, 0:1:w*1j]

    def paint(self, rgb, weight):
        alpha = np.clip(weight[..., None], 0, 1)
        self.p *= 1 - alpha
        self.p += alpha * np.array([*rgb, 255])

    def pixels(self, mask):
        self.p[:, :, :3] *= 255 / np.maximum(self.p[:, :, 3:], .0001)
        self.p[:, :, 3] *= mask
        return np.clip(self.p + .5, 0, 255).astype('uint8')


def wake(attack):
    # u is distance behind the point, independent of how quickly the wrist moves.
    # The violet streak and the ink separate, then meet in a fine trailing point.
    tile = Tile(512, 160)
    u, v = tile.u, tile.v
    arc = np.sin(np.pi*u)
    spine = .16 + .022*np.sin(9*u) + .06*u
    light = spine + (.39 if attack else .53)*arc + .072*np.sin(8*u+.6)
    brush = .65 + .21*np.sin(20*u-11*v) + .14*np.cos(31*u+16*v)
    # A transparent wash connects the two edges without painting a solid band.
    tile.paint((58, 25, 202), (.29 if attack else .18)*glow(v-(spine+light)*.5,.28))
    tile.paint((24, 10, 73), (.38+.42*brush)*glow(v-spine-.06,.124))
    tile.paint((12, 4, 39), .91*ramp(-.035,-.005,v-spine)*ramp(.17,.025,v-spine))
    d = v-light
    tile.paint((59, 32, 247), .53*glow(d,.145))
    tile.paint((101, 54, 255) if attack else (59, 52, 255), .96*glow(d,.075))
    tile.paint((211, 135, 255) if attack else (133, 114, 255), (.38+.59*brush)*glow(d,.023))
    # A short inner barb forks from the lit edge, never a second full-length stripe.
    fork = np.clip((u-.10)/.58, 0, 1)
    tile.paint((68, 42, 246), .84*glow(d+.22*np.sin(np.pi*fork), .065-.049*fork)
               *ramp(0,.22,fork)*ramp(1,.54,fork))
    return tile.pixels(ramp(0,.11,v)*ramp(1,.81,v))


def bevel():
    tile = Tile(256,192)
    u, v = tile.u, tile.v
    tile.paint((64, 28, 249), .36*glow(v-.5,.22))
    tile.paint((99, 52, 255), .68*glow(v-.5,.080))
    tile.paint((197, 110, 255), .99*glow(v-.5,.021)*(.4+.6*u))
    return tile.pixels(ramp(0,.12,u)*ramp(1,.962,u)*ramp(0,.09,v)*ramp(1,.91,v))


def flare():
    tile = Tile(256,192)
    u, v = tile.u, tile.v
    radius = np.hypot(u-.5,v-.5)
    tile.paint((82, 23, 255), .83 * glow(radius, .22))
    tile.paint((141, 60, 255), glow(radius, .113))
    # Soft violet spill around a much smaller, bright crystal core.
    angle = np.arctan2(v-.5,u-.5)
    w = .245 + .036*np.sin(5*angle+12*radius) + .03*np.cos(9*angle-7*radius)
    tile.paint((65, 20, 248),.74*glow(radius,w))
    tile.paint((160, 61, 255),.87*glow(radius,.138))
    outline = np.array([(.22,.25),(.44,.48),(.39,.49),(.53,.63),(.50,.66),(.75,.75),
                        (.63,.57),(.65,.52),(.54,.41),(.55,.37),(.22,.25)])
    outline = .5 + (outline-.5)*.45
    for (x,y), (xx,yy) in zip(outline, outline[1:]):
        dx,dy = xx-x,yy-y
        t = np.clip(((u-x)*dx + (v-y)*dy)/(dx*dx+dy*dy), 0, 1)
        dist = np.hypot(u-x-t*dx, v-y-t*dy)
        tile.paint((209, 146, 255), glow(dist, .016))
        tile.paint((255, 241, 255), glow(dist, .006))
    return tile.pixels(ramp(.49,.41,radius))


if __name__ == '__main__':
    target = Path(__file__).resolve().parents[1] / 'src/main/resources/assets/apexduet/textures/effect'
    atlas = np.vstack((wake(False), wake(True), np.hstack((bevel(), flare()))))
    Image.fromarray(atlas).save(target / 'shadow_hook.png', optimize=True)
