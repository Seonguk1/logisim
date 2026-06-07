# 게이트로 만든 만화 이미지 변환

순수 논리 게이트(Logisim Evolution)로 컬러 사진을 **만화풍**으로 바꾼다. GPU·ISP가 하는 영상 필터(블러·색
양자화·외곽선)를 CPU도 소프트웨어도 없이 게이트가 직접 픽셀을 훑으며 수행한다. 회로는 [circ-gen](../../circ-gen)으로
JSON에서 `.circ`로 합성한다. (손글씨 인식기 [`../`](../README.md)의 자매 데모 — 추론 대신 영상처리.)

> 검증 척추: **회로 출력 == numpy 레퍼런스 (헤드리스, 비트일치).** 손글씨 인식기와 같은 방식.

## 한눈에
- **입력**: 256×256 컬러 사진(24비트 RGB). `IMG` ROM에 `image.mem`을 `Load Image`로 적재.
- **필터(버튼)**: **RST**(원본 복귀)·**BLUR**(3×3 박스블러)·**POST**(색 양자화)·**EDGE**(형태학적 그라디언트
  외곽선). 버튼마다 현재 화면 위에 **누적** — `RST→BLUR→POST→EDGE` = 카툰.
- **조절**: EDGE 문턱값을 **슬라이더**로 (외곽선 굵기). EDGE는 비파괴라 문턱만 바꿔 다시 눌러도 된다.
- **검증**: 4개 필터 모드가 numpy 레퍼런스와 **비트일치**(ConvTest·FbTest·GuiTest 헤드리스).

## 데모 — `conv_demo.circ`
Logisim Evolution에서 열고 (`Simulate → Auto-Tick` 켠 채):
1. **`IMG` 라벨 ROM 우클릭 → Load Image →** `image.mem`.
2. **RST** → 원본 컬러 표시.
3. **BLUR → POST → EDGE** 차례로 누르면 → 카툰 완성. (EDGE 슬라이더로 외곽선 굵기 조절.)

> 한 스캔 ≈ 59만 클럭(256²×9). `Simulate → Tick Frequency`를 높이면 빨리 그려진다.

## 동작 원리
- 픽셀마다 3×3 이웃을 **랜덤액세스 주소생성**으로 읽는다(라인버퍼 회피). 패킹된 RGB는 더하면 채널 캐리가
  번지므로 **R/G/B로 쪼개** 채널별로 처리.
- Video는 되읽기가 안 돼, 현재 이미지를 **RAM 2개에 핑퐁**(read=현재 버퍼 / write=반대 버퍼 / 스캔 끝에 swap)으로
  보관해 효과를 누적한다. EDGE만 버퍼를 안 건드리고 화면만 갱신(비파괴 → 문턱값 재적용 가능).
- BLUR=채널 평균(÷9), POST=상위 3비트 마스크+복제, EDGE=녹색 3×3 `(max−min) > 문턱` → 검은 선을 포스터 색
  위에 오버레이. **곱셈기 없음**(나눗셈·비트연산·min/max만). 전부 표준 부품(슬라이더만 circ-gen에 바인딩 추가).

## 파일
| 파일 | 역할 |
|---|---|
| `gen_conv.py` | conv 코어 생성 → `conv_core.json` (ConvTest용) |
| `gen_conv_demo.py` | 프레임버퍼 누적 데모 생성 → `conv_demo.json`(GUI) / `headless`→`conv_fb.json` / `guictrl`→`conv_gui.json` |
| `ConvTest`·`FbTest`·`GuiTest.java` | 헤드리스 검증(회로 == numpy): 필터 4모드 / 누적·EDGE 비파괴 / 버튼 경로. circgen 패키지 |
| `conv_demo.circ` | GUI 데모(256, RST/BLUR/POST/EDGE 버튼 + 슬라이더 + Video) |
| `image.mem` | 데모 입력(256² 컬러) |

## 재현
JSON이 커밋돼 있어 재생성 없이 검증·데모가 된다.
```bash
cd cv/cartoon
# (선택) JSON 재생성:
PYTHONUTF8=1 python gen_conv.py                  # → conv_core.json
PYTHONUTF8=1 python gen_conv_demo.py 8 headless  # → conv_fb.json
PYTHONUTF8=1 python gen_conv_demo.py 8 guictrl   # → conv_gui.json
PYTHONUTF8=1 python gen_conv_demo.py             # → conv_demo.json (256, GUI)
cd ../../circ-gen
javac -cp "build/classes;vendor/jars/*" -d build/classes ../cv/cartoon/ConvTest.java ../cv/cartoon/FbTest.java ../cv/cartoon/GuiTest.java   # 최초 1회
java -cp "build/classes;vendor/jars/*" circgen.ConvTest   # → PASS (필터 == numpy)
java -cp "build/classes;vendor/jars/*" circgen.FbTest     # → PASS (누적·비파괴 == numpy)
java -cp "build/classes;vendor/jars/*" circgen.GuiTest    # → PASS (버튼 경로 == numpy)
java -cp "build/classes;vendor/jars/*" circgen.Main ../cv/cartoon/conv_demo.json ../cv/cartoon/conv_demo.circ
```
(Unix는 클래스패스 구분자 `;`를 `:`로.)

진행 로그는 [`../PLAN.md`](../PLAN.md)의 "카툰 데모/파이프라인" 섹션.
