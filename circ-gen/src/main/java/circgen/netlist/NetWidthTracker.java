package circgen.netlist;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Net 비트 폭 추적 + mismatch 검출.
 *
 * <p>한 회로 안의 모든 컴포넌트가 port-net 연결을 선언. 각 port의 비트 폭은 컴포넌트
 * 타입과 attribute로 결정 (gate의 {@code width}, ROM의 {@code data_bits}, Splitter의
 * {@code Combined}, SUBCIRCUIT의 target io.widths 등). 같은 net이 서로 다른 폭으로
 * 두 번 등록되면 *width mismatch* — 흔히 typo 버그 (예: 16-bit data signal을
 * 1-bit control input에 잘못 연결).
 *
 * <p>회로 단위로 stateful: {@link #recordAll}을 호출하면 그 회로 안의 net 폭들을
 * 모두 검사하고 errors에 mismatch 보고. net width 맵은 호출마다 새로 만들어
 * 회로 간 scope 분리.
 */
public final class NetWidthTracker {
  private final List<String> errors;

  public NetWidthTracker(List<String> errors) {
    this.errors = errors;
  }

  /**
   * 회로 1개 안의 모든 net 폭을 추적하고 mismatch 검사.
   *
   * <p>단계:
   * <ol>
   *   <li>회로의 각 컴포넌트 → 모든 port-net 연결의 폭 기록</li>
   *   <li>회로의 io.in/io.out → 선언된 폭 기록</li>
   * </ol>
   * 같은 net이 다른 폭으로 두 번 등록되면 errors에 메시지 추가.
   */
  public void recordAll(Netlist.Circuit circuit, String where,
                        Map<String, Netlist.Circuit> allCircuits) {
    Map<String, Integer> netWidths = new HashMap<>();
    Map<String, String> netWidthSource = new HashMap<>();

    for (Netlist.Component comp : circuit.components()) {
      recordComponentWidths(comp, where, netWidths, netWidthSource, allCircuits);
    }

    // io.in / io.out에 명시된 폭도 동일 net으로 등록 → 외부 진입점도 width 검사 대상
    if (circuit.io() != null) {
      for (String label : circuit.io().in()) {
        recordWidth(label, circuit.io().widthOf(label),
            where + " io.in[" + label + "]", netWidths, netWidthSource);
      }
      for (String label : circuit.io().out()) {
        recordWidth(label, circuit.io().widthOf(label),
            where + " io.out[" + label + "]", netWidths, netWidthSource);
      }
    }
  }

  /** 컴포넌트 1개의 모든 port-net 폭을 등록. */
  private void recordComponentWidths(Netlist.Component comp, String where,
                                     Map<String, Integer> netWidths,
                                     Map<String, String> netWidthSource,
                                     Map<String, Netlist.Circuit> allCircuits) {
    String tagBase = where + " comp '" + comp.id() + "' (" + comp.type() + ")";

    // Gates / NOT / BUFFER 같은 in[]/out 패턴
    if (comp.in() != null && !"DotMatrix".equals(comp.type())) {
      int w = comp.widthOrDefault();
      for (String inNet : comp.in()) {
        recordWidth(inNet, w, tagBase + ".in", netWidths, netWidthSource);
      }
      if (comp.out() != null) {
        recordWidth(comp.out(), w, tagBase + ".out", netWidths, netWidthSource);
      }
    }

    // Pin (PIN_IN / PIN_OUT)
    if ("PIN_IN".equals(comp.type()) || "PIN_OUT".equals(comp.type())) {
      int w = comp.widthOrDefault();
      if (comp.out() != null) {
        recordWidth(comp.out(), w, tagBase + ".out", netWidths, netWidthSource);
      }
      if (comp.in() != null) {
        for (String inNet : comp.in()) {
          recordWidth(inNet, w, tagBase + ".in", netWidths, netWidthSource);
        }
      }
    }

    // ports 맵을 가진 컴포넌트들 (Register, Counter, ROM, Multiplexer, SUBCIRCUIT 등)
    if (comp.ports() != null) {
      for (Map.Entry<String, String> entry : comp.ports().entrySet()) {
        String port = entry.getKey();
        String net = entry.getValue();
        Integer w = portWidth(comp, port, allCircuits);
        if (w != null) {
          recordWidth(net, w, tagBase + ".port[" + port + "]", netWidths, netWidthSource);
        }
      }
    }
  }

  /**
   * 한 컴포넌트의 특정 port의 비트 폭을 결정.
   *
   * <p>타입과 attribute에 따라:
   * <ul>
   *   <li>Clock/Button/LED/DFF: 항상 1</li>
   *   <li>Constant/Register/Counter/Adder: width 또는 control(1)</li>
   *   <li>Multiplexer/Decoder: data는 width, Sel은 select_bits</li>
   *   <li>Splitter: Combined=width, 숫자 port=width/fanout</li>
   *   <li>DotMatrix: row 모드=cols, column 모드=rows</li>
   *   <li>ROM/RAM: A=addr_bits, D/Din/Dout=data_bits</li>
   *   <li>Shifter: data는 width, Sh는 log2(width)</li>
   *   <li>SUBCIRCUIT: target 회로의 io.widths 조회</li>
   * </ul>
   * 알 수 없으면 null (skip).
   */
  private static Integer portWidth(Netlist.Component comp, String portName,
                                   Map<String, Netlist.Circuit> allCircuits) {
    String type = comp.type();
    int dw = comp.widthOrDefault();

    if ("Clock".equals(type) || "Button".equals(type) || "LED".equals(type)
        || "DFF".equals(type)) {
      return 1;
    }
    if ("Constant".equals(type)) return dw;
    if ("Register".equals(type) || "Counter".equals(type)) {
      return ("Q".equals(portName) || "D".equals(portName)) ? dw : 1;
    }
    if ("Adder".equals(type)) {
      if ("A".equals(portName) || "B".equals(portName) || "S".equals(portName)) return dw;
      return 1;
    }
    if ("Comparator".equals(type)) {
      return ("A".equals(portName) || "B".equals(portName)) ? dw : 1;
    }
    if ("Multiplexer".equals(type)) {
      return "Sel".equals(portName) ? comp.selectBitsOrDefault() : dw;
    }
    if ("Decoder".equals(type)) {
      return "Sel".equals(portName) ? comp.selectBitsOrDefault() : 1;
    }
    if ("Splitter".equals(type)) {
      if ("Combined".equals(portName)) return dw;
      try {
        Integer.parseInt(portName);
        int fanout = Math.max(1, comp.ports().size() - 1);
        return Math.max(1, dw / fanout);
      } catch (NumberFormatException nf) {
        return null;
      }
    }
    if ("DotMatrix".equals(type)) {
      String inputType = comp.inputTypeOrDefault();
      if ("row".equals(inputType)) return comp.colsOrDefault();
      if ("column".equals(inputType)) return comp.rowsOrDefault();
      if ("select".equals(inputType)) {
        if ("ColSel".equals(portName)) return comp.colsOrDefault();
        if ("RowSel".equals(portName)) return comp.rowsOrDefault();
      }
      return null;
    }
    if ("HexDigit".equals(type)) {
      return "Hex".equals(portName) ? 4 : 1;
    }
    if ("ROM".equals(type) || "RAM".equals(type)) {
      if ("A".equals(portName)) return comp.addrBitsOrDefault();
      if ("D".equals(portName) || "Din".equals(portName) || "Dout".equals(portName)) {
        return comp.dataBitsOrDefault();
      }
      return 1;
    }
    if ("Shifter".equals(type)) {
      if ("In".equals(portName) || "Out".equals(portName)) return dw;
      if ("Sh".equals(portName)) {
        int w = dw, log = 1;
        while ((1 << log) < w) log++;
        return log;
      }
      return null;
    }
    if ("SUBCIRCUIT".equals(type) && comp.of() != null) {
      Netlist.Circuit target = allCircuits.get(comp.of());
      if (target != null && target.io() != null) {
        return target.io().widthOf(portName);
      }
      return null;
    }
    return null;
  }

  /** net의 폭을 등록. 이미 다른 폭으로 등록되어 있으면 mismatch 에러. */
  private void recordWidth(String net, int width, String source,
                           Map<String, Integer> netWidths,
                           Map<String, String> netWidthSource) {
    if (net == null || net.isBlank()) return;
    Integer existing = netWidths.get(net);
    if (existing == null) {
      netWidths.put(net, width);
      netWidthSource.put(net, source);
    } else if (existing != width) {
      errors.add(source + ": net '" + net + "' has width " + width
          + " here but was first recorded as " + existing
          + " at " + netWidthSource.get(net) + " (width mismatch)");
    }
  }
}
