# Netlist JSON Schema

circ-gen의 입력 JSON 포맷 레퍼런스. 모든 type과 필드를 표 형식으로.

설계 워크플로우와 패턴은 [`authoring-guide.md`](authoring-guide.md) 참조.

---

## 최상위

```json
{
  "name": "my_design",
  "main": "main",
  "circuits": [
    { "name": "sub1", "io": {...}, "components": [...] },
    { "name": "main", "components": [...] }
  ]
}
```

| 필드 | 필수 | 설명 |
|---|---|---|
| `name` | 선택 | LogisimFile 표시명 |
| `main` | 필수 | 최상위 회로 이름 (`circuits` 안에 존재해야 함) |
| `circuits` | 필수 | 1개 이상의 회로 (순서 무관, 의존성 위상 정렬은 자동) |
| `imports` | 선택 | 다른 JSON 파일 경로 배열. 각 파일의 `circuits`가 통합됨 |

### File imports (모듈 분리)

큰 회로를 여러 파일로 쪼개려면 entry 파일에 `imports` 명시:

```json
// main.json
{
  "name": "my_design", "main": "main",
  "imports": ["./game_core.json", "./board.json", "./lib/edge_det.json"],
  "circuits": [
    { "name": "main", "components": [...] }
  ]
}
```

- 경로는 import하는 파일 기준 상대 경로
- 재귀 import 허용 (cycle 자동 감지)
- 중복 circuit name은 에러
- imported 파일은 `main`/`name` 없이 `circuits`만 있어도 됨

---

## Circuit

```json
{
  "name": "full_adder",
  "io": {
    "in":  ["A", "B", "Cin"],
    "out": ["Sum", "Cout"],
    "widths": {"A":1, "B":1, "Cin":1, "Sum":1, "Cout":1}
  },
  "components": [...]
}
```

| 필드 | 필수 | 설명 |
|---|---|---|
| `name` | 필수 | 회로 식별자 (SUBCIRCUIT 참조에 사용) |
| `io.in` | 선택 | 외부 입력 핀 라벨 배열 — 자동으로 PIN_IN 생성 |
| `io.out` | 선택 | 외부 출력 핀 라벨 배열 — 자동으로 PIN_OUT 생성 |
| `io.widths` | 선택 | 각 라벨의 비트폭. 누락 시 1. |
| `components` | 필수 | 내부 부품 목록 |

`io.in`의 각 라벨은 그 회로 안에서 동명의 net으로 쓸 수 있다 (driver 자동 등록). `io.out`도 동명의 net으로 driver를 지정하면 외부로 노출.

---

## Component (공통 필드)

```json
{
  "id": "g1",
  "type": "AND",
  "in":  ["a","b"],
  "out": "ab",
  "inputs": 2,
  "width": 1,
  "label": "U1"
}
```

| 필드 | 필수 | 설명 |
|---|---|---|
| `id` | 필수 | 회로 내 유일 식별자 (디버그용; 라우팅엔 안 쓰임) |
| `type` | 필수 | 부품 종류 (아래 표) |
| `in` | 조건부 | 입력 net 배열 (단일 입력은 문자열도 허용) |
| `out` | 조건부 | 출력 net (단일 문자열) |
| `inputs` | 선택 | 게이트 입력 개수 (2~5). 기본 = `in.length` |
| `width` | 선택 | 데이터 비트폭. 기본 1 |
| `label` | 선택 | 화면 표시용 라벨. **같은 회로의 Pin 라벨과 case-insensitive 충돌 금지** |
| `ports` | 조건부 | 다단자 부품(메모리·플렉서·SUBCIRCUIT 등)의 포트 이름 → net 매핑 |
| `value` | Constant 전용 | 정수 값 |
| `select_bits` | Decoder/MUX | 선택 비트 수 (1~5) |
| `cols`/`rows` | DotMatrix | 격자 크기 |
| `input_type` | DotMatrix | `"column"` / `"row"` / `"select"` |
| `of` | SUBCIRCUIT | 참조 회로 이름 |
| `addr_bits` | ROM/RAM | 주소 비트폭 (2~24) |
| `data_bits` | ROM/RAM | 데이터 비트폭 (1~64) |
| `contents` | ROM (선택) | long 배열, ROM 내용물. 누락 슬롯은 0 |
| `attrs` | 선택 | 추가 Logisim attribute 맵 (예: `{"max":"9"}` for Counter) |

