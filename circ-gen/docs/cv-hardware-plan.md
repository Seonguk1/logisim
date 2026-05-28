# 하드웨어 컴퓨터비전 프로젝트 계획 (CV-in-Circuit)

> circ-gen으로 **컴퓨터비전 기술 자체를 디지털 회로로 구현**하는 프로젝트.
> 디지털논리및시스템 텀프(circ-gen 확장) ↔ 컴퓨터비전 텀프(CV 회로 시연)를 도구-결과물로 엮는다.
> 교수님 면담에서 제안된 주제이며, circ-gen으로 생성한다는 전제를 포함.

상태: **계획 단계**. 이 문서는 살아있는 계획서로, 단계 완료 시마다 갱신.

---

## 1. 한 줄 요약

> "사진 한 장을 게이트만으로(CPU·소프트웨어 없이) 처리·인식해서, 결과를 화면에 그리는 회로."

내러티브의 핵심은 결과의 신기함이 아니라 **순수 하드웨어가 비전을 수행한다**는 것. 시연 임팩트는 **입력 이미지 ↔ 처리 결과 이미지**를 나란히 보여주는 데서 나온다.

---

## 2. 최종 목표 (C) — 초소형 이미지 분류기

작은 이미지(예: 8×8 손글씨 숫자/도형)를 회로가 분류해서 결과를 **7-세그먼트에 숫자로** 표시한다.

```
[ROM: 입력 이미지] → [특징/유사도 연산: MAC] → [argmax] → [SevenSegment: "3"]
                          ↑ 가중치/템플릿 ROM
```

- 접근: 단층 퍼셉트론 또는 **템플릿 매칭**(N개 기준 패턴과 유사도 비교 → 최댓값 클래스 선택). 템플릿 매칭이 학습 부담 없이 가장 단순.
- 출력: "이 이미지는 클래스 3" → 7-세그먼트.
- 의의: "CV 기술을 회로로"의 정점 — 회로가 *인식*을 수행.

C는 A·B에서 만든 부품·파이프라인·검증 인프라 위에 쌓는다. 그래서 **A → B → C 순서가 곧 의존성 순서**.

---

## 3. 단계 로드맵

각 단계는 `목표 / 데모 산출물 / 필요한 circ-gen 모듈 / CV 회로 설계 / 검증 기준`으로 정의.
강한 성공 기준 = 독립적으로 루프 가능. 약한 기준("동작하게") 금지.

### Stage A — 그레이스케일 처리 + Video 출력

전체 파이프라인(입력→연산→비주얼)을 증명하고, 점진적으로 연산을 키운다.

| 하위단계 | 목표 | 검증 기준 |
|---|---|---|
| **A0** | 이미지 → ROM → 스캔 → **Video에 그대로 표시** (연산 0) | Logisim에서 원본 이미지가 Video에 픽셀단위로 재현 |
| **A1** | 점 연산: 밝기 반전 / 임계 / 감마 (픽셀당 독립) | 출력 이미지 = Python 레퍼런스와 픽셀 일치 |
| **A2** | 이웃 연산: **3×3 박스 블러** (라인버퍼 등장) | 블러된 이미지가 레퍼런스와 일치 |
| **A3** | **3×3 Sobel** 엣지 검출 (gradient magnitude) | 엣지맵이 레퍼런스와 일치 (또는 허용오차 내) |

- **데모 산출물**: 원본 ↔ 블러 ↔ 엣지맵을 Video로 나란히. image→image라 임팩트 강함.
- **필요 circ-gen 모듈**: `Video`⭐, `ShiftRegister`(라인버퍼), `Multiplier`, `Absolute`, `Adder`(보유), `SquareRoot`/`MinMax`(magnitude), `BitExtender`(폭 맞춤).
- **핵심 설계 과제**: 라인버퍼로 3×3 슬라이딩 윈도우 구성 (FPGA 영상처리 정석). 여기가 진짜 하드웨어 엔지니어링.
- **함정**: ① Comparator/Adder signed — 8비트 픽셀(0~255) 처리 시 폭 +1 또는 0-패딩. ② Counter UNKNOWN-init → RST 토글. ③ Tick Frequency 올리기. (CLAUDE.md Trap 참조)

