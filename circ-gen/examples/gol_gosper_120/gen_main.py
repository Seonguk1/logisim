"""Generate main.json for 120x120. Each row exposes two 60-bit segments
(hi=cols 0..59, lo=cols 60..119). 4 DotMatrix in 2x2 grid (TL/TR/BL/BR)
each shows 60x60 quadrant. Gosper Gun shifted to cols 60..95 (= lo only)
so we only need lo Constants per row; hi ties to dead_60.
Usage: python gen_main.py > main.json"""
import json
import sys

H = 120
W = 120
SEG = 60
COL_OFFSET = 60  # Gosper Gun column shift so all alive cells land in lo

GOSPER_GUN_BASE = {
    1: [24],
    2: [22, 24],
    3: [12, 13, 20, 21, 34, 35],
    4: [11, 15, 20, 21, 34, 35],
    5: [0, 1, 10, 16, 20, 21],
    6: [0, 1, 10, 14, 16, 17, 22, 24],
    7: [10, 16, 24],
    8: [11, 15],
    9: [12, 13],
}
GOSPER_GUN = {
    r: [c + COL_OFFSET for c in cols] for r, cols in GOSPER_GUN_BASE.items()
}


def row_pattern_lo(r):
    if r not in GOSPER_GUN:
        return 0
    v = 0
    for col in GOSPER_GUN[r]:
        if col >= SEG:
            v |= 1 << (W - 1 - col)
    return v


def main():
    components = []
    components.append({
        "id": "const_dead_60", "type": "Constant", "width": SEG, "value": 0,
        "ports": {"Out": "dead_60"},
    })

    for r in GOSPER_GUN:
        components.append({
            "id": f"lv_const_{r}_lo", "type": "Constant", "width": SEG,
            "value": row_pattern_lo(r),
            "ports": {"Out": f"lv_row_{r}_lo"},
        })

    for r in range(H):
        n_hi = "dead_60" if r == 0     else f"q_row_{r - 1}_hi"
        n_lo = "dead_60" if r == 0     else f"q_row_{r - 1}_lo"
        s_hi = "dead_60" if r == H - 1 else f"q_row_{r + 1}_hi"
        s_lo = "dead_60" if r == H - 1 else f"q_row_{r + 1}_lo"
        lv_lo = f"lv_row_{r}_lo" if r in GOSPER_GUN else "dead_60"
        components.append({
            "id": f"row_{r}",
            "type": "SUBCIRCUIT",
            "of": "row",
            "layout": {"x": 0, "y": r},
            "ports": {
                "n_row_hi":    n_hi,
                "n_row_lo":    n_lo,
                "s_row_hi":    s_hi,
                "s_row_lo":    s_lo,
                "clk":         "clk",
                "rst":         "rst",
                "load_en":     "load_en",
                "load_val_hi": "dead_60",
                "load_val_lo": lv_lo,
                "q_row_hi":    f"q_row_{r}_hi",
                "q_row_lo":    f"q_row_{r}_lo",
            },
        })

    for label, row_start, col_seg, layout_x, layout_y in [
        ("TL", 0,  "hi", 0, 0),
        ("TR", 0,  "lo", 1, 0),
        ("BL", 60, "hi", 0, 1),
        ("BR", 60, "lo", 1, 1),
    ]:
        dm_ports = {}
        for i in range(60):
            board_row = row_start + i
            dm_ports[f"Row{i}"] = f"q_row_{board_row}_{col_seg}"
        components.append({
            "id": f"dm_{label}",
            "type": "DotMatrix",
            "cols": 60, "rows": 60, "input_type": "row",
            "layout": {"x": layout_x, "y": layout_y},
            "ports": dm_ports,
        })

    netlist = {
        "main": "main",
        "imports": ["row.json"],
        "circuits": [{
            "name": "main",
            "io": {
                "in": ["clk", "rst", "load_en"],
                "out": [],
            },
            "components": components,
        }],
    }

    json.dump(netlist, sys.stdout, indent=2, ensure_ascii=False)
    sys.stdout.write("\n")


if __name__ == "__main__":
    main()
