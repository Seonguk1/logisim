"""C2/C3 데모 — 버튼으로 컬러 conv를 **누적** 적용해 Video에 표시. core_components(gen_conv) 재사용.

누적 토대 = 프레임버퍼. Video는 read 불가라, 현재 이미지를 RAM에 보관해야 "현재 상태에 누적"이 됨.
이웃연산(블러/엣지)은 같은 RAM을 읽으며 쓰면 망가지므로 **RAM 2개 핑퐁**: read=현재버퍼, write=반대버퍼,
스캔 끝(odone 상승에지)에 cur 토글로 교체. 원본은 IMG ROM에 두고, RST는 IMG→FB 적재(원본 복귀).
  RST  = load=1(IMG 읽기) + 항등커널 → 원본 컬러를 FB+Video에.
  BLUR = load=0(현재 FB 읽기) + box커널 → 현재 이미지의 3×3 블러를 반대 FB+Video에 (= 누적).
출력 픽셀 p마다 ovalid 1틱 → vp(쓰기포인터)로 write버퍼/Video에 24bit 기록. Reset=start(버튼OR).

실행: python gen_conv_demo.py [N]            → GUI(conv_demo.json, 기본 256)
      python gen_conv_demo.py [N] headless   → 핀 구동 헤드리스(conv_fb.json, FbTest 검증용)
"""

import json
import os
import sys

import gen_conv

HERE = os.path.dirname(__file__)
# GUI EDGE 기본 문턱값(C). 실제 thrC = EDGE_BASE + Slider(0~63, 6bit). Slider는 항상 0에서 시작하므로
# 기본값을 base로 주고, 오른쪽으로 끌수록 문턱↑=외곽선↓. morph 그라디언트 기준 C=48이 굵은 외곽선,
# 끌면 ~111까지 점점 가늘어짐(전 구간 변화 보임, 완전히 비진 않음). 실측 튜닝값.
EDGE_BASE = 48


