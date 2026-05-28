"""Generate L2.json. Net naming: q_{i}_{j} for board-local 10x10 coords;
'm' prefix encodes negative boundary index (e.g. q_m1_5 = row -1, col 5)
so net names are valid identifiers. Usage: python gen_L2.py > L2.json"""
import json
import sys


def coord(i):
    """Encode int coord as net-name component. -1 -> 'm1', else str(i)."""
    return f"m{-i}" if i < 0 else str(i)


def q_net(i, j):
    return f"q_{coord(i)}_{coord(j)}"


def l1_ports(R, C):
    """Build the ports map for one L1_RC instance.
    Maps L1's 12 external neighbor inputs + 4 q outputs + 4 lv inputs + clk/rst/load
    onto board-local 10x10 net names. Cells inside this L1 are at
    rows (2R, 2R+1) and cols (2C, 2C+1).
    """
    r_top = 2*R - 1     # row above this L1
    r_bot = 2*R + 2     # row below
    r_a   = 2*R         # this L1's upper row
    r_b   = 2*R + 1     # this L1's lower row
    c_lf  = 2*C - 1     # col left of this L1
    c_rt  = 2*C + 2     # col right
    c_a   = 2*C         # left col inside
    c_b   = 2*C + 1     # right col inside

    return {
        "nw": q_net(r_top, c_lf),
        "n0": q_net(r_top, c_a),
        "n1": q_net(r_top, c_b),
        "ne": q_net(r_top, c_rt),
        "w0": q_net(r_a,   c_lf),
        "e0": q_net(r_a,   c_rt),
        "w1": q_net(r_b,   c_lf),
        "e1": q_net(r_b,   c_rt),
        "sw": q_net(r_bot, c_lf),
        "s0": q_net(r_bot, c_a),
        "s1": q_net(r_bot, c_b),
        "se": q_net(r_bot, c_rt),
        "clk":  "clk",
        "rst":  "rst",
        "load": "load",
        "lv_00": "lv_const0",
        "lv_01": "lv_const0",
        "lv_10": "lv_const0",
        "lv_11": "lv_const0",
        "q_00": q_net(r_a, c_a),
        "q_01": q_net(r_a, c_b),
        "q_10": q_net(r_b, c_a),
        "q_11": q_net(r_b, c_b),
    }


def main():
    # ── IO definition ──
    io_in = []
    # top boundary row (i = -1), cols -1 .. 10  (12 ports)
    for j in [-1] + list(range(10)) + [10]:
        io_in.append(q_net(-1, j))
    # bottom boundary row (i = 10), cols -1 .. 10  (12 ports)
    for j in [-1] + list(range(10)) + [10]:
        io_in.append(q_net(10, j))
    # left boundary col (j = -1), rows 0 .. 9  (10 ports)
    for i in range(10):
        io_in.append(q_net(i, -1))
    # right boundary col (j = 10), rows 0 .. 9  (10 ports)
    for i in range(10):
        io_in.append(q_net(i, 10))
    io_in += ["clk", "rst", "load"]

    # IO optimization: only expose perimeter cells (rows 0/9, cols 0/9).
    # Internal cells (rows 1..8, cols 1..8) are only consumed by neighbors
    # within this same L2, so their Q stays as an internal net.
    io_out = []
    for i in range(10):
        for j in range(10):
            on_perimeter = (i == 0 or i == 9 or j == 0 or j == 9)
            if on_perimeter:
                io_out.append(q_net(i, j))

    components = []
    components.append({
        "id": "const0", "type": "Constant", "width": 1, "value": 0,
        "ports": {"Out": "lv_const0"}
    })

    for R in range(5):
        for C in range(5):
            components.append({
                "id": f"L1_{R}_{C}",
                "type": "SUBCIRCUIT",
                "of": "L1",
                "layout": {"x": C, "y": R},
                "ports": l1_ports(R, C),
            })

    # DotMatrix row-mode bit 0 = visual rightmost, so bit (9-b) = col b.
    for a in range(10):
        sp_ports = {"Combined": f"row_{a}_sig"}
        for b in range(10):
            bit = 9 - b
            sp_ports[str(bit)] = q_net(a, b)
        components.append({
            "id": f"sp_row_{a}",
            "type": "Splitter",
            "width": 10,
            "ports": sp_ports,
        })

    dm_ports = {f"Row{a}": f"row_{a}_sig" for a in range(10)}
    components.append({
        "id": "dm",
        "type": "DotMatrix",
        "cols": 10, "rows": 10, "input_type": "row",
        "ports": dm_ports,
    })

    netlist = {
        "main": "L2",
        "imports": ["L1.json"],
        "circuits": [
            {
                "name": "L2",
                "io": {"in": io_in, "out": io_out},
                "components": components,
            }
        ],
    }

    json.dump(netlist, sys.stdout, indent=2, ensure_ascii=False)
    sys.stdout.write("\n")


if __name__ == "__main__":
    main()
