# circ-gen 파이프라인 아키텍처

> JSON으로 적은 회로가 `.circ` 파일이 되기까지 코드 안에서 무슨 일이 일어나는지, 어떤 파일이 무엇을 맡는지 설명하는 개발자용 문서.

## 전체 흐름

`Main`이 JSON 경로를 받아 네 단계를 거친다.

```
JSON 파일 → [파싱] → Netlist → [검증] → [빌드] → LogisimFile → [출력] → .circ
           NetlistParser      Validator   Emitter              (XML 직렬화)
                                         (+ Placer)
```

- **파싱** (`NetlistParser`) — JSON을 내부 표현인 `Netlist`로 읽는다. 이때 다른 파일 가져오기(`imports`), 반복 매크로(`foreach`), 계층 분해(`group_size`)를 모두 펼쳐 평탄한 부품 목록으로 만든다.
- **검증** (`Validator`) — 회로가 말이 되는지 확인한다. 미연결 넷, 드라이버 충돌, 비트폭 불일치 같은 오류를 여기서 막아, 잘못된 회로가 만들어지기 전에 멈춘다.
- **빌드** (`Emitter`) — `Netlist`를 실제 Logisim 객체(`LogisimFile`)로 만든다. 부품을 배치하고(`Placer`) 넷을 터널로 잇는 일이 여기서 일어난다.
- **출력** — 완성된 `LogisimFile`을 Logisim의 직렬화기로 `.circ` XML로 쓴다.

검증과 빌드는 둘 다 `Netlist`를 입력으로 받는다. 검증은 확인만 하고, 빌드가 다시 `Netlist`를 읽어 회로를 짓는다.

## 코드 어디에 무엇이 있나

```
src/main/java/circgen/
├── Main.java              진입점: 인자 파싱 → 파싱 → 검증 → 빌드
├── netlist/               입력 처리 (JSON → Netlist)
│   ├── NetlistParser      파싱 오케스트레이터
│   ├── ImportResolver     imports 재귀 해석
│   ├── MacroExpander      foreach 펼치기
│   ├── HierarchyExpander  group_size 계층 분해
│   ├── Validator          정합성 검증
│   └── NetWidthTracker    넷 비트폭 일관성
├── emit/                  출력 처리 (Netlist → LogisimFile)
│   ├── Emitter            빌드 오케스트레이터
│   ├── FactoryRegistry    부품 type을 Logisim 부품에 매핑
│   ├── PortSpec           부품 포트 정보
│   ├── Wirer, PinPlacer   포트를 터널로 연결하고 핀 배치
│   └── AttrsBuilder       부품 속성 설정
└── layout/
    └── Placer             부품 좌표 자동 배치 (위상 정렬, 2차원 격자)
```

핵심 데이터 타입은 `Netlist`다. 회로 목록을 담고, 각 회로는 부품 목록과 입출력 핀을 가진다. 부품 type이 다양하므로 `Component`는 여러 선택 필드를 가진 하나의 형태로 두고, 각 단계가 type별로 분기해 처리한다.

## 새 기능을 추가하려면

전체 부품 카탈로그는 [netlist-schema](netlist-schema.md#부품-카탈로그-ssot)에 있다.

- **새 부품, 포트가 고정인 경우(정적)** — `FactoryRegistry`에 한 줄(`bind`), `PortSpec`에 포트 정보 한 줄. 검증과 배선은 자동으로 처리된다.
- **새 부품, 포트 수가 속성에 따라 달라지는 경우(동적, 예: 게이트의 입력 개수)** — `FactoryRegistry`에 더해 `Wirer`와 `AttrsBuilder`에, 필요하면 `ComponentValidator`와 `NetWidthTracker`에 전용 분기를 추가한다.
- **새 매크로** — `MacroExpander`나 `HierarchyExpander`를 확장한다. 둘 다 JSON 단계에서 동작한다.
- **새 출력 형식(예: SVG, Verilog)** — `Emitter.build()`까지는 공유하고, 만들어진 `LogisimFile`(또는 `Netlist`)을 새 진입점에서 원하는 형식으로 내보낸다. 회로를 PNG로 렌더링하는 `ExportImage`가 이 패턴의 예다.

## 자동 배치 옵션

부품이 많을 때의 GUI 부하를 줄이려고 `Placer`에 두 가지가 있다.

- 같은 종류의 부품이 임계치(16개) 이상 모이면, 한 줄이 아니라 ⌈√N⌉ 크기의 2차원 격자로 자동 배치한다.
- JSON에서 `group_size`를 주면 그 수만큼 하위 회로로 묶어 계층으로 분해한다.

## 회귀 검증

큰 변경 후에는 `examples/`의 예제들을 다시 빌드해 깨지지 않는지 확인하고, 단위 테스트(`src/main/java/circgen/*Test.java`)로 부품과 회로의 동작을 손계산 기대값에 대해 검증한다.