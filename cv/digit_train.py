"""S1 — 손글씨 숫자 오프라인 학습 (회로 0). 이진화 16x16 + 선형분류기 → int8 양자화 오라클.

회로(S3)가 맞춰야 할 정답: score_c = b_c + sum_p x_p * W_{c,p},  x_p in {0,1}
(= recognizer의 'pixel ? weight : 0' 누산과 동일 구조). argmax_c = 인식 숫자.
산출물: digit_model.npz (Wq 10x256 int8, bq 10, accW). 정확도는 회로 만들기 전에 numpy로 확인.
"""

import gzip
import json
import struct
from pathlib import Path

import numpy as np
from skimage.transform import resize
from sklearn.linear_model import LogisticRegression

SPIKE = Path(__file__).parent / "_spike"  # MNIST gz 캐시(스파이크에서 받음)
OUT = Path(__file__).parent / "digit_model.npz"
OUT_JSON = (
    Path(__file__).parent / "digit_data.json"
)  # 가중치+oracle (생성기·테스트 SSOT)
THRESH = 0.5  # 이진화 임계 (16x16 정규화 후)


def load_idx(name):
    d = gzip.open(SPIKE / name, "rb").read()
    (magic,) = struct.unpack(">I", d[:4])
    if magic == 2051:
        n, r, c = struct.unpack(">III", d[4:16])
        return np.frombuffer(d[16:], np.uint8).reshape(n, r, c)
    return np.frombuffer(d[8:], np.uint8)


def binar(X28):  # N×28×28 → N×256 {0,1} (16x16 이진)
    small = np.stack(
        [resize(im / 255.0, (16, 16), anti_aliasing=True) for im in X28.astype(float)]
    )
    return (small.reshape(len(X28), -1) > THRESH).astype(np.uint8)


def quantize(Wf, bf):  # float 가중치 → int8 (전역 스케일, argmax 보존)
    scale = 127.0 / np.abs(Wf).max()
    return np.round(Wf * scale).astype(int), np.round(bf * scale).astype(int), scale


def build_oracle(
    Xte, yte, Wq, bq, per_digit=3
):  # 회로 검증용: 표본별 (입력, 정수점수, argmax)
    cases = []
    for d in range(10):
        for i in np.where(yte == d)[0][:per_digit]:
            s = Wq @ Xte[i].astype(int) + bq
            cases.append(
                {
                    "input": Xte[i].tolist(),
                    "scores": s.tolist(),
                    "argmax": int(s.argmax()),
                }
            )
    return cases


def run():
    # 1. MNIST 적재 + 이진화 16x16
    Xtr, ytr = (
        binar(load_idx("train-images-idx3-ubyte.gz")),
        load_idx("train-labels-idx1-ubyte.gz"),
    )
    Xte, yte = (
        binar(load_idx("t10k-images-idx3-ubyte.gz")),
        load_idx("t10k-labels-idx1-ubyte.gz"),
    )
    # 2. 선형 분류기(softmax) 학습
    clf = LogisticRegression(max_iter=200)
    clf.fit(Xtr, ytr)
    accf = (clf.predict(Xte) == yte).mean()
    # 3. int8 양자화 → 정수 오라클(회로 누산과 동일)
    Wq, bq, scale = quantize(clf.coef_, clf.intercept_)

    def score(Xb):
        return Xb.astype(int) @ Wq.T + bq

    accq = (score(Xte).argmax(1) == yte).mean()
    # 4. 누산기 폭(오버플로 방지) + 자릿수별 정확도
    worst = int((np.abs(Wq).sum(1) + np.abs(bq)).max())
    accW = worst.bit_length() + 1
    per = [
        (d, round(100 * (score(Xte[yte == d]).argmax(1) == d).mean(), 1))
        for d in range(10)
    ]
    # 5. 오라클(표본) + 가중치 저장 + 리포트
    oracle = build_oracle(Xte, yte, Wq, bq)
    np.savez(OUT, Wq=Wq, bq=bq, scale=scale, accW=accW, thresh=THRESH)
    json.dump(
        {
            "w": 16,
            "h": 16,
            "classes": list(range(10)),
            "scale": round(float(scale), 4),
            "weights": Wq.tolist(),
            "bias": bq.tolist(),
            "oracle": oracle,
        },
        open(OUT_JSON, "w"),
    )
    print("[S1] linear, binary 16x16")
    print(f"  float acc      = {accf * 100:.2f}%")
    print(f"  INT8 quant acc = {accq * 100:.2f}%   <- 회로가 재현할 값")
    print(
        f"  accumulator    = {accW} bits (worst |score|={worst})  /  ticks/인식 ~= 256 (클래스 병렬)"
    )
    print(f"  per-digit acc  = {per}")
    print(f"  saved {OUT.name} + {OUT_JSON.name} (oracle {len(oracle)} cases)")


run()
