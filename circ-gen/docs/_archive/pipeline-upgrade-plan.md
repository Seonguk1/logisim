# circ-gen Pipeline 업그레이드 계획

> **본 문서의 목적은 *문제를 빠르게 해결*하는 것이 아니다. 사용자의 실제 목적:**
> 1. **파이프라인 흐름의 정확한 이해** — Main부터 Emitter까지 순차적으로 읽고
>    함수 단위로 책임을 파악.
> 2. **유지보수성/가독성 향상을 위한 리팩터링** — *순서대로* (파이프라인 흐름 순).
> 3. **위 두 가지가 완료된 후에만** 새 기능 (자동 2D 레이아웃, RAM 확장 등) 추가.
>
> 즉, GoL 120 v4가 안 열리는 문제는 *최우선이 아님*. 정밀한 이해와 깔끔한 코드가
> 우선. 기능 업그레이드는 인프라가 견고해진 다음에.
>
> 작성일: 2026-05-23  
> 상태: **Phase 1 완료 / Phase 2 A/B/C/D 전부 완료 (2026-05-23)**. 후속 — 필요 시 multi-bit/cross-group 고도화.

---

## 1. 배경 — 왜 업그레이드가 필요한가

Conway's Game of Life 디지털논리 텀프로젝트 작업 중, 그리드 크기를 키울수록
Logisim GUI가 멈추는 현상 발견. 분석 결과:

1. **Logisim 하드 한계**: `BitWidth.MAXWIDTH = 64` (모든 net/Pin/포트). DotMatrix
   최대 64×64. 회로 트릭으로 못 넘음.
2. **circ-gen Placer가 1D 펼침**: layout hint가 1차원이면 컴포넌트들이 한 줄에
   퍼져 캔버스가 수만 픽셀이 되고, Logisim이 렌더 못 함. 60x60 작동하지만
   120x120 안 열리는 진짜 이유.
3. **모듈 미활용**: RAM, Adder, Shifter, Comparator, HexDigit, LED 등 지원되지만
   GoL에서 한 번도 안 씀. 깊은 최적화 (bit-vector, temporal architecture)는
   이것들이 필요.
4. **Emitter.java 비대 (938줄)**: 새 컴포넌트 추가 시 디버깅 어려움.

## 2. 압축 4축 (논의 결과)

GoL 같은 N² 규모 회로를 Logisim에서 다루는 압축 접근의 4가지 축:

| 축 | 의미 | GoL 현재 위치 |
|---|---|---|
| **#1 grid 비우기 (계층화)** | row_group 같은 SUBCIRCUIT로 grid 레벨 컴포넌트 분산 | ⚠️ 부분. grid에 360 게이팅 게이트 인라인. |
| **#2 cell→ROM/LUT** | Gate 트리를 ROM lookup으로 압축 | ✅ v3 (Splitter+ROM) → v4 (2-cell pair). |
| **#3 행 bit-vector** | 셀 단위 ROM 없애고 wide-bit 산술로 전체 행 동시 계산 | ❌ 미적용. Adder/Shifter 필요. |
| **#4 시간 순차 (temporal)** | RAM + 단일 ALU. 시간상 한 row씩 처리 | ❌ 미적용. RAM 포트 확장 필요. |

**Display ceiling**: DotMatrix 한계로 ~480x960이 시각 최대. 그 이상은 의미 없음.
**압축 ceiling은 #3, #4가 아니라 디스플레이**.

## 3. 계층 구조 수학 (결론)

깊이 L 계층, 각 레벨 ≤ threshold T 제약 하에서 N개 객체 배치:

```python
from sympy import factorint

def optimal_hierarchy(N, threshold):
    primes = []
    for p, exp in sorted(factorint(N).items()):
        primes.extend([p] * exp)
    groups = []
    cur = 1
    for p in primes:
        if cur * p <= threshold:
            cur *= p
        else:
            groups.append(cur)
            cur = p
    if cur > 1:
        groups.append(cur)
    return groups

# N=14400, T=15: [12, 15, 10, 8]
```

**정리**:
- L=2 한정이면 K=√N (sqrt 기반).
- L 자유면 소인수분해 기반.
- Logisim 실용은 **소인수분해 + threshold T 그리디 묶기**.

## 4. 현재 circ-gen 구조

```
circ-gen/src/main/java/circgen/
├── Main.java (31줄)              ← 진입점. parse → validate → emit.
├── Spike.java (95줄)             ← ⚠️ 데드. 초기 prototype.
├── ExportImage.java (207줄)      ← .png export 별도 진입점.
│
├── netlist/                      Layer 1: 데이터 + 입력 처리
│   ├── Netlist.java (67줄)       records (Netlist, Circuit, Component, Io)
│   ├── NetlistParser.java (423줄) JSON 파싱 + imports + foreach 확장
│   └── Validator.java (626줄)    사전 검증 (타입, 비트폭, 미연결)
│
├── emit/                         Layer 2: 출력 처리
│   ├── FactoryRegistry.java (95줄) 타입 이름 → Logisim ComponentFactory
│   ├── PortSpec.java (119줄)       포트 이름 → 인덱스 매핑
│   └── Emitter.java (938줄)        ⚠️ 비대. LogisimFile 빌드 전체.
│
└── layout/
    └── Placer.java (280줄)         topo + layout-hint 2-pass 배치
```

