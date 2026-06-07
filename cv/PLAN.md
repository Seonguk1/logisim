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

## 카툰 데모 (게이트 영상처리 — OpenCV로 파이프라인 검증 완료, 가능연산만 단계별 빌드)
- (C1) ROM→컬러 Video 표시: 이미지 .mem를 IMG ROM 적재 → 스캔 → 256×256 888RGB Video 래스터(처리 0). 검증=오토틱+Load+RST→원본 표시 | status: done — 사용자 GUI 검증 완료(오토틱+Load만→안그려짐, RST→1회 그리고 멈춤=원샷 래치, 256 픽셀화 완화, 65536틱 쓸만). 산출 display.json/.circ + image.mem(256² 컬러). (최종 res는 conv 단계가 결정)

- (C2) conv 한 개 검증: **컬러** 3×3 box blur (R/G/B 채널 독립 평균, 랜덤액세스). 헤드리스 == numpy 먼저 → 버튼+Video 데모 | status: done — **사용자 GUI 검증 완료**(RST=원본 컬러/BLUR=컬러블러, 2×2 패널). 입력=기존 원본 컬러 image.mem(256²). 헤드리스 PASS(N=8 color box&identity 64/64 == numpy). conv_demo.circ(256, 74부품, ~59만틱/스캔). circ-gen BitSelector는 width 필수. core_components(naddr 출력/neighbor 외부구동)으로 헤드리스·데모 공유.

