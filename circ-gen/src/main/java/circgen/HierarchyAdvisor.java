package circgen;

import java.util.ArrayList;
import java.util.List;

/**
 * 계층 구조 추천 도구 (Phase 2 D).
 *
 * <p>N개의 동일 컴포넌트를 Logisim에서 잘 배치하려면 어떤 SUBCIRCUIT 계층으로
 * 묶어야 좋은지 추천. 회로 작성 <em>전</em> 계획용 CLI. {@code Main}/{@code ExportImage}와
 * 동급의 별도 진입점이며, Logisim/Gson 의존성 없음 (순수 알고리즘 + 출력).
 *
 * <p>알고리즘: N의 소인수분해 → 각 그룹이 threshold T 이하가 되도록 그리디 묶기.
 * leaf→top 순서로 그룹 크기 리스트 반환.
 *
 * <p>사용:
 * <pre>
 * java circgen.HierarchyAdvisor 14400
 * java circgen.HierarchyAdvisor 14400 --threshold 20
 * java circgen.HierarchyAdvisor 14400 --name cell --threshold 15
 * </pre>
 *
 * <p>threshold 기본 15 — Logisim GUI가 한 SUBCIRCUIT에서 부담 없이 처리 가능한
 * 인스턴스 수의 경험적 상한.
 */
public final class HierarchyAdvisor {
  private static final int DEFAULT_THRESHOLD = 15;

  private HierarchyAdvisor() {}

  public static void main(String[] args) {
    if (args.length < 1) {
      System.err.println(
          "Usage: java circgen.HierarchyAdvisor <N> [--threshold T] [--name NAME]");
      System.exit(2);
    }

    int n = parsePositiveInt(args[0], "N");
    int threshold = DEFAULT_THRESHOLD;
    String name = "unit";

    for (int i = 1; i < args.length; i++) {
      switch (args[i]) {
        case "--threshold", "-t" -> {
          requireValue(args, i, "--threshold");
          threshold = parsePositiveInt(args[++i], "threshold");
          if (threshold < 2) {
            System.err.println("Error: threshold must be >= 2, got " + threshold);
            System.exit(2);
          }
        }
        case "--name" -> {
          requireValue(args, i, "--name");
          name = args[++i];
        }
        default -> {
          System.err.println("Unknown option: " + args[i]);
          System.exit(2);
        }
      }
    }

    List<Integer> groups = optimalHierarchy(n, threshold);
    printAdvice(n, threshold, name, groups);
  }

  // ───── 알고리즘 ─────

  /**
   * N을 정렬된 소수 리스트로 분해. 예: 14400 → [2,2,2,2,2,2,3,3,5,5].
   */
  public static List<Integer> factorize(int n) {
    List<Integer> primes = new ArrayList<>();
    int rem = n;
    for (int p = 2; (long) p * p <= rem; p++) {
      while (rem % p == 0) {
        primes.add(p);
        rem /= p;
      }
    }
    if (rem > 1) primes.add(rem);
    return primes;
  }

  /**
   * 그리디 묶기: 소수를 차례로 곱해가다 threshold 초과하면 현재 그룹 flush + 새 그룹.
   * leaf→top 순서로 그룹 크기 반환.
   *
   * <p>예: N=14400, T=15 → [8, 8, 9, 5, 5] (5 levels).
   * 예: N=60, T=15 → [12, 5] (2 levels).
   * 예: N=17 (prime), T=15 → [17] (단일 그룹, threshold 초과 — 경고).
   */
  public static List<Integer> optimalHierarchy(int n, int threshold) {
    if (n <= 1) return List.of(n);
    List<Integer> primes = factorize(n);
    if (primes.size() == 1) return List.of(n);  // prime

    List<Integer> groups = new ArrayList<>();
    int cur = 1;
    for (int p : primes) {
      if ((long) cur * p <= threshold) {
        cur *= p;
      } else {
        if (cur > 1) groups.add(cur);
        cur = p;
      }
    }
    if (cur > 1) groups.add(cur);
    return groups;
  }

  // ───── 출력 ─────

  private static void printAdvice(int n, int threshold, String name, List<Integer> groups) {
    System.out.println("==== Hierarchy Advice ====");
    System.out.println("N = " + n + " " + name + ", threshold = " + threshold);
    System.out.println();

    if (groups.size() == 1) {
      int g = groups.get(0);
      if (g > threshold) {
        System.out.println("[!] N = " + n + " is prime (or only factorizes above threshold).");
        System.out.println("    Single flat group of " + n + " " + name + "s -- exceeds threshold.");
        System.out.println("    Consider a nearby N with smaller largest prime factor.");
      } else {
        System.out.println("Single level: " + g + " " + name + "s flat (within threshold).");
      }
      return;
    }

    StringBuilder times = new StringBuilder();
    for (int i = 0; i < groups.size(); i++) {
      if (i > 0) times.append(" x ");
      times.append(groups.get(i));
    }
    System.out.println(groups.size() + " levels: " + times);
    System.out.println();
    System.out.println("Decomposition (leaf -> top):");

    for (int i = 0; i < groups.size(); i++) {
      int g = groups.get(i);
      String tag = (i == 0) ? "(leaf)"
                : (i == groups.size() - 1) ? "(top) "
                : "      ";
      String inner = (i == 0) ? name : ("L" + i);
      String outer = (i == groups.size() - 1) ? "main" : ("L" + (i + 1) + "_group");
      System.out.printf("  Level %d %s: %3d %-6s per %s%n",
          i + 1, tag, g, inner, outer);
    }

    long product = 1;
    for (int g : groups) product *= g;
    System.out.println();
    System.out.println("Verify: " + times + " = " + product
        + (product == n ? "  [OK]" : "  [ERR MISMATCH]"));
  }

  // ───── 인자 파싱 헬퍼 ─────

  private static int parsePositiveInt(String s, String label) {
    try {
      int v = Integer.parseInt(s);
      if (v <= 0) {
        System.err.println("Error: " + label + " must be positive, got " + v);
        System.exit(2);
      }
      return v;
    } catch (NumberFormatException e) {
      System.err.println("Error: " + label + " must be an integer, got '" + s + "'");
      System.exit(2);
      return -1;
    }
  }

  private static void requireValue(String[] args, int i, String flag) {
    if (i + 1 >= args.length) {
      System.err.println("Error: " + flag + " requires a value");
      System.exit(2);
    }
  }
}
