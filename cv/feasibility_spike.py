"""S0 타당성 스파이크 — 순수 numpy 스테레오(회로 0).

합성 스테레오 쌍(정답 시차를 내가 만들어 오차 측정 가능)으로
해상도 32/64/96/128에서 블록매칭 거리지도를 뽑아:
  (1) 거리지도가 쓸만한가(육안)  (2) 정답 대비 오차  (3) 순차 Logisim 환산 연산량(속도 한계 신호)
을 한 번에 본다. 결과 = spike_out/stereo_feasibility.png + 콘솔 오차표.
"""

import numpy as np
from scipy.ndimage import uniform_filter
import matplotlib.pyplot as plt
from pathlib import Path

RES = [32, 64, 96, 128]  # 비교할 해상도(정사각)
WIN = 5  # SAD 윈도우 (홀수)
DISP_FRAC = 0.18  # 최대 시차 = 너비의 이 비율(가장 가까운 물체)
OUT = Path(__file__).parent / "spike_out"
rng = np.random.default_rng(0)


def ground_truth(W):
    """픽셀별 정답 시차(px): 기울어진 평면(연속 깊이) + 정사각 물체 2개(이산 깊이)."""
    dmax = max(1, round(DISP_FRAC * W))
    col = np.linspace(dmax * 0.5, dmax * 0.15, W)  # 위=가까움 → 아래=멈
    gt = np.repeat(col[:, None], W, axis=1)
    s = W // 5
    gt[W // 6 : W // 6 + s, W // 6 : W // 6 + s] = dmax * 0.75
    gt[W // 2 : W // 2 + s, W * 3 // 5 : W * 3 // 5 + s] = dmax
    return np.round(gt).astype(int), dmax


def make_pair(W):
    """정답 시차로 좌/우 영상 합성. right(x)=left(x+d) (텍스처는 매칭 신호용 랜덤)."""
    gt, dmax = ground_truth(W)
    tex = rng.integers(0, 256, (W, W + dmax + 1)).astype(float)  # 오른쪽 여유 패딩
    left = tex[:, :W]
    xs = np.arange(W)[None, :] + gt
    right = np.take_along_axis(tex, np.clip(xs, 0, W + dmax), axis=1)
    return left, right, gt, dmax


def block_match(left, right, dmax):
    """SAD 블록매칭: 후보 시차 0..dmax에서 |L(x)-R(x-d)| 윈도우합 최소 = 추정 시차."""
    H, W = left.shape
    best = np.full((H, W), np.inf)
    est = np.zeros((H, W), int)
    for d in range(dmax + 1):
        shifted = np.full_like(right, 1e9)  # R(x-d), 왼쪽 경계는 무효
        shifted[:, d:] = right[:, : W - d] if d else right
        cost = uniform_filter(np.abs(left - shifted), WIN, mode="nearest")
        upd = cost < best
        est[upd], best[upd] = d, cost[upd]
    return est


def score(est, gt, border):
    m = np.zeros_like(gt, bool)
    m[border:-border, border:-border] = True  # 경계 무효영역 제외
    err = np.abs(est - gt)[m]
    return err.mean(), 100.0 * (err > 1).mean()


def run():
    OUT.mkdir(exist_ok=True)
    fig, axes = plt.subplots(len(RES), 4, figsize=(11, 2.6 * len(RES)))
    print(f"{'res':>5}{'dmax':>6}{'MAE(px)':>9}{'bad>1px%':>10}{'~Mops/frame':>13}")
    for i, W in enumerate(RES):
        # 1. 정답 시차로 좌/우 합성
        left, right, gt, dmax = make_pair(W)
        # 2. 회로와 동일한 SAD 알고리즘으로 시차 추정
        est = block_match(left, right, dmax)
        # 3. 정답 대비 오차 + 순차 Logisim 환산 연산량
        mae, bad = score(est, gt, dmax + WIN)
        mops = W * W * (dmax + 1) * WIN * WIN / 1e6
        print(f"{W:>5}{dmax:>6}{mae:>9.2f}{bad:>10.1f}{mops:>13.1f}")
        # 4. 좌·우·정답·추정 나란히 그리기
        for ax, img, ttl, cmap, vm in [
            (axes[i, 0], left, f"{W}px left", "gray", None),
            (axes[i, 1], right, "right", "gray", None),
            (axes[i, 2], gt, "GT depth", "viridis", dmax),
            (axes[i, 3], est, f"est (MAE {mae:.1f}px)", "viridis", dmax),
        ]:
            ax.imshow(img, cmap=cmap, vmin=0, vmax=vm)
            ax.set_title(ttl, fontsize=8)
            ax.axis("off")
    fig.tight_layout()
    p = OUT / "stereo_feasibility.png"
    fig.savefig(p, dpi=110)
    print("saved", p)


run()
