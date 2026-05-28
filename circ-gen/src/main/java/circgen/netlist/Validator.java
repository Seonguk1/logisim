package circgen.netlist;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * circ-gen 넷리스트 검증의 최상위 오케스트레이터.
 *
 * <p>{@link Main}이 파싱 직후 호출. 문제 발견 시 모든 에러를 모아서 한 번에
 * {@link IllegalArgumentException} 던짐 (조기 종료 X).
 *
 * <p>실제 검증 로직은 두 클래스에 위임:
 * <ul>
 *   <li>{@link ComponentValidator} — 컴포넌트 1개의 타입별 검증 (gate/ROM/Splitter/...)</li>
 *   <li>{@link NetWidthTracker} — net 비트 폭 mismatch 검출</li>
 * </ul>
 *
 * <p>본 파일은 *어떤 검증 단계가 있는지*만 보여줌 — 각 단계의 본문은 작은
 * private 메서드로 추출되어 있어서 {@code validateCircuit} 본문을 읽으면 검증 흐름이
 * 한 눈에 들어옴.
 */
public final class Validator {

  private final List<String> errors = new ArrayList<>();
  private final ComponentValidator compValidator = new ComponentValidator(errors);
  private final NetWidthTracker widthTracker = new NetWidthTracker(errors);

  /**
   * Netlist 검증 진입점. 에러 1개 이상이면 IllegalArgumentException 던짐.
   *
   * <p>외부 API는 이 메서드 하나뿐 ({@code Main.java}, {@code ExportImage.java}에서
   * 호출).
   */
  public static void validate(Netlist netlist) {
    Validator v = new Validator();
    v.run(netlist);
    if (!v.errors.isEmpty()) {
      throw new IllegalArgumentException(
          "Netlist validation failed:\n  - " + String.join("\n  - ", v.errors));
    }
  }

  /** 전체 Netlist에 대한 검증 흐름 — top-level → 회로별. */
  private void run(Netlist netlist) {
    // 1) 최상위 sanity check (main 필드, 회로 존재, 회로 이름 중복)
    Map<String, Netlist.Circuit> byName = checkTopLevel(netlist);
    if (byName == null) return;  // fatal — 회로 자체가 없으면 회로 검증 skip

    // 2) 각 회로별 검증
    for (Netlist.Circuit c : netlist.circuits()) {
      validateCircuit(c, byName);
    }
  }

  /** 최상위 필드 검증. 회로 이름 → 회로 맵 반환 (회로 없으면 null). */
  private Map<String, Netlist.Circuit> checkTopLevel(Netlist netlist) {
    if (netlist.main() == null || netlist.main().isBlank()) {
      errors.add("'main' is required");
    }
    if (netlist.circuits() == null || netlist.circuits().isEmpty()) {
      errors.add("at least one circuit is required");
      return null;
    }

    Map<String, Netlist.Circuit> byName = new HashMap<>();
    for (Netlist.Circuit c : netlist.circuits()) {
      if (c.name() == null || c.name().isBlank()) {
        errors.add("circuit has no name");
        continue;
      }
      if (byName.put(c.name(), c) != null) {
        errors.add("duplicate circuit name: " + c.name());
      }
    }
    if (netlist.main() != null && !byName.containsKey(netlist.main())) {
      errors.add("main circuit '" + netlist.main() + "' not found in circuits");
    }
    return byName;
  }

