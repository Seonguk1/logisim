# CV 회로 카탈로그

CV-in-circuit 텀프의 회로 자산. 각 `.json`은 [circ-gen](../../CLAUDE.md)으로 `.circ`를 생성하면 Logisim Evolution에서 바로 동작.

설계 원칙·단계 로드맵·통합 데모 아키텍처는 [`../../docs/cv-hardware-plan.md`](../../docs/cv-hardware-plan.md) 참조.

---

## SUBCIRCUIT 커널 (재사용 부품)

CV 연산의 핵심 로직 + 시연 컨트롤. 작은 입력으로 단위 테스트 → 큰 파이프라인에서 호출.

### CV 연산 커널
| 파일 | I/O | 역할 | 테스트 |
|---|---|---|---|
| [`threshold_kernel.json`](threshold_kernel.json) | `pix`(4) + `T`(4) → `out`(4) | `pix > T ? 15 : 0` 이진화 (unsigned Comparator + MUX) | [ThresholdKernelTest](../../src/main/java/circgen/ThresholdKernelTest.java) 16/16 |
| [`box_blur_kernel.json`](box_blur_kernel.json) | `p0..p8`(4×9) → `pblur`(4) | 3×3 박스 블러 (9픽셀 합 → /8 + saturation) | [BlurKernelTest](../../src/main/java/circgen/BlurKernelTest.java) 10/10 |
| [`line_buffer_3x3.json`](line_buffer_3x3.json) | `pix`(4) + clock + `en` → `t0..t8`(4×9) | 3×3 슬라이딩 윈도우 라인버퍼 (`ShiftRegister(64)`×8 + Register×7 = 15 컴포넌트). 모든 3×3 이웃 연산에서 재사용. | [ShiftRegisterTest](../../src/main/java/circgen/ShiftRegisterTest.java) |
| [`rgb_to_gray_kernel.json`](rgb_to_gray_kernel.json) | `pix`(24) → `out`(24) | RGB888 → grayscale (정식 ITU-R BT.601 luminance: `(77R+150G+29B)>>8`, 256 스케일 고정소수점). 3 Multiplier + Adder + Shifter + BitSelector. | [RgbToGrayKernelTest](../../src/main/java/circgen/RgbToGrayKernelTest.java) 8/8 |
| [`sobel_kernel.json`](sobel_kernel.json) | `p0..p8`(4×9) → `out`(4) | 3×3 Sobel 엣지 검출. \|Gx\|+\|Gy\|, MinMax+Subtractor로 부호 없는 \|·\|, 자연 saturate. 중심 픽셀 무관. | [SobelKernelTest](../../src/main/java/circgen/SobelKernelTest.java) 10/10 |
| [`threshold_kernel_8bit.json`](threshold_kernel_8bit.json) | `pix`(8) + `T`(8) → `out`(8) | 8비트 폭 임계처리 — Stage B per-channel용. RGB 각 채널에 인스턴스화. | [ThresholdKernel8bitTest](../../src/main/java/circgen/ThresholdKernel8bitTest.java) 13/13 |
| [`box_blur_kernel_8bit.json`](box_blur_kernel_8bit.json) | `p0..p8`(8×9) → `pblur`(8) | 8비트 폭 박스 블러 (12비트 누적, BitSelector로 sat check). | [BlurKernel8bitTest](../../src/main/java/circgen/BlurKernel8bitTest.java) 10/10 |
| [`line_buffer_3x3_24bit.json`](line_buffer_3x3_24bit.json) | `pix`(24) + clock + `en` → `t0..t8`(24×9) | RGB888 24비트 슬라이딩 윈도우. 한 인스턴스로 R/G/B 세 채널 윈도우 동시 공급. | (구조 — ShiftRegisterTest로 검증된 패턴 재사용) |

### 시연 컨트롤 (버튼 트리거 원샷 스캔)
| 파일 | I/O | 역할 | 테스트 |
|---|---|---|---|
| [`scan_controller.json`](scan_controller.json) | `any_btn` + `carry` → `in_scan`(1) | SRFlipFlop 1개 — 버튼 누름으로 set, Counter.Carry로 reset. 1회 풀스캔 (65536틱) 자동 종료. | [ScanControllerTest](../../src/main/java/circgen/ScanControllerTest.java) 5단계 |
| [`mode_select.json`](mode_select.json) | `btn0..btn3`(4) + `in_scan` → `mode`(2) + `any_btn`(1) | PriorityEncoder로 버튼 → 인덱스 인코딩 + any_btn 검출. Register는 `En=any_btn AND NOT in_scan`으로 스캔 중 잠금. | [ModeSelectTest](../../src/main/java/circgen/ModeSelectTest.java) 5단계 |

