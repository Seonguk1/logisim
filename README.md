# circ-gen — JSON으로 적으면 Logisim 회로가 되는 생성기

**circ-gen**은 회로를 GUI로 그리는 대신 **JSON으로 기술하면 Logisim Evolution 회로(`.circ`)로 만들어 주는** 도구이다. 어떤 부품을 어떻게 연결할지만 적으면 좌표, 배치, 자동 배선, 정합성 검증을 거쳐 회로가 생성된다.

> Verilog 같은 *합성용 HDL*이 아니다. circ-gen은 **Logisim Evolution의 시각적이고 교육적인 환경**을 겨냥한다 — 합성 HDL은 실제 하드웨어로 가지만, 게이트가 보이고 스위치를 누르고 신호가 전파되는 걸 눈으로 보는 그 경험은 주지 못한다.

---

# 이점

Logisim은 GUI로만 회로를 그릴 수 있어서, 크거나 반복적이거나 프로그램으로 만들어야 하는 회로는 손으로 그리기 번거롭고 시간이 많이 든다. circ-gen은 다음을 가능하게 한다.

- **반복 구조와 대형 회로 자동 생성** — `foreach`로 수백 개 부품을 몇 줄로
- **파라메트릭** — 비트폭이나 크기를 숫자 하나로 바꿔 재생성
- **버전관리, diff, 리뷰** — 텍스트라 가능 (`.circ` XML은 사실상 diff 불가)
- **프로그램이나 AI로 회로 생성** — 회로 명세가 텍스트라서, 사람이 그리기 어려운 회로도 알고리즘이나 데이터로부터 만들어낼 수 있다
- **빌드 시점 검증** — 미연결 net, 드라이버 충돌, 비트폭 불일치를 자동 차단

쓰는 사람: **Logisim으로 디지털 논리를 배우거나, 가르치거나, 만드는 사람.**

