"""Generate main.json. 60 row instances + 60x60 DotMatrix + Gosper Glider
Gun init pattern hardcoded as 60-bit Constants (one per non-empty board row).
Bit (59-col) of load_val_row maps to lv_col inside each row (matches
DotMatrix row-mode: bit 0 = visual rightmost). Empty rows tie load_val to
dead_60 to save Constant parts. Usage: python gen_main.py > main.json"""
import json
import sys

H = 60
W = 60

GOSPER_GUN = {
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


def row_pattern_value(r):
    if r not in GOSPER_GUN:
        return 0
    v = 0
    for col in GOSPER_GUN[r]:
        v |= 1 << (W - 1 - col)
    return v


def main():
    components = []
    components.append({
        "id": "const_dead_60", "type": "Constant", "width": W, "value": 0,
        "ports": {"Out": "dead_60"},
    })

    for r, cols in GOSPER_GUN.items():
        components.append({
            "id": f"lv_const_{r}", "type": "Constant", "width": W,
            "value": row_pattern_value(r),
            "ports": {"Out": f"lv_row_{r}"},
        })

    for r in range(H):
        n_sig = "dead_60" if r == 0     else f"q_row_{r - 1}"
        s_sig = "dead_60" if r == H - 1 else f"q_row_{r + 1}"
        lv_sig = f"lv_row_{r}" if r in GOSPER_GUN else "dead_60"
        components.append({
            "id": f"row_{r}",
            "type": "SUBCIRCUIT",
            "of": "row",
            "layout": {"x": 0, "y": r},
            "ports": {
                "n_row":    n_sig,
                "s_row":    s_sig,
                "clk":      "clk",
                "rst":      "rst",
                "load_en":  "load_en",
                "load_val": lv_sig,
                "q_row":    f"q_row_{r}",
            },
        })

    dm_ports = {f"Row{r}": f"q_row_{r}" for r in range(H)}
    components.append({
        "id": "dm", "type": "DotMatrix",
        "cols": W, "rows": H, "input_type": "row",
        "ports": dm_ports,
    })

    widths = {f"q_row_{r}": W for r in range(H)}
    widths["dead_60"] = W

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