def framebuffer_components(n, with_post=True):
    """프레임버퍼 핑퐁(RAM 2개) + 원본 ROM + 읽기/쓰기 mux. core에 neighbor 공급, vp 노출.

    cur=0 → A=읽기(naddr)/B=쓰기(vp), cur=1 → 반대. neighbor = load ? IMG[naddr] : 현재FB[naddr].
    cur은 odone 상승에지마다 토글(스캔 1회당 1번; odone이 끝에서 계속 1이라 에지검출 필요).

    EDGE 비파괴: with_post면 edge 스캔일 때 FB write·cur swap을 nedge(=NOT edge, core가 구동)로
    막아 버퍼를 직전(비-edge) 상태로 유지 — 화면(Video)만 갱신. 그래서 문턱값만 바꿔 EDGE 재적용
    가능하고, 이후 다른 버튼은 edge 안 입혀진 토대(블러/포스터화) 위에 누적됨. C3(with_post=False)는
    edge 넷이 없으므로 게이팅 안 함.
    """
    _, addr, _ = gen_conv.dims(n)
    swap_en = "cur_swap_en" if with_post else "odedgeD"
    fbawe_in = ["cur", "ovalid", "nedge"] if with_post else ["cur", "ovalid"]
    fbbwe_in = ["curn", "ovalid", "nedge"] if with_post else ["curn", "ovalid"]
    comps = [
        # 쓰기 포인터 vp (출력 픽셀 순서 = p). 버튼 누름(start)때 0.
        {
            "id": "vpcnt",
            "type": "Counter",
            "width": addr,
            "ports": {
                "Clk": "clk",
                "Reset": "start",
                "En": "ovalid",
                "UpDown": "one1",
                "Q": "vp",
            },
        },
        # cur 플래그: odone 상승에지에만 토글
        {
            "id": "odprev",
            "type": "DFF",
            "ports": {
                "D": "odone",
                "Clk": "clk",
                "Reset": "zero1",
                "Q": "odprev",
                "Qn": "_odp",
            },
        },
        {"id": "odpnot", "type": "NOT", "width": 1, "in": ["odprev"], "out": "odprevn"},
        {"id": "odedge", "type": "AND", "in": ["odone", "odprevn"], "out": "odedge"},
        # odone 상승(k=8)보다 마지막 픽셀 write(ovalid)가 1틱 뒤이므로, 토글을 1틱 늦춰
        # 마지막 write가 올바른 버퍼에 들어간 뒤 swap (안 그러면 FB[마지막]이 0으로 남음).
        {
            "id": "odedgd",
            "type": "DFF",
            "ports": {
                "D": "odedge",
                "Clk": "clk",
                "Reset": "zero1",
                "Q": "odedgeD",
                "Qn": "_oed",
            },
        },
        {"id": "curnot", "type": "NOT", "width": 1, "in": ["cur"], "out": "curn"},
        {
            "id": "curff",
            "type": "Register",
            "width": 1,
            "ports": {
                "D": "curn",
                "Clk": "clk",
                "En": swap_en,
                "Reset": "zero1",
                "Q": "cur",
            },
        },
        # 원본 ROM + 프레임버퍼 RAM 2개 (asyncread=조합읽기, 쓰기는 clk+W)
        {
            "id": "imgrom",
            "type": "ROM",
            "addr_bits": addr,
            "data_bits": 24,
            "label": "IMG",
            "ports": {"A": "naddr", "D": "imgpix"},
        },
        {
            "id": "fba",
            "type": "RAM",
            "addr_bits": addr,
            "data_bits": 24,
            "attrs": {"asyncread": "true"},
            "ports": {
                "A": "fbaA",
                "Din": "opix",
                "Dout": "fbaOut",
                "W": "fbaW",
                "Clk": "clk",
            },
        },
        {
            "id": "fbb",
            "type": "RAM",
            "addr_bits": addr,
            "data_bits": 24,
            "attrs": {"asyncread": "true"},
            "ports": {
                "A": "fbbA",
                "Din": "opix",
                "Dout": "fbbOut",
                "W": "fbbW",
                "Clk": "clk",
            },
        },
        # 주소/WE/읽기 mux (cur로 read·write 버퍼 결정)
        {
            "id": "fbaAmux",
            "type": "Multiplexer",
            "select_bits": 1,
            "width": addr,
            "ports": {"Sel": "cur", "In0": "naddr", "In1": "vp", "Out": "fbaA"},
        },
        {
            "id": "fbbAmux",
            "type": "Multiplexer",
            "select_bits": 1,
            "width": addr,
            "ports": {"Sel": "cur", "In0": "vp", "In1": "naddr", "Out": "fbbA"},
        },
        {"id": "fbaWe", "type": "AND", "in": fbawe_in, "out": "fbaW"},
        {"id": "fbbWe", "type": "AND", "in": fbbwe_in, "out": "fbbW"},
        {
            "id": "curmux",
            "type": "Multiplexer",
            "select_bits": 1,
            "width": 24,
            "ports": {"Sel": "cur", "In0": "fbaOut", "In1": "fbbOut", "Out": "curfb"},
        },
        {
            "id": "nbmux",
            "type": "Multiplexer",
            "select_bits": 1,
            "width": 24,
            "ports": {
                "Sel": "load",
                "In0": "curfb",
                "In1": "imgpix",
                "Out": "neighbor",
            },
        },
    ]
    if with_post:
        # cur swap 게이팅: edge면 odedgeD를 막아 버퍼 교체 안 함(직전 상태 유지).
        comps.append(
            {
                "id": "curswapen",
                "type": "AND",
                "in": ["odedgeD", "nedge"],
                "out": "cur_swap_en",
            }
        )
    return comps


