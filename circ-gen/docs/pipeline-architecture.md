# circ-gen 파이프라인 아키텍처

> JSON 넷리스트 → `.circ` 까지 어떻게 흘러가는지, 어떤 파일이 무엇을 책임지는지.
> 새 부품 / 새 기능을 추가할 때 어디를 건드려야 하는지 한 장에 정리.
>
> 작성: 2026-05-23 (Phase 1/2 작업 마무리 시점 스냅샷)

---

## 1. 한 줄 요약

**`Main` 진입 → JSON 파싱 (`NetlistParser`) → 검증 (`Validator`) → in-memory `LogisimFile` 빌드 (`Emitter`) → XML 출력**.
중간에 좌표 계산(`Placer`)과 매크로 확장(`MacroExpander`/`HierarchyExpander`)이 끼어든다.

---

## 2. 5단계 파이프라인

```
┌────────────┐     ┌──────────────────┐     ┌───────────┐     ┌──────────┐     ┌────────────┐
│  JSON 파일  │──▶ │ NetlistParser    │──▶ │ Validator │──▶ │ Emitter  │──▶ │  .circ XML  │
│  (entry +  │     │ + ImportResolver │     │           │     │ + Placer │     │            │
│  imports)  │     │ + MacroExpander  │     │           │     │          │     │            │
└────────────┘     │ + HierarchyExp.  │     └───────────┘     └──────────┘     └────────────┘
                   │ + ComponentParser│
                   └──────────────────┘
   1. 디스크 IO        2. JSON → Netlist     3. 정합성    4. Netlist →     5. 직렬화
                                                          LogisimFile
```

각 단계의 입출력:

| 단계 | 입력 | 출력 | 진입점 |
|---|---|---|---|
| 1. 파싱 | `entry.json` 경로 | `Netlist` record 트리 | `NetlistParser.parseFile(Path)` |
| 2. 검증 | `Netlist` | (errors throw, warnings stderr) | `Validator.validate(Netlist)` |
| 3. 빌드 | `Netlist` | `LogisimFile` (in-memory) | `Emitter.build(Netlist)` |
| 4. 직렬화 | `LogisimFile` | `.circ` XML | `HeadlessExporter.write(...)` (Logisim) |

(2와 3 사이에는 별도 데이터 변환 없음 — Validator는 검증만, Emitter가 다시 Netlist를 읽음.)

---

## 3. 패키지 구조

```
circ-gen/src/main/java/circgen/
├── Main.java (31줄)             ← 진입점: 인자 파싱 → parse → validate → emit
├── ExportImage.java (207줄)     ← 별도 진입점: 이미지 PNG export + YOLO 라벨
├── HierarchyAdvisor.java        ← 별도 진입점: 계층 추천 CLI (Logisim 의존성 0)
├── Spike.java (DEAD)            ← 초기 prototype, 빌드 대상 아님
│
├── netlist/                     Layer 1: 입력 처리
│   ├── Netlist.java             4개 record (immutable) — 파싱 결과 표현
│   ├── NetlistParser.java       오케스트레이터 (88줄)
│   ├── JsonUtil.java            JSON IO + 필드 헬퍼
│   ├── ImportResolver.java      imports 그래프 재귀 순회
│   ├── ComponentParser.java     JsonObject → Netlist.Circuit/Component
│   ├── MacroExpander.java       foreach/template + 변수 치환
│   ├── HierarchyExpander.java   group_size 자동 SUBCIRCUIT 분해
│   ├── Validator.java           오케스트레이터 (270줄)
│   ├── ComponentValidator.java  type별 dispatch 검증
│   └── NetWidthTracker.java     net 비트폭 일관성
│
├── emit/                        Layer 2: 출력 처리
│   ├── Emitter.java             오케스트레이터 (259줄)
│   ├── FactoryRegistry.java     type → Logisim ComponentFactory 매핑
│   ├── PortSpec.java            정적 부품 포트 metadata
│   ├── AttrsBuilder.java        AttributeSet 빌드 (type별 dispatch)
│   ├── Wirer.java               컴포넌트 포트를 net으로 연결 (type별 dispatch)
│   ├── PinPlacer.java           Pin/Tunnel 배치 + 효과적 bounds 계산
│   └── ToolbarSetup.java        Logisim 기본 toolbar
│
└── layout/
    └── Placer.java              위상 정렬 + 2D 격자 + 동적 spacing
```

**파일 분할 원칙** (Phase 1):
- 오케스트레이터 파일은 200~280줄 이하, 다른 파일에 호출만 위임
- type-specific dispatch는 `*Validator` / `*Builder` / `*Wirer` 형태
- 한글 주석에 "전체 흐름 보려면 X() 본문 N단계만 읽으면 끝" 안내

---

## 4. 데이터 흐름

### 4-1. 핵심 데이터 타입 — `Netlist` record 트리

