# CPU 시연 가이드 — "Hello, World!"

고급 언어로 쓴 코드를 컴파일해 직접 만든 16비트 CPU 회로에서 돌리고, 그 결과가 터미널(TTY)에
글자로 뜨는 것을 보여준다. 흐름: `hello.c` → `cc.py`(컴파일러) → `asm.py`(어셈블러) →
`hello.mem`(기계어) → CPU ROM → 화면.

## 0. 준비물

- **Logisim Evolution** 앱 (시연에 필수).
- 새 프로그램을 직접 만들 때만: **Java 25**, **Python 3** (회로/툴 빌드용).

## 1. 빠른 시연 — `hello.circ` 열고 실행

프로그램이 ROM에 이미 구워진 즉시실행 파일이라 ROM 로드가 필요 없다.

1. Logisim Evolution에서 **`examples/cpu/hello.circ`** 를 연다 (File → Open).
   - 기본으로 **데모 회로(main)** 가 열린다 — 안에 **Clock**(자동 클럭), **Reset 버튼**, **CPU 박스**, **TTY(터미널)** 가 보인다.
2. **Reset 버튼을 한 번 클릭** (Poke 도구=손 모양으로). → PC가 0으로, TTY 화면이 비워진다.
3. **자동 클럭을 켠다**: `Simulate → Auto-Tick Enabled` (단축키 보통 Ctrl+K).
   - 너무 느리면 `Simulate → Tick Frequency` 를 256 Hz 이상으로 올린다.
4. CPU가 프로그램을 실행하며 **TTY에 `Hello, World!` 가 한 글자씩 떠서 완성**된다.
5. 다시 보고 싶으면 **Reset 버튼을 다시 클릭** → 화면이 지워지고 다음 틱부터 다시 출력된다.

> 메뉴 이름은 Logisim Evolution 버전에 따라 조금 다를 수 있다. 핵심은 "Reset 한 번 → 클럭(틱) 켜기".

## 2. 한 스텝씩 관찰 (선택)

자동 틱 대신 **`Simulate → Tick Once`(보통 Ctrl+T)** 로 클럭을 한 번씩 준다. 한 틱 = 한 명령이라,
명령이 하나씩 실행되며 글자가 하나씩 찍히는 과정을 천천히 볼 수 있다.

## 3. 내 프로그램으로 바꾸기 (`.c` → `.circ`)

`circ-gen/` 디렉터리에서:

```bash
# (최초 1회) 회로/툴 빌드
javac -cp "vendor/jars/*" -d build/classes src/main/java/circgen/*.java \
  src/main/java/circgen/emit/*.java src/main/java/circgen/netlist/*.java \
  src/main/java/circgen/layout/*.java src/main/java/com/cburch/logisim/file/*.java

# 1) 고급 코드 작성 (예: examples/cpu/myprog.c)
#    int main() { print("..."); return 0; }

# 2) 컴파일 → .mem  (cc.py = 컴파일러, asm.py 자동 호출)
cd examples/cpu && python cc.py myprog.c myprog.mem && cd ../..

# 3) 프로그램을 ROM에 구운 .circ 생성
java -cp "build/classes;vendor/jars/*" circgen.BuildDemo \
  examples/cpu/cpu_demo.json examples/cpu/myprog.mem examples/cpu/myprog.circ
```

그 다음 `myprog.circ` 를 열어 1번과 같이 실행한다. (Unix는 클래스패스 구분자 `;` 를 `:` 로.)

지원 문법: 함수·재귀·`int` 지역변수·`if/else`·`while`·`+`/`-`·비교·`print("...")`. 16비트 정수, 곱셈/나눗셈 명령은 없음.

## 4. (참고) 회로에서 직접 ROM 로드

`.circ` 를 새로 굽지 않고 기존 회로에 프로그램만 바꾸려면, datapath 안의 명령 ROM 2개(`irom`,
`irom2`)에 각각 `.mem` 을 Load Image 한다. ROM이 서브회로 안에 있어 번거로우니, 보통은 3번의
`BuildDemo` 로 즉시실행 `.circ` 를 만드는 편이 쉽다.

## 무대 뒤

`hello.c` 한 줄(`print("Hello, World!\n");`)이 컴파일러·어셈블러를 거쳐 기계어가 되고, circ-gen이
JSON으로 합성한 CPU 회로가 그 기계어를 한 명령씩 실행해 MMIO 주소(`0xFF00`)에 글자를 써서 TTY로
보낸다. 각 단계는 Python 레퍼런스 시뮬레이터(`isa_sim.py`)와 헤드리스로 대조 검증된다.