def latch_control(with_post=True):
    """rst/blurb/postb(버튼 또는 핀) → start(OR) + load/blur/post 모드래치(자기 set, 나머지 reset).

    GUI(버튼)와 guictrl 헤드리스 테스트가 공유 — RST 무반응 같은 제어 버그를 헤드리스로 격리하려고 분리.
    with_post=False면 POST 빼고 2버튼(RST/BLUR)만 — POST 이전(C3) 버전 재현용.
    """
    if not with_post:
        return [
            {"id": "startor", "type": "OR", "in": ["rst", "blurb"], "out": "start"},
            {
                "id": "rstff",
                "type": "SRFlipFlop",
                "ports": {
                    "S": "rst",
                    "R": "blurb",
                    "Clk": "clk",
                    "Q": "load",
                    "Qn": "_lo",
                },
            },
            {
                "id": "blurff",
                "type": "SRFlipFlop",
                "ports": {
                    "S": "blurb",
                    "R": "rst",
                    "Clk": "clk",
                    "Q": "blur",
                    "Qn": "_bo",
                },
            },
        ]
    return [
        {
            "id": "startor",
            "type": "OR",
            "in": ["rst", "blurb", "postb", "edgeb"],
            "out": "start",
        },
        # 각 모드 래치 R = 나머지 세 버튼 OR (한 번에 한 모드만 set)
        {"id": "orR", "type": "OR", "in": ["blurb", "postb", "edgeb"], "out": "rst_r"},
        {"id": "orB", "type": "OR", "in": ["rst", "postb", "edgeb"], "out": "blur_r"},
        {"id": "orP", "type": "OR", "in": ["rst", "blurb", "edgeb"], "out": "post_r"},
        {"id": "orE", "type": "OR", "in": ["rst", "blurb", "postb"], "out": "edge_r"},
        {
            "id": "rstff",
            "type": "SRFlipFlop",
            "ports": {"S": "rst", "R": "rst_r", "Clk": "clk", "Q": "load", "Qn": "_lo"},
        },
        {
            "id": "blurff",
            "type": "SRFlipFlop",
            "ports": {
                "S": "blurb",
                "R": "blur_r",
                "Clk": "clk",
                "Q": "blur",
                "Qn": "_bo",
            },
        },
        {
            "id": "postff",
            "type": "SRFlipFlop",
            "ports": {
                "S": "postb",
                "R": "post_r",
                "Clk": "clk",
                "Q": "post",
                "Qn": "_po",
            },
        },
        {
            "id": "edgeff",
            "type": "SRFlipFlop",
            "ports": {
                "S": "edgeb",
                "R": "edge_r",
                "Clk": "clk",
                "Q": "edge",
                "Qn": "_eo",
            },
        },
    ]


def gui_wrapper(n, with_post=True):
    """버튼(RST/BLUR[/POST]) + 모드래치(latch_control) + Video(opix mirror). with_post=False=C3 2버튼."""
    b, addr, _ = gen_conv.dims(n)
    ctrl = [
        {"id": "clk0", "type": "Clock", "ports": {"Out": "clk"}},
        {"id": "rstbtn", "type": "Button", "label": "RST", "ports": {"Out": "rst"}},
        {"id": "blurbtn", "type": "Button", "label": "BLUR", "ports": {"Out": "blurb"}},
    ]
    if with_post:
        ctrl.append(
            {
                "id": "postbtn",
                "type": "Button",
                "label": "POST",
                "ports": {"Out": "postb"},
            }
        )
        ctrl.append(
            {
                "id": "edgebtn",
                "type": "Button",
                "label": "EDGE",
                "ports": {"Out": "edgeb"},
            }
        )
        # EDGE 문턱값 조절: Slider(0~63, 6bit) + 기본값 EDGE_BASE → thrC(16bit). 끌수록 외곽선↓.
        ctrl.append(
            {
                "id": "thrsld",
                "type": "Slider",
                "label": "EDGE 임계값",
                "attrs": {"width": "6"},
                "ports": {"Out": "thr6"},
            }
        )
        ctrl.append(
            {
                "id": "thrext",
                "type": "BitExtender",
                "attrs": {"in_width": "6", "out_width": "16", "type": "zero"},
                "ports": {"In": "thr6", "Out": "thr16"},
            }
        )
        ctrl.append(gen_conv.const("thrbase", EDGE_BASE, 16))
        ctrl.append(
            {
                "id": "thradd",
                "type": "Adder",
                "width": 16,
                "ports": {
                    "A": "thr16",
                    "B": "thrbase",
                    "Cin": "zero1",
                    "S": "thrC",
                    "Cout": "_thc",
                },
            }
        )
    return (
        ctrl
        + latch_control(with_post)
        + [
            {
                "id": "vpx",
                "type": "BitSelector",
                "width": addr,
                "attrs": {"group": str(b)},
                "ports": {"In": "vp", "Sel": "sel0", "Out": "vx"},
            },
            {
                "id": "vpy",
                "type": "BitSelector",
                "width": addr,
                "attrs": {"group": str(b)},
                "ports": {"In": "vp", "Sel": "sel1", "Out": "vy"},
            },
            {
                "id": "vid",
                "type": "Video",
                "cols": n,
                "rows": n,
                "attrs": {"color": "888 RGB (24 bit)"},
                "ports": {
                    "RST": "rst",
                    "CLK": "clk",
                    "WE": "ovalid",
                    "X": "vx",
                    "Y": "vy",
                    "DATA": "opix",
                },
            },
        ]
    )


