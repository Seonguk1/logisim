"""S3 — 인식기 코어 생성기: digit_data.json → digit_core.json (핀 I/O, 헤드리스 테스트용).

순차 데이터패스(= recognizer 스케일): scan 카운터(0..255)가 매 클럭 이미지 ROM "IMG"를 한 픽셀씩
훑으며, 클래스별로 (x ? W[c,i] : 0)를 누산. 256클럭 후 score_c = acc_c + bias_c, argmax → digit.
입력 이미지는 ROM "IMG"에 런타임 주입(loadRom), 가중치는 클래스별 ROM "WROM{c}"(int8 부호확장). 곱셈기 0개.
io: in=[clk, rst], out=[score0..9, digit].  실행: PYTHONUTF8=1 python gen_digit.py
"""

import json
import os

N = 256  # 픽셀 수 (16x16)
K = 10  # 클래스 (숫자 0~9)
SCORE_W = 16  # 누산/점수 비트폭 (worst |score|=4047 < 2^15, 여유)
HERE = os.path.dirname(__file__)


def run():
    # 1. 학습 결과(가중치/바이어스) 로드
    data = json.load(open(os.path.join(HERE, "digit_data.json")))
    W, B = data["weights"], data["bias"]
    # 2. 공유 프런트엔드(스캔+이미지ROM) + 클래스별 스코어러 + 10-argmax
    comps = shared()
    for c in range(K):
        comps += scorer(c, W[c], B[c])
    comps += argmax()
    # 3. 회로 묶고 저장
    path = os.path.join(HERE, "digit_core.json")
    json.dump(wrap(comps), open(path, "w"), indent=2)
    print(f"wrote {path}  (N={N}, K={K}, {len(comps)} components)")


def shared():
    """zero/one 상수 + scan 카운터(0..255) + 이미지 ROM 'IMG'(주소=scan, 픽셀 x)."""
    return [
        const("zero16", 0, 16),
        const("zero1", 0, 1),
        const("one1", 1, 1),
        {
            "id": "scan",
            "type": "Counter",
            "width": 8,
            "label": "Scan",
            "ports": {
                "Clk": "clk",
                "Reset": "rst",
                "En": "one1",
                "UpDown": "one1",
                "Q": "scan",
            },
        },
        {
            "id": "imgrom",
            "type": "ROM",
            "addr_bits": 8,
            "data_bits": 1,
            "label": "IMG",
            "ports": {"A": "scan", "D": "x"},
        },
    ]


def scorer(c, w, b):
    """클래스 c: ROM(가중치) → 부호확장 → x로 게이팅 → 누산 → +bias = score{c}."""
    return [
        {
            "id": f"wrom{c}",
            "type": "ROM",
            "addr_bits": 8,
            "data_bits": 8,
            "label": f"WROM{c}",
            "contents": [int(v) & 0xFF for v in w],
            "ports": {"A": "scan", "D": f"w{c}raw"},
        },
        {
            "id": f"ext{c}",
            "type": "BitExtender",
            "attrs": {"in_width": "8", "out_width": "16", "type": "sign"},
            "ports": {"In": f"w{c}raw", "Out": f"w{c}ext"},
        },
        {
            "id": f"gate{c}",
            "type": "Multiplexer",
            "select_bits": 1,
            "width": 16,
            "ports": {
                "Sel": "x",
                "In0": "zero16",
                "In1": f"w{c}ext",
                "Out": f"gated{c}",
            },
        },
        {
            "id": f"acc{c}",
            "type": "Adder",
            "width": 16,
            "ports": {
                "A": f"accq{c}",
                "B": f"gated{c}",
                "Cin": "zero1",
                "S": f"accsum{c}",
                "Cout": f"_aco{c}",
            },
        },
        {
            "id": f"accr{c}",
            "type": "Register",
            "width": 16,
            "ports": {
                "D": f"accsum{c}",
                "Clk": "clk",
                "En": "one1",
                "Reset": "rst",
                "Q": f"accq{c}",
            },
        },
        const(f"biasc{c}", int(b), 16),
        {
            "id": f"score{c}add",
            "type": "Adder",
            "width": 16,
            "ports": {
                "A": f"accq{c}",
                "B": f"biasc{c}",
                "Cin": "zero1",
                "S": f"score{c}",
                "Cout": f"_bco{c}",
            },
        },
    ]


def argmax():
    """score0..9 → digit(4bit). 선형 누적 최대: 매 단계 best와 비교해 더 크면 인덱스 갱신(동점=낮은 인덱스 = numpy argmax)."""
    comps = [const(f"cl{c}", c, 4) for c in range(K)]
    best, idx = "score0", "cl0"
    for c in range(1, K):
        comps.append(
            cmp(f"cmp{c}", best, f"score{c}", f"lt{c}")
        )  # lt = best < score{c}
        out_idx = "digit" if c == K - 1 else f"idx{c}"
        comps.append(
            mux(f"im{c}", 4, f"lt{c}", idx, f"cl{c}", out_idx)
        )  # idx = lt ? c : idx
        if c < K - 1:  # best 갱신(마지막 단계는 best 불필요)
            comps.append(mux(f"bm{c}", 16, f"lt{c}", best, f"score{c}", f"best{c}"))
            best = f"best{c}"
        idx = out_idx
    return comps


def wrap(comps):
    widths = {"clk": 1, "rst": 1, "digit": 4}
    for c in range(K):
        widths[f"score{c}"] = SCORE_W
    io = {
        "in": ["clk", "rst"],
        "out": [f"score{c}" for c in range(K)] + ["digit"],
        "widths": widths,
    }
    return {
        "_comment": "숫자 인식기 코어 (순차, 핀 I/O). 이미지 ROM 'IMG'에 loadRom 주입, rst 후 256클럭, score0~9·digit 읽기.",
        "name": "digit_core",
        "main": "main",
        "circuits": [{"name": "main", "io": io, "components": comps}],
    }


def const(cid, val, w):
    return {
        "id": cid,
        "type": "Constant",
        "value": val,
        "width": w,
        "ports": {"Out": cid},
    }


def cmp(cid, a, b, lt):
    return {
        "id": cid,
        "type": "Comparator",
        "width": 16,
        "ports": {"A": a, "B": b, "LT": lt, "GT": f"_g{cid}", "EQ": f"_e{cid}"},
    }


def mux(cid, w, sel, in0, in1, out):
    return {
        "id": cid,
        "type": "Multiplexer",
        "select_bits": 1,
        "width": w,
        "ports": {"Sel": sel, "In0": in0, "In1": in1, "Out": out},
    }


if __name__ == "__main__":
    run()
