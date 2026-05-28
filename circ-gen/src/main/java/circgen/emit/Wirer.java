package circgen.emit;

import circgen.netlist.Netlist;
import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitMutation;
import com.cburch.logisim.comp.Component;
import com.cburch.logisim.data.AttributeSet;
import com.cburch.logisim.data.Direction;
import com.cburch.logisim.data.Location;
import com.cburch.logisim.instance.Instance;
import com.cburch.logisim.instance.StdAttr;
import com.cburch.logisim.std.memory.RamAppearance;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.SortedMap;

/**
 * 컴포넌트 1개의 port를 net으로 연결하는 wiring 로직.
 *
 * <p>{@link #wireComponent}가 dispatcher 역할. 컴포넌트 타입에 따라 작은 wireXxx
 * 헬퍼로 분기. 각 헬퍼는 그 타입의 port-index 규칙 (Logisim factory의 컴포넌트
 * end ordering)을 알고, 각 port를 {@link PinPlacer#wirePin}으로 tunnel 배치.
 *
 * <p>대부분의 컴포넌트는 정적인 port-index 규칙을 가짐 ({@link PortSpec} 등록).
 * Splitter/Decoder/Multiplexer/DotMatrix/ROM/RAM/SUBCIRCUIT은 attribute에 따라
 * port 수/순서가 동적으로 변하므로 dedicated 헬퍼 필요.
 */
public final class Wirer {
  private Wirer() {}

  /**
   * 컴포넌트 1개의 모든 port를 wiring. 타입별 dispatch.
   */
  public static void wireComponent(Netlist.Component nc, Component instance,
                                   CircuitMutation mut, FactoryRegistry r,
                                   Map<String, Netlist.Circuit> netlistCircuits,
                                   Map<String, Circuit> logisimCircuits) {
    String type = nc.type();
    if ("SUBCIRCUIT".equals(type)) {
      wireSubcircuit(nc, instance, mut, r, logisimCircuits);
      return;
    }
    if ("Splitter".equals(type)) {
      wireSplitter(nc, instance, mut, r);
      return;
    }
    if ("Decoder".equals(type)) {
      wireDecoder(nc, instance, mut, r);
      return;
    }
    if ("Multiplexer".equals(type)) {
      wireMultiplexer(nc, instance, mut, r);
      return;
    }
    if ("DotMatrix".equals(type)) {
      wireDotMatrix(nc, instance, mut, r);
      return;
    }
    if ("ROM".equals(type) || "RAM".equals(type)) {
      wireMemory(nc, instance, mut, r);
      return;
    }
    if (PortSpec.isKnown(type)) {
      wireByPortSpec(nc, instance, mut, r);
      return;
    }
    // Fall-through: plain gate. out → end 0, in[i] → end (i+1).
    wireGate(nc, instance, mut, r);
  }

  // ───── 타입별 wiring ─────

  /**
   * Splitter: end[0]="Combined" (east), end[1..fanout]는 west의 numeric port.
   * {@link PinPlacer#wirePin}이 각 tunnel의 면을 자동 추론.
   */
  private static void wireSplitter(Netlist.Component nc, Component instance,
                                   CircuitMutation mut, FactoryRegistry r) {
    for (Map.Entry<String, String> entry : nc.ports().entrySet()) {
      String portName = entry.getKey();
      String netName  = entry.getValue();
      int idx;
      if ("Combined".equals(portName)) {
        idx = 0;
      } else {
        try {
          idx = Integer.parseInt(portName) + 1;
        } catch (NumberFormatException e) {
          throw new IllegalStateException(
              "Splitter '" + nc.id() + "' port must be 'Combined' or numeric, got '"
                  + portName + "'");
        }
      }
      PinPlacer.wirePin(mut, instance, idx, netName, r);
    }
  }

  /**
   * Decoder (Logisim): ps[0..outs-1]은 1-bit 출력, ps[outs]는 multi-bit Sel 입력,
   * ps[outs+1]은 optional Enable (우리는 안 씀).
   */
  private static void wireDecoder(Netlist.Component nc, Component instance,
                                  CircuitMutation mut, FactoryRegistry r) {
    int sb   = nc.selectBitsOrDefault();
    int outs = 1 << sb;
    for (Map.Entry<String, String> entry : nc.ports().entrySet()) {
      String portName = entry.getKey();
      String netName  = entry.getValue();
      int idx;
      if ("Sel".equals(portName)) {
        idx = outs;
      } else if (portName.startsWith("Out")) {
        int n;
        try { n = Integer.parseInt(portName.substring(3)); }
        catch (NumberFormatException e) {
          throw new IllegalStateException("Decoder bad port: " + portName);
        }
        if (n < 0 || n >= outs) {
          throw new IllegalStateException(
              "Decoder '" + nc.id() + "' Out" + n + " out of range (0.." + (outs - 1) + ")");
        }
        idx = n;
      } else {
        throw new IllegalStateException(
            "Decoder '" + nc.id() + "' unknown port '" + portName + "'");
      }
      PinPlacer.wirePin(mut, instance, idx, netName, r);
    }
  }

