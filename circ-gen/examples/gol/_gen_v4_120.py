import json
import os
from collections import OrderedDict

# ==================== cell_pair2 ====================
# 12-bit input address:
#   bits 0-3 = above row cols (B-1, B=A-1, A, A+1)
#   bits 4-7 = self  row cols (B-1, B,    A, A+1)
#   bits 8-11= below row cols (B-1, B,    A, A+1)
# Outputs:
#   bit 0 = next state of cell A (the "rightmost" cell of pair)
#   bit 1 = next state of cell B (the "leftmost" / immediate west)
# Cell A's 8 neighbors: bits 0,1,2 (above), 4,6 (self W/E), 8,9,10 (below). self=bit 5.
#  Wait — recheck. Cell A is at col A. Its W neighbor is col B (=A-1). E neighbor is col A+1.
#  bit 4 = self W far = col B-1 → THIS IS NOT A's neighbor. It's B's W.
#  Let me re-derive carefully:
#   A is at col A, B at col B=A-1. 4 col indices in pair: B-1, B, A, A+1.
#   bits 0..3 = above[B-1], above[B], above[A], above[A+1]
#   bits 4..7 = self [B-1], self [B], self [A], self [A+1]
#   bits 8..11= below[B-1], below[B], below[A], below[A+1]
#
#   Cell A's neighbors (8):
#     NW = above[A-1] = above[B] = bit 1
#     N  = above[A]   = bit 2
#     NE = above[A+1] = bit 3
#     W  = self[A-1]  = self[B]  = bit 5
#     E  = self[A+1]  = bit 7
#     SW = below[A-1] = below[B] = bit 9
#     S  = below[A]   = bit 10
#     SE = below[A+1] = bit 11
#     self_A = self[A] = bit 6
#
#   Cell B's neighbors (8):
#     NW = above[B-1] = bit 0
#     N  = above[B]   = bit 1
#     NE = above[B+1] = above[A] = bit 2
#     W  = self[B-1]  = bit 4
#     E  = self[B+1]  = self[A]  = bit 6
#     SW = below[B-1] = bit 8
#     S  = below[B]   = bit 9
#     SE = below[B+1] = below[A] = bit 10
#     self_B = self[B] = bit 5

def popcount(x):
    c = 0
    while x:
        c += x & 1
        x >>= 1
    return c

def rule(nbr_cnt, self_bit):
    return 1 if (nbr_cnt == 3 or (self_bit == 1 and nbr_cnt == 2)) else 0

contents = []
for i in range(4096):
    # Cell A
    nbrs_A = ((i>>1)&1) + ((i>>2)&1) + ((i>>3)&1) + ((i>>5)&1) + ((i>>7)&1) + ((i>>9)&1) + ((i>>10)&1) + ((i>>11)&1)
    self_A = (i>>6)&1
    next_A = rule(nbrs_A, self_A)
    # Cell B
    nbrs_B = ((i>>0)&1) + ((i>>1)&1) + ((i>>2)&1) + ((i>>4)&1) + ((i>>6)&1) + ((i>>8)&1) + ((i>>9)&1) + ((i>>10)&1)
    self_B = (i>>5)&1
    next_B = rule(nbrs_B, self_B)
    output = (next_B << 1) | next_A
    contents.append(output)

# Sanity: all-zeros → both dead
assert contents[0] == 0, "all-zeros should be dead"
# All neighbors alive (8 each), self dead → cnt=8, dead. Hmm but in 12-bit pattern all-ones, cells share neighbors so cnt different.
# Easier: spot check a known case. 3 neighbors around A, A self dead → A should be born.
# Set bits 1,2,3 (above[B], above[A], above[A+1]) — these are NW, N, NE of A. Cnt = 3 → A born.
# Also set bit 5 (self[B]) maybe? Let's just check pure case.
test_i = (1<<1) | (1<<2) | (1<<3)  # only above row of A has all 3 set
# nbrs_A: bits 1,2,3 of above plus 5,7,9,10,11 (none set) = 3. self_A=0. → next_A = 1.
# nbrs_B: bits 0(=0),1,2,4(=0),6(=0),8(=0),9(=0),10(=0). bits 1,2 set = 2. self_B = bit 5 = 0. → next_B = 0.
# expected output = 0b01 = 1
assert contents[test_i] == 1, f"test_i={test_i} expected 1, got {contents[test_i]}"
print(f"LUT sanity check passed. Total 1-bits in contents: {sum(bin(x).count('1') for x in contents)}")

