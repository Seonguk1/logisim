# Working on circ-gen

이 파일은 **AI 어시스턴트(Claude 등)가 이 프로젝트에서 작업할 때 알아야 할 것**을 정리. 사람도 보면 좋음 (큰 회로 작성 시 가이드).

---

## 무엇인가

circ-gen은 **JSON으로 Logisim Evolution 회로(.circ)를 자동 생성하는 Java CLI**. Logisim Evolution을 라이브러리로 임베드, 사용자는 "어떤 부품을, 어떻게 연결할지"만 JSON으로 적으면 좌표·배치·와이어가 자동으로 처리된다.

전체 개요는 [README.md](README.md). 스키마는 [docs/netlist-schema.md](docs/netlist-schema.md). 작성 패턴은 [docs/authoring-guide.md](docs/authoring-guide.md).

---

## 빌드 / 실행

```bash
# 컴파일
javac -cp "vendor/logisim-evolution/build/libs/logisim-evolution-4.2.0dev-all.jar;vendor/jars/gson-2.10.1.jar;build/classes" \
      -d build/classes \
      src/main/java/circgen/Main.java \
      src/main/java/circgen/emit/*.java \
      src/main/java/circgen/netlist/*.java \
      src/main/java/circgen/layout/*.java

# HierarchyAdvisor는 의존성 0이라 별도 컴파일 가능 (Logisim/Gson 없이)
javac -d build/classes src/main/java/circgen/HierarchyAdvisor.java

# 실행 (단일 파일)
java -cp "build/classes;vendor/logisim-evolution/build/libs/logisim-evolution-4.2.0dev-all.jar;vendor/jars/gson-2.10.1.jar" \
     circgen.Main examples/full_adder.json build/full_adder.circ

# 실행 (imports 사용한 멀티파일 entry)
java -cp "..." circgen.Main examples/macro_demo/main.json build/macro_demo.circ

# 계층 구조 추천 (회로 작성 전 계획용, Phase 2 D)
java -cp build/classes circgen.HierarchyAdvisor 14400 --threshold 15 --name cell
```

Windows classpath 구분자 `;`, Unix는 `:`.

---

## 회로 크기별 작성 전략

| 컴포넌트 수 | 권장 방식 |
|---|---|
| ~50 | 한 회로, mechanical 작성 OK |
| 50~150 | SUBCIRCUIT 한두 개로 모듈 분리 |
| 150~300 | `foreach` 매크로 적극 사용 + SUBCIRCUIT 3~5개 |
| 300+ | **파일 분리 필수** (`imports`) + 매크로 적극 사용 + 단계적 빌드 검증 |

200+ 컴포넌트를 한 SUBCIRCUIT/한 파일에 mechanical 작성하면 net 이름 typo 버그 발생 확률 매우 높음 (실제로 Phase 2 tetris에서 P2-1 발생).

---

## 회로 작성 워크플로우 (큰 회로용)

### 1. 모듈 분해 (top-down) — JSON 쓰기 전에 끝내기
종이/메모에 다음을 정리:
- 어떤 SUBCIRCUIT 필요한가
- 각 SUBCIRCUIT의 I/O (포트 이름 + 비트폭)
- SUBCIRCUIT 사이 데이터 흐름

