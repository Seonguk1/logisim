"""인식기 회로 생성기 (S4.3/S4.4) — recognizer_data.json → recognizer.json

순차 데이터패스: scan 카운터(0..63)가 매 클럭 한 픽셀씩 훑으며,
클래스별로 (x_i ? W[c,i] : 0) 를 누산한다. 64클럭 후 score_c = acc_c + bias_c,
argmax(score0..3) → class. 가중치는 클래스별 ROM(8bit, 부호확장), 입력 이미지는
64bit 핀 img(bit i = 픽셀 i). circ-gen JSON의 SSOT — 손으로 ROM 256칸 못 쓰니 생성.

실행: PYTHONUTF8=1 python gen_circuit.py   (recognizer.json 출력)
"""

import json
import os

SCORE_W = 16
HERE = os.path.dirname(__file__)


def run():
    # 1. 학습 결과(가중치/바이어스/oracle) 로드
    data = json.load(open(os.path.join(HERE, "recognizer_data.json")))
    W, B, K, N = (
        data["weights"],
        data["bias"],
        len(data["classes"]),
        data["w"] * data["h"],
    )
    # 2. 공유 부품(상수·스캔 카운터·비트선택) + 클래스별 스코어러 + argmax 트리
    comps = shared(N)
    for c in range(K):
        comps += scorer(c, W[c], B[c], N)
    comps += argmax(K)
    # 3. 회로 묶고 JSON 저장
    circuit = wrap(comps, K)
    path = os.path.join(HERE, "recognizer.json")
    json.dump(circuit, open(path, "w"), indent=2)
    print(f"wrote {path}  (K={K} classes, N={N} pixels, {len(comps)} components)")


def shared(N):
    return [
        const("zero16", 0, 16),
        const("zero1", 0, 1),
        const("one1", 1, 1),
        {
            "id": "scan",
            "type": "Counter",
            "width": 6,
            "label": "ScanCnt",
            "ports": {
                "Clk": "clk",
                "Reset": "rst",
                "En": "one1",
                "UpDown": "one1",
                "Q": "scan",
            },
        },
        {
            "id": "bitsel",
            "type": "BitSelector",
            "width": N,
            "attrs": {"group": "1"},
            "ports": {"In": "img", "Sel": "scan", "Out": "x"},
        },
    ]


def scorer(c, w, b, N):
    """클래스 c: ROM(가중치) → 부호확장 → x로 게이팅 → 누산 → +bias = score{c}."""
    return [
        {
            "id": f"rom{c}",
            "type": "ROM",
            "addr_bits": 6,
            "data_bits": 8,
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


def argmax(K):
    """score0..3 → class (2bit). 토너먼트 max + 인덱스 선택, 동점은 낮은 인덱스."""
    assert K == 4, "argmax 트리는 4클래스 가정"
    cl = [const(f"cl{i}", i, 2) for i in range(4)]
    return cl + [
        cmp("cmp01", "score0", "score1", "lt01"),
        mux16("m01", "lt01", "score0", "score1", "mx01"),
        mux2("i01", "lt01", "cl0", "cl1", "ix01"),
        cmp("cmp23", "score2", "score3", "lt23"),
        mux16("m23", "lt23", "score2", "score3", "mx23"),
        mux2("i23", "lt23", "cl2", "cl3", "ix23"),
        cmp("cmpF", "mx01", "mx23", "ltF"),
        mux2("idxmux", "ltF", "ix01", "ix23", "class"),
    ]


def wrap(comps, K):
    widths = {"img": 64, "clk": 1, "rst": 1, "class": 2}
    for c in range(K):
        widths[f"score{c}"] = SCORE_W
    return {
        "_comment": "게이트 신경망 인식기 (순차). img(64bit) 1픽셀/클럭 스캔→클래스별 누산→+bias=score→argmax=class. rst 토글 후 64클럭, score/class 읽기.",
        "name": "recognizer",
        "main": "main",
        "circuits": [
            {
                "name": "main",
                "io": {
                    "in": ["img", "clk", "rst"],
                    "out": [f"score{c}" for c in range(K)] + ["class"],
                    "widths": widths,
                },
                "components": comps,
            }
        ],
    }


# === 작은 부품 헬퍼 ===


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


def mux16(cid, sel, in0, in1, out):
    return {
        "id": cid,
        "type": "Multiplexer",
        "select_bits": 1,
        "width": 16,
        "ports": {"Sel": sel, "In0": in0, "In1": in1, "Out": out},
    }


def mux2(cid, sel, in0, in1, out):
    return {
        "id": cid,
        "type": "Multiplexer",
        "select_bits": 1,
        "width": 2,
        "ports": {"Sel": sel, "In0": in0, "In1": in1, "Out": out},
    }


if __name__ == "__main__":
    run()