### Stage B — 컬러 처리

| 목표 | 검증 기준 |
|---|---|
| RGB→그레이스케일 (가중합 0.299R+0.587G+0.114B 근사) | 변환 이미지 = 레퍼런스 일치 |
| 색 검출 / 임계 (특정 색 영역 하이라이트) | 마스크가 레퍼런스 일치 |

- **데모 산출물**: 컬러 입력 → 채널 분리 / 흑백 변환 / 색검출 결과를 RGB Video로.
- **필요 circ-gen 모듈**: Video 컬러모드(24비트 RGB), `Splitter`로 RGB 채널 분리(보유), `Multiplier`(A에서 추가됨), `Comparator`(보유).
- A의 파이프라인 재사용 — 데이터 폭과 컬러모드만 확장.

### Stage C — 초소형 이미지 분류기

| 목표 | 검증 기준 |
|---|---|
| N개 템플릿 중 최고 유사도 클래스 선택 | 테스트 이미지셋에 대해 회로 분류 = 레퍼런스 분류 100% 일치 |
| 결과를 7-세그먼트에 표시 | 화면에 정답 클래스 숫자 |

- **유사도**: 이진 이미지면 XNOR+popcount(일치 픽셀 수), 그레이스케일이면 SAD(절댓값 차 합).
- **argmax**: `PriorityEncoder` 또는 `MinMax` 트리.
- **필요 circ-gen 모듈**: `PriorityEncoder`/`MinMax`, `BitAdder`(popcount), `SevenSegment`, (선택) `PLA`/`PlaRom`(비선형 활성화·LUT).
- **데모 산출물**: 손글씨/도형 이미지 입력 → 7-세그먼트에 클래스 숫자. "회로가 숫자를 읽었다."

---

## 4. circ-gen 확장 백로그

위 ➕ 모듈을 circ-gen에 노출하는 작업. **이게 디지털논리 텀프의 구현 본체.**
각 모듈 추가는 **테스트-우선**: 먼저 빌드/시뮬 테스트(실패) → FactoryRegistry/PortSpec 등록 → 통과.

### 정적 포트 (FactoryRegistry + PortSpec 등록, 약 2줄/개)
우선순위 = 단계 의존성.

| 모듈 | 포트 | 쓰임 | 단계 |
|---|---|---|---|
| `Multiplier` | A,B,C(carry),Out | 컨볼루션 MAC, 가중합 | A |
| `ShiftRegister` | (동적 검토 필요) | 라인버퍼 | A |
| `Absolute` | In,Out | gradient, SAD | A |
| `Subtractor` | A,B,Bin,Out,Bout | 차이 | A |
| `SquareRoot` | In,Out | magnitude | A |
| `MinMax` | (다입력) | magnitude 근사, argmax | A/C |
| `BitExtender` | In,Out | 부호/0 확장 | A |
| `PriorityEncoder` | In…,Out,En | argmax | C |
| `BitAdder` | (다입력),Out | popcount | C |
| `SevenSegment` | 세그먼트 입력 | 분류 결과 표시 | C |
| `Divider` | (필요시) 정규화 | B/C |

> ⚠️ `ShiftRegister`는 길이/병렬출력 attribute에 따라 포트가 가변일 수 있음 — 등록 전 포트 구조 확인 필요(정적/동적 판정).

### 동적 포트 / Emitter 작업 필요 (ROM/RAM 패턴 따름)

| 모듈 | 난이도 | 비고 |
|---|---|---|
| `Video`⭐ | **중** | 포트 인덱스는 **고정**(P_RST=0,P_CLK=1,P_WE=2,P_X=3,P_Y=4,P_DATA=5). 폭만 attr로 결정. → `Wirer`에 6포트 고정 매핑 + `AttrsBuilder`에 width/height/color 설정. RAM보다 단순. |
| `PLA`/`PlaRom` | 중 | 진리표 내용을 JSON으로 받는 인터페이스 (ROM contents 패턴 참고) |
| `DualRam` | 중 | 듀얼포트 (파이프라인 필요 시) |
| FP 라이브러리 | 상 | 실수 CV 필요해질 때만. 당장 비범위. |