  /**
   * Multiplexer (Logisim, ATTR_ENABLE=false):
   * <pre>
   *   ps[0..inputs-1] = data 입력 (data width)
   *   ps[inputs]      = Sel (select_bits width)
   *   ps[ps.length-1] = Out (data width)
   * </pre>
   */
  private static void wireMultiplexer(Netlist.Component nc, Component instance,
                                      CircuitMutation mut, FactoryRegistry r) {
    int sb = nc.selectBitsOrDefault();
    int inputs = 1 << sb;
    int outIdx = instance.getEnds().size() - 1;
    for (Map.Entry<String, String> entry : nc.ports().entrySet()) {
      String portName = entry.getKey();
      String netName  = entry.getValue();
      int idx;
      if ("Sel".equals(portName)) {
        idx = inputs;
      } else if ("Out".equals(portName)) {
        idx = outIdx;
      } else if (portName.startsWith("In")) {
        int n;
        try { n = Integer.parseInt(portName.substring(2)); }
        catch (NumberFormatException e) {
          throw new IllegalStateException("Multiplexer bad port: " + portName);
        }
        if (n < 0 || n >= inputs) {
          throw new IllegalStateException(
              "Multiplexer '" + nc.id() + "' In" + n + " out of range (0.." + (inputs - 1) + ")");
        }
        idx = n;
      } else {
        throw new IllegalStateException(
            "Multiplexer '" + nc.id() + "' unknown port '" + portName + "'");
      }
      PinPlacer.wirePin(mut, instance, idx, netName, r);
    }
  }

  /**
   * DotMatrix port layout은 input_type 별:
   * <pre>
   *   column: ps[0..cols-1] = Col0..Col_{cols-1}  (각 rows-bit)
   *   row:    ps[0..rows-1] = Row0..Row_{rows-1}  (각 cols-bit)
   *   select: ps[0]=ColSel (cols-bit), ps[1]=RowSel (rows-bit)
   * </pre>
   * {@link PinPlacer#wirePin}이 tunnel 방향을 pin edge에서 자동 추론하므로
   * column-mode (south-facing) wire가 자동으로 세로로 그어짐.
   */
  private static void wireDotMatrix(Netlist.Component nc, Component instance,
                                    CircuitMutation mut, FactoryRegistry r) {
    String inputType = nc.inputTypeOrDefault();
    int cols = nc.colsOrDefault();
    int rows = nc.rowsOrDefault();
    for (Map.Entry<String, String> entry : nc.ports().entrySet()) {
      String portName = entry.getKey();
      String netName  = entry.getValue();
      int idx;
      if ("column".equals(inputType) && portName.startsWith("Col")) {
        idx = Integer.parseInt(portName.substring(3));
        if (idx < 0 || idx >= cols) {
          throw new IllegalStateException("DotMatrix '" + nc.id() + "' " + portName + " out of range");
        }
      } else if ("row".equals(inputType) && portName.startsWith("Row")) {
        idx = Integer.parseInt(portName.substring(3));
        if (idx < 0 || idx >= rows) {
          throw new IllegalStateException("DotMatrix '" + nc.id() + "' " + portName + " out of range");
        }
      } else if ("select".equals(inputType) && "ColSel".equals(portName)) {
        idx = 0;
      } else if ("select".equals(inputType) && "RowSel".equals(portName)) {
        idx = 1;
      } else {
        throw new IllegalStateException(
            "DotMatrix '" + nc.id() + "' port '" + portName + "' invalid for input_type=" + inputType);
      }
      PinPlacer.wirePin(mut, instance, idx, netName, r);
    }
  }