이 단계 빨리 끝낸 회로일수록 JSON 작성이 mechanical하고 버그 적음. [docs/authoring-guide.md](docs/authoring-guide.md#워크플로우) 참조.

### 2. Bottom-up 작성 + 단계적 빌드
- 재사용 모듈 (edge_det, reduce_or16 같은 helper) 먼저
- 각 SUBCIRCUIT 작성 후 빌드 검증
- 한 번에 다 작성하면 디버깅 지옥

### 3. 파일 분리 (300+ 컴포넌트)
```
my_design/
├── main.json          ← entry (imports + main)
├── module_a.json      ← 한 SUBCIRCUIT
├── module_b.json
└── lib/
    └── edge_det.json  ← 공통 helper
```

[examples/macro_demo/](examples/macro_demo/) 참고.

### 4. 매크로 적극 사용
반복 패턴 (N개 Register, decoder fan-out, register file 등)이 보이면 즉시 `foreach`로:

```json
{"foreach": {"i": [0, 20]}, "template": [
  {"id":"reg{i}", "type":"Register", "width":16,
   "ports":{"D":"d{i}","Clk":"tick","Reset":"rst",
            "En":"en{i}","Q":"row{i}"}}
]}
```

산술 placeholder: `{i+1}`, `{i-3}`, `{i*2}`.  
다중 변수: `{"i":[0,4],"j":[0,3]}` → Cartesian product.

---

## Net 이름 컨벤션

### 일반 net
- 의미 명확하게: `block_r1` (X=0 정렬 원본) vs `block_at_x_r1` (X 시프트 적용)이 헷갈리지 않게
- 같은 의미의 두 변형이면 prefix/suffix로 구분: `*_raw` vs `*_shifted`, `*_const` vs `*_dyn`
- 모듈별 prefix: `bd_row0` (board의 row 0), `gc_collide` (game_core의 collide)

### 명시적 미사용 (dangling driver 경고 silent)
- `_` prefix: `_unused_carry`, `_dangling`
- `*nc<숫자>` 패턴: `nc20`, `rnc31`, `_nc0`

이게 없으면 빌드 시 warning 노이즈가 나옴. Decoder의 사용 안 하는 Out, Adder의 사용 안 하는 Cout 같은 케이스.

---

## 자주 헷갈리는 Trap (반복 사고 방지)

### 1. DotMatrix bit 매핑
**row 모드**: bit 0 = 화면 **오른쪽** 끝, bit (cols-1) = 화면 **왼쪽** 끝.  
**select 모드**: ColSel bit 0 = 화면 **왼쪽** 끝 (row와 반대!).

위치 X에 4-cell 가로 블록 → mask = `0xF` `<<` `(cols-4-X)`.  
X=0, cols=16 → mask = `0xF000` (bits 15..12). **`0x000F` 아님**.

블록이 화면 반대쪽에 표시되거나, 좌/우 버튼이 반대로 동작하면 가장 먼저 의심할 것.

### 2. Counter UNKNOWN-init
시뮬레이션 시작 직후 Counter Q = UNKNOWN. UNKNOWN+1 = UNKNOWN이라 영원히 안 카운트. **RST 한 번 토글하면 Q=0으로 초기화**.

회로 설계 시: Counter Reset을 외부 RST 버튼에 연결 + 사용자에게 "처음에 RST 누르라" 안내.

### 3. Logisim Tick Frequency 기본 1 Hz
자동 동작이 너무 느리거나 안 보이면 **Tick Frequency를 1kHz 이상**으로 올려야 (Simulate → Tick Frequency).  
Counter modulo-256 + 1Hz clock = game tick 한 번에 ~4분. 사용자가 "안 움직인다"고 보고하면 이거 먼저 의심.

### 4. SUBCIRCUIT label collision (nested 환경)
SUBCIRCUIT 내부의 component `label`이 같은 회로의 I/O Pin label과 case-insensitive 충돌하면, **nested 환경에서 Pin이 사라짐**. Validator가 빌드 시점에 잡지만 알아둘 것.

해결: component label에 의미 있는 이름 사용 (`MyCnt`, `ObsCnt` 등). Pin 이름과 다르게.

### 5. Splitter의 양방향성
Splitter는 양방향 부품. Validator의 두 패스 처리로 진짜 driver(Counter Q 등)와 같은 net을 공유해도 충돌 안 일어남. 사용자가 신경 쓸 필요 없음.

### 6. Net width mismatch (v3에서 자동 차단)
같은 net에 driver/consumer의 비트폭 다르면 **빌드 시 에러**. 예: 16-bit Splitter Combined을 Register D (1-bit default)에 연결 → mismatch detect.

해결: component의 `width` attribute 명시 (e.g. `"width":16` for Register). io.in/out 핀은 `io.widths` 설정.

### 7. Logisim ROM contents 포맷
`contents`는 JSON 숫자 배열 (decimal). 빌드 시 자동으로 hex 인코딩. `0x` prefix 안 필요. **단, 큰 값(>32-bit)은 Long으로 처리** — width=32 ROM의 0xFFFFFFFF는 `4294967295` 또는 `-1` 둘 다 OK.

---

## Validator 활용

빌드 시 자동 실행. 다음을 자동으로 잡음:
- 미연결 net (driver 없음)
- 다중 driver 충돌
- SUBCIRCUIT 인터페이스 mismatch
- Counter ATTR_MAX 같은 attribute 오류
- 위 #4 label collision

**Warning (stderr)**: dangling driver. 흔히 typo의 증거. 큰 회로 빌드 후 항상 warning 한 번 확인.

---

## Phase 1 → Phase 2 → Phase 3 사고

회로 작성 시 단계 분리:
- **Phase 1**: 핵심 메커니즘만 (게임 한 가지 동작). 다른 모든 거 생략.
- **Phase 2**: 다양성 추가 (여러 블록, 여러 상태).
- **Phase 3**: 폴리시 (점수, 게임 오버, 효과 등).

한 번에 풀 Phase 3까지 가려면 디버깅 지옥. **단계적 빌드 + 검증** 우선.

---

## 디버깅 절차

회로가 의도대로 동작 안 할 때 순서대로:

1. **빌드 에러**: Validator 메시지 그대로 읽기. 대부분 명확.
2. **빌드 성공 but 동작 이상**:
   - Tick Frequency 확인 (위 #3)
   - Counter UNKNOWN-init: RST 토글 (위 #2)
   - DotMatrix 반대 동작: bit 매핑 (위 #1)
3. **render와 logic 불일치** (block이 시각적으로 안 움직이지만 lockdown은 정확):
   - render가 raw mask 쓰고 있는 거 의심 (Phase 2 P2-1 패턴)
   - shifted/transformed net을 통과시키는지 확인
4. **net이 의도와 다른 곳으로 감**:
   - dangling driver warning 확인 (typo 잡힘)
   - 같은 의미 두 net 이름 헷갈림 확인 (`block_r1` vs `block_r_1` 같은)

---

## 지원 부품 (현재)

**기본 게이트**: `AND`, `OR`, `NAND`, `NOR`, `XOR`, `XNOR`, `NOT`, `BUFFER`  
**시퀀셜**: `DFF`, `Register`, `Counter`  
**산술**: `Adder`, `Comparator`, `Shifter`  
**플렉서**: `Multiplexer`, `Decoder`  
**메모리**: `ROM`, `RAM`  
**배선**: `Splitter`, `Constant`, `Clock`  
**I/O**: `Button`, `LED`, `DotMatrix`, `HexDigit`, `Video` (RGB 프레임버퍼)  
**구조**: `SUBCIRCUIT`

새 부품 추가는 [src/main/java/circgen/emit/FactoryRegistry.java](src/main/java/circgen/emit/FactoryRegistry.java) + [PortSpec.java](src/main/java/circgen/emit/PortSpec.java) 두 곳. 정적 포트면 두 줄이면 끝, 동적 포트(ROM/RAM 같은)면 Emitter에 dedicated wire 함수 + Validator 분기 필요.

---

## 알려진 미해결 (TODO)

- ROM/RAM의 attribute 매핑이 LINE_ATTR=SINGLE + line-enables로 고정. Sel/OE 포트 필요한 경우 attribute 노출 필요.
- 매크로 `foreach`가 `ports` object 안에선 동작 안 함 (object의 동적 key 생성 미지원). 32-port Decoder 같은 경우 여전히 mechanical 작성 필요.
- Comparator의 signedness가 signed로 고정. unsigned 옵션 attribute 노출 필요.
- Visualization 도구 없음. 큰 회로 디버깅 시 그래프 출력하면 도움 될 듯.

---

## 테스트 산출물 정리 (필수)

작업 중 만든 임시 파일·이미지·.circ는 검증 끝나는 즉시 지운다. 잔재가 쌓이면 활성 자산과 cruft 구분이 어려워지고 큰 정리 작업이 다시 필요해짐.

- **언제 만드는가**: smoke test, 임시 회로, 디버그 캡처, 한 번만 쓰는 sanity 이미지
- **언제 지우는가**: 그 테스트의 결과가 확인되고 다음 단계로 넘어가는 시점. **세션 끝나기 전에 반드시.**
- **무엇이 예외인가**: development_log.md 등 문서에서 참조되는 sample 이미지, 인쇄용 종이(`matrix_page_*.png` 등), 학습 데이터셋

새 파일을 만들 때 "이게 1회용인지 영구 자산인지" 한 번 자문하고, 1회용이면 가능하면 `/tmp/` 또는 `data/_scratch/` 같이 분리된 위치에 만들어서 일괄 삭제 쉽게.

---

## 변경 시 주의

- **부품 추가**: Validator의 `isKnownType` 자동 처리 (PortSpec.isKnown 통한 자동 인식). Validator에 명시적 case 추가는 dynamic-port 부품만.
- **Emitter 변경**: Splitter는 두 패스로 처리 (양방향이라). 새 양방향 부품 추가 시 같은 패턴 따를 것.
- **회로 emit 후 좌표/배치 확인 안 함**: Logisim에서 직접 열어 시뮬레이션 검증 필수. 단위 테스트로는 안 됨.
- **regression**: 큰 변경 후 모든 examples 빌드 확인 (`for f in examples/*.json; do circgen.Main "$f" "/tmp/$(basename $f).circ"; done`).