**의존성 DAG (clean)**:
```
Main → NetlistParser → Validator → Emitter → Placer
                                     ↓
                       FactoryRegistry, PortSpec
```

순환 없음. PortSpec이 공유 leaf. Layer 분리 깨끗함.

## 5. 리팩터링 (R0-R3)

### R0. NetlistParser.java 분리 (완료, 2026-05-23)

> **계획 편차 기록**: 최초 작성 시 NetlistParser는 "리팩터링 안 해도 되는 것"
> 으로 분류했으나, 본격 검토 중 다음 문제 발견 → 분리 결정.
>
> - `expandForeach` (56줄) ↔ `expandPorts` (47줄)에 **거의 동일한 Cartesian
>   순회 코드 중복** (DRY 위반의 교과서)
> - 한 클래스에 *4가지 책임* (파일 IO / import 그래프 / JSON→record 변환 /
>   매크로 확장) 혼재
> - `parseFile`이 `Map`, `Set` 인자를 직접 생성해 helper에 넘김 → 오케스트레이터
>   순수성 깨짐

423줄 단일 클래스 → 5개 파일로 분할:

| 파일 | 줄 | 책임 |
|---|---|---|
| `NetlistParser.java` | 64 | 오케스트레이터. 진입점 2개 (`parseFile`, `parse`). |
| `ImportResolver.java` | 74 | import 그래프 재귀 + 중복/순환 검사. |
| `ComponentParser.java` | 150 | JsonObject → `Netlist.{Circuit,Io,Component}` 변환. |
| `MacroExpander.java` | 200 | foreach/template 확장. `iterateCartesian` 헬퍼로 DRY 해결. |
| `JsonUtil.java` | 69 | `reqStr`/`optStr`/`reqArr`/`toStringList`/`readJson`. |

**검증**: 4개 GoL 예시 (m6_lut, m8_60_v2, m_60_v4, m11_120_v3) 빌드 결과가
리팩터링 전후 **bit-for-bit 동일** 확인. 의미 보존.

### R0.5. Validator.java 분리 (완료, 2026-05-23)

> **계획 편차 기록**: 최초 문서에서 "R3 Validator 분리는 효익 미미, 안 함"이라
> 했으나, 본격 검토에서 다음 문제 발견 → 분리 결정. NetlistParser와 동일 패턴.
>
> - `validateCircuit` (146줄) — 한 회로 검증의 6가지 측면이 한 함수에 묶임
>   (Pin label 충돌 / ID 중복 / Splitter 2-pass / 미연결 net / dangling driver /
>   회로명-net 충돌)
> - `validateComponent` (186줄) — 11개 타입에 대한 거대한 if-else 체인
> - Width 추적 (recordComponentWidths + portWidth + recordWidth, 113줄) — 별도
>   책임이지만 한 클래스에 같이 살고 있음
> - 오케스트레이터 패턴 부재: "회로 검증 흐름이 뭐지?" 알려면 146줄 읽어야 함

626줄 단일 클래스 → 3개 파일로 분할:

| 파일 | 줄 | 책임 |
|---|---|---|
| `Validator.java` | 232 | 오케스트레이터. 진입점 + 회로 검증 6단계 helper. |
| `ComponentValidator.java` | 340 | 타입별 dispatcher + 11개 type-specific 검증 helper. ROM/RAM 포함. |
| `NetWidthTracker.java` | 188 | Net 비트 폭 mismatch 검출. recordAll/portWidth. |

`ComponentValidator`와 `NetWidthTracker`는 생성자로 공유 `List<String> errors`
받음 (인스턴스 패턴 유지, ValidationContext는 미도입 — 어차피 Validator 인스턴스
1개라 멤버로 충분).

**검증**: 5개 GoL 예시 (m6_lut, m8_lut, m8_60_v2, m_60_v4, m11_120_v3) 빌드 결과가
리팩터링 전후 **bit-for-bit 동일**. WARNING 출력도 동일 (dangling driver 검사 보존).

### R1. Emitter.java 분리 (완료, 2026-05-23)

938줄에 5가지 책임 혼재. NetlistParser/Validator와 동일 패턴으로 분리:

| 파일 | 줄 | 책임 |
|---|---|---|
| `Emitter.java` | 259 | 오케스트레이터. emit/build/populateCircuit + 4단계 helper + topoSortCircuits. |
| `AttrsBuilder.java` | 316 | 컴포넌트 AttributeSet 빌드. dispatcher + 9 type-specific helper. |
| `Wirer.java` | 317 | port → tunnel 연결. dispatcher + 8 type-specific helper. |
| `PinPlacer.java` | 282 | effectiveBounds + collectTunnelLabels(dispatcher) + wirePin + inferPortFacing. |
| `ToolbarSetup.java` | 63 | Logisim 기본 toolbar 셋업. |

