"""Hough rho_datapath 레퍼런스 + 회로 생성기 (Stage D / D1).

테스트-우선 오라클: 회로가 할 비트정확 정수연산을 numpy로 먼저 고정한다.
  rho_scaled = ex*cos_q[θ] + ey*sin_q[θ]   (signed 곱+합)
  rho_pix    = rho_scaled >> K              (산술 우시프트 = floor)
  rho_idx    = rho_pix + offset             (비음수 주소화)
또한 trig_lut(PLA, θ→cos_q‖sin_q) 테이블과 rho_datapath.json을 생성한다.
회로 구조는 검증된 rgb_to_gray_kernel 패턴(Multiplier Out+Cout → Splitter 2W product)을 그대로 따른다.

사용:
  python hough_ref.py                 # 개발 스펙(128/180/K8) → rho_datapath.json + 기대 테이블
  python hough_ref.py --R 256         # 시연 스펙
  python hough_ref.py --emit-only     # JSON 안 쓰고 기대 테이블만
"""

import argparse
import json
import math
import sys

DEV_SPEC = dict(R=128, N_THETA=180, K=8)
OUT_DEFAULT = "rho_datapath.json"


def run(args):
    # 1. 스펙에서 파생 상수 계산 (LUT 비트, 기하, 버스폭)
    c = derive_constants(args.R, args.theta, args.k)
    # 2. cos/sin 정수 LUT + PLA 테이블 문자열
    cos_q, sin_q = build_trig_lut(c)
    pla_table = pla_table_str(cos_q, sin_q, c)
    # 2b. (D2) 누적 오라클 모드 — RAM RMW 검증용 기대 셀값만 출력하고 종료
    if args.acc:
        print_acc_oracle(args.acc, args.passes, cos_q, sin_q, c)
        return
    # 2c. (D3) 통합 투표 회로 생성 + 엣지셋 누적 오라클
    if args.edges:
        edges = parse_edges(args.edges)
        if args.emit_d3:
            write_d3_circuit(args.emit_d3, edges, args.img, pla_table, c)
            print(
                f"[생성] {args.emit_d3} ({args.img}×{args.img} edge_ROM, edges={edges})"
            )
        print_d3_oracle(edges, args.img, cos_q, sin_q, c)
        return
    # 2d. (D4b) vote→scan→argmax 통합 검출 회로 생성 + 오라클
    if args.detect:
        edges = parse_edges(args.detect)
        if args.emit_d4:
            ora = d4_detect_oracle(edges, cos_q, sin_q, c)
            write_d4_detect_circuit(args.emit_d4, edges, args.img, ora, pla_table, c)
            print(f"[생성] {args.emit_d4} ({args.img}×{args.img}, edges={edges})")
        print_d4_detect_oracle(edges, args.img, cos_q, sin_q, c)
        return
    # 2e. (PHASE1) 실이미지→sobel→edge_RAM 쓰기루프 회로 생성 + 엣지 오라클
    if args.phase1:
        img = make_phase1_image()
        if args.emit_p1:
            write_phase1_circuit(args.emit_p1, img, P1_T)
            print(f"[생성] {args.emit_p1} (PHASE1 {P1_W}×{P1_W})")
        print_phase1_oracle(img, P1_T)
        return
    # 2f. (STEP A) EDGE→VOTE 통합 회로 + 오라클
    if args.edgevote:
        img = make_phase1_image()
        if args.emit_ev:
            write_edge_vote_circuit(args.emit_ev, img, P1_T, pla_table, c)
            print(f"[생성] {args.emit_ev}")
        print_edge_vote_oracle(img, P1_T, cos_q, sin_q, c)
        return
    # 2g. (전체) 5페이즈 image→Hough 검출 단일 회로 + 오라클 (R=W=imgw)
    if args.full:
        img, c, cos_q, sin_q, pla_table = derive_for_image(
            args.imgw, args.theta, args.k, args.lines
        )
        ora = d4_detect_oracle(phase1_edge_pixels(img, P1_T), cos_q, sin_q, c)
        if args.emit_full:
            write_full_hough_circuit(
                args.emit_full, img, P1_T, ora, pla_table, c, not args.mem
            )
            print(f"[생성] {args.emit_full}")
        print_full_oracle(img, P1_T, cos_q, sin_q, c)
        return
    # 2h. (D5/D) 검출 코어 + dual Video 시각화 단일 회로 + 오라클 (R=W=imgw, --mem면 ROM 비움)
    if args.viz:
        img, c, cos_q, sin_q, pla_table = derive_for_image(
            args.imgw, args.theta, args.k, args.lines
        )
        ora = d4_detect_oracle(phase1_edge_pixels(img, P1_T), cos_q, sin_q, c)
        if args.emit_viz:
            write_full_hough_viz_circuit(
                args.emit_viz, img, P1_T, ora, pla_table, c, not args.mem
            )
            print(f"[생성] {args.emit_viz}")
        print_full_oracle(img, P1_T, cos_q, sin_q, c)
        return
    # 2i. (E) 시연용 .mem 이미지만 생성 (회로 ROM에 Load Image로 주입). 기본 합성 다중직선.
    if args.emit_mem:
        img, c, cos_q, sin_q, pla_table = derive_for_image(
            args.imgw, args.theta, args.k, lines=not args.edge_img
        )
        write_mem_image(args.emit_mem, img)
        print(f"[생성] {args.emit_mem} ({args.imgw}×{args.imgw} .mem)")
        print_full_oracle(img, P1_T, cos_q, sin_q, c)
        return
    # 3. 기대값 테스트 벡터 (오라클) 생성·출력
    vectors = test_vectors(cos_q, sin_q, c)
    print_summary(c, cos_q, sin_q)
    print_vectors(vectors, c)
    # 4. rho_datapath.json 생성 (요청 시)
    if not args.emit_only:
        write_circuit(args.out, pla_table, c, args.debug)
        print(
            f"\n[생성] {args.out}  (PLA {c['N_THETA']}행, W_mult={c['lut_bits']}, product/adder width={c['pw']})"
        )


def derive_constants(R, n_theta, k):
    scale = 1 << k
    xy_bits = (R - 1).bit_length()  # 좌표 비트 (127→7, 255→8)
    theta_bits = (n_theta - 1).bit_length()  # 180→8
    lut_bits = k + 2  # cos_q∈[-scale,scale] signed → K+2 비트
    pw = 2 * lut_bits  # Multiplier Out+Cout 결합 = 2W product
    # rho 기하: 코너 전수로 범위/offset/빈수
    cq = [
        round(math.cos(math.radians(t * 180.0 / n_theta)) * scale)
        for t in range(n_theta)
    ]
    sq = [
        round(math.sin(math.radians(t * 180.0 / n_theta)) * scale)
        for t in range(n_theta)
    ]
    rhos = [
        (cx * cq[t] + cy * sq[t]) >> k
        for t in range(n_theta)
        for cx in (0, R - 1)
        for cy in (0, R - 1)
    ]
    rmin, rmax = min(rhos), max(rhos)
    offset = -rmin
    n_rho = rmax - rmin + 1
    rho_bits = (n_rho - 1).bit_length()
    return dict(
        R=R,
        N_THETA=n_theta,
        K=k,
        scale=scale,
        xy_bits=xy_bits,
        theta_bits=theta_bits,
        lut_bits=lut_bits,
        pw=pw,
        offset=offset,
        n_rho=n_rho,
        rho_bits=rho_bits,
        rmin=rmin,
        rmax=rmax,
    )


def build_trig_lut(c):
    cos_q = [
        round(math.cos(math.radians(t * 180.0 / c["N_THETA"])) * c["scale"])
        for t in range(c["N_THETA"])
    ]
    sin_q = [
        round(math.sin(math.radians(t * 180.0 / c["N_THETA"])) * c["scale"])
        for t in range(c["N_THETA"])
    ]
    return cos_q, sin_q


def pla_table_str(cos_q, sin_q, c):
    # trig_pack = (cos_q & mask) << lut_bits | (sin_q & mask)  — hi=cos, lo=sin. MSB first.
    mask = (1 << c["lut_bits"]) - 1
    rows = []
    for t in range(c["N_THETA"]):
        pack = ((cos_q[t] & mask) << c["lut_bits"]) | (sin_q[t] & mask)
        in_pat = format(t, f"0{c['theta_bits']}b")
        out_pat = format(pack, f"0{c['pw']}b")
        rows.append(f"{in_pat} {out_pat}")
    return "\n".join(rows)


def derive_for_image(w, theta, k, lines=False):
    # full/viz용: 이미지 크기 w로 R=w 상수·LUT·PLA·이미지 일괄 유도 (좌표계=이미지크기 일치).
    # lines=True면 합성 다중직선(시연용), 아니면 단일 수직엣지(테스트용).
    c = derive_constants(w, theta, k)
    cos_q, sin_q = build_trig_lut(c)
    img = make_lines_image(w) if lines else make_phase1_image(w)
    return img, c, cos_q, sin_q, pla_table_str(cos_q, sin_q, c)


def rho_idx_ref(ex, ey, t, cos_q, sin_q, c):
    rho_scaled = ex * cos_q[t] + ey * sin_q[t]  # signed 곱+합
    rho_pix = rho_scaled >> c["K"]  # 산술 floor
    rho_idx = (rho_pix + c["offset"]) & ((1 << c["rho_bits"]) - 1)
    return rho_scaled, rho_pix, rho_idx


