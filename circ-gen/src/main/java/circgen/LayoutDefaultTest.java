package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.comp.Component;
import com.cburch.logisim.file.LogisimFile;

import java.util.HashSet;
import java.util.Set;

/**
 * Placer 기본 layout 모드의 임계값 동작 검증.
 *
 * <p>요구 동작: 같은 (type, of) 그룹의 컴포넌트 수가 {@code AUTO_2D_THRESHOLD} 이상이면
 * 명시적 {@code "auto_layout":"2d"} 없이도 2D 격자로 자동 배치. 미만이면 기존 토폴로지
 * 컬럼 배치 유지.
 *
 * <p>두 픽스처로 둘 다 검증:
 * <ul>
 *   <li>{@code chain3} (3 Register, 임계값 미만) → 토폴로지 유지 (모든 Register 같은 Y)</li>
 *   <li>{@code chain16} (16 Register, 임계값 이상) → 2D 발동 (Register들이 여러 Y값 사용)</li>
 * </ul>
 */
public final class LayoutDefaultTest {
  private static final String CHAIN_SMALL = "examples/test_layout_chain3.json";
  private static final String CHAIN_LARGE = "examples/test_layout_chain16.json";
  private static final String CIRCUIT_NAME = "main";
  private static final String REGISTER_FACTORY = "Register";

  private LayoutDefaultTest() {}

  public static int run(String[] args) throws Exception {
    // 1. 작은 체인(임계값 미만) — 토폴로지 컬럼 유지 → 단일 Y
    checkSmallChainStaysTopological();
    // 2. 큰 체인(임계값 이상) — auto-2D → 다수 Y
    checkLargeChainGoes2D();
    System.out.println("PASS - layout default threshold");
    return 0;
  }

  // === 헬퍼 ===

  private static void checkSmallChainStaysTopological() throws Exception {
    Set<Integer> ys = collectRegisterYs(CHAIN_SMALL);
    if (ys.size() != 1) {
      throw new AssertionError("FAIL [small chain stays topo] expected distinct Y=1, got "
          + ys.size() + " ys=" + ys);
    }
  }

  private static void checkLargeChainGoes2D() throws Exception {
    Set<Integer> ys = collectRegisterYs(CHAIN_LARGE);
    if (ys.size() <= 1) {
      throw new AssertionError("FAIL [large chain goes 2D] expected distinct Y>1, got "
          + ys.size() + " ys=" + ys);
    }
  }

  /** JSON 빌드 후 main circuit의 Register 컴포넌트들의 Y좌표 집합 반환. */
  private static Set<Integer> collectRegisterYs(String jsonPath) throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(jsonPath);
    Circuit circuit = lf.getCircuit(CIRCUIT_NAME);
    Set<Integer> ys = new HashSet<>();
    for (Component c : circuit.getNonWires()) {
      if (REGISTER_FACTORY.equals(c.getFactory().getName())) {
        ys.add(c.getLocation().getY());
      }
    }
    return ys;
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