**원래 `buildComponentAttrs` 152줄 + `collectTunnelLabels` 90줄의 거대 if-else**가 ComponentValidator 패턴 그대로 dispatcher + type helper로 분해됨.

**populateCircuit 4단계**도 helper로 추출되어 본문이 4개 함수 호출만:

```java
private static void populateCircuit(...) {
  buildAllAttrs(nc, registry, logisimCircuits, attrsBy, factoryBy);  // 1단계
  Placer.Placement placement = computePlacement(...);                // 2단계
  Map<...> created = createInstances(...);                            // 3단계
  wireAllPins(...);                                                    // 4단계
  mut.execute();
}
```

**검증**: 5개 GoL 예시 (m6_lut, m8_lut, m8_60_v2, m_60_v4, m11_120_v3) 빌드 결과가 리팩터링 전후 **bit-for-bit 동일** + WARNING 출력 동일 (dangling driver 검사 보존).

`topoSortCircuits` (29줄) + `addToolByName` (10줄)는 별도 파일로 안 빼고 본체에 유지 — 작아서 분리 효익 약함.

`TunnelLabels` inner class는 PinPlacer 내부 유지. `AttrsAndFactory` record는 AttrsBuilder의 반환 타입이라 그쪽으로 이동.

### R2. Spike.java 격리 (5분)

`src/dev/` 별도 폴더 이동 또는 삭제. Main flow와 무관.

### R3. Validator.java 측면별 분리 (선택, 우선순위 낮음)

626줄. 분리해도 효익 미미. **하지 않음**.

## 6. 업그레이드 항목 (A-D)

### Upgrade A — 자동 2D 레이아웃 (최우선)

**목표**: layout hint 없으면 자동으로 `K=ceil(sqrt(N))` 격자.

**JSON 인터페이스**:
```json
{"foreach":{"i":[0,60]},"template":
 {"id":"pair_{i}","type":"SUBCIRCUIT","of":"cell_pair2",
  "auto_layout":"2d",
  "ports":{...}}}
```

**파일 변경**:
- `Netlist.java`: `Component`에 `autoLayout` 필드 추가
- `NetlistParser.java`: `auto_layout` 키 파싱
- `Placer.java`: Pass 1a에 분기 추가. 같은 type의 노드 N개 모이면 자동
  2D 격자 좌표 할당 (`x = i % K, y = i // K`, K = ceil(sqrt(N)))

**예상 노력**: 2-3시간.

### Upgrade B — RAM 포트 확장

**목표**: 현재 5포트 (A, Din, Dout, W, Clk) → OE, Clr, BE 등 추가.

**파일 변경**:
- `Emitter.java` `wireMemory()` (771-793줄): 추가 포트 case 분기
- `Emitter.java` `buildComponentAttrs` RAM 분기 (470-475줄): attribute toggle
  (`enables` 변경 등)
- `Validator.java` `RAM_PORTS`, `RAM_REQUIRED` (40-42줄): 새 포트 추가

**JSON 인터페이스**:
```json
{"id":"my_ram","type":"RAM","addr_bits":12,"data_bits":60,
 "attrs":{"async_read":"false","clear":"true"},
 "ports":{"A":"...","Din":"...","Dout":"...","W":"...","Clk":"...","OE":"...","Clr":"..."}}
```

**예상 노력**: 2-3시간.

### Upgrade C — `row_group` 자동 생성 매크로

**목표**: 사용자가 `group_size` 명시하면 자동으로 SUBCIRCUIT 생성.

**파일 추가**: `circgen.netlist.HierarchyExpander.java`

**위치**: `NetlistParser.parseFile` 후처리 단계. 회로 안에 `group_size` 있는
foreach 만나면 그 회로를 자동으로 2단으로 나눔.

**JSON 인터페이스**:
```json
"circuits":[{
  "name": "grid_120",
  "components": [
    {"foreach":{"r":[0,120]},
     "group_size": 12,
     "group_name": "row_group_12",
     "template": {...cell_row 인스턴스...}}
  ]
}]
```

→ HierarchyExpander가:
- `row_group_12` SUBCIRCUIT 정의 추가
- grid_120 안의 `cellrow × 120`을 `row_group_12 × 10`으로 변환
- 게이팅 게이트도 row_group 안으로 이동

**예상 노력**: 5-7시간 (가장 복잡).

### Upgrade D — 소인수분해 기반 계층 추천 도구

**목표**: CLI `circgen.HierarchyAdvisor 14400 --threshold 15` → 그룹 크기 출력.

**파일 추가**: `circgen.HierarchyAdvisor.java` (별도 진입점, Main과 동급).

**의존성**: 없음 (순수 알고리즘 + 출력).

**예상 노력**: 1시간.

## 7. 변경 영향 매트릭스

