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
| [`rgb_to_gray_kernel.json`](rgb_to_gray_kernel.json) | `pix`(24) → `out`(24) | RGB888 → grayscale (MVP G-only 근사: G 채널을 R/G/B에 복제 → `0xGGGGGG`). Splitter 2개로 끝. 정식 luminance 가중합은 Stage B. | [RgbToGrayKernelTest](../../src/main/java/circgen/RgbToGrayKernelTest.java) 8/8 |

### 시연 컨트롤 (버튼 트리거 원샷 스캔)
| 파일 | I/O | 역할 | 테스트 |
|---|---|---|---|
| [`scan_controller.json`](scan_controller.json) | `any_btn` + `carry` → `in_scan`(1) | SRFlipFlop 1개 — 버튼 누름으로 set, Counter.Carry로 reset. 1회 풀스캔 (65536틱) 자동 종료. | [ScanControllerTest](../../src/main/java/circgen/ScanControllerTest.java) 5단계 |
| [`mode_select.json`](mode_select.json) | `btn0..btn3`(4) + `in_scan` → `mode`(2) + `any_btn`(1) | PriorityEncoder로 버튼 → 인덱스 인코딩 + any_btn 검출. Register는 `En=any_btn AND NOT in_scan`으로 스캔 중 잠금. | [ModeSelectTest](../../src/main/java/circgen/ModeSelectTest.java) 5단계 |

설계 배경(왜 SRFlipFlop 1개 / PriorityEncoder 하나로 끝났는가)은 [`../../docs/cv-hardware-plan.md`](../../docs/cv-hardware-plan.md) §7-ter.

## 256×256 파이프라인 (시각 검증용)

위 커널을 `ROM → Counter 스캔 → Video` 골격에 끼운 풀 파이프라인. 외부 핀으로 라이브 조작.

| 파일 | 외부 핀 | 설명 |
|---|---|---|
| [`video_display_256x256.json`](video_display_256x256.json) | (없음) | A0 — 원본 이미지를 Video에 그대로. `.mem` Load Image로 임의 이미지 입력. |
| [`video_threshold_256x256.json`](video_threshold_256x256.json) | `T`(4-bit) | A1 — `threshold_kernel` 적용. T 우클릭 다이얼로 실루엣 변화. |
| [`video_blur_256x256.json`](video_blur_256x256.json) | (없음) | A2 — `line_buffer_3x3` + `box_blur_kernel`로 부드러운 블러. Row stride 정확 W=256. |
| [`video_cv_demo_256x256.json`](video_cv_demo_256x256.json) | `T`(4-bit) 외부 핀 + 4 Button(INIT/THR/BLUR/SPARE) + RST | **그레이스케일 통합 데모** — 단일 Video + RAM 워킹 버퍼 + 버튼 트리거 원샷 스캔. 4비트 grayscale, THR/BLUR 풀 동작. RgbLed로 현재 mode 시각 표시. plan.md §7-ter 참조. |
| [`video_cv_demo_color_256x256.json`](video_cv_demo_color_256x256.json) | 4 Button(INIT/THR/BLUR/GRAY) + RST | **컬러 통합 데모** — 24비트 RGB888, 같은 원샷 스캔 아키텍처. INIT=원본 컬러 통과, GRAY=RGB→grayscale (G-only MVP), THR/BLUR은 임시 INIT 동작(Stage B에서 per-channel 정식화). |

> **추가 회로**: `video_display.json` — A0의 작은 크기 버전(원시 검증용, 데모는 256×256 사용).

## 도구 (회로 외)

| 파일 | 역할 |
|---|---|
| [`img2mem.py`](img2mem.py) | PNG/JPG → Logisim `v2.0 raw` `.mem` 변환. `--color gray`(4비트 양자화, 기본) 또는 `--color rgb888`(24비트 RGB 패킹). ROM의 Load Image용. |
| [`test_img2mem.py`](test_img2mem.py) | `img2mem.py`의 순수 함수(quantize, pixels_to_mem, pixels_to_mem_rgb) 단위 테스트. PIL 없이 동작. 6 케이스. |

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
