"""인식기 회로 생성기 — recognizer_data.json → recognizer.json [/ recognizer_demo.json]

순차 데이터패스: scan 카운터(0..63)가 매 클럭 한 픽셀씩 훑으며, 클래스별로
(x_i ? W[c,i] : 0) 를 누산한다. 64클럭 후 score_c = acc_c + bias_c, argmax → class.
가중치는 클래스별 ROM(8bit, 부호확장), 입력은 64bit img(bit i = 픽셀 i).

  기본:    PYTHONUTF8=1 python gen_circuit.py          → recognizer.json (img/clk/rst 핀, 헤드리스 테스트용)
  데모:    PYTHONUTF8=1 python gen_circuit.py --demo   → recognizer_demo.json
           (DipSwitch 8×8 그리기 + Clock + RST 버튼 + 원샷스캔 래치 + HexDigit 클래스 표시 — GUI 시연용)
"""

import json
import os
import sys

SCORE_W = 16
HERE = os.path.dirname(__file__)


def run():
    demo = "--demo" in sys.argv
    # 1. 학습 결과(가중치/바이어스) 로드
    data = json.load(open(os.path.join(HERE, "recognizer_data.json")))
    W, B, K, N = (
        data["weights"],
        data["bias"],
        len(data["classes"]),
        data["w"] * data["h"],
    )
    en = "run" if demo else "one1"  # 데모는 원샷스캔 래치로 게이팅, 기본은 항상 동작
    # 2. 공유 부품 + 클래스별 스코어러 + argmax + (데모면 입력/제어/표시)
    comps = shared(N, en, demo)
    for c in range(K):
        comps += scorer(c, W[c], B[c], en)
    comps += argmax(K)
    if demo:
        comps += demo_io(data["w"], data["h"])
    # 3. 회로 묶고 JSON 저장
    name = "recognizer_demo.json" if demo else "recognizer.json"
    path = os.path.join(HERE, name)
    json.dump(wrap(comps, K, demo), open(path, "w"), indent=2)
    print(
        f"wrote {path}  (K={K}, N={N}, {len(comps)} components{', demo' if demo else ''})"
    )


def shared(N, en, demo):
    counter_ports = {
        "Clk": "clk",
        "Reset": "rst",
        "En": en,
        "UpDown": "one1",
        "Q": "scan",
    }
    if demo:
        counter_ports["Carry"] = "carry"  # 한 바퀴 돌면 래치 reset → 동결
    return [
        const("zero16", 0, 16),
        const("zero1", 0, 1),
        const("one1", 1, 1),
        {
            "id": "scan",
            "type": "Counter",
            "width": 6,
            "label": "ScanCnt",
            "ports": counter_ports,
        },
        {
            "id": "bitsel",
            "type": "BitSelector",
            "width": N,
            "attrs": {"group": "1"},
            "ports": {"In": "img", "Sel": "scan", "Out": "x"},
        },
    ]


def scorer(c, w, b, en):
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
                "En": en,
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


def demo_io(w, h):
    """GUI 입력/제어/표시: 행별 DipSwitch(8×8 그리기) → img, Clock, RST 버튼, 원샷스캔 래치, HexDigit(class).

    원샷: RST 누름 → 카운터·누산기 0 + 래치 set(run=1) → 64클럭 누산 → scan wrap(carry)에
    래치 reset(run=0) → 동결, HexDigit에 클래스. (래치가 클럭형이라 동결이 1클럭 늦어 가장자리
    픽셀 1개가 한 번 더 누산될 수 있음 — argmax 결과엔 보통 무영향. 정밀 동결 타이밍은 GUI 튜닝.)
    DipSwitch는 최대 32출력이라 행(폭 w)마다 하나씩 두고 Splitter로 img(w*h bit)로 합친다.
    """
    N = w * h
    rows = [
        {
            "id": f"row{r}",
            "type": "DipSwitch",
            "width": w,
            "label": f"R{r}",
            "ports": {f"Out{c}": f"sw{r * w + c}" for c in range(w)},
        }
        for r in range(h)
    ]
    join_ports = {"Combined": "img"}
    join_ports.update({str(k): f"sw{k}" for k in range(N)})
    return rows + [
        {"id": "join", "type": "Splitter", "width": N, "ports": join_ports},
        {"id": "clk0", "type": "Clock", "ports": {"Out": "clk"}},
        {"id": "rstbtn", "type": "Button", "label": "RST", "ports": {"Out": "rst"}},
        {
            "id": "runff",
            "type": "SRFlipFlop",
            "ports": {
                "S": "rst",
                "R": "carry",
                "Clk": "clk",
                "Q": "run",
                "Qn": "_runn",
            },
        },
        {
            "id": "clsext",
            "type": "BitExtender",
            "attrs": {"in_width": "2", "out_width": "4", "type": "zero"},
            "ports": {"In": "class", "Out": "clsh4"},
        },
        {
            "id": "disp",
            "type": "HexDigit",
            "ports": {"Hex": "clsh4", "DecPoint": "zero1"},
        },
    ]


def wrap(comps, K, demo):
    if demo:
        io = {
            "in": [],
            "out": [],
        }  # 입력=DipSwitch/Clock/Button, 출력=HexDigit (핀 없음)
        comment = "인식기 GUI 데모. DipSwitch로 8×8 그림 → RST 누름 → 64클럭 스캔 → HexDigit에 클래스(0~3). 시각 검증은 Logisim에서."
    else:
        widths = {"img": 64, "clk": 1, "rst": 1, "class": 2}
        for c in range(K):
            widths[f"score{c}"] = SCORE_W
        io = {
            "in": ["img", "clk", "rst"],
            "out": [f"score{c}" for c in range(K)] + ["class"],
            "widths": widths,
        }
        comment = "게이트 신경망 인식기 (순차). img(64bit) 1픽셀/클럭 스캔→누산→+bias=score→argmax=class. rst 토글 후 64클럭, score/class 읽기."
    return {
        "_comment": comment,
        "name": "recognizer",
        "main": "main",
        "circuits": [{"name": "main", "io": io, "components": comps}],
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
