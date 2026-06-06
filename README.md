# circ-gen — JSON으로 적으면 Logisim 회로가 되는 생성기

**circ-gen**은 회로를 GUI로 그리는 대신 **JSON으로 기술하면 Logisim Evolution 회로(`.circ`)로 만들어 주는** 도구이다. 어떤 부품을 어떻게 연결할지만 적으면 좌표, 배치, 자동 배선, 정합성 검증을 거쳐 회로가 생성된다.

> Verilog 같은 *합성용 HDL*이 아니다. circ-gen은 **Logisim Evolution의 시각적이고 교육적인 환경**을 겨냥한다 — 합성 HDL은 실제 하드웨어로 가지만, 게이트가 보이고 스위치를 누르고 신호가 전파되는 걸 눈으로 보는 그 경험은 주지 못한다.

---

## 이점

Logisim은 GUI로만 회로를 그릴 수 있어서, 크거나 반복적이거나 프로그램으로 만들어야 하는 회로는 손으로 그리기 번거롭고 시간이 많이 든다. circ-gen은 다음을 가능하게 한다.

- **반복 구조와 대형 회로 자동 생성** — `foreach`로 수백 개 부품을 몇 줄로
- **파라메트릭** — 비트폭이나 크기를 숫자 하나로 바꿔 재생성
- **버전관리, diff, 리뷰** — 텍스트라 가능 (`.circ` XML은 사실상 diff 불가)
- **프로그램이나 AI로 회로 생성** — 회로 명세가 텍스트라서, 사람이 그리기 어려운 회로도 알고리즘이나 데이터로부터 만들어낼 수 있다
- **빌드 시점 검증** — 미연결 net, 드라이버 충돌, 비트폭 불일치를 자동 차단

쓰는 사람: **Logisim으로 디지털 논리를 배우거나, 가르치거나, 만드는 사람.**

## 예시 작품

### 8비트 ALU

`alu_8bit.json` (204줄)로 기술하면, 좌표와 배선을 한 줄도 적지 않아도 circ-gen이 자동으로 배치하고 이어 완성한 8비트 ALU 회로가 나온다.

![circ-gen으로 생성한 8비트 ALU](assets/alu_8bit.png)

## 기본 사용법 — 전가산기

전가산기(full adder)를 만들고 싶다면, 부품과 연결을 JSON으로 적는다 (`full_adder.json`):

```json
{ "main": "main",
  "circuits": [{
    "name": "main",
    "io": { "in": ["A", "B", "Cin"], "out": ["Sum", "Cout"] },
    "components": [
      {"id":"x1", "type":"XOR", "in":["A","B"],   "out":"p"},
      {"id":"x2", "type":"XOR", "in":["p","Cin"], "out":"Sum"},
      {"id":"a1", "type":"AND", "in":["A","B"],   "out":"g1"},
      {"id":"a2", "type":"AND", "in":["p","Cin"], "out":"g2"},
      {"id":"o1", "type":"OR",  "in":["g1","g2"], "out":"Cout"}
    ]
  }] }
```

명령 한 줄을 실행하면 `.circ` 파일이 생성된다 (빌드 준비는 [`circ-gen/`](circ-gen/) 참조):

```bash
java -cp "circ-gen/build/classes;circ-gen/vendor/jars/*" \
     circgen.Main full_adder.json full_adder.circ
```

생성된 `.circ`를 Logisim Evolution에서 열면, 좌표나 배선을 직접 그리지 않았는데도 완성된 회로가 나타난다:

<!-- circ-gen이 생성한 full_adder.circ를 Logisim에서 연 모습 -->
> 🖼 *(생성된 full_adder 회로 내부 모습 — 이미지 추가 예정)*

## 16비트 CPU를 회로로

circ-gen으로 **고급 언어를 게이트에서 실행하는 16비트 CPU**를 생성했다. C 유사 코드가 어셈블리 → 기계어 → **순수 논리 게이트**로 내려가 돌아간다. 결과(임의 계산)가 복잡한 회로를 *반드시* 요구하므로 — 가짜로는 안 나온다.

