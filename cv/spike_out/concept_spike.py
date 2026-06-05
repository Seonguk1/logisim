"""개념 설명용 그림(회로 0) — 거리지도가 '설명서'이고, 화면엔 원본을 각도대로 옮겨 그린다는 걸 눈으로.
패널: [거리지도(회색)] [정면 0°] [+20°] [+35°]. 앞 블록에 'F' 박아 회전 방향이 보이게."""
import numpy as np, matplotlib.pyplot as plt
from pathlib import Path
W, SCALE, GAIN = 48, 64, 4
OUT = Path(__file__).parent

def scene():
    d = np.ones((W, W), int)                       # 배경 = 멈(1)
    tex = (80 + 30*(((np.add.outer(range(W), range(W))) % 6) < 3)).astype(np.uint8)  # 흐린 줄무늬 배경
    r0, r1, c0, c1 = 12, 36, 14, 30
    d[r0:r1, c0:c1] = 6                              # 앞 블록 = 가까움(6)
    tex[r0:r1, c0:c1] = 220
    tex[r0:34, c0+2:c0+5] = 120                      # F 세로
    tex[r0:r0+3, c0+2:c0+14] = 120                   # F 위가로
    tex[r0+9:r0+12, c0+2:c0+12] = 120                # F 중간가로
    return d, tex

def render(d, tex, deg, splat=2):
    import math
    cos, sin = round(SCALE*math.cos(math.radians(deg))), round(SCALE*math.sin(math.radians(deg)))
    cx = W//2; img = np.zeros((W, W), np.uint8); zб = np.full((W, W), -10**9, np.int64)
    for v in range(W):
        for u in range(W):
            X, Z = u-cx, (d[v, u]-3)*GAIN
            su = cx + ((X*cos - Z*sin)//SCALE); zp = X*sin + Z*cos
            for k in range(splat):
                sx = su+k
                if 0 <= sx < W and zp > zб[v, sx]:
                    zб[v, sx] = zp; img[v, sx] = tex[v, u]
    return img

d, tex = scene()
fig, ax = plt.subplots(1, 4, figsize=(11, 3))
panels = [(d, "1) depth map (gray=far, white=near)", "viridis"),
          (render(d, tex, 0), "2) front view 0deg (=original)", "gray"),
          (render(d, tex, 20), "3) redrawn @ +20deg", "gray"),
          (render(d, tex, 35), "4) redrawn @ +35deg", "gray")]
for a, (im, t, cm) in zip(ax, panels):
    a.imshow(im, cmap=cm); a.set_title(t, fontsize=8); a.axis("off")
fig.suptitle("depth map = instruction sheet; screen shows ORIGINAL pixels moved by distance (near moves more)", fontsize=9)
fig.tight_layout(); p = OUT/"concept.png"; fig.savefig(p, dpi=115); print("saved", p)
