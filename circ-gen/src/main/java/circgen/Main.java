package circgen;

import circgen.emit.Emitter;
import circgen.netlist.Netlist;
import circgen.netlist.NetlistParser;
import circgen.netlist.Validator;

import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.file.Path;

public final class Main {
  public static void main(String[] args) throws Exception {
    if (args.length < 2) {
      System.err.println("Usage: java circgen.Main <input.json> <output.circ>");
      System.exit(2);
    }
    String inputPath  = args[0];
    String outputPath = args[1];

    // parseFile handles single-file (no imports) and multi-file (with imports)
    // entry points uniformly.
    Netlist netlist = NetlistParser.parseFile(Path.of(inputPath));
    Validator.validate(netlist);

    try (OutputStream out = new FileOutputStream(outputPath)) {
      Emitter.emit(netlist, out);
    }
    System.out.println("Wrote " + outputPath);
  }
}