### 우선순위
1. **Video** (A0 데모의 핵심, 임팩트 최대) — 가장 먼저
2. **Multiplier, ShiftRegister, Absolute, BitExtender** (A2/A3)
3. **PriorityEncoder, BitAdder, SevenSegment** (C)

---

## 5. 입력 파이프라인 (이미지 → 회로)

이미지의 숫자 변환은 **회로 밖 Python 스크립트**가 담당 (실제 센서/ADC 단계에 대응 — 회로의 책임 아님).

```
실제 이미지(PNG/JPG)
  → grayscale 또는 RGB
  → 작게 리사이즈 (Logisim 규모: 8×8 ~ 128×128)
  → 픽셀 1차원 펼침
  → circ-gen JSON의 ROM "contents" 배열(decimal long)로 출력
```

- ROM `contents`는 JSON 숫자 배열 → circ-gen이 자동 hex 인코딩.
- Video는 출력 전용(쓰기 프레임버퍼)이므로 입력은 ROM/RAM, 출력은 Video.
- 스크립트는 `data/` 또는 별도 위치. 1회용 산출물은 정리(CLAUDE.md 정책).

---

## 6. 검증 전략 (테스트-우선)

각 CV 연산은 **Python 레퍼런스(numpy)로 기대 출력을 먼저 고정** → 회로 출력을 거기 맞춘다.

- **단위(부품 추가)**: 새 circ-gen 모듈마다 빌드+시뮬 테스트. `SimulateTest` 패턴 활용.
- **이미지 단위**: 회로 출력 이미지 == Python 레퍼런스. 두 경로:
  1. **GUI 검증(초기)**: Logisim에서 Clock 돌려 Video를 눈으로 확인. 코드 0.
  2. **자동 검증(후기)**: `SimulateMain` 확장 필요 —
     - 현재 **1비트 핀 set/read + 단일 propagate**만 가능 (PoC).
     - 필요: **멀티비트 핀 I/O**, **클럭 스텝 루프**, **Video/RAM 프레임버퍼 읽어내기**.
     - 또는 "시뮬 실행 후 `ExportImage`로 Video 상태 렌더" 경로 (현재 ExportImage는 시뮬 미실행 → 프레임버퍼 빈 상태. 별도 작업 필요).

> SimulateMain 확장은 그 자체로 별도 백로그 항목. A1(첫 자동 검증 필요 시점)에 착수.

---

## 7. 리스크 / 미해결 질문

- ~~**Video 디스플레이 사이즈**~~ — **검증 완료(2026-05-28).** 256×256에서 강아지 사진 즉시 스캔(204kHz auto-tick, 0.3초). 시각 품질 만족. 컴포넌트 수는 폭에 무관(circ-gen 부품은 attr만, 라인버퍼만 폭에 선형 — `foreach`로 자동). **시연/개발 모두 256×256 고정, 마지막 욕심나면 512로 점프(JSON 숫자 하나).**
- **회로 규모**: Sobel·분류기는 컴포넌트 수가 큼. `foreach` 매크로 + SUBCIRCUIT 분리 + 파일 분리(`imports`) 필수 (CLAUDE.md 크기별 전략).
- **signed 산술**: Comparator signed 고정, Adder/Subtractor 부호 처리 — 픽셀 폭 설계에 반영.
- **ShiftRegister 포트 구조**: 정적/동적 판정 미확인.
- **C의 학습**: 템플릿 매칭이면 학습 불필요. 퍼셉트론이면 가중치 학습(오프라인 Python) 필요 — 결정 보류.
- **데모 환경**: 라이브 시연은 Logisim GUI(Clock 자동 틱). Tick Frequency·Counter RST 주의.

## 7-bis. 개발 패턴 — 큰 파이프라인 + 작은 커널 단위 테스트

256×256에선 65K 픽셀의 기대출력을 손으로 못 씀 → 다음 컨벤션:

