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

## 컴퓨터비전을 회로로

circ-gen으로 컴퓨터비전 기술을 회로로 구현한 응용을 다룬다.

<!-- 컴퓨터비전 작품 미정 — 확정 후 내용과 링크 채움 -->
> 🖼 *(내용 추가 예정)*

## 라이선스

Logisim Evolution([GPL-3.0](https://github.com/logisim-evolution/logisim-evolution))을 라이브러리로 임베드. circ-gen, 인식기, 문서는 직접 작성.
