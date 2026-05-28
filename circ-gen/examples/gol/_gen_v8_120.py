"""Generate 3-level [8, 3, 5] hierarchy for 120x120 GoL.

Hierarchy: grid_120 → row_group_24 → row_group_8 → cell_row_120 → cell_pair2

Counts:
  - row_group_8  : 8 cellrow_120 + per-row gating (24) + Splitter + 4 wrap BUFFER
  - row_group_24 : 3 row_group_8 + Splitters (3) + 4 wrap BUFFER
  - grid_120     : 5 row_group_24 + Splitters (5) + decoder + wrap

Expected one-screen max: ~260 components in row_group_8 (smallest leaf-side block).
"""

import json
import os
from collections import OrderedDict

# ─── row_group_8.json ─────────────────────────────────────────────
def gen_row_group_8():
    comps = []

    # Splitter for 8-bit row_sel_bus
    sp = OrderedDict([
        ("id", "sp_row_sel"),
        ("type", "Splitter"),
        ("width", 8),
        ("ports", OrderedDict([("Combined", "row_sel_bus")] +
                              [(str(i), f"row_sel_{i}") for i in range(8)])),
    ])
    comps.append(sp)

    # 4 wrap aliases (60-bit BUFFER)
    comps.append(OrderedDict([("id","buf_n_top_hi"),("type","BUFFER"),("width",60),
                              ("in",["n_row_top_hi"]),("out","q_row_-1_hi")]))
    comps.append(OrderedDict([("id","buf_n_top_lo"),("type","BUFFER"),("width",60),
                              ("in",["n_row_top_lo"]),("out","q_row_-1_lo")]))
    comps.append(OrderedDict([("id","buf_s_bot_hi"),("type","BUFFER"),("width",60),
                              ("in",["s_row_bot_hi"]),("out","q_row_8_hi")]))
    comps.append(OrderedDict([("id","buf_s_bot_lo"),("type","BUFFER"),("width",60),
                              ("in",["s_row_bot_lo"]),("out","q_row_8_lo")]))

    # Per-row gating (foreach)
    comps.append(OrderedDict([
        ("foreach", {"r":[0,8]}),
        ("template", OrderedDict([
            ("id","and_load_{r}"), ("type","AND"), ("auto_layout","2d"),
            ("in",["load_en","row_sel_{r}"]), ("out","load_en_r{r}"),
        ])),
    ]))
    comps.append(OrderedDict([
        ("foreach", {"r":[0,8]}),
        ("template", OrderedDict([
            ("id","or_clken_{r}"), ("type","OR"), ("auto_layout","2d"),
            ("in",["not_load_en","row_sel_{r}"]), ("out","clk_enable_r{r}"),
        ])),
    ]))
    comps.append(OrderedDict([
        ("foreach", {"r":[0,8]}),
        ("template", OrderedDict([
            ("id","and_clk_{r}"), ("type","AND"), ("auto_layout","2d"),
            ("in",["clk_cell","clk_enable_r{r}"]), ("out","clk_row_local_{r}"),
        ])),
    ]))

    # 8 cellrow_120 instances (foreach)
    comps.append(OrderedDict([
        ("foreach", {"r":[0,8]}),
        ("template", OrderedDict([
            ("id","cellrow_{r}"),
            ("type","SUBCIRCUIT"),
            ("of","cell_row_120"),
            ("auto_layout","2d"),
            ("ports", OrderedDict([
                ("n_row_hi","q_row_{r-1}_hi"),
                ("n_row_lo","q_row_{r-1}_lo"),
                ("s_row_hi","q_row_{r+1}_hi"),
                ("s_row_lo","q_row_{r+1}_lo"),
                ("clk","clk_row_local_{r}"),
                ("rst","rst"),
                ("load_en","load_en_r{r}"),
                ("load_val_hi","load_val_hi"),
                ("load_val_lo","load_val_lo"),
                ("q_row_hi","q_row_{r}_hi"),
                ("q_row_lo","q_row_{r}_lo"),
            ])),
        ])),
    ]))

    # io
    io_in = ["clk_cell","not_load_en","rst","load_en","load_val_hi","load_val_lo",
             "row_sel_bus","n_row_top_hi","n_row_top_lo","s_row_bot_hi","s_row_bot_lo"]
    widths = {"load_val_hi":60,"load_val_lo":60,"row_sel_bus":8,
              "n_row_top_hi":60,"n_row_top_lo":60,"s_row_bot_hi":60,"s_row_bot_lo":60}
    io_out = []
    for r in range(8):
        for half in ("hi","lo"):
            io_out.append(f"q_row_{r}_{half}")
            widths[f"q_row_{r}_{half}"] = 60

    return OrderedDict([
        ("_comment","row_group_8: Level 1 of 3-level [8,3,5] hierarchy. 8 cellrow_120 + per-row gating."),
        ("name","row_group_8_lib"),
        ("imports",["./cell_row_120_v4.json"]),
        ("circuits", [OrderedDict([
            ("name","row_group_8"),
            ("io", OrderedDict([("in",io_in),("out",io_out),("widths",widths)])),
            ("components", comps),
        ])]),
    ])


