# PLAN — 컴퓨터비전 텀프 (circ-gen으로 만드는 손글씨 숫자 인식)

> circ-gen(JSON을 Logisim `.circ` 회로로 컴파일하는 도구)으로 만드는 **"게이트가 손글씨를 읽는" 신경망 회로.**
> 사용자가 쓴 숫자 사진 한 장(0~9)을 Python이 16×16로 정규화해 ROM에 적재 → 게이트가 스캔·곱셈누산·argmax로 판별.
> 이 PLAN은 **CV 전용** — 레포 안 `cv/` 하위 폴더, DL과 같은 브랜치 공유. DL 텀프(CPU)는 레포 루트 `PLAN.md`.
> ⚠️ CV 작업은 반드시 **`logisim/cv/` 폴더에서 연 세션**으로 — 그래야 훅이 이 PLAN을 읽고 DL과 안 부딪힘.
> ⚠️ 커밋 시 **자기 경로만 `git add`** (`cv/` + 자기 CV 파일 / `git add -A` 금지) — 공유 작업트리라 DL 파일 휩쓸림 방지.

## 확정 방향 (S0 인식 스파이크 검증완료 → 주제 전환: 스테레오 폐기, 숫자인식)
- CV 헤로 = **순수 논리게이트 손글씨 숫자 인식(0~9)**: 사용자가 쓴 숫자 사진 → (회로 밖)Python이 MNIST식 **16×16 정규화** → ROM 적재 → 게이트 신경망이 스캔·곱셈누산(MAC)·argmax로 숫자 판별. 판별은 그 신경망 없이는 안 나옴 = **가짜 불가.**
- 입력은 **사용자 임의 사진(하드코딩 X)**: Python이 사진 → 16×16 → **(a) Logisim ROM에 Load(핫) 또는 (b) circ-gen으로 ROM 베이크해 `.circ` 재생성(콜드, 확실)**. 다른 사진으로 반복. 단일 숫자만(두 자리=분할은 스코프 제외).
- 경계: 전처리(흑백·이진화·크롭·중심정렬·축소)= '카메라 정규화'(MNIST도 함). **'어떤 숫자냐' 판별 = 회로.** 전처리에 숫자별 꼼수 없음 → 임팩트 떳떳.
- 재사용: 기존 인식기의 검증 하네스 패턴 그대로 — 오프라인 Python(데이터+정답) → 회로 생성기(`gen_circuit.py`식) → `SimulateMain` 헤드리스 == numpy 오라클 → `--demo` GUI. **새 circ-gen 부품 0개**(곱셈기·가산기·비교기·ROM·Counter·Register·Video 전부 카탈로그).
- 시연 = Logisim GUI 화면녹화/라이브 (Video 헤드리스 렌더 불가).

## 수치 (S0=인식 검증완료 / 회로 구성은 S1 확정)
- 입력: 단일 숫자 사진 → **16×16 흑백**(유력; S1서 정확도로 28×28과 확정). 폰 원본은 Python 정규화 후 ROM 베이크. 라이브입력 불가.
- 망(유력): **소형 MLP 256→32→10**(은닉 1층), 정수 양자화. 폴백=선형 256→10. 입력 8비트 vs 1비트(이진)도 S1서 비용/정확도로 확정.
- 정확도 목표: MNIST 테스트셋 **선형 ~90% / MLP ~95%+**. 회로 출력 == numpy 망 **비트일치.**
- 화면: Video로 입력 16×16 ×N배 + **HexDigit에 결과 숫자** + DONE LED.
- 비용(추정): 인식 1회 = 픽셀스캔×가중치 MAC 순차 → **선형 ~2.5k틱 / MLP ~8.5k틱**(망 크기 비례; 사용자 "복잡하게 돌아감" 충족). 정확 틱·게이트 = S1 추정 + S2 실측.
- 미검증(❌): **ROM 런타임 Load(=핫 굽기) 가능여부 → S2 실측**(안 되면 (b) `.circ` 재생성 폴백=확실, 토픽 리스크 아님); 틱→실제초 → S2; 실사 0~9 품질 → S6.

## 최종 시연 시나리오
화면 = Logisim 회로창(입력 16×16 패널 + HexDigit + 버튼). 발표=화면녹화(배속) 또는 라이브.
1. (준비) 종이/화면에 숫자 하나 써서 폰 촬영 → Python 도구가 16×16 정규화 → **ROM 이미지 파일** 생성.
2. Logisim에서 ROM 우클릭 → **Load**로 적재(또는 재생성된 `.circ` 열기) → 입력 패널에 그 숫자.
3. **RST** → 누산기·카운터 0.
4. **RUN**(클럭) → 게이트가 픽셀 스캔하며 MAC, **점수 누산기가 차오르는 게 보임** → 수천 틱 후 **DONE** 점등 + **HexDigit에 인식한 숫자.**
5. (증명) 이 출력 == numpy 망 예측(헤드리스 비트일치), 정확도 == 테스트셋.
6. 다른 사진 파일 적재 → 3~5 반복 = **임의 사진, 하드코딩 아님.**
7. 메시지: 숫자 판별은 이 신경망 회로 없이는 안 나옴 → **가짜 불가.**