def test_vectors(cos_q, sin_q, c):
    R = c["R"]
    coords = [
        (0, 0),
        (R - 1, 0),
        (0, R - 1),
        (R - 1, R - 1),
        ((R - 1) // 2, (R - 1) // 2),
        (R // 4, 3 * R // 4),
    ]
    thetas = [
        0,
        c["N_THETA"] // 4,
        c["N_THETA"] // 2,
        3 * c["N_THETA"] // 4,
        c["N_THETA"] - 1,
    ]
    out = []
    for ex, ey in coords:
        for t in thetas:
            rs, rp, ri = rho_idx_ref(ex, ey, t, cos_q, sin_q, c)
            out.append((ex, ey, t, cos_q[t], sin_q[t], rs, rp, ri))
    return out


def acc_flat_addr(rho_idx, theta, c):
    # 누적 RAM 평탄주소: theta(상위) ‖ rho_idx(하위 pw//2비트). 회로 acc_addr_pack과 동일.
    return (theta << (c["pw"] // 2)) | rho_idx


def acc_oracle(ex, ey, cos_q, sin_q, c):
    # 단일 픽셀 투표: 각 theta가 (rho_idx(θ), θ) distinct 셀에 1표. 1패스면 모두 +1.
    rows = []
    for t in range(c["N_THETA"]):
        _, _, ri = rho_idx_ref(ex, ey, t, cos_q, sin_q, c)
        rows.append((t, ri, acc_flat_addr(ri, t, c)))
    return rows


def print_acc_oracle(spec, passes, cos_q, sin_q, c):
    ex, ey = (int(v) for v in spec.split(","))
    rows = acc_oracle(ex, ey, cos_q, sin_q, c)
    sample = [
        0,
        c["N_THETA"] // 4,
        c["N_THETA"] // 2,
        3 * c["N_THETA"] // 4,
        c["N_THETA"] - 1,
    ]
    print(f"=== D2 누적 오라클 — 픽셀 ({ex},{ey}), passes={passes} ===")
    print(
        f"  단일 픽셀은 θ마다 distinct 셀 → {passes}회 투표 후 각 셀 = {passes} (RMW 누적 검증)"
    )
    print(f"{'theta':>6} {'rho_idx':>8} {'flat_addr':>10} {'expect':>7}")
    for t in sample:
        print(f"{rows[t][0]:>6} {rows[t][1]:>8} {rows[t][2]:>10} {passes:>7}")
    arr = ", ".join(f"{{{rows[t][0]},{passes}}}" for t in sample)
    print(f"\n// Java (theta, expected_count) for pixel ({ex},{ey}): {{{arr}}}")


def parse_edges(spec):
    return [tuple(int(v) for v in p.split(",")) for p in spec.split(";")]


def edge_rom_contents(edges, img_dim):
    rom = [0] * (img_dim * img_dim)
    for x, y in edges:
        rom[y * img_dim + x] = 1
    return rom


def acc_oracle_edges(edges, cos_q, sin_q, c):
    # 엣지 픽셀들을 전 θ 투표 → 누적공간 {flat_addr: count}.
    acc = {}
    for x, y in edges:
        for t in range(c["N_THETA"]):
            _, _, ri = rho_idx_ref(x, y, t, cos_q, sin_q, c)
            fa = acc_flat_addr(ri, t, c)
            acc[fa] = acc.get(fa, 0) + 1
    return acc


def d3_readback_targets(edges, acc, cos_q, sin_q, c):
    # 테스트가 readback할 (flat_addr, expected) — peak / θ=0 한 셀 / 빈 셀.
    peak_fa = max(acc, key=acc.get)
    x0, y0 = edges[0]
    _, _, ri0 = rho_idx_ref(x0, y0, 0, cos_q, sin_q, c)  # θ=0 → ρ=x0
    th0_fa = acc_flat_addr(ri0, 0, c)
    empty_fa = next(fa for fa in range(1 << c["pw"]) if fa not in acc)  # 미투표 셀
    return [(peak_fa, acc[peak_fa]), (th0_fa, acc[th0_fa]), (empty_fa, 0)]


def write_d3_circuit(path, edges, img_dim, pla_table, c):
    with open(path, "w", encoding="utf-8") as f:
        json.dump(
            build_d3_circuit(edges, img_dim, pla_table, c),
            f,
            ensure_ascii=False,
            indent=2,
        )


def build_d3_circuit(edges, img_dim, pla_table, c):
    img_bits = (img_dim * img_dim - 1).bit_length()
    xyb = (img_dim - 1).bit_length()
    pw, th, xy, half = c["pw"], c["theta_bits"], c["xy_bits"], c["pw"] // 2
    comps = [
        {
            "id": "high",
            "type": "Constant",
            "value": 1,
            "width": 1,
            "ports": {"Out": "high"},
        },
        {
            "id": "one8",
            "type": "Constant",
            "value": 1,
            "width": 8,
            "ports": {"Out": "one8"},
        },
        {
            "id": "low1",
            "type": "Constant",
            "value": 0,
            "width": 1,
            "ports": {"Out": "low1"},
        },
        {
            "id": "edge_rom",
            "type": "ROM",
            "addr_bits": img_bits,
            "data_bits": 1,
            "contents": edge_rom_contents(edges, img_dim),
            "ports": {"A": "pix", "D": "is_edge"},
        },
        {
            "id": "pixcnt",
            "type": "Counter",
            "width": img_bits,
            "attrs": {"max": str(img_dim * img_dim - 1)},
            "label": "PixCnt",
            "ports": {
                "Clk": "tick",
                "Reset": "rst",
                "En": "pix_adv",
                "UpDown": "high",
                "Q": "pix",
                "Carry": "_pw",
            },
        },
        {
            "id": "thcnt",
            "type": "Counter",
            "width": th,
            "attrs": {"max": str(c["N_THETA"] - 1)},
            "label": "ThCnt",
            "ports": {
                "Clk": "tick",
                "Reset": "th_reset",
                "En": "acc_w",
                "UpDown": "high",
                "Q": "theta",
                "Carry": "th_carry",
            },
        },
        {"id": "n_edge", "type": "NOT", "in": ["is_edge"], "out": "not_edge"},
        {
            "id": "th_reset",
            "type": "OR",
            "inputs": 2,
            "in": ["rst", "not_edge"],
            "out": "th_reset",
        },
        {
            "id": "acc_w",
            "type": "AND",
            "inputs": 2,
            "in": ["run", "is_edge"],
            "out": "acc_w",
        },
        {
            "id": "e_and_c",
            "type": "AND",
            "inputs": 2,
            "in": ["is_edge", "th_carry"],
            "out": "edge_carry",
        },
        {
            "id": "padv_pre",
            "type": "OR",
            "inputs": 2,
            "in": ["not_edge", "edge_carry"],
            "out": "pix_adv_pre",
        },
        {
            "id": "padv",
            "type": "AND",
            "inputs": 2,
            "in": ["run", "pix_adv_pre"],
            "out": "pix_adv",
        },
        {
            "id": "sp_pix",
            "type": "Splitter",
            "width": img_bits,
            "ports": {"Combined": "pix", "0": "x_img", "1": "y_img"},
        },
        {
            "id": "ext_ex",
            "type": "BitExtender",
            "attrs": {"in_width": str(xyb), "out_width": str(xy), "type": "zero"},
            "ports": {"In": "x_img", "Out": "ex7"},
        },
        {
            "id": "ext_ey",
            "type": "BitExtender",
            "attrs": {"in_width": str(xyb), "out_width": str(xy), "type": "zero"},
            "ports": {"In": "y_img", "Out": "ey7"},
        },
        {
            "id": "rho",
            "type": "SUBCIRCUIT",
            "of": "rho_datapath",
            "ports": {"ex": "ex7", "ey": "ey7", "theta": "theta", "rho_idx": "rho_idx"},
        },
        {
            "id": "ext_th",
            "type": "BitExtender",
            "attrs": {"in_width": str(th), "out_width": str(half), "type": "zero"},
            "ports": {"In": "theta", "Out": "theta_hi"},
        },
        {
            "id": "sp_addr",
            "type": "Splitter",
            "width": pw,
            "ports": {"Combined": "voted_addr", "0": "rho_idx", "1": "theta_hi"},
        },
        {
            "id": "addr_mux",
            "type": "Multiplexer",
            "select_bits": 1,
            "width": pw,
            "ports": {
                "Sel": "rb",
                "In0": "voted_addr",
                "In1": "rb_addr",
                "Out": "acc_addr",
            },
        },
        {
            "id": "acc_inc",
            "type": "Adder",
            "width": 8,
            "ports": {"A": "dout", "B": "one8", "S": "din", "Cin": "low1"},
        },
        {
            "id": "acc_ram",
            "type": "RAM",
            "addr_bits": pw,
            "data_bits": 8,
            "attrs": {"asyncread": "true"},
            "ports": {
                "A": "acc_addr",
                "Din": "din",
                "Dout": "dout",
                "W": "acc_w",
                "Clk": "tick",
            },
        },
    ]
    return {
        "name": "d3_vote",
        "main": "main",
        "imports": ["./rho_datapath.json"],
        "_comment": (
            f"Stage D / D3b — 제어(D3a)+투표(D1 rho_datapath+D2 acc_RAM 1틱 RMW) 통합. {img_dim}×{img_dim} edge_ROM "
            f"스캔 → 엣지면 180θ 투표(acc_addr=(θ<<{half})|rho_idx, addr_mux로 voting/readback 전환). run=1,rb=0로 "
            f"한 패스 투표 → run=0,rb=1로 rb_addr 직접 주소해 dout 읽어 누적공간 검증. hough_ref.py --edges 생성. "
            f"기대값 SSOT는 같은 스크립트 acc_oracle_edges. D3bVoteTest가 numpy Hough와 대조."
        ),
        "circuits": [
            {
                "name": "main",
                "io": {
                    "in": ["tick", "rst", "run", "rb", "rb_addr"],
                    "out": ["pix", "theta", "dout"],
                    "widths": {
                        "tick": 1,
                        "rst": 1,
                        "run": 1,
                        "rb": 1,
                        "rb_addr": pw,
                        "pix": img_bits,
                        "theta": th,
                        "dout": 8,
                    },
                },
                "components": comps,
            }
        ],
    }


def print_d3_oracle(edges, img_dim, cos_q, sin_q, c):
    acc = acc_oracle_edges(edges, cos_q, sin_q, c)
    targets = d3_readback_targets(edges, acc, cos_q, sin_q, c)
    total_ticks = sum(
        c["N_THETA"] if (x, y) in edges else 1
        for y in range(img_dim)
        for x in range(img_dim)
    )
    print(f"=== D3b 누적 오라클 — edges={edges}, {img_dim}×{img_dim} ===")
    print(
        f"  투표 틱수(한 패스)={total_ticks}, 누적 셀 수={len(acc)}, peak={max(acc.values())}"
    )
    print(f"{'flat_addr':>10} {'expect':>7}  (peak / θ=0 / empty)")
    for fa, cnt in targets:
        print(f"{fa:>10} {cnt:>7}")
    arr = ", ".join(f"{{{fa},{cnt}}}" for (fa, cnt) in targets)
    print(f"\n// Java: int TOTAL_TICKS={total_ticks}; int[][] RB={{{arr}}};")


def d4_detect_oracle(edges, cos_q, sin_q, c):
    # 투표 누적공간 + 회로와 동일한 스캔(θ 외부, ρ 내부 RHO_MIN..MAX) + running-max(strict>, init 0).
    half = c["pw"] // 2
    acc = acc_oracle_edges(edges, cos_q, sin_q, c)
    rhos = [fa & ((1 << half) - 1) for fa in acc]
    rho_min, rho_max = min(rhos), max(rhos)
    span = rho_max - rho_min + 1
    best_val, best_addr = 0, 0
    for th in range(c["N_THETA"]):
        for rho in range(rho_min, rho_max + 1):
            val = acc.get(acc_flat_addr(rho, th, c), 0)
            if val > best_val:
                best_val, best_addr = val, acc_flat_addr(rho, th, c)
    return dict(
        rho_min=rho_min,
        rho_max=rho_max,
        span=span,
        det_theta=best_addr >> half,
        det_rho=best_addr & ((1 << half) - 1),
        max_val=best_val,
        scan_ticks=c["N_THETA"] * span,
    )


def write_d4_detect_circuit(path, edges, img_dim, ora, pla_table, c):
    with open(path, "w", encoding="utf-8") as f:
        json.dump(
            build_d4_detect_circuit(edges, img_dim, ora, pla_table, c),
            f,
            ensure_ascii=False,
            indent=2,
        )


def build_d4_detect_circuit(edges, img_dim, ora, pla_table, c):
    img_bits = (img_dim * img_dim - 1).bit_length()
    xyb = (img_dim - 1).bit_length()
    pw, th, xy, half = c["pw"], c["theta_bits"], c["xy_bits"], c["pw"] // 2
    comps = [
        {
            "id": "high",
            "type": "Constant",
            "value": 1,
            "width": 1,
            "ports": {"Out": "high"},
        },
        {
            "id": "one8",
            "type": "Constant",
            "value": 1,
            "width": 8,
            "ports": {"Out": "one8"},
        },
        {
            "id": "low1",
            "type": "Constant",
            "value": 0,
            "width": 1,
            "ports": {"Out": "low1"},
        },
        {
            "id": "rmin",
            "type": "Constant",
            "value": ora["rho_min"],
            "width": half,
            "ports": {"Out": "rho_min"},
        },
        {"id": "not_mode", "type": "NOT", "in": ["mode"], "out": "not_mode"},
        # --- VOTE: edge scan + control (mode=0) ---
        {
            "id": "edge_rom",
            "type": "ROM",
            "addr_bits": img_bits,
            "data_bits": 1,
            "contents": edge_rom_contents(edges, img_dim),
            "ports": {"A": "pix", "D": "is_edge"},
        },
        {
            "id": "pixcnt",
            "type": "Counter",
            "width": img_bits,
            "attrs": {"max": str(img_dim * img_dim - 1)},
            "label": "PixCnt",
            "ports": {
                "Clk": "tick",
                "Reset": "rst",
                "En": "pix_adv",
                "UpDown": "high",
                "Q": "pix",
                "Carry": "_pw",
            },
        },
        {"id": "n_edge", "type": "NOT", "in": ["is_edge"], "out": "not_edge"},
        {
            "id": "th_reset",
            "type": "OR",
            "inputs": 2,
            "in": ["rst", "not_edge"],
            "out": "th_reset",
        },
        {
            "id": "vote_w",
            "type": "AND",
            "inputs": 2,
            "in": ["is_edge", "not_mode"],
            "out": "vote_w",
        },
        {
            "id": "e_and_c",
            "type": "AND",
            "inputs": 2,
            "in": ["is_edge", "th_carry"],
            "out": "edge_carry",
        },
        {
            "id": "padv_pre",
            "type": "OR",
            "inputs": 2,
            "in": ["not_edge", "edge_carry"],
            "out": "pix_adv_pre",
        },
        {
            "id": "padv",
            "type": "AND",
            "inputs": 2,
            "in": ["pix_adv_pre", "not_mode"],
            "out": "pix_adv",
        },
        {
            "id": "thvote",
            "type": "Counter",
            "width": th,
            "attrs": {"max": str(c["N_THETA"] - 1)},
            "label": "ThVote",
            "ports": {
                "Clk": "tick",
                "Reset": "th_reset",
                "En": "vote_w",
                "UpDown": "high",
                "Q": "theta_v",
                "Carry": "th_carry",
            },
        },
        {
            "id": "sp_pix",
            "type": "Splitter",
            "width": img_bits,
            "ports": {"Combined": "pix", "0": "x_img", "1": "y_img"},
        },
        {
            "id": "ext_ex",
            "type": "BitExtender",
            "attrs": {"in_width": str(xyb), "out_width": str(xy), "type": "zero"},
            "ports": {"In": "x_img", "Out": "ex7"},
        },
        {
            "id": "ext_ey",
            "type": "BitExtender",
            "attrs": {"in_width": str(xyb), "out_width": str(xy), "type": "zero"},
            "ports": {"In": "y_img", "Out": "ey7"},
        },
        {
            "id": "rho",
            "type": "SUBCIRCUIT",
            "of": "rho_datapath",
            "ports": {
                "ex": "ex7",
                "ey": "ey7",
                "theta": "theta_v",
                "rho_idx": "rho_idx_v",
            },
        },
        {
            "id": "ext_thv",
            "type": "BitExtender",
            "attrs": {"in_width": str(th), "out_width": str(half), "type": "zero"},
            "ports": {"In": "theta_v", "Out": "theta_v_hi"},
        },
        {
            "id": "sp_voted",
            "type": "Splitter",
            "width": pw,
            "ports": {"Combined": "voted_addr", "0": "rho_idx_v", "1": "theta_v_hi"},
        },
        # --- SCAN: (theta_scan, rho_scan) sweep (mode=1) ---
        {
            "id": "rhoscan",
            "type": "Counter",
            "width": half,
            "attrs": {"max": str(ora["span"] - 1)},
            "label": "RhoScan",
            "ports": {
                "Clk": "tick",
                "Reset": "rst",
                "En": "mode",
                "UpDown": "high",
                "Q": "rho_scan",
                "Carry": "rho_carry",
            },
        },
        {
            "id": "thscan_en",
            "type": "AND",
            "inputs": 2,
            "in": ["mode", "rho_carry"],
            "out": "thscan_en",
        },
        {
            "id": "thscan",
            "type": "Counter",
            "width": th,
            "attrs": {"max": str(c["N_THETA"] - 1)},
            "label": "ThScan",
            "ports": {
                "Clk": "tick",
                "Reset": "rst",
                "En": "thscan_en",
                "UpDown": "high",
                "Q": "theta_s",
                "Carry": "_tsw",
            },
        },
        {
            "id": "add_rho",
            "type": "Adder",
            "width": half,
            "ports": {"A": "rho_scan", "B": "rho_min", "S": "rho_idx_s", "Cin": "low1"},
        },
        {
            "id": "ext_ths",
            "type": "BitExtender",
            "attrs": {"in_width": str(th), "out_width": str(half), "type": "zero"},
            "ports": {"In": "theta_s", "Out": "theta_s_hi"},
        },
        {
            "id": "sp_scan",
            "type": "Splitter",
            "width": pw,
            "ports": {"Combined": "scan_addr", "0": "rho_idx_s", "1": "theta_s_hi"},
        },
        # --- shared acc_RAM ---
        {
            "id": "addr_mux",
            "type": "Multiplexer",
            "select_bits": 1,
            "width": pw,
            "ports": {
                "Sel": "mode",
                "In0": "voted_addr",
                "In1": "scan_addr",
                "Out": "acc_addr",
            },
        },
        {
            "id": "acc_inc",
            "type": "Adder",
            "width": 8,
            "ports": {"A": "dout", "B": "one8", "S": "din", "Cin": "low1"},
        },
        {
            "id": "acc_ram",
            "type": "RAM",
            "addr_bits": pw,
            "data_bits": 8,
            "attrs": {"asyncread": "true"},
            "ports": {
                "A": "acc_addr",
                "Din": "din",
                "Dout": "dout",
                "W": "vote_w",
                "Clk": "tick",
            },
        },
        # --- argmax (mode=1) ---
        {
            "id": "cmp",
            "type": "Comparator",
            "width": 8,
            "attrs": {"mode": "unsigned"},
            "ports": {"A": "dout", "B": "max_val", "GT": "gt"},
        },
        {
            "id": "amx_en",
            "type": "AND",
            "inputs": 2,
            "in": ["mode", "gt"],
            "out": "amx_en",
        },
        {
            "id": "mval",
            "type": "Register",
            "width": 8,
            "ports": {
                "D": "dout",
                "Q": "max_val",
                "Clk": "tick",
                "Reset": "rst",
                "En": "amx_en",
            },
        },
        {
            "id": "maddr",
            "type": "Register",
            "width": pw,
            "ports": {
                "D": "scan_addr",
                "Q": "max_addr",
                "Clk": "tick",
                "Reset": "rst",
                "En": "amx_en",
            },
        },
        {
            "id": "sp_dec",
            "type": "Splitter",
            "width": pw,
            "ports": {"Combined": "max_addr", "0": "det_rho", "1": "det_theta"},
        },
    ]
    return {
        "name": "d4_detect",
        "main": "main",
        "imports": ["./rho_datapath.json"],
        "_comment": (
            f"Stage D / D4b — vote→scan→argmax 통합 검출. mode=0: {img_dim}×{img_dim} edge_ROM 투표(D3b). "
            f"mode=1: (theta_s 0..179, rho_s 0..{ora['span'] - 1}+rho_min={ora['rho_min']}) 스캔으로 acc_RAM 읽어 running-max → "
            f"max_addr Splitter 분해 → det_theta/det_rho. rst는 카운터·argmax만 0(acc_RAM 유지). 페이즈는 외부 mode로 전환. "
            f"hough_ref.py --detect 생성. 기대 SSOT는 d4_detect_oracle(동일 스캔순서 running-max). D4bDetectTest 대조."
        ),
        "circuits": [
            {
                "name": "main",
                "io": {
                    "in": ["tick", "rst", "mode"],
                    "out": ["det_theta", "det_rho", "max_val"],
                    "widths": {
                        "tick": 1,
                        "rst": 1,
                        "mode": 1,
                        "det_theta": half,
                        "det_rho": half,
                        "max_val": 8,
                    },
                },
                "components": comps,
            }
        ],
    }


def print_d4_detect_oracle(edges, img_dim, cos_q, sin_q, c):
    ora = d4_detect_oracle(edges, cos_q, sin_q, c)
    vote_ticks = sum(
        c["N_THETA"] if (x, y) in edges else 1
        for y in range(img_dim)
        for x in range(img_dim)
    )
    print(f"=== D4b 검출 오라클 — edges={edges}, {img_dim}×{img_dim} ===")
    print(
        f"  rho_idx 범위 [{ora['rho_min']},{ora['rho_max']}] span={ora['span']}, 투표틱={vote_ticks}, 스캔틱={ora['scan_ticks']}"
    )
    print(
        f"  검출: det_theta={ora['det_theta']}, det_rho={ora['det_rho']}, max_val={ora['max_val']}"
    )
    print(
        f"\n// Java: int VOTE_TICKS={vote_ticks}; int SCAN_TICKS={ora['scan_ticks']}; "
        f"int DET_THETA={ora['det_theta']}, DET_RHO={ora['det_rho']}, MAX_VAL={ora['max_val']};"
    )
    return ora


P1_W = 8  # PHASE1 테스트 이미지 한 변
P1_CENTER_DELAY = P1_W + 2  # 정렬 line_buffer 중심탭(t4) 지연 = W+2 (LineBuffer8 검증)
P1_T = 3  # Sobel 엣지 임계


def make_phase1_image(w=P1_W):
    # w×w 4-bit: 수직 엣지 (좌측 어두움 2, 우측 밝음 13) → x=w//2 경계에 엣지. (w=8이면 x=4)
    return [[2 if x < w // 2 else 13 for x in range(w)] for y in range(w)]


LINE_BG, LINE_FG = (
    2,
    13,
)  # 합성 직선 이미지 명암 (make_phase1_image 관례와 동일, sobel>3 엣지)


def make_lines_image(w):
    # w×w 4-bit 합성 다중직선: 어두운 배경(2)에 밝은(13) 직선 4개 — 수직·수평·두 대각.
    # 각 직선 → ρ-θ 누적공간에 사인곡선 → θ=0/90/45/135 부근에 4개 핫스팟 (시연용).
    img = [[LINE_BG] * w for _ in range(w)]

    def put(x, y):
        if 0 <= x < w and 0 <= y < w:
            img[y][x] = LINE_FG

    for i in range(w):
        put(w // 4, i)  # 수직 (θ=0)   x=w/4
        put(i, 3 * w // 4)  # 수평 (θ=90)  y=3w/4
        put(i, i)  # 주대각 (θ=135)
        put(i, w - 1 - i)  # 반대각 (θ=45)
    return img


def write_mem_image(path, img):
    # Logisim 'v2.0 raw' 메모리 이미지 — row-major(addr=y*w+x), 4비트 hex. ROM Load Image로 주입.
    # 값은 이미 0..15라 양자화 없이 그대로 hex화 (img2mem.pixels_to_mem는 0..255 입력용).
    lines = ["v2.0 raw"]
    for row in img:
        lines.append(" ".join(format(v, "x") for v in row))
    with open(path, "w", encoding="ascii") as f:
        f.write("\n".join(lines) + "\n")


def sobel_out_ref(img, cx, cy):
    # sobel_kernel과 동일: Gx=우열-좌열, Gy=하행-상행, out=(|Gx|+|Gy|)>>3 (4-bit).
    def px(x, y):
        return img[y][x]

    col_a = px(cx + 1, cy - 1) + 2 * px(cx + 1, cy) + px(cx + 1, cy + 1)
    col_b = px(cx - 1, cy - 1) + 2 * px(cx - 1, cy) + px(cx - 1, cy + 1)
    row_c = px(cx - 1, cy - 1) + 2 * px(cx, cy - 1) + px(cx + 1, cy - 1)
    row_d = px(cx - 1, cy + 1) + 2 * px(cx, cy + 1) + px(cx + 1, cy + 1)
    return (abs(col_a - col_b) + abs(row_d - row_c)) >> 3


def phase1_oracle(img, t):
    # 내부 픽셀(x,y∈[1,W-2]) 기대 edge_bin = sobel_out > T. 경계는 라인버퍼 윈도우 무효라 제외.
    out = []
    for cy in range(1, P1_W - 1):
        for cx in range(1, P1_W - 1):
            addr = cy * P1_W + cx
            edge = 1 if sobel_out_ref(img, cx, cy) > t else 0
            out.append((addr, edge))
    return out


def write_phase1_circuit(path, img, t):
    with open(path, "w", encoding="utf-8") as f:
        json.dump(build_phase1_circuit(img, t), f, ensure_ascii=False, indent=2)


def build_phase1_circuit(img, t):
    flat = [img[y][x] for y in range(P1_W) for x in range(P1_W)]
    rom = flat + [0] * (128 - len(flat))  # addr7, 64 image + 64 zero pad
    comps = [
        {
            "id": "high",
            "type": "Constant",
            "value": 1,
            "width": 1,
            "ports": {"Out": "high"},
        },
        {
            "id": "low1",
            "type": "Constant",
            "value": 0,
            "width": 1,
            "ports": {"Out": "low1"},
        },
        {
            "id": "tconst",
            "type": "Constant",
            "value": t,
            "width": 4,
            "ports": {"Out": "tval"},
        },
        {
            "id": "cd",
            "type": "Constant",
            "value": P1_CENTER_DELAY,
            "width": 7,
            "ports": {"Out": "cdval"},
        },
        {
            "id": "c9",
            "type": "Constant",
            "value": P1_CENTER_DELAY - 1,
            "width": 7,
            "ports": {"Out": "c9"},
        },
        {"id": "n_rb", "type": "NOT", "in": ["rb"], "out": "not_rb"},
        {
            "id": "run_nrb",
            "type": "AND",
            "inputs": 2,
            "in": ["run", "not_rb"],
            "out": "run_nrb",
        },
        {
            "id": "pixcnt",
            "type": "Counter",
            "width": 7,
            "attrs": {"max": "73"},
            "label": "ScanCnt",
            "ports": {
                "Clk": "tick",
                "Reset": "rst",
                "En": "run_nrb",
                "UpDown": "high",
                "Q": "scan",
                "Carry": "_sw",
            },
        },
        {
            "id": "rom",
            "type": "ROM",
            "addr_bits": 7,
            "data_bits": 4,
            "contents": rom,
            "ports": {"A": "scan", "D": "pix_raw"},
        },
        {
            "id": "lb",
            "type": "SUBCIRCUIT",
            "of": "line_buffer_aligned_4b",
            "ports": {
                "pix": "pix_raw",
                "tick": "tick",
                "rst": "rst",
                "en": "run_nrb",
                "t0": "t0",
                "t1": "t1",
                "t2": "t2",
                "t3": "t3",
                "t4": "t4",
                "t5": "t5",
                "t6": "t6",
                "t7": "t7",
                "t8": "t8",
            },
        },
        {
            "id": "sob",
            "type": "SUBCIRCUIT",
            "of": "sobel_kernel",
            "ports": {
                "p0": "t8",
                "p1": "t7",
                "p2": "t6",
                "p3": "t5",
                "p4": "t4",
                "p5": "t3",
                "p6": "t2",
                "p7": "t1",
                "p8": "t0",
                "out": "sob_out",
            },
        },
        {
            "id": "cmpT",
            "type": "Comparator",
            "width": 4,
            "attrs": {"mode": "unsigned"},
            "ports": {"A": "sob_out", "B": "tval", "GT": "edge_bin"},
        },
        {
            "id": "sub",
            "type": "Subtractor",
            "width": 7,
            "ports": {"A": "scan", "B": "cdval", "Out": "write_addr", "Bin": "low1"},
        },
        {
            "id": "cmpge",
            "type": "Comparator",
            "width": 7,
            "attrs": {"mode": "unsigned"},
            "ports": {"A": "scan", "B": "c9", "GT": "scan_ge"},
        },
        {
            "id": "we",
            "type": "AND",
            "inputs": 2,
            "in": ["scan_ge", "run_nrb"],
            "out": "write_en",
        },
        {
            "id": "amux",
            "type": "Multiplexer",
            "select_bits": 1,
            "width": 7,
            "ports": {
                "Sel": "rb",
                "In0": "write_addr",
                "In1": "rb_addr",
                "Out": "edge_addr",
            },
        },
        {
            "id": "edge_ram",
            "type": "RAM",
            "addr_bits": 7,
            "data_bits": 1,
            "attrs": {"asyncread": "true"},
            "ports": {
                "A": "edge_addr",
                "Din": "edge_bin",
                "Dout": "edge_dout",
                "W": "write_en",
                "Clk": "tick",
            },
        },
    ]
    return {
        "name": "d_phase1",
        "main": "main",
        "imports": ["./line_buffer_aligned_4b.json", "./sobel_kernel.json"],
        "_comment": (
            f"Stage D / PHASE1 — 실이미지 ROM 스캔→정렬 line_buffer→sobel_kernel→임계(>T={t})→edge_RAM 쓰기루프. "
            f"write_addr=scan−{P1_CENTER_DELAY}(중심지연 보정), write_en=scan≥{P1_CENTER_DELAY} AND run AND ¬rb. "
            f"run=1로 0..73 스캔하며 edge_RAM에 이진 엣지 굽기 → rb=1·rb_addr로 readback. {P1_W}×{P1_W} 테스트. "
            f"기대 SSOT는 phase1_oracle(내부픽셀 sobel>T). 경계는 윈도우 무효라 미검증. D_Phase1Test 대조."
        ),
        "circuits": [
            {
                "name": "main",
                "io": {
                    "in": ["tick", "rst", "run", "rb", "rb_addr"],
                    "out": ["edge_dout"],
                    "widths": {
                        "tick": 1,
                        "rst": 1,
                        "run": 1,
                        "rb": 1,
                        "rb_addr": 7,
                        "edge_dout": 1,
                    },
                },
                "components": comps,
            }
        ],
    }


def print_phase1_oracle(img, t):
    ora = phase1_oracle(img, t)
    print(
        f"=== PHASE1 엣지 오라클 — {P1_W}×{P1_W}, T={t}, 중심지연={P1_CENTER_DELAY} ==="
    )
    print("  내부 엣지맵(x,y∈[1,6]) edge_bin:")
    for cy in range(1, P1_W - 1):
        row = "  ".join(
            str(next(e for (a, e) in ora if a == cy * P1_W + cx))
            for cx in range(1, P1_W - 1)
        )
        print(f"   y={cy}: {row}")
    arr = ", ".join(f"{{{a},{e}}}" for (a, e) in ora)
    print(f"\n// Java: int SCAN_TICKS=74; int[][] RB={{{arr}}};")
    return ora


def phase1_edge_pixels(img, t):
    # 내부 엣지 픽셀 (x,y) 리스트 (sobel>T). 경계 제외 — VOTE interior 게이트와 일치. w=len(img).
    w = len(img)
    return [
        (cx, cy)
        for cy in range(1, w - 1)
        for cx in range(1, w - 1)
        if sobel_out_ref(img, cx, cy) > t
    ]


def write_edge_vote_circuit(path, img, t, pla_table, c):
    with open(path, "w", encoding="utf-8") as f:
        json.dump(
            build_edge_vote_circuit(img, t, pla_table, c),
            f,
            ensure_ascii=False,
            indent=2,
        )


def build_edge_vote_circuit(img, t, pla_table, c, bake_rom=True):
    # 모든 버스폭을 이미지 한 변 w에서 유도 (w는 2의 거듭제곱 가정 → vote_pix 짝수분할이 vx/vy로 정확).
    w = len(img)
    n = w * w  # 픽셀 수
    cd = w + 2  # 중심탭 지연 (정렬 line_buffer)
    scan_max = n + cd - 1  # EDGE escan 0..scan_max
    ebits = scan_max.bit_length()  # escan/write_addr/edge_addr 폭
    vbits = (n - 1).bit_length()  # vote_pix 폭 (= 2*xyb, w가 2^k이면)
    xyb = (w - 1).bit_length()  # x/y 좌표 비트
    flat = [img[y][x] for y in range(w) for x in range(w)]
    # bake_rom=False면 ROM 비움(0 채워진 정상 크기) → 큰 이미지는 .mem Load Image로 주입(JSON 작게).
    rom = (flat + [0] * ((1 << ebits) - n)) if bake_rom else []
    pw, th, xy, half = c["pw"], c["theta_bits"], c["xy_bits"], c["pw"] // 2
    comps = [
        {
            "id": "high",
            "type": "Constant",
            "value": 1,
            "width": 1,
            "ports": {"Out": "high"},
        },
        {
            "id": "low1",
            "type": "Constant",
            "value": 0,
            "width": 1,
            "ports": {"Out": "low1"},
        },
        {
            "id": "one8",
            "type": "Constant",
            "value": 1,
            "width": 8,
            "ports": {"Out": "one8"},
        },
        {
            "id": "tconst",
            "type": "Constant",
            "value": t,
            "width": 4,
            "ports": {"Out": "tval"},
        },
        {
            "id": "cd",
            "type": "Constant",
            "value": cd,
            "width": ebits,
            "ports": {"Out": "cdval"},
        },
        {
            "id": "c9",
            "type": "Constant",
            "value": cd - 1,
            "width": ebits,
            "ports": {"Out": "c9"},
        },
        {
            "id": "x0",
            "type": "Constant",
            "value": 0,
            "width": xyb,
            "ports": {"Out": "x0"},
        },
        {
            "id": "x7",
            "type": "Constant",
            "value": w - 1,
            "width": xyb,
            "ports": {"Out": "x7"},
        },
        # --- 페이즈 FSM (EDGE0→VOTE1→DONE2) ---
        {
            "id": "ph",
            "type": "Counter",
            "width": 2,
            "attrs": {"max": "2"},
            "label": "PhaseCnt",
            "ports": {
                "Clk": "tick",
                "Reset": "rst",
                "En": "advance",
                "UpDown": "high",
                "Q": "phase",
                "Carry": "_pc",
            },
        },
        {
            "id": "phdec",
            "type": "Decoder",
            "select_bits": 2,
            "ports": {
                "Sel": "phase",
                "Out0": "ph_edge",
                "Out1": "ph_vote",
                "Out2": "ph_done",
                "Out3": "_pd3",
            },
        },
        {
            "id": "dmux",
            "type": "Multiplexer",
            "select_bits": 2,
            "width": 1,
            "ports": {
                "Sel": "phase",
                "In0": "edge_done",
                "In1": "vote_done",
                "In2": "low1",
                "In3": "low1",
                "Out": "advance",
            },
        },
        # --- EDGE: ROM→line_buffer→sobel→임계→edge_RAM ---
        {
            "id": "escan",
            "type": "Counter",
            "width": ebits,
            "attrs": {"max": str(scan_max)},
            "label": "EScan",
            "ports": {
                "Clk": "tick",
                "Reset": "rst",
                "En": "ph_edge",
                "UpDown": "high",
                "Q": "escan",
                "Carry": "edge_done",
            },
        },
        {
            "id": "rom",
            "type": "ROM",
            "addr_bits": ebits,
            "data_bits": 4,
            "contents": rom,
            "ports": {"A": "escan", "D": "pix_raw"},
        },
        {
            "id": "lb",
            "type": "SUBCIRCUIT",
            "of": "line_buffer_aligned_4b",
            "ports": {
                "pix": "pix_raw",
                "tick": "tick",
                "rst": "rst",
                "en": "ph_edge",
                "t0": "t0",
                "t1": "t1",
                "t2": "t2",
                "t3": "t3",
                "t4": "t4",
                "t5": "t5",
                "t6": "t6",
                "t7": "t7",
                "t8": "t8",
            },
        },
        {
            "id": "sob",
            "type": "SUBCIRCUIT",
            "of": "sobel_kernel",
            "ports": {
                "p0": "t8",
                "p1": "t7",
                "p2": "t6",
                "p3": "t5",
                "p4": "t4",
                "p5": "t3",
                "p6": "t2",
                "p7": "t1",
                "p8": "t0",
                "out": "sob_out",
            },
        },
        {
            "id": "cmpT",
            "type": "Comparator",
            "width": 4,
            "attrs": {"mode": "unsigned"},
            "ports": {"A": "sob_out", "B": "tval", "GT": "edge_bin"},
        },
        {
            "id": "subwa",
            "type": "Subtractor",
            "width": ebits,
            "ports": {"A": "escan", "B": "cdval", "Out": "write_addr", "Bin": "low1"},
        },
        {
            "id": "cmpge",
            "type": "Comparator",
            "width": ebits,
            "attrs": {"mode": "unsigned"},
            "ports": {"A": "escan", "B": "c9", "GT": "escan_ge"},
        },
        {
            "id": "ewe",
            "type": "AND",
            "inputs": 2,
            "in": ["escan_ge", "ph_edge"],
            "out": "edge_we",
        },
        # --- VOTE: edge_RAM 스캔 + interior 게이트 + 투표 ---
        {
            "id": "vpix",
            "type": "Counter",
            "width": vbits,
            "attrs": {"max": str(n - 1)},
            "label": "VPix",
            "ports": {
                "Clk": "tick",
                "Reset": "rst",
                "En": "pix_adv",
                "UpDown": "high",
                "Q": "vote_pix",
                "Carry": "vote_done",
            },
        },
        {
            "id": "vpix7",
            "type": "BitExtender",
            "attrs": {"in_width": str(vbits), "out_width": str(ebits), "type": "zero"},
            "ports": {"In": "vote_pix", "Out": "vote_pix7"},
        },
        {
            "id": "eaddr_mux",
            "type": "Multiplexer",
            "select_bits": 1,
            "width": ebits,
            "ports": {
                "Sel": "ph_vote",
                "In0": "write_addr",
                "In1": "vote_pix7",
                "Out": "edge_addr",
            },
        },
        {
            "id": "edge_ram",
            "type": "RAM",
            "addr_bits": ebits,
            "data_bits": 1,
            "attrs": {"asyncread": "true"},
            "ports": {
                "A": "edge_addr",
                "Din": "edge_bin",
                "Dout": "is_edge_raw",
                "W": "edge_we",
                "Clk": "tick",
            },
        },
        {
            "id": "sp_vpix",
            "type": "Splitter",
            "width": vbits,
            "ports": {"Combined": "vote_pix", "0": "vx", "1": "vy"},
        },
        {
            "id": "cx_gt0",
            "type": "Comparator",
            "width": xyb,
            "attrs": {"mode": "unsigned"},
            "ports": {"A": "vx", "B": "x0", "GT": "vx_pos"},
        },
        {
            "id": "cx_lt7",
            "type": "Comparator",
            "width": xyb,
            "attrs": {"mode": "unsigned"},
            "ports": {"A": "vx", "B": "x7", "LT": "vx_lo"},
        },
        {
            "id": "cy_gt0",
            "type": "Comparator",
            "width": xyb,
            "attrs": {"mode": "unsigned"},
            "ports": {"A": "vy", "B": "x0", "GT": "vy_pos"},
        },
        {
            "id": "cy_lt7",
            "type": "Comparator",
            "width": xyb,
            "attrs": {"mode": "unsigned"},
            "ports": {"A": "vy", "B": "x7", "LT": "vy_lo"},
        },
        {
            "id": "ix",
            "type": "AND",
            "inputs": 2,
            "in": ["vx_pos", "vx_lo"],
            "out": "x_in",
        },
        {
            "id": "iy",
            "type": "AND",
            "inputs": 2,
            "in": ["vy_pos", "vy_lo"],
            "out": "y_in",
        },
        {
            "id": "inter",
            "type": "AND",
            "inputs": 2,
            "in": ["x_in", "y_in"],
            "out": "interior",
        },
        {
            "id": "isedge",
            "type": "AND",
            "inputs": 3,
            "in": ["is_edge_raw", "interior", "ph_vote"],
            "out": "is_edge",
        },
        {"id": "n_edge", "type": "NOT", "in": ["is_edge"], "out": "not_edge"},
        {
            "id": "threset",
            "type": "OR",
            "inputs": 2,
            "in": ["rst", "not_edge"],
            "out": "th_reset",
        },
        {
            "id": "eandc",
            "type": "AND",
            "inputs": 2,
            "in": ["is_edge", "th_carry"],
            "out": "edge_carry",
        },
        {
            "id": "padvpre",
            "type": "OR",
            "inputs": 2,
            "in": ["not_edge", "edge_carry"],
            "out": "pix_adv_pre",
        },
        {
            "id": "padv",
            "type": "AND",
            "inputs": 2,
            "in": ["pix_adv_pre", "ph_vote"],
            "out": "pix_adv",
        },
        {
            "id": "thv",
            "type": "Counter",
            "width": th,
            "attrs": {"max": str(c["N_THETA"] - 1)},
            "label": "ThV",
            "ports": {
                "Clk": "tick",
                "Reset": "th_reset",
                "En": "is_edge",
                "UpDown": "high",
                "Q": "theta_v",
                "Carry": "th_carry",
            },
        },
        {
            "id": "ex7",
            "type": "BitExtender",
            "attrs": {"in_width": str(xyb), "out_width": str(xy), "type": "zero"},
            "ports": {"In": "vx", "Out": "exv"},
        },
        {
            "id": "ey7",
            "type": "BitExtender",
            "attrs": {"in_width": str(xyb), "out_width": str(xy), "type": "zero"},
            "ports": {"In": "vy", "Out": "eyv"},
        },
        {
            "id": "rho",
            "type": "SUBCIRCUIT",
            "of": "rho_datapath",
            "ports": {
                "ex": "exv",
                "ey": "eyv",
                "theta": "theta_v",
                "rho_idx": "rho_idx",
            },
        },
        {
            "id": "extth",
            "type": "BitExtender",
            "attrs": {"in_width": str(th), "out_width": str(half), "type": "zero"},
            "ports": {"In": "theta_v", "Out": "theta_hi"},
        },
        {
            "id": "spaddr",
            "type": "Splitter",
            "width": pw,
            "ports": {"Combined": "voted_addr", "0": "rho_idx", "1": "theta_hi"},
        },
        {
            "id": "accmux",
            "type": "Multiplexer",
            "select_bits": 1,
            "width": pw,
            "ports": {
                "Sel": "rb",
                "In0": "voted_addr",
                "In1": "rb_addr",
                "Out": "acc_addr",
            },
        },
        {
            "id": "accinc",
            "type": "Adder",
            "width": 8,
            "ports": {
                "A": "dout",
                "B": "one8",
                "S": "din_raw",
                "Cin": "low1",
                "Cout": "din_ov",
            },
        },
        # ★8비트 포화: dout=255에서 +1 오버플로(Cout)면 255 고정 → wrap 방지.
        # (256 긴 직선/실사진은 한 셀 표수가 255 초과 가능; 검출은 피크만 보므로 255 cap 무해.)
        {
            "id": "c255",
            "type": "Constant",
            "value": 255,
            "width": 8,
            "ports": {"Out": "c255"},
        },
        {
            "id": "satmux",
            "type": "Multiplexer",
            "select_bits": 1,
            "width": 8,
            "ports": {
                "Sel": "din_ov",
                "In0": "din_raw",
                "In1": "c255",
                "Out": "din",
            },
        },
        {
            "id": "acc_ram",
            "type": "RAM",
            "addr_bits": pw,
            "data_bits": 8,
            "attrs": {"asyncread": "true"},
            "ports": {
                "A": "acc_addr",
                "Din": "din",
                "Dout": "dout",
                "W": "is_edge",
                "Clk": "tick",
            },
        },
    ]
    return {
        "name": "d_edge_vote",
        "main": "main",
        "imports": [
            "./line_buffer_aligned_4b.json",
            "./sobel_kernel.json",
            "./rho_datapath.json",
        ],
        "_comment": (
            f"Stage D / 통합 STEP A — EDGE→VOTE 2페이즈. phase0=EDGE: ROM→line_buffer→sobel→임계→edge_RAM 굽기. "
            f"phase1=VOTE: edge_RAM 스캔, ★interior 게이트(vx,vy∈[1,{w - 2}])로 경계 garbage 엣지 무시, "
            f"rho_datapath→acc_RAM 투표. phase_fsm가 edge_done(escan carry)→VOTE, vote_done(vpix carry)→DONE. "
            f"acc_RAM은 rb/rb_addr로 readback해 numpy Hough(내부엣지) 대조. {w}×{w} T={t} (버스폭 w 유도). EdgeVoteTest 검증."
        ),
        "circuits": [
            {
                "name": "main",
                "io": {
                    "in": ["tick", "rst", "rb", "rb_addr"],
                    "out": ["phase", "dout"],
                    "widths": {
                        "tick": 1,
                        "rst": 1,
                        "rb": 1,
                        "rb_addr": pw,
                        "phase": 2,
                        "dout": 8,
                    },
                },
                "components": comps,
            }
        ],
    }


def print_edge_vote_oracle(img, t, cos_q, sin_q, c):
    edges = phase1_edge_pixels(img, t)
    acc = acc_oracle_edges(edges, cos_q, sin_q, c)
    targets = d3_readback_targets(edges, acc, cos_q, sin_q, c)
    vote_ticks = sum(
        c["N_THETA"] if (x, y) in edges else 1 for x in range(P1_W) for y in range(P1_W)
    )
    print(f"=== STEP A (EDGE→VOTE) 오라클 — {P1_W}×{P1_W}, T={t} ===")
    print(f"  내부 엣지 픽셀 {len(edges)}개: {edges}")
    print(f"  누적 셀 {len(acc)}개, peak={max(acc.values())}, 투표틱≈{vote_ticks}")
    print(f"{'flat_addr':>10} {'expect':>7}  (peak / θ=0 / empty)")
    for fa, cnt in targets:
        print(f"{fa:>10} {cnt:>7}")
    arr = ", ".join(f"{{{fa},{cnt}}}" for (fa, cnt) in targets)
    print(f"\n// Java: int[][] RB={{{arr}}};")
    return targets


def build_aligned_line_buffer_circuit(w, dwidth):
    # 축정렬 3×3 라인버퍼 (stride=w). 행간 지연선 = w단 ShiftRegister 체인(각 ≤64, w>64면 분할).
    # 구조: pix→[지연선1=w단]→m1, m1→[지연선2=w단]→m2. 각 행(pix/m1/m2)에서 3-tap Register.
    def reg(rid, d, q):
        return {
            "id": rid,
            "type": "Register",
            "width": dwidth,
            "ports": {"D": d, "Q": q, "Clk": "tick", "Reset": "rst", "En": "en"},
        }

    def sr_chain(prefix, src, dst):
        segs = []
        rem = w
        while rem > 0:
            seg = min(64, rem)
            segs.append(seg)
            rem -= seg
        out = []
        cur = src
        for i, seg in enumerate(segs):
            o = dst if i == len(segs) - 1 else f"{prefix}_m{i}"
            out.append(
                {
                    "id": f"{prefix}{i}",
                    "type": "ShiftRegister",
                    "width": dwidth,
                    "attrs": {"length": str(seg), "parallel": "false"},
                    "ports": {
                        "IN": cur,
                        "SH": "en",
                        "CK": "tick",
                        "CLR": "rst",
                        "OUT": o,
                    },
                }
            )
            cur = o
        return out

    tnames = [f"t{i}" for i in range(9)]
    comps = (
        [reg("a0", "pix", "t0"), reg("a1", "t0", "t1"), reg("a2", "t1", "t2")]
        + sr_chain("sr1", "pix", "m1")
        + [reg("b0", "m1", "t3"), reg("b1", "t3", "t4"), reg("b2", "t4", "t5")]
        + sr_chain("sr2", "m1", "m2")
        + [reg("c0", "m2", "t6"), reg("c1", "t6", "t7"), reg("c2", "t7", "t8")]
    )
    return {
        "name": "line_buffer_aligned_4b",
        "io": {
            "in": ["pix", "tick", "rst", "en"],
            "out": tnames,
            "widths": {
                "pix": dwidth,
                "tick": 1,
                "rst": 1,
                "en": 1,
                **{t: dwidth for t in tnames},
            },
        },
        "components": comps,
    }


def write_full_hough_circuit(path, img, t, ora, pla_table, c, bake_rom=True):
    with open(path, "w", encoding="utf-8") as f:
        json.dump(
            build_full_hough_circuit(img, t, ora, pla_table, c, bake_rom),
            f,
            ensure_ascii=False,
            indent=2,
        )


def build_full_hough_circuit(img, t, ora, pla_table, c, bake_rom=True):
    # STEP A(edge_vote) + CLEAR/SCAN/argmax = 5페이즈 image→검출(θ,ρ).
    base = build_edge_vote_circuit(img, t, pla_table, c, bake_rom)
    comps = base["circuits"][0]["components"]
    pw, th, half = c["pw"], c["theta_bits"], c["pw"] // 2
    # 페이즈 5단계로 확장 (0=CLEAR,1=EDGE,2=VOTE,3=SCAN,4=DONE). CLEAR가 재실행 시 누적공간 0초기화.
    for x in comps:
        if x["id"] == "ph":
            x["width"] = 3
            x["attrs"]["max"] = "4"
        if x["id"] == "phdec":
            x["select_bits"] = 3
            x["ports"] = {
                "Sel": "phase",
                "Out0": "ph_clear",
                "Out1": "ph_edge",
                "Out2": "ph_vote",
                "Out3": "ph_scan",
                "Out4": "ph_done",
                "Out5": "_pd5",
                "Out6": "_pd6",
                "Out7": "_pd7",
            }
        if x["id"] == "dmux":
            x["select_bits"] = 3
            x["ports"] = {
                "Sel": "phase",
                "In0": "clear_done",
                "In1": "edge_done",
                "In2": "vote_done",
                "In3": "scan_done",
                "In4": "low1",
                "In5": "low1",
                "In6": "low1",
                "In7": "low1",
                "Out": "advance",
            }
        if x["id"] == "accmux":  # acc_addr = rb ? rb_addr : acc_src
            x["ports"]["In0"] = "acc_src"
        if x["id"] == "acc_ram":  # CLEAR=0 굽기 / VOTE=din. W도 CLEAR에서 활성.
            x["ports"]["Din"] = "acc_din"
            x["ports"]["W"] = "acc_we"
    # SCAN + argmax + 디코드 추가
    comps += [
        {
            "id": "rmin",
            "type": "Constant",
            "value": 0,
            "width": half,
            "ports": {"Out": "rho_min"},
        },
        {
            "id": "rhoscan",
            "type": "Counter",
            "width": half,
            "attrs": {"max": str(c["n_rho"] - 1)},
            "label": "RhoScan",
            "ports": {
                "Clk": "tick",
                "Reset": "rst",
                "En": "ph_scan",
                "UpDown": "high",
                "Q": "rho_scan",
                "Carry": "rho_carry",
            },
        },
        {
            "id": "thscan_en",
            "type": "AND",
            "inputs": 2,
            "in": ["ph_scan", "rho_carry"],
            "out": "thscan_en",
        },
        {
            "id": "thscan",
            "type": "Counter",
            "width": th,
            "attrs": {"max": str(c["N_THETA"] - 1)},
            "label": "ThScan",
            "ports": {
                "Clk": "tick",
                "Reset": "rst",
                "En": "thscan_en",
                "UpDown": "high",
                "Q": "theta_s",
                "Carry": "scan_done",
            },
        },
        {
            "id": "addrho",
            "type": "Adder",
            "width": half,
            "ports": {"A": "rho_scan", "B": "rho_min", "S": "rho_idx_s", "Cin": "low1"},
        },
        {
            "id": "extths",
            "type": "BitExtender",
            "attrs": {"in_width": str(th), "out_width": str(half), "type": "zero"},
            "ports": {"In": "theta_s", "Out": "theta_s_hi"},
        },
        {
            "id": "spscan",
            "type": "Splitter",
            "width": pw,
            "ports": {"Combined": "scan_addr", "0": "rho_idx_s", "1": "theta_s_hi"},
        },
        {
            "id": "accsrc",
            "type": "Multiplexer",
            "select_bits": 1,
            "width": pw,
            "ports": {
                "Sel": "ph_scan",
                "In0": "voted_addr",
                "In1": "scan_addr",
                "Out": "acc_vs",
            },
        },
        {
            "id": "cmpmx",
            "type": "Comparator",
            "width": 8,
            "attrs": {"mode": "unsigned"},
            "ports": {"A": "dout", "B": "max_val", "GT": "gt"},
        },
        {
            "id": "amxen",
            "type": "AND",
            "inputs": 2,
            "in": ["ph_scan", "gt"],
            "out": "amx_en",
        },
        {
            "id": "mval",
            "type": "Register",
            "width": 8,
            "ports": {
                "D": "dout",
                "Q": "max_val",
                "Clk": "tick",
                "Reset": "rst",
                "En": "amx_en",
            },
        },
        {
            "id": "maddr",
            "type": "Register",
            "width": pw,
            "ports": {
                "D": "scan_addr",
                "Q": "max_addr",
                "Clk": "tick",
                "Reset": "rst",
                "En": "amx_en",
            },
        },
        {
            "id": "spdec",
            "type": "Splitter",
            "width": pw,
            "ports": {"Combined": "max_addr", "0": "det_rho", "1": "det_theta"},
        },
    ]
    # CLEAR(phase0): (clr_theta,clr_rho) 전체 누적셀 스윕하며 0 굽기 → 재실행 시 깨끗.
    comps += [
        {
            "id": "zero8",
            "type": "Constant",
            "value": 0,
            "width": 8,
            "ports": {"Out": "zero8"},
        },
        {
            "id": "clrrho",
            "type": "Counter",
            "width": half,
            "attrs": {"max": str(c["n_rho"] - 1)},
            "label": "ClrRho",
            "ports": {
                "Clk": "tick",
                "Reset": "rst",
                "En": "ph_clear",
                "UpDown": "high",
                "Q": "clr_rho",
                "Carry": "clr_rho_carry",
            },
        },
        {
            "id": "clrthen",
            "type": "AND",
            "inputs": 2,
            "in": ["ph_clear", "clr_rho_carry"],
            "out": "clr_th_en",
        },
        {
            "id": "clrtheta",
            "type": "Counter",
            "width": th,
            "attrs": {"max": str(c["N_THETA"] - 1)},
            "label": "ClrTheta",
            "ports": {
                "Clk": "tick",
                "Reset": "rst",
                "En": "clr_th_en",
                "UpDown": "high",
                "Q": "clr_theta",
                "Carry": "clear_done",
            },
        },
        {
            "id": "clrthhi",
            "type": "BitExtender",
            "attrs": {"in_width": str(th), "out_width": str(half), "type": "zero"},
            "ports": {"In": "clr_theta", "Out": "clr_theta_hi"},
        },
        {
            "id": "clraddr",
            "type": "Splitter",
            "width": pw,
            "ports": {"Combined": "clr_addr", "0": "clr_rho", "1": "clr_theta_hi"},
        },
        {
            "id": "clrsrc",  # acc_src = ph_clear ? clr_addr : acc_vs(vote/scan)
            "type": "Multiplexer",
            "select_bits": 1,
            "width": pw,
            "ports": {
                "Sel": "ph_clear",
                "In0": "acc_vs",
                "In1": "clr_addr",
                "Out": "acc_src",
            },
        },
        {
            "id": "clrdin",  # acc_din = ph_clear ? 0 : din
            "type": "Multiplexer",
            "select_bits": 1,
            "width": 8,
            "ports": {
                "Sel": "ph_clear",
                "In0": "din",
                "In1": "zero8",
                "Out": "acc_din",
            },
        },
        {
            "id": "clrwe",  # acc_we = ph_clear OR is_edge
            "type": "OR",
            "inputs": 2,
            "in": ["ph_clear", "is_edge"],
            "out": "acc_we",
        },
    ]
    base["name"] = "d_hough"
    base["_comment"] = (
        f"Stage D 완성 — 5페이즈 image→Hough 직선검출 단일 회로. CLEAR(누적공간 0초기화)→EDGE(ROM→sobel→edge_RAM) "
        f"→ VOTE(interior 게이트 투표→acc_RAM) → SCAN(전체범위 argmax→max_addr 분해 det_theta/det_rho)→DONE. "
        f"CLEAR로 RST 재실행마다 깨끗(다른 이미지 .mem 교체 후 재검출 가능), SCAN은 전체 ρ범위라 임의 이미지 대응. "
        f"R=이미지크기(rho_datapath 인라인). phase_fsm 자동 전환. {P1_W}×{P1_W} T={t}. hough_ref.py --full 생성. FullHoughTest 검증."
    )
    base["circuits"][0]["io"] = {
        "in": ["tick", "rst", "rb", "rb_addr"],
        "out": ["phase", "dout", "det_theta", "det_rho", "max_val"],
        "widths": {
            "tick": 1,
            "rst": 1,
            "rb": 1,
            "rb_addr": pw,
            "phase": 3,
            "dout": 8,
            "det_theta": half,
            "det_rho": half,
            "max_val": 8,
        },
    }
    # rho_datapath + line_buffer를 형제 회로로 인라인 (R/W=이미지크기 자기완결, 공유 import 충돌 회피).
    # line_buffer는 stride=w라 w>64면 ShiftRegister 체인으로 자동 생성.
    base["imports"] = [
        p for p in base["imports"] if "rho_datapath" not in p and "line_buffer" not in p
    ]
    base["circuits"].append(build_circuit(pla_table, c)["circuits"][0])
    base["circuits"].append(build_aligned_line_buffer_circuit(len(img), 4))
    return base


def write_full_hough_viz_circuit(path, img, t, ora, pla_table, c, bake_rom=True):
    with open(path, "w", encoding="utf-8") as f:
        json.dump(
            build_full_hough_viz_circuit(img, t, ora, pla_table, c, bake_rom),
            f,
            ensure_ascii=False,
            indent=2,
        )


def build_full_hough_viz_circuit(img, t, ora, pla_table, c, bake_rom=True):
    # D5/D — d_hough(검출 코어)에 dual Video 시각화를 sink로 부착. 검출 데이터패스 불변
    # (기존 net 읽기만, redrive 0 → 검출값 동일). VOTE 중 라이브:
    #   좌 Video(w×w 엣지맵): X=vx,Y=vy, DATA=is_edge?15:0, WE=ph_vote.
    #   우 Video(180×ROWS ρ-θ 누적공간): X=theta_v, Y=ρ_idx, DATA=min(din,15), WE=is_edge.
    base = build_full_hough_circuit(img, t, ora, pla_table, c, bake_rom)
    comps = base["circuits"][0]["components"]
    w = len(img)
    half = c["pw"] // 2
    comps += [
        # --- 좌 Video: edge_RAM 엣지맵 (w×w) ---
        {
            "id": "viz_z4",
            "type": "Constant",
            "value": 0,
            "width": 4,
            "ports": {"Out": "viz_z4"},
        },
        {
            "id": "viz_w4",
            "type": "Constant",
            "value": 15,
            "width": 4,
            "ports": {"Out": "viz_w4"},
        },
        {
            "id": "viz_edata",
            "type": "Multiplexer",
            "select_bits": 1,
            "width": 4,
            "ports": {
                "Sel": "is_edge",
                "In0": "viz_z4",
                "In1": "viz_w4",
                "Out": "viz_edge_disp",
            },
        },
        {
            "id": "viz_lvid",
            "type": "Video",
            "cols": w,
            "rows": w,
            "attrs": {"color": "Grayscale (4 bit)"},
            "ports": {
                "RST": "rst",
                "CLK": "tick",
                "WE": "ph_vote",
                "X": "vx",
                "Y": "vy",
                "DATA": "viz_edge_disp",
            },
        },
        # --- 우 Video DATA: min(din,15) 4비트 (큰 표수 포화 → 핫스팟 흰색) ---
        {
            "id": "viz_c15",
            "type": "Constant",
            "value": 15,
            "width": 8,
            "ports": {"Out": "viz_c15"},
        },
        {
            "id": "viz_sat",
            "type": "Comparator",
            "width": 8,
            "attrs": {"mode": "unsigned"},
            "ports": {"A": "din", "B": "viz_c15", "GT": "viz_din_hi"},
        },
        {
            "id": "viz_accsp",
            "type": "Splitter",
            "width": 8,
            "ports": {"Combined": "din", "0": "viz_din_lo", "1": "_viz_dhi"},
        },
        {
            "id": "viz_datamux",
            "type": "Multiplexer",
            "select_bits": 1,
            "width": 4,
            "ports": {
                "Sel": "viz_din_hi",
                "In0": "viz_din_lo",
                "In1": "viz_w4",
                "Out": "viz_acc_disp",
            },
        },
    ]
    # 우 Video Y: span≤32(dev)는 rho_idx 하위5비트(rows=32, 밴드 채움), 그 외(데모)는 rho_idx 전체(rows=2^half).
    if ora["span"] <= 32:
        rows = 32
        comps.append(
            {
                "id": "viz_rsp",
                "type": "Splitter",
                "width": half,
                "ports": {"Combined": "rho_idx", "0": "viz_rho_y", "1": "_viz_rhi"},
            }
        )
        y_net = "viz_rho_y"
    else:
        rows = 1 << half
        y_net = "rho_idx"
    comps.append(
        {
            "id": "viz_rvid",
            "type": "Video",
            "cols": c["N_THETA"],
            "rows": rows,
            "attrs": {"color": "Grayscale (4 bit)"},
            "ports": {
                "RST": "rst",
                "CLK": "tick",
                "WE": "is_edge",
                "X": "theta_v",
                "Y": y_net,
                "DATA": "viz_acc_disp",
            },
        }
    )
    base["name"] = "d_hough_viz"
    base["_comment"] = (
        f"Stage D / D5+D — d_hough 검출 코어 + dual Video 시연 시각화 (W={w}). CLEAR→EDGE→VOTE→SCAN→DONE 자동(d_hough와 동일). "
        f"VOTE 동안 좌 Video={w}×{w} 엣지맵(밝기=엣지), 우 Video={c['N_THETA']}×{rows} ρ-θ 누적공간(X=θ, Y=ρ_idx, "
        f"DATA=min(din,15) 포화)이 라이브로 채워진다 — 각 엣지점이 사인곡선을 그리고 교점(검출 직선)이 가장 밝아진다. "
        f"Video는 전부 sink(기존 net 읽기만)라 검출 데이터패스 불변 → det_theta/det_rho는 d_hough와 동일. "
        f"hough_ref.py --viz --imgw {w} 생성. ★GUI 시각 검증(헤드리스로 프레임버퍼 못 읽음); 검출 핀은 FullHoughTest로 회귀 확인."
    )
    return base


def print_full_oracle(img, t, cos_q, sin_q, c):
    w = len(img)
    edges = phase1_edge_pixels(img, t)
    ora = d4_detect_oracle(edges, cos_q, sin_q, c)
    vote_ticks = sum(
        c["N_THETA"] if (x, y) in edges else 1 for x in range(w) for y in range(w)
    )
    full_scan = c["N_THETA"] * c["n_rho"]  # 전체범위 SCAN/CLEAR 각 (임의 이미지 대응)
    edge_ticks = w * w + (w + 2)
    print(f"=== Stage D 완성 (image→검출) 오라클 — {w}×{w} (R={w}), T={t} ===")
    print(
        f"  내부엣지 {len(edges)}개, ρ범위[{ora['rho_min']},{ora['rho_max']}] span={ora['span']}, n_rho={c['n_rho']}"
    )
    print(
        f"  검출: det_theta={ora['det_theta']}, det_rho={ora['det_rho']}, max_val={ora['max_val']}"
    )
    print(
        f"  틱: CLEAR {full_scan} + EDGE {edge_ticks} + VOTE≈{vote_ticks} + SCAN {full_scan} (run당 ≈{full_scan * 2 + edge_ticks + vote_ticks})"
    )
    print(
        f"\n// Java: FullHoughTest <json> {ora['det_theta']} {ora['det_rho']} {ora['max_val']} 4 <max_ticks>"
    )
    return ora


def write_circuit(path, pla_table, c, debug=False):
    with open(path, "w", encoding="utf-8") as f:
        json.dump(build_circuit(pla_table, c, debug), f, ensure_ascii=False, indent=2)


def build_circuit(pla_table, c, debug=False):
    lb, pw, xy, th, rb = (
        c["lut_bits"],
        c["pw"],
        c["xy_bits"],
        c["theta_bits"],
        c["rho_bits"],
    )
    comps = [
        {
            "id": "cin",
            "type": "Constant",
            "value": 0,
            "width": lb,
            "ports": {"Out": "cin"},
        },
        {
            "id": "low1",
            "type": "Constant",
            "value": 0,
            "width": 1,
            "ports": {"Out": "low1"},
        },
        {
            "id": "shK",
            "type": "Constant",
            "value": c["K"],
            "width": 5,
            "ports": {"Out": "shk"},
        },
        {
            "id": "offC",
            "type": "Constant",
            "value": c["offset"],
            "width": pw,
            "ports": {"Out": "offc"},
        },
        {
            "id": "trig_lut",
            "type": "PLA",
            "attrs": {"table": pla_table},
            "ports": {"In": "theta", "Out": "trig_pack"},
        },
        {
            "id": "sp_trig",
            "type": "Splitter",
            "width": pw,
            "ports": {"Combined": "trig_pack", "0": "sin_q", "1": "cos_q"},
        },
        {
            "id": "ext_ex",
            "type": "BitExtender",
            "attrs": {"in_width": str(xy), "out_width": str(lb), "type": "zero"},
            "ports": {"In": "ex", "Out": "ex_m"},
        },
        {
            "id": "ext_ey",
            "type": "BitExtender",
            "attrs": {"in_width": str(xy), "out_width": str(lb), "type": "zero"},
            "ports": {"In": "ey", "Out": "ey_m"},
        },
        {
            "id": "mul_x",
            "type": "Multiplier",
            "width": lb,
            "attrs": {"mode": "twosComplement"},
            "ports": {
                "A": "ex_m",
                "B": "cos_q",
                "Cin": "cin",
                "Out": "px_lo",
                "Cout": "px_hi",
            },
        },
        {
            "id": "mul_y",
            "type": "Multiplier",
            "width": lb,
            "attrs": {"mode": "twosComplement"},
            "ports": {
                "A": "ey_m",
                "B": "sin_q",
                "Cin": "cin",
                "Out": "py_lo",
                "Cout": "py_hi",
            },
        },
        {
            "id": "sp_px",
            "type": "Splitter",
            "width": pw,
            "ports": {"Combined": "prod_x", "0": "px_lo", "1": "px_hi"},
        },
        {
            "id": "sp_py",
            "type": "Splitter",
            "width": pw,
            "ports": {"Combined": "prod_y", "0": "py_lo", "1": "py_hi"},
        },
        {
            "id": "add",
            "type": "Adder",
            "width": pw,
            "ports": {"A": "prod_x", "B": "prod_y", "S": "rho_scaled", "Cin": "low1"},
        },
        {
            "id": "shr",
            "type": "Shifter",
            "width": pw,
            "attrs": {"shift": "ar"},
            "ports": {"In": "rho_scaled", "Sh": "shk", "Out": "rho_pix"},
        },
        {
            "id": "add_off",
            "type": "Adder",
            "width": pw,
            "ports": {"A": "rho_pix", "B": "offc", "S": "rho_idx_full", "Cin": "low1"},
        },
        {
            "id": "sp_idx",
            "type": "Splitter",
            "width": pw,
            "ports": {"Combined": "rho_idx_full", "0": "rho_idx", "1": "_rhi"},
        },
    ]
    outs = ["rho_idx"]
    widths = {"ex": xy, "ey": xy, "theta": th, "rho_idx": pw // 2}
    if debug:
        for net, w in (
            ("cos_q", lb),
            ("sin_q", lb),
            ("rho_scaled", pw),
            ("rho_pix", pw),
            ("rho_idx_full", pw),
        ):
            outs.append(net)
            widths[net] = w
    return {
        "name": "rho_datapath",
        "main": "rho_datapath",
        "_comment": (
            f"Stage D / D1 — Hough rho 데이터패스. (ex,ey,theta) -> rho_idx. "
            f"스펙 R={c['R']}/theta={c['N_THETA']}/K={c['K']}, offset={c['offset']}, N_RHO={c['n_rho']}. "
            f"trig_lut(PLA)로 theta->cos_q‖sin_q LUT, Multiplier 2개(twosComplement)로 ex*cos+ey*sin, "
            f"Adder 합, Shifter ar로 >>K, +offset, BitSelector로 rho_idx({rb}b) 추출. "
            f"hough_ref.py 생성물 — 기대값은 같은 스크립트의 numpy 오라클이 SSOT. rgb_to_gray_kernel 패턴 차용."
        ),
        "circuits": [
            {
                "name": "rho_datapath",
                "io": {"in": ["ex", "ey", "theta"], "out": outs, "widths": widths},
                "components": comps,
            }
        ],
    }


def print_summary(c, cos_q, sin_q):
    print(
        f"=== Hough rho_datapath 스펙 R={c['R']} θ={c['N_THETA']} K={c['K']} (scale={c['scale']}) ==="
    )
    print(
        f"  좌표폭 xy_bits={c['xy_bits']}, theta_bits={c['theta_bits']}, lut_bits={c['lut_bits']} (cos_q∈[{min(cos_q)},{max(cos_q)}])"
    )
    print(
        f"  rho_pix∈[{c['rmin']},{c['rmax']}], offset=+{c['offset']}, N_RHO={c['n_rho']}, rho_bits={c['rho_bits']}"
    )
    print(f"  Multiplier width={c['lut_bits']}, product/adder width(pw)={c['pw']}")


def print_vectors(vectors, c):
    print("\n=== 기대 테스트 벡터 (오라클) — Java SimulateMain 대조용 ===")
    print(
        f"{'ex':>4} {'ey':>4} {'θ':>4} | {'cos_q':>6} {'sin_q':>6} | {'rho_scaled':>10} {'rho_pix':>8} | {'rho_idx':>7}"
    )
    for ex, ey, t, cq, sq, rs, rp, ri in vectors:
        print(f"{ex:>4} {ey:>4} {t:>4} | {cq:>6} {sq:>6} | {rs:>10} {rp:>8} | {ri:>7}")
    print("\n// Java 배열 (ex,ey,theta,expected_rho_idx):")
    triples = ", ".join(
        f"{{{ex},{ey},{t},{ri}}}" for (ex, ey, t, _, _, _, _, ri) in vectors
    )
    print(f"int[][] V = {{{triples}}};")


def main():
    sys.stdout.reconfigure(encoding="utf-8")
    ap = argparse.ArgumentParser()
    ap.add_argument("--R", type=int, default=DEV_SPEC["R"])
    ap.add_argument("--theta", type=int, default=DEV_SPEC["N_THETA"])
    ap.add_argument("--k", type=int, default=DEV_SPEC["K"])
    ap.add_argument("--out", default=OUT_DEFAULT)
    ap.add_argument("--emit-only", action="store_true")
    ap.add_argument("--debug", action="store_true")
    ap.add_argument(
        "--acc", default=None, help="누적 오라클 모드: 'ex,ey' 픽셀의 기대 셀값 출력"
    )
    ap.add_argument(
        "--passes", type=int, default=1, help="누적 투표 패스 수 (셀 기대값)"
    )
    ap.add_argument("--edges", default=None, help="D3 엣지셋: 'x,y;x,y;...'")
    ap.add_argument("--img", type=int, default=8, help="D3 정사각 이미지 한 변")
    ap.add_argument(
        "--emit-d3", dest="emit_d3", default=None, help="d3_vote.json 출력 경로"
    )
    ap.add_argument(
        "--detect", default=None, help="D4b 엣지셋: 'x,y;...' (vote→scan→argmax)"
    )
    ap.add_argument(
        "--emit-d4", dest="emit_d4", default=None, help="d4_detect.json 출력 경로"
    )
    ap.add_argument(
        "--phase1", action="store_true", help="PHASE1 엣지추출 쓰기루프 회로/오라클"
    )
    ap.add_argument(
        "--emit-p1", dest="emit_p1", default=None, help="d_phase1.json 출력 경로"
    )
    ap.add_argument(
        "--edgevote", action="store_true", help="STEP A EDGE→VOTE 통합 회로/오라클"
    )
    ap.add_argument(
        "--emit-ev", dest="emit_ev", default=None, help="d_edge_vote.json 출력 경로"
    )
    ap.add_argument(
        "--full", action="store_true", help="전체 3페이즈 image→Hough 검출 회로/오라클"
    )
    ap.add_argument(
        "--emit-full", dest="emit_full", default=None, help="d_hough.json 출력 경로"
    )
    ap.add_argument(
        "--imgw",
        type=int,
        default=P1_W,
        help="full/viz 입력이미지 한 변(=R, 2의 거듭제곱). 기본 8, 데모 256",
    )
    ap.add_argument(
        "--mem",
        action="store_true",
        help="full/viz ROM 비움(이미지는 Logisim Load Image로 .mem 주입). 큰 이미지 JSON 비대화 방지",
    )
    ap.add_argument(
        "--lines",
        action="store_true",
        help="full/viz 입력을 합성 다중직선(시연용)으로. 기본은 단일 수직엣지(테스트용)",
    )
    ap.add_argument(
        "--emit-mem",
        dest="emit_mem",
        default=None,
        help="시연용 .mem 이미지 출력 경로 (Logisim ROM Load Image용). 기본 합성 다중직선",
    )
    ap.add_argument(
        "--edge-img",
        dest="edge_img",
        action="store_true",
        help="--emit-mem 시 단일 수직엣지 이미지로(기본은 다중직선)",
    )
    ap.add_argument(
        "--viz", action="store_true", help="D5 검출+dual Video 시각화 회로/오라클"
    )
    ap.add_argument(
        "--emit-viz", dest="emit_viz", default=None, help="d_hough_viz.json 출력 경로"
    )
    run(ap.parse_args())


if __name__ == "__main__":
    main()
