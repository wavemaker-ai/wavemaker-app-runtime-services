/*******************************************************************************
 * Copyright (C) 2022-2023 WaveMaker, Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 ******************************************************************************/
package com.wavemaker.runtime.data.export.util;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import com.wavemaker.runtime.data.model.JavaType;
import com.wavemaker.runtime.data.util.JavaTypeUtils;

/**
 * Writes CSV rows straight to the output stream, one row at a time, so an export never holds all rows in memory.
 * Values keep the text the earlier workbook-based conversion produced (trimmed values, java.sql.Date as dd-mm-yyyy,
 * other dates as their ISO text, blobs left empty), except that numbers are written in full instead of in
 * scientific notation.
 */
public class CSVRowWriter {

    private static final String SEPARATOR = ",";
    private static final String DATE_FORMAT = "dd-MM-yyyy";

    private final Writer writer;
    private boolean firstRow = true;

    public CSVRowWriter(OutputStream outputStream) {
        this.writer = new BufferedWriter(new OutputStreamWriter(outputStream, StandardCharsets.UTF_8));
    }

    public void writeRow(List<?> values) throws IOException {
        if (!firstRow) {
            writer.write("\n");
        }
        firstRow = false;
        writer.write(values.stream()
            .map(value -> escape(toText(value)))
            .collect(Collectors.joining(SEPARATOR)));
    }

    /**
     * Flushes the written rows; the stream stays open, it belongs to the caller.
     */
    public void flush() throws IOException {
        writer.flush();
    }

    private static String toText(Object value) {
        if (value == null) {
            return "";
        }
        Optional<JavaType> type = JavaTypeUtils.fromClassName(value.getClass().getCanonicalName());
        if (type.isEmpty()) {
            return value.toString();
        }
        return switch (type.get()) {
            case BLOB -> "";
            case DATE -> new SimpleDateFormat(DATE_FORMAT).format((Date) value);
            case BIG_DECIMAL -> ((BigDecimal) value).stripTrailingZeros().toPlainString();
            case DOUBLE, FLOAT -> Double.isFinite(((Number) value).doubleValue())
                ? new BigDecimal(value.toString()).stripTrailingZeros().toPlainString()
                : value.toString();
            default -> value.toString();
        };
    }

    private static String escape(String field) {
        String escaped = field;
        if (field.contains("\"")) {
            escaped = "\"" + field.replace("\"", "\"\"") + "\"";
        } else if (field.contains(SEPARATOR) || field.contains("\n")) {
            escaped = "\"" + field + "\"";
        }
        return escaped.trim();
    }
}