| 파일 | R0 | R1 | R2 | A | B | C | D |
|---|---|---|---|---|---|---|---|
| `Main.java` | — | — | — | — | — | — | — |
| `Spike.java` | — | — | **이동/삭제** | — | — | — | — |
| `Netlist.java` | — | — | — | **수정** | — | **수정** | — |
| `NetlistParser.java` | **분할(완료)** | — | — | (간접) | — | (간접) | — |
| `Validator.java` | — | — | — | — | **수정** | — | — |
| `Emitter.java` | — | **분리** | — | — | **수정** | — | — |
| `FactoryRegistry.java` | — | — | — | — | (필요시) | — | — |
| `PortSpec.java` | — | — | — | — | — | — | — |
| `Placer.java` | — | — | — | **수정** | — | — | — |
| 새 `JsonUtil.java`, `MacroExpander.java`, `ComponentParser.java`, `ImportResolver.java` | **추가(완료)** | — | — | — | — | — | — |
| 새 `Wirer.java`, `AttrsBuilder.java`, `PinPlacer.java` | — | **추가** | — | — | — | — | — |
| 새 `HierarchyExpander.java` | — | — | — | — | — | **추가** | — |
| 새 `HierarchyAdvisor.java` | — | — | — | — | — | — | **추가** |

> A/C가 NetlistParser에 "간접" 영향이라 적힌 이유: 새 키 (`auto_layout`,
> `group_size`)가 추가되지만 실제 파싱은 `ComponentParser`가 담당. NetlistParser
> 자체 (오케스트레이터)는 변경 없음.

## 8. 실행 계획 (파이프라인 순서 단일 플랜)

빠른 결과보다 *이해 + 품질*이 우선. 파이프라인 데이터 흐름을 따라 한 모듈씩
검토하고, 책임 분석 → 리팩터링 결정 → (필요 시) 분리 → 회귀 검증. 모든 모듈
검토가 끝난 후에만 기능 업그레이드 (A-D) 진입.

### 각 모듈 리뷰 템플릿

NetlistParser에서 사용한 절차를 표준화:

1. **읽기**: 파일 전체 읽고 함수 목록 정리.
2. **책임 분석**: 함수별로 책임 색 분류. 한 클래스에 여러 책임 있는지 확인.
3. **문제 식별**: 중복 (DRY 위반), 비대 함수, 책임 혼재, 오케스트레이터 패턴
   깨짐 등.
4. **분리 결정**: 분리 효익 평가. 안 해도 되면 그대로 두고 사유 기록.
5. **(분리 시) 실행**: 새 파일 작성 → 컴파일 → 기존 .circ 회귀 검증 (bit-for-bit
   비교).
6. **(분리 시) 한글 주석**: 오케스트레이터에 흐름 주석 추가.

### Phase 1 — 파이프라인 검토 + 리팩터링 (순서대로)

| # | 모듈 | 줄 | 상태 | 비고 |
|---|---|---|---|---|
| 1 | `Main.java` | 31 | ✅ 완료 (2026-05-23) | 진입점, 31줄. 변경 불필요. |
| 2 | `NetlistParser.java` | (구) 423 | ✅ 완료 (2026-05-23) | R0: 5분할 + 한글 주석. |
| 3 | `Validator.java` | (구) 626 | ✅ 완료 (2026-05-23) | R0.5: 3분할 (Validator/ComponentValidator/NetWidthTracker) + 한글 주석. |
| 4 | `Emitter.java` | (구) 938 | ✅ 완료 (2026-05-23) | R1: 5분할 (Emitter/AttrsBuilder/Wirer/PinPlacer/ToolbarSetup) + 한글 주석. |
| 5 | `FactoryRegistry.java` | 95 | ✅ 완료 (2026-05-23) | 검토 결과 구조 변경 불필요. javadoc 한글화만. |
| 6 | `PortSpec.java` | 119 | ✅ 완료 (2026-05-23) | 검토 결과 구조 변경 불필요. javadoc 한글화만. |
| 7 | `Placer.java` | 280 | ✅ 완료 (2026-05-23) | R3: 함수 추출(단일 파일 유지). `place()` 90줄→24줄. Pass1/Pass2 분리. |
| 8 | `Spike.java` | 95 | ✅ 완료 (2026-05-23) | R2: 데드 코드 확인. 이미 빌드 격리됨. 헤더 주석으로 의도 명시. GateAccess.java도 같이 처리. |
| 9 | `ExportImage.java` | 207 | ✅ 완료 (2026-05-23) | 별도 진입점. `main()` 32줄 슬림. 책임 분리 깔끔. javadoc만 한글화. |
| 10 | `Netlist.java` | 67 | ✅ 완료 (2026-05-23) | 4개 record 깔끔. Component 19-필드 union은 의도. javadoc만 한글화. |

각 단계가 끝날 때마다 §10 체크박스 업데이트 + §12 변경 이력 한 줄 추가.

### Phase 2 — 업그레이드 (Phase 1 완료 후)

Phase 1로 인프라가 정돈된 다음 진행:

