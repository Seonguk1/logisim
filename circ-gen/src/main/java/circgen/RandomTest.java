package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * Random 단위 테스트 — seed 고정 LFSR PRNG.
 *
 * <p>의도 고정: seed=1 (결정론적 시퀀스). reset → 시드 복원. NXT=1, Clk 상승엣지마다
 * LCG step(curSeed = curSeed*0x5DEECE66D + 0xB mod 2^48; Q = (curSeed >> 12) truncated W).
 * NXT=0이면 step skip. 4포트 정적(Q/Clk/En/Reset), En은 Logisim의 NXT 매핑.
 *
 * <p>구체적 시퀀스 값은 LCG 결과라 직접 명시 불가 — 다음 *행동 속성* 만 검증:
 * <ol>
 *   <li>reset 후 두 번의 시퀀스가 동일 (결정론)</li>
 *   <li>NXT=1, Clk pulse → Q 변화 (대부분의 step에서)</li>
 *   <li>NXT=0, Clk pulse → Q 변화 없음</li>
 * </ol>
 *
 * <p>회로: {@code examples/test_random_basic.json}.
 */
public final class RandomTest {
  private static final String JSON_PATH = "examples/test_random_basic.json";
  private static final String CIRCUIT_NAME = "main";
  private static final int SEQ_LEN = 6;

  private RandomTest() {}

  /** 테스트 본체 — 빌드 → 결정론 → 변화성 → NXT gating(hold/advance) 검증. */
  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 시뮬 상태 준비
    CircuitState state = setup();

    // 2. 결정론 검증 — 두 번의 reset+SEQ_LEN pulse 시퀀스가 동일
    verifyDeterminism(state);

    // 3. PRNG 출력 변화성 — 모든 출력이 동일하지 않음 (의미 있는 시퀀스)
    verifyVariation(state);

    // 4. NXT=0 gating — Clk pulse 해도 Q 그대로
    verifyNxtZeroHolds(state);

    // 5. NXT=1 — Clk pulse 후 state 진행 (Q 변화)
    verifyNxtOneAdvances(state);

    System.out.println("PASS - Random determinism + NXT gating (seq_len=" + SEQ_LEN + ")");
    return 0;
  }

  // === 헬퍼 ===

  private static CircuitState setup() throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    Circuit circuit = lf.getCircuit(CIRCUIT_NAME);
    return SimulateMain.newState(lf, circuit);
  }

  /** seed 고정이면 같은 reset 후 같은 시퀀스 — 두 캡처 비교. */
  private static void verifyDeterminism(CircuitState state) {
    int[] seq1 = captureSequence(state, SEQ_LEN);
    int[] seq2 = captureSequence(state, SEQ_LEN);
    assertSeqEqual(seq1, seq2, "determinism (two runs with seed=1)");
  }

  /** 캡처한 시퀀스가 모두 같은 값이 아님(LFSR이 의미 있게 step). */
  private static void verifyVariation(CircuitState state) {
    int[] seq = captureSequence(state, SEQ_LEN);
    assertSeqVaries(seq, "PRNG produces non-constant output");
  }

  /** NXT=0인 채 Clk pulse → Q 변화 없어야 함. */
  private static void verifyNxtZeroHolds(CircuitState state) {
    reset(state);
    int qBefore = SimulateMain.readPin(state, "Q");
    pulseClock(state, /*en=*/0);
    int qAfter  = SimulateMain.readPin(state, "Q");
    assertEquals(qBefore, qAfter, "NXT=0 holds Q (no step)");
  }

  /** NXT=1로 Clk pulse 몇 번 → Q가 reset 직후 값과 달라져야 함. */
  private static void verifyNxtOneAdvances(CircuitState state) {
    reset(state);
    int qBefore = SimulateMain.readPin(state, "Q");
    pulseClock(state, /*en=*/1);
    pulseClock(state, /*en=*/1);
    int qAfter  = SimulateMain.readPin(state, "Q");
    assertNotEquals(qBefore, qAfter, "NXT=1 advances state");
  }

  /** Reset 펄스 — seed 값으로 Q 복원. EN=1, CLK=0 초기화. */
  private static void reset(CircuitState state) {
    SimulateMain.setPin(state, "EN", 1);
    SimulateMain.setPin(state, "CLK", 0);
    SimulateMain.setPin(state, "RST", 1);
    SimulateMain.propagate(state);
    SimulateMain.setPin(state, "RST", 0);
    SimulateMain.propagate(state);
  }

  /** Reset 후 SEQ_LEN개 step 시퀀스 캡처. */
  private static int[] captureSequence(CircuitState state, int len) {
    reset(state);
    int[] out = new int[len];
    for (int i = 0; i < len; i++) {
      pulseClock(state, /*en=*/1);
      out[i] = SimulateMain.readPin(state, "Q");
    }
    return out;
  }

  /** EN 셋팅 + CLK 0→1 rising edge 1회. */
  private static void pulseClock(CircuitState state, int en) {
    SimulateMain.setPin(state, "EN", en);
    SimulateMain.setPin(state, "CLK", 0);
    SimulateMain.propagate(state);
    SimulateMain.setPin(state, "CLK", 1);
    SimulateMain.propagate(state);
  }

  private static void assertSeqEqual(int[] a, int[] b, String msg) {
    if (a.length != b.length) {
      throw new AssertionError("FAIL [" + msg + "] length mismatch");
    }
    for (int i = 0; i < a.length; i++) {
      if (a[i] != b[i]) {
        throw new AssertionError("FAIL [" + msg + "] @i=" + i + " a=" + a[i] + " b=" + b[i]);
      }
    }
  }

  private static void assertSeqVaries(int[] seq, String msg) {
    int first = seq[0];
    for (int v : seq) if (v != first) return;
    throw new AssertionError("FAIL [" + msg + "] sequence all = " + first);
  }

  private static void assertEquals(int expected, int actual, String msg) {
    if (expected != actual) {
      throw new AssertionError("FAIL [" + msg + "] expected=" + expected + " got=" + actual);
    }
  }

  private static void assertNotEquals(int notExpected, int actual, String msg) {
    if (notExpected == actual) {
      throw new AssertionError("FAIL [" + msg + "] unexpected equal=" + actual);
    }
  }

  public static void main(String[] args) {
    try {
      System.exit(run(args));
    } catch (Throwable t) {
      System.err.println(t.getMessage());
      System.exit(1);
    }
  }
}
