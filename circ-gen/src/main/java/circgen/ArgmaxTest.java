package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.FileReader;

/**
 * argmax4 커널 단위 테스트 (조합) — 4개 signed 점수 중 최댓값 인덱스(0..3, 동점은 낮은 인덱스).
 *
 * <p>의도 고정: 인식기 oracle({@code recognizer_data.json})의 각 케이스 점수를 그대로 주입했을 때
 * argmax 핀이 oracle의 기대 argmax와 일치. 점수 계산이 아니라 argmax 로직만 검증.
 *
 * <p>회로: {@code examples/recognizer/argmax4.json}.
 */
public final class ArgmaxTest {
  private static final String JSON_PATH = "examples/recognizer/argmax4.json";
  private static final String DATA_PATH = "examples/recognizer/recognizer_data.json";
  private static final String CIRCUIT = "main";

  private ArgmaxTest() {}

  /** 테스트 본체 — 빌드 → oracle 케이스별 argmax 검증. */
  public static int run(String[] args) throws Exception {
    // 1. argmax4 회로 빌드 + 시뮬 상태
    CircuitState state = setup();
    // 2. oracle의 각 케이스: 4점수 주입 → argmax 핀이 기대 인덱스인지
    int n = verifyAgainstOracle(state);
    System.out.println("PASS - " + n + " argmax cases");
    return 0;
  }

  private static CircuitState setup() throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    Circuit c = lf.getCircuit(CIRCUIT);
    return SimulateMain.newState(lf, c);
  }

  private static int verifyAgainstOracle(CircuitState state) throws Exception {
    JsonObject data = JsonParser.parseReader(new FileReader(DATA_PATH)).getAsJsonObject();
    JsonArray oracle = data.getAsJsonArray("oracle");
    int n = 0;
    for (JsonElement el : oracle) {
      JsonObject o = el.getAsJsonObject();
      JsonArray sc = o.getAsJsonArray("scores");
      for (int k = 0; k < 4; k++) {
        SimulateMain.setPin(state, "s" + k, sc.get(k).getAsInt());
      }
      SimulateMain.propagate(state);
      int got = SimulateMain.readPin(state, "idx");
      int exp = o.get("argmax").getAsInt();
      if (got != exp) {
        throw new AssertionError("FAIL scores=" + sc + " expected idx=" + exp + " got=" + got);
      }
      n++;
    }
    return n;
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