```
Netlist                   (top-level, immutable)
 ├ name: String
 ├ main: String           (entry circuit 이름)
 └ circuits: List<Circuit>
       │
       └─ Circuit
            ├ name: String
            ├ io: Io                       (in/out 라벨 + 비트폭)
            └ components: List<Component>
                  │
                  └─ Component             (19+1 nullable 필드 union)
                      ├ id, type           (필수)
                      ├ ports: Map         (port 이름 → net)
                      ├ width, value, contents, addrBits, ...
                      ├ layout, autoLayout  (좌표 hint)
                      └ ... (type별 옵션 필드)
```

`Component`가 19개 nullable 필드 union인 건 의도적 — type별 dispatcher 패턴이 요구하는 형태.
[Netlist.java](../src/main/java/circgen/netlist/Netlist.java) 참조.

### 4-2. 호출 흐름 상세

```
Main.main(args)
  │
  ├─ NetlistParser.parseFile(entry)
  │    ├─ JsonUtil.readJson(entry)                    [Gson 파싱]
  │    ├─ ImportResolver.collectAll(entry, root)
  │    │    ├─ resolveImports() [재귀]
  │    │    └─ addCircuitsFromRoot()
  │    │         ├─ HierarchyExpander.preprocessCircuit()  ← group_size 분해
  │    │         └─ ComponentParser.parseCircuit()
  │    │              ├─ parseIo()
  │    │              └─ parseComponentsArray()
  │    │                   └─ MacroExpander.expandForeach() ← foreach 확장
  │    └─ → Netlist(name, main, circuits)
  │
  ├─ Validator.validate(netlist)
  │    └─ for each circuit:
  │         ├─ seedFromIo()                 [io.in을 driver로, io.out을 consumer로]
  │         ├─ ComponentValidator.validate() [16가지 type dispatch + byPortSpec fall-through]
  │         ├─ NetWidthTracker.recordAll()
  │         ├─ checkUndrivenNets()
  │         ├─ warnDanglingDrivers()
  │         └─ checkCircuitNameNetCollision()
  │
  └─ Emitter.emit(netlist, outputStream)
       └─ build(netlist)
            ├─ ToolbarSetup.setup()
            ├─ createEmptyCircuits()         [SUBCIRCUIT factory 사전 셋업]
            ├─ topoSortCircuits()            [leaf → 부모 의존성 순서]
            └─ for each circuit (topo order):
                 ├─ buildAllAttrs()           ← AttrsBuilder (type별 dispatch)
                 ├─ computePlacement()
                 │    └─ Placer.place()
                 │         ├─ synthesizeAutoLayout()  ← Phase 2 A
                 │         ├─ partitionByHint()
                 │         ├─ placeWithHints()         (1D layout hint + 2D auto)
                 │         └─ placeTopologically()    (depth × column)
                 ├─ createInstances()         ← ComponentFactory.createComponent
                 └─ wireAllPins()             ← Wirer + PinPlacer (Tunnel 배치)
```

---

## 5. 부수 진입점

### `ExportImage`
JSON → in-memory LogisimFile → PNG 렌더링.
`Emitter.build()`까지 공유 후 `Circuit.draw()`로 분기.
CV term project의 학습 데이터셋 생성에 사용 (YOLO 라벨도 같이).

### `HierarchyAdvisor`
완전히 독립. Logisim/Gson 의존성 0.
N을 받아 소인수분해 → threshold 이하 그리디 묶기로 계층 추천.
회로 작성 *전* 계획용.

---

## 6. 확장 포인트 — "X를 추가하려면 어디를?"

