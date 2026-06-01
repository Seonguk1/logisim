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
- **필요 circ-gen 모듈**: ✅ 전부 추가 완료 — `Video`, `ShiftRegister`, `Multiplier`, `Absolute`, `Adder`, `SquareRoot`, `MinMax`, `BitExtender`, `Subtractor`. 카탈로그 → [netlist-schema §부품 카탈로그](netlist-schema.md#부품-카탈로그-ssot).
- **핵심 설계 과제**: 라인버퍼로 3×3 슬라이딩 윈도우 구성 (FPGA 영상처리 정석). 여기가 진짜 하드웨어 엔지니어링.
- **함정**: ① Comparator/Adder signed — 8비트 픽셀(0~255) 처리 시 폭 +1 또는 0-패딩. ② Counter UNKNOWN-init → RST 토글. ③ Tick Frequency 올리기. (CLAUDE.md Trap 참조)

### Stage B — 컬러 처리

| 목표 | 검증 기준 |
|---|---|
| RGB→그레이스케일 (가중합 0.299R+0.587G+0.114B 근사) | 변환 이미지 = 레퍼런스 일치 |
| 색 검출 / 임계 (특정 색 영역 하이라이트) | 마스크가 레퍼런스 일치 |

- **데모 산출물**: 컬러 입력 → 채널 분리 / 흑백 변환 / 색검출 결과를 RGB Video로.
- **필요 circ-gen 모듈**: ✅ 전부 보유 — Video 컬러모드(24비트 RGB), `Splitter`, `Multiplier`, `Comparator`. 추가 필요 0개.
- A의 파이프라인 재사용 — 데이터 폭과 컬러모드만 확장.

### Stage C — 초소형 이미지 분류기

| 목표 | 검증 기준 |
|---|---|
| N개 템플릿 중 최고 유사도 클래스 선택 | 테스트 이미지셋에 대해 회로 분류 = 레퍼런스 분류 100% 일치 |
| 결과를 7-세그먼트에 표시 | 화면에 정답 클래스 숫자 |

- **유사도**: 이진 이미지면 XNOR+popcount(일치 픽셀 수), 그레이스케일이면 SAD(절댓값 차 합).
- **argmax**: `PriorityEncoder` 또는 `MinMax` 트리.
- **필요 circ-gen 모듈**: ✅ 전부 추가 완료 — `PriorityEncoder`, `MinMax`, `BitAdder`(popcount), `SevenSegment`, `PLA`(비선형 활성화·LUT).
- **데모 산출물**: 손글씨/도형 이미지 입력 → 7-세그먼트에 클래스 숫자. "회로가 숫자를 읽었다."

### Stage D — Hough 직선검출 (컴퓨터비전 텀프 시연 본편)

> 상태: **설계 확정 (2026-05-30)**. 구현 D1 착수 예정.
> 컴퓨터비전 과목 텀프 시연용으로 선정. 다각도 브레인스토밍(7렌즈·3심사) 결과 학술·연출 양쪽 1위. "회로는 직선을 *찾지* 않는다 — 점들이 *투표*해서 *뽑는다*, 그 표가 쌓이는 게 화면에 보인다."

**왜 이 주제인가 (시연 임팩트):** 교과서에서 Hough 누적공간(ρ-θ)은 추상 개념 그림 한 장으로만 박혀 있고, 학생도 교수도 그게 *실제로 채워지는 것*을 본 적이 없다. 그걸 CPU 없이 순수 게이트가, 엣지 픽셀마다 사인곡선 한 줄이 날아가 셀이 +1씩 밝아지고 → 진짜 직선 위치에 핫스팟이 솟아오르는 애니메이션으로 물질화한다. CV 교수 관객 직격. 정적 ROM 입력 + 검증된 RAM 골격으로 100% 재현(라이브 카메라 도박 없음).

#### 확정 수치 스펙 (numpy 비트정확 모사로 실증)

| 항목 | 시연(본편) | 개발(반복검증) | 근거 |
|---|---|---|---|
| 입력 해상도 | **256×256** | 128×128 | sequential-theta라 해상도↑는 컴포넌트 거의 불변, 시뮬틱만↑(타임랩스로 +임팩트). 256은 §7-ter가 0.3초 스캔 검증한 해상도. |
| θ 빈 | **180 (1° 간격)** | 180 | OpenCV 기본 해상도, 사인곡선 매끄러움, dθ=0.0° 정확검출. |
| cos/sin 고정소수점 | **K=8 (scale 256, signed)** | K=8 | K 스윕 실측: K≥6에서 ρ오차 1px 빈 이하, 그 이상은 LUT폭 낭비. |
| ρ | offset로 비음수화, 누적 셀 **data 8bit** | 동일 | θ>90°에서 ρ<0 → offset(코너 전수로 산출). 256: ρ_idx ~10bit. |
| 누적공간 | **616×180 ≈ 110K 셀** | 307×180 ≈ 55K | 진짜 Hough viz 크기. RAM 셀은 attr이라 무비용. |

**스펙 스윕 근거(핫스팟 선명도 SNR/p99.9 = 핫스팟이 클러터보다 몇 배 밝은가):** 96/90→3.9, 128/180→6.4, 192/180→8.3, **256/180→10.0**. 사인곡선 수(=엣지px) 401→2088(5×). "임팩트가 전부" 기준에서 클수록 단조 우세, 비용은 시뮬시간뿐(256=~1M틱, 256kHz면 ~4초). 개발은 128로 빠르게(4초→1.2초) 돌리고 시연 직전 256으로 점프 — JSON 숫자만, 커널 불변.

#### 아키텍처 — sequential-theta + 3페이즈 FSM

§7-ter 제어 골격(원샷 스캔/in_scan 게이팅/Counter.Carry 종료/버튼 트리거) **재사용**, scatter 누적 데이터패스는 **신규**.

```
PHASE1 (EDGE)   ROM→sobel_kernel→threshold→edge_RAM에 엣지맵 굽기 (line_buffer는 여기서만 흐름 → 동결문제 회피)
PHASE2 (VOTE)   edge_RAM 스캔(외부 카운터) × θ 스윕(내부 카운터)
                → rho_datapath(PLA cos/sin LUT + Multiplier×2 + Adder + 산술시프트) → acc_RAM[ρ,θ] += 1
                엣지 아닌 픽셀은 1틱 skip
PHASE3 (ARGMAX) acc_RAM 전수 스캔 → running-max로 최댓셀 (ρ_idx,θ_idx) → HexDigit
시각화          좌 Video=엣지맵, 우 Video=누적공간(밝기=셀값)
```

**병렬-θ(90벌)를 버린 이유:** 누적 RAM이 단일포트라 commit을 직렬화해야 함 → "한 클럭 90표"의 시간이득이 사라지는 구조적 모순. 게이트 90배 쓰고 속도 이득 0. MVP는 단일 데이터패스, 8~16벌 부분병렬만 D6 스트레치.

#### ★적대적 검증 5대 정정 (실제 .circ 빌드·circ-gen 코드로 확정 — 빌드 며칠 절약)

1. **acc_addr 15bit 단일 Splitter 패킹 = 빌드 불가.** circ-gen Splitter는 per-end 비트할당 제어 못 하고 fanout 균등분배만 함(`width 8 here but recorded as 7` 에러 재현). → **θ를 BitExtender로 확장 후 짝수폭 균등 Splitter**(128: 16b=8/8, 256: 20b=10/10). acc_RAM addr_bits 증가는 무비용 attr.
2. **RAM read 타이밍 — ★실측으로 정정(D2.0, RamProbe).** 소스(`AttrsBuilder`가 `asyncread="false"`, 주석 "동기 read")와 코드추론은 "동기 read → 2틱 RMW 필수"였으나, **`RamProbe`로 실측하니 실제 RAM은 ASYNC(조합) read** — 클럭 없이 주소만 바꿔도 Dout이 즉시 cell 값을 반영(미기록 셀=0, 기록 셀=값). → **1틱 RMW로 충분**(`Din=Dout+1, W=run`, θ 매 틱 advance). 2틱 슬롯·분주 DFF·별도 `acc_cur_latch` **전부 불필요**(RAM이 조합 read라 Adder가 바로 cell+1 산출). **교훈: 코드 읽기보다 실측** — `[[cv-in-circuit-project]]` 메모 #2 정정.
3. **signed mode 값 = `"twosComplement"`** (`"signed"`는 parse 실패로 빌드 깨짐). Comparator/Multiplier/Adder 전부. x,y는 BitExtender `type="zero"`, cos/sin은 `type="sign"`.
4. **Multiplier = W×W → Out(저W) + Cout(고W) + Cin(W비트)**. "8×8→16 단일 Out" 가정 틀림. width 통일 + sign/zero-extend, Cin=Constant0, Cout 미사용.
5. **argmax running-max Register UNKNOWN-init** → PHASE3 진입 시 명시 0리셋 또는 첫 셀 강제로드. (Counter UNKNOWN-init은 §7-ter RST 패턴 그대로.)

#### 모듈 (재사용 7 / 신규·수정 13)

재사용: `scan_controller` `line_buffer_3x3` `sobel_kernel` `threshold_kernel` `Video`×2 `HexDigit` `RgbLed`.
신규·수정: `trig_lut`(PLA 180행 cos_q‖sin_q — **PLA 첫 CV 실전**) · `rho_datapath` · `acc_addr_pack`(짝수폭 균등 Splitter) · `acc_RAM`(동기, 2틱 RMW) · `edge_RAM` · `pix_addr_counter`(외부) · `theta_counter`(내부, max=179) · `rmw_phase_dff`(2틱 분주) · `acc_increment`(Adder+1) · `acc_cur_latch`(Register) · `argmax_scanner`(running-max: Register×2+Comparator GT) · `acc_aport_mux`(PHASE2/3 시분할) · `phase_fsm`(3페이즈).

#### 단계별 빌드 (테스트-우선: numpy 기대값 → 회로 → SimulateMain 1:1 대조)

| 단계 | 빌드 | 검증 | MVP |
|---|---|---|---|
| D1 | `rho_datapath` 단독 (PLA+Mult×2+Adder+Shifter ar) | numpy (ex,ey,θ)→ρ_idx 테이블 ↔ 회로 1:1 (θ>90° 음수 포함) | ✅ |
| D2 | 2틱 RMW scatter 누적 (단일 엣지픽셀) | 틱단위 스텝 시뮬: read틱 안정→write틱 +1 (**동기 read race 없음 — 최대 리스크 해소**) | ✅ |
| D3 | 이중루프 FSM + 엣지 skip (전체 투표) | (pix,θ,acc_addr) 전체 틱 시퀀스 덤프 ↔ 회로, 누적공간 오염 0 | ✅ |
| D4 | argmax 2차 스캔 + HexDigit | numpy top-1 (ρ_idx,θ_idx) ↔ 표시 일치 | ✅ |
| D5 | dual Video 시각화 (시연 완성) | GUI: 좌 엣지맵, 우 누적공간 핫스팟 도드라짐, Tick Freq 최대 | ✅ |
| D6 | (스트레치) 부분 θ-병렬 스펙터클 **또는** 역변환 직선 래스터(RGB Video+Divider) | 본편 생존 무관 | ⬜ |

**MVP 본편 생존선 = D1~D5.** 규모 350~430 컴포넌트(§7-ter 298의 1.2~1.5×) → Logisim 라이브 시뮬 확실.

#### 미검증 리스크
검증이 합성 엣지(0/255)로만 됨 → D5 후 실사진(`img2mem.py` .mem)으로 SNR 재검증. 실엣지는 두께·끊김으로 표 분산 → threshold T 다이얼 튜닝 또는 엣지 thinning(스트레치). data 8bit는 그 여유분.

#### D1 완료 (2026-05-30) — rho_datapath 동작

- **산출물**: [`examples/cv/hough_ref.py`](../examples/cv/hough_ref.py)(numpy 오라클 + PLA 테이블 + 회로 생성기, SSOT) → [`examples/cv/rho_datapath.json`](../examples/cv/rho_datapath.json) 생성. [`RhoDatapathTest`](../src/main/java/circgen/RhoDatapathTest.java) 30 벡터 **PASS**.
- **구조**: `trig_lut`(PLA 180행, θ→cos_q‖sin_q) → Splitter → Multiplier×2(twosComplement) → Splitter로 Out+Cout 결합(2W product) → Adder → Shifter(ar, >>K) → +offset Adder → Splitter로 하위 비트 추출. rgb_to_gray_kernel 패턴 그대로.
- **검증**: 개발 스펙 128/180/K8. 경계 커버 — ρ=0(원점→127), max(306), min(0), **음수 rho_scaled(θ>90°, cos<0)** 전부 일치. 적대적 검증 5대 수정(twosComplement·Multiplier Out+Cout·Shifter ar 등) 실증됨.
- **★6번째 gotcha (D1 빌드 중 발견)**: `BitSelector group=N`이 입력폭의 **비-배수**면(예: 20÷9) Sel 폭이 그룹 수를 못 가려 **출력이 X(ERROR)** — 빌드는 통과하나 시뮬에서 -1. 중간 단계 프로브로 특정(상위 전부 정상, BitSelector만 X). **수정**: 하위 비트 추출은 **even-split Splitter**(width 20→10/10, 하위 end)로. group 추출이 필요하면 group이 입력폭의 약수여야 함(rgb_to_gray의 16/8처럼). → [authoring-guide]의 PLA 헤더(`"3 2"`) 예시도 stale(circ-gen은 헤더 없는 compact 포맷) — 차후 문서 정정 대상.

#### D2 완료 (2026-05-30) — 단일 픽셀 scatter 누적 (1틱 RMW)

- **★D2.0 핵심 발견 — RAM은 ASYNC read (실측, 위 적대적검증 #2 반전)**: 소스는 `asyncread="false"`("동기 read")였으나 임시 프로브(RAM 셀 0 초기화 후 `Din=Dout+1`로 클럭 없이 주소만 바꿔 Dout 확인) 실측 결과 **클럭 없이 주소만 바꿔도 Dout 즉시 cell 반영 = 조합(ASYNC) read**. → **1틱 RMW**(`Din=Dout+1, W=run`)로 충분, 계획서가 말한 2틱 슬롯·분주 DFF·`acc_cur_latch` **전부 불필요**. **교훈: 코드 추론보다 실측.**
- **산출물**: [`examples/cv/d2_accum.json`](../examples/cv/d2_accum.json) — rho_datapath SUBCIRCUIT import + acc_addr_pack(θ 8→10 zero-ext + 짝수 Splitter 20 → `(θ<<10)|rho_idx`) + acc_RAM[addr20,data8] 1틱 RMW + theta_counter(0..179). [`RhoAccumTest`](../src/main/java/circgen/RhoAccumTest.java) **PASS**.
- **검증**: 2 스윕 연속 투표 → 투표 직전 dout=완료 스윕 수(0→1) 확인 = **RMW 누적(0→1→2)·read race 없음 확정**. theta 매 틱 정확(k mod 180), rho_idx 오라클(`hough_ref.py --acc "63,40"`) 교차검증. acc_RAM 초기 0(프로브 미기록셀=0).
- **다음: D3** — 이중 루프(픽셀 외부 × θ 내부) + 엣지 skip + edge_RAM(PHASE1 굽기 → PHASE2 전체 투표). rho·누적 코어는 D1·D2 검증분 그대로 재사용.

#### D3a 완료 (2026-05-30) — 이중 루프 + 엣지 skip 제어 FSM

- **산출물**: [`examples/cv/d3_control.json`](../examples/cv/d3_control.json) (제어만, rho/acc 없이) — edge_ROM(16픽셀, 엣지 0·3·7·8) + pix_counter + theta_counter(0..179) + 게이팅. [`D3ControlTest`](../src/main/java/circgen/D3ControlTest.java) **PASS** — 732틱 lockstep으로 독립 Java FSM과 매 틱 대조.
- **검증된 제어**: 비엣지 **1틱 skip** / 엣지 **180θ 스윕** / **θ-wrap(179)→pix-advance**(th_carry) / **연속 엣지(7,8) 자연 wrap**.
- **★조합루프 함정 회피**: θ.Reset을 `pix_adv`(=th_carry 의존)로 async 리셋하면 `th_carry→pix_adv→θ.Reset→θ→th_carry` **조합루프**(oscillation). → **θ.Reset = ¬is_edge**(pix에만 의존, θ 비의존)로 해결, 연속 엣지는 카운터 자연 wrap(179→0)에 위임. circ-gen Counter Reset이 async라 발생하는 일반 함정.
- **다음: D3b** — 제어(D3a) + 투표 데이터패스(D1 `rho_datapath` + D2 `acc_RAM`) 통합 + readback으로 누적공간 end-to-end 검증(소형 엣지셋 numpy Hough 대조). 이후 PHASE1(Sobel→edge_RAM) 통합 → D4(argmax)·D5(dual Video).

#### D3b 완료 (2026-05-30) — 제어+투표 통합 (PHASE2 end-to-end)

- **산출물**: [`examples/cv/d3_vote.json`](../examples/cv/d3_vote.json) (`hough_ref.py --edges` 생성, `rho_datapath` import) — D3a 제어 + D1 rho_datapath + D2 acc_RAM 1틱 RMW + **readback Mux**(`rb`로 voting/readback 주소 전환). [`D3bVoteTest`](../src/main/java/circgen/D3bVoteTest.java) **PASS**.
- **검증**: 8×8 edge_ROM(4점 공선 y=3) 한 패스 투표(780틱) → `run=0,rb=1`로 누적 셀 readback → numpy Hough(`acc_oracle_edges`)와 대조 — peak=4(4점 공선)·θ=0 셀=1·빈 셀=0 전부 일치. **제어(D3a lockstep)+누적(D2 1틱 RMW) 통합이 end-to-end로 정확.** 회귀 D1·D2·D3a·D3b 4/4 PASS.
- **남은 PHASE1 통합**: 현재 edge_ROM은 사전 적재. 실이미지 경로 = 앞에 PHASE1(ROM→`sobel_kernel`→`threshold`→edge_RAM 굽기, 검증된 A3 Sobel + 쓰기 루프 재사용)을 붙이고 페이즈 FSM으로 EDGE→VOTE 전환. 그 후 **D4**(argmax 2차스캔→7세그)·**D5**(dual Video).

#### D4a 완료 (2026-05-30) — argmax 추적기 (peak 찾기)

- **산출물**: [`examples/cv/d4_argmax.json`](../examples/cv/d4_argmax.json) — running-max 추적기: (cur_val,cur_addr) 스트림에서 `cur_val > max_val`(unsigned Comparator)이면 max_val/max_addr Register 갱신(En=gt, strict > → tie=first). [`D4aArgmaxTest`](../src/main/java/circgen/D4aArgmaxTest.java) **PASS**.
- **검증**: 값 시퀀스로 최댓값 추적·tie=first·0/하강 무시 확인. **★적대적검증 #5(running-max UNKNOWN-init) 해결** — rst로 max_val=0 초기화(테스트가 init=0 assert로 확인). Comparator `mode="unsigned"` 동작 확인.
- **다음: D4b** — acc_RAM 유효 (θ,ρ) 범위 스캔 카운터 + 이 추적기 연결 → 검출 (θ,ρ_idx)를 HexDigit/7세그로. D3b 누적공간이 입력. (전수 스캔 틱수 큼 → 데모는 고속 틱, 단위테스트는 유효범위·소형 누적공간으로.)

#### D4b 완료 (2026-05-30) — vote→scan→argmax 통합 검출 (회로가 직선을 출력)

- **산출물**: [`examples/cv/d4_detect.json`](../examples/cv/d4_detect.json) (`hough_ref.py --detect` 생성) — D3b 투표 + 스캔(theta_s 0..179 외부·rho_s 0..span-1 +rho_min 내부) + D4a argmax + max_addr Splitter 분해 → `det_theta`/`det_rho`. 외부 `mode`로 VOTE(0)/SCAN(1) 전환, rst는 카운터·argmax만 0(acc_RAM Reset 미배선 → 투표 결과 유지). [`D4bDetectTest`](../src/main/java/circgen/D4bDetectTest.java) **PASS**.
- **검증**: 8×8 4점공선 → 투표 780틱 → 카운터 리셋 → 스캔 1980틱 → 검출 **(θ=78, ρ_idx=130, votes=4)** 가 numpy 오라클(동일 스캔순서 running-max)과 일치. **회로가 직선을 실제로 검출·출력.** 회귀 6/6 PASS(D1·D2·D3a·D3b·D4a·D4b).
- **스캔 범위 최적화**: 작은 엣지셋은 ρ_idx가 offset(127) 근처에 모임 → 투표 support [rho_min,rho_max]만 스캔해도 누락 0(밖은 전부 0). 데모(256)는 전수 스캔. 페이즈 자동 FSM(EDGE→VOTE→SCAN)은 D5 통합 시.
- **다음**: PHASE1(실이미지→`sobel_kernel`→edge_RAM 인회로) 통합 + D5(dual Video 좌 엣지맵/우 누적공간) → 시연 영상.

#### PHASE1 완료 (2026-05-30) — 인회로 엣지추출 (이미지→edge_RAM)

- **정렬 line_buffer**: [`line_buffer_3x3_w8.json`](../examples/cv/line_buffer_3x3_w8.json)(폭8 기하 검증, `LineBuffer8Test` PASS — pix=k 선형으로 축정렬 3×3) + [`line_buffer_aligned_4b.json`](../examples/cv/line_buffer_aligned_4b.json)(폭4 sobel용 동형). ★**발견**: 기존 `line_buffer_3x3`은 그룹 지연 간격이 W+2(258)라 **행마다 2px 비스듬한 윈도우**(블러/Sobel 대칭이라 시각 무해했음) → Hough 좌표엔 stride 정확히 W인 정렬판 필수.
- **쓰기루프**: [`d_phase1.json`](../examples/cv/d_phase1.json)(`hough_ref.py --phase1` 생성) — ROM(이미지)→정렬 line_buffer→`sobel_kernel`→임계(>T)→edge_RAM. ★**write_addr=scan−중심지연(W+2=10)**, write_en=(scan≥10). run=1 스캔으로 엣지 굽고 rb=1·rb_addr로 readback. [`D_Phase1Test`](../src/main/java/circgen/D_Phase1Test.java) **PASS** — 8×8 수직엣지 내부 36픽셀 == numpy Sobel+임계(x=3,4 열 검출). 회귀 8/8.
- **남은 것 (시연 마감)**: 페이즈 자동 FSM(EDGE→VOTE→SCAN)으로 PHASE1+D3b+D4b를 단일 회로로 연결, **D5**(dual Video 좌 엣지맵/우 누적공간 핫스팟) = 시연 영상.

#### 페이즈 FSM 완료 (2026-05-30) — 자동 전환 컨트롤러

- **산출물**: [`examples/cv/phase_fsm.json`](../examples/cv/phase_fsm.json) — phase Counter(2bit,max3) En=advance, advance=done_mux(Sel=phase: In0=edge_done/In1=vote_done/In2=scan_done/In3=0). EDGE(0)→VOTE(1)→SCAN(2)→DONE(3). [`PhaseFsmTest`](../src/main/java/circgen/PhaseFsmTest.java) **PASS** — 순서 전환 / done 없으면 비조기 / DONE 정지(In3=0). 회귀 9/9.
- ★Validator가 트랩 #4(Counter label "Phase" ↔ Pin "phase" 충돌) 자동 검출 → "PhaseCnt"로 회피.
- **남은 것 = 대형 조립 + 시각화**: (1) phase_fsm로 PHASE1+VOTE+SCAN을 단일 회로 연결(공유 edge_RAM/acc_RAM phase별 mux, ~50 컴포넌트 — CLAUDE.md 대형회로 typo 주의). (2) **D5** dual Video — Logisim GUI 시각 검증 중심(단위테스트 비중심).

#### 통합 STEP A 완료 (2026-05-31) — EDGE→VOTE 2페이즈 단일 회로

- **산출물**: [`examples/cv/d_edge_vote.json`](../examples/cv/d_edge_vote.json)(`hough_ref.py --edgevote`, ~45 컴포넌트) — phase Counter(0=EDGE,1=VOTE,2=DONE)+Decoder+done_mux 자동 전환. phase0: PHASE1 edge_RAM 굽기. phase1: edge_RAM 스캔→**interior 게이트(vx,vy∈[1,6])로 경계 line_buffer 랩 garbage 무시**→rho_datapath→acc_RAM 투표. 공유 edge_RAM(EDGE write/VOTE read mux), acc_RAM(rb readback). [`EdgeVoteTest`](../src/main/java/circgen/EdgeVoteTest.java) **PASS**.
- **검증**: 8×8 수직엣지 → 자동 EDGE→VOTE→DONE(2286틱) → acc readback == numpy Hough(내부 12엣지): peak=7·θ0셀=6·빈=0 일치. **edge_RAM 다리+interior 게이트+페이즈 자동전환 통합이 정확.** 회귀 10/10. (interior 게이트는 edge write가 아닌 VOTE에서 vote_pix의 x,y로 — write_addr 분해 불필요.)
- **다음: STEP B** — SCAN+argmax 페이즈 추가 → 3페이즈 image→검출(θ,ρ) end-to-end. 그 후 D5 dual Video(GUI).

#### ★Stage D 완성 (2026-05-31) — 단일 회로 image→Hough 직선검출

- **산출물**: [`examples/cv/d_hough.json`](../examples/cv/d_hough.json)(`hough_ref.py --full`, ~60 컴포넌트) — phase_fsm 4단계 **EDGE→VOTE→SCAN→DONE 자동 전환**. EDGE: ROM→line_buffer→sobel→임계→edge_RAM. VOTE: edge_RAM→interior 게이트→rho_datapath→acc_RAM 투표. SCAN: acc 스캔(θ외부·ρ내부)→running-max argmax→max_addr Splitter 분해→`det_theta`/`det_rho`. 공유 edge_RAM/acc_RAM phase별 mux. [`FullHoughTest`](../src/main/java/circgen/FullHoughTest.java) **PASS**.
- **검증**: 8×8 이미지 → 클럭만 4435틱 → 검출 **(θ=167, ρ_idx=124, votes=7)** = numpy 오라클(인회로 Sobel 엣지→Hough→argmax) 일치. **CPU·소프트웨어 0, 순수 게이트로 image→edge→vote→scan→직선(θ,ρ) 전 과정 자동.** 회귀 **11/11 PASS**.
- **남은 것 = D5 시각화만**: dual Video(좌 엣지맵 edge_RAM / 우 ρ-θ 누적공간 acc_RAM 핫스팟) 붙여 "투표가 쌓이는" 시연 영상. **Logisim GUI 시각 검증 중심**(헤드리스 단위테스트로는 Video 프레임버퍼 못 읽음, plan §6) → GUI 띄워 확인. 256×256 데모는 스펙 수만 키움(커널 불변).

#### ★D5 완료 (2026-06-01) — dual Video 시연 시각화 (시연 본편 완성)

- **산출물**: [`examples/cv/d_hough_viz.json`](../examples/cv/d_hough_viz.json)(`hough_ref.py --viz`) — d_hough **검출 코어 + dual Video를 sink로 부착**(6 컴포넌트: Video×2, MUX, Subtractor, Splitter×2, Constant×2). VOTE 동안 라이브 갱신:
  - **좌 Video(8×8 엣지맵)**: X=vx, Y=vy(vote_pix 분해), DATA=`is_edge?15:0`, WE=ph_vote → 투표하는 내부 엣지점(x=3,4 수직선)이 흰색으로.
  - **우 Video(180×32 ρ-θ 누적공간)**: X=theta_v, Y=`rho_idx−rho_min`(Subtractor→10비트 짝수분할 하위 5비트, span=12≤32 무손실), DATA=din 하위니블(밝기=표수), WE=is_edge → **각 엣지점이 사인곡선 ρ(θ)를 그리고, 교점(검출 직선 θ=167)이 가장 밝아진다** = Hough "투표" 시연.
- **★핵심 설계 결정 — viz를 검출 코어와 분리(별도 파일)**: Video는 헤드리스로 프레임버퍼를 못 읽으므로(plan §6), 검증 가능한 코어 `d_hough.json`은 **불변**으로 두고 `d_hough_viz.json`을 별도 생성물로. Video는 전부 **기존 net 읽기만(redrive 0)** → 검출 데이터패스 무영향. 따라서 검출 핀(det_theta/rho)이 코어와 동일함을 헤드리스로 회귀 확인 가능.
- **★Video 좌표 매핑 — circ-gen Splitter 균등분할 제약 회피**: circ-gen Splitter는 균등(2-way half) 분할만 지원 → 임의 비트폭 narrowing 불가. 해법은 **Video 해상도를 좌표의 자연 비트폭에 맞춤**: 우 X=theta_v(8b)↔cols=180(⌈log2⌉=8), 우 Y는 `rho_idx−rho_min`(10b)을 10→5/5 짝수분할 하위 5비트↔rows=32. din(8b)→8→4/4 분할 하위니블↔DATA(4b grayscale). 좌 vx/vy(3b)↔8×8(3b). 전부 폭 일치 → 글루 최소.
- **검증**: `circgen.Main`으로 `build/d_hough_viz.circ` **빌드 성공**(Validator가 배선/폭/라벨 통과, 경고는 d_hough에도 있던 기존 p4·ph_done dangling만). [`FullHoughTest`](../src/main/java/circgen/FullHoughTest.java)를 경로 인자화해 **viz 회로도 4435틱에 (θ=167, ρ=124, votes=7) 동일 검출** — Video sink가 검출 무영향임을 헤드리스로 입증. 헤드리스 시뮬에서 Video 컴포넌트 propagate도 크래시 없음(프레임버퍼는 데이터모델, 렌더는 GUI paint만). 회귀 **11/11 PASS**.
- **프레임버퍼 시각 검증은 GUI 한정**: `build/d_hough_viz.circ` 열기 → main → Tick Freq↑ → RST 1회 → Auto-Tick(Ctrl+K) → VOTE 동안 좌=수직 엣지선, 우=사인곡선 다발이 교점(θ=167, y=ρ−123=1)에서 가장 밝게. SCAN 진입 시 양 Video 동결, det 핀 = 답.
- **다음 = 256×256 데모 스케일업**: `hough_ref.py --viz --R 256` + 실이미지 ROM(8×8 하드코딩 → 256 .mem) + 우 Video rows 재산정(span>32이면 ROWS·분할 재설계; din 포화 ×2/saturate로 핫스팟 대비↑). 커널 불변.

#### 스케일업 Phase A 완료 (2026-06-01) — 범용화(전체범위 SCAN) + CLEAR(재실행 초기화) + R=이미지크기

> 시연 의도: **회로 하나로 ROM의 .mem만 갈아끼우고 RST 재실행하면 다른 이미지도 검출**(범용 회로 증명). 이를 위한 일반화 3가지 (8×8/R=8에서 검증).

- **① SCAN 전체범위 일반화**: 기존 SCAN은 그 이미지의 `[rho_min,rho_max]`만(빠르게). → **ρ 0..n_rho−1 전체** 스캔(`rhoscan max=n_rho-1`, `rho_min const=0` → scan ρ=절대 rho_idx)으로 **임의 이미지의 직선이 어디 있든 검출**. det_rho도 절대 rho_idx로(R=8: 124→**4**, offset 7).
- **② CLEAR 페이즈(phase0)**: FSM을 **5단계 CLEAR→EDGE→VOTE→SCAN→DONE**로(phase Counter 3bit, Decoder/done_mux select_bits 3). CLEAR가 (clr_theta 0..179, clr_rho 0..n_rho−1) 전체 누적셀을 스윕하며 0 굽기(`acc_we=ph_clear∨is_edge`, `acc_din=ph_clear?0:din`, `acc_src=ph_clear?clr_addr:…`). → **RST 재실행마다 누적공간이 깨끗** = .mem 교체 후 재검출 OK. (CLEAR 9컴포넌트: clr Counter×2, AND, BitExtender, Splitter, Mux×2, OR, Const0.)
- **③ R=이미지크기 + rho_datapath 인라인**: 기존 R=128 datapath에 8×8 이미지(불일치)를 → **R=W로 통일**, rho_datapath를 d_hough에 **형제 회로로 인라인**(공유 `rho_datapath.json` import 충돌 회피, 자기완결). circ-gen이 같은 파일 SUBCIRCUIT 형제 참조를 해소함을 빌드로 확인.
- **★테스트-우선 검증**: [`FullHoughTest`](../src/main/java/circgen/FullHoughTest.java)를 **run-twice**(RST→재실행)로 확장. CLEAR 없이 돌리면 `FAIL [run2 max_val] expected=7 got=14`(표 2배) — 실패를 먼저 확인 → CLEAR 추가 → **2회 연속 동일 검출(167,4,7) PASS**. 회귀 **11/11 + viz run-twice PASS**.
- **다음 = Phase B**: 이미지 크기 W를 파라메트릭으로(라인버퍼 SR체인 자동생성 W>64, 좌표폭 일반화) → C(8×8+128 헤드리스 검증) → D(256 빌드+GUI) → E(.mem 합성/실사진).

#### 스케일업 Phase B+C 완료 (2026-06-01) — 이미지 크기 파라메트릭(W=R=imgw) + W=128 체인 행동검증

- **build_edge_vote_circuit 완전 파라메트릭화**: 모든 버스폭을 이미지 한 변 `w=len(img)`에서 유도 — `ebits=bitlen(w²+w+1)`(escan/edge_addr), `vbits=bitlen(w²−1)`(vote_pix), `xyb=bitlen(w−1)`(x/y). W=8 리터럴(7/6/3/73/63/10) 전부 변수화. **w가 2의 거듭제곱**이면 vote_pix 짝수분할이 vx/vy(xyb)로 정확(vbits=2·xyb).
- **파라메트릭 정렬 라인버퍼 + SR체인**: [`build_aligned_line_buffer_circuit(w,dwidth)`](../examples/cv/hough_ref.py) — stride=w 지연선을 **ShiftRegister 체인(각 ≤64, w>64면 ⌈w/64⌉개 분할)** 으로 생성(circ-gen SR length 최대 64 제약 회피). W=256 → 4×SR(64). d_hough에 **인라인**(rho_datapath와 함께 자기완결, line_buffer import 제거).
- **R=W 통일 + CLI**: `--imgw`(기본 8, 데모 256) 추가, full/viz에서 `derive_for_image(w)`로 R=w 상수·LUT·이미지 일괄 유도. `make_phase1_image(w)`/`phase1_edge_pixels`도 w 파라메트릭(수직엣지 x=w//2).
- **FullHoughTest 인자 일반화**: `<json> <det_theta> <det_rho> <max_val> <done_phase> <max_ticks>`로 크기별 기대값 주입 가능.
- **검증**: ① **W=8 회귀** 재생성 → 라인버퍼 인라인본으로도 11/11 + viz run-twice PASS(불변). ② **W=128 빌드** — SR체인(2×SR64)+큰 폭(ebits15/vbits14/xyb7) Validator 통과. ③ **W=128 헤드리스 행동검증** — 187914틱 run-twice **PASS (θ=0[수직선], ρ=190, votes=126)**, numpy 오라클 일치. **체인 라인버퍼가 128 지연을 정확 수행 + CLEAR가 큰 규모 재실행도 클린**을 실증. → W=256(같은 코드, 4×SR64)은 빌드+GUI로 마감(헤드리스는 ~1M틱이라 비실용, plan §6). 검증용 d_hough_128.json은 산출 후 정리(재생성 `--imgw 128`).
- **다음 = Phase D/E**: D=`--viz --imgw 256` 생성+빌드+GUI(우 Video rows 재산정: span>32라 Subtractor 크롭 대신 Y=rho_idx 전체, rows=2^rho_bits; din 포화로 핫스팟 대비). E=합성 다중직선 .mem + 실사진 img2mem(.mem 교체로 재실행 시연).

#### 스케일업 Phase D 완료 (2026-06-01) — 256×256 데모 회로 생성 + 빌드 검증

- **산출물**: [`examples/cv/d_hough_viz_256.json`](../examples/cv/d_hough_viz_256.json)(`hough_ref.py --viz --imgw 256 --mem`, **38KB**) — 256×256 풀 파이프라인 + dual Video. 빌드 `build/d_hough_viz_256.circ`(116KB) **성공**(Validator 통과: 4×SR64 라인버퍼, 256×256 좌 Video, 180×1024 우 Video, 포화 DATA, 전 폭 일치). 오라클: 508엣지, n_rho=616, span=413, 검출(θ=0[수직선], ρ=382, votes=254), run당 ≈444k틱.
- **★빈 ROM(.mem 주입)으로 JSON 비대화 회피**: 256² 이미지를 JSON ROM에 베이크하면 ~1.5MB(2^17 패딩). circ-gen이 **빈 contents면 ROM을 0으로 채운 정상 크기**로 만듦(AttrsBuilder `if contents!=null && !isEmpty()` 건너뜀)을 활용 → `--mem`(bake_rom=False)로 ROM 비우고 **이미지는 Logisim Load Image로 .mem 주입**. JSON 38KB로 커밋 가능. 데모 의도(.mem 교체 재실행)와도 정합.
- **viz 우 Video span 분기**: span≤32(dev)는 rho_idx 하위5비트 크롭(rows=32, 밴드 채움); span>32(데모)는 **Y=rho_idx 전체(10b)·rows=2^half=1024**(크롭 불필요). DATA는 **min(din,15) 포화**(Comparator+Mux)로 큰 표수(데모 254표)가 wrap 않고 핫스팟=흰색. 좌 Video는 cols/rows=w. 전부 파라메트릭.
- **검증**: w=8 viz 회귀(크롭 분기·포화) 빌드+FullHoughTest PASS / 256 빌드 PASS / 회귀 11/11. 256 행동검증은 ~444k틱이라 헤드리스 비실용 → **W=128 헤드리스 PASS(Phase C)가 동일 생성기 행동 보증** + 256 빌드(Validator)+GUI로 마감. 검증용 d_hough_viz_256.circ는 build/(gitignore).
- **다음 = Phase E (시연 재료)**: 합성 다중직선 .mem(`img2mem` 또는 전용 생성) + 실사진→.mem. GUI: 256 회로 열기→Load Image .mem→RST→Ctrl+K→좌=엣지맵, 우=사인곡선 다발 차오르며 교점 점등→det 핀. .mem 교체+재실행으로 범용 시연. (현재 256 회로는 ROM 빈 상태라 .mem 없이는 검출 없음.)

#### ★스케일업 Phase E 완료 (2026-06-01) — 시연 재료(.mem) + 8비트 누적 포화 + GUI 플로우 = 256 데모 가동

- **합성 다중직선 이미지 + .mem 생성기**: [`make_lines_image(w)`](../examples/cv/hough_ref.py)(어두운 배경 2에 밝은 13 직선 4개: 수직 x=w/4·수평 y=3w/4·두 대각) + `write_mem_image`(Logisim `v2.0 raw`, **row-major addr=y·w+x**, 4비트 hex). CLI `--emit-mem PATH [--imgw 256] [--edge-img]`, `--lines`(full/viz 입력을 합성직선으로). 누적 오라클: **4직선 → θ=0/45/90/135 부근 4개 핫스팟**(top 피크 (135,255),(45,436),(90,448),(0,320)).
- **★8비트 누적 포화(255 cap)**: 256 긴 대각선은 한 셀 표수가 **257표 > 255**(acc_RAM 8비트) → 무대책이면 din=dout+1이 256→0 **wrap**으로 피크 소실. accinc Adder **Cout(오버플로)**로 `din = Cout?255:dout+1` 포화(Constant 255 + Mux 2부품). 표 255 cap은 검출(피크 argmax)에 무해, 어떤 이미지·실사진(dog.mem)에도 안전. w≤128(표<255)은 동작 불변 → 회귀 그대로.
- **.mem 포맷/주소 정밀근거(이해 워크플로 3병렬)**: HexFile.java — `v2.0 raw` 헤더, 공백구분 hex, RLE `count*hex`(count 10진), 주소 0부터 순차·나머지 0. `img2mem.py.pixels_to_mem`(순수, PIL 무관)가 동일 포맷. **기존 `build/dog_256x256.mem`(256² 4비트 실사진) 이미 존재** = 실사진 옵션 즉시 사용 가능.
- **검증**: ① .mem 라운드트립+주소정합(addr i==img[i//w][i%w], 65536값) ② 다중피크 오라클(4직선 4피크) ③ **w=64 다중직선 end-to-end 헤드리스 run-twice PASS (det θ=45,ρ=106,65표)** — 합성직선 생성기+전체 파이프라인+CLEAR 실증 ④ w=8 satmux 무영향(FullHoughTest+viz PASS) ⑤ 회귀 11/11. 256 빌드 성공.
- **★GUI 시연 플로우 (256, 범용 증명)**: `build/d_hough_viz_256.circ` 열기 → main → **Load Image**로 ROM(rom)에 `.mem` 주입(합성 `build/synth_lines_256.mem` 또는 실사진 `build/dog_256x256.mem`) → Tick Freq↑ → **RST** → **Ctrl+K(Auto-Tick)** → CLEAR(누적공간 0)→EDGE(좌 Video에 엣지맵)→VOTE(우 Video에 사인곡선 다발 차오르며 직선마다 핫스팟 점등)→SCAN→DONE(det_theta/det_rho 핀). **다른 .mem로 교체 후 RST 재실행 → 회로 손 안 대고 다른 이미지도 검출**(CLEAR가 자동 초기화). .mem 재생성: `python examples/cv/hough_ref.py --emit-mem build/synth_lines_256.mem --imgw 256`, 실사진: `python examples/cv/img2mem.py photo.png build/photo.mem --width 256 --height 256 --bits 4`.
- **스케일업 A~E 완료** = 시연 본편(256×256 image→Hough 직선검출, 순수 게이트, dual Video, .mem 교체 범용 시연) 가동 준비 완료.

---

## 4. circ-gen 확장 백로그

> **상태 (2026-05-28): A/B/C 단계용 필요 부품 전부 추가 완료** — 24개 신규(Video, ShiftRegister, Multiplier, Subtractor, Absolute, MinMax, BitExtender, SquareRoot, Divider, BitSelector, BitAdder, PriorityEncoder, Negator, Demultiplexer, TFlipFlop, JKFlipFlop, SRFlipFlop, PLA, Random, RgbLed, BitFinder, LedBar, DipSwitch, DualRAM). 28개 단위 테스트 통과.

전체 부품 카탈로그 + port/attr/code 앵커 → [netlist-schema §부품 카탈로그 (SSOT)](netlist-schema.md#부품-카탈로그-ssot).
부품 추가 절차 (정적 2줄 / 동적 W·A·V 분기) → [pipeline-architecture §6.1](pipeline-architecture.md#6-1-새-부품-추가-예-xor3).

### 향후 추가 후보 (Stage 비범위 또는 보류)

| 모듈 | 난이도 | 비고 |
|---|---|---|
| FP 라이브러리 | 상 | 실수 CV 필요해질 때만. 당장 비범위. |
| TTL 74-series | 중 | 교육·디버깅용. CV 회로엔 불필요. |
| Tier B I/O (Switch/Slider/Probe 등) | 하 | 사용자 입력 다양화 필요 시. |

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
- **signed 산술**: Comparator signed 고정, Adder/Subtractor 부호 처리 — 픽셀 폭 설계에 반영. (Multiplier·MinMax·Divider·Random은 `attrs.mode="signed"`로 변경 가능, 기본은 unsigned.)
- **C의 학습**: 템플릿 매칭이면 학습 불필요. 퍼셉트론이면 가중치 학습(오프라인 Python) 필요 — 결정 보류.
- **데모 환경**: 라이브 시연은 Logisim GUI(Clock 자동 틱). Tick Frequency·Counter RST 주의.

## 7-bis. 개발 패턴 — 큰 파이프라인 + 작은 커널 단위 테스트

256×256에선 65K 픽셀의 기대출력을 손으로 못 씀 → 다음 컨벤션:

- **CV 연산 = SUBCIRCUIT 커널**: 한 픽셀(또는 한 윈도우) 입력→출력 단위. 예: `threshold_kernel`(픽셀+임계→0/15), `sobel_kernel`(9픽셀→그래디언트).
- **커널은 단위 테스트** — 손계산 입력 몇 개로 `SimulateMain` 사용해 검증. (`SimulateMain` 멀티비트 핀 확장 필요 — 백로그 #5.)
- **256×256 파이프라인**은 그 커널을 호출 (라인버퍼+스캔+Video). 시각 검증.
- 마지막에 폭 키울 때 커널은 손 안 댐 — 파이프라인 폭만.

## 7-ter. 시연 패턴 — 단일 Video + RAM + 버튼 트리거 원샷 스캔 (라이브 누적 변환)

**임팩트의 핵심**: 오토틱은 켜져 있지만 **버튼을 누른 순간에만 1회 풀스캔이 일어나고, 끝나면 화면이 동결**된다. 다시 버튼을 누르면 *그 화면 위에* 다음 변환이 누적되어 그려진다. 사용자가 "지금 회로가 일하고 있다"를 픽셀 채워지는 0.3초 동안 직접 본다.

```
btn_init  ─┐
btn_thr   ─┤→ mode_select (PriorityEncoder + 게이팅 Register)
btn_blur  ─┤      ├→ mode (2-bit, in_scan=1 동안 잠금)
btn_spare ─┘      └→ any_btn ─┐
                              ↓
              scan_controller (SRFlipFlop)
                S = any_btn,  R = Counter.Carry
                └→ in_scan
                       │
                       ├──→ Counter.En, RAM.W, Video.WE, line_buffer.en  (전부 게이팅)
                       │
ROM(원본) ─┐         ↓                                      ┌─ pix_orig ─┐
           │   Counter ─→ addr ─→ RAM(워킹) ──── pix_cur ───┼─ threshold ┤
           └────────────────────→            ▲              ├─ box_blur  ├→ mode_mux ─┬→ Video.DATA
                                            Din               (line_buffer)   ↑ Sel    └→ RAM.Din (피드백)
                                             │                                 │
                                             └──────────────── pix_out ────────┘   ← 누적의 핵심
                                                                                      mode (latched)
```

### 핵심 설계 결정 (Logisim 내장 부품 최대 활용)

1. **`SRFlipFlop`로 1줄 `in_scan` 래치** — D-FF + 피드백 게이트 회로를 직접 짜지 않음. `S=any_btn` 으로 set, `R=Counter.Carry` 로 reset. 하나의 컴포넌트로 "버튼 누름 → 스캔 진행 → Counter 한 바퀴 돌면 자동 종료" 전체 의도 표현. ([scan_controller.json](../examples/cv/scan_controller.json), 1 컴포넌트)
2. **`PriorityEncoder`로 버튼 → mode 인코딩 + `any_btn` 검출 동시에** — `OR`(3-input)과 비트 인코딩을 따로 만들지 않음. 입력 N개 → `Out`=인덱스, `GS`=any_btn. 버튼 추가는 `select_bits` 증가만으로 확장 (현재 `select_bits=2` 4슬롯 → 향후 3로 8슬롯). ([mode_select.json](../examples/cv/mode_select.json))
3. **mode 잠금**: `mode_select` 내부 Register의 `En = any_btn AND NOT in_scan` — 스캔 진행 중 사용자가 다른 버튼을 눌러도 모드 변경 무시 (현재 변환 일관성 유지). 스캔 종료 후 누른 버튼이 다음 모드.
4. **`Video.WE / RAM.W / Counter.En / line_buffer.en` 모두 `in_scan` 게이팅** — 스캔 끝나는 순간 모든 쓰기/시프트 동결. 다음 버튼까지 비디오 정지.
5. **`RAM.Din = pix_out` 피드백 루프** — 모든 모드에서 변환된 픽셀이 RAM에 다시 써짐. INIT(=mode_mux.In0=pix_orig)을 누르면 ROM이 RAM에 덮어씌워지고, THR/BLUR을 누르면 RAM의 현재 값에 변환이 누적. **체이닝은 회로 구조의 자연 결과**.
6. **`RgbLed`로 현재 mode 시각 인디케이터** — `Red=mode[0], Green=mode[1], Blue=any_btn`. INIT=off, THR=red, BLUR=green, spare=yellow + 버튼 누름 동안 파란 플래시. 사용자가 "지금 어느 모드?" 즉시 인지.

### 인터랙션 시나리오 (사용자가 명시한 흐름)

```
[오토틱 ON]
RST 1회 → [ROM에 .mem 로드] → INIT 누름 → 0.3초 픽셀 채워짐 → 원본 표시 (동결)
                              → THR 누름 → 그 위에 임계화 (동결) → BLUR 누름 → 그 위에 블러 (동결)
                              → BLUR 누름 → 더 부드럽게 (동결) → ... 누적
                              → INIT 누름 → 원본 복원 (RAM ← ROM)
                              → [ROM에 다른 .mem 로드] → INIT 누름 → 새 이미지 표시
```

### 테스트 인프라

- [`ScanControllerTest`](../src/main/java/circgen/ScanControllerTest.java): 리셋/버튼 펄스/hold/carry 종료/재트리거 5단계 의도 고정.
- [`ModeSelectTest`](../src/main/java/circgen/ModeSelectTest.java): 리셋/4 버튼 래치/조합 any_btn/스캔 잠금/우선순위 5단계 의도 고정.
- 둘 다 작은 SUBCIRCUIT 단위 → `SimulateMain` 클럭 펄스 패턴. 통합 회로 변경 시 회로 깨지면 이 테스트가 먼저 잡음.

### 적용 회로 / 컴포넌트 수

[`examples/cv/video_cv_demo_256x256.json`](../examples/cv/video_cv_demo_256x256.json) — `.circ` ~65K. SUBCIRCUIT 5개(threshold/blur/line_buffer/scan_controller/mode_select) 임포트, 본 회로 ~20 컴포넌트. Stage A 통합 시연용.

### 확장 (Stage B/C 재사용)

- **버튼 추가**: PriorityEncoder `select_bits` 증가 + Button 추가 + mode_mux 입력 추가 + 변환 SUBCIRCUIT 추가. 컨트롤러 로직(scan_controller, mode_select)은 손 안 댐.
- **A3 Sobel 추가** = btn_sobel + sobel_kernel SUBCIRCUIT + mode_mux In3(spare 자리) 교체. line_buffer는 그대로 재사용.
- **B 컬러** = data_bits 확장 + 변환 SUBCIRCUIT만 폭 늘림.
- **C 분류기** = 별도 분기 (Video 대신 SevenSegment 출력)이지만 트리거 패턴(원샷 스캔 + Counter.Carry 종료)은 동일하게 적용 가능.

### 제약 / 백로그

- 버튼이 momentary라 사용자가 길게 누르면 그 동안 `any_btn=1` 유지 → SRFF는 이미 set 상태라 무영향. mode_select의 Register는 `En=any_btn AND NOT in_scan` 이라 스캔 시작 후엔 `in_scan=1` 으로 잠겨 추가 캡처 안 됨. 안전.
- 동시 두 버튼 누름 → PriorityEncoder가 높은 인덱스 우선. 데모에서 의도적 동시 누름은 비범위.
- 콜드 부팅 시 Counter Q = UNKNOWN → 시뮬 시작 직후 RST 1회 필요 ([CLAUDE.md](../CLAUDE.md) Trap #2 그대로).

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
6. [x] **A2 박스 블러 완료** — `box_blur_kernel`(9픽셀 → 합 → /8 + sat clamp) + `line_buffer_3x3` SUBCIRCUIT(Logisim `ShiftRegister(64)` ×8 + Register ×7 = 15 컴포넌트, ≈34× 감축 vs 515 inline Register) + `video_blur_256x256` 파이프라인(약 27 컴포넌트, 전체 .circ 3258→298 ≈11× 감축, 470K→48K ≈10×). `BlurKernelTest` 10/10. dog.jpg에 부드러운 블러 시각 검증. Row stride 정확 W=256 (이전 1픽셀 가짜 offset도 해소). **메타 교훈**: Logisim 표준 부품(특히 `ShiftRegister`) 먼저 점검하는 원칙을 [`CLAUDE.md`](../CLAUDE.md) §0 워크플로우에 박음. A3 Sobel 이후도 같은 line_buffer 재사용 가능.
7. [x] **Placer 디폴트 = threshold 기반 auto-2D 격자** — 같은 (type, of) 그룹 멤버 ≥16이면 명시 `auto_layout:"2d"` 없이도 자동 격자 배치. 515 Register 체인이 일렬 → 23×23 격자로 압축돼 GUI 부하 해소. `LayoutDefaultTest`가 임계값 양쪽 동작 핀. ([`Placer.java`](../src/main/java/circgen/layout/Placer.java) `AUTO_2D_THRESHOLD`)
8. [x] **circ-gen 부품 24개 일괄 추가 (2026-05-28)** — A/B/C 단계의 필요 부품 전부 + 보편 부품(Tier S/A). 28개 단위 테스트 통과. 카탈로그 SSOT를 [netlist-schema](netlist-schema.md#부품-카탈로그-ssot)로 통합, 문서 4곳 stale "지원 부품" 제거.
9. [ ] A3 Sobel 회로 작성 — 부품은 준비 완료(Multiplier, Subtractor, Absolute, MinMax). gradient magnitude 회로 + Python 레퍼런스 매칭.