- **풀 툴체인** — 컴파일러·어셈블러(Python)가 C 유사 소스를 기계어로 낮추고, ROM에 구워 클럭을 주면 게이트가 실행한다. 재귀(`fib(10)=55`·`gcd`)부터 MMIO 터미널 `"Hello, World!"`까지. ISA ~23개 opcode, Harvard(명령 ROM + 데이터 RAM), 마이크로코드 제어.
- **단일사이클 → 파이프라인** — 같은 ISA를 **5단계 파이프라인**(IF·ID·EX·MEM·WB)으로 재구현. 포워딩 없는 stall 인터록으로 데이터·제어·플래그 해저드를 처리한다.
- **검증** — 모든 프로그램의 최종 상태가 Python 레퍼런스 시뮬(오라클)과 **일치**함을 헤드리스 테스트로 확인. 결과가 이 회로의 실제 실행 없이는 안 나온다 = **가짜 불가**.

**시연(파이프라인)** — 클럭을 줄 때마다 **각 단계 디스플레이에 지금 실행 중인 명령어가 글자로** 뜨고(`LI`→`ADD`→`JMP`…) 명령들이 단계를 타고 대각선으로 흐른다. 해저드가 걸리면 거품(`NOP`)이 흘러들어가고 stall LED가 켜진다 — **파이프라이닝의 병렬 실행과 거품이 눈에 보인다**. 레지스터 값은 16진수로 표시.

> 🖼 *(파이프라인 명령어 흐름 — GIF 추가 예정)*

설계는 [`examples/cpu/pipeline-design.md`](circ-gen/examples/cpu/pipeline-design.md), 단일사이클 데모 가이드는 [`examples/cpu/DEMO.md`](circ-gen/examples/cpu/DEMO.md) 참조.

## 컴퓨터비전을 회로로

circ-gen으로 **손글씨 숫자를 알아보는 신경망을 순수 논리 게이트로** 합성했다. CPU도 소프트웨어도 없이 게이트만으로 추론한다 — 학습은 오프라인(Python), 추론은 회로. 온디바이스 AI(NPU)가 GPU로 학습한 가중치를 칩에 굽는 방식 그대로다.

- **입력** — 16×16 이진 숫자(0~9). 폰으로 찍은 사진을 Python이 정규화해 ROM에 `Load Image`로 굽는다.
- **회로** — 스캔 카운터가 픽셀을 한 클럭씩 훑으며 클래스별로 `(픽셀 ? 가중치 : 0)`을 누산 → argmax → 숫자. **곱셈기 0개** — 이진 입력이라 가중치를 더할지 말지만 정하면 된다. 인식 1회 256클럭, 가중치는 클래스별 ROM(학습된 int8).
- **검증** — 회로 출력(점수·argmax)이 numpy 양자화 모델과 **비트일치**함을 헤드리스 테스트로 확인. MNIST 테스트셋 **90.5%**. 결과가 이 회로의 실제 연산 없이는 안 나온다 = **가짜 불가**.

**시연** — 숫자 이미지를 ROM에 Load하고 START. 7-세그먼트는 처음엔 꺼져 있다가, 획이 그려지면서 디스플레이가 **실시간으로 추측을 바꾼다** (*어 5? 7? … 3!*) → 누산이 끝나면 최종 숫자가 점등. 이 "생각하는 과정"이 게이트가 정말로 계산하고 있음을 보여준다.

> 🖼 *(시연 스크린샷 — 추가 예정)*

설계 동기는 [`docs/recognizer-design.md`](docs/recognizer-design.md), 구현·재현·검증은 [`cv/`](cv/README.md) 참조.

## 라이선스

Logisim Evolution([GPL-3.0](https://github.com/logisim-evolution/logisim-evolution))을 라이브러리로 임베드. circ-gen, 인식기, 문서는 직접 작성.
