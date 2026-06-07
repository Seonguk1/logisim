# PLAN — circ-gen + CPU (디지털논리및시스템)

> circ-gen(JSON을 Logisim `.circ` 회로로 컴파일하는 도구)과, 그것으로 생성한 CPU.
> 디지털논리및시스템 텀프 / 포트폴리오. **컴퓨터비전 쪽은 별도 브랜치 `cv/stereo-depth`(worktree)에서 진행 — 이 PLAN은 DL 전용.**

## 확정 방향
- circ-gen = 회로를 JSON으로 기술하면 좌표·배치·배선을 자동 처리해 `.circ`로 컴파일. **결과 회로가 아니라 파이프라인 자체가 산출물.**
- DL 쇼피스 = **circ-gen으로 생성한 16비트 CPU**. 결과(임의 계산)가 복잡 회로를 *반드시* 요구 → 가짜 불가. 작년 최우수(basm: 8비트·레지스터3·어셈블러)를 수직 능가: 데이터 RAM + 스택/call·ret + (스트레치)컴파일러.
- (스트레치) Verilog 백엔드 — 교수 "Logisim 한정" 코멘트 대응. ⚠️ 동치성 검증에 iverilog/verilator 필요(현재 미설치).

## A. circ-gen 도구 + 문서 — 완료
- (A1) circ-gen 코어 검증 — 재작성 불필요, Java25 클린 빌드 + 예제 생성 OK | done
- (A2) 문서 정비(포폴 공개용) — 루트 README, circ-gen/README(소개·시작하기·설계와 작동 원리·레퍼런스), circ-gen/docs/{netlist-schema, authoring-guide, pipeline-architecture}, circ-gen/CLAUDE.md. 죽은 링크·내부 잔재 정리, 흡수 중복(pipeline-design) 삭제 | done
- (A3) 예시 갤러리 — 8비트 ALU 이미지(assets/alu_8bit.png, ExportImage 생성) + 루트 README 갤러리 | done (더 큰 쇼피스는 CPU가 대체)

## B. CPU 쇼피스 — circ-gen으로 생성, basm 수직 능가
> 규격: 16비트, R0–R3 + SP + PC, 플래그 Z·C, Harvard(명령 ROM + 데이터 RAM), **단일 사이클**(RAM/ROM 비동기 읽기 + ALU 조합 → 1틱=1명령), MMIO 예약. opcode ~23개(mov/li/ld/st · add/sub/and/or/xor · cmp · shl/shr · jmp/jz/jnz/jc/jnc · push/pop/call/ret · nop/halt). 검증 척추: P0 오라클과 단계별 대조.
- (P0) ISA 확정 + Python 레퍼런스 시뮬(오라클) | done — circ-gen/examples/cpu/isa_sim.py, self-test sum=15 PASS
- (P1) 데이터패스 (ALU16·레지스터파일·PC·RAM·결선) — 블록별 헤드리스 검증 | status: done — P1.1 ALU16·P1.2 레지스터파일·P1.3 PC+명령ROM·P1.4 데이터RAM·P1.5 단일사이클 결선 전부 PASS(오라클 일치). datapath.json = import 합성.
- (P2) 제어/실행 (마이크로코드 ROM: {opcode,zf,cf}→16비트 제어워드) — 프로그램 ↔ 오라클 자율 실행 일치 | status: done — cpu.json(datapath+ucode ROM), CpuTest 12스텝 자율 실행 오라클 일치 PASS
- (P3) 스택·함수 (call/ret 재귀) + 다중 프로그램 검증 인프라(런타임 ROM 주입) | status: done — SimulateMain.loadRom + CpuRecursionTest, 재귀 f(5)=15 깊이5 자율 실행 오라클 일치 PASS
- (P4) 어셈블러 (Python, asm→기계어) — 오라클·하드웨어 양쪽 일치 | status: done — asm.py(2-pass, 전체 ISA, .mem), 자기검증(손인코딩 비트일치+오라클) + CpuAsmTest e2e(asm→.mem→하드웨어 f(5)=15) PASS
- (P5) 컴파일러 (Python, 고수준 언어→asm; 함수·재귀) | status: done — cc.py(렉서·파서·코드젠, ISA무변경 R3=FP규약). 자기검증 sum/fib/gcd 오라클 일치 + CpuCompiledTest(fib.c→하드웨어 fib(10)=55) PASS. C소스→게이트 툴체인 닫힘.
- (P6) MMIO 터미널 출력 "Hello, World!" — 고급코드→ROM→화면 텍스트 시연 | status: done — 13개 테스트(Python3+Java10) PASS, hello.circ 즉시실행 데모
  - (P6a) circ-gen TTY 부품 (FactoryRegistry+PortSpec) | done
  - (P6b) datapath MMIO: mem_addr==0xFF00 → tty_we·tty_data 출력 | done
  - (P6c) cpu.json tty 신호 출력 노출 (TTY 표시는 데모로 이동) | done
  - (P6d) 오라클 isa_sim out 버퍼 캡처 | done
  - (P6e) cc.py print("...") 빌트인 | done
  - (P6f) hello.c→hello.mem, CpuHelloTest e2e == "Hello, World!\n" | done
  - (P6g) cpu_demo.json(Clock+버튼+TTY)+BuildDemo+hello.circ+DEMO.md 시연가이드 | done
  - (P6fix) HALT 정지 버그 — HALT 후 PC가 안 멈춰 재실행(출력 반복). halted 래치+PC freeze | done — CpuHaltTest PASS, 14개 전체 회귀 OK
