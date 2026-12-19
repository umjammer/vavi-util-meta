/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.util.meta;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;


/**
 * A functionality of the meta manager.
 * <p>
 * Implementations are discovered by {@link java.util.ServiceLoader},
 * register them in {@code META-INF/services/vavi.util.meta.MetaPlugin}.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-01 nsano initial version <br>
 */
public interface MetaPlugin {

    /** short name used for selection and properties, e.g. "maven-plugins" */
    String name();

    /** one line description */
    String description();

    /** called once before processing projects */
    default void init(Config config) {
    }

    /**
     * Processes one project.
     *
     * @param project project root directory
     * @param dryRun when true, files must not be written
     * @return changes found (or made), never null
     */
    List<Change> process(Path project, boolean dryRun) throws IOException;
}
