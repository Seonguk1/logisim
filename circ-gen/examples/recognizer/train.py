"""게이트 신경망 인식기 — 오프라인 트레이너 (S4.1)

8×8 이진 입력의 4개 도형(square/plus/times/bars)을 단층 선형 분류기로 학습하고,
정수 양자화한 가중치 + 회로 검증용 oracle(입력→기대 점수·클래스)을 JSON으로 출력한다.

회로(circ-gen)는 이 가중치 ROM으로 score_c = Σ_i x_i·W[c,i] + b[c] 를 정수 연산하고
argmax 한다. oracle의 점수/argmax는 *양자화된 정수 가중치*로 계산하므로 회로 결과와 1:1 대조 가능.

이 스크립트는 데이터 생성기 — 테스트-우선 대상이 아니다(회로가 대상). numpy 필요.
실행: PYTHONUTF8=1 python train.py
"""

import json
import os

import numpy as np

W = H = 8
N = W * H
CLASSES = ["square", "plus", "times", "bars"]
K = len(CLASSES)
TRAIN_PER, TEST_PER = 400, 100
ITERS, LR, NOISE = 300, 0.1, 0.05
INT8_MAX = 127


def run():
    np.random.seed(0)
    # 1. 학습/검증 데이터 생성
    Xtr, ytr = make_set(TRAIN_PER)
    Xte, yte = make_set(TEST_PER)
    # 2. 단층 선형 분류기 학습
    weights, bias = train_classifier(Xtr, ytr)
    # 3. 홀드아웃 정확도
    acc = float((np.argmax(Xte @ weights.T + bias, 1) == yte).mean())
    # 4. int8 양자화 — 회로 ROM에 들어갈 정수 가중치
    wq, bq, scale = quantize(weights, bias)
    # 5. oracle 생성 — 양자화 가중치로 계산(= 회로 연산과 동일)
    oracle, clean_ok = build_oracle(wq, bq)
    # 6. JSON 저장 + 요약 출력
    path = write_data(wq, bq, scale, oracle)
    print(
        f"acc(holdout)={acc:.3f}  clean_templates_correct={clean_ok}/{K}  scale={scale:.2f}"
    )
    print(f"wrote {path}  (weights {K}x{N} int8, bias {K}, oracle {len(oracle)})")


def template(cls):
    g = np.zeros((H, W), int)
    if cls == "square":
        g[1, 1:7] = 1
        g[6, 1:7] = 1
        g[1:7, 1] = 1
        g[1:7, 6] = 1
    elif cls == "plus":
        g[3:5, :] = 1
        g[:, 3:5] = 1
    elif cls == "times":
        for i in range(H):
            g[i, i] = 1
            g[i, W - 1 - i] = 1
    elif cls == "bars":
        g[1, :] = 1
        g[3, :] = 1
        g[5, :] = 1
    return g.flatten()


def sample(cls):
    x = template(cls).copy()
    x[np.random.rand(N) < NOISE] ^= 1
    return x


def make_set(n_per):
    X, y = [], []
    for ci, c in enumerate(CLASSES):
        for _ in range(n_per):
            X.append(sample(c))
            y.append(ci)
    return np.array(X, float), np.array(y)


def train_classifier(Xtr, ytr):
    """단층 다항 로지스틱 회귀, 경사하강."""
    Y = np.eye(K)[ytr]
    weights, bias = np.zeros((K, N)), np.zeros(K)
    for _ in range(ITERS):
        z = Xtr @ weights.T + bias
        p = np.exp(z - z.max(1, keepdims=True))
        p /= p.sum(1, keepdims=True)
        weights -= LR * ((p - Y).T @ Xtr) / len(Xtr)
        bias -= LR * (p - Y).mean(0)
    return weights, bias


def quantize(weights, bias):
    scale = INT8_MAX / np.abs(weights).max()
    return (
        np.round(weights * scale).astype(int),
        np.round(bias * scale).astype(int),
        scale,
    )


def build_oracle(wq, bq):
    """클린 템플릿 + 노이즈 샘플의 (입력, 정수 점수, argmax)."""
    oracle, clean_ok = [], 0
    for ci, c in enumerate(CLASSES):
        inputs = [template(c)] + [sample(c) for _ in range(2)]
        for k, x in enumerate(inputs):
            scores = (wq @ x + bq).tolist()
            am = int(np.argmax(scores))
            oracle.append(
                {"class": c, "input": x.tolist(), "scores": scores, "argmax": am}
            )
            if k == 0 and am == ci:
                clean_ok += 1
    return oracle, clean_ok


def write_data(wq, bq, scale, oracle):
    out = {
        "w": W,
        "h": H,
        "classes": CLASSES,
        "scale": round(float(scale), 4),
        "weights": wq.tolist(),
        "bias": bq.tolist(),
        "oracle": oracle,
    }
    path = os.path.join(os.path.dirname(__file__), "recognizer_data.json")
    json.dump(out, open(path, "w"), indent=0)
    return path


if __name__ == "__main__":
    run()
