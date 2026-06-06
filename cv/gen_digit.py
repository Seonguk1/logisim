"""S3/S5 — 인식기 생성기: digit_data.json → digit_core.json (핀, 테스트용) / digit_demo.json (GUI, --demo).

순차 데이터패스: scan(0..255)이 매 클럭 이미지 ROM "IMG"를 한 픽셀씩 훑으며 클래스별 (x ? W : 0) 누산,
256클럭 후 score = acc + bias, argmax → digit. 곱셈기 0개. 입력은 IMG ROM에 Load(굽기), 가중치는 WROM{c}.
  기본:  python gen_digit.py         → digit_core.json (clk/rst·score/digit 핀 — 헤드리스 DigitTest용)
  데모:  python gen_digit.py --demo  → digit_demo.json (Clock+RST버튼+원샷래치+HexDigit+DONE+Video, GUI 시연)
"""

import json
import os
import sys

N = 256  # 픽셀 수 (16x16)
K = 10  # 클래스 (숫자 0~9)
SCORE_W = 16  # 누산/점수 비트폭 (worst |score|=4047 < 2^15, 여유)
HERE = os.path.dirname(__file__)


def run():
    demo = "--demo" in sys.argv
    en = "run" if demo else "one1"  # 데모=원샷 스캔 래치로 게이팅, 기본=항상
    rstnet = "clrsig" if demo else "rst"  # 데모=RST/START 둘 다 클리어, 기본=rst 핀
    # 1. 학습 가중치/바이어스
    data = json.load(open(os.path.join(HERE, "digit_data.json")))
    W, B = data["weights"], data["bias"]
    # 2. 공유(스캔+이미지ROM) + 클래스별 스코어러 + argmax + (데모면 입력/제어/표시)
    comps = shared(en, demo, rstnet)
    for c in range(K):
        comps += scorer(c, W[c], B[c], en, rstnet)
    comps += argmax()
    if demo:
        comps += demo_io()
    # 3. 저장
    name = "digit_demo.json" if demo else "digit_core.json"
    path = os.path.join(HERE, name)
    json.dump(wrap(comps, demo), open(path, "w"), indent=2)
    print(f"wrote {path}  (N={N}, K={K}, {len(comps)} comps{', demo' if demo else ''})")