# ─── row_group_24.json ─────────────────────────────────────────────
# 3 row_group_8 stacked. Inner wrap aliases let row_group_8_i connect to its
# neighbors via the same naming pattern.
def gen_row_group_24():
    comps = []

    # 1 Splitter exposes 24-bit row_sel_bus → row_sel_0..23 (individual 1-bit nets)
    comps.append(OrderedDict([
        ("id","sp_row_sel_unpack"),
        ("type","Splitter"),
        ("width", 24),
        ("ports", OrderedDict(
            [("Combined","row_sel_bus")] +
            [(str(b), f"row_sel_{b}") for b in range(24)]
        )),
    ]))
    # 3 bundle Splitters re-pack row_sel_{i*8..i*8+7} → row_sel_inner_bus_{i} (8-bit each)
    for i in range(3):
        comps.append(OrderedDict([
            ("id", f"sp_bundle_inner_{i}"),
            ("type", "Splitter"),
            ("width", 8),
            ("ports", OrderedDict(
                [("Combined", f"row_sel_inner_bus_{i}")] +
                [(str(b), f"row_sel_{i*8 + b}") for b in range(8)]
            )),
        ]))

    # 4 wrap aliases for outer neighbors
    comps.append(OrderedDict([("id","buf_outer_n_hi"),("type","BUFFER"),("width",60),
                              ("in",["n_row_top_hi"]),("out","q_row_-1_hi")]))
    comps.append(OrderedDict([("id","buf_outer_n_lo"),("type","BUFFER"),("width",60),
                              ("in",["n_row_top_lo"]),("out","q_row_-1_lo")]))
    comps.append(OrderedDict([("id","buf_outer_s_hi"),("type","BUFFER"),("width",60),
                              ("in",["s_row_bot_hi"]),("out","q_row_24_hi")]))
    comps.append(OrderedDict([("id","buf_outer_s_lo"),("type","BUFFER"),("width",60),
                              ("in",["s_row_bot_lo"]),("out","q_row_24_lo")]))

    # 3 row_group_8 instances (manual since boundary semantics differ per index)
    for g in range(3):
        ports = OrderedDict()
        ports["clk_cell"]    = "clk_cell"
        ports["not_load_en"] = "not_load_en"
        ports["rst"]         = "rst"
        ports["load_en"]     = "load_en"
        ports["load_val_hi"] = "load_val_hi"
        ports["load_val_lo"] = "load_val_lo"
        ports["row_sel_bus"] = f"row_sel_inner_bus_{g}"
        ports["n_row_top_hi"] = f"q_row_{g*8 - 1}_hi"   # g=0 → q_row_-1_hi
        ports["n_row_top_lo"] = f"q_row_{g*8 - 1}_lo"
        ports["s_row_bot_hi"] = f"q_row_{(g+1)*8}_hi"   # g=2 → q_row_24_hi
        ports["s_row_bot_lo"] = f"q_row_{(g+1)*8}_lo"
        for sub in range(8):
            ports[f"q_row_{sub}_hi"] = f"q_row_{g*8 + sub}_hi"
            ports[f"q_row_{sub}_lo"] = f"q_row_{g*8 + sub}_lo"
        inst = OrderedDict([
            ("id", f"row_grp_8_{g}"),
            ("type","SUBCIRCUIT"),
            ("of","row_group_8"),
            ("auto_layout","2d"),
            ("ports", ports),
        ])
        comps.append(inst)

    # io
    io_in = ["clk_cell","not_load_en","rst","load_en","load_val_hi","load_val_lo",
             "row_sel_bus","n_row_top_hi","n_row_top_lo","s_row_bot_hi","s_row_bot_lo"]
    widths = {"load_val_hi":60,"load_val_lo":60,"row_sel_bus":24,
              "n_row_top_hi":60,"n_row_top_lo":60,"s_row_bot_hi":60,"s_row_bot_lo":60}
    io_out = []
    for r in range(24):
        for half in ("hi","lo"):
            io_out.append(f"q_row_{r}_{half}")
            widths[f"q_row_{r}_{half}"] = 60

    return OrderedDict([
        ("_comment","row_group_24: Level 2 of 3-level [8,3,5] hierarchy. 3 row_group_8 stacked vertically."),
        ("name","row_group_24_lib"),
        ("imports",["./row_group_8.json"]),
        ("circuits", [OrderedDict([
            ("name","row_group_24"),
            ("io", OrderedDict([("in",io_in),("out",io_out),("widths",widths)])),
            ("components", comps),
        ])]),
    ])


