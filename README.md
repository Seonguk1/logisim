# logisim — 디지털논리및시스템 텀프 × 컴퓨터비전 텀프

두 학부 텀프를 **하나의 레포에 "도구–결과물" 관계로 묶은 작업 공간**. 같은 교수님의 두 과목이며, 결합은 면담에서 승인되었다 (CV 주제 "circ-gen으로 CV를 회로로 구현"도 교수님 제안).

- **디지털논리및시스템** → [`circ-gen/`](circ-gen/) + [`docs/pipeline-design.md`](docs/pipeline-design.md): JSON으로 회로의 *구조적 의도*만 적으면 Logisim `.circ`로 컴파일하는 하드웨어 컴파일러. **결과 회로가 아니라 "회로를 만드는 파이프라인" 자체가 산출물.**
- **컴퓨터비전** → [`circ-gen/examples/recognizer/`](circ-gen/examples/recognizer/) + [`docs/recognizer-design.md`](docs/recognizer-design.md): circ-gen으로 만든 **순수 논리 게이트 신경망 인식기** — CPU·소프트웨어 0, 게이트만으로 추론.

> 한 줄로: **circ-gen은 회로를 만드는 도구, 인식기는 그 도구로 만든 비자명한 결과물.**

---

## 왜 이렇게 묶였나

GUI로 부품을 끌어다 놓고 좌표·와이어를 직접 긋는 방식은 자동화·버전관리·프로그램 생성이 안 된다. 그래서 *"무엇을 어떻게 연결하는지"만 텍스트 IR로 적고 좌표·배치·라우팅·타겟 포맷은 컴파일러가 처리*하게 만들었다 (circ-gen). 그 위에서, 신경망 추론을 순수 게이트 회로로 구현해 "도구가 진짜로, 이런 비자명한 것까지 만든다"를 증명한다.

설계의 근거·어려움·결정은 두 설계 문서에 있다 (이게 평가의 본체):
- [`docs/pipeline-design.md`](docs/pipeline-design.md) — IR·5단계 파이프라인·타겟 비종속 seam·풀어낸 어려움(좌표/라우팅/GUI과부하/검증)과 정량 메트릭
- [`docs/recognizer-design.md`](docs/recognizer-design.md) — 학습(오프라인)/추론(회로) 분리·MAC→argmax 아키텍처·circ-gen 매핑

---

## 현재 상태 (정직하게)

| 항목 | 상태 | 근거 |
|---|---|---|
| circ-gen 컴파일러 (IR→Logisim .circ) | ✅ | 50부품, Validator, Java25 클린 빌드 |
| 게이트 신경망 인식기 (코어) | ✅ | `RecognizerTest` — 12/12 케이스 score+class가 numpy oracle와 일치 |
| 트레이너 (오프라인 학습) | ✅ | `train.py` — 8×8 4도형, holdout 100% |
| GUI 데모 회로 (시각 시연) | 🚧 | 빌드 OK, Logisim GUI 시각 검증 진행 |
| Verilog 백엔드 (포폴/합성, path A) | ⬜ | 같은 IR에 emitter 추가 예정 |

세부 단계·결정 로그는 [`PLAN.md`](PLAN.md).

---

## 빠른 재현 (Quickstart)

```bash
cd circ-gen
CP="vendor/jars/logisim-evolution-4.2.0dev-all.jar;vendor/jars/gson-2.10.1.jar"   # Unix는 ':'

# 1. circ-gen 컴파일
javac -cp "$CP;build/classes" -d build/classes \
  src/main/java/circgen/Main.java src/main/java/circgen/emit/*.java \
  src/main/java/circgen/netlist/*.java src/main/java/circgen/layout/*.java

# 2. 인식기: 학습 → 회로 생성 → 빌드
PYTHONUTF8=1 python examples/recognizer/train.py        # 가중치 + oracle
PYTHONUTF8=1 python examples/recognizer/gen_circuit.py  # recognizer.json
java -cp "build/classes;$CP" circgen.Main examples/recognizer/recognizer.json build/recognizer.circ

# 3. 검증 (회로 출력 == numpy oracle)
javac -cp "$CP;build/classes" -d build/classes src/main/java/circgen/SimulateMain.java src/main/java/circgen/RecognizerTest.java
java -cp "build/classes;$CP" circgen.RecognizerTest      # → PASS 12 cases
```

`build/recognizer.circ`를 Logisim Evolution에서 열면 회로를 눈으로 볼 수 있다 (GUI 시연 절차는 S4.5에서 정리 중).

---

## 레포 구조

```
logisim/
├── README.md                 ← (이 문서) 사람용 진입점
├── PLAN.md                   ← 단계별 계획·진행
├── docs/
│   ├── pipeline-design.md    ← 디지털논리 핵심 (파이프라인 설계)
│   └── recognizer-design.md  ← 컴퓨터비전 핵심 (인식기 설계)
└── circ-gen/                 ← 컴파일러 본체
    ├── src/main/java/circgen/   Main·emit·netlist·layout + *Test
    ├── examples/
    │   ├── *.json               부품/기능 회귀 회로
    │   └── recognizer/          인식기: train.py, gen_circuit.py, recognizer.json
    ├── docs/                    circ-gen 내부 문서 (netlist-schema, authoring-guide, pipeline-architecture)
    └── vendor/                  Logisim Evolution (라이브러리 임베드) + gson
```

> circ-gen 내부 문서(`circ-gen/docs/*`, `circ-gen/CLAUDE.md`)는 현행 코드 기준으로 정확하며, 멀티백엔드 도입(Verilog) 시 함께 갱신된다.

---

## 라이선스 & 출처

- Logisim Evolution: [github.com/logisim-evolution](https://github.com/logisim-evolution/logisim-evolution) (GPL-3.0), 라이브러리로 임베드.
- circ-gen 코드·설계 문서·인식기: 본 텀프 산출물.
