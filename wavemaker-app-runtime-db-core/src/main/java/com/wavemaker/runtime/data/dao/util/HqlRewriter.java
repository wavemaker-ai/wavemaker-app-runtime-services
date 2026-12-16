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
package com.wavemaker.runtime.data.dao.util;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Rewrites an HQL query written for Hibernate 5 into the form Hibernate 7 accepts, keeping what it returns:
 * <ul>
 *   <li>{@code = null} and {@code != null} to {@code is null} and {@code is not null}, which is what Hibernate 5 ran;</li>
 *   <li>a string literal compared with a number, a date, a timestamp or a boolean (in a comparison, a between or an in list) to the
 *   literal of that type: {@code '1'} to {@code 1}, {@code '2024-01-15'} to {@code {d '2024-01-15'}}, {@code '2024-01-15 10:30'} to
 *   {@code {ts '2024-01-15 10:30:00'}}, {@code 'Y'} to {@code true}. The database converted the string to that value in Hibernate 5;</li>
 *   <li>a query with several roots or joins and no select clause, to one that selects each of them, as Hibernate 5 did;</li>
 *   <li>an association compared with a number, in a comparison or an in list, to its id: {@code e.department = 1} to
 *   {@code e.department.id = 1}, which is what Hibernate 5 compared. An association whose entity has no single id of a basic type is
 *   left as it is;</li>
 *   <li>an update written with {@code from}, {@code update from Employee e set ...}, to {@code update Employee e set ...}.</li>
 * </ul>
 * The type of what a literal is compared with comes from the {@link EntityTypes}: an attribute, written {@code alias.attribute},
 * {@code alias.association.attribute} or, with a single root, just {@code attribute}, or a function of one, like
 * {@code year(e.hireDate)}, {@code count(e)} or {@code max(e.salary)}. The aliases of a subquery are its own, and the ones of the
 * surrounding queries. A literal whose type is not known, or that does not fit it, like a boolean compared with {@code 'maybe'}, is left
 * as it is.
 *
 * <p>The query is read with its string literals masked, so nothing inside one is taken for part of the query, and each query or
 * subquery with what is inside its parentheses blanked, so what is left is that query at its own level.
 *
 * <p>The upgrade of a project (ProjectUpgrade1201Dot12EnableLegacyHqlSupport) turns this on for a data service that has a
 * query of these shapes, so the two are to be kept in step.
 */
public final class HqlRewriter {

    /**
     * What the entities of the data service say: the type of an attribute (string, boolean, date, timestamp, integer or decimal, or
     * null when it is none of those), the entity that an association leads to, and the name of the id attribute of an entity (null
     * when it has no single id of a basic type).
     */
    public interface EntityTypes {

        String typeOf(String entity, String attribute);

        String targetOf(String entity, String association);

        String idOf(String entity);
    }

    /**
     * The query after the rewrite, and what was changed in it. The query is the one given when nothing was changed.
     */
    public record Result(String hql, List<String> changes) {

        public boolean changed() {
            return !changes.isEmpty();
        }
    }

    /**
     * A query or one of its subqueries: where its text is; the entity of each alias it can use, its own and the ones of the
     * surrounding queries; the entity of its single root, when it has one root and no join, which an attribute written without an
     * alias is one of; and the aliases of its roots and joins that a select clause would select, or null when one of them has none.
     */
    private record Scope(int start, int end, Map<String, String> aliases, String singleRoot, List<String> selected) {
    }

    private static final String ALIAS_STOP_WORDS = "join|inner|left|right|full|cross|outer|fetch|on|with|where|group|order|having";
    private static final String PATH = "[A-Za-z_]\\w*(?:\\.[A-Za-z_]\\w*)*";
    private static final String COMPARISON = "(?:<>|!=|<=|>=|=|<|>)";
    // what a literal is compared with: a function, like year(e.hireDate) or count(*), or a path, like e.department.id. The arguments
    // of a function are read a run of characters at a time, as a group repeated for each character overflows the stack of the regex
    // on a long list of values
    private static final String OPERAND = "(?:(\\w+)\\s*\\(([^()]*+(?:\\([^()]*+\\)[^()]*+)*+)\\)|(" + PATH + "))";