## 카툰 파이프라인 — 누적 버튼 (순서: _spike/cartoon_steps = input→blur→posterize→edge→cartoon)
- (C3) **프레임버퍼(누적) 토대 + BLUR 누적화**: Video는 read 불가 → 현재이미지 RAM 보관. 이웃연산(블러/엣지) in-place 불가 → **RAM 2개 핑퐁**(read=현재버퍼, write=반대버퍼, odone에 swap). RST=IMG ROM→FB 적재(원본 복귀), BLUR=현재 FB 읽어 블러→반대 FB+Video. 검증=헤드리스로 원본/블러/블러²(누적) == numpy → GUI(BLUR 두 번=더 블러) | status: blocked (사용자 GUI 검증 대기) — **헤드리스 PASS**: FbTest 원본/블러/블러²(누적) 64/64 == numpy. RAM=A/Din/Dout/W/Clk, asyncread=true(조합읽기). 핑퐁 cur은 odone **상승에지 1틱 지연** 토글(마지막 write가 올바른 버퍼 든 뒤 swap). core imgrom 분리. **데모 빌드**: conv_demo.circ(256, 89부품) RST/BLUR 누적, FB RAM 2개 우측 자동배치. 대기=GUI(RST→원본, BLUR 반복=점점 블러).
- (C4) POSTERIZE 버튼 (색 양자화, 점단위 — base에 채널별 상위3비트 마스크+복제 `(c&0xE0)|((c&0xE0)>>3)`). 누적. | status: done — **사용자 GUI 검증 완료**(RST 원본/BLUR 블러/POST 색양자화, 누적). posterize=채널별 상위3비트 마스크+복제, post select는 X안전 AND/OR. **버그 원인=PANEL_LAYOUT 배치겹침**: 격자힌트 버튼이 자동배치 상수와 같은 좌표→출력포트 단락→드라이버충돌(E)→제어 멈춤. circ-gen 빌드는 물리겹침 미검출(논리넷만). 수정=**layout 힌트 제거(전부 자동배치)**. 배치 그룹핑은 사용자가 "신경쓰지 말라" → 자동배치 유지. 헤드리스 3종(ConvTest/FbTest/GuiTest) == numpy. with_post 플래그로 C3 재현가능. 산출 conv_demo.circ(256)·conv_demo64.circ(64). (postmux→AND/OR는 작동+X안전이라 유지.)
- (C5) EDGE 버튼 (윤곽선; adaptiveThreshold 재사용 — 중앙픽셀이 주변평균=박스블러보다 C만큼 어두우면 검은선, 아니면 유지. 녹색채널 프록시). 누적. | status: done — **사용자 GUI 검증 완료**(RST→BLUR→POST→EDGE=카툰, 임팩트 좋음). 헤드리스: ConvTest 4모드+FbTest/GuiTest 전체 파이프라인 64/64 == numpy. core: edge입력·kgate=blur|edge(박스커널)·중앙 k=4 래치(cen24)·mean_g(opixG) vs center_g+C 비교·X안전 AND/OR. GUI 4버튼(latch R=나머지3 OR). conv_demo.circ(256)·conv_demo64.circ(64,126부품). 후속: 사용자가 EDGE 문턱값 너무 민감(외곽선 과다) → **DipSwitch로 사용자 조정가능화** (C5b).
- (C5b) EDGE: **비파괴(Video만 쓰기)** + **문턱값 Slider 조정**. (A안: EDGE는 FB·핑퐁 안 건드리고 Video에만 → 문턱값 바꿔 EDGE 다시 누르면 포스터화 base에 재적용, RST불요.) | status: done — **헤드리스 PASS, 사용자 GUI 시각검증 대기**. (1) **circ-gen Slider 지원**(예외 합의): FactoryRegistry에 ExtraIoLibrary+`bind("Slider")`, PortSpec에 Slider(Out=0) — 3파일 ~6줄. 스모크검증: lib `#Input/Output-Extra`로 emit·출력 tunnel·`width` attr(이름 "width", 1~8bit, 기본8) 반영 확인. (2) **thrC 외부화**: core의 const cthr 제거, cgadd.B=`thrC`(16bit 외부넷). 헤드리스 3종 io에 thrC핀(16) 추가, GUI는 Slider(8bit 0~255)+`EDGE_BASE`(=16) Adder→thrC. (3) **비파괴 EDGE**: framebuffer fbaWe/fbbWe·curff.En를 `nedge`로 게이팅 → edge 스캔이면 FB write·cur swap 금지(버퍼=직전 비-edge 상태 유지), Video만 갱신. C3(with_post=F)는 게이팅 안 함. **검증**: ConvTest EDGE C=8·**C=40** 둘다 == numpy(문턱 외부주입 작동), FbTest EDGE C=8→**C=40→BLUR재차** 모두 == numpy(2nd EDGE가 postBlur에 재적용=비파괴 증명, 이후 BLUR도 postBlur 토대), GuiTest 버튼래치 PASS. 산출 conv_demo.circ(256,130부품)·conv_demo64.circ(64) 슬라이더 장착, **부품 좌표겹침 0**(이전 단락버그 회귀체크). 대기: 사용자 GUI(슬라이더로 문턱↑→EDGE 재적용, EDGE_BASE 기본16 시각 튜닝).
- (C5c) EDGE 검출 방식 교체: 중앙-vs-평균(점만 검출) → **형태학적 그라디언트**(3×3 녹색 max−min > C = 연결된 선). 사용자 GUI에서 점만 나옴 확인 → numpy로 morph/sobel 프로토타입 비교(_edge_compare.png) → 사용자 morph 선택. | status: done — **헤드리스 PASS, 사용자 GUI 시각검증 대기**. 회로: cenG/mean 비교 제거, k=0..8 nbG running min/max(MinMax 2개+keq0 init mux+Register 2개) → grad=Subtractor(max−min) → grad16 > thrC = isedge. 출력합성(edge?0:cen, 모드 mux)은 그대로. 테스트 오라클 morph로 교체(red 확인=구 회로 EDGE 41/64 fail → 구현 → green). ConvTest EDGE C=48·C=120, FbTest EDGE C=48→C=120→BLUR(비파괴), GuiTest C=48 전부 == numpy. GUI: EDGE_BASE 16→48, Slider 8→**6bit**(thrC=48+0~63=[48,111], 전 구간 변화·완전blank 아님 — _edge_range.png 실측: C=48 6.2%→111 ~0.5%). conv_demo.circ(256,136부품)·conv_demo64.circ(64) 재빌드, 겹침 0. 대기: 사용자 GUI(RST→BLUR→POST→EDGE=선 카툰, 슬라이더로 굵기조절).
- (C6) CARTOON 합성 (posterized 색 × edge 마스크 = 외곽선 입힘). | status: done — **EDGE(C5)에 흡수**. edge_result = cen24 AND ~isedge(검출시 0=검은선, 아니면 중앙색 유지) = posterized 색 위에 외곽선 오버레이 = 카툰. 별도 버튼/단계 불필요(EDGE 한 번이 합성까지).
- (C7) 루트 README 문서화: '컴퓨터비전을 회로로'를 추론(숫자인식)+영상처리(만화변환) 두 갈래로 묶고 만화 변환 섹션 추가. GUI 스크린샷은 사용자 캡처(`assets/cv_demo2.png`). | status: done — 텍스트·구조 완료(도입부 두 갈래 묶음 + `## 손글씨 숫자 인식`/`## 만화 이미지 변환` 소제목). 사용자가 이미지명 `cv_demo2.png`로 조정 + 문구 일부 정리(라이선스·중복 "가짜 불가" 덜어냄). `assets/cv_demo2.png` 준비됨 → 발행 커밋에 포함.
- (C8) cv/cartoon README: 짧은 deep-dive(필터 4개·데모 버튼 순서·헤드리스 3종·재현) + cv/README 상단 cartoon 포인터 한 줄. 루트 만화 섹션이 `cv/cartoon/`로 링크 → 그 착지점 채움. | status: done — `cv/cartoon/README.md` 작성(한눈에·데모·동작원리·파일·재현). cv/README 상단에 cartoon 포인터 블록쿼트 추가. **재현 명령 실측 검증**: 문서대로 ConvTest·FbTest·GuiTest 컴파일+실행 → 셋 다 PASS(64/64, fails=0 == numpy). "곱셈기 없음/슬라이더 바인딩만 추가"로 정직 표기(숫자의 '새 부품 0개'와 구분).
- (R1) GitHub 발행 정리(레포 전역, 세션 편의상 여기 기록): gitignore에 `cartoon/_edge_*.png` 추가 + 선별 2커밋(docs / 발행정리; 잡파일 제외) + `pipeline.circ` 재생성(=커밋본과 바이트 동일, 사실상 복원). `Dbg.java`(디버그 throwaway)·`황성욱_circuit.circ`(스크래치인 줄 알았으나 1468부품 완성 파이프라인 회로—오판 정정)는 미추적 유지하고 사용자 판단으로 flag. 스테일 브랜치 3개 삭제·push는 `git branch -D` deny 규칙 + '사용자가 push' 선택에 따라 **명령만 제공**. | status: done

## 메모
- 검증 척추 = 회로 출력 == numpy 양자화 망(비트일치) + 테스트셋 정확도. 사람이 보기 맞나(데모)는 별개, 보장은 == numpy.
- 폰 원본(수천 픽셀)은 회로 밖 Python이 16×16 정규화(흑백·이진화·크롭·중심정렬·`clear_border`). S0서 실사 검증.
- circ-gen 레포 공유(`../circ-gen`), 그대로 사용(수정 0). 새 부품 0개 유지.
- 두 자리(분할)·라이브 카메라입력은 스코프 제외.
- 이전 스테레오 산출물(`feasibility_spike.py`·`stereo_data.py`·`spike_out/`·`data/`) + 탐색 잡파일(PNG/JPG)은 주제전환으로 데드 → **제거 완료**(제출 레포 정리).
- 브랜치명 `design/s1-docs`는 스테레오 시절 잔재 — 신경 쓰면 새 브랜치로(사용자 결정).