  /**
   * 회로 1개에 대한 모든 검증 단계. 각 단계가 한 줄 helper 호출이라 흐름이 명확함.
   */
  private void validateCircuit(Netlist.Circuit circuit,
                               Map<String, Netlist.Circuit> allCircuits) {
    String where = "circuit '" + circuit.name() + "'";
    Map<String, String> netDriver = new HashMap<>();
    Set<String> netConsumers = new HashSet<>();

    // 1) io.in을 driver로, io.out을 consumer로 미리 등록 + Pin label 수집
    Map<String, String> pinLabelsByLower = seedFromIo(circuit, where, netDriver, netConsumers);

    // 2) 모든 컴포넌트 검증 (Splitter는 2-pass의 두 번째 단계에서 처리)
    validateAllComponents(circuit, where, allCircuits, netDriver, netConsumers, pinLabelsByLower);

    // 3) Net 비트 폭 mismatch 검사 (다른 책임이라 widthTracker가 별도 pass로 수행)
    widthTracker.recordAll(circuit, where, allCircuits);

    // 4) 모든 consumer가 driver를 가졌는지 확인 (미연결 net 검사)
    checkUndrivenNets(where, netDriver, netConsumers);

    // 5) Driver는 있지만 아무도 안 읽는 net 경고 (typo 흔적일 수 있음)
    warnDanglingDrivers(circuit, where, netDriver, netConsumers);

    // 6) Net 이름이 다른 SUBCIRCUIT 이름과 충돌하면 Logisim Tunnel이 깨짐 — 사전 차단
    checkCircuitNameNetCollision(circuit, where, allCircuits);
  }

  // ───── 회로별 검증 단계 ─────

  /**
   * io.in / io.out 으로부터 초기 driver/consumer 등록 + Pin label 수집.
   * Pin label 맵은 컴포넌트 label collision 체크에 사용 (case-insensitive).
   */
  private Map<String, String> seedFromIo(Netlist.Circuit circuit, String where,
                                         Map<String, String> netDriver,
                                         Set<String> netConsumers) {
    Map<String, String> pinLabelsByLower = new HashMap<>();
    if (circuit.io() == null) return pinLabelsByLower;

    for (String label : circuit.io().in()) {
      if (!netDriver.containsKey(label)) {
        netDriver.put(label, "io.in[" + label + "]");
      } else {
        errors.add(where + ": io.in '" + label + "' duplicates driver " + netDriver.get(label));
      }
      pinLabelsByLower.putIfAbsent(label.toLowerCase(Locale.ROOT), label);
    }
    for (String label : circuit.io().out()) {
      netConsumers.add(label);
      pinLabelsByLower.putIfAbsent(label.toLowerCase(Locale.ROOT), label);
    }
    return pinLabelsByLower;
  }

  /**
   * 회로 내 모든 컴포넌트 검증. 두 단계로 진행:
   * <ol>
   *   <li>real-driver 컴포넌트 (gates, Register, Counter, ROM 등): 먼저</li>
   *   <li>Splitter: 나중. Splitter는 양방향이라 soft driver 등록만 (putIfAbsent),
   *       1단계에서 real driver가 net을 claim했다면 충돌 안 일어남.</li>
   * </ol>
   */
  private void validateAllComponents(Netlist.Circuit circuit, String where,
                                     Map<String, Netlist.Circuit> allCircuits,
                                     Map<String, String> netDriver,
                                     Set<String> netConsumers,
                                     Map<String, String> pinLabelsByLower) {
    Set<String> ids = new HashSet<>();
    List<Netlist.Component> splitters = new ArrayList<>();

    for (Netlist.Component comp : circuit.components()) {
      if (!checkComponentBasics(comp, where, ids, pinLabelsByLower)) continue;
      if ("Splitter".equals(comp.type())) {
        splitters.add(comp);  // 2-pass의 두 번째 단계로 미룸
      } else {
        compValidator.validate(comp, where, netDriver, netConsumers, allCircuits);
      }
    }
    // Splitter는 real driver들이 net을 claim 한 다음 처리 → 충돌 없음
    for (Netlist.Component comp : splitters) {
      compValidator.validate(comp, where, netDriver, netConsumers, allCircuits);
    }
  }

