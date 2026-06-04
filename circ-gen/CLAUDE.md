# circ-gen 작업 가이드 (에이전트용)

circ-gen에서 코드나 회로를 작업할 때 먼저 보는 문서다. 사람용 소개는 [../README.md](../README.md).

circ-gen은 JSON으로 Logisim Evolution 회로(`.circ`)를 생성하는 Java 도구다. 부품과 연결만 적으면 좌표, 배치, 배선을 자동으로 처리한다.

## 어디를 볼까

| 하려는 일 | 문서 |
|---|---|
| 부품 type, port, attribute 확인 | [docs/netlist-schema.md](docs/netlist-schema.md) (부품 카탈로그) |
| JSON 회로 작성 패턴 | [docs/authoring-guide.md](docs/authoring-guide.md) (쿡북) |
| 코드 구조, 새 부품이나 기능 추가 위치 | [docs/pipeline-architecture.md](docs/pipeline-architecture.md) |
| 빌드 명령, 자주 겪는 함정 | 이 문서 (아래) |

## 빌드 / 실행

이 디렉터리에서 실행한다. 경로 구분자는 Windows에서 `;`, Unix에서 `:`.

```bash
# 컴파일
javac -cp "vendor/jars/*" -d build/classes \
  src/main/java/circgen/Main.java src/main/java/circgen/emit/*.java \
  src/main/java/circgen/netlist/*.java src/main/java/circgen/layout/*.java

# 실행 (JSON → .circ)
java -cp "build/classes;vendor/jars/*" circgen.Main examples/full_adder.json build/full_adder.circ
```

## 회로 작성 워크플로우

### 크기별 전략

| 부품 수 | 권장 |
|---|---|
| ~50 | 한 회로로 직접 작성 |
| 50~150 | SUBCIRCUIT 한두 개로 모듈 분리 |
| 150~300 | `foreach` 매크로 + SUBCIRCUIT 여러 개 |
| 300+ | 파일 분리(`imports`) + 매크로 + 단계적 빌드 검증 |

### 먼저 Logisim 표준 부품을 확인

회로를 짜기 전에 "이 패턴이 Logisim 표준 부품에 이미 있는가"를 확인한다. 기본 게이트로 직접 조립하면 부품 수가 폭증해 GUI가 무거워진다. 표준 부품이 있으면 그것을 쓰고, circ-gen에 없으면 게이트로 만들기보다 circ-gen에 부품을 추가하는 편이 보통 더 싸다. (라인버퍼를 개별 레지스터 대신 ShiftRegister로 바꿔 한 회로의 부품을 약 11배 줄인 사례가 있다.)

### 절차

1. **모듈 분해** — 어떤 SUBCIRCUIT이 필요한지, 각 I/O(포트 이름과 비트폭), 모듈 간 데이터 흐름을 먼저 정한다.
2. **bottom-up 작성** — 재사용 모듈부터 만들고 단계마다 빌드해 확인한다.
3. **큰 회로는 파일 분리** — `imports`로 모듈별 파일로 나눈다.
4. **반복은 매크로로** — 반복 패턴은 `foreach`로 펼쳐 JSON을 짧게 유지한다.

## 자주 겪는 함정

- **Counter 초기값이 UNKNOWN** — 시뮬레이션 시작 직후 Counter Q는 UNKNOWN이라 카운트가 되지 않는다. Reset을 한 번 토글하면 0으로 초기화된다. 외부 RST 신호를 Counter.Reset에 연결해 두면 편하다.
- **Tick Frequency 기본 1Hz** — 자동 동작이 너무 느려 안 보이면 Simulate → Tick Frequency를 1kHz 이상으로 올린다.
- **Net 비트폭 불일치** — 같은 net에 폭이 다른 driver와 consumer를 연결하면 빌드 시 에러가 난다. 부품의 `width`를 명시한다.
- **SUBCIRCUIT 라벨 충돌** — component `label`이 같은 회로의 Pin label과 (대소문자 무시) 충돌하면 nested 환경에서 Pin이 사라진다. Validator가 빌드 시점에 잡으며, component label은 Pin과 다른 이름으로 둔다.
- **ROM contents 포맷** — `contents`는 10진수 배열로 적으면 빌드 시 자동으로 hex 인코딩된다. `0x` 접두사는 필요 없다.

## Validator

빌드 시 자동 실행되어 미연결 net, 다중 driver 충돌, 비트폭 불일치, 라벨 충돌을 차단한다. 경고(stderr)로 나오는 dangling driver는 대개 net 이름 오타의 신호이니 큰 회로를 빌드한 뒤 한 번 확인한다. 의도적으로 쓰지 않는 net은 이름을 `_`로 시작하거나 `nc<숫자>` 패턴으로 두면 경고가 사라진다.

## 부품 추가

새 부품이나 매크로, 출력 형식을 추가하는 위치는 [docs/pipeline-architecture.md](docs/pipeline-architecture.md#새-기능을-추가하려면)에 정리되어 있다.

## 작업 관행

- **회귀 확인** — 큰 변경 후에는 `examples/`의 예제를 다시 빌드하고 `src/main/java/circgen/*Test.java`를 돌려 깨지지 않는지 확인한다.
- **GUI 확인** — 좌표, 배치, 타이밍은 Logisim에서 직접 열어봐야 알 수 있다. 단위 테스트만으로는 부족하다.
- **임시 산출물 정리** — 작업 중 만든 임시 `.circ`나 디버그 파일은 검증이 끝나면 지운다.
