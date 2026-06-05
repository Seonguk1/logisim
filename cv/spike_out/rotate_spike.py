"""S0b 타당성 스파이크 — 깊이맵을 '게이트 정수연산 그대로' 좌우 회전 렌더(회로 0).

검증 질문:
  (1) 전방투영+z버퍼로 여러 yaw 각도를 그리면 시차로 어긋나며 입체로 읽히나? (육안)
  (2) 전방투영 구멍(홀) 비율은? 1px vs 2px splat 비교
  (3) 한 프레임(한 각도) Logisim 순차 틱/연산량 = 버튼 누름당 대기시간 신호
게이트 충실도: cos/sin = round(64*..) 8비트 정수, 곱셈=정수, 직교투영(나눗셈 없음), z테스트=정수비교.
산출물 = spike_out/rotate_feasibility.png + 콘솔 표.
"""
import numpy as np
import matplotlib.pyplot as plt
from pathlib import Path

W = 32                 # 깊이맵/Video 한 변
SCALE = 64             # 고정소수점 1.0 = 64 (8비트 cos/sin)
DEPTH_GAIN = 3         # 시차 1칸당 Z(앞뒤) 깊이. 클수록 입체 과장
ANGLES_DEG = [-40, -30, -20, -10, 0, 10, 20, 30, 40]
OUT = Path(__file__).parent
rng = np.random.default_rng(0)

# --- 입력: S0의 합성 깊이맵 + 표면 텍스처(회전시 표면이 보이게) ---
def scene():
    dmax = 6
    col = np.linspace(dmax*0.5, dmax*0.15, W)
    d = np.repeat(col[:, None], W, axis=1)          # 기울어진 바닥(연속 깊이)
    s = W // 5
    d[W//6:W//6+s, W//6:W//6+s] = dmax*0.75          # 가까운 사각 1
    d[W//2:W//2+s, W*3//5:W*3//5+s] = dmax           # 더 가까운 사각 2
    d = np.round(d).astype(int)
    tex = rng.integers(60, 256, (W, W)).astype(np.uint8)  # 표면 밝기(텍스처)
    tex[d == dmax] = 255; tex[d == round(dmax*0.75)] = 200  # 물체 면 강조
    return d, dmax, tex

# --- 게이트가 할 일 그대로: 한 yaw 각도로 전방투영 렌더 ---
def render(d, dmax, tex, deg, splat):
    rad = np.deg2rad(deg)
    cos = round(SCALE*np.cos(rad)); sin = round(SCALE*np.sin(rad))  # ROM 한 줄(정수)
    cx = W // 2
    img = np.zeros((W, W), np.uint8)
    zbuf = np.full((W, W), -10**9, np.int64)        # 각 화면픽셀의 현재 최근접 z'
    drawn = np.zeros((W, W), bool)
    for v in range(W):                              # yaw = y축 회전 → 행(v) 그대로 유지
        for u in range(W):
            X = u - cx
            Z = (d[v, u] - dmax//2) * DEPTH_GAIN    # 가까울수록(시차 큼) 카메라 쪽
            xp = (X*cos - Z*sin)                     # 정수 곱셈 2회
            zp = (X*sin + Z*cos)                     # 카메라 쪽일수록 큼
            su = cx + (xp // SCALE)                  # 직교투영(나눗셈 없음, 시프트)
            for k in range(splat):                   # 1 또는 2px 가로 splat(구멍 메움)
                sx = su + k
                if 0 <= sx < W and zp > zbuf[v, sx]: # 정수 z테스트
                    zbuf[v, sx] = zp; img[v, sx] = tex[v, u]; drawn[v, sx] = True
    hole = 100.0 * (1 - drawn.mean())
    return img, hole

def run():
    d, dmax, tex = scene()
    fig, axes = plt.subplots(2, len(ANGLES_DEG), figsize=(2.0*len(ANGLES_DEG), 4.4))
    print(f"{'deg':>5}{'hole1px%':>10}{'hole2px%':>10}")
    for j, deg in enumerate(ANGLES_DEG):
        i1, h1 = render(d, dmax, tex, deg, splat=1)
        i2, h2 = render(d, dmax, tex, deg, splat=2)
        print(f"{deg:>5}{h1:>10.1f}{h2:>10.1f}")
        axes[0, j].imshow(i1, cmap='gray', vmin=0, vmax=255); axes[0, j].set_title(f"{deg}d 1px", fontsize=7); axes[0, j].axis('off')
        axes[1, j].imshow(i2, cmap='gray', vmin=0, vmax=255); axes[1, j].set_title(f"{deg}d 2px", fontsize=7); axes[1, j].axis('off')
    # 비용: 한 프레임 = W*W 점, 점당 곱2+가감몇+z비교1. Logisim 점=1틱 가정.
    ticks = W*W
    print(f"\nframe ticks ~ {ticks} (점1=1틱) + 클리어 {W*W}; 버튼당 ~{2*ticks} 틱")
    print(f"frame ops ~ {W*W*(2+4):,} (곱2+가감4)/프레임")
    fig.suptitle("depth-map yaw rotation, gate-integer forward render (top=1px, bottom=2px splat)", fontsize=9)
    fig.tight_layout()
    p = OUT / "rotate_feasibility.png"; fig.savefig(p, dpi=110); print("saved", p)

run()
