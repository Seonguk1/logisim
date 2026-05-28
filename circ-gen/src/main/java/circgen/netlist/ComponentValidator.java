package circgen.netlist;

import circgen.emit.PortSpec;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 컴포넌트 1개에 대한 타입별 검증을 담당하는 dispatcher.
 *
 * <p>{@link #validate} 가 컴포넌트 타입에 따라 작은 type-specific 검증 메서드들에
 * 분기. 각 검증 메서드는 *얇은* 책임:
 * <ul>
 *   <li>필수 필드 존재 확인</li>
 *   <li>포트 이름이 type 정의에 맞는지 확인</li>
 *   <li>입력 net을 {@code netConsumers}에 등록, 출력 net을 {@code netDriver}에 등록</li>
 *   <li>위반 시 {@code errors} 리스트에 메시지 추가</li>
 * </ul>
 *
 * <p>{@code errors} 리스트는 생성 시 받은 reference를 공유. 여러 검증 클래스가
 * 같은 errors에 누적할 수 있음 (Validator 본체가 instance 1개 만들고 두 sub-validator
 * 모두에게 같은 list 넘김).
 *
 * <p>알려진 타입 목록 ({@link #BINARY_GATES} 등)과 {@link #isKnownType}는 type 식별
 * 책임의 본거지라 ComponentValidator에 둠. Validator는 이걸 dispatcher 호출 전
 * top-level 체크에서 사용.
 */
public final class ComponentValidator {

  public static final Set<String> BINARY_GATES = Set.of(
      "AND", "OR", "NAND", "NOR", "XOR", "XNOR");
  public static final Set<String> UNARY_GATES = Set.of("NOT", "BUFFER");
  public static final Set<String> PIN_TYPES = Set.of("PIN_IN", "PIN_OUT");

  /** 알려진 모든 컴포넌트 type 식별. Validator의 unknown-type 체크에서 호출. */
  public static boolean isKnownType(String type) {
    return BINARY_GATES.contains(type)
        || UNARY_GATES.contains(type)
        || PIN_TYPES.contains(type)
        || "SUBCIRCUIT".equals(type)
        || "Splitter".equals(type)
        || "Decoder".equals(type)
        || "Multiplexer".equals(type)
        || "DotMatrix".equals(type)
        || "LedBar".equals(type)
        || "ROM".equals(type)
        || "RAM".equals(type)
        || "DualRAM".equals(type)
        || "BitAdder".equals(type)
        || "DipSwitch".equals(type)
        || "PriorityEncoder".equals(type)
        || "Demultiplexer".equals(type)
        || PortSpec.isKnown(type);
  }

  // ROM/RAM ports.
  // RAM 기본 attribute (LINE_ATTR=SINGLE, 분리 Din/Dout, sync, LineEnables, no Clr)에서는
  // A/Din/Dout/W/Clk만 활성. `attrs.clearpin=true` → Clr 활성, `attrs.enables=byte` 또는
  // databus=combined → OE 활성. 따라서 OE/Clr는 옵션으로 두고, 실제 wiring 시 attribute
  // 조합과 일치 안 하면 {@link Wirer#wireMemory}가 IllegalStateException으로 차단.
  private static final Set<String> ROM_PORTS = Set.of("A", "D");
  private static final Set<String> ROM_REQUIRED = Set.of("A", "D");
  private static final Set<String> ROM_DRIVERS = Set.of("D");
  private static final Set<String> RAM_PORTS = Set.of("A", "Din", "Dout", "W", "Clk", "OE", "Clr");
  private static final Set<String> RAM_REQUIRED = Set.of("A", "Din", "Dout", "W", "Clk");
  private static final Set<String> RAM_DRIVERS = Set.of("Dout");

  private final List<String> errors;

  public ComponentValidator(List<String> errors) {
    this.errors = errors;
  }

  /**
   * 컴포넌트 1개를 타입에 따라 분기 검증.
   *
   * <p>호출 측 책임: {@code comp.type()} 이 {@link #isKnownType}을 통과한 상태여야
   * 함 (그렇지 않으면 dispatch가 silently no-op).
   */
  public void validate(Netlist.Component comp,
                       String where,
                       Map<String, String> netDriver,
                       Set<String> netConsumers,
                       Map<String, Netlist.Circuit> allCircuits) {
    String tag = where + " comp '" + comp.id() + "' (" + comp.type() + ")";
    String type = comp.type();

    if (BINARY_GATES.contains(type)) {
      validateBinaryGate(comp, tag, netDriver, netConsumers);
    } else if (UNARY_GATES.contains(type)) {
      validateUnaryGate(comp, tag, netDriver, netConsumers);
    } else if ("PIN_IN".equals(type)) {
      validatePinIn(comp, tag, netDriver);
    } else if ("PIN_OUT".equals(type)) {
      validatePinOut(comp, tag, netConsumers);
    } else if ("DotMatrix".equals(type) || "LedBar".equals(type)) {
      validateDotMatrix(comp, tag, netConsumers);
    } else if ("Multiplexer".equals(type)) {
      validateMultiplexer(comp, tag, netDriver, netConsumers);
    } else if ("Decoder".equals(type)) {
      validateDecoder(comp, tag, netDriver, netConsumers);
    } else if ("ROM".equals(type) || "RAM".equals(type)) {
      validateMemory(comp, tag, netDriver, netConsumers);
    } else if ("DualRAM".equals(type)) {
      validateDualRam(comp, tag, netDriver, netConsumers);
    } else if ("BitAdder".equals(type)) {
      validateBitAdder(comp, tag, netDriver, netConsumers);
    } else if ("DipSwitch".equals(type)) {
      validateDipSwitch(comp, tag, netDriver);
    } else if ("PriorityEncoder".equals(type)) {
      validatePriorityEncoder(comp, tag, netDriver, netConsumers);
    } else if ("Demultiplexer".equals(type)) {
      validateDemultiplexer(comp, tag, netDriver, netConsumers);
    } else if ("Splitter".equals(type)) {
      validateSplitter(comp, tag, netDriver, netConsumers);
    } else if ("SUBCIRCUIT".equals(type)) {
      validateSubcircuit(comp, tag, netDriver, netConsumers, allCircuits);
    } else if (PortSpec.isKnown(type)) {
      validateByPortSpec(comp, tag, netDriver, netConsumers);
    }
    // 외 경우: isKnownType 통과한 상태라는 가정 (호출 전 체크 책임)
  }

  // ───── type-specific validators ─────

  private void validateBinaryGate(Netlist.Component comp, String tag,
                                  Map<String, String> netDriver, Set<String> netConsumers) {
    if (comp.in() == null || comp.in().size() < 2) {
      errors.add(tag + ": needs 'in' array with ≥2 nets");
    } else if (comp.inputs() != null && comp.inputs() != comp.in().size()) {
      errors.add(tag + ": 'inputs'=" + comp.inputs()
          + " conflicts with in.length=" + comp.in().size());
    }
    if (comp.out() == null) errors.add(tag + ": missing 'out'");
    consume(comp.in(), netConsumers);
    drive(comp.out(), tag, netDriver);
  }

  private void validateUnaryGate(Netlist.Component comp, String tag,
                                 Map<String, String> netDriver, Set<String> netConsumers) {
    if (comp.in() == null || comp.in().size() != 1) {
      errors.add(tag + ": needs single input net");
    }
    if (comp.out() == null) errors.add(tag + ": missing 'out'");
    consume(comp.in(), netConsumers);
    drive(comp.out(), tag, netDriver);
  }

  private void validatePinIn(Netlist.Component comp, String tag,
                             Map<String, String> netDriver) {
    if (comp.label() == null) errors.add(tag + ": missing 'label'");
    if (comp.out() == null) errors.add(tag + ": missing 'out'");
    drive(comp.out(), tag, netDriver);
  }

  private void validatePinOut(Netlist.Component comp, String tag,
                              Set<String> netConsumers) {
    if (comp.label() == null) errors.add(tag + ": missing 'label'");
    if (comp.in() == null || comp.in().size() != 1) {
      errors.add(tag + ": needs single input net");
    }
    consume(comp.in(), netConsumers);
  }

  private void validateByPortSpec(Netlist.Component comp, String tag,
                                  Map<String, String> netDriver, Set<String> netConsumers) {
    if (comp.ports() == null) { errors.add(tag + ": missing 'ports' map"); return; }
    PortSpec spec = PortSpec.get(comp.type());
    for (Map.Entry<String, String> entry : comp.ports().entrySet()) {
      String portName = entry.getKey();
      String net = entry.getValue();
      if (!spec.hasPort(portName)) {
        errors.add(tag + ": unknown port '" + portName
            + "' (known: " + spec.portNames() + ")");
        continue;
      }
      if (spec.isOutput(portName)) {
        drive(net, tag + ".port[" + portName + "]", netDriver);
      } else {
        if (net != null && !net.isBlank()) netConsumers.add(net);
      }
    }
  }

  private void validateDotMatrix(Netlist.Component comp, String tag,
                                 Set<String> netConsumers) {
    if (comp.ports() == null) { errors.add(tag + ": missing 'ports' map"); return; }
    String inputType = comp.inputTypeOrDefault();
    int cols = comp.colsOrDefault();
    int rows = comp.rowsOrDefault();
    Set<String> expectedPorts;
    if ("column".equals(inputType)) {
      expectedPorts = new LinkedHashSet<>();
      for (int i = 0; i < cols; i++) expectedPorts.add("Col" + i);
    } else if ("row".equals(inputType)) {
      expectedPorts = new LinkedHashSet<>();
      for (int i = 0; i < rows; i++) expectedPorts.add("Row" + i);
    } else if ("select".equals(inputType)) {
      expectedPorts = Set.of("ColSel", "RowSel");
    } else {
      errors.add(tag + ": input_type must be 'column'|'row'|'select', got '" + inputType + "'");
      return;
    }
    for (String p : expectedPorts) {
      if (!comp.ports().containsKey(p)) {
        errors.add(tag + ": DotMatrix missing port '" + p + "'");
      }
    }
    for (Map.Entry<String, String> entry : comp.ports().entrySet()) {
      if (!expectedPorts.contains(entry.getKey())) {
        errors.add(tag + ": unknown DotMatrix port '" + entry.getKey() + "'");
        continue;
      }
      String net = entry.getValue();
      if (net != null && !net.isBlank()) netConsumers.add(net);
    }
  }

  private void validateMultiplexer(Netlist.Component comp, String tag,
                                   Map<String, String> netDriver, Set<String> netConsumers) {
    if (comp.ports() == null) { errors.add(tag + ": missing 'ports' map"); return; }
    int sb = comp.selectBitsOrDefault();
    if (sb < 1 || sb > 5) {
      errors.add(tag + ": 'select_bits' must be 1..5 (got " + sb + ")");
    }
    int inputs = 1 << sb;
    if (!comp.ports().containsKey("Sel")) {
      errors.add(tag + ": Multiplexer requires 'Sel' port");
    }
    if (!comp.ports().containsKey("Out")) {
      errors.add(tag + ": Multiplexer requires 'Out' port");
    }
    for (int i = 0; i < inputs; i++) {
      if (!comp.ports().containsKey("In" + i)) {
        errors.add(tag + ": Multiplexer missing port 'In" + i + "' (need " + inputs + " inputs)");
      }
    }
    for (Map.Entry<String, String> entry : comp.ports().entrySet()) {
      String portName = entry.getKey();
      String net = entry.getValue();
      if ("Out".equals(portName)) {
        drive(net, tag + ".port[Out]", netDriver);
      } else if ("Sel".equals(portName) || portName.startsWith("In")) {
        if (net != null && !net.isBlank()) netConsumers.add(net);
      } else {
        errors.add(tag + ": unknown Multiplexer port '" + portName + "'");
      }
    }
  }

  private void validateDecoder(Netlist.Component comp, String tag,
                               Map<String, String> netDriver, Set<String> netConsumers) {
    if (comp.ports() == null) { errors.add(tag + ": missing 'ports' map"); return; }
    int sb = comp.selectBitsOrDefault();
    if (sb < 1 || sb > 5) {
      errors.add(tag + ": 'select_bits' must be 1..5 (got " + sb + ")");
    }
    int outs = 1 << sb;
    if (!comp.ports().containsKey("Sel")) {
      errors.add(tag + ": Decoder requires 'Sel' port");
    }
    for (int i = 0; i < outs; i++) {
      if (!comp.ports().containsKey("Out" + i)) {
        errors.add(tag + ": Decoder missing port 'Out" + i + "' (need " + outs + " outputs)");
      }
    }
    for (Map.Entry<String, String> entry : comp.ports().entrySet()) {
      String portName = entry.getKey();
      String net = entry.getValue();
      if ("Sel".equals(portName)) {
        if (net != null && !net.isBlank()) netConsumers.add(net);
      } else if (portName.startsWith("Out")) {
        drive(net, tag + ".port[" + portName + "]", netDriver);
      } else {
        errors.add(tag + ": unknown Decoder port '" + portName + "'");
      }
    }
  }

  private void validateMemory(Netlist.Component comp, String tag,
                              Map<String, String> netDriver, Set<String> netConsumers) {
    boolean isRom = "ROM".equals(comp.type());
    Set<String> allowed  = isRom ? ROM_PORTS    : RAM_PORTS;
    Set<String> required = isRom ? ROM_REQUIRED : RAM_REQUIRED;
    Set<String> drivers  = isRom ? ROM_DRIVERS  : RAM_DRIVERS;

    int addrBits = comp.addrBitsOrDefault();
    int dataBits = comp.dataBitsOrDefault();
    if (addrBits < 2 || addrBits > 24) {
      errors.add(tag + ": addr_bits must be 2..24 (got " + addrBits + ")");
    }
    if (dataBits < 1 || dataBits > 64) {
      errors.add(tag + ": data_bits must be 1..64 (got " + dataBits + ")");
    }
    if (comp.contents() != null) {
      long maxLen = 1L << Math.min(addrBits, 30);
      if (comp.contents().size() > maxLen) {
        errors.add(tag + ": contents has " + comp.contents().size()
            + " entries but addr_bits=" + addrBits + " allows at most " + maxLen);
      }
      if (!isRom && !comp.contents().isEmpty()) {
        errors.add(tag + ": 'contents' is ROM-only (RAM is initialized at runtime)");
      }
    }

    if (comp.ports() == null) { errors.add(tag + ": missing 'ports' map"); return; }
    for (String req : required) {
      if (!comp.ports().containsKey(req)) {
        errors.add(tag + ": missing required port '" + req + "'");
      }
    }
    for (Map.Entry<String, String> entry : comp.ports().entrySet()) {
      String portName = entry.getKey();
      String net = entry.getValue();
      if (!allowed.contains(portName)) {
        errors.add(tag + ": unknown port '" + portName + "' (allowed: " + allowed + ")");
        continue;
      }
      if (drivers.contains(portName)) {
        drive(net, tag + ".port[" + portName + "]", netDriver);
      } else {
        if (net != null && !net.isBlank()) netConsumers.add(net);
      }
    }
  }

  /**
   * BitAdder (popcount): {@code inputs} 필드로 입력 개수 N 결정. 필수 포트: Out + In0..In{N-1}.
   * 모든 입력은 consumer, Out은 driver. Multiplexer의 In0..In{2^s-1} 검증과 동일 패턴.
   */
  private void validateBitAdder(Netlist.Component comp, String tag,
                                Map<String, String> netDriver, Set<String> netConsumers) {
    if (comp.ports() == null) { errors.add(tag + ": missing 'ports' map"); return; }
    int inputs = comp.inputs() != null ? comp.inputs() : 1;
    if (inputs < 1 || inputs > 64) {
      errors.add(tag + ": BitAdder 'inputs' must be 1..64 (got " + inputs + ")");
    }
    if (!comp.ports().containsKey("Out")) {
      errors.add(tag + ": BitAdder requires 'Out' port");
    }
    for (int i = 0; i < inputs; i++) {
      if (!comp.ports().containsKey("In" + i)) {
        errors.add(tag + ": BitAdder missing port 'In" + i + "' (need " + inputs + " inputs)");
      }
    }
    for (Map.Entry<String, String> entry : comp.ports().entrySet()) {
      String portName = entry.getKey();
      String net = entry.getValue();
      if ("Out".equals(portName)) {
        drive(net, tag + ".port[Out]", netDriver);
      } else if (portName.startsWith("In")) {
        if (net != null && !net.isBlank()) netConsumers.add(net);
      } else {
        errors.add(tag + ": unknown BitAdder port '" + portName + "'");
      }
    }
  }

  /**
   * PriorityEncoder: select_bits=s → n=2^s 입력. 필수 포트: In0..In{n-1} + Out + EnIn + EnOut + GS.
   * Out/EnOut/GS는 driver, In0..In(n-1)/EnIn은 consumer. Multiplexer 검증과 동일 패턴.
   */
  private void validatePriorityEncoder(Netlist.Component comp, String tag,
                                       Map<String, String> netDriver, Set<String> netConsumers) {
    if (comp.ports() == null) { errors.add(tag + ": missing 'ports' map"); return; }
    int sb = comp.selectBitsOrDefault();
    if (sb < 1 || sb > 5) {
      errors.add(tag + ": PriorityEncoder 'select_bits' must be 1..5 (got " + sb + ")");
    }
    int n = 1 << sb;
    for (String req : new String[]{"Out", "EnIn", "EnOut", "GS"}) {
      if (!comp.ports().containsKey(req)) {
        errors.add(tag + ": PriorityEncoder requires '" + req + "' port");
      }
    }
    for (int i = 0; i < n; i++) {
      if (!comp.ports().containsKey("In" + i)) {
        errors.add(tag + ": PriorityEncoder missing port 'In" + i + "' (need " + n + " inputs)");
      }
    }
    for (Map.Entry<String, String> entry : comp.ports().entrySet()) {
      String portName = entry.getKey();
      String net = entry.getValue();
      switch (portName) {
        case "Out", "EnOut", "GS" -> drive(net, tag + ".port[" + portName + "]", netDriver);
        case "EnIn" -> { if (net != null && !net.isBlank()) netConsumers.add(net); }
        default -> {
          if (portName.startsWith("In")) {
            if (net != null && !net.isBlank()) netConsumers.add(net);
          } else {
            errors.add(tag + ": unknown PriorityEncoder port '" + portName + "'");
          }
        }
      }
    }
  }

  /**
   * Demultiplexer: select_bits=s → n=2^s outputs. 필수 포트: Sel + In + Out0..Out(n-1).
   * Out{i}는 driver, Sel/In은 consumer. Decoder/Multiplexer 검증과 동일 패턴.
   */
  private void validateDemultiplexer(Netlist.Component comp, String tag,
                                     Map<String, String> netDriver, Set<String> netConsumers) {
    if (comp.ports() == null) { errors.add(tag + ": missing 'ports' map"); return; }
    int sb = comp.selectBitsOrDefault();
    if (sb < 1 || sb > 5) {
      errors.add(tag + ": Demultiplexer 'select_bits' must be 1..5 (got " + sb + ")");
    }
    int outputs = 1 << sb;
    if (!comp.ports().containsKey("Sel")) {
      errors.add(tag + ": Demultiplexer requires 'Sel' port");
    }
    if (!comp.ports().containsKey("In")) {
      errors.add(tag + ": Demultiplexer requires 'In' port");
    }
    for (int i = 0; i < outputs; i++) {
      if (!comp.ports().containsKey("Out" + i)) {
        errors.add(tag + ": Demultiplexer missing port 'Out" + i + "' (need " + outputs + " outputs)");
      }
    }
    for (Map.Entry<String, String> entry : comp.ports().entrySet()) {
      String portName = entry.getKey();
      String net = entry.getValue();
      if ("Sel".equals(portName) || "In".equals(portName)) {
        if (net != null && !net.isBlank()) netConsumers.add(net);
      } else if (portName.startsWith("Out")) {
        drive(net, tag + ".port[" + portName + "]", netDriver);
      } else {
        errors.add(tag + ": unknown Demultiplexer port '" + portName + "'");
      }
    }
  }

  /**
   * DipSwitch: ATTR_SIZE(=width)=N → 필수 포트 Out0..Out{N-1}, 전부 driver, 입력 없음.
   */
  private void validateDipSwitch(Netlist.Component comp, String tag,
                                 Map<String, String> netDriver) {
    if (comp.ports() == null) { errors.add(tag + ": missing 'ports' map"); return; }
    int n = comp.widthOrDefault();
    if (n < 1 || n > 32) {
      errors.add(tag + ": DipSwitch 'width' (size) must be 1..32 (got " + n + ")");
    }
    for (int i = 0; i < n; i++) {
      if (!comp.ports().containsKey("Out" + i)) {
        errors.add(tag + ": DipSwitch missing port 'Out" + i + "' (need " + n + " outputs)");
      }
    }
    for (Map.Entry<String, String> entry : comp.ports().entrySet()) {
      String portName = entry.getKey();
      String net = entry.getValue();
      if (portName.startsWith("Out")) {
        drive(net, tag + ".port[" + portName + "]", netDriver);
      } else {
        errors.add(tag + ": unknown DipSwitch port '" + portName + "'");
      }
    }
  }

  private static final Set<String> DUALRAM_ALLOWED = Set.of(
      "AddrA", "AddrB", "DinA", "DinB", "DoutA", "DoutB",
      "WA", "WB", "ClkA", "ClkB", "OEA", "OEB", "Clr");
  private static final Set<String> DUALRAM_REQUIRED = Set.of(
      "AddrA", "AddrB", "DinA", "DinB", "DoutA", "DoutB", "WA", "WB", "ClkA", "ClkB");
  private static final Set<String> DUALRAM_DRIVERS = Set.of("DoutA", "DoutB");

  /**
   * DualRAM: addr_bits/data_bits 검증 + 양 포트 필수 핀 확인. DoutA/DoutB만 driver,
   * 나머지는 consumer. OEA/OEB/Clr은 옵션(attribute 조합 안 맞으면 Wirer에서 IllegalState).
   */
  private void validateDualRam(Netlist.Component comp, String tag,
                               Map<String, String> netDriver, Set<String> netConsumers) {
    int addrBits = comp.addrBitsOrDefault();
    int dataBits = comp.dataBitsOrDefault();
    if (addrBits < 2 || addrBits > 24) {
      errors.add(tag + ": addr_bits must be 2..24 (got " + addrBits + ")");
    }
    if (dataBits < 1 || dataBits > 64) {
      errors.add(tag + ": data_bits must be 1..64 (got " + dataBits + ")");
    }
    if (comp.ports() == null) { errors.add(tag + ": missing 'ports' map"); return; }
    for (String req : DUALRAM_REQUIRED) {
      if (!comp.ports().containsKey(req)) {
        errors.add(tag + ": DualRAM missing required port '" + req + "'");
      }
    }
    for (Map.Entry<String, String> entry : comp.ports().entrySet()) {
      String portName = entry.getKey();
      String net = entry.getValue();
      if (!DUALRAM_ALLOWED.contains(portName)) {
        errors.add(tag + ": unknown DualRAM port '" + portName + "' (allowed: " + DUALRAM_ALLOWED + ")");
        continue;
      }
      if (DUALRAM_DRIVERS.contains(portName)) {
        drive(net, tag + ".port[" + portName + "]", netDriver);
      } else {
        if (net != null && !net.isBlank()) netConsumers.add(net);
      }
    }
  }

  private void validateSplitter(Netlist.Component comp, String tag,
                                Map<String, String> netDriver, Set<String> netConsumers) {
    if (comp.ports() == null) { errors.add(tag + ": missing 'ports' map"); return; }
    if (!comp.ports().containsKey("Combined")) {
      errors.add(tag + ": Splitter requires 'Combined' port");
    }
    int fanout = comp.ports().size() - (comp.ports().containsKey("Combined") ? 1 : 0);
    for (int i = 0; i < fanout; i++) {
      if (!comp.ports().containsKey(String.valueOf(i))) {
        errors.add(tag + ": Splitter missing numeric port '" + i + "'");
      }
    }
    // Splitter는 양방향. 모든 연결 net을 consumer + soft driver로 등록 →
    // net-existence 체크 통과, 실제 driver와 충돌 안 발생 (putIfAbsent).
    for (Map.Entry<String, String> entry : comp.ports().entrySet()) {
      String net = entry.getValue();
      if (net != null && !net.isBlank()) {
        netConsumers.add(net);
        netDriver.putIfAbsent(net, tag + ".port[" + entry.getKey() + "]");
      }
    }
  }

  private void validateSubcircuit(Netlist.Component comp, String tag,
                                  Map<String, String> netDriver, Set<String> netConsumers,
                                  Map<String, Netlist.Circuit> allCircuits) {
    if (comp.of() == null) { errors.add(tag + ": missing 'of'"); return; }
    Netlist.Circuit target = allCircuits.get(comp.of());
    if (target == null) {
      errors.add(tag + ": references unknown circuit '" + comp.of() + "'");
      return;
    }
    if (comp.ports() == null) { errors.add(tag + ": missing 'ports' map"); return; }

    Set<String> validInPorts  = target.io() == null ? Set.of() : Set.copyOf(target.io().in());
    Set<String> validOutPorts = target.io() == null ? Set.of() : Set.copyOf(target.io().out());

    for (Map.Entry<String, String> entry : comp.ports().entrySet()) {
      String portLabel = entry.getKey();
      String net = entry.getValue();
      if (validInPorts.contains(portLabel)) {
        netConsumers.add(net);
      } else if (validOutPorts.contains(portLabel)) {
        drive(net, tag + ".port[" + portLabel + "]", netDriver);
      } else {
        errors.add(tag + ": port '" + portLabel
            + "' is not declared in target circuit '" + comp.of() + "'");
      }
    }
  }

  // ───── 공용 helpers ─────

  /** net을 driver로 등록. 이미 driven 되어 있으면 multi-driver 충돌 에러. */
  private void drive(String net, String tag, Map<String, String> netDriver) {
    if (net == null || net.isBlank()) return;
    if (netDriver.containsKey(net)) {
      errors.add(tag + ": drives net '" + net + "' which is already driven by "
          + netDriver.get(net));
    } else {
      netDriver.put(net, tag);
    }
  }

  /** 입력 net 리스트를 consumer로 등록. blank/null은 skip. */
  private void consume(List<String> nets, Set<String> netConsumers) {
    if (nets == null) return;
    for (String n : nets) {
      if (n != null && !n.isBlank()) netConsumers.add(n);
    }
  }
}
