"""C2 — 컬러 3×3 box blur conv 코어 (랜덤액세스, 라인버퍼 회피). 헤드리스 검증용 핀 I/O.

픽셀 p마다 이웃 9개(k=0..8)를 IMG ROM(24bit 컬러)에서 읽어 **채널별(R/G/B) 독립** 누적 → /9 = blur.
(패킹된 RGB를 그냥 더하면 채널 간 캐리가 번지므로 R<<16|G<<8|B를 쪼개 채널별로 평균.)
주소: ox=p低B, oy=p高B. (dx,dy)=koff ROM. nx=ox+dx, ny=oy+dy (B비트 wrap). naddr=ny<<B | nx.
커널 mux: blur=1 → box 오프셋, blur=0 → 0(항등 = 중앙픽셀 9번 합 /9 = 원본 컬러).
io: in=[clk,start,blur], out=[opix(24),ovalid,odone]. 이미지는 IMG ROM에 loadRom 주입. 실행: python gen_conv.py [N]

core_components(N, reset_net, runn_net)는 데모(gen_conv_demo.py)와 공유 — 동일 데이터패스를 헤드리스 핀/
GUI 버튼+Video 두 래퍼가 재사용. reset_net=카운터 Reset 넷(헤드리스="start" 펄스, 데모=버튼OR).
"""

import json
import os
import sys

HERE = os.path.dirname(__file__)
# EDGE 문턱값(C)은 코어 밖에서 "thrC"(16bit) 넷으로 주입 — 헤드리스=핀, GUI=기본값+Slider.
# (녹색 0~255 기준; 클수록 외곽선 적게. 테스트 오라클 EDGE_C와 일치하는 값을 핀에 넣어야 함.)


def const(cid, val, w):
    return {
        "id": cid,
        "type": "Constant",
        "value": val,
        "width": w,
        "ports": {"Out": cid},
    }


def dims(n):
    b = n.bit_length() - 1  # log2(N)
    addr = 2 * b
    shw = (addr - 1).bit_length()  # Shifter Sh 포트 폭 = ceil(log2(ADDR))
    return b, addr, shw