def shared(en, demo, rstnet):
    """zero/one 상수 + scan 카운터(0..255) + 이미지 ROM 'IMG'(주소=scan, 픽셀 x)."""
    counter = {"Clk": "clk", "Reset": rstnet, "En": en, "UpDown": "one1", "Q": "scan"}
    if demo:
        counter["Carry"] = "carry"  # 한 바퀴(256) 돌면 래치 reset → 동결
    return [
        const("zero16", 0, 16),
        const("zero1", 0, 1),
        const("one1", 1, 1),
        {
            "id": "scan",
            "type": "Counter",
            "width": 8,
            "label": "Scan",
            "ports": counter,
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


def scorer(c, w, b, en, rstnet):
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
                "En": en,
                "Reset": rstnet,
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
        comps.append(cmp(f"cmp{c}", best, f"score{c}", f"lt{c}"))
        out_idx = "digit" if c == K - 1 else f"idx{c}"
        comps.append(mux(f"im{c}", 4, f"lt{c}", idx, f"cl{c}", out_idx))
        if c < K - 1:
            comps.append(mux(f"bm{c}", 16, f"lt{c}", best, f"score{c}", f"best{c}"))
            best = f"best{c}"
        idx = out_idx
    return comps


def demo_io():
    """GUI 입력/제어/표시: Clock, RST 버튼, 원샷 스캔 래치, HexDigit(digit), DONE LED, 이미지 Video(16x16).

    원샷: RST → 카운터·누산기 0 + 래치 set(run=1) → 256클럭 누산 → scan wrap(carry)에 래치 reset(run=0)
    → 동결, HexDigit에 숫자. IMG ROM은 top-level이라 Load Image(굽기) 쉬움. Video는 1bit 픽셀을 0/15로 매핑.
    (래치가 클럭형이라 동결 1클럭 늦어 가장자리 픽셀 1개 추가 누산 가능 — argmax엔 보통 무영향.)
    """
    return [
        const("zero4", 0, 4),
        const("fifteen4", 15, 4),
        {"id": "clk0", "type": "Clock", "ports": {"Out": "clk"}},
        {"id": "rstbtn", "type": "Button", "label": "RST", "ports": {"Out": "rst"}},
        {
            "id": "startbtn",
            "type": "Button",
            "label": "START",
            "ports": {"Out": "start"},
        },
        {"id": "clrsig", "type": "OR", "in": ["rst", "start"], "out": "clrsig"},
        {"id": "rstop", "type": "OR", "in": ["carry", "rst"], "out": "rstop"},
        {
            "id": "runff",
            "type": "SRFlipFlop",
            "ports": {
                "S": "start",
                "R": "rstop",
                "Clk": "clk",
                "Q": "run",
                "Qn": "_runn",
            },
        },
        {
            "id": "doneff",
            "type": "SRFlipFlop",
            "ports": {
                "S": "carry",
                "R": "clrsig",
                "Clk": "clk",
                "Q": "donesig",
                "Qn": "_dn",
            },
        },
        {"id": "donel", "type": "LED", "label": "DONE", "ports": {"In": "donesig"}},
        {"id": "inkand", "type": "AND", "in": ["x", "run"], "out": "inkpix"},
        {
            "id": "seenff",
            "type": "SRFlipFlop",
            "ports": {
                "S": "inkpix",
                "R": "clrsig",
                "Clk": "clk",
                "Q": "seenink",
                "Qn": "_si",
            },
        },
        const("zero7", 0, 7),
        {
            "id": "segrom",
            "type": "ROM",
            "addr_bits": 4,
            "data_bits": 7,
            "contents": [
                0x3F,
                0x06,
                0x5B,
                0x4F,
                0x66,
                0x6D,
                0x7D,
                0x07,
                0x7F,
                0x6F,
                0,
                0,
                0,
                0,
                0,
                0,
            ],
            "ports": {"A": "digit", "D": "decoded"},
        },
        {
            "id": "segmux",
            "type": "Multiplexer",
            "select_bits": 1,
            "width": 7,
            "ports": {
                "Sel": "seenink",
                "In0": "zero7",
                "In1": "decoded",
                "Out": "seg7",
            },
        },
        {
            "id": "segsplit",
            "type": "Splitter",
            "width": 7,
            "ports": {
                "Combined": "seg7",
                "0": "segA",
                "1": "segB",
                "2": "segC",
                "3": "segD",
                "4": "segE",
                "5": "segF",
                "6": "segG",
            },
        },
        {
            "id": "disp",
            "type": "SevenSegment",
            "ports": {
                "A": "segA",
                "B": "segB",
                "C": "segC",
                "D": "segD",
                "E": "segE",
                "F": "segF",
                "G": "segG",
                "DP": "zero1",
            },
        },
        {
            "id": "split8",
            "type": "Splitter",
            "width": 8,
            "ports": {
                "Combined": "scan",
                "0": "sb0",
                "1": "sb1",
                "2": "sb2",
                "3": "sb3",
                "4": "sb4",
                "5": "sb5",
                "6": "sb6",
                "7": "sb7",
            },
        },
        {
            "id": "joinx",
            "type": "Splitter",
            "width": 4,
            "ports": {"Combined": "vx", "0": "sb0", "1": "sb1", "2": "sb2", "3": "sb3"},
        },
        {
            "id": "joiny",
            "type": "Splitter",
            "width": 4,
            "ports": {"Combined": "vy", "0": "sb4", "1": "sb5", "2": "sb6", "3": "sb7"},
        },
        {
            "id": "pixdisp",
            "type": "Multiplexer",
            "select_bits": 1,
            "width": 4,
            "ports": {"Sel": "x", "In0": "zero4", "In1": "fifteen4", "Out": "vdata"},
        },
        {
            "id": "vid",
            "type": "Video",
            "cols": 16,
            "rows": 16,
            "attrs": {"color": "Grayscale (4 bit)"},
            "ports": {
                "RST": "clrsig",
                "CLK": "clk",
                "WE": "one1",
                "X": "vx",
                "Y": "vy",
                "DATA": "vdata",
            },
        },
    ]


def wrap(comps, demo):
    if demo:
        io = {"in": [], "out": []}
        comment = "숫자 인식기 GUI 데모. IMG ROM에 이진 이미지(.mem) Load → RST → 256클럭 → HexDigit에 숫자. Video에 입력 표시."
    else:
        widths = {"clk": 1, "rst": 1, "digit": 4}
        for c in range(K):
            widths[f"score{c}"] = SCORE_W
        io = {
            "in": ["clk", "rst"],
            "out": [f"score{c}" for c in range(K)] + ["digit"],
            "widths": widths,
        }
        comment = "숫자 인식기 코어 (순차, 핀 I/O). 이미지 ROM 'IMG'에 loadRom 주입, rst 후 256클럭, score0~9·digit 읽기."
    return {
        "_comment": comment,
        "name": ("digit_demo" if demo else "digit_core"),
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