### Stage C 분류기 컴포넌트
| 파일 | I/O | 역할 | 테스트 |
|---|---|---|---|
| [`argmin_4.json`](argmin_4.json) | `v0..v3`(10×4) → `idx`(2) | 4-입력 argmin. MinMax 트리로 final_min → Comparator EQ 4개로 매치 마스크(4bit) → BitFinder(low1)로 인덱스 추출. tie 시 가장 낮은 인덱스. | [Argmin4Test](../../src/main/java/circgen/Argmin4Test.java) 13/13 |
| [`classifier_8x8.json`](classifier_8x8.json) | `tick/rst/run` → `class_idx`(2) | **Stage C 본진** — 8×8 4비트 이미지 vs 4 템플릿 SAD 누산기 + argmin. 64틱 스캔으로 4 SAD 동시 산출 → 최소 인덱스 = 클래스. image_rom에 template 0 embed → 테스트 시 class 0 기대. | [Classifier8x8Test](../../src/main/java/circgen/Classifier8x8Test.java) 통합 |

설계 배경(왜 SRFlipFlop 1개 / PriorityEncoder 하나로 끝났는가)은 [`../../docs/cv-hardware-plan.md`](../../docs/cv-hardware-plan.md) §7-ter.

### Stage D Hough 직선검출 컴포넌트 (시연 본편 — 진행 중)

| 파일 | I/O | 역할 | 테스트 |
|---|---|---|---|
| [`rho_datapath.json`](rho_datapath.json) | `ex`(7) + `ey`(7) + `theta`(8) → `rho_idx`(10) | **D1** — Hough rho 인덱스 계산. `(ex·cos_q[θ]+ey·sin_q[θ])>>K + offset`. PLA(trig LUT) + Multiplier×2(twosComplement) + Adder + Shifter(ar) + Splitter. `hough_ref.py` 생성물. | [RhoDatapathTest](../../src/main/java/circgen/RhoDatapathTest.java) 30/30 |

설계·스펙(256/180/K8 시연, 128/180 개발)·아키텍처(3페이즈 FSM)·적대적 검증은 [`../../docs/cv-hardware-plan.md`](../../docs/cv-hardware-plan.md) §Stage D.

## 256×256 파이프라인 (시각 검증용)

위 커널을 `ROM → Counter 스캔 → Video` 골격에 끼운 풀 파이프라인. 외부 핀으로 라이브 조작.