---

## 부품 카탈로그 (SSOT)

전체 50개 `type`의 단일 출처. 자세한 port·attr 예시는 아래 [부품 종류](#부품-종류) 카테고리별 섹션 참조.

**"코드" 컬럼** — F=`FactoryRegistry.java`, P=`PortSpec.java`, W=`Wirer.java` 함수명.
정적 부품(P 행 존재) = `bind` + `PortSpec.put` 두 줄로 추가. 동적 부품(P 없음) = `Wirer.wireXxx` + `AttrsBuilder.buildXxxAttrs` + `ComponentValidator.validateXxx` 분기 필요.

### 기본 게이트 (9, 전부 동적: `inputs` 가변)

| `type` | Logisim 이름 | 주요 port | code |
|---|---|---|---|
| `AND`, `OR`, `NAND`, `NOR`, `XOR`, `XNOR` | "AND Gate" 등 | `in:[a,b,…]`, `out` | [F:38-44](../src/main/java/circgen/emit/FactoryRegistry.java#L38-L44) |
| `NOT`, `BUFFER` | "NOT Gate", "Buffer" | `in:[a]`, `out` | [F:40,45](../src/main/java/circgen/emit/FactoryRegistry.java#L40) |
| `PLA` | "PLA" | `In` (in_width), `Out` (out_width) + `attrs.table` | [F:37](../src/main/java/circgen/emit/FactoryRegistry.java#L37), [P:68](../src/main/java/circgen/emit/PortSpec.java#L68) |

### 시퀀셜·플립플롭 (8)

| `type` | Logisim 이름 | 정적·동적 | 주요 port | code |
|---|---|---|---|---|
| `DFF` | "D Flip-Flop" | 정적 | `D, Clk, Q, Qn, Reset, Preset` | [F:47](../src/main/java/circgen/emit/FactoryRegistry.java#L47), [P:61](../src/main/java/circgen/emit/PortSpec.java#L61) |
| `TFlipFlop` | "T Flip-Flop" | 정적 | `T, Clk, Q, Qn, Reset, Preset` | [F:48](../src/main/java/circgen/emit/FactoryRegistry.java#L48), [P:73](../src/main/java/circgen/emit/PortSpec.java#L73) |
| `JKFlipFlop` | "J-K Flip-Flop" | 정적 | `J, K, Clk, Q, Qn, Reset, Preset` (Clk=idx2, DFF와 다름) | [F:49](../src/main/java/circgen/emit/FactoryRegistry.java#L49), [P:79](../src/main/java/circgen/emit/PortSpec.java#L79) |
| `SRFlipFlop` | "S-R Flip-Flop" | 정적 | `S, R, Clk, Q, Qn, Reset, Preset` | [F:50](../src/main/java/circgen/emit/FactoryRegistry.java#L50), [P:84](../src/main/java/circgen/emit/PortSpec.java#L84) |
| `Register` | "Register" | 정적 | `Q, D, Clk, Reset, En` | [F:52](../src/main/java/circgen/emit/FactoryRegistry.java#L52), [P:94](../src/main/java/circgen/emit/PortSpec.java#L94) |
| `Counter` | "Counter" | 정적 | `Q, D, Clk, Reset, Load, UpDown, En, Carry` | [F:53](../src/main/java/circgen/emit/FactoryRegistry.java#L53), [P:120](../src/main/java/circgen/emit/PortSpec.java#L120) |
| `ShiftRegister` | "Shift Register" | 정적 (serial only, length attr) | `IN, SH, CK, CLR, OUT` | [F:54](../src/main/java/circgen/emit/FactoryRegistry.java#L54), [P:243](../src/main/java/circgen/emit/PortSpec.java#L243) |
| `Random` | "Random" | 정적 (LFSR PRNG) | `Q, Clk, En, Reset` + `attrs.seed` | [F:51](../src/main/java/circgen/emit/FactoryRegistry.java#L51), [P:90](../src/main/java/circgen/emit/PortSpec.java#L90) |

### 메모리 (3, 전부 동적: `addr_bits`/`data_bits`)

| `type` | Logisim 이름 | 주요 port | code |
|---|---|---|---|
| `ROM` | "ROM" | `A`, `D` (+ `contents` 배열) | [F:55](../src/main/java/circgen/emit/FactoryRegistry.java#L55), `W:wireMemory` |
| `RAM` | "RAM" | `A, Din, Dout, W, Clk` (sync write, separate Din/Dout 고정) | [F:56](../src/main/java/circgen/emit/FactoryRegistry.java#L56), `W:wireMemory` |
| `DualRAM` | "DualRAM" | A포트 `AddrA, DinA, DoutA, WA, ClkA` × B포트 (총 10) | [F:57](../src/main/java/circgen/emit/FactoryRegistry.java#L57), `W:wireDualRam` |

### 산술 (12)

| `type` | Logisim 이름 | 정적·동적 | 주요 port | code |
|---|---|---|---|---|
| `Adder` | "Adder" | 정적 | `A, B, S, Cin, Cout` | [F:76](../src/main/java/circgen/emit/FactoryRegistry.java#L76), [P:230](../src/main/java/circgen/emit/PortSpec.java#L230) |
| `Subtractor` | "Subtractor" | 정적 | `A, B, Out, Bin, Bout` | [F:80](../src/main/java/circgen/emit/FactoryRegistry.java#L80), [P:220](../src/main/java/circgen/emit/PortSpec.java#L220) |
| `Multiplier` | "Multiplier" | 정적 | `A, B, Out, Cin, Cout` (기본 unsigned) | [F:79](../src/main/java/circgen/emit/FactoryRegistry.java#L79), [P:139](../src/main/java/circgen/emit/PortSpec.java#L139) |
| `Divider` | "Divider" | 정적 | `A, B, Out, Upper, Rem` (기본 unsigned) | [F:84](../src/main/java/circgen/emit/FactoryRegistry.java#L84), [P:161](../src/main/java/circgen/emit/PortSpec.java#L161) |
| `Negator` | "Negator" | 정적 | `In, Out` (signed 2's complement) | [F:86](../src/main/java/circgen/emit/FactoryRegistry.java#L86), [P:187](../src/main/java/circgen/emit/PortSpec.java#L187) |
| `Absolute` | "Absolute" | 정적 | `In, Out, Overflow` | [F:81](../src/main/java/circgen/emit/FactoryRegistry.java#L81), [P:211](../src/main/java/circgen/emit/PortSpec.java#L211) |
| `MinMax` | "MinMax" | 정적 | `A, B, Min, Max` (기본 unsigned) | [F:82](../src/main/java/circgen/emit/FactoryRegistry.java#L82), [P:205](../src/main/java/circgen/emit/PortSpec.java#L205) |
| `SquareRoot` | "SquareRoot" | 정적 | `In, Out, Upper, Rem` | [F:83](../src/main/java/circgen/emit/FactoryRegistry.java#L83), [P:194](../src/main/java/circgen/emit/PortSpec.java#L194) |
| `Comparator` | "Comparator" | 정적 (기본 signed) | `A, B, GT, EQ, LT` | [F:77](../src/main/java/circgen/emit/FactoryRegistry.java#L77), [P:125](../src/main/java/circgen/emit/PortSpec.java#L125) |
| `Shifter` | "Shifter" | 정적 | `In, Sh, Out` (`attrs.shift`=ll/lr/ar/rl/rr) | [F:78](../src/main/java/circgen/emit/FactoryRegistry.java#L78), [P:132](../src/main/java/circgen/emit/PortSpec.java#L132) |
| `BitAdder` | "BitAdder" | 동적 (multi-input popcount) | `In0..In{n-1}`, `Out` | [F:85](../src/main/java/circgen/emit/FactoryRegistry.java#L85), `W:wireBitAdder` |
| `BitFinder` | "BitFinder" | 정적 (CLZ/CTZ) | `Present, Index, In` + `attrs.type`=low1/high1/low0/high0 | [F:87](../src/main/java/circgen/emit/FactoryRegistry.java#L87), [P:181](../src/main/java/circgen/emit/PortSpec.java#L181) |

### 플렉서 (5)

| `type` | Logisim 이름 | 정적·동적 | 주요 port | code |
|---|---|---|---|---|
| `Multiplexer` | "Multiplexer" | 동적 (`select_bits` → In count) | `Sel, In0..In{2^sb-1}, Out` | [F:63](../src/main/java/circgen/emit/FactoryRegistry.java#L63), `W:wireMultiplexer` |
| `Demultiplexer` | "Demultiplexer" | 동적 | `Sel, In, Out0..Out{2^sb-1}` | [F:66](../src/main/java/circgen/emit/FactoryRegistry.java#L66), `W:wireDemultiplexer` |
| `Decoder` | "Decoder" | 동적 | `Sel, Out0..Out{2^sb-1}` (1-hot) | [F:62](../src/main/java/circgen/emit/FactoryRegistry.java#L62), `W:wireDecoder` |
| `PriorityEncoder` | "Priority Encoder" | 동적 | `In0..In{2^sb-1}, EnIn, Out, EnOut, GS` | [F:65](../src/main/java/circgen/emit/FactoryRegistry.java#L65), `W:wirePriorityEncoder` |
| `BitSelector` | "BitSelector" | 정적 (data width 가변) | `Out, In, Sel` + `attrs.group` | [F:64](../src/main/java/circgen/emit/FactoryRegistry.java#L64), [P:174](../src/main/java/circgen/emit/PortSpec.java#L174) |

### 배선 (4)

| `type` | Logisim 이름 | 정적·동적 | 주요 port | code |
|---|---|---|---|---|
| `Clock` | "Clock" | 정적 | `Out` | [F:58](../src/main/java/circgen/emit/FactoryRegistry.java#L58), [P:98](../src/main/java/circgen/emit/PortSpec.java#L98) |
| `Constant` | "Constant" | 정적 | `Out` + `value`, `width` | [F:59](../src/main/java/circgen/emit/FactoryRegistry.java#L59), [P:102](../src/main/java/circgen/emit/PortSpec.java#L102) |
| `Splitter` | "Splitter" | 동적 (port count = width+1) | `Combined`, `"0".."{width-1}"` | [F:60](../src/main/java/circgen/emit/FactoryRegistry.java#L60), `W:wireSplitter` |
| `BitExtender` | "Bit Extender" | 정적 | `Out, In` + `attrs.in_width/out_width/type` | [F:61](../src/main/java/circgen/emit/FactoryRegistry.java#L61), [P:154](../src/main/java/circgen/emit/PortSpec.java#L154) |

### I/O (9)

| `type` | Logisim 이름 | 정적·동적 | 주요 port | code |
|---|---|---|---|---|
| `Button` | "Button" | 정적 | `Out` (모멘터리) | [F:68](../src/main/java/circgen/emit/FactoryRegistry.java#L68), [P:116](../src/main/java/circgen/emit/PortSpec.java#L116) |
| `LED` | "LED" | 정적 | `In` | [F:67](../src/main/java/circgen/emit/FactoryRegistry.java#L67), [P:106](../src/main/java/circgen/emit/PortSpec.java#L106) |
| `RgbLed` | "RGBLED" | 정적 | `Red, Green, Blue` (3비트 컬러) | [F:73](../src/main/java/circgen/emit/FactoryRegistry.java#L73), [P:249](../src/main/java/circgen/emit/PortSpec.java#L249) |
| `HexDigit` | "Hex Digit Display" | 정적 | `Hex` (4비트), `DecPoint` | [F:70](../src/main/java/circgen/emit/FactoryRegistry.java#L70), [P:112](../src/main/java/circgen/emit/PortSpec.java#L112) |
| `SevenSegment` | "7-Segment Display" | 정적 | `A, B, C, D, E, F, G, DP` (각 1비트) | [F:72](../src/main/java/circgen/emit/FactoryRegistry.java#L72), [P:256](../src/main/java/circgen/emit/PortSpec.java#L256) |
| `DotMatrix` | "DotMatrix" | 동적 (`cols`, `rows`, `input_type`) | row/column/select 모드별 상이 | [F:69](../src/main/java/circgen/emit/FactoryRegistry.java#L69), `W:wireDotMatrix` |
| `TTY` | "TTY" | 정적 | `Data`(7비트 ASCII), `Clk`, `WE`, `Clear` (전부 입력) | [F:71](../src/main/java/circgen/emit/FactoryRegistry.java#L71), [P:117](../src/main/java/circgen/emit/PortSpec.java#L117) |
| `LedBar` | "LedBar" | 동적 (`input_type` top-level field) | DotMatrix 패턴 재사용 | [F:74](../src/main/java/circgen/emit/FactoryRegistry.java#L74), `W:wireDotMatrix` |
| `DipSwitch` | "DipSwitch" | 동적 (`width`개 output) | `Out0..Out{width-1}` | [F:75](../src/main/java/circgen/emit/FactoryRegistry.java#L75), `W:wireDipSwitch` |
| `Video` | "RGB Video" | 정적 port count, 동적 widths | `RST, CLK, WE, X, Y, DATA` (전부 input) | [F:71](../src/main/java/circgen/emit/FactoryRegistry.java#L71), [P:263](../src/main/java/circgen/emit/PortSpec.java#L263) |

### 구조 (1)

| `type` | 정적·동적 | 주요 필드 | code |
|---|---|---|---|
| `SUBCIRCUIT` | 동적 (참조 회로 io에 의존) | `of`, `ports`: { io 라벨: net } | `W:wireSubcircuit` |

### 자동 생성 (사용자가 직접 type으로 쓸 일 없음)

| `type` | 용도 |
|---|---|
| `PIN_IN`, `PIN_OUT` | `io.in`/`io.out` 라벨에서 자동 생성 |
| (Tunnel) | 모든 net 연결의 backbone — circ-gen이 직접 생성, 사용자 노출 없음 |

---

## 부품 종류

### 기본 게이트

| `type` | 입력 | 출력 | 비고 |
|---|---|---|---|
| `AND` `OR` `NAND` `NOR` `XOR` `XNOR` | `in: [...]` (≥2) | `out` | `inputs` 가변. `width`로 다중 비트. |
| `NOT` `BUFFER` | `in: [...]` (정확히 1) | `out` | `width`로 다중 비트. |

```json
{"id":"and1", "type":"AND", "inputs":3, "width":8,
 "in":["bus_a","bus_b","bus_c"], "out":"result"}
```

### Wiring

| `type` | 필수 필드 | 포트 |
|---|---|---|
| `Constant` | `value`, `width` (선택) | `Out` |
| `Clock` | — | `Out` (1-bit tick) |
| `Splitter` | `width` (combined bit-width) | `Combined`, `"0"` ~ `"{width-1}"` |

```json
{"id":"c", "type":"Constant", "value":42, "width":8, "ports":{"Out":"const42"}},
{"id":"clk", "type":"Clock", "ports":{"Out":"tick"}},
{"id":"sp", "type":"Splitter", "width":4,
 "ports":{"Combined":"bus", "0":"b0", "1":"b1", "2":"b2", "3":"b3"}}
```

Constant 값은 `Long`으로 파싱. 32-bit all-ones은 `4294967295` 또는 `-1` 모두 OK.

### 산술

| `type` | 포트 | 설명 |
|---|---|---|
| `Adder` | `A`, `B`, `S`, `Cin`, `Cout` | `width`로 비트폭. signed/unsigned는 attrs. |
| `Comparator` | `A`, `B`, `GT`, `EQ`, `LT` | **signed 기본**. |

```json
{"id":"add", "type":"Adder", "width":8,
 "ports":{"A":"x", "B":"y", "Cin":"low", "S":"sum", "Cout":"co"}},
{"id":"cmp", "type":"Comparator", "width":5,
 "ports":{"A":"x", "B":"five5", "LT":"below_five"}}
```

### 플렉서

| `type` | 필수 | 포트 |
|---|---|---|
| `Multiplexer` | `select_bits` | `Sel`, `In0`..`In{2^sb-1}`, `Out`. `width`로 데이터 폭. |
| `Decoder` | `select_bits` | `Sel`, `Out0`..`Out{2^sb-1}` (각 1-bit one-hot) |

`select_bits` 범위: 1~5 (즉 2~32 outputs). Enable 포트는 circ-gen이 자동 비활성화.

```json
{"id":"mux", "type":"Multiplexer", "select_bits":1, "width":8,
 "ports":{"Sel":"sel", "In0":"zero8", "In1":"val", "Out":"out"}},
{"id":"dec", "type":"Decoder", "select_bits":3,
 "ports":{"Sel":"x",
   "Out0":"o0","Out1":"o1","Out2":"o2","Out3":"o3",
   "Out4":"o4","Out5":"o5","Out6":"o6","Out7":"o7"}}
```

### 메모리

| `type` | 포트 |
|---|---|
| `DFF` | `D`, `Clk`, `Q`, `Qn`, `Reset`, `Preset` |
| `Register` | `Q`, `D`, `Clk`, `Reset`, `En` |
| `Counter` | `Q`, `D`, `Clk`, `Reset`, `Load`, `UpDown`, `En`, `Carry` |

```json
{"id":"d1", "type":"DFF",
 "ports":{"D":"in","Clk":"tick","Reset":"rst","Q":"q1"}},
{"id":"reg", "type":"Register", "width":8,
 "ports":{"D":"data_in","Clk":"tick","En":"en","Reset":"rst","Q":"reg_out"}},
{"id":"cnt", "type":"Counter", "width":5, "label":"MyCnt",
 "ports":{"Clk":"tick","Reset":"start","En":"en","UpDown":"low","Q":"count"}}
```

Counter `UpDown`: 1 → up, 0 → down (wrap).

Counter `attrs.max`: 16진수 또는 10진수 정수 문자열로 modulo 상한 지정. 예: `"attrs": {"max": "9"}` → BCD 카운터 (0~9 wrap).

#### ROM/RAM

| `type` | 필수 | 포트 |
|---|---|---|
| `ROM` | `addr_bits`, `data_bits` | `A` (addr), `D` (data out) |
| `RAM` | `addr_bits`, `data_bits` | `A`, `Din`, `Dout`, `W`, `Clk` |

- `addr_bits`: 2~24 (메모리 워드 수 = 2^addr_bits)
- `data_bits`: 1~64 (한 워드 비트폭)
- ROM `contents`: long 배열. 길이는 ≤ 2^addr_bits. 누락 슬롯은 0.
  - 진법은 자유 (`0xFF`, `255` 모두 OK — JSON 숫자)
- RAM 동작: `W=1` AND Clk ↑ → Din을 A번지에 저장. 평시(W=0): Dout = A번지 값.
- RAM은 **separate Din/Dout, sync write, line-enables(=always selected)** 모드 고정.
  - 이 모드에서 Sel/OE 포트는 노출 안 됨 (항상 enabled).

```json
{"id":"rom", "type":"ROM",
 "addr_bits":4, "data_bits":8,
 "contents":[0, 1, 2, 4, 8, 16, 32, 64,
             128, 255, 170, 85, 0, 0, 0, 0],
 "ports":{"A":"addr", "D":"data"}},

{"id":"ram", "type":"RAM", "label":"Scratch",
 "addr_bits":8, "data_bits":8,
 "ports":{"A":"addr", "Din":"data_in", "Dout":"data_out",
          "W":"we", "Clk":"tick"}}
```

### I/O

| `type` | 필수 | 포트 |
|---|---|---|
| `Button` | `label` | `Out` (1-bit, 모멘터리) |
| `LED` | — | `In` (1-bit) |
| `DotMatrix` | `cols`, `rows`, `input_type` | 모드에 따라 다름 |
| `HexDigit` | — | `Hex` (4-bit), `DecPoint` (1-bit) |
| `Video` | `cols`, `rows` | `RST`, `CLK`, `WE`, `X`, `Y`, `DATA` (전부 입력) |

`HexDigit`: 4-bit 값 → 0~9, A~F 16진수 자동 디코딩. 10진수만 표시하려면 입력값을 0~9로 제한 (예: Counter `attrs.max=9`).

DotMatrix 포트:
- `input_type: "row"` → `Row0` ~ `Row{rows-1}` (각 `cols`-bit)
- `input_type: "column"` → `Col0` ~ `Col{cols-1}` (각 `rows`-bit)
- `input_type: "select"` → `ColSel` (`cols`-bit), `RowSel` (`rows`-bit) — 단점: 두 점 동시 표시 시 4점 cross

비트 매핑:
- row 모드 Row_i 내: **bit 0 → 오른쪽 끝**, bit (cols-1) → 왼쪽 끝
- select 모드 ColSel: **bit 0 → 왼쪽 끝**, bit (cols-1) → 오른쪽 끝 (row와 반대!)

```json
{"id":"m", "type":"DotMatrix", "cols":8, "rows":8, "input_type":"row",
 "ports":{
   "Row0":"r0", "Row1":"r1", "Row2":"r2", "Row3":"r3",
   "Row4":"r4", "Row5":"r5", "Row6":"r6", "Row7":"r7"
 }}
```

#### Video (RGB 프레임버퍼 디스플레이)

쓰기 가능한 프레임버퍼. `(X, Y)` 좌표에 `DATA`(색)를 `WE=1` + `CLK` 상승엣지에 기록. 그레이스케일/컬러 이미지를 회로가 그려서 띄울 때 사용 (DotMatrix는 셀당 1비트, Video는 멀티비트 픽셀).

- `cols`/`rows`: 해상도(픽셀 가로/세로). **X 폭 = ⌈log2(cols)⌉, Y 폭 = ⌈log2(rows)⌉ 자동 계산.**
- `attrs.color`: 컬러 모드 → `DATA` 폭(bpp) 결정. 예: `"Grayscale (4 bit)"`(4비트), `"888 RGB (24 bit)"`(24비트, 기본). 다른 값은 Logisim RGB Video의 color 옵션 문자열 그대로.
- 포트는 전부 입력: `RST`(1), `CLK`(1), `WE`(1), `X`, `Y`, `DATA`.

```json
{"id":"vid", "type":"Video", "cols":8, "rows":8,
 "attrs":{"color":"Grayscale (4 bit)"},
 "ports":{"RST":"rst", "CLK":"tick", "WE":"high",
          "X":"vx", "Y":"vy", "DATA":"pix"}}
```

ROM 이미지를 Counter로 래스터 스캔해 Video에 그리는 식으로 쓴다.

### 구조

| `type` | 필수 | 포트 |
|---|---|---|
| `SUBCIRCUIT` | `of` | `ports`: { 참조 회로의 io 라벨 : 현재 회로의 net } |

모든 `io.in` + `io.out` 라벨을 빠짐없이 매핑해야 함. 중첩 가능 (SUBCIRCUIT 안에 SUBCIRCUIT).

```json
{"id":"sub", "type":"SUBCIRCUIT", "of":"obstacle_motion",
 "ports":{
   "tick":"global_tick", "start":"start_signal",
   "en":"keep_run", "obs_x":"obs_x_net"
 }}
```

---

## Net 규칙

- net은 **그냥 문자열**. 같은 문자열을 쓰면 같은 net.
- 한 net에 **여러 reader** (fan-out): OK.
- 한 net에 **여러 driver** (driver 충돌): 에러.
- Splitter는 양방향이라 driver 충돌 검사에서 예외.
- net 이름이 `_` 시작 또는 `*nc<숫자>` 패턴 (예: `nc20`, `rnc31`, `_nc20`)이면 **명시적 미사용 마커** — dangling driver 경고 안 띄움.

---

## 매크로 (foreach)

반복되는 컴포넌트를 한 번에 표현:

```json
{"foreach": {"i": [0, 20]}, "template":
  {"id":"r{i}", "type":"Register", "width":16,
   "ports":{"D":"d{i}", "Clk":"tick", "Reset":"rst",
            "En":"en{i}", "Q":"row{i}"}}}
```

- `foreach` 안의 변수: `[start, end)` 반쯤 열린 범위 (Python style)
- 다중 변수: `{"i": [0,4], "j": [0,3]}` → 4×3 = 12회 (Cartesian product)
- `template`: 단일 객체 또는 배열 (배열이면 각 iteration마다 모든 객체 생성)
- placeholder 치환: 문자열 안의 `{var}`, `{var+1}`, `{var-3}`, `{var*2}` (단순 산술)
- 중첩 foreach 가능 (`template` 안에 또 `foreach`)

### Ports object 안에서 foreach

`ports` 매핑이 많은 부품 (32-port Decoder 등)에선 ports object 자체 안에 `foreach` + `template` 키 사용:

```json
{"id":"dec", "type":"Decoder", "select_bits":5,
 "ports":{
   "Sel": "write_y",
   "foreach": {"i": [0, 20]},
   "template": {"Out{i}": "sy{i}"},
   "Out20":"nc20","Out21":"nc21","Out22":"nc22","Out23":"nc23",
   "Out24":"nc24","Out25":"nc25","Out26":"nc26","Out27":"nc27",
   "Out28":"nc28","Out29":"nc29","Out30":"nc30","Out31":"nc31"
 }}
```

정적 키 + foreach 혼합 가능. foreach가 정적 키를 덮어쓰지 않음 (정적 먼저 처리 후 foreach가 추가/overwrite).

치환 예:
```
"{i}" with i=5  → "5"
"row{i}" with i=12  → "row12"
"sy{i-3}" with i=5  → "sy2"
"r{i*2}" with i=3  → "r6"
```

placeholder가 binding에 없으면 그대로 둠 (사용자가 직접 처리할 거라고 가정).

---

## Validator 검사 규칙

## Validator 검사 규칙

빌드 전에 Validator가 자동 실행. 위반 시 명확한 에러 메시지로 거절.

### 에러 (빌드 실패)
1. `main`이 `circuits` 안에 존재
2. 모든 `SUBCIRCUIT.of`가 `circuits` 안에 존재 (순환 참조 금지)
3. 각 net에 정확히 1개의 driver
4. 각 net에 ≥ 1개의 consumer (그래야 의미 있음)
5. `inputs` 값이 `in` 배열 길이와 일치
6. `id`는 회로 내 유일
7. 부품의 `type`은 알려진 종류
8. SUBCIRCUIT port가 참조 회로의 io 라벨에 존재
9. **component `label`이 같은 회로의 Pin 라벨과 case-insensitive 충돌 안 함** (Logisim의 nested SUBCIRCUIT 환경 버그 회피용)
10. **Net width 일치** (v3): 한 net을 사용하는 모든 driver/consumer가 같은 비트폭이어야. 16-bit data를 1-bit control input에 연결하는 silent typo 즉시 차단.

### 경고 (빌드는 통과, stderr 출력)
- **Dangling driver**: net에 driver가 있지만 consumer 없음. 흔한 origin은 typo (이름 잘못 적음) 또는 의도적 미사용 (Counter.Carry, Decoder의 사용 안 하는 Out 등).
  - 무시하려면 net 이름을 `_` 또는 `*nc<숫자>` 패턴으로 (예: `_unused_carry`, `nc20`).

---

## 전체 예: Full Adder + Main

```json
{
  "name": "full_adder_demo",
  "main": "main",
  "circuits": [
    {
      "name": "full_adder",
      "io": { "in": ["A","B","Cin"], "out": ["Sum","Cout"] },
      "components": [
        {"id":"x1","type":"XOR","in":["A","B"],          "out":"a_xor_b"},
        {"id":"x2","type":"XOR","in":["a_xor_b","Cin"],  "out":"Sum"},
        {"id":"a1","type":"AND","in":["A","B"],          "out":"and_ab"},
        {"id":"a2","type":"AND","in":["a_xor_b","Cin"],  "out":"and_xor_cin"},
        {"id":"o1","type":"OR", "in":["and_ab","and_xor_cin"], "out":"Cout"}
      ]
    },
    {
      "name": "main",
      "io": { "in": ["IA","IB","ICin"], "out": ["OSum","OCout"] },
      "components": [
        {"id":"fa","type":"SUBCIRCUIT","of":"full_adder",
         "ports": {"A":"IA","B":"IB","Cin":"ICin","Sum":"OSum","Cout":"OCout"}}
      ]
    }
  ]
}
```
