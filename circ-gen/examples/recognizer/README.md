# 게이트 신경망 인식기

순수 논리 게이트로 8×8 도형(square/plus/times/bars)을 인식. 학습은 오프라인(Python),
추론은 회로(게이트)만으로 — NPU처럼 "학습된 가중치 배포". 설계 근거: [`../../../docs/recognizer-design.md`](../../../docs/recognizer-design.md).

## 파일
- `train.py` — 도형 합성 → 단층 선형 분류기 학습 → int8 양자화 → `recognizer_data.json`(가중치 + 검증 oracle).
- `gen_circuit.py` — `recognizer_data.json` → 회로 JSON. 기본=`recognizer.json`(핀 I/O, 테스트용), `--demo`=`recognizer_demo.json`(GUI 시연용).
- `recognizer_data.json` — 가중치 + oracle (생성물, 커밋됨).

## 재현
```bash
cd circ-gen
CP="vendor/jars/logisim-evolution-4.2.0dev-all.jar;vendor/jars/gson-2.10.1.jar"   # Unix는 ':'
PYTHONUTF8=1 python examples/recognizer/train.py
PYTHONUTF8=1 python examples/recognizer/gen_circuit.py            # recognizer.json
java -cp "build/classes;$CP" circgen.RecognizerTest               # → PASS 12 (score+class == oracle)
PYTHONUTF8=1 python examples/recognizer/gen_circuit.py --demo     # recognizer_demo.json
java -cp "build/classes;$CP" circgen.Main examples/recognizer/recognizer_demo.json build/recognizer_demo.circ
```

## 동작 (순차)
`scan`(0..63)이 매 클럭 한 픽셀씩 훑음 → `BitSelector`로 픽셀 x → 클래스별 ROM 가중치를 부호확장 →
`x?W:0` 게이팅 → 누산(Adder+Register) → 64클럭 후 `+bias = score` → argmax(Comparator+Mux 토너먼트) → `class`.

## GUI 시연 (recognizer_demo.circ) — ⚠️ 시각 검증은 직접
1. Logisim Evolution에서 `build/recognizer_demo.circ` 열기.
2. `R0`~`R7` DipSwitch(행마다 8칸)로 8×8 도형을 그린다 (켠 칸 = 픽셀 1).
3. **RST 버튼** 1회 → 카운터·누산기 0, 스캔 시작.
4. **Simulate → Auto-Tick(Ctrl+K)** → 64클럭 누산 후 동결.
5. **HexDigit**에 클래스: `0`=square, `1`=plus, `2`=times, `3`=bars.
6. 다른 그림 → RST 다시.

> ⚠️ 주의: 원샷 동결 래치(SRFlipFlop)가 클럭형이라 동결이 1클럭 늦을 수 있음(가장자리 픽셀 1개 추가 누산 가능, argmax엔 보통 무영향). 정밀 타이밍·Tick 속도는 GUI에서 튜닝. 헤드리스로는 빌드만 검증됨(정확도는 핀 버전 `RecognizerTest`가 보증).

## 인식 대상 바꾸기 (late-binding)
회로 구조는 그대로. `train.py`의 `CLASSES`/`template()`만 바꿔(숫자·다른 도형) 재학습 → `gen_circuit.py` 재실행 → 가중치 ROM만 바뀜.