  /**
   * ROM/RAM port 인덱스는 동적 — attribute (LINE_ATTR, ENABLES_ATTR, BUS_SEP, CLEAR_PIN,
   * ASYNC_READ 등) 조합에 따라 변함. {@link RamAppearance}의 static helper로 각 port의
   * 인덱스를 live AttributeSet에서 조회한 다음, 우리의 named port (A, D, Din, Dout, W,
   * Clk, OE, Clr)를 그 인덱스로 라우팅.
   *
   * <p>OE는 {@code databus=combined} 또는 {@code enables=byte}일 때만 활성. Clr는
   * {@code clearpin=true}일 때만. attribute와 JSON 포트가 일치하지 않으면 idx=-1로
   * IllegalStateException 발생.
   */
  private static void wireMemory(Netlist.Component nc, Component instance,
                                 CircuitMutation mut, FactoryRegistry r) {
    AttributeSet attrs = instance.getAttributeSet();
    for (Map.Entry<String, String> entry : nc.ports().entrySet()) {
      String portName = entry.getKey();
      String netName  = entry.getValue();
      int idx = switch (portName) {
        case "A"    -> RamAppearance.getAddrIndex(0, attrs);
        case "D", "Dout" -> RamAppearance.getDataOutIndex(0, attrs);
        case "Din"  -> RamAppearance.getDataInIndex(0, attrs);
        case "W"    -> RamAppearance.getWEIndex(0, attrs);
        case "Clk"  -> RamAppearance.getClkIndex(0, attrs);
        case "OE"   -> RamAppearance.getOEIndex(0, attrs);
        case "Clr"  -> RamAppearance.getClrIndex(0, attrs);
        default -> throw new IllegalStateException(
            nc.type() + " '" + nc.id() + "' unknown port '" + portName + "'");
      };
      if (idx < 0) {
        throw new IllegalStateException(
            nc.type() + " '" + nc.id() + "' port '" + portName
                + "' has no Logisim equivalent under current attribute combination"
                + " (RAM attrs: databus/asyncread/clearpin/enables)");
      }
      PinPlacer.wirePin(mut, instance, idx, netName, r);
    }
  }

  /** {@link PortSpec} 등록된 컴포넌트 (DFF, Register, Counter, Adder 등). */
  private static void wireByPortSpec(Netlist.Component nc, Component instance,
                                     CircuitMutation mut, FactoryRegistry r) {
    PortSpec spec = PortSpec.get(nc.type());
    for (Map.Entry<String, String> entry : nc.ports().entrySet()) {
      String portName = entry.getKey();
      String netName  = entry.getValue();
      Integer idx = spec.indexOf(portName);
      if (idx == null) {
        throw new IllegalStateException(
            nc.type() + " '" + nc.id() + "' has unknown port '" + portName + "'");
      }
      PinPlacer.wirePin(mut, instance, idx, netName, r);
    }
  }

  /**
   * SUBCIRCUIT의 port 인덱스는 target 회로의 CircuitAppearance.getPortOffsets에서
   * 얻음. {@link #buildPortIndex}가 label → index 매핑 빌드.
   */
  private static void wireSubcircuit(Netlist.Component nc, Component instance,
                                     CircuitMutation mut, FactoryRegistry r,
                                     Map<String, Circuit> logisimCircuits) {
    Circuit source = logisimCircuits.get(nc.of());
    Map<String, Integer> labelToIndex = buildPortIndex(source, Direction.EAST);

    for (Map.Entry<String, String> entry : nc.ports().entrySet()) {
      String portLabel = entry.getKey();
      String netName   = entry.getValue();
      Integer idx = labelToIndex.get(portLabel);
      if (idx == null) {
        throw new IllegalStateException(
            "SUBCIRCUIT '" + nc.id() + "' port '" + portLabel
                + "' not found on circuit '" + nc.of() + "' (known: "
                + labelToIndex.keySet() + ")");
      }
      PinPlacer.wirePin(mut, instance, idx, netName, r);
    }
  }

  /** Fall-through: plain gate. out → end 0, in[i] → end (i+1). */
  private static void wireGate(Netlist.Component nc, Component instance,
                               CircuitMutation mut, FactoryRegistry r) {
    if (nc.out() != null) {
      PinPlacer.wirePin(mut, instance, 0, nc.out(), r);
    }
    if (nc.in() != null) {
      for (int i = 0; i < nc.in().size(); i++) {
        PinPlacer.wirePin(mut, instance, i + 1, nc.in().get(i), r);
      }
    }
  }

  // ───── helpers ─────

  /**
   * Subcircuit 인스턴스의 {portLabel → pin index} 맵 빌드.
   *
   * <p>순서는 {@code CircuitAppearance#getPortOffsets} 따름 — 이게 Logisim이
   * 인스턴스의 {@code getEnd(i)}에 쓰는 순서.
   */
  private static Map<String, Integer> buildPortIndex(Circuit source, Direction facing) {
    SortedMap<Location, Instance> portOffsets = source.getAppearance().getPortOffsets(facing);
    Map<String, Integer> labelToIndex = new LinkedHashMap<>();
    int i = 0;
    for (Map.Entry<Location, Instance> entry : portOffsets.entrySet()) {
      String label = entry.getValue().getAttributeValue(StdAttr.LABEL);
      if (label != null && !label.isBlank()) {
        labelToIndex.put(label, i);
      }
      i++;
    }
    return labelToIndex;
  }
}