    private static final Pattern ROOT = Pattern.compile("^\\s*([\\w.]+)(?:\\s+(?:as\\s+)?(?!(?:" + ALIAS_STOP_WORDS + ")\\b)(\\w+))?",
        Pattern.CASE_INSENSITIVE);
    private static final Pattern JOIN = Pattern.compile("\\bjoin\\s+(fetch\\s+)?([\\w.]+)(?:\\s+(?:as\\s+)?(?!(?:" + ALIAS_STOP_WORDS
        + ")\\b)(\\w+))?", Pattern.CASE_INSENSITIVE);
    // the start of the from clause, or of the entity of an update or a delete written without from
    private static final Pattern SOURCE = Pattern.compile("\\b(from|update|delete(?!\\s+from\\b))\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern SET = Pattern.compile("\\bset\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern FROM_CLAUSE_END = Pattern.compile("\\b(where|group\\s+by|order\\s+by|having)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern LEADING_FROM = Pattern.compile("^\\s*from\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern WHERE = Pattern.compile("\\bwhere\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern UPDATE_OR_INSERT = Pattern.compile("^\\s*(update|insert)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern NULL_COMPARISON = Pattern.compile("(?<![<>!=])(=|!=|<>)\\s*null\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern SUBQUERY_START = Pattern.compile("\\s*(?:select|from)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern LITERAL = Pattern.compile("'[^']*'");
    // what can come right before a literal (each one anchored at the literal), and the operand before that
    private static final Pattern JDBC_ESCAPE_BEFORE = Pattern.compile("\\{\\s*(?:d|ts|t)\\s*\\z", Pattern.CASE_INSENSITIVE);
    private static final Pattern COMPARISON_BEFORE = Pattern.compile(COMPARISON + "\\s*\\z");
    private static final Pattern FIRST_BOUND_BEFORE = Pattern.compile("(?:\\bnot\\s+)?\\bbetween\\s*\\z", Pattern.CASE_INSENSITIVE);
    private static final Pattern SECOND_BOUND_BEFORE = Pattern.compile(
        "(?:\\bnot\\s+)?\\bbetween(?:\\s*'[^']*'\\s*|\\s*\\{[^{}]*}\\s*|\\s+[:?]?[\\w.]+\\s+)and\\s*\\z", Pattern.CASE_INSENSITIVE);
    private static final Pattern IN_BEFORE = Pattern.compile("(?:\\bnot\\s+)?\\bin\\s*\\z", Pattern.CASE_INSENSITIVE);
    private static final Pattern OPERAND_BEFORE = Pattern.compile("(?<![\\w.:?])" + OPERAND + "\\s*\\z");
    // what can come right after a literal, and the operand after that
    private static final Pattern COMPARISON_AFTER = Pattern.compile("\\s*" + COMPARISON);
    private static final Pattern OPERAND_AFTER = Pattern.compile("\\s*" + OPERAND);
    private static final Pattern UPDATE_FROM = Pattern.compile("^(\\s*update)\\s+from\\b", Pattern.CASE_INSENSITIVE);
    // a number written without quotes, not part of a name, a path or a positional parameter
    private static final Pattern NUMBER = Pattern.compile("(?<![\\w.:?])-?\\d+(?:\\.\\d+)?(?![\\w.])");
    private static final Pattern DATE_TIME = Pattern.compile("(\\d{4}-\\d{2}-\\d{2})(?:[ T](\\d{2}:\\d{2})(:\\d{2}(?:\\.\\d+)?)?)?");

    private HqlRewriter() {
    }

    public static Result rewrite(String hql, EntityTypes model) {
        return rewrite(hql, model, true);
    }

    /**
     * Rewrites the query. Without {@code canAddSelect}, a query of several roots or joins and no select clause gets none, for a query
     * that is run for the rows of one entity.
     */
    public static Result rewrite(String hql, EntityTypes model, boolean canAddSelect) {
        List<String> changes = new ArrayList<>();
        // the from of an update first, as it would be read as the entity of the update
        String withoutFrom = fixUpdateFrom(hql, changes);
        String withIds = fixAssociationNumbers(withoutFrom, model, changes);
        String masked = maskLiterals(withIds);
        List<Scope> scopes = readScopes(masked, model);
        List<String> literalChanges = new ArrayList<>();
        String updated = fixLiterals(withIds, masked, scopes, model, literalChanges);
        updated = fixNullComparisons(updated, changes);
        changes.addAll(literalChanges);
        if (canAddSelect) {
            updated = addSelect(updated, scopes.get(0), changes);
        }
        return new Result(updated, List.copyOf(changes));
    }

    // ---------------------------------------------------------------- update from

    private static String fixUpdateFrom(String hql, List<String> changes) {
        Matcher updateFrom = UPDATE_FROM.matcher(maskLiterals(hql));
        if (!updateFrom.find()) {
            return hql;
        }
        changes.add("removed the from of the update");
        return hql.substring(0, updateFrom.end(1)) + hql.substring(updateFrom.end());
    }

    // ---------------------------------------------------------------- an association compared with a number

    /**
     * Compares the id of an association that is compared with a number, as Hibernate 5 did. Hibernate 7 checks the rewritten query, so
     * a path that is a collection and not a single association is left as it is written.
     */
    private static String fixAssociationNumbers(String hql, EntityTypes model, List<String> changes) {
        String masked = maskLiterals(hql);
        List<Scope> scopes = readScopes(masked, model);
        // where to write the id, after the path of the association, once for each path, like the one of an in list
        TreeSet<Integer> ends = new TreeSet<>();
        Map<Integer, String> ids = new HashMap<>();
        Matcher number = NUMBER.matcher(masked);
        while (number.find()) {
            Matcher operand = comparedWith(masked, number.start(), number.end());
            if (operand == null || operand.group(3) == null || ends.contains(operand.end(3))) {
                continue;
            }
            String target = targetOfPath(operand.group(3), scopeAt(scopes, number.start()), model);
            String id = target == null ? null : model.idOf(target);
            if (id != null) {
                ends.add(operand.end(3));
                ids.put(operand.end(3), id);
                changes.add("compared the id of " + operand.group(3) + " with the number, as " + operand.group(3) + "." + id);
            }
        }
        StringBuilder result = new StringBuilder(hql);
        for (int end : ends.descendingSet()) {
            result.insert(end, "." + ids.get(end));
        }
        return result.toString();
    }

    /**
     * The entity that the path leads to when its last name is an association, or null when it is an attribute or not known.
     */
    private static String targetOfPath(String path, Scope scope, EntityTypes model) {
        String[] names = path.split("\\.");
        String entity;
        int next;
        if (names.length > 1 && scope.aliases().containsKey(names[0])) {
            entity = scope.aliases().get(names[0]);
            next = 1;
        } else if (scope.singleRoot() != null && !scope.aliases().containsKey(names[0])) {
            entity = scope.singleRoot();
            next = 0;
        } else {
            return null;
        }
        for (; next < names.length && entity != null; next++) {
            entity = model.targetOf(entity, names[next]);
        }
        return entity;
    }

    // ---------------------------------------------------------------- string literals of a number, a date or a boolean

    private static String fixLiterals(String hql, String masked, List<Scope> scopes, EntityTypes model, List<String> changes) {
        StringBuilder result = new StringBuilder();
        int last = 0;
        Matcher literal = LITERAL.matcher(masked);
        while (literal.find()) {
            Matcher operand = comparedWith(masked, literal.start(), literal.end());
            String value = hql.substring(literal.start() + 1, literal.end() - 1);
            String replacement = operand == null ? null : typedLiteral(value, typeOf(operand, scopeAt(scopes, literal.start()), model));
            if (replacement != null) {
                result.append(hql, last, literal.start()).append(replacement);
                last = literal.end();
                changes.add("wrote the string literal '" + value + "' compared with " + hql.substring(operand.start(), operand.end()).strip()
                    + " as " + replacement);
            }
        }
        return last == 0 ? hql : result.append(hql.substring(last)).toString();
    }

    /**
     * What the literal is compared with: the operand on the other side of its comparison, or the one of the between or the in list it
     * is in, as a match of {@link #OPERAND}. Null when it is none of those, like the literal of a like or of a JDBC escape.
     */
    private static Matcher comparedWith(String masked, int start, int end) {
        if (matchEndingAt(JDBC_ESCAPE_BEFORE, masked, start) != null) {
            return null;
        }
        Matcher before = matchEndingAt(COMPARISON_BEFORE, masked, start);
        if (before != null) {
            return matchEndingAt(OPERAND_BEFORE, masked, before.start());
        }
        Matcher after = COMPARISON_AFTER.matcher(masked).region(end, masked.length());
        if (after.lookingAt()) {
            Matcher operand = OPERAND_AFTER.matcher(masked).region(after.end(), masked.length());
            return operand.lookingAt() ? operand : null;
        }
        before = matchEndingAt(FIRST_BOUND_BEFORE, masked, start);
        if (before == null) {
            before = matchEndingAt(SECOND_BOUND_BEFORE, masked, start);
        }
        if (before == null) {
            // an in list, and not the in of a subquery
            int open = enclosingParenthesis(masked, start);
            boolean list = open >= 0 && !SUBQUERY_START.matcher(masked).region(open + 1, masked.length()).lookingAt();
            before = list ? matchEndingAt(IN_BEFORE, masked, open) : null;
        }
        return before == null ? null : matchEndingAt(OPERAND_BEFORE, masked, before.start());
    }

    /**
     * The match of the pattern, anchored with {@code \z}, that ends at the position, or null.
     */
    private static Matcher matchEndingAt(Pattern pattern, String text, int end) {
        Matcher matcher = pattern.matcher(text).region(0, end);
        return matcher.find() ? matcher : null;
    }

    /**
     * The type of the operand: the one of its attribute, or the one its function returns.
     */
    private static String typeOf(Matcher operand, Scope scope, EntityTypes model) {
        if (operand.group(3) != null) {
            return typeOfPath(operand.group(3), scope, model);
        }
        String argument = operand.group(2).trim();
        return switch (operand.group(1).toLowerCase(Locale.ROOT)) {
            case "year", "month", "day", "hour", "minute", "second", "quarter", "week", "length", "character_length", "char_length",
                 "locate", "size", "index", "count" -> "integer";
            case "avg" -> "decimal";
            case "min", "max", "sum", "abs" -> argument.matches(PATH) ? typeOfPath(argument, scope, model) : null;
            default -> null;
        };
    }

    /**
     * The type of the attribute the path leads to, through the associations it goes along, or null when it is not known.
     */
    private static String typeOfPath(String path, Scope scope, EntityTypes model) {
        String[] names = path.split("\\.");
        String entity;
        int next;
        if (names.length > 1 && scope.aliases().containsKey(names[0])) {
            entity = scope.aliases().get(names[0]);
            next = 1;
        } else if (scope.singleRoot() != null && !scope.aliases().containsKey(names[0])) {
            // an attribute written without an alias, of the single root of the query
            entity = scope.singleRoot();
            next = 0;
        } else {
            return null;
        }
        for (; next < names.length - 1 && entity != null; next++) {
            entity = model.targetOf(entity, names[next]);
        }
        return entity == null ? null : model.typeOf(entity, names[names.length - 1]);
    }

    /**
     * The text to write instead of the literal, or null when the type is not known, is a string, or the literal does not fit it. Each
     * one is the value the database made of the string in Hibernate 5: a date with a time is only one day at midnight, and a date
     * alone is a timestamp at midnight.
     */
    private static String typedLiteral(String value, String type) {
        if (type == null) {
            return null;
        }
        String number = value.strip();
        Matcher dateTime = DATE_TIME.matcher(value);
        boolean isDateTime = dateTime.matches();
        return switch (type) {
            case "integer" -> number.matches("-?\\d+") ? number : null;
            case "decimal" -> number.matches("-?\\d+(\\.\\d+)?") ? number : null;
            case "date" -> isDateTime && (dateTime.group(2) == null || "00:00".equals(dateTime.group(2))
                && (dateTime.group(3) == null || dateTime.group(3).matches(":00(\\.0+)?"))) ? "{d '" + dateTime.group(1) + "'}" : null;
            case "timestamp" -> isDateTime ? "{ts '" + dateTime.group(1) + " " + (dateTime.group(2) == null ? "00:00" : dateTime.group(2))
                + (dateTime.group(3) == null ? ":00" : dateTime.group(3)) + "'}" : null;
            case "boolean" -> switch (value.toLowerCase(Locale.ROOT)) {
                // the usual ways to write a boolean as a string, any other one is left as what it means is not known
                case "y", "yes", "t", "true", "1" -> "true";
                case "n", "no", "f", "false", "0" -> "false";
                default -> null;
            };
            default -> null;
        };
    }

    // ---------------------------------------------------------------- the query and its subqueries

    /**
     * The query and each of its subqueries, a query before the ones it holds.
     */
    private static List<Scope> readScopes(String masked, EntityTypes model) {
        List<Scope> scopes = new ArrayList<>();
        scopes.add(readScope(masked, 0, masked.length(), Map.of(), model));
        for (int i = 0; i < masked.length(); i++) {
            if (masked.charAt(i) == '(' && SUBQUERY_START.matcher(masked).region(i + 1, masked.length()).lookingAt()) {
                scopes.add(readScope(masked, i + 1, closingParenthesis(masked, i), scopeAt(scopes, i).aliases(), model));
            }
        }
        return scopes;
    }

    /**
     * Reads the from clause (or the entity of an update or a delete) of the query or subquery between start and end.
     */
    private static Scope readScope(String masked, int start, int end, Map<String, String> outer, EntityTypes model) {
        String text = flatten(masked.substring(start, end));
        Map<String, String> aliases = new HashMap<>(outer);
        Matcher source = SOURCE.matcher(text);
        if (!source.find()) {
            return new Scope(start, end, aliases, null, null);
        }
        Matcher stop = ("update".equalsIgnoreCase(source.group(1)) ? SET : FROM_CLAUSE_END).matcher(text);
        int clauseEnd = stop.find(source.end()) ? stop.start() : text.length();
        Map<String, String> own = new HashMap<>();
        List<String> selected = new ArrayList<>();
        boolean selectable = true;
        int roots = 0;
        int joins = 0;
        String root = null;
        for (String item : text.substring(source.end(), clauseEnd).split(",", -1)) {
            Matcher rootMatcher = ROOT.matcher(item);
            if (!rootMatcher.find()) {
                selectable = false;
                continue;
            }
            roots++;
            root = rootMatcher.group(1).substring(rootMatcher.group(1).lastIndexOf('.') + 1);
            selectable &= rootMatcher.group(2) != null;
            if (rootMatcher.group(2) != null) {
                own.put(rootMatcher.group(2), root);
                selected.add(rootMatcher.group(2));
            }
            Matcher join = JOIN.matcher(item);
            while (join.find()) {
                joins++;
                String target = join.group(3) == null ? null : entityOfPath(join.group(2), own, outer, model);
                if (target != null) {
                    own.put(join.group(3), target);
                }
                // a fetch join is not part of the result, it never was
                if (join.group(1) == null) {
                    selectable &= join.group(3) != null;
                    selected.add(join.group(3));
                }
            }
        }
        aliases.putAll(own);
        return new Scope(start, end, aliases, roots == 1 && joins == 0 ? root : null, selectable ? selected : null);
    }

    /**
     * The innermost query or subquery that holds the position.
     */
    private static Scope scopeAt(List<Scope> scopes, int position) {
        Scope innermost = scopes.get(0);
        for (Scope scope : scopes) {
            if (scope.start() <= position && position < scope.end() && scope.start() >= innermost.start()) {
                innermost = scope;
            }
        }
        return innermost;
    }

    /**
     * The entity that a path of associations from an alias leads to, like {@code e.department}, or null.
     */
    private static String entityOfPath(String path, Map<String, String> own, Map<String, String> outer, EntityTypes model) {
        String[] names = path.split("\\.");
        String entity = own.containsKey(names[0]) ? own.get(names[0]) : outer.get(names[0]);
        for (int i = 1; i < names.length && entity != null; i++) {
            entity = model.targetOf(entity, names[i]);
        }
        return names.length > 1 ? entity : null;
    }

    // ---------------------------------------------------------------- = null

    /**
     * Rewrites {@code = null} and {@code != null}. In an update the {@code = null} of its set clause is an assignment, so only its
     * where clause is rewritten, and an insert has no comparison to rewrite.
     */
    private static String fixNullComparisons(String hql, List<String> changes) {
        String masked = maskLiterals(hql);
        String flat = flatten(masked);
        int searchFrom = 0;
        Matcher statement = UPDATE_OR_INSERT.matcher(flat);
        if (statement.find()) {
            Matcher where = WHERE.matcher(flat);
            if ("insert".equalsIgnoreCase(statement.group(1)) || !where.find()) {
                return hql;
            }
            searchFrom = where.start();
        }
        Matcher comparison = NULL_COMPARISON.matcher(masked).region(searchFrom, masked.length());
        StringBuilder result = new StringBuilder();
        int last = 0;
        while (comparison.find()) {
            // "e.manager=null" has no space before the operator, and the rewrite needs one
            boolean spaceBefore = comparison.start() > 0 && !Character.isWhitespace(hql.charAt(comparison.start() - 1));
            result.append(hql, last, comparison.start()).append(spaceBefore ? " " : "")
                .append("=".equals(comparison.group(1)) ? "is null" : "is not null");
            last = comparison.end();
        }
        if (last == 0) {
            return hql;
        }
        changes.add("compared with null using is null / is not null");
        return result.append(hql.substring(last)).toString();
    }

    // ---------------------------------------------------------------- several roots or joins without a select clause

    private static String addSelect(String hql, Scope query, List<String> changes) {
        Matcher from = LEADING_FROM.matcher(hql);
        if (!from.find() || query.selected() == null || query.selected().size() < 2) {
            return hql;
        }
        String select = "select " + String.join(", ", query.selected()) + " ";
        int fromStart = from.end() - "from".length();
        changes.add("added the select clause '" + select.trim() + "' that Hibernate 5 implied");
        return hql.substring(0, fromStart) + select + hql.substring(fromStart);
    }

    // ---------------------------------------------------------------- reading the query

    /**
     * The text with what is inside its parentheses blanked, keeping the parentheses and its length, so what is left is the text at its
     * own level.
     */
    private static String flatten(String text) {
        StringBuilder flat = new StringBuilder(text.length());
        int depth = 0;
        for (char c : text.toCharArray()) {
            if (c == ')') {
                depth--;
            }
            flat.append(depth > 0 ? ' ' : c);
            if (c == '(') {
                depth++;
            }
        }
        return flat.toString();
    }

    /**
     * The closing parenthesis of the one that opens at the position, or the end of the text when it has none.
     */
    private static int closingParenthesis(String masked, int open) {
        int depth = 0;
        for (int i = open; i < masked.length(); i++) {
            if (masked.charAt(i) == '(') {
                depth++;
            } else if (masked.charAt(i) == ')' && --depth == 0) {
                return i;
            }
        }
        return masked.length();
    }

    /**
     * The opening parenthesis of the innermost parentheses that hold the position, or -1.
     */
    private static int enclosingParenthesis(String masked, int position) {
        int depth = 0;
        for (int i = position - 1; i >= 0; i--) {
            if (masked.charAt(i) == ')') {
                depth++;
            } else if (masked.charAt(i) == '(' && depth-- == 0) {
                return i;
            }
        }
        return -1;
    }

    /**
     * The query with the text of its string literals replaced by underscores, so a keyword or a comma inside a literal is not taken
     * for part of the query. It keeps its length, so a position in it is a position in the query.
     */
    private static String maskLiterals(String hql) {
        StringBuilder masked = new StringBuilder(hql.length());
        boolean inLiteral = false;
        for (int i = 0; i < hql.length(); i++) {
            char c = hql.charAt(i);
            if (c == '\'') {
                if (inLiteral && i + 1 < hql.length() && hql.charAt(i + 1) == '\'') {
                    masked.append("__");
                    i++;
                    continue;
                }
                inLiteral = !inLiteral;
                masked.append(c);
            } else {
                masked.append(inLiteral ? '_' : c);
            }
        }
        return masked.toString();
    }
}
