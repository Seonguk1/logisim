package circgen.netlist;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * circ-gen JSON 넷리스트 파싱의 최상위 오케스트레이터.
 *
 * <p>두 가지 공개 진입점:
 * <ul>
 *   <li>{@link #parseFile(Path)} — 디스크의 entry 파일을 읽고, 재귀적으로
 *       {@code imports} 까지 따라가서 모든 회로를 모음. {@code Main}이 호출.</li>
 *   <li>{@link #parse(Reader)} — imports 없는 단일 JSON. 테스트/프로그래밍 용도.</li>
 * </ul>
 *
 * <p>실제 작업은 4개 헬퍼 클래스에 위임 — 본 파일은 *호출 순서*만 보여줌:
 * <ul>
 *   <li>{@link JsonUtil} — JSON 파일 읽기, 필드 추출 (reqStr/optStr/reqArr/...)</li>
 *   <li>{@link ImportResolver} — imports 그래프 순회 + 중복/순환 검사</li>
 *   <li>{@link ComponentParser} — JsonObject → {@code Netlist.Circuit/Component} 변환</li>
 *   <li>{@link MacroExpander} — {@code foreach}/{@code template} 매크로 확장</li>
 * </ul>
 *
 * <p><strong>의도</strong>: 이 파일은 짧게 유지. "전체 파싱 흐름이 뭐지?" 궁금하면
 * {@code parseFile} 본문 5줄만 읽으면 끝. 세부 로직은 위임된 클래스에서 추적.
 */
public final class NetlistParser {
  private NetlistParser() {}

  /**
   * 디스크의 entry 파일을 파싱. imports 모두 해결한 완성된 {@link Netlist} 반환.
   *
   * <p>예: {@code parseFile(Path.of("examples/gol/m6_full.json"))} 호출 시
   * m6_full.json + 그 안의 imports (popcount8.json, cell.json, ...) 까지 모두 읽음.
   */
  public static Netlist parseFile(Path entry) throws IOException {
    // 1) 진입 JSON 파일 읽고 파싱 (디스크 IO + Gson)
    JsonObject root = JsonUtil.readJson(entry);

    // 2) 메타데이터 추출 — name은 선택사항, main은 필수 (최상위 회로 이름)
    String name = JsonUtil.optStr(root, "name");
    String main = JsonUtil.reqStr(root, "main");

    // 3) imports 그래프 재귀 순회 → 진입 파일 + 모든 import 파일의 회로들 수집
    //    (중복 이름 / 순환 import는 ImportResolver가 내부적으로 검사)
    List<Netlist.Circuit> circuits = ImportResolver.collectAll(entry, root);

    // 4) Netlist record로 묶어서 반환 → Main이 Validator/Emitter로 넘김
    return new Netlist(name, main, circuits);
  }

  /**
   * imports 없는 단일 JSON 파싱 (메모리에 있는 Reader로부터).
   * 테스트 또는 프로그래밍 방식 호출용. 일반 사용에선 {@link #parseFile} 사용.
   */
  public static Netlist parse(Reader reader) {
    // 1) Reader에서 JsonObject로 파싱
    JsonObject root = JsonUtil.GSON.fromJson(reader, JsonObject.class);
    if (root == null) {
      throw new IllegalArgumentException("Empty or invalid JSON");
    }

    // 2) 메타데이터 추출 (parseFile과 동일)
    String name = JsonUtil.optStr(root, "name");
    String main = JsonUtil.reqStr(root, "main");

    // 3) imports 없으므로 회로 배열만 직접 순회 (재귀 없음)
    List<Netlist.Circuit> circuits = parseCircuitsArray(root);

    // 4) Netlist record로 묶어서 반환
    return new Netlist(name, main, circuits);
  }

  /** {@code "circuits": [...]} 배열을 돌면서 각각 ComponentParser에 넘겨 변환. */
  private static List<Netlist.Circuit> parseCircuitsArray(JsonObject root) {
    List<Netlist.Circuit> circuits = new ArrayList<>();
    for (JsonElement el : JsonUtil.reqArr(root, "circuits")) {
      circuits.add(ComponentParser.parseCircuit(el.getAsJsonObject()));
    }
    return circuits;
  }
}
