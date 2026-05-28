"""Generate L3.json. Off-board cells (row<0, row>=60, col<0, col>=60) all
tie to the single 'dead' net driven by Constant(0), so dead-pad boundary
costs one wire instead of one per edge cell. Usage: python gen_L3.py > L3.json"""
import json
import sys


def coord(i):
    return f"m{-i}" if i < 0 else str(i)


def global_q_net(i, j):
    """Global cell Q net. Anything off-board ties to 'dead' (= const 0)."""
    if i < 0 or i >= 60 or j < 0 or j >= 60:
        return "dead"
    return f"q_{i}_{j}"


def l2_ports(R, C):
    """Map every L2 IO port (board-local coords 0..9, m1, 10) to L3-global net.
    L2_RC covers board cells (10R..10R+9, 10C..10C+9).
    """
    ports = {}

    # top boundary row (L2 local row = -1)
    for j_local in [-1] + list(range(10)) + [10]:
        l2_port = f"q_{coord(-1)}_{coord(j_local)}"
        ports[l2_port] = global_q_net(10*R - 1, 10*C + j_local)

    # bottom boundary row (L2 local row = 10)
    for j_local in [-1] + list(range(10)) + [10]:
        l2_port = f"q_{coord(10)}_{coord(j_local)}"
        ports[l2_port] = global_q_net(10*R + 10, 10*C + j_local)

    # left boundary col (L2 local col = -1), rows 0..9
    for i_local in range(10):
        l2_port = f"q_{coord(i_local)}_{coord(-1)}"
        ports[l2_port] = global_q_net(10*R + i_local, 10*C - 1)

    # right boundary col (L2 local col = 10), rows 0..9
    for i_local in range(10):
        l2_port = f"q_{coord(i_local)}_{coord(10)}"
        ports[l2_port] = global_q_net(10*R + i_local, 10*C + 10)

    # interior cells (output ports of L2). Only the perimeter cells
    # (rows 0/9, cols 0/9 of L2-local coords) are exposed; internal
    # 8x8 = 64 cells stay inside L2 as internal nets.
    for a in range(10):
        for b in range(10):
            on_perimeter = (a == 0 or a == 9 or b == 0 or b == 9)
            if on_perimeter:
                l2_port = f"q_{a}_{b}"
                ports[l2_port] = global_q_net(10*R + a, 10*C + b)

    ports["clk"]  = "clk"
    ports["rst"]  = "rst"
    ports["load"] = "load"
    return ports


def main():
    components = []
    components.append({
        "id": "const_dead", "type": "Constant", "width": 1, "value": 0,
        "ports": {"Out": "dead"}
    })

    for R in range(6):
        for C in range(6):
            components.append({
                "id": f"L2_{R}_{C}",
                "type": "SUBCIRCUIT",
                "of": "L2",
                "layout": {"x": C, "y": R},
                "ports": l2_ports(R, C),
            })

    netlist = {
        "main": "main",
        "imports": ["L2.json"],
        "circuits": [
            {
                "name": "main",
                "io": {"in": ["clk", "rst", "load"], "out": []},
                "components": components,
            }
        ],
    }

    json.dump(netlist, sys.stdout, indent=2, ensure_ascii=False)
    sys.stdout.write("\n")


if __name__ == "__main__":
    main()