## 단계 (각 단계 끝 = 검증)
- (S0) 인식 타당성 스파이크: 실사 숫자 사진 → Python 전처리 → MNIST 신경망 인식(회로 0). 검증=실사 정확 판별 | status: done — 실사 "3"(글로시 화면·얇은 획·반사) → 정규화 → MLP(테스트셋 97.85%)가 **3, conf 1.00**. 전처리 버그(사진 테두리 혼입→`1`오인) `clear_border`로 수정. 결론: 인식 *가능*, 회로 쪽 0검증. 산출물=인라인 스파이크(결과 기록); `_spike/`(MNIST·모델 ~11MB) 커밋 안 함, 재현 스크립트는 S1서 정리.
- (S1) 오프라인 데이터+정답+아키텍처 확정: MNIST → 16×16 전처리 → 후보 망 양자화 학습, 정확도 + 게이트/틱 추정으로 **구성 확정**, numpy 오라클 저장. 사용자 사진→ROM파일 변환 도구도. 검증=확정 구성 정확도 임계 assert & 비용 한도 내 | status: done — **선형·이진 확정**: MNIST **90.49%**(int8=float손실0), accW=13, ~256틱, 곱셈기0. 전처리 얇은획→이진화 취약(faint ink) 발견→solid mask+두께로 수정, 실사 "3" 복원 OK. 산출물 digit_train.py·digit_model.npz·digit_data.json(가중치+oracle). 사진→.mem 변환툴은 S6으로 이동.
- (S2) 입출력 백본 + 굽기 경로 확정: 이미지 ROM→스캔→Video 표시(처리 0). **ROM 런타임 Load 실측, 안 되면 circ-gen `.circ` 재생성 폴백 확정** + 해상도/속도(틱→초) 실측 | status: done — 사용자 GUI 실측 통과: ROM→16×16 Video 표시 OK, **Load Image(.mem v2.0 raw)로 3/7/0 교체 표시 OK(=굽기 확정)**, 속도 쓸만. 이미지ROM은 top-level(Load 쉬움). 산출물 s2_video.json/.circ·img_3/7/0.mem + 골격 digit_skeleton. (인식-스케일 속도=수천틱은 datapath 생기면 재측정)
- (S3) 인식 코어(한 장): 스캔하며 가중치 MAC → 클래스 점수 → argmax = 숫자. 헤드리스 테스트(표본 == numpy 예측, 비트일치) | status: done — digit_core(이미지ROM"IMG"+10 scorer+10 argmax, 곱셈기0, 111부품) 생성. **헤드리스 DigitTest PASS — 30케이스 전부 score0~9·digit == numpy oracle 비트일치.** 산출물 gen_digit.py·DigitTest.java·digit_core.json/.circ. 인식 256틱 확정.
- (S4) 테스트셋 검증: 표본 N장 회로 통과 → 정확도 == numpy 망 일치 | pending [실패 테스트 먼저]
- (S5) GUI 데모(`--demo`): 사진 ROM 적재 → RST → RUN, 누산기 차오르고 → DONE + HexDigit 결과. 다른 사진 반복. 시각 검증(사용자) | status: done — **GUI 실측 통과**: Load(IMG)→RST→원샷 256클럭 동결→HexDigit 숫자 정확(3·0·7 확인), 동결 OK. 산출물 digit_demo.json/.circ(123부품) + img_{0,2,3,5,7}_bin.mem. 코어 회귀 PASS 유지. (compute는 헤드리스 == numpy 정확검증)
- (S5c) START 버튼 분리: RST=클리어/대기, START=클리어+스캔(매 누름 깨끗). | status: done — GUI 확인 OK: RST=대기, START=클리어+스캔, 재누름 깨끗.
- (S5d) 대기 표시 개선: reset 후 bias-argmax("5") 오해 → DONE 완료래치(스캔 완료 때만 점등) + 대기 시 HexDigit "F"(결과없음; 스캔 중 라이브 변화 유지) | status: done — GUI 확인 OK(사용자 "굿"). (empty)→첫잉크부터 라이브 argmax→완료시 최종; 대기/스캔전 깜깜(bias-5 안 보임). 7세그+디코더ROM, doneff·잉크래치 seenff. 역동성은 Tick Freq로 조절(실측: 0=7번·8=10번 변화). 코어 불변·회귀 PASS. digit_demo 133부품.
- (S6) 사용자 사진 폴리시: 0~9 실사 전처리 검증 + 촬영 가이드 + 데모 사진 큐레이션 + **사진→.mem 변환툴**(해상도독립 두께정규화, solid mask, S1서 이관) | pending
- (S7) 문서: 설계문서 + examples README + 루트 README "컴퓨터비전을 회로로(숫자인식)" 섹션 | status: done — 루트 README CV 섹션(사용자 승인) + recognizer-design.md as-built 정합(곱셈기0·라이브argmax·90.5%·cv링크) + cv/README·.gitignore. 데모 스크린샷(🖼)만 사용자 GUI 캡처 TODO.

## 메모
- 검증 척추 = 회로 출력 == numpy 양자화 망(비트일치) + 테스트셋 정확도. 사람이 보기 맞나(데모)는 별개, 보장은 == numpy.
- 폰 원본(수천 픽셀)은 회로 밖 Python이 16×16 정규화(흑백·이진화·크롭·중심정렬·`clear_border`). S0서 실사 검증.
- circ-gen 레포 공유(`../circ-gen`), 그대로 사용(수정 0). 새 부품 0개 유지.
- 두 자리(분할)·라이브 카메라입력은 스코프 제외.
- 이전 스테레오 산출물(`feasibility_spike.py`·`stereo_data.py`·`spike_out/`·`data/`) + 탐색 잡파일(PNG/JPG)은 주제전환으로 데드 → **제거 완료**(제출 레포 정리).
- 브랜치명 `design/s1-docs`는 스테레오 시절 잔재 — 신경 쓰면 새 브랜치로(사용자 결정).
