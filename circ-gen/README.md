# circ-gen

**JSON으로 Logisim 회로(.circ)를 자동 생성하는 Java CLI.** Logisim Evolution을 라이브러리로 임베드해서, 사용자는 "어떤 부품을, 어떻게 연결할지"만 JSON으로 적으면 좌표·배치·와이어가 자동으로 처리된다.

---

## 왜 만들었나

[Logisim Evolution](https://github.com/logisim-evolution/logisim-evolution)은 GUI 기반 디지털 회로 시뮬레이터다. 부품을 마우스로 끌어 캔버스에 배치하고 와이어를 그어서 회로를 만든다. 손으로 그리기엔 편하지만, **AI나 스크립트로 회로를 생성**하려면 문제가 있다.

### .circ 파일 직접 편집의 고통

`.circ`는 XML이라 직접 편집은 가능하다. 하지만 모든 게 **절대 좌표** 기반이다:

```xml
<comp lib="1" loc="(350,130)" name="AND Gate"/>
<comp lib="2" loc="(120,110)" name="Pin">
  <a name="label" val="A"/>
</comp>
<wire from="(120,110)" to="(150,110)"/>
<wire from="(150,110)" to="(330,120)"/>
```

문제:
- 좌표 한 픽셀만 어긋나면 wire가 핀에 안 닿아서 끊김
- 두 wire가 같은 직선에 우연히 놓이면 자동 합쳐져서 (Logisim의 정상 동작이다) 의도치 않은 net 연결
- 회로가 커질수록 좌표 계산이 기하급수적으로 복잡
- 부품 종류마다 핀 위치 오프셋이 다른데 그걸 다 외워야 함

회로를 만들려는 사람 입장에선 **본질이 아닌 것**(좌표)이 작업의 90%를 차지한다.

---

## 접근법

Logisim Evolution의 핵심 라이브러리(`com.cburch.logisim.*`)를 직접 임포트해서, Logisim 내부 API로 회로 모델을 구성한 다음 Logisim 자신의 직렬화기로 `.circ` 파일을 쓴다. 즉 circ-gen은 "Logisim XML 포맷을 흉내내는" 도구가 아니라 **Logisim 위에 얹은 코드 인터페이스**다.

### 핵심 설계 결정

1. **좌표 입력 없음** — `Placer`가 컴포넌트 간 의존 관계를 분석해 토폴로지 깊이로 자동 배치.
2. **와이어 없음** — 모든 연결은 **Tunnel** (라벨 기반 무선 연결)로만. circ-gen은 단 하나의 `<wire>` 요소도 만들지 않는다. 와이어가 없으면 와이어 fusion 버그도 없다.
3. **선언적 JSON** — 사용자는 "id, type, 어느 net과 연결" 만 적는다. 구현 디테일(핀 인덱스, 좌표, facing 방향)은 모두 도구가 처리.
4. **빌드 시점 검증** — Validator가 미연결 net, driver 충돌, label 충돌 등을 거른 후에만 빌드 진행.
5. **매크로 + 파일 모듈 시스템 (v2)** — `foreach`로 반복 컴포넌트 한 줄에 표현, `imports`로 큰 회로를 여러 파일로 분리. 200+ 컴포넌트 회로도 관리 가능.

---

## 혜택

| 직접 .circ 편집 | circ-gen JSON |
|---|---|
| 좌표 수동 계산 | 좌표 없음 (Placer 자동) |
| 와이어 경로 수동 | 와이어 없음 (Tunnel만) |
| 핀 인덱스 외워야 함 | 의미 있는 포트 이름 (`Clk`, `D`, `Q`) |
| 좌표 한 픽셀 어긋남 = 깨짐 | JSON 검증 통과 = 정상 빌드 보장 |
| 시각적 편집 외 검증 X | Validator가 빌드 전 검사 |

회로를 만드는 사람은 **무엇을 만들 것인가**에만 집중한다. 어디에 배치할지는 도구가 알아서.

---

## 빠른 예: Full Adder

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

빌드:

```bash
java -cp "build/classes;vendor/logisim-evolution/build/libs/logisim-evolution-4.2.0dev-all.jar;vendor/jars/gson-2.10.1.jar" \
     circgen.Main examples/full_adder.json build/full_adder.circ
```

(Windows에선 classpath 구분자 `;`, Unix는 `:`)

생성된 `build/full_adder.circ`를 Logisim에서 열면 그대로 동작한다.

---

## 빌드 & 실행

### 사전 요건
- Java 17+
- `vendor/logisim-evolution/build/libs/logisim-evolution-4.2.0dev-all.jar` — Logisim Evolution 빌드본
- `vendor/jars/gson-2.10.1.jar` — JSON 파싱용

### 컴파일

```bash
javac -cp "vendor/logisim-evolution/build/libs/logisim-evolution-4.2.0dev-all.jar;vendor/jars/gson-2.10.1.jar" \
      -d build/classes \
      src/main/java/circgen/Main.java \
      src/main/java/circgen/emit/*.java \
      src/main/java/circgen/netlist/*.java \
      src/main/java/circgen/layout/*.java
```

### 실행

```bash
java -cp "build/classes;vendor/logisim-evolution/build/libs/logisim-evolution-4.2.0dev-all.jar;vendor/jars/gson-2.10.1.jar" \
     circgen.Main <input.json> <output.circ>
```

---

## 지원 부품

**기본 게이트**: `AND`, `OR`, `NAND`, `NOR`, `XOR`, `XNOR`, `NOT`, `BUFFER`
**시퀀셜**: `DFF`, `Register`, `Counter`
**산술**: `Adder`, `Comparator`
**플렉서**: `Multiplexer`, `Decoder`
**메모리**: `ROM` (내용 JSON에 inline), `RAM`
**배선**: `Splitter`, `Constant`, `Clock`
**I/O**: `Button`, `LED`, `DotMatrix`, `HexDigit` (4-bit → 0~F 자동 디코딩), `Video` (RGB 프레임버퍼 디스플레이)
**구조**: `SUBCIRCUIT` (다른 회로 인스턴스, 중첩 가능)

각 부품의 정확한 포트 매핑은 [`docs/netlist-schema.md`](docs/netlist-schema.md) 참조.

---

## 더 보기

- [`docs/authoring-guide.md`](docs/authoring-guide.md) — JSON으로 회로 만드는 실전 가이드 (워크플로우, 패턴, 디버깅)
- [`docs/netlist-schema.md`](docs/netlist-schema.md) — JSON 스키마 레퍼런스 (모든 type, 모든 필드)
- [`docs/pipeline-architecture.md`](docs/pipeline-architecture.md) — 코드 안에서 JSON이 어떻게 .circ가 되나 (내부 파이프라인, 확장 포인트)
- [`examples/`](examples/) — 검증된 예제 회로 (조합·시퀀셜·게임 등)
