package com.cburch.logisim.file;

import java.io.OutputStream;

public final class HeadlessExporter {
  private HeadlessExporter() {}

  public static void write(LogisimFile file, OutputStream out, Loader loader) throws Exception {
    XmlWriter.write(file, out, loader, null, null, false);
  }
}
