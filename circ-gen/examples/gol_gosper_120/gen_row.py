"""Generate row.json for 120-cell wide row. Logisim BitWidth max is 64,
so a 120-cell row exposes TWO 60-bit packed signals (hi=cols 0..59,
lo=cols 60..119) instead of a single 120-bit one. Bit (SEG-1-col_local)
of each segment maps to its col, matching DotMatrix row-mode bit ordering.
Usage: python gen_row.py > row.json"""
import json
import sys

W = 120
SEG = 60   # bits per packed segment


def bit_in_hi(col):
    return SEG - 1 - col


def bit_in_lo(col):
    return W - 1 - col


def main():
    components = []
    components.append({
        "id": "const_dead", "type": "Constant", "width": 1, "value": 0,
        "ports": {"Out": "dead"},
    })

    def add_split(name, signal, lo_or_hi):
        sp_ports = {"Combined": signal}
        if lo_or_hi == "hi":
            for col in range(SEG):
                sp_ports[str(bit_in_hi(col))] = f"{name}_col_{col}"
        else:
            for col in range(SEG, W):
                sp_ports[str(bit_in_lo(col))] = f"{name}_col_{col}"
        components.append({
            "id": f"sp_{name}_{lo_or_hi}",
            "type": "Splitter",
            "width": SEG,
            "ports": sp_ports,
        })

    for name, sig_hi, sig_lo in [
        ("n",  "n_row_hi",    "n_row_lo"),
        ("s",  "s_row_hi",    "s_row_lo"),
        ("lv", "load_val_hi", "load_val_lo"),
    ]:
        add_split(name, sig_hi, "hi")
        add_split(name, sig_lo, "lo")

    sp_q_hi = {"Combined": "q_row_hi"}
    for col in range(SEG):
        sp_q_hi[str(bit_in_hi(col))] = f"q_col_{col}"
    components.append({
        "id": "sp_q_hi", "type": "Splitter", "width": SEG, "ports": sp_q_hi,
    })

    sp_q_lo = {"Combined": "q_row_lo"}
    for col in range(SEG, W):
        sp_q_lo[str(bit_in_lo(col))] = f"q_col_{col}"
    components.append({
        "id": "sp_q_lo", "type": "Splitter", "width": SEG, "ports": sp_q_lo,
    })

    for col in range(W):
        def neighbor(prefix, dc):
            target_col = col + dc
            if target_col < 0 or target_col >= W:
                return "dead"
            return f"{prefix}_{target_col}"

        components.append({
            "id": f"c_{col}",
            "type": "SUBCIRCUIT",
            "of": "cell",
            "layout": {"x": col, "y": 0},
            "ports": {
                "n_nw": neighbor("n_col", -1),
                "n_n":  neighbor("n_col",  0),
                "n_ne": neighbor("n_col",  1),
                "n_w":  neighbor("q_col", -1),
                "n_e":  neighbor("q_col",  1),
                "n_sw": neighbor("s_col", -1),
                "n_s":  neighbor("s_col",  0),
                "n_se": neighbor("s_col",  1),
                "clk":  "clk",
                "rst":  "rst",
                "load": "load_en",
                "load_val": f"lv_col_{col}",
                "q": f"q_col_{col}",
            },
        })

    netlist = {
        "main": "row",
        "imports": ["cell.json"],
        "circuits": [{
            "name": "row",
            "io": {
                "in": [
                    "n_row_hi", "n_row_lo",
                    "s_row_hi", "s_row_lo",
                    "clk", "rst", "load_en",
                    "load_val_hi", "load_val_lo",
                ],
                "out": ["q_row_hi", "q_row_lo"],
                "widths": {
                    "n_row_hi": SEG, "n_row_lo": SEG,
                    "s_row_hi": SEG, "s_row_lo": SEG,
                    "load_val_hi": SEG, "load_val_lo": SEG,
                    "q_row_hi": SEG, "q_row_lo": SEG,
                },
            },
            "components": components,
        }],
    }

    json.dump(netlist, sys.stdout, indent=2, ensure_ascii=False)
    sys.stdout.write("\n")


if __name__ == "__main__":
    main()