def koff_table(b):
    """k(0..8) → (dy<<B)|dx, dx/dy = B비트 2's-comp 오프셋 (3×3 박스)."""
    koff = []
    for k in range(9):
        dx, dy = (k % 3) - 1, (k // 3) - 1
        koff.append(((dy % (1 << b)) << b) | (dx % (1 << b)))
    return koff


def core_components(n, reset_net="start", runn_net="_rn", with_post=True):
    """검증된 conv 데이터패스(주소생성·커널mux·채널별 누적·나눗셈). blur/start/clk/IMG는 외부 구동.

    with_post=False면 POSTERIZE(post mux)를 빼고 opix=opix24 그대로 — POST 이전(C3) 버전 재현용.
    """
    b, addr, shw = dims(n)
    # 커널 선택: EDGE도 박스커널(주변평균)이 필요하므로 blur OR edge. with_post 아니면 그냥 blur.
    kgate = "blur_or_edge" if with_post else "blur"
    comps = [
        const("zero1", 0, 1),
        const("one1", 1, 1),
        const("zero4", 0, 4),
        const("c8", 8, 4),
        const("zero16", 0, 16),
        const("c9", 9, 16),
        const("sel0", 0, 1),  # 1bit: 2그룹 선택(ox/oy, dx/dy, 몫 저바이트)
        const("sel1", 1, 1),
        const("csel0", 0, 2),  # 2bit: 24bit를 8bit 3그룹(R/G/B)으로 선택
        const("csel1", 1, 2),
        const("csel2", 2, 2),
        const("shB", b, shw),
        const("cpmax", n * n - 1, addr),
        const("zaddr", 0, addr),  # identity 커널용 0 오프셋
        const("sh8", 8, 5),  # 재조합 시프트량 (24bit Sh 폭=5)
        const("sh16", 16, 5),
        # --- 제어: runff 원샷(S=start, R=odone) ---
        {
            "id": "runff",
            "type": "SRFlipFlop",
            "ports": {
                "S": "start",
                "R": "odone",
                "Clk": "clk",
                "Q": "run",
                "Qn": runn_net,
            },
        },
        {
            "id": "kcnt",
            "type": "Counter",
            "width": 4,
            "attrs": {"max": "8"},
            "ports": {
                "Clk": "clk",
                "Reset": reset_net,
                "En": "run",
                "UpDown": "one1",
                "Q": "k",
                "Carry": "kcarry",
            },
        },
        {
            "id": "pcnt",
            "type": "Counter",
            "width": addr,
            "ports": {
                "Clk": "clk",
                "Reset": reset_net,
                "En": "kcarry",
                "UpDown": "one1",
                "Q": "p",
            },
        },
        # --- 주소 생성 ---
        {
            "id": "oxs",
            "type": "BitSelector",
            "width": addr,
            "attrs": {"group": str(b)},
            "ports": {"In": "p", "Sel": "sel0", "Out": "ox"},
        },
        {
            "id": "oys",
            "type": "BitSelector",
            "width": addr,
            "attrs": {"group": str(b)},
            "ports": {"In": "p", "Sel": "sel1", "Out": "oy"},
        },
        {
            "id": "koffrom",
            "type": "ROM",
            "addr_bits": 4,
            "data_bits": addr,
            "contents": koff_table(b),
            "ports": {"A": "k", "D": "koffraw"},
        },
        {
            "id": "kmux",
            "type": "Multiplexer",
            "select_bits": 1,
            "width": addr,
            "ports": {"Sel": kgate, "In0": "zaddr", "In1": "koffraw", "Out": "koffd"},
        },
        {
            "id": "dxs",
            "type": "BitSelector",
            "width": addr,
            "attrs": {"group": str(b)},
            "ports": {"In": "koffd", "Sel": "sel0", "Out": "dx"},
        },
        {
            "id": "dys",
            "type": "BitSelector",
            "width": addr,
            "attrs": {"group": str(b)},
            "ports": {"In": "koffd", "Sel": "sel1", "Out": "dy"},
        },
        {
            "id": "nxadd",
            "type": "Adder",
            "width": b,
            "ports": {"A": "ox", "B": "dx", "Cin": "zero1", "S": "nx", "Cout": "_nxc"},
        },
        {
            "id": "nyadd",
            "type": "Adder",
            "width": b,
            "ports": {"A": "oy", "B": "dy", "Cin": "zero1", "S": "ny", "Cout": "_nyc"},
        },
        {
            "id": "nxext",
            "type": "BitExtender",
            "attrs": {"in_width": str(b), "out_width": str(addr), "type": "zero"},
            "ports": {"In": "nx", "Out": "nxe"},
        },
        {
            "id": "nyext",
            "type": "BitExtender",
            "attrs": {"in_width": str(b), "out_width": str(addr), "type": "zero"},
            "ports": {"In": "ny", "Out": "nye"},
        },
        {
            "id": "nysh",
            "type": "Shifter",
            "width": addr,
            "attrs": {"shift": "ll"},
            "ports": {"In": "nye", "Sh": "shB", "Out": "nyshf"},
        },
        {
            "id": "naddr",
            "type": "OR",
            "width": addr,
            "in": ["nxe", "nyshf"],
            "out": "naddr",
        },
        # naddr(이웃 주소) 출력 → neighbor(24bit 읽기값)는 외부 구동
        # (헤드리스=IMG ROM, 데모=프레임버퍼 RAM/ROM mux). 메모리 읽기를 코어 밖으로 뺌.
        {
            "id": "keq0",
            "type": "Comparator",
            "width": 4,
            "ports": {"A": "k", "B": "zero4", "EQ": "keq0", "GT": "_g0", "LT": "_l0"},
        },
        {
            "id": "keq8",
            "type": "Comparator",
            "width": 4,
            "ports": {"A": "k", "B": "c8", "EQ": "keq8", "GT": "_g8", "LT": "_l8"},
        },
    ]
    # --- 채널별 누적: neighbor(R<<16|G<<8|B)를 8bit 3개로 쪼개 각각 9개 합 ---
    for c, csel in [("R", "csel2"), ("G", "csel1"), ("B", "csel0")]:
        comps += [
            {
                "id": f"split{c}",
                "type": "BitSelector",
                "width": 24,
                "attrs": {"group": "8"},
                "ports": {"In": "neighbor", "Sel": csel, "Out": f"nb{c}"},
            },
            {
                "id": f"ext{c}",
                "type": "BitExtender",
                "attrs": {"in_width": "8", "out_width": "16", "type": "zero"},
                "ports": {"In": f"nb{c}", "Out": f"nb{c}16"},
            },
            {
                "id": f"accbase{c}",
                "type": "Multiplexer",
                "select_bits": 1,
                "width": 16,
                "ports": {
                    "Sel": "keq0",
                    "In0": f"accq{c}",
                    "In1": "zero16",
                    "Out": f"accbase{c}",
                },
            },
            {
                "id": f"accadd{c}",
                "type": "Adder",
                "width": 16,
                "ports": {
                    "A": f"accbase{c}",
                    "B": f"nb{c}16",
                    "Cin": "zero1",
                    "S": f"accsum{c}",
                    "Cout": f"_ac{c}",
                },
            },
            {
                "id": f"accr{c}",
                "type": "Register",
                "width": 16,
                "ports": {
                    "D": f"accsum{c}",
                    "Clk": "clk",
                    "En": "run",
                    "Reset": reset_net,
                    "Q": f"accq{c}",
                },
            },
            {
                "id": f"divq{c}",
                "type": "Divider",
                "width": 16,
                "ports": {
                    "A": f"accsum{c}",
                    "B": "c9",
                    "Upper": "zero16",
                    "Out": f"quot{c}",
                    "Rem": f"_rem{c}",
                },
            },
            {
                "id": f"opc{c}",
                "type": "BitSelector",
                "width": 16,
                "attrs": {"group": "8"},
                "ports": {"In": f"quot{c}", "Sel": "sel0", "Out": f"opix{c}"},
            },
        ]
    # --- 재조합: opixR<<16 | opixG<<8 | opixB → 24bit, k=8일 때 래치 ---
    comps += [
        {
            "id": "oextR",
            "type": "BitExtender",
            "attrs": {"in_width": "8", "out_width": "24", "type": "zero"},
            "ports": {"In": "opixR", "Out": "oeR"},
        },
        {
            "id": "oextG",
            "type": "BitExtender",
            "attrs": {"in_width": "8", "out_width": "24", "type": "zero"},
            "ports": {"In": "opixG", "Out": "oeG"},
        },
        {
            "id": "oextB",
            "type": "BitExtender",
            "attrs": {"in_width": "8", "out_width": "24", "type": "zero"},
            "ports": {"In": "opixB", "Out": "o24B"},
        },
        {
            "id": "oshR",
            "type": "Shifter",
            "width": 24,
            "attrs": {"shift": "ll"},
            "ports": {"In": "oeR", "Sh": "sh16", "Out": "o24R"},
        },
        {
            "id": "oshG",
            "type": "Shifter",
            "width": 24,
            "attrs": {"shift": "ll"},
            "ports": {"In": "oeG", "Sh": "sh8", "Out": "o24G"},
        },
        {
            "id": "rgbor",
            "type": "OR",
            "width": 24,
            "in": ["o24R", "o24G", "o24B"],
            "out": "opix24",
        },
    ]
    # --- POSTERIZE (with_post): post=1이면 채널별 상위3비트 마스크+복제(밝기보존) ---
    if with_post:
        comps += [
            const("postmask", 0xE0E0E0, 24),
            const("sh3", 3, 5),
            {
                "id": "postand",
                "type": "AND",
                "width": 24,
                "in": ["opix24", "postmask"],
                "out": "pmasked",
            },
            {
                "id": "postsh",
                "type": "Shifter",
                "width": 24,
                "attrs": {"shift": "lr"},
                "ports": {"In": "pmasked", "Sh": "sh3", "Out": "pmlow"},
            },
            {
                "id": "postor",
                "type": "OR",
                "width": 24,
                "in": ["pmasked", "pmlow"],
                "out": "posterized",
            },
            # postmux 대신 X-안전 AND/OR 선택: post를 24비트 sign-extend(1→0xFFFFFF, 0→0).
            # Mux는 Sel=X(전원켜짐)+입력다름→E(끈적, RST로 안 풀림); AND/OR는 Sel=X→X(풀림).
            # opix_final = post ? posterized : opix24.
            {
                "id": "post24",
                "type": "BitExtender",
                "attrs": {"in_width": "1", "out_width": "24", "type": "sign"},
                "ports": {"In": "post", "Out": "post24"},
            },
            {
                "id": "npost24",
                "type": "NOT",
                "width": 24,
                "in": ["post24"],
                "out": "npost24",
            },
            {
                "id": "selp",
                "type": "AND",
                "width": 24,
                "in": ["posterized", "post24"],
                "out": "selp",
            },
            {
                "id": "selo",
                "type": "AND",
                "width": 24,
                "in": ["opix24", "npost24"],
                "out": "selo",
            },
            {
                "id": "postsel",
                "type": "OR",
                "width": 24,
                "in": ["selp", "selo"],
                "out": "post_out",
            },
        ]
        # --- EDGE: 3×3 녹색 이웃의 (max−min) > C 이면 검은선, 아니면 유지(형태학적 그라디언트) ---
        # 점이 아니라 연결된 선. center=k=4 이웃 래치(출력색). opix_final = edge ? (edge?0:cen) : post_out.
        comps += [
            {
                "id": "blurore",
                "type": "OR",
                "in": ["blur", "edge"],
                "out": "blur_or_edge",
            },
            const("c4", 4, 4),
            {
                "id": "keq4",
                "type": "Comparator",
                "width": 4,
                "ports": {"A": "k", "B": "c4", "EQ": "keq4", "GT": "_g4", "LT": "_l4"},
            },
            {
                "id": "cenreg",
                "type": "Register",
                "width": 24,
                "ports": {
                    "D": "neighbor",
                    "Clk": "clk",
                    "En": "keq4",
                    "Reset": reset_net,
                    "Q": "cen24",
                },
            },
            # 9개 이웃 녹색(nbG)의 running min/max. k=0에 255/0으로 초기화, 매 k 갱신, k=8에 9개 전부 반영.
            const("zero8", 0, 8),
            const("c255", 255, 8),
            {
                "id": "minbase",
                "type": "Multiplexer",
                "select_bits": 1,
                "width": 8,
                "ports": {
                    "Sel": "keq0",
                    "In0": "minq",
                    "In1": "c255",
                    "Out": "minbase",
                },
            },
            {
                "id": "maxbase",
                "type": "Multiplexer",
                "select_bits": 1,
                "width": 8,
                "ports": {
                    "Sel": "keq0",
                    "In0": "maxq",
                    "In1": "zero8",
                    "Out": "maxbase",
                },
            },
            {
                "id": "mmMin",
                "type": "MinMax",
                "width": 8,
                "ports": {"A": "minbase", "B": "nbG", "Min": "minnext", "Max": "_mmx1"},
            },
            {
                "id": "mmMax",
                "type": "MinMax",
                "width": 8,
                "ports": {"A": "maxbase", "B": "nbG", "Min": "_mmn2", "Max": "maxnext"},
            },
            {
                "id": "minq",
                "type": "Register",
                "width": 8,
                "ports": {
                    "D": "minnext",
                    "Clk": "clk",
                    "En": "run",
                    "Reset": reset_net,
                    "Q": "minq",
                },
            },
            {
                "id": "maxq",
                "type": "Register",
                "width": 8,
                "ports": {
                    "D": "maxnext",
                    "Clk": "clk",
                    "En": "run",
                    "Reset": reset_net,
                    "Q": "maxq",
                },
            },
            # grad = max−min (≥0). edge = grad > C(=thrC, 16bit). grad 8bit → 16 확장 후 비교.
            {
                "id": "gradsub",
                "type": "Subtractor",
                "width": 8,
                "ports": {
                    "A": "maxnext",
                    "B": "minnext",
                    "Bin": "zero1",
                    "Out": "grad",
                    "Bout": "_gb",
                },
            },
            {
                "id": "gradext",
                "type": "BitExtender",
                "attrs": {"in_width": "8", "out_width": "16", "type": "zero"},
                "ports": {"In": "grad", "Out": "grad16"},
            },
            {
                "id": "isedge",
                "type": "Comparator",
                "width": 16,
                "ports": {
                    "A": "grad16",
                    "B": "thrC",
                    "GT": "isedge",
                    "EQ": "_ee",
                    "LT": "_le",
                },
            },
            # edge_result = isedge ? 0 : cen24  (cen24 AND ~isedge복제)
            {"id": "nise", "type": "NOT", "width": 1, "in": ["isedge"], "out": "nise"},
            {
                "id": "nise24",
                "type": "BitExtender",
                "attrs": {"in_width": "1", "out_width": "24", "type": "sign"},
                "ports": {"In": "nise", "Out": "nise24"},
            },
            {
                "id": "edgeres",
                "type": "AND",
                "width": 24,
                "in": ["cen24", "nise24"],
                "out": "edge_result",
            },
            # opix_final = edge ? edge_result : post_out  (X-안전 AND/OR)
            {
                "id": "edge24",
                "type": "BitExtender",
                "attrs": {"in_width": "1", "out_width": "24", "type": "sign"},
                "ports": {"In": "edge", "Out": "edge24"},
            },
            {"id": "nedge", "type": "NOT", "width": 1, "in": ["edge"], "out": "nedge"},
            {
                "id": "nedge24",
                "type": "BitExtender",
                "attrs": {"in_width": "1", "out_width": "24", "type": "sign"},
                "ports": {"In": "nedge", "Out": "nedge24"},
            },
            {
                "id": "esel",
                "type": "AND",
                "width": 24,
                "in": ["edge_result", "edge24"],
                "out": "esel",
            },
            {
                "id": "psel",
                "type": "AND",
                "width": 24,
                "in": ["post_out", "nedge24"],
                "out": "psel",
            },
            {
                "id": "edgesel",
                "type": "OR",
                "width": 24,
                "in": ["esel", "psel"],
                "out": "opix_final",
            },
        ]
    comps += [
        {
            "id": "opixr",
            "type": "Register",
            "width": 24,
            "ports": {
                "D": "opix_final" if with_post else "opix24",
                "Clk": "clk",
                "En": "keq8",
                "Reset": reset_net,
                "Q": "opix",
            },
        },
        {
            "id": "validff",
            "type": "DFF",
            "ports": {
                "D": "keq8",
                "Clk": "clk",
                "Reset": reset_net,
                "Q": "ovalid",
                "Qn": "_v",
            },
        },
        {
            "id": "peqmax",
            "type": "Comparator",
            "width": addr,
            "ports": {"A": "p", "B": "cpmax", "EQ": "peqmax", "GT": "_gp", "LT": "_lp"},
        },
        {"id": "odonea", "type": "AND", "in": ["peqmax", "keq8"], "out": "odone"},
    ]
    return comps


def run():
    """헤드리스: blur/start/clk 핀 구동, opix(24bit)/ovalid/odone 핀 읽기 (ConvTest 검증용)."""
    n = int(sys.argv[1]) if len(sys.argv) > 1 else 8
    b, addr, _ = dims(n)
    comps = core_components(n)
    # 헤드리스: neighbor를 IMG ROM에서 직접 읽음 (데모는 이 자리를 프레임버퍼로 대체).
    comps.append(
        {
            "id": "imgrom",
            "type": "ROM",
            "addr_bits": addr,
            "data_bits": 24,
            "label": "IMG",
            "ports": {"A": "naddr", "D": "neighbor"},
        }
    )
    io = {
        "in": ["clk", "start", "blur", "post", "edge", "thrC"],
        "out": ["opix", "ovalid", "odone"],
        "widths": {
            "clk": 1,
            "start": 1,
            "blur": 1,
            "post": 1,
            "edge": 1,
            "thrC": 16,
            "opix": 24,
            "ovalid": 1,
            "odone": 1,
        },
    }
    doc = {
        "_comment": f"color 3x3 box blur conv core (random-access, N={n}). IMG ROM(24bit) loadRom 주입.",
        "name": "conv_core",
        "main": "main",
        "circuits": [{"name": "main", "io": io, "components": comps}],
    }
    path = os.path.join(HERE, "conv_core.json")
    json.dump(doc, open(path, "w"), indent=2)
    print(f"wrote {path}  (N={n}, B={b}, ADDR={addr}, {len(comps)} comps)")


if __name__ == "__main__":
    run()