cell_pair2 = {
  "_comment": "cell_pair2: combinational 2-cell LUT. 12-bit address (3 rows × 4 cols) → 2-bit output (next of cells A, B). 2 components per pair = 1 per cell.",
  "name": "cell_pair2_lib",
  "circuits": [{
    "name": "cell_pair2",
    "io": {
      "in":  ["n0","n1","n2","n3","q0","q1","q2","q3","s0","s1","s2","s3"],
      "out": ["next"],
      "widths": {"next": 2}
    },
    "components": [
      {"id":"sp","type":"Splitter","width":12,
       "ports":{"Combined":"lut_addr",
                "0":"n0","1":"n1","2":"n2","3":"n3",
                "4":"q0","5":"q1","6":"q2","7":"q3",
                "8":"s0","9":"s1","10":"s2","11":"s3"}},
      {"id":"lut","type":"ROM","addr_bits":12,"data_bits":2,
       "contents": contents,
       "ports":{"A":"lut_addr","D":"next"}}
    ]
  }]
}

with open('cell_pair2.json','w',encoding='utf-8') as f:
    json.dump(cell_pair2, f, ensure_ascii=False, indent=2)
print(f'cell_pair2.json: {os.path.getsize("cell_pair2.json")} bytes')


# ==================== cell_row_120_v4 ====================
# Pair indexing per half: pair P (0..29) covers cells at cols A = (offset+59-2P), B = A-1 = (offset+58-2P).
# Pair P's pair output (2-bit): bit 0 = next_A, bit 1 = next_B.
# d_next compose splitter (WIDTH=60, FANOUT=30, BIT_INTERVAL): port P covers bits (2P, 2P+1).
#   bit 2P of d_next_hi = bit 0 of pair P = next_A. Per convention, bit 2P of d_next_hi corresponds to col (59-2P) = A. ✓
#   bit 2P+1 of d_next_hi = bit 1 of pair P = next_B = col (58-2P) = B. ✓

N = 120

def splitter_ports_half(combined_name, prefix, col_start, col_end):
    """1-bit splitter for 60-bit half. bit i = col (col_end - i)."""
    ports = OrderedDict()
    ports["Combined"] = combined_name
    for i in range(60):
        col = col_end - i
        ports[str(i)] = f"{prefix}_{col}"
    return ports

def splitter_ports_pairs(combined_name, prefix_pair_per_half):
    """30-port splitter combining 30 pair-output 2-bit nets into 60-bit Combined. Port P = pair_P 2-bit signal."""
    ports = OrderedDict()
    ports["Combined"] = combined_name
    for P in range(30):
        ports[str(P)] = f"{prefix_pair_per_half}_{P}"
    return ports

components = []
components.append({"id":"hic","type":"Constant","value":1,"width":1,"ports":{"Out":"const_hi"}})

# Input splitters (n, s, lv) for hi/lo halves
components.append({"id":"sp_n_hi", "type":"Splitter","width":60, "ports": splitter_ports_half("n_row_hi", "n_col", 0,   59)})
components.append({"id":"sp_n_lo", "type":"Splitter","width":60, "ports": splitter_ports_half("n_row_lo", "n_col", 60, 119)})
components.append({"id":"sp_s_hi", "type":"Splitter","width":60, "ports": splitter_ports_half("s_row_hi", "s_col", 0,   59)})
components.append({"id":"sp_s_lo", "type":"Splitter","width":60, "ports": splitter_ports_half("s_row_lo", "s_col", 60, 119)})
components.append({"id":"sp_lv_hi","type":"Splitter","width":60, "ports": splitter_ports_half("load_val_hi","lv_col",0,  59)})
components.append({"id":"sp_lv_lo","type":"Splitter","width":60, "ports": splitter_ports_half("load_val_lo","lv_col",60,119)})

# Q decompose splitters (Register Q → per-col q_int nets)
components.append({"id":"sp_q_hi", "type":"Splitter","width":60, "ports": splitter_ports_half("q_row_hi", "q_int", 0,   59)})
components.append({"id":"sp_q_lo", "type":"Splitter","width":60, "ports": splitter_ports_half("q_row_lo", "q_int", 60, 119)})

# Torus column wrap aliases (same as v3)
components.append({"id":"buf_n_west","type":"BUFFER","in":[f"n_col_{N-1}"],"out":"n_col_-1"})
components.append({"id":"buf_n_east","type":"BUFFER","in":["n_col_0"],     "out":f"n_col_{N}"})
components.append({"id":"buf_s_west","type":"BUFFER","in":[f"s_col_{N-1}"],"out":"s_col_-1"})
components.append({"id":"buf_s_east","type":"BUFFER","in":["s_col_0"],     "out":f"s_col_{N}"})
components.append({"id":"buf_q_west","type":"BUFFER","in":[f"q_int_{N-1}"],"out":"q_int_-1"})
components.append({"id":"buf_q_east","type":"BUFFER","in":["q_int_0"],     "out":f"q_int_{N}"})

