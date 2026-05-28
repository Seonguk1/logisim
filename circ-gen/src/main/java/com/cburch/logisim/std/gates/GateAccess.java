package com.cburch.logisim.std.gates;

import com.cburch.logisim.instance.InstanceFactory;

/**
 * <b>⚠️ DEAD CODE — {@code circgen.Spike}에서만 사용되던 package-private bypass adapter.</b>
 *
 * <p>Logisim의 gate factory들은 {@code package-private} {@code FACTORY} static 필드로
 * 노출. 이 클래스는 같은 패키지 안에 위치해서 그 필드들을 외부에 노출시키는 우회 통로.
 *
 * <p>현재는 {@code FactoryRegistry}가 {@code GatesLibrary} public API로 같은 결과를
 * 깔끔하게 얻으므로 이 adapter 패턴은 부정됨 (사용자 가이드: "public API 우선").
 *
 * <p>유일한 사용처 {@code Spike}와 함께 빌드 격리됨 (CLAUDE.md 빌드 명령에 안 잡힘).
 * 참고용 보존. 새 코드에서 참조 금지.
 */
public final class GateAccess {
  public static final InstanceFactory AND    = AndGate.FACTORY;
  public static final InstanceFactory OR     = OrGate.FACTORY;
  public static final InstanceFactory NOT    = NotGate.FACTORY;
  public static final InstanceFactory NAND   = NandGate.FACTORY;
  public static final InstanceFactory NOR    = NorGate.FACTORY;
  public static final InstanceFactory XOR    = XorGate.FACTORY;
  public static final InstanceFactory XNOR   = XnorGate.FACTORY;
  public static final InstanceFactory BUFFER = Buffer.FACTORY;

  private GateAccess() {}
}