# ─── grid_120_v8.json ─────────────────────────────────────────────
# 5 row_group_24 stacked. Reuses v5's address decoder + wrap BUFFER unchanged.
def gen_grid_120_v8():
    # Load v5 to reuse decoder + wrap + splitters
    with open('grid_120_v5.json','r',encoding='utf-8') as f:
        v5 = json.load(f, object_pairs_hook=OrderedDict)

    new_comps = []
    for c in v5['circuits'][0]['components']:
        # Skip gating foreach (template list with and_load_)
        if 'foreach' in c and isinstance(c.get('template'), list):
            tmpl = c['template']
            if tmpl and tmpl[0].get('id','').startswith('and_load_'):
                continue
        # Skip cellrow foreach
        if 'foreach' in c and isinstance(c.get('template'), dict):
            if c['template'].get('id','').startswith('cellrow_') and c['template'].get('of') == 'cell_row_120':
                continue
        # Skip the cell_row_120 comment marker
        if isinstance(c, dict) and set(c.keys()) == {'_comment'} and 'cell_row_120 instances' in c.get('_comment',''):
            continue
        new_comps.append(c)

    # Section marker
    new_comps.append({"_comment":"v8: 5 Splitters bundle row_sel into 24-bit buses for row_group_24 inputs."})

    # 5 Splitters: row_sel_{g*24+0..23} → row_sel_bus_l2_g{g}
    for g in range(5):
        ports = OrderedDict([("Combined", f"row_sel_bus_l2_g{g}")])
        for i in range(24):
            ports[str(i)] = f"row_sel_{g*24 + i}"
        sp = OrderedDict([
            ("id", f"sp_row_sel_l2_g{g}"),
            ("type", "Splitter"),
            ("width", 24),
            ("ports", ports),
        ])
        new_comps.append(sp)

    # Section marker
    new_comps.append({"_comment":"5 row_group_24 instances. Each holds 24 cellrow (3 row_group_8 × 8 cellrow)."})

    # 5 row_group_24 instances
    for g in range(5):
        ports = OrderedDict()
        ports["clk_cell"]    = "clk_cell"
        ports["not_load_en"] = "not_load_en"
        ports["rst"]         = "rst"
        ports["load_en"]     = "load_en"
        ports["load_val_hi"] = "load_row_vec_hi"
        ports["load_val_lo"] = "load_row_vec_lo"
        ports["row_sel_bus"] = f"row_sel_bus_l2_g{g}"
        ports["n_row_top_hi"] = f"q_row{g*24 - 1}_hi"   # g=0 → q_row-1_hi (wrap, BUFFER exists)
        ports["n_row_top_lo"] = f"q_row{g*24 - 1}_lo"
        ports["s_row_bot_hi"] = f"q_row{(g+1)*24}_hi"   # g=4 → q_row120_hi (wrap)
        ports["s_row_bot_lo"] = f"q_row{(g+1)*24}_lo"
        for sub in range(24):
            ports[f"q_row_{sub}_hi"] = f"q_row{g*24 + sub}_hi"
            ports[f"q_row_{sub}_lo"] = f"q_row{g*24 + sub}_lo"
        inst = OrderedDict([
            ("id", f"row_grp_24_{g}"),
            ("type","SUBCIRCUIT"),
            ("of","row_group_24"),
            ("auto_layout","2d"),
            ("ports", ports),
        ])
        new_comps.append(inst)

    v5['_comment'] = (
        "grid_120 v8: 3-level [8,3,5] hierarchy. 5 row_group_24 + decoder + wrap. "
        "row_group_24 contains 3 row_group_8 + Splitters. row_group_8 contains 8 cellrow + gating. "
        "Each level's circuit body should be small (~50-260 components) for fast GUI."
    )
    v5['name'] = 'grid_120_v8_lib'
    v5['imports'] = ['./row_group_24.json']
    v5['circuits'][0]['components'] = new_comps
    return v5


# ─── m11_gosper_120_v8.json (entry) ─────────────────────────────────
def gen_m11_v8():
    with open('m11_gosper_120_v5.json','r',encoding='utf-8') as f:
        m11 = json.load(f, object_pairs_hook=OrderedDict)
    m11['_comment'] = (
        "120x120 v8: 3-level [8,3,5] hierarchy. grid_120 → row_group_24 → row_group_8 → cell_row_120 → cell_pair2. "
        "Goal: open in Logisim GUI within seconds, max one-screen components ~260."
    )
    m11['name'] = 'm11_gosper_120_v8'
    m11['imports'] = [
        './cell_pair2.json',
        './cell_row_120_v4.json',
        './row_group_8.json',
        './row_group_24.json',
        './grid_120_v8.json',
        './pattern_rom_big_120_hi.json',
        './pattern_rom_big_120_lo.json',
        './controller_big_120.json',
    ]
    return m11


# ─── Write all four ─────────────────────────────────────────────
for name, data in [
    ('row_group_8.json', gen_row_group_8()),
    ('row_group_24.json', gen_row_group_24()),
    ('grid_120_v8.json', gen_grid_120_v8()),
    ('m11_gosper_120_v8.json', gen_m11_v8()),
]:
    with open(name,'w',encoding='utf-8') as f:
        json.dump(data, f, ensure_ascii=False, indent=2)
    print(f'{name}: {os.path.getsize(name)} bytes')