부품 전체 카탈로그(정적·동적 분류 + port·attr·앵커) → [netlist-schema §부품 카탈로그 (SSOT)](netlist-schema.md#부품-카탈로그-ssot).

### 6-1. 새 부품 추가 (예: `XOR3`)

**정적 부품** (port count·name이 attribute와 무관, 폭만 가변):
1. [FactoryRegistry.java](../src/main/java/circgen/emit/FactoryRegistry.java) — 생성자에 `bind("XOR3", "Logisim 이름", lib)` 한 줄
2. [PortSpec.java](../src/main/java/circgen/emit/PortSpec.java) — 정적 REGISTRY에 새 `PortSpec` 한 entry

이게 끝. `ComponentValidator.isKnownType`은 `PortSpec.isKnown`을 통해 자동 인식.
`AttrsBuilder.buildByPortSpec` + `Wirer.wireByPortSpec`이 fall-through로 처리.

현재 정적 부품 30개 (DFF/Register/Counter/Comparator/Adder/Subtractor/Multiplier/Divider/Absolute/MinMax/Negator/SquareRoot/Shifter/BitFinder/BitSelector/BitExtender/PLA/TFlipFlop/JKFlipFlop/SRFlipFlop/Random/ShiftRegister/RgbLed/SevenSegment/Video/Button/LED/HexDigit/Clock/Constant).

**동적 부품** (port count가 attribute에 의존):
1. FactoryRegistry — 정적과 동일
2. PortSpec — **등록 안 함** (있으면 fall-through로 잘못 wiring됨)
3. [Wirer.java](../src/main/java/circgen/emit/Wirer.java) — `wireComponent` dispatcher에 분기 + 전용 `wireXxx` 함수
4. [AttrsBuilder.java](../src/main/java/circgen/emit/AttrsBuilder.java) — dispatcher에 분기 + 전용 `buildXxxAttrs` helper (attr 의존도 높을 때)
5. [ComponentValidator.java](../src/main/java/circgen/netlist/ComponentValidator.java) — `validate` dispatch에 분기 + 전용 `validateXxx` (port name 검증 필요할 때)
6. [NetWidthTracker.java](../src/main/java/circgen/netlist/NetWidthTracker.java) — width 추적 케이스 (port가 attr-derived width일 때)

현재 동적 부품 20개:
- 게이트 가변 inputs: AND, OR, NAND, NOR, XOR, XNOR, NOT, BUFFER
- 플렉서/엔코더: Splitter, Decoder, Multiplexer, Demultiplexer, PriorityEncoder
- 메모리: ROM, RAM, DualRAM
- I/O 가변 grid: DotMatrix, LedBar, DipSwitch
- 다입력 산술: BitAdder

### 6-2. 새 매크로 추가

[MacroExpander.java](../src/main/java/circgen/netlist/MacroExpander.java) 또는
[HierarchyExpander.java](../src/main/java/circgen/netlist/HierarchyExpander.java) 확장.
둘 다 JSON 레벨에서 작동 → `ComponentParser` 호출 전에 변환.

### 6-3. 새 layout 모드 (예: 3D, 임의 함수)

[Placer.java](../src/main/java/circgen/layout/Placer.java) 의 `partitionByHint` / `placeWithHints` 확장.
`Component.autoLayout` 필드가 String이라 새 값 추가하면 됨 (`"2d"`, `"3d"`, `"spiral"` 등).

### 6-4. 새 진입점 추가 (예: SVG export)

`circgen` 패키지에 `MySvgExport.java` 단일 파일.
`Emitter.build()` 까지 공유 후 `LogisimFile`을 SVG 렌더링 라이브러리에 넘기면 됨.
[ExportImage.java](../src/main/java/circgen/ExportImage.java) 패턴 참고.

---

## 7. Phase 2 업그레이드 — JSON 인터페이스 한눈에

| 키 | 위치 | 효과 | 처리 |
|---|---|---|---|
| `"auto_layout":"2d"` | component | 작은 그룹도 강제 격자화 (디폴트 임계 미만일 때) | `Placer.synthesizeAutoLayout` |
| **(자동)** 같은 (type, of) 그룹 ≥`AUTO_2D_THRESHOLD`(=16) | component | 명시 없이도 K=⌈√N⌉ 격자 자동 배치 (foreach 대량 생성 GUI 부하 자동 방지) | `Placer.synthesizeAutoLayout` |
| `"attrs":{"clearpin":"true",...}` | RAM component | OE/Clr 등 확장 포트 활성 | `AttrsBuilder.applyExtraAttrs` |
| `"group_size":K, "group_name":...` | foreach + template | 자동 SUBCIRCUIT 생성 + outer 분해 | `HierarchyExpander.preprocessCircuit` |

각 키의 자세한 의미와 예시는 [authoring-guide.md](authoring-guide.md), [netlist-schema.md](netlist-schema.md) 참조.

---

## 8. 변경 시 회귀 검증

큰 변경 후 다음으로 회귀:

```bash
# 5개 GoL examples 빌드 + (이전 baseline과) bit-for-bit diff
for f in m6_lut m8_lut m8_60_v2 m_60_v4 m11_gosper_120_v3; do
  java -cp "build/classes;..." circgen.Main "examples/gol/$f.json" "build/$f.circ"
done
diff -q build/$f.circ <(prev_baseline)
```

bit-for-bit 동일 보장 = 의도된 변경 외에는 코드 경로 무영향.

전체 examples 회귀:
```bash
for f in examples/**/*.json; do java -cp "..." circgen.Main "$f" "/tmp/$(basename $f).circ"; done
```

---

## 9. 참고 문서

- [CLAUDE.md](../CLAUDE.md) — 작업 시작점 라우터 + 빌드 명령 + 트랩
- [netlist-schema.md](netlist-schema.md) — JSON 포맷 + 부품 카탈로그 (SSOT)
- [authoring-guide.md](authoring-guide.md) — JSON 작성 cookbook
- [../../README.md](../../README.md) — 레포 전체 overview (사람용)

---

## 10. 이 문서의 위치

- **루트 README** = "두 텀프가 뭐고 어떻게 묶였나" (사람 대상)
- **CLAUDE** = "어디부터 보고 무엇을 조심하나" (에이전트 진입점)
- **netlist-schema** = "어떤 부품·필드가 있나" (SSOT 카탈로그 + JSON 포맷)
- **authoring-guide** = "JSON을 어떤 패턴으로 짜나"
- **이 문서** = "JSON이 어떻게 .circ가 되나 (코드 안에서 무슨 일이)"