| 파일 | 외부 핀 | 설명 |
|---|---|---|
| [`video_display_256x256.json`](video_display_256x256.json) | (없음) | A0 — 원본 이미지를 Video에 그대로. `.mem` Load Image로 임의 이미지 입력. |
| [`video_threshold_256x256.json`](video_threshold_256x256.json) | `T`(4-bit) | A1 — `threshold_kernel` 적용. T 우클릭 다이얼로 실루엣 변화. |
| [`video_blur_256x256.json`](video_blur_256x256.json) | (없음) | A2 — `line_buffer_3x3` + `box_blur_kernel`로 부드러운 블러. Row stride 정확 W=256. |
| [`video_cv_demo_256x256.json`](video_cv_demo_256x256.json) | `T`(4-bit) 외부 핀 + 4 Button(INIT/THR/BLUR/**SOBEL**) + RST | **그레이스케일 통합 데모 (Stage A 완성)** — 단일 Video + RAM 워킹 버퍼 + 버튼 트리거 원샷 스캔. 4비트 grayscale, A1 임계 + A2 블러 + A3 Sobel 엣지 모두 동작. RgbLed로 현재 mode 시각 표시. plan.md §7-ter 참조. |
| [`video_cv_demo_color_256x256.json`](video_cv_demo_color_256x256.json) | `T`(8-bit) 외부 핀 + 4 Button(INIT/THR/BLUR/GRAY) + RST | **컬러 통합 데모 (Stage B per-channel)** — 24비트 RGB888, INIT=원본 통과, **THR=R/G/B 각 채널 임계처리** (8색 컬러 이진화 효과), **BLUR=R/G/B 각 채널 3×3 박스 블러** (24비트 line_buffer 한 개 → tap별 채널 분리), GRAY=정식 luminance(0.299R+0.587G+0.114B). |
| [`classifier_8x8_demo.json`](classifier_8x8_demo.json) | Clock + Button(RST/RUN) | **Stage C 데모** — 4-class 8×8 분류기 wrapper. RUN 누르면 64틱 후 HexDigit이 클래스 숫자(0/1/2/3) 표시. 0=원, 1=네모, 2=세모, 3=X. img_rom 우클릭 → Load Image로 임의 8×8 이미지 입력. |

> **추가 회로**: `video_display.json` — A0의 작은 크기 버전(원시 검증용, 데모는 256×256 사용).

### Stage C 템플릿 패턴 (4-class)
각 8×8, 4비트 grayscale, `0=검정`, `15=흰색`. 패턴은 [`classifier_8x8.json`](classifier_8x8.json)의 ROM `contents`에 embed.
```
Class 0 (원)        Class 1 (네모)      Class 2 (세모)      Class 3 (X)
. . F F F F . .    F F F F F F F F    . . . . . . . .    F . . . . . . F
. F F F F F F .    F . . . . . . F    . . . F F . . .    . F . . . . F .
F F . . . . F F    F . . . . . . F    . . F F F F . .    . . F . . F . .
F F . . . . F F    F . . . . . . F    . . F F F F . .    . . . F F . . .
F F . . . . F F    F . . . . . . F    . F F F F F F .    . . . F F . . .
F F . . . . F F    F . . . . . . F    . F F F F F F .    . . F . . F . .
. F F F F F F .    F . . . . . . F    F F F F F F F F    . F . . . . F .
. . F F F F . .    F F F F F F F F    . . . . . . . .    F . . . . . . F
```

## 도구 (회로 외)

| 파일 | 역할 |
|---|---|
| [`img2mem.py`](img2mem.py) | PNG/JPG → Logisim `v2.0 raw` `.mem` 변환. `--color gray`(4비트 양자화, 기본) 또는 `--color rgb888`(24비트 RGB 패킹). ROM의 Load Image용. |
| [`test_img2mem.py`](test_img2mem.py) | `img2mem.py`의 순수 함수(quantize, pixels_to_mem, pixels_to_mem_rgb) 단위 테스트. PIL 없이 동작. 6 케이스. |
| [`hough_ref.py`](hough_ref.py) | **Stage D** — Hough rho 데이터패스 numpy 오라클(기대 rho_idx) + PLA 삼각 LUT 테이블 생성 + `rho_datapath.json` 생성. `--R/--theta/--k`로 스펙, `--debug`로 중간단계 핀 노출. 기대값 SSOT. |

---

## 빠른 사용법

```bash
# (logisim/circ-gen에서)

# 데모 회로 빌드 (출력 .circ 이름은 JSON 이름과 일치시키는 게 컨벤션)
java -cp "build/classes;vendor/logisim-evolution/build/libs/logisim-evolution-4.2.0dev-all.jar;vendor/jars/gson-2.10.1.jar" \
     circgen.Main examples/cv/video_cv_demo_256x256.json build/video_cv_demo_256x256.circ
# 컬러 데모도 동일 명령
java ... circgen.Main examples/cv/video_cv_demo_color_256x256.json build/video_cv_demo_color_256x256.circ

# 이미지를 .mem으로 변환 — grayscale (4비트, 기본)
python examples/cv/img2mem.py my_photo.png build/my_photo.mem --width 256 --height 256
# 컬러 — 24비트 RGB888
python examples/cv/img2mem.py my_photo.png build/my_photo_color.mem --width 256 --height 256 --color rgb888
```

Logisim에서 `build/video_cv_demo_256x256.circ` 열고 → ROM 우클릭 → Load Image → `my_photo.mem` 선택 → Simulate → Tick Enabled (오토틱 ON).

**시연 흐름**:
1. `RST` 버튼 1회 (Counter UNKNOWN 초기화)
2. `INIT` 버튼 누름 → 0.3초간 원본 픽셀이 채워지며 그려짐 → 동결
3. `THR` 또는 `BLUR` 버튼 → 그 위에 변환이 그려짐 → 동결 (변환 누적됨)
4. `T` 핀 우클릭으로 임계값(0~15) 조정
5. RgbLed가 현재 mode 색상으로 표시 (THR=red, BLUR=green, spare=yellow, 버튼 누름 동안 파란 플래시)
6. 다른 이미지 보고 싶으면: ROM에 새 `.mem` Load → `INIT` 누름 → 새 이미지로 RAM 덮어쓰기
