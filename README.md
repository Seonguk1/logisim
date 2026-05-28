# logisim — Digital Logic 텀프 × Computer Vision 텀프

두 개의 학부 텀프 프로젝트를 **하나의 레포에 도구–결과물 관계로 묶은 작업 공간**.

- **디지털논리및시스템 텀프**: [`circ-gen/`](circ-gen/) — JSON으로 Logisim Evolution `.circ` 회로를 생성하는 Java CLI 도구.
- **컴퓨터비전 텀프**: [`circ-gen/examples/cv/`](circ-gen/examples/cv/) + [`circ-gen/docs/cv-hardware-plan.md`](circ-gen/docs/cv-hardware-plan.md) — **CV 기술 자체를 디지털 회로로 구현** (CPU·소프트웨어 없이 게이트만으로 비전 수행).

> "한 줄로: circ-gen은 회로를 만드는 **도구**, CV 텀프는 그 도구로 만든 **회로 자체가 결과물**."
> 두 텀프가 분리되어 있었으면 각각의 산출물이 약했을 텐데, 도구와 그 도구의 비자명한 사용처를 묶어 시너지를 노린다.

---

## 왜 이렇게 묶였나

CV 텀프 주제는 교수님 면담에서 나온 제안 — *"네가 회로 생성기를 만들고 있으니, CV를 그 회로로 구현해봐라."* 따라서 두 프로젝트는 우연이 아니라 **설계적으로** 엮여 있다:

- circ-gen이 발전할수록 → 더 복잡한 CV 연산을 회로로 표현 가능 (Multiplier·ShiftRegister·BitAdder 등 부품 추가가 곧 CV 진척)
- CV 회로를 짤수록 → circ-gen에서 부족한 점이 발견되어 도구가 개선 (예: auto-2D 레이아웃 디폴트, 멀티비트 핀 I/O)

두 텀프를 따로 진행할 수도 있지만 그러면 각각 추상적·인위적인 데모로 끝남. 묶으면 "회로 도구가 진짜로 작동한다 — *이런 비자명한 것까지* 만들 수 있다"는 이중 증거가 된다.

---

## 지금까지 한 일 (2026-05-28)

### 디지털논리(circ-gen) 측 — 도구 측면

- Logisim Evolution을 라이브러리로 임베드해서 JSON → `.circ` 생성. 좌표·와이어 없이 Tunnel 기반 자동 배치.
- 정적/동적 포트 부품 다수 지원. CV용으로 추가된 부품: `Video`, `Multiplier`, `ShiftRegister`, `Absolute`, `Subtractor`, `MinMax`, `BitExtender`, `BitAdder`, `BitSelector`, `Divider`, `SevenSegment`, `PriorityEncoder`, `SquareRoot`, `Negator`.
- `foreach` 매크로, `imports` 파일 분리, `Placer`의 임계값 기반 auto-2D 격자 배치(같은 (type, of) 그룹 ≥16개면 자동 격자).
- Validator: 미연결 net, driver 충돌, label 충돌, 폭 불일치 빌드 시점 자동 차단.
- `SimulateMain`이 멀티비트 핀 I/O 지원 → CV 커널 단위 테스트의 토대.

자세한 사용법·내부 구조: [`circ-gen/CLAUDE.md`](circ-gen/CLAUDE.md) (작업 시작점 라우터), [`circ-gen/docs/netlist-schema.md`](circ-gen/docs/netlist-schema.md) (부품 카탈로그 + JSON 포맷), [`circ-gen/docs/authoring-guide.md`](circ-gen/docs/authoring-guide.md) (회로 작성 패턴).

### 컴퓨터비전(CV-in-circuit) 측 — 결과물 측면

목표 단계: **A**(그레이스케일 처리 → Video 출력) → **B**(컬러) → **C**(초소형 이미지 분류기).

