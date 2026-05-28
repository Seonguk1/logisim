"""Generate cell_row_120_v5.json + m11_gosper_120_v7.json.

v7 = v6 grid_120 (10x row_group_12) + v5 cell_row_120 (12x col_group).
col_group bundles 5 cell_pair2 = 10 cells; cell_row hosts 12 col_groups
(6 hi + 6 lo) instead of 60 direct cell_pair2 instances.

Expected: cell_row_120 .circ <comp> count drops from 1464 to ~700 (~55%).
Also drops sp_lv_hi/lo splitters (dead code: lv_col_* never consumed).
"""

import json
import os
from collections import OrderedDict

# ---------- cell_row_120_v5 ----------

c = OrderedDict()
c['name'] = 'cell_row_120'
c['io'] = OrderedDict([
    ('in',  ['n_row_hi','n_row_lo','s_row_hi','s_row_lo',
             'clk','rst','load_en','load_val_hi','load_val_lo']),
    ('out', ['q_row_hi','q_row_lo']),
    ('widths', OrderedDict([
        ('n_row_hi',60),('n_row_lo',60),('s_row_hi',60),('s_row_lo',60),
        ('load_val_hi',60),('load_val_lo',60),
        ('q_row_hi',60),('q_row_lo',60)
    ]))
])

comps = []

# Constant (En = 1 for Registers)
comps.append(OrderedDict([('id','hic'),('type','Constant'),('value',1),('width',1),
                          ('ports', OrderedDict([('Out','const_hi')]))]))

# Input splitters: n_row_hi/lo → n_col_X (cols 0..59 hi, 60..119 lo)
def make_splitter(sid, combined, col_prefix, base_col):
    """base_col is the col index at Splitter bit 0. Splitter bit k → col (base_col - k)."""
    sp = OrderedDict()
    sp['id'] = sid
    sp['type'] = 'Splitter'
    sp['width'] = 60
    ports = OrderedDict([('Combined', combined)])
    for k in range(60):
        ports[str(k)] = f'{col_prefix}{base_col - k}'
    sp['ports'] = ports
    return sp

# sp_n_hi: bit 0 = n_col_59, bit 59 = n_col_0 (matches v4 convention)
comps.append(make_splitter('sp_n_hi', 'n_row_hi', 'n_col_', 59))
comps.append(make_splitter('sp_n_lo', 'n_row_lo', 'n_col_', 119))
comps.append(make_splitter('sp_s_hi', 's_row_hi', 's_col_', 59))
comps.append(make_splitter('sp_s_lo', 's_row_lo', 's_col_', 119))
comps.append(make_splitter('sp_q_hi', 'q_row_hi', 'q_int_', 59))
comps.append(make_splitter('sp_q_lo', 'q_row_lo', 'q_int_', 119))

# Wrap BUFFERs: col -1 wraps from col 119, col 120 wraps from col 0
for direction in ['n','s']:
    comps.append(OrderedDict([('id', f'buf_{direction}_west'), ('type','BUFFER'),
                              ('in',[f'{direction}_col_119']), ('out', f'{direction}_col_-1')]))
    comps.append(OrderedDict([('id', f'buf_{direction}_east'), ('type','BUFFER'),
                              ('in',[f'{direction}_col_0']), ('out', f'{direction}_col_120')]))
comps.append(OrderedDict([('id','buf_q_west'),('type','BUFFER'),
                          ('in',['q_int_119']),('out','q_int_-1')]))
comps.append(OrderedDict([('id','buf_q_east'),('type','BUFFER'),
                          ('in',['q_int_0']),('out','q_int_120')]))

# 12 col_group instances: 6 hi + 6 lo
# Each col_group_g covers 10 cells in window cols [base..base+11].
# hi: g=0..5 covers cells [50-10g..59-10g], window cols [49-10g..60-10g]
# lo: g=0..5 covers cells [110-10g..119-10g], window cols [109-10g..120-10g]
comps.append({"_comment": "12 col_group instances (6 hi + 6 lo) replace 60 cell_pair2 instances. Each col_group hosts 5 cell_pair2 internally."})

def emit_col_group(side, g):
    """side: 'hi' or 'lo'. g: 0..5."""
    if side == 'hi':
        base = 49 - 10 * g  # leftmost col of group's window
        pairout_prefix = 'pairout_hi_'
    else:
        base = 109 - 10 * g
        pairout_prefix = 'pairout_lo_'
    inst = OrderedDict()
    inst['id'] = f'cg_{side}_{g}'
    inst['type'] = 'SUBCIRCUIT'
    inst['of'] = 'col_group'
    inst['auto_layout'] = '2d'
    ports = OrderedDict()
    # n_0..n_11, s_0..s_11, q_0..q_11
    for k in range(12):
        ports[f'n_{k}'] = f'n_col_{base + k}'
        ports[f's_{k}'] = f's_col_{base + k}'
        ports[f'q_{k}'] = f'q_int_{base + k}'
    # 5 pair outputs. pair_K (K=0..4 inside col_group) corresponds to v4's pair_hi_(5g+K)
    # which feeds sp_dn_hi slot (5g+K).
    for k in range(5):
        ports[f'pair_next_{k}'] = f'{pairout_prefix}{5 * g + k}'
    inst['ports'] = ports
    return inst

