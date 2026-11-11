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
package com.wavemaker.runtime.data.export;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Backs a "derived column" export field defined by a FreeMarker expression against each row's data (a
 * generated-entity instance, addressed as a JavaBean).
 */
class ExpressionFieldValueProviderTest {

    @Test
    void evaluatesAFreemarkerExpressionAgainstTheRowObjectAsABean() {
        ExpressionFieldValueProvider provider = new ExpressionFieldValueProvider("${name} (${salary})");

        Object value = provider.getValue(new Row("Alice", "50000"));

        assertEquals("Alice (50000)", value);
    }

    @Test
    void anInvalidExpressionAtEvaluationTimeIsSwallowedAndReturnsEmptyString() {
        // "${missing}" is valid FreeMarker syntax, but Row has no such property - by default FreeMarker treats
        // referencing an undefined variable as a runtime error, which getValue() catches and downgrades to "".
        ExpressionFieldValueProvider provider = new ExpressionFieldValueProvider("${missing}");

        Object value = provider.getValue(new Row("Alice", "50000"));

        assertEquals("", value);
    }

    @Test
    void anExpressionThatInstantiatesAnArbitraryClassIsRejectedNotExecuted() {
        // Regression test: the export expression field is untrusted client input, so it must only support
        // ${property}-style interpolation. An expression that tries to reach outside of that, such as one
        // instantiating an arbitrary class, must be rejected rather than evaluated.
        String unsupportedExpression = "<#assign x=\"freemarker.template.utility.Execute\"?new()>${x(\"id\")}";
        ExpressionFieldValueProvider provider = new ExpressionFieldValueProvider(unsupportedExpression);

        Object value = provider.getValue(new Row("Alice", "50000"));

        assertEquals("", value);
    }

    public static class Row {
        private final String name;
        private final String salary;

        public Row(String name, String salary) {
            this.name = name;
            this.salary = salary;
        }

        public String getName() {
            return name;
        }

        public String getSalary() {
            return salary;
        }
    }
}