# 기본 사용법 — 전가산기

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
java -cp "circ-gen/build/classes;circ-gen/vendor/jars/*" circgen.Main full_adder.json full_adder.circ
```

생성된 `.circ`를 Logisim Evolution에서 열면, 좌표나 배선을 직접 그리지 않았는데도 완성된 회로가 나타난다:

![circ-gen으로 생성한 full_adder](assets/full_adder.png)

# 예시 작품

## 8비트 ALU

`alu_8bit.json` (204줄)로 기술하면, 좌표와 배선을 한 줄도 적지 않아도 circ-gen이 자동으로 배치하고 이어 완성한 8비트 ALU 회로가 나온다.

![circ-gen으로 생성한 8비트 ALU](assets/alu_8bit.png)
---

## 5단계 파이프라인 CPU

circ-gen으로 **명령이 단계를 흘러가며 실행되는 16비트 파이프라인 CPU**를 생성했다. C 유사 코드가 어셈블리 → 기계어 → **순수 논리 게이트**로 내려가고, 게이트 위에서 명령들이 **IF·ID·EX·MEM·WB** 다섯 단계를 겹쳐 타고 흐른다.

- **5단계 파이프라인** — IF(인출)·ID(디코드)·EX(실행)·MEM(메모리)·WB(되쓰기)로 한 명령을 나눠 여러 명령을 동시에 처리한다. 포워딩 없는 stall 인터록으로 데이터·제어·플래그 해저드를 막고, 단계마다 실행 중인 명령을 글자판에 띄워 **명령이 흐르고 거품(bubble)이 생기는 과정을 눈으로 본다**.
- **풀 툴체인** — 컴파일러·어셈블러(Python)가 C 유사 소스를 기계어로 낮추고, ROM에 구워 클럭을 주면 게이트가 실행한다. 같은 ISA의 단일사이클 구현에선 재귀(`fib(10)=55`·`gcd`)부터 MMIO 터미널 `"Hello, World!"`까지. ISA ~23개 opcode, Harvard(명령 ROM + 데이터 RAM), 마이크로코드 제어.
- **검증** — 모든 프로그램의 최종 상태가 Python 레퍼런스 시뮬(오라클)과 **일치**함을 헤드리스 테스트로 확인.

![circ-gen으로 생성한 pipeline](assets/pipeline.png)

설계는 [`examples/cpu/pipeline-design.md`](circ-gen/examples/cpu/pipeline-design.md), 단일사이클 데모 가이드는 [`examples/cpu/DEMO.md`](circ-gen/examples/cpu/DEMO.md) 참조.

# 컴퓨터비전을 회로로

circ-gen 위에 컴퓨터비전을 두 방향으로 올렸다. — 학습된 신경망으로 **추론**하는 손글씨 숫자 인식, 그리고 컨볼루션 필터로 **영상처리**하는 만화 변환. 둘 다 CPU도 소프트웨어도 없이 순수 게이트로 돌고, 회로 출력이 numpy 레퍼런스와 **비트일치**함으로 '진짜 회로가 한 일'임을 증명한다.

## 손글씨 숫자 인식 — 추론을 게이트로

circ-gen으로 **손글씨 숫자를 알아보는 신경망을 순수 논리 게이트로** 합성했다. CPU도 소프트웨어도 없이 게이트만으로 추론한다 — 학습은 오프라인(Python), 추론은 회로. 온디바이스 AI(NPU)가 GPU로 학습한 가중치를 칩에 굽는 방식 그대로다.

- **입력** — 16×16 이진 숫자(0~9). 폰으로 찍은 사진을 Python이 정규화해 ROM에 `Load Image`로 굽는다.
- **회로** — 스캔 카운터가 픽셀을 한 클럭씩 훑으며 클래스별로 `(픽셀 ? 가중치 : 0)`을 누산 → argmax → 숫자. **곱셈기 0개** — 이진 입력이라 가중치를 더할지 말지만 정하면 된다. 인식 1회 256클럭, 가중치는 클래스별 ROM(학습된 int8).
- **검증** — 회로 출력(점수·argmax)이 numpy 양자화 모델과 **비트일치**함을 헤드리스 테스트로 확인. MNIST 테스트셋 **90.5%**. 결과가 이 회로의 실제 연산 없이는 안 나온다 = **가짜 불가**.

![검출기](assets/cv_demo.png)

설계 동기는 [`docs/recognizer-design.md`](docs/recognizer-design.md), 구현·재현·검증은 [`cv/`](cv/README.md) 참조.

## 만화 이미지 변환 — 영상처리를 게이트로

circ-gen으로 **사진을 만화로 바꾸는 영상처리 파이프라인을 순수 논리 게이트로** 만들었다. GPU나 ISP가 하는 컨볼루션 필터링을, 소프트웨어 없이 게이트가 직접 픽셀을 훑으며 수행한다. 버튼을 누를 때마다 효과가 현재 화면에 **누적**된다 — 블러 → 색 양자화 → 외곽선을 차례로 쌓으면 카툰이 된다.

- **입력** — 256×256 컬러 사진(24비트 RGB). 원본을 `IMG` ROM에 두고, **RST**로 프레임버퍼에 불러온다.
- **회로** — 픽셀마다 3×3 이웃을 랜덤액세스로 읽어 필터 한 단계를 적용한다: **BLUR**(R/G/B 채널별 평균), **POST**(상위 비트만 남겨 색 양자화), **EDGE**(이웃 명암차 = 형태학적 그라디언트로 외곽선을 뽑아 포스터 색 위에 검은 선 = 카툰). Video는 되읽기가 안 돼 **RAM 2개를 핑퐁**하며 효과를 누산하고, EDGE 문턱값은 **슬라이더**로 외곽선 굵기를 조절한다. 스캔 1회 ~59만 클럭.
- **검증** — 4개 필터 모드(블러·포스터·엣지·항등) 전부 회로 출력이 **numpy 레퍼런스와 비트일치**함을 헤드리스 테스트(ConvTest·FbTest·GuiTest)로 확인. 결과가 게이트의 실제 컬러 컨볼루션 없이는 안 나온다.

![만화 변환](assets/cv_demo2.png)

구현·검증 코드는 [`cv/cartoon/`](cv/cartoon/), 단계별 빌드 로그는 [`cv/PLAN.md`](cv/PLAN.md) 참조.

## 라이선스

Logisim Evolution([GPL-3.0](https://github.com/logisim-evolution/logisim-evolution))을 라이브러리로 임베드. circ-gen, 인식기, 문서는 직접 작성.
