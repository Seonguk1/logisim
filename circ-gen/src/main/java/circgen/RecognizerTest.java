package circgen;

import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.FileReader;

/**
 * 게이트 신경망 인식기 end-to-end 테스트 (순차, 클럭 구동).
 *
 * <p>의도 고정: oracle({@code recognizer_data.json})의 각 이미지를 64bit img 핀에 싣고,
 * rst 토글 후 64클럭 누산하면 score0..3 이 oracle 정수 점수와 일치하고 class가 argmax와 일치.
 * 점수(MAC 누산) + argmax 전 과정을 회로가 정확히 수행함을 검증.
 *
 * <p>회로: {@code examples/recognizer/recognizer.json} (gen_circuit.py 생성).
 */
public final class RecognizerTest {
  private static final String JSON_PATH = "examples/recognizer/recognizer.json";
  private static final String DATA_PATH = "examples/recognizer/recognizer_data.json";
  private static final String CIRCUIT = "main";
  private static final int N = 64;
  private static final int K = 4;

  private RecognizerTest() {}

  /** 테스트 본체 — 빌드 → oracle 케이스별 score/class 검증. */
  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 시뮬 상태
    CircuitState state = setup();
    // 2. oracle 각 케이스: 이미지 주입 → 리셋 → 64클럭 → score/class 대조
    int n = verify(state);
    System.out.println("PASS - " + n + " recognizer cases (scores + class)");
    return 0;
  }

  private static CircuitState setup() throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    return SimulateMain.newState(lf, lf.getCircuit(CIRCUIT));
  }

  private static int verify(CircuitState state) throws Exception {
    JsonObject data = JsonParser.parseReader(new FileReader(DATA_PATH)).getAsJsonObject();
    JsonArray oracle = data.getAsJsonArray("oracle");
    int n = 0;
    for (JsonElement el : oracle) {
      JsonObject o = el.getAsJsonObject();
      classify(state, packImage(o.getAsJsonArray("input")));
      JsonArray sc = o.getAsJsonArray("scores");
      for (int c = 0; c < K; c++) {
        int got = signed16(SimulateMain.readPin(state, "score" + c));
        int exp = sc.get(c).getAsInt();
        if (got != exp) {
          throw new AssertionError("FAIL " + o.get("class") + " score" + c + " exp=" + exp + " got=" + got);
        }
      }
      int gotCls = SimulateMain.readPin(state, "class");
      int expCls = o.get("argmax").getAsInt();
      if (gotCls != expCls) {
        throw new AssertionError("FAIL " + o.get("class") + " class exp=" + expCls + " got=" + gotCls);
      }
      n++;
    }
    return n;
  }

  private static long packImage(JsonArray input) {
    long img = 0;
    for (int k = 0; k < N; k++) {
      if (input.get(k).getAsInt() != 0) img |= (1L << k);
    }
    return img;
  }

  /** 이미지 주입 → rst 토글로 카운터·누산기 0 → 64클럭 누산. */
  private static void classify(CircuitState state, long img) {
    SimulateMain.setPin(state, "img", img);
    SimulateMain.setPin(state, "rst", 1);
    SimulateMain.setPin(state, "clk", 0);
    SimulateMain.propagate(state);
    SimulateMain.setPin(state, "rst", 0);
    SimulateMain.propagate(state);
    for (int t = 0; t < N; t++) tick(state);
  }

  private static void tick(CircuitState state) {
    SimulateMain.setPin(state, "clk", 0);
    SimulateMain.propagate(state);
    SimulateMain.setPin(state, "clk", 1);
    SimulateMain.propagate(state);
  }

  private static int signed16(int v) {
    return v >= 32768 ? v - 65536 : v;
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
