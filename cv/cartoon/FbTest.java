package circgen;

import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/** C3 검증: 프레임버퍼 누적. 한 상태에서 RST→원본, BLUR→블러, BLUR→블러²(누적) opix 스트림 == numpy. */
public final class FbTest {
  private static final String JSON = "../cv/cartoon/conv_fb.json";
  private static final int N = 8;

  private FbTest() {}

  public static int run(String[] args) throws Exception {
    // 1. 합성 컬러 이미지 + 누적 오라클(원본 → 블러 → 블러²)
    long[] img = new long[N * N];
    for (int i = 0; i < N * N; i++) {
      int r = (i * 7 + 13) & 0xFF, g = (i * 11 + 5) & 0xFF, b = (i * 5 + 99) & 0xFF;
      img[i] = ((long) r << 16) | (g << 8) | b;
    }
    long[] blur1 = colorBoxBlur(img);
    long[] postBlur = posterize(blur1);   // 블러 위에 포스터화
    long[] cartoon48 = edge(postBlur, 48);  // 그 위에 엣지(C=48) = 카툰
    long[] cartoon120 = edge(postBlur, 120); // 같은 토대에 문턱만 ↑ (비파괴 재적용 → 외곽선↓)
    long[] blurPost = colorBoxBlur(postBlur); // edge 비파괴 → 버퍼는 여전히 postBlur, 그 위 블러
    // 2. 회로 1개 상태에서 연속 스캔 (FB RAM 상태 유지 = 누적). EDGE는 버퍼 안 건드림(화면만).
    LogisimFile lf = SimulateMain.buildFromJson(JSON);
    SimulateMain.loadRom(lf, "main", img, "IMG");
    CircuitState st = SimulateMain.newState(lf, lf.getCircuit("main"));
    int fails = 0;
    fails += check(scan(st, 1, 0, 0, 0, 0), img, "RST  (원본)");
    fails += check(scan(st, 0, 1, 0, 0, 0), blur1, "BLUR (블러)");
    fails += check(scan(st, 0, 0, 1, 0, 0), postBlur, "POST (블러 위 포스터화)");
    fails += check(scan(st, 0, 0, 0, 1, 48), cartoon48, "EDGE C=48 (그 위 외곽선=카툰)");
    fails += check(scan(st, 0, 0, 0, 1, 120), cartoon120, "EDGE C=120 (문턱↑ 비파괴 재적용)");
    fails += check(scan(st, 0, 1, 0, 0, 0), blurPost, "BLUR 재차 (edge 비파괴 → postBlur 위 블러)");
    // 3. 판정
    if (fails == 0) {
      System.out.println("FB TEST PASS — 누적+EDGE 비파괴(문턱 외부조정) 모두 == numpy 비트일치");
      return 0;
    }
    System.out.println("FB TEST FAILED");
    return 1;
  }

  /** 한 스캔: load/blur/post/edge/thrC 세팅 → start 펄스 → ovalid마다 opix(24bit) 수집. (FB 상태는 스캔 간 유지) */
  private static long[] scan(CircuitState st, int load, int blur, int post, int edge, int thrC) {
    SimulateMain.setPin(st, "load", load);
    SimulateMain.setPin(st, "blur", blur);
    SimulateMain.setPin(st, "post", post);
    SimulateMain.setPin(st, "edge", edge);
    SimulateMain.setPin(st, "thrC", thrC);
    SimulateMain.setPin(st, "clk", 0); SimulateMain.setPin(st, "start", 1); SimulateMain.propagate(st);
    SimulateMain.setPin(st, "clk", 1); SimulateMain.propagate(st);
    SimulateMain.setPin(st, "start", 0); SimulateMain.setPin(st, "clk", 0); SimulateMain.propagate(st);
    long[] got = new long[N * N];
    int idx = 0;
    int maxTicks = N * N * 9 + 50;
    for (int t = 0; t < maxTicks && idx < N * N; t++) {
      SimulateMain.setPin(st, "clk", 1); SimulateMain.propagate(st);
      SimulateMain.setPin(st, "clk", 0); SimulateMain.propagate(st);
      if (SimulateMain.readPin(st, "ovalid") == 1) got[idx++] = SimulateMain.readPin(st, "opix") & 0xFFFFFFL;
    }
    // 마지막 픽셀 write 커밋 + cur 토글 flush (GUI는 클럭 계속 돌지만 테스트는 일찍 끊겨서).
    for (int t = 0; t < 12; t++) {
      SimulateMain.setPin(st, "clk", 1); SimulateMain.propagate(st);
      SimulateMain.setPin(st, "clk", 0); SimulateMain.propagate(st);
    }
    return got;
  }

  private static int check(long[] got, long[] exp, String tag) {
    int fails = 0;
    for (int i = 0; i < N * N; i++) {
      if (got[i] != exp[i]) {
        if (fails < 5) System.out.printf("  [%s] FAIL p=%d exp=%06x got=%06x%n", tag, i, exp[i], got[i]);
        fails++;
      }
    }
    System.out.printf("[%s] fails=%d%n", tag, fails);
    return fails;
  }

  /** R/G/B 채널별 3×3 박스블러, wrap, //9 — 회로 오라클. */
  private static long[] colorBoxBlur(long[] img) {
    long[] out = new long[N * N];
    for (int oy = 0; oy < N; oy++) {
      for (int ox = 0; ox < N; ox++) {
        int sr = 0, sg = 0, sb = 0;
        for (int dy = -1; dy <= 1; dy++) {
          for (int dx = -1; dx <= 1; dx++) {
            int nx = ((ox + dx) % N + N) % N, ny = ((oy + dy) % N + N) % N;
            long px = img[ny * N + nx];
            sr += (int) ((px >> 16) & 0xFF);
            sg += (int) ((px >> 8) & 0xFF);
            sb += (int) (px & 0xFF);
          }
        }
        out[oy * N + ox] = ((long) (sr / 9) << 16) | ((sg / 9) << 8) | (sb / 9);
      }
    }
    return out;
  }

  /** 채널별 상위3비트 마스크+복제: (c&0xE0)|((c&0xE0)>>3) — 회로 오라클. */
  private static long[] posterize(long[] img) {
    long[] out = new long[N * N];
    for (int i = 0; i < N * N; i++) {
      int r = pz((int) ((img[i] >> 16) & 0xFF));
      int g = pz((int) ((img[i] >> 8) & 0xFF));
      int b = pz((int) (img[i] & 0xFF));
      out[i] = ((long) r << 16) | (g << 8) | b;
    }
    return out;
  }

  private static int pz(int c) {
    int m = c & 0xE0;
    return m | (m >> 3);
  }

  /** EDGE 형태학적 그라디언트(녹색): 3×3 이웃 녹색의 (max−min) > C 이면 검은선, 아니면 유지 — 회로 오라클. */
  private static long[] edge(long[] in, int c) {
    long[] out = new long[N * N];
    for (int oy = 0; oy < N; oy++) {
      for (int ox = 0; ox < N; ox++) {
        int mn = 255, mx = 0;
        for (int dy = -1; dy <= 1; dy++) {
          for (int dx = -1; dx <= 1; dx++) {
            int nx = ((ox + dx) % N + N) % N, ny = ((oy + dy) % N + N) % N;
            int gg = (int) ((in[ny * N + nx] >> 8) & 0xFF);
            if (gg < mn) mn = gg;
            if (gg > mx) mx = gg;
          }
        }
        out[oy * N + ox] = ((mx - mn) > c) ? 0L : in[oy * N + ox];
      }
    }
    return out;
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