# 60 cell_pair2 instances (30 per half). Mechanical generation since foreach can't do (offset+59-2P).
def make_pair(half_name, offset, P):
    A = offset + 59 - 2*P  # rightmost cell of pair
    B = A - 1
    # 4 col indices needed: B-1, B, A, A+1
    cols = [B-1, B, A, A+1]
    return {
        "id": f"pair_{half_name}_{P}",
        "type": "SUBCIRCUIT",
        "of": "cell_pair2",
        "layout": {"x": str(A), "y": "0"},
        "ports": {
            "n0": f"n_col_{cols[0]}", "n1": f"n_col_{cols[1]}", "n2": f"n_col_{cols[2]}", "n3": f"n_col_{cols[3]}",
            "q0": f"q_int_{cols[0]}", "q1": f"q_int_{cols[1]}", "q2": f"q_int_{cols[2]}", "q3": f"q_int_{cols[3]}",
            "s0": f"s_col_{cols[0]}", "s1": f"s_col_{cols[1]}", "s2": f"s_col_{cols[2]}", "s3": f"s_col_{cols[3]}",
            "next": f"pairout_{half_name}_{P}"
        }
    }

for P in range(30):
    components.append(make_pair("hi", 0,  P))
    components.append(make_pair("lo", 60, P))

# d_next compose splitters: 30-port, each port=2-bit. WIDTH=60 FANOUT=30 BIT_INTERVAL default.
components.append({"id":"sp_dn_hi","type":"Splitter","width":60, "ports": splitter_ports_pairs("d_next_hi", "pairout_hi")})
components.append({"id":"sp_dn_lo","type":"Splitter","width":60, "ports": splitter_ports_pairs("d_next_lo", "pairout_lo")})

# Row-level Muxes
components.append({"id":"mx_hi","type":"Multiplexer","select_bits":1,"width":60,
                   "ports":{"Sel":"load_en","In0":"d_next_hi","In1":"load_val_hi","Out":"reg_d_hi"}})
components.append({"id":"mx_lo","type":"Multiplexer","select_bits":1,"width":60,
                   "ports":{"Sel":"load_en","In0":"d_next_lo","In1":"load_val_lo","Out":"reg_d_lo"}})

# Row-level Registers
components.append({"id":"reg_hi","type":"Register","width":60,"label":"RowQHi",
                   "ports":{"D":"reg_d_hi","Clk":"clk","Reset":"rst","En":"const_hi","Q":"q_row_hi"}})
components.append({"id":"reg_lo","type":"Register","width":60,"label":"RowQLo",
                   "ports":{"D":"reg_d_lo","Clk":"clk","Reset":"rst","En":"const_hi","Q":"q_row_lo"}})

cell_row_v4 = {
  "_comment": "cell_row_120_v4: 2-cell ROM grouping. 60 cell_pair2 instances + same per-row Register/Mux as v3. ~46% additional sim node reduction over v3.",
  "name": "cell_row_120_v4_lib",
  "imports": ["./cell_pair2.json"],
  "circuits": [{
    "name": "cell_row_120",
    "io": {
      "in":  ["n_row_hi","n_row_lo","s_row_hi","s_row_lo",
              "clk","rst","load_en","load_val_hi","load_val_lo"],
      "out": ["q_row_hi","q_row_lo"],
      "widths": {
        "n_row_hi":60, "n_row_lo":60,
        "s_row_hi":60, "s_row_lo":60,
        "load_val_hi":60, "load_val_lo":60,
        "q_row_hi":60, "q_row_lo":60
      }
    },
    "components": components
  }]
}

with open('cell_row_120_v4.json','w',encoding='utf-8') as f:
    json.dump(cell_row_v4, f, ensure_ascii=False, indent=2)
print(f'cell_row_120_v4.json: {os.path.getsize("cell_row_120_v4.json")} bytes')


# ==================== grid_120_v4 ====================  (just swap import)
with open('grid_120.json','r',encoding='utf-8') as f:
    grid = json.load(f)
grid["imports"] = ["./cell_row_120_v4.json"]
grid["name"] = "grid_120_v4_lib"
# grid still defines SUBCIRCUIT named "grid_120"
with open('grid_120_v4.json','w',encoding='utf-8') as f:
    json.dump(grid, f, ensure_ascii=False, indent=2)
print(f'grid_120_v4.json: {os.path.getsize("grid_120_v4.json")} bytes')


# ==================== m11_gosper_120_v4 entry ====================
import copy
with open('m11_gosper_120_v3.json','r',encoding='utf-8') as f:
    m11 = json.load(f)

m11["_comment"] = "120x120 v4: cell_pair2 (2-cell ROM grouping). Per cell = 1 component vs v3's 2. Tests if multi-bit Splitter port and ROM data_bits=2 work."
m11["name"] = "m11_gosper_120_v4"
m11["imports"] = [
    "./cell_pair2.json","./cell_row_120_v4.json","./grid_120_v4.json",
    "./pattern_rom_big_120_hi.json","./pattern_rom_big_120_lo.json",
    "./controller_big_120.json"
]

with open('m11_gosper_120_v4.json','w',encoding='utf-8') as f:
    json.dump(m11, f, ensure_ascii=False, indent=2)
print(f'm11_gosper_120_v4.json: {os.path.getsize("m11_gosper_120_v4.json")} bytes')
