/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.util.meta;

import java.io.IOException;
import java.io.PrintStream;
import java.util.List;


/** exposes package private {@link Main} to tests in other packages */
public class MainAccess {

    private final Main main;

    public MainAccess(PrintStream out, List<MetaPlugin> plugins) {
        this.main = new Main(out, plugins);
    }

    public int run(String... args) throws IOException {
        return main.run(args);
    }
}