  /**
   * 컴포넌트 1개의 사전 검사 — id/type/label 검증.
   * 통과하면 true 반환 → 호출 측이 본격 검증 (compValidator.validate) 진행.
   */
  private boolean checkComponentBasics(Netlist.Component comp, String where,
                                       Set<String> ids,
                                       Map<String, String> pinLabelsByLower) {
    if (comp.id() == null || comp.id().isBlank()) {
      errors.add(where + ": component without id");
      return false;
    }
    if (!ids.add(comp.id())) {
      errors.add(where + ": duplicate id '" + comp.id() + "'");
    }
    if (!ComponentValidator.isKnownType(comp.type())) {
      errors.add(where + ": unknown type '" + comp.type() + "' on " + comp.id());
      return false;
    }
    // SUBCIRCUIT 안에서 컴포넌트 label이 회로 I/O Pin label과 case-insensitive
    // 충돌하면 Logisim이 nested 인스턴스화 시 Pin을 drop함 → 사전 차단.
    if (comp.label() != null && !comp.label().isBlank()) {
      String collide = pinLabelsByLower.get(comp.label().toLowerCase(Locale.ROOT));
      if (collide != null) {
        errors.add(where + ": component '" + comp.id() + "' has label '" + comp.label()
            + "' which collides (case-insensitive) with Pin label '" + collide
            + "'. Logisim drops the Pin from getPortOffsets() when this circuit is"
            + " instantiated inside another SUBCIRCUIT (nested). Rename either the"
            + " component label or the Pin.");
      }
    }
    return true;
  }

  /** 모든 consumer가 driver를 가졌는지 확인. */
  private void checkUndrivenNets(String where,
                                 Map<String, String> netDriver,
                                 Set<String> netConsumers) {
    for (String net : netConsumers) {
      if (!netDriver.containsKey(net)) {
        errors.add(where + ": net '" + net + "' is consumed but never driven");
      }
    }
  }

  /**
   * Driver는 있지만 consumer 없는 net 경고. io.out에 노출된 net은 외부에서 소비되니 skip.
   * 이름 규약 ({@code _*}, {@code *nc\d+}) 따르는 net은 명시적 미사용 → 경고 skip.
   */
  private void warnDanglingDrivers(Netlist.Circuit circuit, String where,
                                   Map<String, String> netDriver,
                                   Set<String> netConsumers) {
    Set<String> ioOutNets = circuit.io() == null
        ? Set.of()
        : Set.copyOf(circuit.io().out());
    for (Map.Entry<String, String> e : netDriver.entrySet()) {
      String net = e.getKey();
      if (netConsumers.contains(net)) continue;
      if (ioOutNets.contains(net)) continue;
      // 명시적 no-connect 컨벤션: "_..." 또는 "*nc<digits>$"
      if (net.startsWith("_") || net.matches(".*nc\\d+$")) continue;
      System.err.println("WARNING: " + where
          + ": net '" + net + "' is driven by " + e.getValue()
          + " but has no consumer (possible typo or unused output)");
    }
  }

  /**
   * Net 이름이 다른 SUBCIRCUIT (회로) 이름과 case-insensitive 충돌하면 Logisim의
   * Tunnel label이 silently 깨짐 (회로 인스턴스 placed 시). 사전 차단.
   *
   * <p>실제 발생: 8-bit CPU 프로젝트 (2026-05-20), 회로 "pc" + net "pc" 충돌.
   */
  private void checkCircuitNameNetCollision(Netlist.Circuit circuit, String where,
                                            Map<String, Netlist.Circuit> allCircuits) {
    Set<String> circuitNamesLower = new HashSet<>();
    for (Netlist.Circuit c : allCircuits.values()) {
      circuitNamesLower.add(c.name().toLowerCase(Locale.ROOT));
    }
    Set<String> allNets = new HashSet<>();
    if (circuit.io() != null) {
      allNets.addAll(circuit.io().in());
      allNets.addAll(circuit.io().out());
    }
    for (Netlist.Component comp : circuit.components()) {
      if (comp.ports() != null) allNets.addAll(comp.ports().values());
      if (comp.in() != null) allNets.addAll(comp.in());
      if (comp.out() != null && !comp.out().isBlank()) allNets.add(comp.out());
    }
    for (String net : allNets) {
      if (net == null || net.isBlank()) continue;
      if (circuitNamesLower.contains(net.toLowerCase(Locale.ROOT))) {
        errors.add(where + ": net '" + net + "' has the same name (case-insensitive)"
            + " as a circuit/SUBCIRCUIT in this project. Logisim emits each net as"
            + " a Tunnel and silently strips the Tunnel label when the SUBCIRCUIT"
            + " is placed in the same circuit, breaking the wire. Rename the net"
            + " (e.g. add a suffix) or rename the circuit to be multi-word.");
      }
    }
  }
}
