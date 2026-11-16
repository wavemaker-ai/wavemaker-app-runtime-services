/*******************************************************************************
 * Copyright (C) 2024-2025 WaveMaker, Inc.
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

package com.wavemaker.runtime.commons.util;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class UiBuildTypeSectionToggler {

    public static final String UI_BUILD_TYPE_ANGULAR = "angular";
    public static final String UI_BUILD_TYPE_REACT = "react";
    public static final String UI_BUILD_TYPE_WM = "wm";

    // Captures everything between <!-- Angular Start --> and <!-- Angular end --> (case-insensitive)
    private static final Pattern ANGULAR_SECTION_PATTERN = Pattern.compile(
        "(?is)(<!--\\s*Angular Start\\s*-->)(.*?)(<!--\\s*Angular end\\s*-->)");

    // Captures everything between <!-- React Start --> and <!-- React end --> (case-insensitive)
    private static final Pattern REACT_SECTION_PATTERN = Pattern.compile(
        "(?is)(<!--\\s*React Start\\s*-->)(.*?)(<!--\\s*React end\\s*-->)");

    // Matches each commented block: <!-- content --> ((?s) allows content to span multiple lines)
    private static final Pattern INNER_COMMENT_PATTERN = Pattern.compile("(?s)<!--\\s*(.+?)\\s*-->");

    // Matches non-empty, non-comment lines within a section (for commenting back)
    private static final Pattern INNER_ACTIVE_LINE_PATTERN = Pattern.compile(
        "(?m)^(\\s*+)(?!<!--)(\\S[^\\n]*)$");

    private UiBuildTypeSectionToggler() {
    }

    public static boolean isKnownBuildType(String uiBuildType) {
        return uiBuildType != null && List.of(UI_BUILD_TYPE_ANGULAR, UI_BUILD_TYPE_REACT, UI_BUILD_TYPE_WM).contains(uiBuildType);
    }

    public static String toggleSections(String content, String uiBuildType) {
        if (!isKnownBuildType(uiBuildType)) {
            return content;
        }
        if (UI_BUILD_TYPE_REACT.equals(uiBuildType)) {
            content = uncommentSection(content, REACT_SECTION_PATTERN);
            content = commentSection(content, ANGULAR_SECTION_PATTERN);
        } else {
            // angular and wm both activate the Angular section
            content = uncommentSection(content, ANGULAR_SECTION_PATTERN);
            content = commentSection(content, REACT_SECTION_PATTERN);
        }
        return content;
    }

    private static String uncommentSection(String content, Pattern sectionPattern) {
        Matcher sectionMatcher = sectionPattern.matcher(content);
        StringBuilder sb = new StringBuilder();
        while (sectionMatcher.find()) {
            String inner = INNER_COMMENT_PATTERN.matcher(sectionMatcher.group(2)).replaceAll("$1");
            sectionMatcher.appendReplacement(sb,
                Matcher.quoteReplacement(sectionMatcher.group(1) + inner + sectionMatcher.group(3)));
        }
        sectionMatcher.appendTail(sb);
        return sb.toString();
    }

    private static String commentSection(String content, Pattern sectionPattern) {
        Matcher sectionMatcher = sectionPattern.matcher(content);
        StringBuilder sb = new StringBuilder();
        while (sectionMatcher.find()) {
            String inner = INNER_COMMENT_PATTERN.matcher(sectionMatcher.group(2)).replaceAll("$1");
            inner = INNER_ACTIVE_LINE_PATTERN.matcher(inner).replaceAll("$1<!-- $2 -->");
            sectionMatcher.appendReplacement(sb,
                Matcher.quoteReplacement(sectionMatcher.group(1) + inner + sectionMatcher.group(3)));
        }
        sectionMatcher.appendTail(sb);
        return sb.toString();
    }
}