| 단계 | 상태 | 회로 / 데모 |
|---|---|---|
| **A0** — 원본 이미지 그대로 Video에 표시 | ✅ | [`examples/video_gradient.json`](circ-gen/examples/video_gradient.json), [`examples/cv/video_display_256x256.json`](circ-gen/examples/cv/video_display_256x256.json) |
| **A1** — 임계처리 (pix > T ? 15 : 0), T 외부 핀 라이브 다이얼 | ✅ | [`examples/cv/threshold_kernel.json`](circ-gen/examples/cv/threshold_kernel.json), [`examples/cv/video_threshold_256x256.json`](circ-gen/examples/cv/video_threshold_256x256.json) |
| **A2** — 3×3 박스 블러 (`ShiftRegister`로 라인버퍼) | ✅ | [`examples/cv/line_buffer_3x3.json`](circ-gen/examples/cv/line_buffer_3x3.json), [`examples/cv/box_blur_kernel.json`](circ-gen/examples/cv/box_blur_kernel.json), [`examples/cv/video_blur_256x256.json`](circ-gen/examples/cv/video_blur_256x256.json) |
| **통합 데모** — 단일 Video + RAM 워킹 버퍼 + 모드 MUX 라이브 변환 | 🚧 | [`examples/cv/video_cv_demo_256x256.json`](circ-gen/examples/cv/video_cv_demo_256x256.json) (GUI 검증 진행 중) |
| **A3** — 3×3 Sobel 엣지 검출 | ⬜ | (부품 준비 완료: Absolute, Subtractor, MinMax, Multiplier, SquareRoot) |
| **B** — 컬러 처리 | ⬜ | |
| **C** — 이미지 분류기 (7-세그먼트 출력) | ⬜ | |

자세한 단계별 설계·검증 기준·리스크: [`circ-gen/docs/cv-hardware-plan.md`](circ-gen/docs/cv-hardware-plan.md) (살아있는 문서).

---

## 핵심 설계 결정 (방법론 요약)

### 1. **Logisim 표준 부품 우선 — 직접 만들지 않는다**

CV 패턴을 회로로 표현할 때 항상 두 단계로 분기:

1. "이 패턴이 Logisim 표준 부품에 있는가?" — 있다면 (예: `ShiftRegister`, `BitAdder`, `PriorityEncoder`, `Absolute`)
2. circ-gen에 매핑돼 있는가? 없으면 **circ-gen에 추가** (직접 게이트 조합으로 만들지 않음)

**실측 효과 (A2 박스 블러)**: 라인버퍼를 inline `Register` 515개로 짜면 파이프라인 3258 컴포넌트 / `.circ` 470K. `ShiftRegister(64)` 8개 + `Register` 7개 = 15 컴포넌트짜리 `line_buffer_3x3` SUBCIRCUIT로 바꾸면 298 컴포넌트 / `.circ` 48K. **약 11× 감축**. Logisim GUI 부하 문제 해소.

이 원칙은 [`circ-gen/CLAUDE.md`](circ-gen/CLAUDE.md) §0 "Logisim 부품부터 점검"에 박혀있음.

### 2. **CV 연산 = SUBCIRCUIT 커널 + 단위 테스트**

각 CV 연산(임계, 블러, 향후 Sobel)은 **한 픽셀 또는 한 윈도우 입력 → 한 픽셀 출력**의 작은 SUBCIRCUIT으로 분리. `SimulateMain`으로 손계산 입력에 대해 단위 테스트. 256×256 파이프라인은 그 커널을 호출만 하므로, 파이프라인 폭을 키워도 커널은 손 안 댐.

대표 테스트: [`ThresholdKernelTest`](circ-gen/src/main/java/circgen/ThresholdKernelTest.java)(16/16), [`BlurKernelTest`](circ-gen/src/main/java/circgen/BlurKernelTest.java)(10/10), [`ShiftRegisterTest`](circ-gen/src/main/java/circgen/ShiftRegisterTest.java).

### 3. **이미지 입력은 회로 밖 Python — `v2.0 raw` `.mem`으로**

회로의 책임은 입력 픽셀 처리부터. 이미지 → 픽셀 배열 → Logisim 메모리 파일 변환은 [`circ-gen/examples/cv/img2mem.py`](circ-gen/examples/cv/img2mem.py)가 담당. ROM은 비어둔 채로 빌드, Logisim에서 "Load Image"로 `.mem` 갈아끼우면 임의 이미지로 실험 가능. 회로 파일은 한 번 빌드하면 끝.

### 4. **시연 임팩트: 단일 Video + 버튼 트리거 원샷 스캔 (누적 변환)**

오토틱은 켜져 있지만 **버튼 누른 순간에만 1회 풀스캔(0.3초)이 일어나고 끝나면 화면이 동결**된다. 다음 버튼을 누르면 그 화면 위에 다음 변환이 누적되어 그려짐 — 사용자가 회로의 일하는 모습을 직접 본다. 구성: `scan_controller`(SRFlipFlop 1개 — 직접 D-FF 회로 만들지 않음) + `mode_select`(PriorityEncoder로 버튼 인코딩) + RAM 워킹 버퍼(`asyncread=true`) + `RgbLed` 모드 인디케이터. [`examples/cv/video_cv_demo_256x256.json`](circ-gen/examples/cv/video_cv_demo_256x256.json) + plan.md §7-ter.

### 5. **테스트-우선 (동작 추가/변경 시)**

