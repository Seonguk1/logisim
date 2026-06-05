"""S1 — 스테레오 데이터 + numpy 정답 거리지도(오라클). 회로 0, 오프라인 Python.

합성 32×32 흑백 쌍 2세트(텍스처 배경 + 앞 물체) 생성 → numpy SAD(시차 0~6, 5×5)로
정답 거리지도(=회로가 맞춰야 할 오라클) 계산 → 밝기맵(시차×42=0~252) + 미리보기 PNG.
자체검증: SAD가 '내가 심은 진짜 시차'를 MAE<1.5px로 복원하면 오라클 신뢰.
산출물: data/stereo.npz(scene별 left·right·depth·truth) + data/s1_preview.png
"""

import numpy as np
from scipy.ndimage import uniform_filter, binary_dilation
import matplotlib.pyplot as plt
from pathlib import Path

W, DMAX, WIN = 32, 6, 5  # 확정 수치: 해상도 / 최대시차 / SAD 윈도우
OUT = Path(__file__).parent / "data"
rng = np.random.default_rng(1)


def scene_tilt():  # 기울어진 바닥(연속 깊이) + 사각 2개
    col = np.linspace(DMAX * 0.5, DMAX * 0.15, W)
    d = np.repeat(col[:, None], W, axis=1)
    s = W // 5
    d[W // 6 : W // 6 + s, W // 6 : W // 6 + s] = DMAX * 0.75
    d[W // 2 : W // 2 + s, W * 3 // 5 : W * 3 // 5 + s] = DMAX
    return np.round(d).astype(int)


def scene_object():  # 먼 배경 + 가까운 중앙 물체 하나(앞뒤 뚜렷)
    d = np.full((W, W), 1, int)
    s = W // 3
    d[W // 2 - s // 2 : W // 2 + s // 2, W // 2 - s // 2 : W // 2 + s // 2] = DMAX
    return d


def make_pair(truth):  # 진짜 시차로 좌/우 합성: right(x) = left(x + d)
    tex = rng.integers(0, 256, (W, W + DMAX + 1)).astype(float)
    left = tex[:, :W]
    xs = np.arange(W)[None, :] + truth
    right = np.take_along_axis(tex, np.clip(xs, 0, W + DMAX), axis=1)
    return left.astype(np.uint8), right.astype(np.uint8)


def sad_depth(left, right):  # 오라클: SAD 블록매칭 → 픽셀별 추정 시차
    L, R = left.astype(int), right.astype(int)
    best = np.full((W, W), 1e9)
    disp = np.zeros((W, W), int)
    for d in range(DMAX + 1):
        sh = np.full((W, W), 1e9)  # R(x-d), 왼쪽 경계는 무효
        sh[:, d:] = R[:, : W - d] if d else R
        cost = uniform_filter(np.abs(L - sh).astype(float), WIN, mode="nearest")
        m = cost < best
        disp[m], best[m] = d, cost[m]
    return disp


def fair_mask(
    truth,
):  # 공정 평가영역: 윈도우 반경·좌측 시차무효·깊이 불연속(±반윈도우) 제외
    h = WIN // 2
    m = np.zeros((W, W), bool)
    m[h : W - h, DMAX + h : W - h] = True
    edge = (
        (truth != np.roll(truth, 1, 1))
        | (truth != np.roll(truth, -1, 1))
        | (truth != np.roll(truth, 1, 0))
        | (truth != np.roll(truth, -1, 0))
    )
    return m & ~binary_dilation(edge, iterations=h)


def run():
    OUT.mkdir(exist_ok=True)
    scenes = [("tilt", scene_tilt()), ("object", scene_object())]
    fig, axes = plt.subplots(len(scenes), 4, figsize=(11, 2.7 * len(scenes)))
    data = {}
    for i, (name, truth) in enumerate(scenes):
        # 1. 진짜 시차로 좌/우 쌍 합성
        left, right = make_pair(truth)
        # 2. numpy SAD 오라클 = 회로가 맞춰야 할 정답 거리지도
        disp = sad_depth(left, right)
        # 3. 자체검증: 표면(경계 제외)에서 오라클이 진짜 시차 복원 + 경계번짐은 별도 보고
        err = np.abs(disp - truth)
        mae = err[fair_mask(truth)].mean()
        raw = err[DMAX:-DMAX, DMAX:-DMAX].mean()
        assert mae < 1.0, f"{name}: 표면 시차 복원 실패 MAE={mae:.2f}"
        # 4. 밝기맵(시차×42=0~252) 저장 + 미리보기 패널
        depth = (disp * 42).astype(np.uint8)
        data.update(
            {
                f"{name}_left": left,
                f"{name}_right": right,
                f"{name}_depth": depth,
                f"{name}_truth": truth.astype(np.uint8),
            }
        )
        for ax, im, t, cm, vm in [
            (axes[i, 0], left, f"{name} left", "gray", 255),
            (axes[i, 1], right, "right", "gray", 255),
            (axes[i, 2], truth, "truth disparity", "viridis", DMAX),
            (axes[i, 3], disp, f"SAD oracle (MAE {mae:.2f})", "viridis", DMAX),
        ]:
            ax.imshow(im, cmap=cm, vmin=0, vmax=vm)
            ax.set_title(t, fontsize=8)
            ax.axis("off")
        print(f"{name}: 표면 MAE {mae:.2f}px / 경계포함 raw {raw:.2f}px")
    # 5. 데이터(회로가 ROM에 베이크할 픽셀 + 오라클) + 미리보기 저장
    np.savez(OUT / "stereo.npz", **data)
    fig.tight_layout()
    fig.savefig(OUT / "s1_preview.png", dpi=110)
    print("saved", OUT / "stereo.npz", "+", OUT / "s1_preview.png")


run()
