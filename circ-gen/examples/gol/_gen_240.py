import json
import os
from collections import OrderedDict

N = 240
CHUNK = 60
CHUNKS = N // CHUNK
TILE_SIDE = 60
TILES_PER_SIDE = N // TILE_SIDE

# ==================== controller_big_240 ====================
ctrl = {
  "_comment": "controller_big_240: Counter width=8, max=239.",
  "name": "controller_big_240_lib",
  "imports": ["./lib/edge_det.json","./lib/clock_div.json"],
  "circuits": [{
    "name": "controller_big_240",
    "io": {
      "in":  ["tick","btn_rst","btn_pause","btn_step","sw_speed","sw_pat"],
      "out": ["clk_cell","rst","load_en","load_row_addr","pat_out"],
      "widths": {"sw_speed":3, "sw_pat":3, "load_row_addr":8, "pat_out":3}
    },
    "components": [
      {"id":"lowc","type":"Constant","value":0,"width":1,"ports":{"Out":"low"}},
      {"id":"hic","type":"Constant","value":1,"width":1,"ports":{"Out":"hi"}},
      {"id":"zero8","type":"Constant","value":0,"width":8,"ports":{"Out":"zero8"}},
      {"id":"not_rst","type":"NOT","in":["btn_rst"],"out":"not_btn_rst"},
      {"id":"and_en","type":"AND","in":["load_en","not_btn_rst"],"out":"counter_en"},
      {"id":"row_cnt","type":"Counter","width":8,"label":"RowCnt240","attrs":{"max":"239"},
       "ports":{"Clk":"tick","Reset":"btn_rst","En":"counter_en","UpDown":"hi",
                "Load":"low","D":"zero8","Q":"load_row_addr","Carry":"carry_pulse"}},
      {"id":"not_carry","type":"NOT","in":["carry_pulse"],"out":"not_carry"},
      {"id":"and_keep","type":"AND","in":["load_en","not_carry"],"out":"keep_load_en"},
      {"id":"or_d","type":"OR","in":["btn_rst","keep_load_en"],"out":"d_load_en"},
      {"id":"ff_load_en","type":"DFF","label":"LoadEn240",
       "ports":{"D":"d_load_en","Clk":"tick","Reset":"low","Q":"load_en","Qn":"_unused_qn_le_240"}},
      {"id":"div","type":"SUBCIRCUIT","of":"clock_div",
       "ports":{"tick":"tick","rst":"btn_rst","speed":"sw_speed","slow":"divided_tick"}},
      {"id":"step_ed","type":"SUBCIRCUIT","of":"edge_det",
       "ports":{"sig":"btn_step","clk":"tick","rst":"btn_rst","pulse":"step_pulse"}},
      {"id":"mux_evo","type":"Multiplexer","select_bits":1,"width":1,
       "ports":{"Sel":"btn_pause","In0":"divided_tick","In1":"step_pulse","Out":"evolution_clk"}},
      {"id":"mux_clk","type":"Multiplexer","select_bits":1,"width":1,
       "ports":{"Sel":"load_en","In0":"evolution_clk","In1":"tick","Out":"clk_cell"}},
      {"id":"rst_buf","type":"BUFFER","in":["btn_rst"],"out":"rst"},
      {"id":"pat_buf","type":"BUFFER","width":3,"in":["sw_pat"],"out":"pat_out"}
    ]
  }]
}
with open("controller_big_240.json","w",encoding="utf-8") as f:
    json.dump(ctrl, f, ensure_ascii=False, indent=2)

# ==================== Gosper gun pattern ROMs ====================
gun_cells = [
    (0, 24),
    (1, 22), (1, 24),
    (2, 12), (2, 13), (2, 20), (2, 21), (2, 34), (2, 35),
    (3, 11), (3, 15), (3, 20), (3, 21), (3, 34), (3, 35),
    (4, 0), (4, 1), (4, 10), (4, 16), (4, 20), (4, 21),
    (5, 0), (5, 1), (5, 10), (5, 14), (5, 16), (5, 17), (5, 22), (5, 24),
    (6, 10), (6, 16), (6, 24),
    (7, 11), (7, 15),
    (8, 12), (8, 13),
]
ROW_OFF = (N - 9) // 2
COL_OFF = (N - 36) // 2
print(f"Gun at rows {ROW_OFF}..{ROW_OFF+8}, cols {COL_OFF}..{COL_OFF+35}")

gun_rows = [0]*N
for (r,c) in gun_cells:
    gr = r + ROW_OFF
    gc = c + COL_OFF
    gun_rows[gr] |= (1 << (N-1-gc))

mask60 = (1 << 60) - 1
chunk_vals = [[0]*N for _ in range(CHUNKS)]
for r in range(N):
    v = gun_rows[r]
    for q in range(CHUNKS):
        shift = N - 60 - q*60
        chunk_vals[q][r] = (v >> shift) & mask60

total = sum(bin(chunk_vals[q][ROW_OFF+4]).count("1") for q in range(CHUNKS))
print(f"  row {ROW_OFF+4} total cells across chunks: {total}")

contents = [[0]*2048 for _ in range(CHUNKS)]
PAT = 4
for r in range(N):
    for q in range(CHUNKS):
        contents[q][PAT * 256 + r] = chunk_vals[q][r]