- (P6later) MMIO 입력(키보드)·숫자출력(print_int)·실행 시각화 | pending [보너스]
- (P7) README 쇼피스 + cpu/ 문서 | status: blocked(남은 항목 사용자 대기: 흐름 GIF/영상 캡처, cpu/README 심화는 선택) — CPU 섹션을 "5단계 파이프라인 CPU" 중심으로 재구성(사용자 요청) 완료: 헤딩·도입·불릿 파이프라인 우선, fib/hello는 단일사이클 구현으로 정직하게 귀속, pipeline.png(사용자 첨부) 삽입됨. 남은 것: ① 파이프라인 흐름 GIF/영상(사용자 캡처), ② cpu/README 심화(선택). (이전 blocked: 루트 README 쇼피스 섹션 자체는 완료, 커밋 4e7c398.)

## C. Verilog 백엔드 — 스트레치
- (C1) Netlist→`.v` emitter + Main 확장자 분기 + ALU 동치성 테스트(Logisim 시뮬 ↔ Verilog 시뮬) | pending [iverilog/verilator 설치 필요]

## D. 파이프라인 CPU — 스트레치 (최종 목표)
> 같은 ISA를 파이프라인 마이크로아키텍처로 재구현. **단일 사이클(P0~P6)은 절대 안 건드리고 별도 파일 `pipeline_*.json`으로.** stall-only(포워딩 없음), 5단계 IF·ID·EX·MEM·WB. ISA·asm.py·cc.py·isa_sim.py·테스트 프로그램 전부 재사용 — 파이프라인이 맞다=같은 최종상태(오라클 일치). 단계 시각화로 병렬 흐름 + 거품(bubble)이 보임.
- (PP0) 설계 문서 (단계·파이프라인 레지스터·해저드 stall 규칙·HALT drain) | done — examples/cpu/pipeline-design.md
- (PP1) 스켈레톤: 5단계 + 파이프라인 레지스터 + dual-read IF + WB 되쓰기 — 의존성 없는 프로그램 ↔ 오라클 | status: done — PP1a~PP1e 전부 PASS. pipeline_core(5단계+18 파이프라인레지스터)가 LI 프로그램 자율실행 R0~R3 오라클 일치. **파이프라인 첫 자율 실행 성공.** (loadRom 라벨주입이 nested 서브회로 ROM에 안 먹어 PP1e는 baked 프로그램 — 추후 확인.)
- (PP2) 데이터 해저드 인터록(스코어보드) stall — 의존성 프로그램 ↔ 오라클 | status: done — hazard 스코어보드(ID rd·rs vs EX/MEM/WB 쓰기) → stall(IF/IFID 정지+IDEX 거품). PipelineHazardTest(LI R0,5/LI R1,3/ADD R0,R1=8) PASS. loadRom IMEM 접두사 주입 수정. 7개 파이프라인 테스트 PASS.
- (PP3) 제어 해저드(분기 redirect+flush) — JMP/조건분기 ↔ 오라클 | status: done — JMP redirect+flush + 조건분기(플래그 레지스터 WB쓰기·디코더읽기, alu_z/c 스레딩, 플래그 해저드 stall). PipelineBranchTest·PipelineCondBranchTest PASS, 9/9. 루프·조건 실행 가능.
- (PP4) 진짜 프로그램 검증 + 스택 — 루프(gcd)·재귀 ↔ 오라클 | status: blocked — PP4a done: gcd(while+if+sub) 파이프라인 실행 R0=R1=12 오라클 일치. PipelineGcdTest PASS, 10/10. **진짜 루프 프로그램이 파이프라인에서 돈다.** PP4b 스택/call/ret/재귀는 큰 작업(SP+RET 메모리 리다이렉트) — PP5 시각화와 우선순위 비교 필요.
- (PP6g) 글자판 상하반전 수정 — DotMatrix Col 비트는 bit0=아래행인데 폰트를 bit0=위행으로 깔아 글자가 뒤집힘(NOP→NOb). gen_font 행 비트 역순(1<<(5-r)) | status: done — op_glyph ROM 재생성, PipelineGlyphTest col 값 갱신(LI col4 32→1 등). 8/8 PASS, pipeline.circ 재생성. GUI 재확인 필요.
- (PP6f) 글자판 텍스트 가독성 — 글자 사이 간격(갭) 추가로 겹침 해소(5×6 글자, 셀6열=글자5+갭1, 15→18열, rows=6 유지) | status: done — gen_font CELL_W=6/NCOLS=18, op_glyph 18열 ROM + disp_* cols=18 재생성. 8/8 회귀 PASS, pipeline.circ 재생성. col0/col4 불변(글자0)이라 PipelineGlyphTest 유지.
- (PP6e) 레지스터 값 큰 16진수 HexDigit 디스플레이 — 격리실험으로 HexDigit은 무죄·BitSelector(group=4) 슬라이스가 헤드리스 깨짐 확인(Test A/B/C). Splitter로 니블 슬라이스하면 안전 → r0~r3를 4자리 HexDigit으로 | status: done — r0~r3 각 Splitter(16→니블4) + HexDigit 4자리(16개). 8/8 회귀 PASS, pipeline.circ 재생성. 큰 16진수로 값 표시(예 000C). PP6d의 핀 10진수는 백업·pc/op용으로 유지.
- (PP6d) 데모 정리 — pc 점격자 제거(글자판이 대체) + 레지스터 값 가독성 | status: done — 격자(DotMatrix+decoder) 제거(글자판이 흐름 표현). 레지스터 가독성: HexDigit 디스플레이는 헤드리스 시뮬을 깨뜨려(아래 메모) 포기, 대신 circ-gen buildIoPinAttrs에서 **다비트 출력핀 radix=10진수**로 — 부품 0개라 시뮬 안전, r0~r3·pc·op 전부 "12" 식으로 읽힘. 12/12 회귀 PASS. **메모: 디스플레이 부품(DotMatrix rows≥7, HexDigit 16개 등)을 main에 많이 넣으면 헤드리스 propagate가 정착 못함(simLimit/반복 무관, 원인 미해결). 글자판 5개(rows=6)는 OK. 향후 무거운 시각화는 별도 비검증 회로로.**
- (PP6) 단계별 라이브 명령어 mnemonic 표시 (사용자 선택: 각 단계가 지금 실행 중 어셈블리를 글자로, 틱마다 흐름, stall=거품) | status: done — PP6a opcode 스레딩+EX거품(PipelineOpcodeTest). PP6-fix: 처음엔 op_glyph를 서브회로 박스로 둬 글자가 안 보였고(CORE-박스 함정 재발), DotMatrix를 main에 직접 두려니 시뮬이 깨짐 — 원인은 **DotMatrix rows=7 + cols≥8 조합이 헤드리스 시뮬을 깨뜨림**(rows=6은 cols=20까지 안전, 격리 실험으로 확인). 폰트를 5×6으로 바꾸고 column 모드 DotMatrix(rows=6 cols=15)로 전환. op_glyph=15열 ROM 뱅크(col0..14 6비트), main에 보이는 DotMatrix 5개(disp_*). PP6b op_glyph(opcode→5×7폰트→DotMatrix 7×15, gen_font.py 생성, PipelineGlyphTest NOP/LI/ADD 일치), PP6c main에 글자판 5개(IF→WB, 단계 위 y=2). 13/13 PASS, pipeline.circ 재생성. ⚠️GUI 확인필요: DotMatrix 비트순서(col0=bit0)·글자 가독성 — 거울/뒤집힘이면 gen_font 비트순서만 수정. 이전 PP6a: opcode 단계별 스레딩(if_op=instr[15:11], id_op 존재, ex/mem/wb_op 레지스터 + EX 거품→NOP(op0) mux), main에 if_op..wb_op 핀 노출. PP6b: 폰트 생성(Python 5×7) + op_glyph 서브회로(opcode→행ROM7개→DotMatrix row 15×7). PP6c: main에 글자판 5개(if_op..wb_op) 단계 위 배치 + 회귀 + 재생성. opcode표=isa_sim(0NOP 1HALT 2MOV 3LI 4LD 5ST 6ADD 7SUB 8AND 9OR 10XOR 11CMP 12SHL 13SHR 14JMP 15JZ 16JNZ 17JC 18JNC 19PUSH 20POP 21CALL 22RET).
- (PP7) 데모 프로그램 = a+b=7 — 구워진 IMEM을 LI R0,4/LI R1,3/ADD R0,R1/HALT로 교체. HexDigit이 R0=0007 표시 + ADD 데이터해저드 stall(거품) 시연. 데모=테스트(주입없이 baked 실행)로 R0=7+stall 핀. TTY/스택/print_int 불필요(메커니즘은 PipelineHazardTest가 이미 검증). | status: done — if_stage IMEM0/1 contents=[6144,4,6656,3,12416,2048]로 교체, PipelineDemoTest 신규(baked R0=7+stall sawStall) PASS. PipelineTest는 자기 LI×4를 loadRom 주입하게 전환(의도 보존, baked는 데모 전용). pipeline.circ 재생성. 9/9 회귀 OK. 데모 가독성: r0~r3 HexDigit 맨왼쪽 자리에 라벨 R0:~R3: 추가(라벨 충돌 회피 위해 콜론). | status: done — 틱별 트레이스 확인(R0=4@t5, R1=3@t9, R0=7@t13). 보수적 스코어보드(LI의 rs필드도 읽기로 취급)로 과stall 多 — 데모 더 깔끔히 하려면 reads_rs/reads_rd ROM으로 정밀화 가능(미실행, 사용자 결정 대기).
- (PP8) 데모 임팩트↑ = 곱셈 6×7=42 (반복덧셈 루프) — a+b가 trivial이라 교체. multiply.asm→asm.py→.mem, 오라클(isa_sim) R0=42 대조, IMEM 굽기, PipelineDemoTest를 R0=42로 갱신. 루프라 분기 redirect/flush + stall까지 시연(파이프라인다움↑), R0이 0→7→…→42로 화면에서 자람. 새 회로 없음(루프·분기는 이미 동작). | status: done — multiply.asm 작성, asm.py로 .mem(13워드), 오라클 R0=42/R2=0 일치. IMEM contents=[6144,0,6656,7,7168,6,7680,1,12416,15744,32768,8,2048] 굽기, PipelineDemoTest R0=42/R1=7/R2=0+stall(250틱)로 갱신. pipeline.circ 재생성. 9/9 회귀 OK.
- (PP5) 단계 시각화(각 단계 PC·명령 표시) + 데모 회로 | status: done — PP5c 정정(합의대로 main에 5단계 보이게): pipeline_core를 main으로 승격(IF/ID/EX/MEM/WB 서브회로가 toplevel에 그대로 보임)+viz 내장, 옛 CORE-박스 main 삭제, clk/rst 핀 유지(GUI poke=임의 틱), 테스트 6개 CIRCUIT="main"으로 retarget(데모=테스트 단일 소스). 11/11 PASS, pipeline.circ 재생성. (루트 Dbg.java는 옛 pipeline_core 참조하나 빌드 비포함 스크래치라 그대로 둠.) 이전: PP5a: pipeline_core가 단계별 pc(if_pc..wb_pc)+stall 노출(pc 4단 스레딩). PP5b: main을 진짜 pipeline_core 인스턴스로 교체(가짜 5단계+pc체인 제거) → Clock+Button 구동, pc→DotMatrix격자, r0..r3→핀, stall→LED. PipelineVizTest: 단계별 pc가 엄격감소 대각선(12>11>10>9>8)+r0..r3=5,6,7,8 실행 일치 PASS, 11/11 회귀 OK. pipeline.circ 재생성. 데모 baked=LI 4개(대각선+2~4틱 stall 거품). [옵션] gcd를 baking하면 분기 flush+데이터 stall까지 보임.
