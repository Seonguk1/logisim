import json
import os
from collections import OrderedDict

# ==================== cell_row_60_v4 ====================
# Single 60-bit chunk (no split since 60 < 64). 30 cell_pair2 instances.

N = 60

def splitter_ports_full(combined_name, prefix):
    """60-bit splitter. bit i = col (59-i)."""
    ports = OrderedDict()
    ports["Combined"] = combined_name
    for i in range(60):
        col = 59 - i
        ports[str(i)] = f"{prefix}_{col}"
    return ports

def splitter_ports_pairs(combined_name, prefix_pair):
    """30-port splitter (each port=2-bit) combining 30 pair-output nets into 60-bit Combined."""
    ports = OrderedDict()
    ports["Combined"] = combined_name
    for P in range(30):
        ports[str(P)] = f"{prefix_pair}_{P}"
    return ports

components = []
components.append({"id":"hic","type":"Constant","value":1,"width":1,"ports":{"Out":"const_hi"}})

components.append({"id":"sp_n", "type":"Splitter","width":60, "ports": splitter_ports_full("n_row", "n_col")})
components.append({"id":"sp_s", "type":"Splitter","width":60, "ports": splitter_ports_full("s_row", "s_col")})
components.append({"id":"sp_lv","type":"Splitter","width":60, "ports": splitter_ports_full("load_val","lv_col")})
components.append({"id":"sp_q", "type":"Splitter","width":60, "ports": splitter_ports_full("q_row",  "q_int")})

components.append({"id":"buf_n_west","type":"BUFFER","in":[f"n_col_{N-1}"],"out":"n_col_-1"})
components.append({"id":"buf_n_east","type":"BUFFER","in":["n_col_0"],     "out":f"n_col_{N}"})
components.append({"id":"buf_s_west","type":"BUFFER","in":[f"s_col_{N-1}"],"out":"s_col_-1"})
components.append({"id":"buf_s_east","type":"BUFFER","in":["s_col_0"],     "out":f"s_col_{N}"})
components.append({"id":"buf_q_west","type":"BUFFER","in":[f"q_int_{N-1}"],"out":"q_int_-1"})
components.append({"id":"buf_q_east","type":"BUFFER","in":["q_int_0"],     "out":f"q_int_{N}"})

# 30 cell_pair2 instances. Pair P covers cols A=(59-2P), B=A-1=(58-2P)
def make_pair(P):
    A = 59 - 2*P
    B = A - 1
    cols = [B-1, B, A, A+1]
    return {
        "id": f"pair_{P}",
        "type": "SUBCIRCUIT",
        "of": "cell_pair2",
        "layout": {"x": str(A), "y": "0"},
        "ports": {
            "n0": f"n_col_{cols[0]}", "n1": f"n_col_{cols[1]}", "n2": f"n_col_{cols[2]}", "n3": f"n_col_{cols[3]}",
            "q0": f"q_int_{cols[0]}", "q1": f"q_int_{cols[1]}", "q2": f"q_int_{cols[2]}", "q3": f"q_int_{cols[3]}",
            "s0": f"s_col_{cols[0]}", "s1": f"s_col_{cols[1]}", "s2": f"s_col_{cols[2]}", "s3": f"s_col_{cols[3]}",
            "next": f"pairout_{P}"
        }
    }

for P in range(30):
    components.append(make_pair(P))

components.append({"id":"sp_dn","type":"Splitter","width":60, "ports": splitter_ports_pairs("d_next", "pairout")})

components.append({"id":"mx","type":"Multiplexer","select_bits":1,"width":60,
                   "ports":{"Sel":"load_en","In0":"d_next","In1":"load_val","Out":"reg_d"}})

components.append({"id":"reg","type":"Register","width":60,"label":"RowQ",
                   "ports":{"D":"reg_d","Clk":"clk","Reset":"rst","En":"const_hi","Q":"q_row"}})

cell_row_v4 = {
  "_comment": "cell_row_60_v4: single 60-bit chunk. 30 cell_pair2 instances + per-row Register/Mux. Smoke test for v4 architecture before scaling.",
  "name": "cell_row_60_v4_lib",
  "imports": ["./cell_pair2.json"],
  "circuits": [{
    "name": "cell_row_60_v4",
    "io": {
      "in":  ["n_row","s_row","clk","rst","load_en","load_val"],
      "out": ["q_row"],
      "widths": {"n_row":60,"s_row":60,"load_val":60,"q_row":60}
    },
    "components": components
  }]
}

with open('cell_row_60_v4.json','w',encoding='utf-8') as f:
    json.dump(cell_row_v4, f, ensure_ascii=False, indent=2)
print(f'cell_row_60_v4.json: {os.path.getsize("cell_row_60_v4.json")} bytes')


# ==================== grid_60_v4 ====================
# Based on grid_60_v2 structure but with cell_row_60_v4 imported.
widths = OrderedDict()
widths["load_row_addr"] = 6
widths["load_row_vec"] = 60
for r in range(60):
    widths[f"q_row{r}"] = 60

q_outs = [f"q_row{r}" for r in range(60)]

grid_components = []
grid_components.append({"id":"lowc","type":"Constant","value":0,"width":1,"ports":{"Out":"low_nc_grid60v4"}})

grid_components.append({"id":"buf_row_n","type":"BUFFER","width":60,"in":["q_row59"],"out":"q_row-1"})
grid_components.append({"id":"buf_row_s","type":"BUFFER","width":60,"in":["q_row0"], "out":"q_row60"})

grid_components.append({"id":"sp_addr_in","type":"Splitter","width":6,
   "ports":{"Combined":"load_row_addr",
            "0":"raddr_b0","1":"raddr_b1","2":"raddr_b2","3":"raddr_b3","4":"raddr_b4","5":"raddr_hi"}})