def make_rom(name, contents_list, q_idx):
    return {
      "_comment": f"ROM chunk q{q_idx} for 240x240 grid. 11-bit addr (3 pat + 8 row), 60-bit data.",
      "name": f"{name}_lib",
      "circuits": [{
        "name": name,
        "io": {
          "in":  ["pat","row"],
          "out": ["row_vec"],
          "widths": {"pat":3, "row":8, "row_vec":60}
        },
        "components": [
          {"id":"sp_row","type":"Splitter","width":8,
           "ports":{"Combined":"row","0":"row_b0","1":"row_b1","2":"row_b2","3":"row_b3","4":"row_b4","5":"row_b5","6":"row_b6","7":"row_b7"}},
          {"id":"sp_pat","type":"Splitter","width":3,
           "ports":{"Combined":"pat","0":"pat_b0","1":"pat_b1","2":"pat_b2"}},
          {"id":"sp_addr","type":"Splitter","width":11,
           "ports":{
             "Combined":"rom_addr",
             "0":"row_b0","1":"row_b1","2":"row_b2","3":"row_b3","4":"row_b4","5":"row_b5","6":"row_b6","7":"row_b7",
             "8":"pat_b0","9":"pat_b1","10":"pat_b2"
           }},
          {"id":"rom","type":"ROM",
           "addr_bits":11, "data_bits":60,
           "contents": contents_list,
           "ports":{"A":"rom_addr","D":"row_vec"}}
        ]
      }]
    }

for q in range(CHUNKS):
    with open(f"pattern_rom_big_240_q{q}.json","w",encoding="utf-8") as f:
        json.dump(make_rom(f"pattern_rom_big_240_q{q}", contents[q], q), f, ensure_ascii=False, indent=2)
    print(f"pattern_rom_big_240_q{q}.json: {os.path.getsize(f'pattern_rom_big_240_q{q}.json')} bytes")

# ==================== m12_gosper_240 entry ====================
grid_ports = OrderedDict()
grid_ports["clk_cell"] = "clk_cell"
grid_ports["rst"] = "grid_rst"
grid_ports["load_en"] = "load_en"
grid_ports["load_row_addr"] = "load_row_addr"
for q in range(CHUNKS):
    grid_ports[f"load_row_vec_q{q}"] = f"load_row_vec_q{q}"
for r in range(N):
    for q in range(CHUNKS):
        grid_ports[f"q_row{r}_q{q}"] = f"q_row{r}_q{q}"

def dm_ports(row_offset, q_idx):
    p = OrderedDict()
    for i in range(TILE_SIDE):
        r = row_offset + i
        p[f"Row{i}"] = f"q_row{r}_q{q_idx}"
    return p

components = [
    {"id":"clk","type":"Clock","ports":{"Out":"tick"}},
    {"id":"btnRST","type":"Button","label":"RST","ports":{"Out":"btn_rst"}},
    {"id":"btnSTEP","type":"Button","label":"STEP","ports":{"Out":"btn_step"}},
    {"id":"ctrl","type":"SUBCIRCUIT","of":"controller_big_240",
     "ports":{
       "tick":"tick","btn_rst":"btn_rst",
       "btn_pause":"SW_PAUSE","btn_step":"btn_step",
       "sw_speed":"SW_SPEED","sw_pat":"SW_PAT",
       "clk_cell":"clk_cell","rst":"grid_rst","load_en":"load_en",
       "load_row_addr":"load_row_addr","pat_out":"pat_out"
     }},
]
for q in range(CHUNKS):
    components.append({"id":f"rom_q{q}","type":"SUBCIRCUIT","of":f"pattern_rom_big_240_q{q}",
     "ports":{"pat":"pat_out","row":"load_row_addr","row_vec":f"load_row_vec_q{q}"}})

components.append({"id":"g","type":"SUBCIRCUIT","of":f"grid_{N}","ports":grid_ports})

for tile_row in range(TILES_PER_SIDE):
    for tile_col in range(TILES_PER_SIDE):
        row_offset = tile_row * TILE_SIDE
        q_idx = tile_col
        components.append({
            "id": f"dm_R{tile_row}_C{tile_col}",
            "type": "DotMatrix", "cols": TILE_SIDE, "rows": TILE_SIDE, "input_type":"row",
            "layout": {"x": str(tile_col), "y": str(tile_row)},
            "ports": dm_ports(row_offset, q_idx)
        })

m12 = {
  "_comment": f"{N}x{N} GoL. {TILES_PER_SIDE*TILES_PER_SIDE} DotMatrix tiles in {TILES_PER_SIDE}x{TILES_PER_SIDE} grid. ROM split into {CHUNKS} chunks (60-bit each). cell_comb + row-level Register/Mux v3 architecture.",
  "name": "m12_gosper_240",
  "main": "main",
  "imports": [
    "./cell_comb.json", f"./cell_row_{N}.json", f"./grid_{N}.json",
    *[f"./pattern_rom_big_240_q{q}.json" for q in range(CHUNKS)],
    "./controller_big_240.json"
  ],
  "circuits": [{
    "name": "main",
    "io": {
      "in": ["SW_PAT","SW_PAUSE","SW_SPEED"],
      "widths": {"SW_PAT":3, "SW_SPEED":3}
    },
    "components": components
  }]
}

with open("m12_gosper_240.json","w",encoding="utf-8") as f:
    json.dump(m12, f, ensure_ascii=False, indent=2)
print(f"m12_gosper_240.json: {os.path.getsize('m12_gosper_240.json')} bytes")
