/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.util.meta;

import java.nio.file.Path;


/**
 * One item checked by a plugin.
 *
 * @param plugin plugin name
 * @param project project root
 * @param file file relative to the project root
 * @param target what was checked, e.g. "actions/checkout", "maven-compiler-plugin"
 * @param from current value
 * @param to new value (same as from when nothing changes)
 * @param status result
 * @param note optional reason or error message
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-01 nsano initial version <br>
 */
public record Change(String plugin, Path project, Path file, String target, String from, String to, Status status, String note) {

    public enum Status {
        /** file was (or would be in dry-run) rewritten */
        UPDATED,
        /** already at the wanted value */
        UP_TO_DATE,
        /** not handled, see note */
        SKIPPED,
        /** failed, see note */
        ERROR
    }

    public static Change updated(String plugin, Path project, Path file, String target, String from, String to) {
        return new Change(plugin, project, file, target, from, to, Status.UPDATED, null);
    }

    public static Change upToDate(String plugin, Path project, Path file, String target, String value) {
        return new Change(plugin, project, file, target, value, value, Status.UP_TO_DATE, null);
    }

    public static Change skipped(String plugin, Path project, Path file, String target, String value, String note) {
        return new Change(plugin, project, file, target, value, value, Status.SKIPPED, note);
    }

    public static Change error(String plugin, Path project, Path file, String target, String value, String note) {
        return new Change(plugin, project, file, target, value, value, Status.ERROR, note);
    }
}
