/*
 * Drishti Engines · first-party engines by contract.
 *
 * Copyright (c) 2026 Ashutosh Sinha <ajsinha@gmail.com>.
 * All rights reserved.
 *
 * PROPRIETARY AND CONFIDENTIAL.
 *
 * This file is the confidential and proprietary property of Ashutosh Sinha.
 * Unauthorised copying, use, modification, distribution or disclosure of this
 * file, via any medium, is strictly prohibited except with the express prior
 * written permission of the copyright holder.
 *
 * See the LICENSE file in the root of this repository for the full terms.
 */
package com.ash.engines.python;

import com.ash.engine.ColumnSchema;
import com.ash.engine.Control;
import com.ash.engine.EngineException;
import com.ash.engine.EngineException.Kind;
import com.ash.engine.InputTable;
import com.ash.engine.TableFiles;
import java.nio.file.Path;
import java.util.List;

/**
 * The column hand-over (EN-48): an input table becomes one table file in the request's scratch folder, written by the host's table-file
 * service ({@code EngineContext.tableFiles()}, engine API 0.1.3), which the worker reads with pyarrow. This engine links no Arrow class.
 * The host has already applied the viewer's row rules and masks (an open input is read as the caller), so what is written is exactly what
 * the person may see, and the file lives only as long as the request.
 */
final class FrameFiles {

    /** One column to hand over: its name and Data Protocol type ({@code string}, {@code integer}, {@code number}, {@code boolean}, {@code decimal}, {@code date}, ...). */
    record Col(String name, String type) {

        /** {@code NAME:type} as the parameter {@code frame-types} lists it. */
        static Col parse(String text) {
            int i = text.lastIndexOf(':');
            if (i <= 0 || i == text.length() - 1) {
                throw new IllegalArgumentException("a frame column is written NAME:type, not '" + text + "'");
            }
            return new Col(text.substring(0, i).strip(), text.substring(i + 1).strip());
        }

        ColumnSchema schema() {
            if (ColumnSchema.Carrier.of(type) == ColumnSchema.Carrier.LIST) {
                throw new IllegalArgumentException("the column " + name + " is a list: list columns are not handed to Python code");
            }
            return ColumnSchema.of(name, type, true);
        }
    }

    private FrameFiles() {
    }

    /**
     * Writes {@code table}'s {@code columns} to {@code file}. Refuses (PYT-2010) when the table has more than {@code maxRows} rows, before
     * reading any when the host knows the count; a count that passes it while reading is the service's own refusal (ENG-7008).
     */
    static TableFiles.Written write(TableFiles files, InputTable table, List<Col> columns, Path file, int maxRows, Control control) throws EngineException {
        if (table.rows() > maxRows) {
            throw new EngineException(Codes.FRAME_LIMIT, Kind.LIMIT, "the frame " + table.name() + " has " + table.rows() + " rows; the python engine takes at most "
                    + maxRows + " (option max-input-rows): group or filter it first");
        }
        return files.write(table, columns.stream().map(Col::schema).toList(), file, maxRows, control);
    }
}
