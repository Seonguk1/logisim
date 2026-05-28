"""Generate grid_120_v6.json + m11_gosper_120_v6.json.

v6 = v5 with grid_120 internal restructure:
  - 360 row gating gates (and_load/or_clken/and_clk × 120) moved into row_group_12.
  - 120 cellrow instances replaced by 10 row_group_12 instances.
  - Add 10 Splitters to bundle row_sel into 12-bit buses per group.

Net effect: grid_120 body drops from ~600 components to ~150.
"""

import json
import os
from collections import OrderedDict

GROUPS = 10           # number of row_group_12 instances
GROUP_SIZE = 12       # rows per group
N = GROUPS * GROUP_SIZE  # 120

# Load v5 to reuse its decoder + wrap BUFFER + splitters (everything before the
# gating foreach and cellrow foreach).
with open('grid_120_v5.json', 'r', encoding='utf-8') as f:
    grid = json.load(f, object_pairs_hook=OrderedDict)

grid['_comment'] = (
    "grid_120 v6: row_group_12 hierarchy. cellrow + per-row gating gates extracted into "
    "row_group_12 SUBCIRCUIT (12 rows per group, 10 groups). grid_120 body now holds "
    "~150 components (vs v5's ~600). 7-bit decoder + 4 hi-group AND + wrap BUFFER unchanged."
)
grid['name'] = 'grid_120_v6_lib'
grid['imports'] = ['./row_group_12.json']

# Strip the two foreach blocks (gating + cellrow) and keep everything before them.
old_comps = grid['circuits'][0]['components']
new_comps = []
for c in old_comps:
    # Skip the gating foreach (template is array of 3 with id starting and_load_)
    if 'foreach' in c and isinstance(c.get('template'), list):
        templates = c['template']
        if templates and templates[0].get('id', '').startswith('and_load_'):
            continue
    # Skip the cellrow foreach
    if 'foreach' in c and isinstance(c.get('template'), dict):
        if c['template'].get('id', '').startswith('cellrow_') and c['template'].get('of') == 'cell_row_120':
            continue
    # Drop the leading comment about "120 cell_row_120 instances"
    if isinstance(c, dict) and set(c.keys()) == {'_comment'} and 'cell_row_120 instances' in c.get('_comment', ''):
        continue
    new_comps.append(c)

# Add a comment marker for the new section
new_comps.append({"_comment": f"v6: bundle row_sel into {GROUPS} 12-bit buses for row_group inputs."})

# Add Splitters: row_sel_{g*12+i} → row_sel_bus_g{g}
for g in range(GROUPS):
    sp = OrderedDict()
    sp['id'] = f'sp_row_sel_g{g}'
    sp['type'] = 'Splitter'
    sp['width'] = GROUP_SIZE
    ports = OrderedDict()
    ports['Combined'] = f'row_sel_bus_g{g}'
    for i in range(GROUP_SIZE):
        ports[str(i)] = f'row_sel_{g*GROUP_SIZE + i}'
    sp['ports'] = ports
    new_comps.append(sp)

# Add row_group_12 instances
new_comps.append({"_comment": f"{GROUPS} row_group_12 instances. Each holds {GROUP_SIZE} cellrow_120 + per-row gating."})

for g in range(GROUPS):
    inst = OrderedDict()
    inst['id'] = f'row_grp_{g}'
    inst['type'] = 'SUBCIRCUIT'
    inst['of'] = 'row_group_12'
    inst['auto_layout'] = '2d'
    ports = OrderedDict()
    ports['clk_cell'] = 'clk_cell'
    ports['not_load_en'] = 'not_load_en'
    ports['rst'] = 'rst'
    ports['load_en'] = 'load_en'
    ports['load_val_hi'] = 'load_row_vec_hi'
    ports['load_val_lo'] = 'load_row_vec_lo'
    ports['row_sel_bus'] = f'row_sel_bus_g{g}'
    # Vertical neighbors: previous group's last row (or wrap) / next group's first row (or wrap).
    ports['n_row_top_hi'] = f'q_row{g*GROUP_SIZE - 1}_hi'
    ports['n_row_top_lo'] = f'q_row{g*GROUP_SIZE - 1}_lo'
    ports['s_row_bot_hi'] = f'q_row{(g+1)*GROUP_SIZE}_hi'
    ports['s_row_bot_lo'] = f'q_row{(g+1)*GROUP_SIZE}_lo'
    # 12 row outputs (each side)
    for sub in range(GROUP_SIZE):
        ports[f'q_row_{sub}_hi'] = f'q_row{g*GROUP_SIZE + sub}_hi'
        ports[f'q_row_{sub}_lo'] = f'q_row{g*GROUP_SIZE + sub}_lo'
    inst['ports'] = ports
    new_comps.append(inst)

grid['circuits'][0]['components'] = new_comps

with open('grid_120_v6.json', 'w', encoding='utf-8') as f:
    json.dump(grid, f, ensure_ascii=False, indent=2)
print(f'grid_120_v6.json: {os.path.getsize("grid_120_v6.json")} bytes, {len(new_comps)} components in grid_120')

# m11_gosper_120_v6 entry: copy v5 entry, swap import grid_120_v5 → grid_120_v6, add row_group_12.
with open('m11_gosper_120_v5.json', 'r', encoding='utf-8') as f:
    m11 = json.load(f, object_pairs_hook=OrderedDict)

m11['_comment'] = (
    "120x120 v6: row_group_12 hierarchy in grid_120. grid_120 body components: ~150 (vs v5's ~600). "
    "Goal: open in Logisim GUI in seconds, not minutes."
)
m11['name'] = 'm11_gosper_120_v6'
m11['imports'] = [
    './cell_pair2.json',
    './cell_row_120_v4.json',
    './row_group_12.json',
    './grid_120_v6.json',
    './pattern_rom_big_120_hi.json',
    './pattern_rom_big_120_lo.json',
    './controller_big_120.json',
]

with open('m11_gosper_120_v6.json', 'w', encoding='utf-8') as f:
    json.dump(m11, f, ensure_ascii=False, indent=2)
print(f'm11_gosper_120_v6.json: {os.path.getsize("m11_gosper_120_v6.json")} bytes')
