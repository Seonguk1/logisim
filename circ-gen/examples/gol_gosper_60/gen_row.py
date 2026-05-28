"""Generate row.json. 60 cells = 1 row. Multi-bit packed signals (60-bit)
for n_row / s_row / q_row / load_val. Splitter bit (59-b) <-> col b
(matches DotMatrix row-mode where bit 0 = visual rightmost).
Usage: python gen_row.py > row.json"""
import json
import sys

W = 60


def bit_of(col):
    return W - 1 - col


def main():
    components = []
    components.append({
        "id": "const_dead", "type": "Constant", "width": 1, "value": 0,
        "ports": {"Out": "dead"},
    })

    for prefix, signal in [("n_col", "n_row"), ("s_col", "s_row"), ("lv", "load_val")]:
        sp_ports = {"Combined": signal}
        for col in range(W):
            sp_ports[str(bit_of(col))] = f"{prefix}_{col}"
        components.append({
            "id": f"sp_{prefix}",
            "type": "Splitter",
            "width": W,
            "ports": sp_ports,
        })

    sp_q = {"Combined": "q_row"}
    for col in range(W):
        sp_q[str(bit_of(col))] = f"q_col_{col}"
    components.append({
        "id": "sp_q", "type": "Splitter", "width": W,
        "ports": sp_q,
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
                "load_val": f"lv_{col}",
                "q": f"q_col_{col}",
            },
        })

    netlist = {
        "main": "row",
        "imports": ["cell.json"],
        "circuits": [{
            "name": "row",
            "io": {
                "in": ["n_row", "s_row", "clk", "rst", "load_en", "load_val"],
                "out": ["q_row"],
                "widths": {
                    "n_row": W, "s_row": W, "load_val": W, "q_row": W,
                },
            },
            "components": components,
        }],
    }

    json.dump(netlist, sys.stdout, indent=2, ensure_ascii=False)
    sys.stdout.write("\n")


if __name__ == "__main__":
    main()
