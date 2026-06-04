# PLAN — circ-gen × 컴퓨터비전 텀프 (재설계)

> 같은 교수의 두 텀프를 한 레포로(면담 승인). DL = 파이프라인/과정 자체가 산출물, CV = circ-gen으로 만든 게이트 신경망 인식기.
> 기존 구현은 전부 검증용 임시 — 교훈만 수확하고 재설계한다.

## 확정 방향
- 아키텍처: **C 먼저** (타겟 비종속 IR + Logisim 백엔드 + 간단 회로만 Verilog 동치성 증명) → **A로 확장 가능**하게 설계.
- CV 헤로: **B = 순수 게이트 신경망 인식기** (오프라인 학습 → 가중치 ROM → 게이트 추론). 라이브 확신도 시각화. 인식 클래스는 재학습으로 교체 가능(late-binding).
- 시연: Logisim Evolution. 데모 영상 = GUI 화면녹화(Video는 헤드리스 렌더 불가).
- 교수 코멘트("Logisim 한정 → 포폴 약함")에 대한 답 = 타겟 비종속 IR + Verilog 백엔드.

## 단계
- (S1) 설계 문서 작성 — circ-gen 파이프라인(IR·단계·백엔드 분리·어려움/해결/메트릭) + 게이트 신경망 인식기 설계 | status: done (docs/pipeline-design.md + docs/recognizer-design.md)
- (S2) circ-gen 검증 — 재작성 불필요 확인(코어 유지). Java25 클린 빌드 + full_adder/jkff/ALU(57KB) 생성 OK | status: done
- (S2b) Hough/CV-실험 잔재 정리 — examples/cv·video_* + Hough/CV 파이프라인 테스트 삭제(컴파일러/부품 테스트는 유지) | status: done (60파일 삭제; 컴파일러+MultiplierTest 검증)
- (S3) Verilog 백엔드(간단 구조 회로) + 동치성 테스트(예: ALU, 양쪽 testbench 통과) | status: pending [다음 작업. ⚠️ 동치성 검증에 Verilog 시뮬레이터(iverilog/verilator) 필요 — 현재 미설치라 사용자 세션에서. Netlist→.v emitter + Main 확장자 분기.]
- (S4) 게이트 신경망 인식기 — 오프라인 학습 → 가중치 ROM → MAC → argmax → 표시 | status: done (코어 12/12 oracle 검증; 데모 회로 빌드 완료, GUI 시각검증만 사용자 몫)
  - S4.1 오프라인 트레이너 + oracle (8×8 이진, 4 도형, 단층 선형, holdout 100%) | done
  - S4.2 argmax4 커널 + 테스트 (12/12 oracle) | done
  - S4.3+4.4 순차 인식기(scan+MAC+argmax) + e2e 테스트 (12/12 score+class) | done — 헤드리스 검증 완료
  - S4.5 GUI 데모 회로(DipSwitch 입력·HexDigit·원샷스캔) + 화면 시각검증 | status: blocked — 인식기 폐기·스테레오 깊이 인식으로 CV 재설계(대화 합의). 새 PLAN은 cv 전용 브랜치에서 확정.
- (S5) 시연 폴리시 + 화면녹화 + 2-독자 README(DL/CV) | status: pending [README(루트+인식기)·데모 흐름 문서 완료. 남은 것=GUI 화면녹화(사용자), 평가용 2-독자 분리는 선택]
- (스트레치) A — 인식기 Verilog 합성 / 라이브 비전 스테이션 | status: pending

## 디지털논리 쇼피스 — CPU (circ-gen으로 생성, basm 수직 능가)
> "회로를 생성하는 컴파일러(circ-gen)로 CPU를 생성하고 그 위에서 프로그램을 돌린다." 결과(임의 계산)가 복잡 회로를 *반드시* 요구 → 가짜 불가. basm(8비트·레지스터3·어셈블러)을 넘음: 16비트 + 데이터RAM + 스택/call·ret + (스트레치)컴파일러.
> 규격: 16비트, R0–R3+SP+PC, Z·C 플래그, Harvard(명령ROM+데이터RAM), 멀티사이클, MMIO 예약. 명령 ~16개. 검증 척추: P0의 Python 오라클과 단계별 대조.
- (P0) ISA 확정 + Python 레퍼런스 시뮬레이터(오라클) | status: done (isa_sim.py, self-test sum=15 PASS)
- (P1) 데이터패스 (ALU16·레지스터파일·PC·RAM·버스) — 블록별 헤드리스 검증 | pending
- (P2) 제어/실행 (멀티사이클 FSM·디코더) — 작은 프로그램 ↔ 오라클 일치 | pending
- (P3) 스택·함수 (SP·push/pop·call/ret·load/store) — 재귀 프로그램 일치 | pending
- (P4) 어셈블러 (Python, asm→기계어) — 오라클·하드웨어 양쪽 일치 | pending
- (P5) 컴파일러 (Python, 고수준 언어→asm; 함수·재귀) | pending [스트레치]
- (P6) MMIO(터미널/디스플레이) + 데모(REPL/프로그램 교체) + README 쇼피스 | pending