for side in ['hi','lo']:
    for g in range(6):
        comps.append(emit_col_group(side, g))

# Combine pair outputs into d_next_hi/lo (60-bit each). Same as v4.
def make_dn_splitter(sid, combined, prefix):
    sp = OrderedDict()
    sp['id'] = sid
    sp['type'] = 'Splitter'
    sp['width'] = 60
    ports = OrderedDict([('Combined', combined)])
    for k in range(30):
        ports[str(k)] = f'{prefix}{k}'
    sp['ports'] = ports
    return sp

comps.append(make_dn_splitter('sp_dn_hi', 'd_next_hi', 'pairout_hi_'))
comps.append(make_dn_splitter('sp_dn_lo', 'd_next_lo', 'pairout_lo_'))

# Mux: D = mux(load_en, d_next, load_val)
for half in ['hi','lo']:
    comps.append(OrderedDict([
        ('id', f'mx_{half}'), ('type','Multiplexer'), ('select_bits', 1), ('width', 60),
        ('ports', OrderedDict([
            ('Sel','load_en'), ('In0', f'd_next_{half}'), ('In1', f'load_val_{half}'),
            ('Out', f'reg_d_{half}')
        ]))
    ]))

# Register: Q latches D on rising clk; Reset clears.
for half, label in [('hi','RowQHi'),('lo','RowQLo')]:
    comps.append(OrderedDict([
        ('id', f'reg_{half}'), ('type','Register'), ('width', 60), ('label', label),
        ('ports', OrderedDict([
            ('D', f'reg_d_{half}'), ('Clk','clk'), ('Reset','rst'),
            ('En','const_hi'), ('Q', f'q_row_{half}')
        ]))
    ]))

c['components'] = comps

doc = OrderedDict()
doc['_comment'] = (
    "cell_row_120 v5: 12 col_group instances (6 hi + 6 lo, each holding 5 cell_pair2) "
    "replace 60 direct cell_pair2. Also drops dead sp_lv_hi/lo splitters. "
    "Goal: cell_row .circ comp count 1464 -> ~700."
)
doc['name'] = 'cell_row_120_v5_lib'
doc['imports'] = ['./cell_pair2.json', './col_group.json']
doc['circuits'] = [c]

with open('cell_row_120_v5.json', 'w', encoding='utf-8') as f:
    json.dump(doc, f, ensure_ascii=False, indent=2)
print(f'cell_row_120_v5.json: {os.path.getsize("cell_row_120_v5.json")} bytes, {len(comps)} raw entries')

# ---------- row_group_12_v2: same as row_group_12 but imports cell_row_120_v5 ----------
with open('row_group_12.json', 'r', encoding='utf-8') as f:
    rg = json.load(f, object_pairs_hook=OrderedDict)
rg['_comment'] = (rg.get('_comment','') + " v2: imports cell_row_120_v5 (col_group hierarchy).").strip()
rg['name'] = 'row_group_12_v2_lib'
rg['imports'] = ['./cell_row_120_v5.json']
with open('row_group_12_v2.json', 'w', encoding='utf-8') as f:
    json.dump(rg, f, ensure_ascii=False, indent=2)
print(f'row_group_12_v2.json: {os.path.getsize("row_group_12_v2.json")} bytes')

# ---------- grid_120_v7: same as grid_120_v6 but imports row_group_12_v2 ----------
with open('grid_120_v6.json', 'r', encoding='utf-8') as f:
    grid = json.load(f, object_pairs_hook=OrderedDict)
grid['_comment'] = (
    "grid_120 v7: identical to v6 body (10x row_group_12 hierarchy) but imports row_group_12_v2 "
    "which uses cell_row_120_v5 (col_group hierarchy)."
)
grid['name'] = 'grid_120_v7_lib'
grid['imports'] = ['./row_group_12_v2.json']
with open('grid_120_v7.json', 'w', encoding='utf-8') as f:
    json.dump(grid, f, ensure_ascii=False, indent=2)
print(f'grid_120_v7.json: {os.path.getsize("grid_120_v7.json")} bytes')

# ---------- m11_gosper_120_v7 entry ----------
with open('m11_gosper_120_v6.json', 'r', encoding='utf-8') as f:
    m11 = json.load(f, object_pairs_hook=OrderedDict)

m11['_comment'] = (
    "120x120 v7: grid_120_v6 body (10x row_group_12) + cell_row_120_v5 (12x col_group). "
    "Both grid and cell_row hierarchically decomposed. "
    "Expected max canvas: grid_120 ~1561 (unchanged); cell_row_120 ~700 (down from 1464)."
)
m11['name'] = 'm11_gosper_120_v7'
m11['imports'] = [
    './cell_pair2.json',
    './col_group.json',
    './cell_row_120_v5.json',
    './row_group_12_v2.json',
    './grid_120_v7.json',
    './pattern_rom_big_120_hi.json',
    './pattern_rom_big_120_lo.json',
    './controller_big_120.json',
]

with open('m11_gosper_120_v7.json', 'w', encoding='utf-8') as f:
    json.dump(m11, f, ensure_ascii=False, indent=2)
print(f'm11_gosper_120_v7.json: {os.path.getsize("m11_gosper_120_v7.json")} bytes')