- **CV 연산 = SUBCIRCUIT 커널**: 한 픽셀(또는 한 윈도우) 입력→출력 단위. 예: `threshold_kernel`(픽셀+임계→0/15), `sobel_kernel`(9픽셀→그래디언트).
- **커널은 단위 테스트** — 손계산 입력 몇 개로 `SimulateMain` 사용해 검증. (`SimulateMain` 멀티비트 핀 확장 필요 — 백로그 #5.)
- **256×256 파이프라인**은 그 커널을 호출 (라인버퍼+스캔+Video). 시각 검증.
- 마지막에 폭 키울 때 커널은 손 안 댐 — 파이프라인 폭만.

---

## 8. 비범위 (Out of scope)

- **cv-circuit과 구분**: cv-circuit = 카메라로 회로도 사진 인식 → 회로 객체 탐지 → AR. 본 프로젝트는 *반대 방향* — CV 기술을 회로로 구현. 별개 프로젝트.
  - (참고: `ExportImage`의 YOLO 라벨 출력은 cv-circuit용 데이터셋 경로이며 본 프로젝트와 무관.)
- FP 라이브러리 기반 실수 CV: 당장 비범위. 정수/고정소수점으로 진행.
- 실시간 카메라 입력: 비범위. 정적 이미지 ROM 입력.

---

## 9. 다음 액션

1. [x] **Video를 circ-gen에 추가** — FactoryRegistry + PortSpec(6포트 고정, Wirer는 기존 경로 재사용) + AttrsBuilder(cols/rows→해상도, attrs.color→bpp). 테스트 `examples/video_smoke.json`(빌드 통과). 해상도/핀폭 자동 계산 확인.
2. [x] **A0 회로** `examples/video_gradient.json`: 8×8 그라데이션 ROM → Counter 래스터 스캔 → Video. Logisim GUI에서 그라데이션 표시 시각 검증 완료.
3. [x] **이미지 변환 스크립트 v1** `examples/cv/img2mem.py` — PNG → grayscale → Logisim `v2.0 raw` 메모리 파일(.mem). 회로는 [`examples/cv/video_display.json`](../examples/cv/video_display.json)(ROM 비어있음) 하나로 고정, .mem만 Load Image로 갈아끼우면 임의 입력 가능. 순수 함수(quantize/pixels_to_mem)는 PIL 없이 단위 테스트로 검증(`test_img2mem.py`).
4. [x] **A1 임계처리 완료** — `examples/cv/threshold_kernel.json`(Comparator unsigned + MUX) + `video_threshold_256x256.json` 파이프라인. `ThresholdKernelTest` 16/16 (unsigned 케이스 포함) 통과. dog.jpg + T 다이얼 시각 검증: T=3 디테일 보존, T=9 클린 실루엣, T=14 하이라이트만 — 교과서적 거동. T가 외부 Pin이라 라이브 시연 가능.
5. [x] **SimulateMain 멀티비트 핀 확장 완료** — `setPin`이 핀 `StdAttr.WIDTH`로 폭 인식, `Value.createKnown` 사용. `MultibitPinTest` 16/16 (4비트 0..15 루프백) 통과. 1비트 회귀 깨끗(SimulateTest 8/8). A1 단위 테스트의 전제 인프라.
6. [x] **A2 박스 블러 완료** — `box_blur_kernel`(9픽셀 → 합 → /8 + sat clamp) SUBCIRCUIT + `video_blur_256x256.json` 파이프라인(515단 Register 체인을 foreach로). `BlurKernelTest` 10/10. dog.jpg에 부드러운 블러 시각 검증. **circ-gen ShiftRegister 추가는 결과적으로 불필요했음** — Register chain + foreach로 같은 효과.
7. [x] **Placer 디폴트 = threshold 기반 auto-2D 격자** — 같은 (type, of) 그룹 멤버 ≥16이면 명시 `auto_layout:"2d"` 없이도 자동 격자 배치. 515 Register 체인이 일렬 → 23×23 격자로 압축돼 GUI 부하 해소. `LayoutDefaultTest`가 임계값 양쪽 동작 핀. ([`Placer.java`](../src/main/java/circgen/layout/Placer.java) `AUTO_2D_THRESHOLD`)
8. [ ] A3 Sobel — Multiplier·Absolute·MinMax 추가 + gradient magnitude.