def run():
    # 1. 모드/크기 파싱 (headless=핀 직접, guictrl=버튼래치 헤드리스, gui=버튼+Video)
    args = sys.argv[1:]
    nopost = "nopost" in args  # POST 이전(C3) 버전 재현: posterize·POST버튼 빼고 2버튼
    mode = (
        "guictrl"
        if "guictrl" in args
        else ("headless" if "headless" in args else "gui")
    )
    if nopost:
        mode = "gui"
    with_post = not nopost
    nums = [a for a in args if a.isdigit()]
    n = int(nums[0]) if nums else (256 if mode == "gui" else 8)
    comps = gen_conv.core_components(n, with_post=with_post) + framebuffer_components(
        n, with_post=with_post
    )
    # 2. 모드별 조립
    if mode == "headless":
        io = {
            "in": ["clk", "start", "blur", "load", "post", "edge", "thrC"],
            "out": ["opix", "ovalid", "odone"],
            "widths": {
                "clk": 1,
                "start": 1,
                "blur": 1,
                "load": 1,
                "post": 1,
                "edge": 1,
                "thrC": 16,
                "opix": 24,
                "ovalid": 1,
                "odone": 1,
            },
        }
        name, path = "conv_fb", os.path.join(HERE, "conv_fb.json")
    elif mode == "guictrl":
        # GUI 제어경로(latch_control)를 핀으로 구동 — rst/blurb/postb/edgeb는 버튼 대신 핀.
        comps += latch_control()
        io = {
            "in": ["clk", "rst", "blurb", "postb", "edgeb", "thrC"],
            "out": ["opix", "ovalid", "odone"],
            "widths": {
                "clk": 1,
                "rst": 1,
                "blurb": 1,
                "postb": 1,
                "edgeb": 1,
                "thrC": 16,
                "opix": 24,
                "ovalid": 1,
                "odone": 1,
            },
        }
        name, path = "conv_gui", os.path.join(HERE, "conv_gui.json")
    else:
        # layout 힌트 안 씀 — 격자배치가 자동배치 상수와 같은 좌표에 겹쳐 출력포트 단락(드라이버충돌)→
        # 제어 멈춤이 됐었음(빌드는 물리겹침 미검출). 전부 자동(토폴로지) 배치로 겹침 회피.
        comps += gui_wrapper(n, with_post=with_post)
        io = {"in": [], "out": []}
        name = "conv_c3" if nopost else "conv_demo"
        path = os.path.join(HERE, name + ".json")
    # 3. 출력
    doc = {
        "_comment": f"color conv 누적 데모(N={n}, {mode}). 프레임버퍼 핑퐁.",
        "name": name,
        "main": "main",
        "circuits": [{"name": "main", "io": io, "components": comps}],
    }
    json.dump(doc, open(path, "w"), indent=2)
    print(f"wrote {path}  (N={n}, {len(comps)} comps, ~{n * n * 9} ticks/scan)")


if __name__ == "__main__":
    run()
