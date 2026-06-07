# 게이트로 만든 손글씨 숫자 인식기

순수 논리 게이트(Logisim Evolution)로 손글씨 숫자 **0~9**를 인식한다. 학습은 오프라인(Python),
**추론은 게이트 회로만으로** — NPU처럼 "학습된 가중치를 회로에 배포". 회로는 [circ-gen](../circ-gen)으로
JSON에서 `.circ`로 합성하며 **새 부품 0개**(전부 표준 부품: ROM·Adder·Comparator·Mux·Counter·Register·7세그).

> 검증 척추: **회로 출력 == numpy 양자화 모델 (헤드리스, 비트일치).** 결과가 이 회로 없이는 안 나옴 = 가짜 불가.

> 같은 `cv/` 폴더에 **만화 이미지 변환**(컬러 영상 필터 — 같은 circ-gen·검증 방식) 자매 데모도 있다 → [`cartoon/`](cartoon/).

## 한눈에
- **입력**: 16×16 **이진** 숫자 이미지. (폰 사진을 Python이 정규화 → ROM에 `Load Image`로 굽기)
- **회로**: `scan` 카운터가 픽셀을 한 클럭에 하나씩 훑으며, 클래스별로 `(픽셀 ? 가중치 : 0)`을 누산
  → 256클럭 뒤 `score = 누산 + bias` → argmax → 숫자. **곱셈기 0개** (이진 입력이라 Mux 게이팅으로 충분).
- **정확도**: MNIST 테스트셋 **90.5%** (int8 양자화, float과 동일). 누산 16비트.
- **속도**: 인식 1회 ≈ **256클럭** (10클래스 병렬 누산).

## 데모 — `digit_demo.circ`
Logisim Evolution에서 열고 (`Simulate → Auto-Tick` 켠 채):
1. main의 **`IMG` 라벨 ROM 우클릭 → Load Image →** `img_3_bin.mem` (등 0~9 중 하나).
2. **RST** → 다 비우고 대기 (디스플레이 깜깜).
3. **START** → 인식 시작:
   - 빈 윗줄 스캔 중 → **깜깜**
   - 첫 잉크(획)부터 → 디스플레이가 **실시간 추측**으로 흔들림 (`어 5? 2? 7? …`)
   - 끝 → **DONE 점등 + 최종 숫자**
4. 다른 이미지 Load → START 반복.

**팁**: `Simulate → Tick Frequency`를 **8~32 Hz**로 낮추면 추측 과정이 눈에 보인다.
역동적인 샘플: `img_6`·`img_8`(추측이 10번 바뀜). `img_3`·`img_7`은 얌전.

> 디스플레이는 **실제로 회로가 계산한 현재 1등**만 보여준다(가짜 애니메이션 아님). 대기 땐 7세그를 다 꺼 빈 화면.

## 동작 원리
```
사진 ─[Python 전처리]→ 16×16 이진 ─[IMG ROM]─┐
                                  scan(0..255)─┤→ 픽셀 x
        [WROM0..9 = int8 가중치]──────────────┘
   클래스별:  x ? W[c] : 0  ──(Mux)──▶ 누산(Adder+Register) ──+bias──▶ score[c]
   score0..9 ──(Comparator+Mux 선형 최대)──▶ argmax = 숫자(0~9) ──▶ 7세그
```
- **이진 입력**이 핵심: 곱셈 대신 `x`로 가중치를 게이팅(Mux)해 더하기만 → 곱셈기 0.
- 가중치는 클래스별 ROM(`WROM0..9`, 8비트 부호확장). 입력 이미지는 `IMG` ROM(1비트/픽셀, 런타임 Load).
- argmax는 비교기-먹스 선형 누적(동점은 낮은 인덱스 = numpy argmax와 동일).
- 데모의 표시 로직: 첫 잉크 전엔 깜깜(초기 bias 추측 숨김), 첫 잉크부터 라이브 argmax, 완료(DONE) 때 최종 고정.

## 파일
| 파일 | 역할 |
|---|---|
| `digit_train.py` | MNIST → 16×16 이진 → 선형 분류기 학습 → int8 양자화 → `digit_model.npz` + `digit_data.json`(가중치+검증 oracle) |
| `gen_digit.py` | `digit_data.json` → `digit_core.json`(핀 코어, 테스트용) / `--demo`→`digit_demo.json`(GUI) |
| `DigitTest.java` | 헤드리스 검증: 회로 == numpy oracle (비트일치). circgen 패키지, circ-gen에 컴파일 |
| `digit_core.json/.circ` | 인식 코어 (clk/rst·score/digit 핀) |
| `digit_demo.json/.circ` | GUI 데모 (RST/START 버튼·7세그·Video·DONE LED) |
| `img_0~9_bin.mem` | 데모용 이진 숫자 이미지 (Load Image용, v2.0 raw) |
| `_spike/` | MNIST 캐시 (gitignore, 커밋 안 함) |

## 재현
`digit_data.json`이 커밋돼 있어 **재학습 없이** 생성·검증·데모가 된다. (재학습만 MNIST 필요 → `_spike/`)
```bash
cd cv
# (선택) 재학습:           PYTHONUTF8=1 python digit_train.py
PYTHONUTF8=1 python gen_digit.py            # → digit_core.json
PYTHONUTF8=1 python gen_digit.py --demo     # → digit_demo.json
cd ../circ-gen
javac -cp "build/classes;vendor/jars/*" -d build/classes ../cv/DigitTest.java   # 최초 1회
java  -cp "build/classes;vendor/jars/*" circgen.DigitTest                         # → PASS (회로==oracle)
java  -cp "build/classes;vendor/jars/*" circgen.Main ../cv/digit_demo.json ../cv/digit_demo.circ
```
(Unix는 클래스패스 구분자 `;`를 `:`로.)

## 검증
`DigitTest`가 oracle(`digit_data.json`) 표본을 `IMG` ROM에 주입하고 256클럭 돌려, **클래스 점수 10개 + argmax가
numpy 양자화 모델과 비트일치**함을 확인한다 → 게이트가 인식 계산을 *실제로* 수행함을 증명. (정확도 90.5%는
numpy로 측정; 회로가 그 모델을 비트일치로 재현.)

## 전처리 (회로 밖 Python)
폰 사진 → 흑백 → 적응형 임계(`threshold_local`) → 가장자리 잡티 제거(`clear_border`) → 굵은 윤곽(solid mask)
→ 크롭·중심정렬 → 16×16 → 이진화. '어떤 숫자냐' 판별은 회로가 하고, 전처리는 카메라 정규화 역할.
실사 "3" 한 장으로 검증함.

## 한계 / 범위
- **단일 숫자**만 (두 자리=분할은 스코프 외).
- 실사 사진 강건성은 전처리 품질에 의존(얇은 획 → 두께 정규화 필요). 사진→.mem 자동 변환툴은 미완.
- 선형·이진 = 90.5%. 더 높이려면 MLP 가능하나 곱셈기·2패스 필요(트레이드오프).
- 루트 README의 "CV를 회로로" 섹션은 DL과 공유 파일이라 여기서 안 건드림.

상세 진행 로그는 [`PLAN.md`](PLAN.md).
