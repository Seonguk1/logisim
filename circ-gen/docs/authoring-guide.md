# circ-gen 작성 가이드

새 회로를 JSON으로 작성할 때 따라할 cookbook. 워크플로우 + 자주 쓰는 패턴 + 알려진 제약. AI 에이전트 대상 — 부품 type 빠르게 찾으려면 먼저 [netlist-schema §부품 카탈로그 (SSOT)](netlist-schema.md#부품-카탈로그-ssot).

---

## 워크플로우

설계는 **계층적으로**, JSON은 **기계적으로** 옮긴다. 두 단계를 섞지 말 것.

### 0단계 — Logisim 내장 부품부터 점검 (필수)

회로를 짜기 전에 *"이 패턴이 Logisim 표준 부품에 이미 있는가?"* 한 번 확인.

> ❌ **잘못**: "circ-gen에 없네 → 그럼 게이트 조합으로 직접 만들자."
> ✅ **올바름**: "circ-gen에 없네 → [`netlist-schema 카탈로그`](netlist-schema.md#부품-카탈로그-ssot) 다시 확인 → 진짜 없으면 circ-gen에 추가 ([pipeline-architecture §6.1](pipeline-architecture.md#6-1-새-부품-추가-예-xor3))."

CV 라인버퍼에서 inline `Register` 515개를 `ShiftRegister(64)` 8개로 바꿔 **약 11× 컴포넌트 감축** 실측 ([cv-hardware-plan §9-6](cv-hardware-plan.md)). 자주 빠뜨리는 후보:

- N단 Register 체인 → `ShiftRegister`
- 비트 카운트(template match) → `BitAdder` (popcount)
- 부호/0 확장 → `BitExtender` (Splitter+Constant 대신)
- 비트필드 추출 → `BitSelector`
- argmax → `PriorityEncoder` (MUX 트리 대신)
- 절댓값 / 최소·최대 → `Absolute` / `MinMax`
- 차이 → `Subtractor`
- 임의 진리표 → `PLA`

### 1단계 — 모듈 분해 (top-down)

만들 회로를 큰 덩어리부터 잘게 쪼갠다.

> 예: "다이노 게임" → (장애물 이동, 공룡 점프, 충돌 판정, 화면 합성, 상태 머신) 의 5개 모듈

각 모듈이 **무슨 역할을 하는지** 한 문장으로 적을 수 있어야 한다.

### 2단계 — 모듈별 I/O 정의

각 모듈의 **입력**과 **출력**을 라벨로 명시.

```
obstacle_motion:
  in:  tick (1), start (1), en (1)
  out: obs_x (5)
```

비트폭(width)까지 적어둔다. 모듈 사이를 연결할 때 폭이 안 맞으면 빌드 에러.

### 3단계 — 모듈 내부의 부품과 연결

각 모듈을 어떤 부품으로 구성할지, 부품 간 net 이름을 어떻게 정할지 결정.

```
obstacle_motion 내부:
  - Constant "low" (값=0) → net "low"
  - Counter (Clk=tick, Reset=start, En=en, UpDown=low, Q=obs_x)
```

### 4단계 — JSON 작성 (transcription)

위에서 정한 걸 그대로 JSON으로 옮긴다. 설계 결정이 이미 다 됐으면 이 단계는 **순수 transcription** — 새로 고민할 게 없어야 한다.

```json
{
  "name": "obstacle_motion",
  "io": {
    "in":  ["tick", "start", "en"],
    "out": ["obs_x"],
    "widths": {"tick":1, "start":1, "en":1, "obs_x":5}
  },
  "components": [
    {"id":"low", "type":"Constant", "value":0, "ports":{"Out":"low"}},
    {"id":"cnt", "type":"Counter", "width":5, "label":"ObsCnt",
     "ports":{"Clk":"tick", "Reset":"start", "En":"en", "UpDown":"low", "Q":"obs_x"}}
  ]
}
```

### 5단계 — 빌드 & Logisim에서 확인

```bash
java -cp "..." circgen.Main my_circuit.json build/my_circuit.circ
```

Validator가 거르는 에러는 다 잡고 → 빌드 → Logisim에서 열어 동작 확인. 시각/타이밍은 직접 봐야 알 수 있다.

> **원칙**: JSON 작성 중에 설계가 바뀌면 4단계에서 머리 굴리지 말고 1–3단계로 돌아가 계획을 먼저 업데이트.

---

## 기본 구조

```json
{
  "name": "design_name",
  "main": "main",
  "circuits": [
    { "name": "sub1", "io": {...}, "components": [...] },
    { "name": "main", "components": [...] }
  ]
}
```

- `main`: 최상위 회로 이름. `circuits` 안에 있어야 함.
- `circuits`: 회로 정의 배열. 순서 무관 (위상 정렬 자동).
- 각 회로:
  - `io.in` / `io.out`: 외부 핀 라벨. 자동으로 Pin 컴포넌트 생성.
  - `io.widths`: 각 라벨의 비트폭 (기본 1).
  - `components`: 회로 내부 부품 목록.

---

## 패턴 카탈로그

### 1. 조합회로 — 게이트 직결

```json
{"id":"x1", "type":"XOR", "in":["a","b"], "out":"sum"}
```

- 다중 입력: `"inputs": 5` 와 `"in":["j1","j2","j3","j4","j5"]` 같이 명시 (`inputs` 생략 시 `in.length`로 추정).
- 게이트 width: `"width": 8` 추가하면 bus-wise 게이트.

### 2. 다중 비트 데이터 경로

```json
{"id":"or_r7", "type":"OR", "inputs":2, "width":8,
 "in":["obs_mask","dino_b"], "out":"row7"}
```

`obs_mask`와 `dino_b`가 둘 다 8-bit net이면 8-bit OR이 비트별로 수행.

### 3. Counter

```json
{"id":"cnt", "type":"Counter", "width":3, "label":"MyCnt",
 "ports":{
   "Clk":"tick", "Reset":"rst", "En":"en", "UpDown":"low",
   "Q":"count", "Carry":"wrap"
 }}
```

- `UpDown=1` → up, `UpDown=0` → down (wrap).
- `En=0` → 동결.
- `Reset=1` → Q를 0으로 강제 (비동기).
- **주의**: 전원 켜진 직후 Q는 UNKNOWN. 사용자가 한 번 `Reset`을 1→0 토글해야 깨끗한 상태가 됨 (`feedback_dont_defer_layout_fixes` 메모 참조).

### 4. D Flip-Flop chain — 펄스 스트레처

1-tick 펄스를 N-tick high로 늘리는 패턴:

```json
{"id":"d1", "type":"DFF", "ports":{"D":"in_pulse","Clk":"tick","Reset":"rst","Q":"q1"}},
{"id":"d2", "type":"DFF", "ports":{"D":"q1",     "Clk":"tick","Reset":"rst","Q":"q2"}},
{"id":"d3", "type":"DFF", "ports":{"D":"q2",     "Clk":"tick","Reset":"rst","Q":"q3"}},
{"id":"or", "type":"OR", "inputs":3, "in":["q1","q2","q3"], "out":"stretched"}
```

`in_pulse`가 1 tick high이면 `stretched`는 3 tick high. DFF 개수로 지속 시간 조절.

### 5. Sticky latch — OR-dominant set

DFF 1개 + 조합 게이트로 SR-latch 비슷한 동작:

```json
{"id":"nh",  "type":"NOT", "in":["clear"], "out":"not_clear"},
{"id":"akr", "type":"AND", "inputs":2, "in":["q","not_clear"], "out":"keep"},
{"id":"od",  "type":"OR",  "inputs":2, "in":["set","keep"], "out":"d"},
{"id":"dff", "type":"DFF", "ports":{"D":"d","Clk":"tick","Reset":"low","Q":"q"}}
```

- `set=1` 이면 다음 tick에 q=1로 안착 (OR-dominant).
- `clear=1` 이면 다음 tick에 q=0.
- 둘 다 0이면 q 그대로 유지.
- `q` 초기 UNKNOWN이라도 `set` 한 번 누르면 안착 (OR과 UNKNOWN의 동작).

### 6. Bit-mask 생성 — Decoder + Splitter

3-bit 값 `x`(0~7)를 8-bit one-hot mask로:

```json
{"id":"dec", "type":"Decoder", "select_bits":3,
 "ports":{"Sel":"x",
   "Out0":"b0","Out1":"b1","Out2":"b2","Out3":"b3",
   "Out4":"b4","Out5":"b5","Out6":"b6","Out7":"b7"}},
{"id":"sp", "type":"Splitter", "width":8,
 "ports":{"Combined":"mask",
   "0":"b0","1":"b1","2":"b2","3":"b3",
   "4":"b4","5":"b5","6":"b6","7":"b7"}}
```

`x=3`이면 Out3만 high → mask = `0b00001000`.

비트 순서 뒤집고 싶으면 `x` 앞에 `NOT` 한 단계 추가.

### 7. 2:1 MUX 분기 — 조건부 선택

```json
{"id":"mux", "type":"Multiplexer", "select_bits":1, "width":3,
 "ports":{"Sel":"cond", "In0":"val_when_0", "In1":"val_when_1", "Out":"result"}}
```

`cond=0` → `result=val_when_0`, `cond=1` → `result=val_when_1`.
`width`로 데이터 폭 지정.

### 8. Comparator 범위 체크 (signed trick)

`x ∈ {1,2,3,4}` 같은 범위 검사:

```json
{"id":"zero", "type":"Constant", "value":0, "width":5, "ports":{"Out":"zero5"}},
{"id":"five", "type":"Constant", "value":5, "width":5, "ports":{"Out":"five5"}},
{"id":"gt",   "type":"Comparator", "width":5,
 "ports":{"A":"x", "B":"zero5", "GT":"above_zero"}},
{"id":"lt",   "type":"Comparator", "width":5,
 "ports":{"A":"x", "B":"five5", "LT":"below_five"}},
{"id":"and",  "type":"AND", "inputs":2, "in":["above_zero","below_five"], "out":"in_range"}
```

Comparator는 **signed** 기본. `x`가 5-bit unsigned (0~31)일 때, signed로는 음수(16~31)로 해석돼서 `GT 0`이 자동으로 FALSE → 범위에서 제외됨. 결과적으로 `in_range`가 `{1,2,3,4}` 정확히 잡힘.

### 9. SUBCIRCUIT — 모듈 인스턴스화

정의된 회로를 다른 회로 안에서 사용:

```json
{"id":"sub", "type":"SUBCIRCUIT", "of":"obstacle_motion",
 "ports":{
   "tick":"global_tick",
   "start":"start_signal",
   "en":"keep_run",
   "obs_x":"obs_x_net"
 }}
```

- `of`: 참조할 회로 이름.
- `ports`: { 참조 회로의 io 라벨 : 현재 회로의 net 이름 }.
- 모든 io.in / io.out 라벨을 매핑해야 함.
- **중첩 가능** — SUBCIRCUIT 안에 또 SUBCIRCUIT.

### 10. DotMatrix — row 모드 화면 출력

`8 cols × 8 rows`:

```json
{"id":"m", "type":"DotMatrix", "cols":8, "rows":8, "input_type":"row",
 "ports":{
   "Row0":"r0_mask", "Row1":"r1_mask", "Row2":"r2_mask", "Row3":"r3_mask",
   "Row4":"r4_mask", "Row5":"r5_mask", "Row6":"r6_mask", "Row7":"r7_mask"
 }}
```

각 Row 입력은 `cols`-bit 폭. **bit i → col (cols-1-i)** (bit 0 = 오른쪽 끝, bit 7 = 왼쪽 끝).

`input_type` 옵션:
- `"row"`: 각 행 독립 제어 (위 예).
- `"column"`: 각 열 독립 (`"Col0"` ~ `"Col{cols-1}"`).
- `"select"`: `ColSel` + `RowSel` 두 입력만으로 교차점 1픽셀 — 단, **두 점 동시 표시 시 4점 cross**가 됨.

### 11. Button / LED / Clock — 외부 자극

```json
{"id":"btn", "type":"Button", "label":"START", "ports":{"Out":"start"}},
{"id":"led", "type":"LED", "ports":{"In":"signal"}},
{"id":"clk", "type":"Clock", "ports":{"Out":"tick"}}
```

- Button: 모멘터리 (눌렀을 때만 high). 게임 입력에 적합.
- Pin: io.in/out으로 자동 생성. 값을 클릭으로 토글, hold 가능. 스위치 같은 입력에 적합.
- Clock: 자동 tick. `Simulate → Auto-Tick Enabled` (Ctrl+K) 로 활성화.

### 12. ROM — 룩업 테이블 (스프라이트, LUT)

```json
{"id":"sprite", "type":"ROM",
 "addr_bits":4, "data_bits":8,
 "contents":[0x18, 0x3C, 0x7E, 0xFF, 0xFF, 0x7E, 0x3C, 0x18,
             0x00, 0x18, 0x3C, 0x7E, 0x3C, 0x18, 0x00, 0x00],
 "ports":{"A":"sprite_idx", "D":"sprite_row"}}
```

- 주소 4비트(=16 워드) × 데이터 8비트 = 16바이트 LUT
- contents 누락 슬롯은 0
- 조합회로 (Clk 없음): A 바뀌면 D 즉시 변경
- 활용: 스프라이트 ROW 패턴, sin/log 테이블, FSM 전이표, 마이크로코드

흔한 패턴: `Counter` 출력을 ROM `A`에 직결해서 매 tick마다 다음 데이터를 흘리기.

### 13. RAM — 임시 저장 (프레임버퍼, 게임 보드)

```json
{"id":"frame", "type":"RAM", "label":"Frame",
 "addr_bits":8, "data_bits":8,
 "ports":{"A":"addr", "Din":"in", "Dout":"out",
          "W":"write_en", "Clk":"tick"}}
```

- `W=1` AND Clk 상승 → Din을 A번지에 저장
- 평시(W=0): Dout = A번지 현재 값
- 256바이트(8-bit addr × 8-bit data) 메모리
- 시뮬레이션 시작 시 내용은 0이거나 random (preferences에 따라)

활용: 픽셀 버퍼, 게임 상태 (예: Tetris 보드 10×20 → 200셀 = 8-bit addr RAM), 데이터 큐.

### 14. BCD 카운터 + HexDigit — 10진수 표시

```json
{"id":"cnt", "type":"Counter", "width":4, "label":"BCD",
 "attrs":{"max":"9"},
 "ports":{"Clk":"tick","Reset":"rst","En":"hi","UpDown":"hi","Q":"digit"}},

{"id":"disp", "type":"HexDigit",
 "ports":{"Hex":"digit", "DecPoint":"low"}}
```

- `attrs.max=9` → Counter가 0~9 wrap (modulo-10, BCD)
- HexDigit은 입력 4-bit → 0~F 자동 디코딩. 입력이 0~9만 들어가니 10진수 표시
- 자릿수 늘리려면: BCD 카운터를 자릿수만큼 만들고 carry로 다음 자리 enable

여러 자리 점수 표시는 4-bit BCD 카운터 × N개를 carry chain으로 연결.

### 15. ShiftRegister — N단 라인버퍼 / 지연 라인

```json
{"id":"line0", "type":"ShiftRegister", "width":4,
 "attrs":{"length":"64", "parallel":"false"},
 "ports":{"IN":"pix", "SH":"hi", "CK":"tick", "CLR":"rst", "OUT":"line0_out"}}
```

- `attrs.length` 1~64. parallel 출력은 비활성(serial-only) — 둘 다 필요하면 ShiftRegister 체인.
- `SH=1`일 때 Clk 상승엣지마다 한 칸 shift. 라인버퍼/픽셀 지연/스트림 정렬 핵심 부품.
- 포트명은 caps-lock (Logisim 컨벤션). `IN/SH/CK/CLR/OUT`.
- 3×3 슬라이딩 윈도우 라인버퍼 예: [`examples/cv/line_buffer_3x3.json`](../examples/cv/line_buffer_3x3.json) — ShiftRegister 8개 + Register 7개로 256-stride × 2-line 지연 구현.

### 16. BitAdder — popcount (다입력 1비트 합)

```json
{"id":"pop", "type":"BitAdder", "inputs":8,
 "in":["b0","b1","b2","b3","b4","b5","b6","b7"],
 "out":"count"}
```

- 다입력 부품 — `inputs` (또는 `in.length`)로 입력 개수 결정. 각 입력은 데이터 폭(`width`).
- 출력 = sum of 1-bits across inputs. width=1 입력 N개면 출력 폭 = ⌈log2(N+1)⌉.
- 템플릿 매칭에서 XNOR(픽셀, 템플릿) → BitAdder → 일치 픽셀 수.

### 17. PriorityEncoder — argmax / 인덱스 인코딩

```json
{"id":"pe", "type":"PriorityEncoder", "select_bits":3,
 "ports":{"Sel":"_",
   "In0":"score0","In1":"score1","In2":"score2","In3":"score3",
   "In4":"score4","In5":"score5","In6":"score6","In7":"score7",
   "EnIn":"hi", "Out":"top_idx", "EnOut":"_eo", "GS":"any"}}
```

- 입력 N개 중 가장 높은 인덱스의 1을 골라 그 인덱스를 `Out`으로. `GS`=1 iff 입력 중 하나라도 high (any-button 검출에도 활용).
- `select_bits` 1~5 (입력 2~32개). `EnIn`/`EnOut`은 캐스케이드용 — 단독 사용 시 EnIn=high, EnOut은 무시(`_eo`).
- 다중 버튼 → mode 인코딩 + any_btn 검출 동시에 — [`examples/cv/mode_select.json`](../examples/cv/mode_select.json).

### 18. PLA — 임의 진리표 (게이트 더미 대신)

```json
{"id":"lut", "type":"PLA",
 "attrs":{
   "table":"3 2\n000 00\n001 01\n010 01\n011 10\n100 01\n101 10\n110 10\n111 11"
 },
 "ports":{"In":"in3", "Out":"out2"}}
```

- `attrs.table` 첫 줄 `"INBITS OUTBITS"`, 이후 줄마다 `"입력패턴 출력패턴"` (공백 구분). MSB가 첫 문자.
- 누락된 입력 조합은 출력 0. `-` 와일드카드 가능 (예: `"1-- 11"`).
- 임의 조합회로(인코더, 디코더 변종, 활성화 LUT)를 게이트 트리 짜지 않고 한 컴포넌트로. `In`/`Out` 폭은 `table` 첫 줄에서 자동 도출.

---

## 알려진 제약 / Gotchas

### Validator가 자동으로 잡는 것

빌드 전에 Validator가 검사 후 깔끔한 에러 메시지로 거절. 사용자가 외울 필요 없음.

- **미연결 net** (consume 하는데 driver 없음)
- **driver 충돌** (한 net에 driver 2개 이상)
- **알 수 없는 type / port 이름**
- **width 불일치** (io.widths 누락 등)
- **SUBCIRCUIT 라벨 충돌** (component label = 같은 회로의 Pin label, case-insensitive) — Logisim이 nested 환경에서 Pin을 누락시키는 버그를 사전 차단.

### 사용자가 알아야 할 것

- **Counter UNKNOWN-init 트랩**: 시뮬레이션 시작 직후 Counter Q는 UNKNOWN. 한 번 `Reset` 토글해서 0으로 초기화 필요. 이걸 자동으로 처리하려면 `start` 같은 외부 신호를 Counter.Reset에 연결하고, 사용자가 START 버튼 클릭하면 자연스럽게 초기화되도록 설계.

- **DotMatrix row vs select 비트 매핑이 반대**:
  - row 모드 Row_i 내 비트: bit 0 → 오른쪽, bit 7 → 왼쪽
  - select 모드 ColSel: bit 0 → 왼쪽, bit 7 → 오른쪽
  - 둘을 섞어 쓰면 헷갈리니 한 모드로 통일 권장.

- **출력 Pin이 여러 개 동일 값을 가지려면 각각 별도 driver 필요**: 예를 들어 `row0..row6`이 모두 0이어야 한다면 Constant 7개가 필요 (한 Constant로 7개를 못 driver). 또는 nested SUBCIRCUIT으로 묶어 1번만 정의하고 fan-out.

- **Comparator는 signed 기본**: width=5에서 16~31이 음수로 해석됨. 의도와 다르면 unsigned로 attrs에서 변경 (또는 signed 트릭을 의도적으로 활용 — 패턴 8 참조).

- **Decoder/Multiplexer Enable port 기본 활성**: circ-gen이 자동으로 비활성화하므로 사용자가 신경 쓸 일 없음. 다만 attrs로 직접 변경하면 깨질 수 있음.

---

## 디버깅 팁

### 빌드 에러

```
Netlist validation failed:
  - circuit 'foo': net 'bar' is consumed but never driven
```
→ `bar`라는 net을 누가 읽고는 있는데 driver가 없다. JSON에서 `bar`의 driver 추가하거나 오타 수정.

```
circuit 'foo': component 'c1' has label 'X' which collides (case-insensitive)
with Pin label 'x'. ...
```
→ 라벨 충돌. component label 바꾸거나 Pin 이름 바꾸기.

### Logisim에서 동작이 이상할 때

1. **컴포넌트가 UNKNOWN (파란 wire)**: Counter/DFF 초기 상태. Reset 토글로 초기화.
2. **점이 안 보임 / 잘못된 위치**: DotMatrix 비트 매핑(row mode vs select mode) 확인.
3. **신호가 안 변함**: Clock auto-tick이 켜졌는지 확인 (Simulate → Auto-Tick Enabled).
4. **게임 동작이 1 tick 늦음**: DFF는 edge-trigger라 입력 → 출력에 1 cycle delay. 의도된 동작.

### 어떻게 진단하나

생성된 `.circ` 파일을 직접 읽어볼 수 있다 (XML). `<comp>`, `<wire>` (없을 것), `<tunnel>` 요소를 보면 컴포넌트 위치/라벨 확인 가능. 다만 일반적으론 JSON 단계에서 잡는 게 빠름.

---

## 매크로와 파일 분리 (v2)

### foreach로 반복 줄이기

```json
// 80줄 mechanical 작성 대신:
{"foreach": {"i": [0, 20]}, "template": [
  {"id":"en{i}", "type":"AND","inputs":2,
   "in":["sy{i}","write_en"], "out":"e{i}"},
  {"id":"or{i}", "type":"OR","inputs":2, "width":16,
   "in":["row{i}","write_mask"], "out":"d{i}"},
  {"id":"reg{i}", "type":"Register", "width":16, "label":"R{i}",
   "ports":{"D":"d{i}","Clk":"tick","Reset":"rst",
            "En":"e{i}","Q":"row{i}"}}
]}
```

7줄로 60 컴포넌트 생성. 큰 회로(memory array, decoder fan-out, register file)에서 효과 극대.

산술 placeholder (`{i+1}`, `{i-3}`, `{i*2}`)로 이웃 인덱스 참조:
```json
{"foreach": {"i": [3, 20]}, "template":
  {"id":"en_or{i}", "type":"OR","inputs":4,
   "in":["sy{i-3}","sy{i-2}","sy{i-1}","sy{i}"],
   "out":"en_window{i}"}}
```

### 파일 분리로 책임 격리

큰 디자인은 모듈별 파일로:
```
my_design/
├── main.json          ← entry (imports + top-level main 회로)
├── game_core.json     ← 게임 로직
├── board.json         ← 메모리 어레이
└── lib/
    ├── edge_det.json
    └── reduce_or16.json
```

`main.json`:
```json
{
  "name": "my_design", "main": "main",
  "imports": [
    "./game_core.json",
    "./board.json",
    "./lib/edge_det.json",
    "./lib/reduce_or16.json"
  ],
  "circuits": [{"name":"main", ...}]
}
```

빌드: `circgen.Main path/to/main.json out.circ`

장점:
- AI 컨텍스트 부담 ↓ (한 파일 = 한 모듈)
- 책임 분리 명확
- git diff/blame 의미 있음
- 다른 프로젝트에서 lib 재사용

### Dangling driver 경고 활용

빌드 시 stderr에 경고:
```
WARNING: circuit 'game_core': net 'sifted_r1' is driven by ... but has no consumer
```

→ "sifted_r1"이 typo (의도는 "shifted_r1")일 가능성. 빌드 성공해도 회로 동작 안 함. **이 경고가 큰 회로 디버깅에서 P2-1 같은 버그 사전 차단**.

진짜 미사용이면 net 이름을 `_` 시작 또는 `*nc<숫자>` 패턴으로 (예: `nc20`, `_carry_unused`). 그러면 경고 안 뜸.

## 더 보기

- [`netlist-schema.md`](netlist-schema.md) — 모든 type / 필드의 reference 표 + 부품 카탈로그 (SSOT)
- [`../examples/`](../examples/) — 검증된 예제 회로
- [`../CLAUDE.md`](../CLAUDE.md) — 작업 시작점 라우터 + 빌드 명령 + 트랩
- [`../../README.md`](../../README.md) — 레포 전체 overview (사람용)