grid_components.append({"id":"sp_addr_lo","type":"Splitter","width":5,
   "ports":{"Combined":"raddr_lo",
            "0":"raddr_b0","1":"raddr_b1","2":"raddr_b2","3":"raddr_b3","4":"raddr_b4"}})

dec_ports = OrderedDict()
dec_ports["Sel"] = "raddr_lo"
for i in range(32):
    dec_ports[f"Out{i}"] = f"raw_sel_{i}"
grid_components.append({"id":"dec","type":"Decoder","select_bits":5,"ports":dec_ports})

grid_components.append({"id":"not_hi","type":"NOT","in":["raddr_hi"],"out":"not_raddr_hi"})
grid_components.append({"foreach":{"r":[0,32]},"template":
  {"id":"and_row_lo_{r}","type":"AND","in":["raw_sel_{r}","not_raddr_hi"],"out":"row_sel_{r}"}})
grid_components.append({"foreach":{"r":[0,28]},"template":
  {"id":"and_row_hi_{r}","type":"AND","in":["raw_sel_{r}","raddr_hi"],"out":"row_sel_{r+32}"}})

grid_components.append({"id":"not_load","type":"NOT","in":["load_en"],"out":"not_load_en"})
grid_components.append({"foreach":{"r":[0,60]},"template":[
  {"id":"and_load_{r}","type":"AND","in":["load_en","row_sel_{r}"],"out":"load_en_r{r}"},
  {"id":"or_clken_{r}","type":"OR","in":["not_load_en","row_sel_{r}"],"out":"clk_enable_r{r}"},
  {"id":"and_clk_{r}","type":"AND","in":["clk_cell","clk_enable_r{r}"],"out":"clk_row{r}"}
]})

grid_components.append({"foreach":{"r":[0,60]},"template":
  {"id":"cellrow_{r}","type":"SUBCIRCUIT","of":"cell_row_60_v4",
   "layout":{"x":"0","y":"{r}"},
   "ports":{
     "n_row":"q_row{r-1}","s_row":"q_row{r+1}",
     "clk":"clk_row{r}","rst":"rst",
     "load_en":"load_en_r{r}","load_val":"load_row_vec",
     "q_row":"q_row{r}"}}})

grid_v4 = {
  "_comment": "grid_60_v4: 60 cell_row_60_v4 instances. Single 60-bit row signals (no split).",
  "name": "grid_60_v4_lib",
  "imports": ["./cell_row_60_v4.json"],
  "circuits": [{
    "name": "grid_60_v4",
    "io": {"in": ["clk_cell","rst","load_en","load_row_addr","load_row_vec"], "out": q_outs, "widths": widths},
    "components": grid_components
  }]
}

with open('grid_60_v4.json','w',encoding='utf-8') as f:
    json.dump(grid_v4, f, ensure_ascii=False, indent=2)
print(f'grid_60_v4.json: {os.path.getsize("grid_60_v4.json")} bytes')


# ==================== m_60_v4 entry ====================
grid_ports = OrderedDict()
grid_ports["clk_cell"] = "clk_cell"
grid_ports["rst"] = "grid_rst"
grid_ports["load_en"] = "load_en"
grid_ports["load_row_addr"] = "load_row_addr"
grid_ports["load_row_vec"] = "load_row_vec"
for r in range(60):
    grid_ports[f"q_row{r}"] = f"q_row{r}"

dm_ports = OrderedDict()
for r in range(60):
    dm_ports[f"Row{r}"] = f"q_row{r}"

m_60_v4 = {
  "_comment": "60x60 v4 smoke test: cell_pair2 architecture at small scale. Verifies multi-bit splitter port + 2-bit ROM data work before scaling.",
  "name": "m_60_v4",
  "main": "main",
  "imports": [
    "./cell_pair2.json","./cell_row_60_v4.json","./grid_60_v4.json",
    "./pattern_rom_big_60.json","./controller_big_60.json"
  ],
  "circuits": [{
    "name": "main",
    "io": {
      "in": ["SW_PAT","SW_PAUSE","SW_SPEED"],
      "widths": {"SW_PAT":3, "SW_SPEED":3}
    },
    "components": [
      {"id":"clk","type":"Clock","ports":{"Out":"tick"}},
      {"id":"btnRST","type":"Button","label":"RST","ports":{"Out":"btn_rst"}},
      {"id":"btnSTEP","type":"Button","label":"STEP","ports":{"Out":"btn_step"}},

      {"id":"ctrl","type":"SUBCIRCUIT","of":"controller_big_60",
       "ports":{
         "tick":"tick","btn_rst":"btn_rst",
         "btn_pause":"SW_PAUSE","btn_step":"btn_step",
         "sw_speed":"SW_SPEED","sw_pat":"SW_PAT",
         "clk_cell":"clk_cell","rst":"grid_rst","load_en":"load_en",
         "load_row_addr":"load_row_addr","pat_out":"pat_out"
       }},

      {"id":"rom","type":"SUBCIRCUIT","of":"pattern_rom_big_60",
       "ports":{"pat":"pat_out","row":"load_row_addr","row_vec":"load_row_vec"}},

      {"id":"g","type":"SUBCIRCUIT","of":"grid_60_v4","ports":grid_ports},

      {"id":"dm","type":"DotMatrix","cols":60,"rows":60,"input_type":"row","ports":dm_ports}
    ]
  }]
}

with open('m_60_v4.json','w',encoding='utf-8') as f:
    json.dump(m_60_v4, f, ensure_ascii=False, indent=2)
print(f'm_60_v4.json: {os.path.getsize("m_60_v4.json")} bytes')
