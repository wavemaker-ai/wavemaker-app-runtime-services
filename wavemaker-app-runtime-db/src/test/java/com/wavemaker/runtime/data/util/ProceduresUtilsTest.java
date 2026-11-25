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
package com.wavemaker.runtime.data.util;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assertions;

/**
 * Created by anitha on 2/11/15.
 */

public class ProceduresUtilsTest {

    @Test
    public void jdbcComplianceProcedure() {
        final String procedure1 = """
            sp_create_workorder_detail
            :workorder,
            :workorderType,
            :typeid,
            :workorder1,
            """;
        final String jdbcComplianceProcedure1 = """
            sp_create_workorder_detail
            ?,
            ?,
            ?,
            ?,
            """;

        final String procedure2 = "sp_create_workorder_detail    :workorder,:workorderType,:typeid,:workorder1";
        final String jdbcComplianceProcedure2 = "sp_create_workorder_detail    ?,?,?,?";

        final String procedure3 = "sp_create_workorder_detail :workorder   ,:workorderType,:typeid,   :workorder1";
        final String jdbcComplianceProcedure3 = "sp_create_workorder_detail ?   ,?,?,   ?";

        final String procedure4 = "sp_create_workorder_detail :workorderType,:typeid,   :workorder1,:workorder   ";
        final String jdbcComplianceProcedure4 = "sp_create_workorder_detail ?,?,   ?,?   ";

        final String procedure5 = "sp_create_workorder_detail :workorderType,:workorder  ,:typeid,   :workorder1";
        final String jdbcComplianceProcedure5 = "sp_create_workorder_detail ?,?  ,?,   ?";

        final String procedure6 = "sp_create_workorder_detail :workorderType,:workorder,:typeid,   :workorder1";
        final String jdbcComplianceProcedure6 = "sp_create_workorder_detail ?,?,?,   ?";

        final String procedure7 = "sp_create_workorder_detail (:workorder)";
        final String jdbcComplianceProcedure7 = "sp_create_workorder_detail (?)";

        final String procedure8 = "sp_create_workorder_detail (:workordertype,:workorder   , :workorderNo)";
        final String jdbcComplianceProcedure8 = "sp_create_workorder_detail (:workordertype,?   , :workorderNo)";

        final String procedure9 = "update Register set name=:workorder where city=:workorderType and age =:typeid";
        final String jdbcComplianceProcedure9 = "update Register set name=? where city=? and age =?";

        final String[] namedParams = {"workorder", "workorderType", "typeid", "workorder1"};

        final Set<String> namedParamSet = new HashSet<>(Arrays.asList(namedParams));

        Assertions.assertEquals(jdbcComplianceProcedure1, ProceduresUtils.jdbcComplianceProcedure(procedure1, namedParamSet));
        Assertions.assertEquals(jdbcComplianceProcedure2, ProceduresUtils.jdbcComplianceProcedure(procedure2, namedParamSet));
        Assertions.assertEquals(jdbcComplianceProcedure3, ProceduresUtils.jdbcComplianceProcedure(procedure3, namedParamSet));
        Assertions.assertEquals(jdbcComplianceProcedure4, ProceduresUtils.jdbcComplianceProcedure(procedure4, namedParamSet));
        Assertions.assertEquals(jdbcComplianceProcedure5, ProceduresUtils.jdbcComplianceProcedure(procedure5, namedParamSet));
        Assertions.assertEquals(jdbcComplianceProcedure6, ProceduresUtils.jdbcComplianceProcedure(procedure6, namedParamSet));
        Assertions.assertEquals(jdbcComplianceProcedure7, ProceduresUtils.jdbcComplianceProcedure(procedure7, namedParamSet));
        Assertions.assertEquals(jdbcComplianceProcedure8, ProceduresUtils.jdbcComplianceProcedure(procedure8, namedParamSet));
        Assertions.assertEquals(jdbcComplianceProcedure9, ProceduresUtils.jdbcComplianceProcedure(procedure9, namedParamSet));

    }

    public static void main(String[] args) {
        new ProceduresUtilsTest().jdbcComplianceProcedure();
    }

}