```
A (자동 2D 레이아웃, 2-3h)    — Placer 검토 결과 반영
   ↓
B (RAM 포트 확장, 2-3h)        — Emitter R1 분리 후 적용
   ↓
D (계층 추천 도구, 1h)        — 독립, 짧음
   ↓
C (row_group 자동 매크로, 5-7h) — 가장 복잡. 인프라 안정된 후.
```

자세한 인터페이스/파일 변경 명세는 §6 참조.

## 9. 결정 포인트

각 모듈 리뷰 단계에서 결정해야 할 사항. 결정 시 이 섹션에 기록.

- [x] **NetlistParser**: 분리 결정 (R0, 2026-05-23). 사유: DRY 위반 + 4가지 책임 혼재.
- [ ] **Validator**: 분리 여부 — 검토 후 결정.
- [ ] **Emitter**: 분리 방식 — 5가지 책임을 어떻게 나눌지 확정.
- [ ] **A의 인터페이스**: `"auto_layout":"2d"` 키 명시 vs. layout 없으면 자동 적용
  - 명시 추천 (예측 가능성 우위)
- [ ] **C의 인터페이스**: `group_size` 키 vs. 별도 매크로 함수
  - 키 추천 (foreach와 통일)
- [ ] **temporal architecture (#4) 진행 여부**: 시간 여유에 따라

## 10. 추적 — 진행 상황 체크박스

> 각 항목 끝나면 체크. 변경 시 §12 변경 이력에도 한 줄 추가.

### Phase 1 — 파이프라인 검토 + 리팩터링

- [x] **1. `Main.java` 검토** (2026-05-23) — 31줄, 변경 불필요. 진입점 + 3단 호출 파이프라인 확인.
- [x] **2. `NetlistParser.java` 검토 + R0 분리** (2026-05-23)
  - 5분할: JsonUtil(69), MacroExpander(200), ComponentParser(150), ImportResolver(74), NetlistParser(64=오케스트레이터)
  - DRY 헬퍼 `iterateCartesian` 추가 (expandForeach/expandPorts 중복 제거)
  - 4 GoL examples bit-for-bit 동일 확인
  - 한글 흐름 주석 추가
- [x] **3. `Validator.java` 검토 + R0.5 분리** (2026-05-23)
  - 3분할: Validator(232=오케스트레이터), ComponentValidator(340), NetWidthTracker(188)
  - `validateCircuit` 146줄 → 6단계 helper로 분해 (seedFromIo, validateAllComponents,
    widthTracker.recordAll, checkUndrivenNets, warnDanglingDrivers, checkCircuitNameNetCollision)
  - `validateComponent` 186줄 → dispatcher + 11개 type-specific helper
  - 5 GoL examples bit-for-bit 동일 + WARNING 출력 동일
  - 한글 흐름 주석 추가
- [x] **4. `Emitter.java` 검토 + R1 분리** (2026-05-23)
  - [x] R1.1: PinPlacer 분리 (282줄)
  - [x] R1.2: AttrsBuilder 분리 (316줄)
  - [x] R1.3: Wirer 분리 (317줄)
  - [x] R1.4: ToolbarSetup 분리 (63줄)
  - Emitter 슬림화: 938 → 259줄. populateCircuit 4단계 helper로 추출.
  - 5 GoL examples bit-for-bit 동일 + WARNING 출력 동일.
  - 한글 흐름 주석 추가.
- [x] **5. `FactoryRegistry.java` 검토** (2026-05-23) — 95줄, 단일 책임 (type → ComponentFactory mapping). 데이터 테이블 구조라 분할 불필요. javadoc만 한글화.
- [x] **6. `PortSpec.java` 검토** (2026-05-23) — 119줄, 단일 책임 (정적 부품 port metadata). 데이터 테이블 구조라 분할 불필요. javadoc만 한글화.
- [x] **7. `Placer.java` 검토 + R3 함수 추출** (2026-05-23)
  - `place()` 90줄 단일 함수 → 24줄 오케스트레이터 + 3단계 helper (`partitionByHint`/`placeWithHints`/`placeTopologically`)
  - Pass 2의 3a/3b/3c/3d (net driver / depth / col X / row Y) 단계 주석으로 명시
  - 업그레이드 A(자동 2D layout)의 적용 자리를 `placeTopologically` javadoc에 표시
  - 단일 파일 유지(280줄→315줄). emit처럼 분할할 정도는 아니라 함수 추출만.
  - 5 GoL examples bit-for-bit 동일
  - 한글 흐름 주석 추가
- [x] **8. `Spike.java` R2 격리** (2026-05-23)
  - 분석: Spike + `com.cburch.logisim.std.gates.GateAccess` 둘 다 dead. 어디서도 import/호출 안 됨.
  - 빌드 격리 확인: CLAUDE.md 빌드 명령(`Main.java`/`emit/`/`netlist/`/`layout/`)의 와일드카드에 안 잡힘 → 이미 빌드 대상 아님.
  - 처리: 둘 다 헤더 javadoc에 "DEAD CODE / 참고용 보존 / 새 코드에서 참조 금지" 명시. 디렉토리 이동/삭제는 추가 가치 없어 안 함.
  - GateAccess 패턴이 사용자 가이드 *"public API 우선"* ([[feedback-prefer-public-api]]) 와 충돌하는 점도 헤더에 명시.
  - production 빌드 무영향 확인 (m8_lut bit-identical).
- [x] **9. `ExportImage.java` 검토** (2026-05-23)
  - 207줄, 별도 `main()` 진입점. `Emitter.build()`만 공유, Main과 독립적.
  - 책임 명확히 분리: `main`(32줄 슬림 오케스트레이터) / `pickCircuit` / `export` / `writeYoloLabels` / 헬퍼 2개.
  - PNG export + YOLO 라벨 export를 한 entry로 둔 건 CV term project Python 호출 측 편의 — 분리하면 호출 복잡도 ↑, 가치 ↓. 유지.
  - javadoc만 한글화 (헤더 paragraph가 영어 산문이었음). 구조 변경 없음.
  - 컴파일 통과.
- [x] **10. `Netlist.java` 검토** (2026-05-23)
  - 67줄, 4개 immutable record (Netlist / Circuit / Io / Component)
  - Component 19-필드 nullable union은 의도적 — dispatcher 패턴이 요구하는 형태. sealed hierarchy로 바꾸면 record 20+개 + dispatcher 폭증.
  - 7개 `*OrDefault()` 헬퍼는 schema default를 한 자리에 모음 — 흩어지면 위험.
  - javadoc만 한글화 + 각 record 책임 한 줄 명시. 구조 변경 없음.

### Phase 2 — 업그레이드 (Phase 1 완료 후)

- [x] **A: 자동 2D 레이아웃** (2026-05-23)
  - `Netlist.Component`에 `autoLayout` 필드 추가 (20번째)
  - `ComponentParser.parseComponent`에 `auto_layout` 키 파싱
  - `Placer.synthesizeAutoLayout`: `auto_layout="2d"` 노드를 (type, of) 그룹별로
    K=⌈√N⌉ 격자에 자동 배치. 그룹 다수면 X 방향 1셀 갭으로 나란히.
  - `partitionByHint` + `placeWithHints`: 합성 좌표를 명시 layout hint와 동등 취급
  - 5 GoL examples bit-for-bit 동일 (기존 코드 경로 무영향)
  - sanity test (9 BUFFER, K=3): 3×3 격자 좌표 정확히 출력 확인
- [x] **B: RAM 포트 확장** (2026-05-23)
  - `RAM_PORTS` 셋에 `OE`, `Clr` 추가 (옵션). `RAM_REQUIRED`는 그대로 (A/Din/Dout/W/Clk).
  - `Wirer.wireMemory` switch에 `OE` (`RamAppearance.getOEIndex`), `Clr` (`getClrIndex`) case 추가.
  - `AttrsBuilder.buildMemoryAttrs` 마지막에 `applyExtraAttrs(attrs, nc)` 추가 → JSON
    `attrs.clearpin="true"` 등으로 default 오버라이드 가능.
  - attribute mismatch는 emit 단에서 명확한 IllegalStateException으로 차단
    (예: clearpin=false인데 Clr 포트 지정).
  - 5 GoL examples bit-for-bit 동일 (RAM 안 쓰니 무영향).
  - sanity test (RAM + clearpin=true + Clr 포트) 통과, mismatch 케이스도 에러 검증 통과.
  - LE/BE는 LINE_ATTR DUAL/QUAD/OCTO 케이스 복잡도 커서 MVP 제외.
- [x] **D: HierarchyAdvisor 추가** (2026-05-23)
  - 새 파일 `circ-gen/src/main/java/circgen/HierarchyAdvisor.java` 1개. Logisim/Gson
    의존성 0 (순수 알고리즘).
  - CLI: `java circgen.HierarchyAdvisor <N> [--threshold T] [--name NAME]`
  - 알고리즘: 소인수분해 → threshold 이하 그리디 묶기 (§3 코드 그대로)
  - **§3 주석 결과와 실제 알고리즘 결과 불일치 확인**: plan은 N=14400, T=15 →
    [12, 15, 10, 8] (4 levels)이라 적었으나 실제 코드 실행 결과는 [8, 8, 9, 5, 5]
    (5 levels). 우리는 코드 그대로를 신뢰. 더 적은 레벨이 가능하다면 별도 최적화
    알고리즘 필요(현재는 미구현).
  - ASCII만 사용 (Windows console 인코딩 호환). 곱셈은 'x', 화살표는 '->'.
  - 출력 형식 (B 트리): N + threshold, 레벨 수, leaf→top 분해 표, 검증식.
  - 검증 케이스 통과: N=12/T=4 → [4,3]; N=60/T=15 → [12,5]; N=14400/T=15 →
    [8,8,9,5,5]; N=57600/T=15 → [8,8,12,15,5]; N=17 (소수) → 경고; N=1024/T=20
    → [16,16,4].
  - production 5 GoL examples bit-for-bit 동일 (별도 entry라 무영향).
  - CLAUDE.md 빌드 절에 별도 컴파일/실행 명령 추가.
- [x] **C: HierarchyExpander 추가** (2026-05-23, MVP)
  - 새 파일 `circ-gen/src/main/java/circgen/netlist/HierarchyExpander.java`. JSON
    preprocessing 단계 (`ComponentParser.parseCircuit` 호출 직전).
  - JSON 인터페이스 (MVP, 옵션 1A/2A/3A/4A):
    ```json
    {"foreach":{"r":[0,N]}, "group_size":K, "group_name":"<inner>",
     "exposed_ports":{"in":[...], "out":[...]},
     "template":{... SUBCIRCUIT instance ...}}
    ```
  - 자동 처리:
    - template ports map의 각 net 표현식에서 foreach 변수 의존성 분석
    - 의존하면 per-instance (inner.io에 K개), 의존 안 하면 broadcast (단일)
    - inner SUBCIRCUIT 정의 자동 생성 (io + K-instance components)
    - outer foreach를 M=N/K개 explicit SUBCIRCUIT instance로 교체
    - 단변수 표현식만 지원 (`{r}`, `{r±N}`, `{r*N}`) — `{r1*K+r2}` 같은 다변수 미지원
  - `ImportResolver.addCircuitsFromRoot`에서 `ComponentParser.parseCircuit` 직전
    `HierarchyExpander.preprocessCircuit` 호출. 변경 한 줄.
  - MVP 제약:
    - foreach 변수 1개만, group_size가 range 정수 분할 필요
    - 모든 template port는 exposed_ports.in/out에 명시 (분류 강제)
    - 1-bit 가정 (multi-bit io.widths 추후)
    - cross-group neighbor net (`{r-1}`, `{r+1}`)도 substitute는 되지만 인접 그룹과의
      net 라우팅은 사용자가 net 이름 일관성으로 처리해야
  - 5 GoL examples bit-for-bit 동일 (group_size 미사용 무영향).
  - sanity test (12 buf_unit → group_size 4 → buf_quad × 3) 통과:
    `.circ` 출력에 main / buf_quad (자동) / buf_unit 3-level 회로 정상 생성.

### 회귀 검증

- [x] R0 후 4개 examples bit-for-bit 동일 (m6_lut, m8_60_v2, m_60_v4, m11_120_v3) — *2026-05-23*
- [x] R0.5 후 5개 examples bit-for-bit 동일 (m6_lut, m8_lut, m8_60_v2, m_60_v4, m11_120_v3) + WARNING 출력 동일 — *2026-05-23*
- [x] R1 후 5개 examples bit-for-bit 동일 + WARNING 출력 동일 — *2026-05-23*
- [x] R3 (Placer 함수 추출) 후 5개 examples bit-for-bit 동일 — *2026-05-23*
- [x] Phase 2 A (auto_layout) 후 5개 examples bit-for-bit 동일 (기존 경로 무영향) — *2026-05-23*
- [x] Phase 2 B (RAM OE/Clr 포트) 후 5개 examples bit-for-bit 동일 (RAM 미사용 무영향) — *2026-05-23*
- [x] Phase 2 D (HierarchyAdvisor) 후 5개 examples bit-for-bit 동일 (별도 entry 무영향) — *2026-05-23*
- [x] Phase 2 C (HierarchyExpander MVP) 후 5개 examples bit-for-bit 동일 (group_size 미사용 무영향) — *2026-05-23*
- [ ] 각 리팩터링 후 회귀 검증
- [ ] 모든 examples 빌드 통과 — *date:*
- [ ] GoL 120 v4 Logisim에서 열림 (업그레이드 A 후) — *date:*
- [ ] GoL 240 v4 Logisim에서 열림 (업그레이드 A 후) — *date:*

## 11. 참고

- 이전 GoL 진행 계획: `C:/Users/82108/.claude/plans/circ-gen-humble-cake.md`
- 스키마: `circ-gen/docs/netlist-schema.md`
- 작성 가이드: `circ-gen/docs/authoring-guide.md`
- 함정 + 워크플로우: `circ-gen/CLAUDE.md`

## 12. 변경 이력

| 날짜 | 변경 | 작성자 |
|---|---|---|
| 2026-05-23 | 최초 작성 | (GoL 작업 중 발견 사항 정리) |
| 2026-05-23 | R0 (NetlistParser 5분할) 완료. 계획에 없던 작업이라 R0 섹션 추가. 매트릭스/체크박스 업데이트. NetlistParser 오케스트레이터에 한글 주석 추가. | — |
| 2026-05-23 | **문서 목적 재정렬**. "빠른 해결"이 아니라 "이해 + 유지보수성 우선"으로 §1 명시. §8을 단일 Phase 1/2 구조로 재작성 (3개 플랜 폐기). §10 체크박스를 파이프라인 순서로 재정렬. 다음 단계: `Validator.java` 검토. | — |
| 2026-05-23 | R0.5 (Validator 3분할) 완료. ComponentValidator + NetWidthTracker 새 파일. validateCircuit/validateComponent 비대 함수를 작은 helper로 분해. 5 examples bit-for-bit 동일. 한글 주석 추가. 다음: Emitter.java 검토. | — |
| 2026-05-23 | R1 (Emitter 5분할) 완료. AttrsBuilder + Wirer + PinPlacer + ToolbarSetup 4개 새 파일. Emitter 938→259줄 슬림화. populateCircuit 4단계가 helper 호출만으로 보임. 5 examples bit-for-bit 동일. Phase 1의 가장 큰 작업 완료. | — |
| 2026-05-23 | FactoryRegistry + PortSpec 검토 완료. 둘 다 데이터 테이블 구조라 분할 불필요. javadoc만 한글화로 emit 패키지 일관성 맞춤. 5 examples 빌드 통과. 다음: Placer.java 검토. | — |
| 2026-05-23 | R3 (Placer 함수 추출) 완료. `place()` 90줄 단일 함수를 24줄 오케스트레이터 + 3단계 helper(`partitionByHint`/`placeWithHints`/`placeTopologically`)로 분해. Pass 2의 3a/3b/3c/3d 단계를 주석으로 명시. 업그레이드 A 적용 자리(placeTopologically) 표시. 단일 파일 유지. 5 examples bit-for-bit 동일. 다음: Spike.java R2 격리. | — |
| 2026-05-23 | R2 (Spike.java + GateAccess.java 격리) 완료. 둘 다 dead, 이미 빌드 격리 확인. 헤더 javadoc에 "DEAD CODE / 참고용 보존 / 새 코드에서 참조 금지" 명시. 디렉토리 이동/삭제는 추가 가치 없어 안 함. production 빌드 무영향. 다음: ExportImage.java 검토. | — |
| 2026-05-23 | ExportImage.java 검토 완료. 207줄, 별도 `main()` 진입점. `main` 32줄 슬림 + 책임 명확 분리 (pickCircuit/export/writeYoloLabels) → 리팩터링 불필요. PNG + YOLO 라벨을 한 entry에 두는 건 CV term project Python 호출 측 편의 (분리 가치 없음). javadoc만 한글화. 다음: Netlist.java records 검토. | — |
| 2026-05-23 | **Phase 1 완료**. Netlist.java 67줄 record 4개 검토. Component 19-필드 union은 dispatcher 패턴 요구사항이라 의도적 유지. javadoc 한글화 + 각 record 책임 한 줄 명시. 구조 변경 없음. 다음: Phase 2 (업그레이드 A/B/C/D). | — |
| 2026-05-23 | **Phase 2 A 완료**. `auto_layout="2d"` JSON 키 추가 → (type, of) 그룹별 K=⌈√N⌉ 격자 자동 배치. Netlist.Component에 `autoLayout` 필드 (20번째), ComponentParser에 키 파싱, Placer에 `synthesizeAutoLayout` 헬퍼 + partition/placeWithHints에 합성 좌표 통합. 5 examples bit-for-bit 동일. 9-BUFFER sanity test로 3×3 격자 좌표 확인. 다음: Phase 2 B (RAM 포트 확장). | — |
| 2026-05-23 | **Phase 2 B 완료**. RAM에 OE/Clr 포트 추가 (옵션). ComponentValidator.RAM_PORTS 확장, Wirer.wireMemory switch에 OE/Clr case 추가 (RamAppearance.getOE/getClr Index), AttrsBuilder.buildMemoryAttrs에 applyExtraAttrs 추가 → JSON `attrs`로 default 오버라이드. 5 examples bit-for-bit 동일. RAM+clearpin=true sanity 통과 + mismatch 케이스 IllegalStateException 검증. LE/BE는 LINE_ATTR DUAL/QUAD/OCTO 복잡도라 MVP 제외. 다음: Phase 2 D (HierarchyAdvisor). | — |
| 2026-05-23 | **Phase 2 D 완료**. HierarchyAdvisor.java 단일 파일, 의존성 0 (Logisim/Gson 없이 컴파일). 소인수분해 → 그리디 묶기. ASCII 출력 (Windows console 호환). 6 케이스 검증 통과 (N=12/60/14400/57600/17/1024). §3 주석 결과 [12,15,10,8]는 코드 알고리즘 결과 [8,8,9,5,5]과 불일치 — 우리는 코드를 신뢰. CLAUDE.md 빌드 절 업데이트. production 5 examples bit-for-bit 동일. 다음: Phase 2 C (HierarchyExpander, 가장 복잡). | — |
| 2026-05-23 | **Phase 2 C MVP 완료**. HierarchyExpander.java 추가. JSON preprocessing 단계 (ComponentParser 직전). group_size foreach → inner SUBCIRCUIT 정의 + outer M개 explicit instance로 분해. foreach 변수 의존성 분석으로 broadcast vs per-instance 자동 분류. ImportResolver에 hook 1줄. 5 examples bit-for-bit 동일. sanity test (buf_unit×12 → buf_quad×3) 3-level 회로 자동 생성 확인. MVP scope: 단변수 표현식만, 1-bit 가정, exposed_ports 명시. **Phase 2 전체 완료**. | — |