`circgen.*Test` 파일 17개 + `examples` 회귀 30개. 새 부품·새 동작 추가 시 실패 테스트부터 작성 → 구현 → 통과. CV 커널도 손계산 기대값으로 단위 테스트.

---

## 빠른 재현 (Quickstart)

### 1. 빌드

```bash
cd circ-gen

# 컴파일
javac -cp "vendor/logisim-evolution/build/libs/logisim-evolution-4.2.0dev-all.jar;vendor/jars/gson-2.10.1.jar;build/classes" \
      -d build/classes \
      src/main/java/circgen/Main.java \
      src/main/java/circgen/emit/*.java \
      src/main/java/circgen/netlist/*.java \
      src/main/java/circgen/layout/*.java
```

(Windows classpath 구분자 `;`, Unix `:`)

### 2. CV 데모 회로 빌드

```bash
java -cp "build/classes;vendor/logisim-evolution/build/libs/logisim-evolution-4.2.0dev-all.jar;vendor/jars/gson-2.10.1.jar" \
     circgen.Main examples/cv/video_cv_demo_256x256.json build/video_cv_demo_256x256.circ
```

### 3. Logisim Evolution에서 열고 시연

1. `build/video_cv_demo_256x256.circ` 열기.
2. ROM 컴포넌트 우클릭 → **Load Image** → 임의 이미지를 `img2mem.py`로 변환한 `.mem` 파일 선택.
3. Simulate → Tick Enabled (오토틱 ON). RST 버튼 1회 (Counter 초기화).
4. **버튼 시연**: INIT 누름 → 원본이 0.3초간 채워지며 그려짐 → 동결. THR/BLUR 누름 → 그 위에 변환 누적. `T` 핀(4-bit, 우클릭 다이얼)이 임계값. RgbLed가 현재 mode 색상.
5. 다른 이미지: ROM에 새 .mem Load → INIT 누름 → RAM 덮어쓰기.

이미지 변환 예:

```bash
python circ-gen/examples/cv/img2mem.py my_photo.png > my_photo.mem
```

---

## 레포 구조

```
logisim/
├── README.md                          ← (이 문서) GitHub 첫 진입점
├── .gitignore                         ← legacy/, build/, vendor 소스 제외
│
├── circ-gen/                          ← 디지털논리 텀프 본체
│   ├── README.md                      ← 도구 자체 설명
│   ├── CLAUDE.md                      ← AI/사람용 큰 회로 작성 가이드
│   ├── src/main/java/circgen/         ← Java 소스
│   │   ├── Main.java                  ← CLI 엔트리
│   │   ├── emit/                      ← FactoryRegistry, PortSpec, Wirer, AttrsBuilder
│   │   ├── netlist/                   ← JSON 파서 + Validator
│   │   ├── layout/                    ← Placer (auto-2D 격자 포함)
│   │   ├── SimulateMain.java          ← 시뮬레이션 CLI (커널 단위 테스트용)
│   │   └── *Test.java                 ← 17개 단위 테스트
│   ├── docs/
│   │   ├── netlist-schema.md          ← JSON 스키마 레퍼런스
│   │   ├── authoring-guide.md         ← 회로 작성 실전 가이드
│   │   ├── pipeline-architecture.md   ← circ-gen 내부 동작
│   │   └── cv-hardware-plan.md        ← CV 텀프 살아있는 계획서
│   ├── examples/
│   │   ├── (각종 검증 회로들)
│   │   └── cv/                        ← CV 텀프 산출물
│   │       ├── img2mem.py             ← 이미지 → .mem 변환
│   │       ├── *_kernel.json          ← CV 연산 SUBCIRCUIT (threshold, box_blur)
│   │       ├── line_buffer_3x3.json   ← 재사용 3×3 슬라이딩 윈도우
│   │       ├── video_display_256x256.json
│   │       ├── video_threshold_256x256.json
│   │       ├── video_blur_256x256.json
│   │       └── video_cv_demo_256x256.json  ← 통합 라이브 변환 데모
│   └── vendor/
│       ├── jars/                      ← gson 등 소형 jar (추적됨)
│       └── logisim-evolution/         ← Logisim 소스 (.gitignore로 제외, 빌드된 jar만 강제 추적)
│
└── legacy/                            ← (gitignore) 이전 cv-circuit 프로젝트 백업
```

---

## 라이센스 & 출처

- Logisim Evolution: [github.com/logisim-evolution](https://github.com/logisim-evolution/logisim-evolution) (GPL-3.0). 라이브러리로 임베드.
- 입력 이미지 샘플: 회로 검증용 임시 자료. 외부 공개 시 라이센스 재확인 필요.
- circ-gen 코드: 본 텀프 산출물.
