/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.labkey.api.ehr.notification;

import org.apache.logging.log4j.Logger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.Assert;
import org.junit.Test;
import org.labkey.api.data.ColumnInfo;
import org.labkey.api.data.Container;
import org.labkey.api.data.Results;
import org.labkey.api.data.RuntimeSQLException;
import org.labkey.api.data.TableInfo;
import org.labkey.api.data.TableSelector;
import org.labkey.api.ldk.notification.EmailLinks;
import org.labkey.api.module.Module;
import org.labkey.api.query.FieldKey;
import org.labkey.api.query.QueryService;
import org.labkey.api.security.User;
import org.labkey.api.util.HtmlString;
import org.labkey.api.util.HtmlStringBuilder;
import org.labkey.api.util.logging.LogHelper;
import org.labkey.api.view.ActionURL;

import java.sql.SQLException;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * A daily notification made of {@link DataValidationCheck}s, each rendered as its own section. Checks with no rows are
 * left out, and when every check is empty nothing is sent unless {@link #sendWhenNoIssues()} says otherwise.
 */
public abstract class AbstractDataValidationNotification extends AbstractEHRNotification
{
    public static final String NO_ISSUES_MESSAGE = "No Data Validation Issues";
    public static final String VIEW_ALL_LINK_TEXT = "View all";
    public static final String CHECK_FAILED_MESSAGE = "This check could not run: ";
    public static final int DEFAULT_MAX_ROWS_PER_CHECK = 500;
    private static final Logger LOG = LogHelper.getLogger(AbstractDataValidationNotification.class, "Data validation notification checks");
    static final String FLAGGED_STYLE = "background-color: #f8d7da;";
    private static final String CELL_STYLE = "padding: 5px; vertical-align: top; border: 1px solid #000000;";

    protected AbstractDataValidationNotification(Module owner)
    {
        super(owner);
    }

    /** The checks to run, in the order their sections appear. */
    protected abstract List<DataValidationCheck> getChecks(Container c);

    /** True to send a {@link #NO_ISSUES_MESSAGE} email when every check is empty; otherwise nothing is sent. */
    protected boolean sendWhenNoIssues()
    {
        return false;
    }

    /** Rows shown per section; a longer section ends with a count and a link to the full query. */
    protected int getMaxRowsPerCheck()
    {
        return DEFAULT_MAX_ROWS_PER_CHECK;
    }

    @Override
    public String getName()
    {
        return "Data Validation Notification";
    }

    @Override
    public String getCronString()
    {
        return "0 0 8 * * ?";
    }

    @Override
    public String getScheduleDescription()
    {
        return "Daily at 8:00 AM";
    }

    @Override
    public String getEmailSubject(Container c)
    {
        return "Data Validation Notification";
    }

    @Override
    public final @Nullable HtmlString getHtmlBody(Container c, User u)
    {
        List<CheckResult> results = getChecks(c).stream().map(check -> runCheckSafely(c, u, check)).toList();
        DateFormat dateFormat = getDateFormat(c);
        return renderBody(results, sendWhenNoIssues(), id -> getParticipantUrl(c, id), value -> formatValue(value, dateFormat));
    }

    /**
     * One check's rows, read from its query and capped at {@link #getMaxRowsPerCheck()}; total counts every failing row.
     * A non-null error means the check could not run and is reported as such.
     */
    public record CheckResult(@NotNull DataValidationCheck check, @NotNull List<Map<FieldKey, Object>> rows, long total, @NotNull String viewAllUrl, @Nullable String error)
    {
        public CheckResult(@NotNull DataValidationCheck check, @NotNull List<Map<FieldKey, Object>> rows, long total, @NotNull String viewAllUrl)
        {
            this(check, rows, total, viewAllUrl, null);
        }

        public static CheckResult failed(@NotNull DataValidationCheck check, @NotNull String viewAllUrl, @NotNull String error)
        {
            return new CheckResult(check, List.of(), 0, viewAllUrl, error);
        }
    }

    // Without this a broken check reads as a clean day, since nothing is sent when no check reports rows.
    private CheckResult runCheckSafely(Container c, User u, DataValidationCheck check)
    {
        try
        {
            return runCheck(c, u, check);
        }
        catch (RuntimeException e)
        {
            LOG.error("Data validation check '{}' failed in {}", check.title(), c.getPath(), e);
            String message = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            return CheckResult.failed(check, EmailLinks.absolute(getExecuteQueryUrl(c, check.schemaName(), check.queryName(), null)), message);
        }
    }

    private CheckResult runCheck(Container c, User u, DataValidationCheck check)
    {
        TableInfo ti = getTableInfo(u, c, check.schemaName(), check.queryName());

        Set<FieldKey> fieldKeys = new LinkedHashSet<>();
        for (DataValidationColumn column : check.columns())
        {
            fieldKeys.add(column.fieldKey());
            if (column.flaggedBy() != null)
                fieldKeys.add(column.flaggedBy());
        }
        Map<FieldKey, ColumnInfo> columns = QueryService.get().getColumns(ti, fieldKeys);
        Set<FieldKey> missing = new LinkedHashSet<>(fieldKeys);
        missing.removeAll(columns.keySet());
        if (!missing.isEmpty())
            throw new IllegalStateException("Data validation check '" + check.title() + "' needs columns missing from " +
                    check.schemaName() + "." + check.queryName() + ": " + missing);

        int maxRows = getMaxRowsPerCheck();
        List<Map<FieldKey, Object>> rows = new ArrayList<>();
        try (Results results = new TableSelector(ti, columns.values(), null, check.sort()).setMaxRows(maxRows).getResults())
        {
            while (results.next())
                rows.add(new HashMap<>(results.getFieldKeyRowMap()));
        }
        catch (SQLException e)
        {
            throw new RuntimeSQLException(e);
        }

        long total = rows.size() < maxRows ? rows.size() : new TableSelector(ti, columns.values(), null, null).getRowCount();
        return new CheckResult(check, rows, total, EmailLinks.absolute(getExecuteQueryUrl(c, check.schemaName(), check.queryName(), null)));
    }

    private static String getParticipantUrl(Container c, String id)
    {
        return EmailLinks.absolute(new ActionURL("ehr", "participantView", c).addParameter("participantId", id));
    }

    private static String formatValue(Object value, DateFormat dateFormat)
    {
        return value instanceof Date date ? dateFormat.format(date) : value.toString();
    }

    /** The email body for the given results, or null when nothing should be sent. */
    static @Nullable HtmlString renderBody(List<CheckResult> results, boolean sendWhenNoIssues,
                                           Function<String, String> participantUrl, Function<Object, String> formatter)
    {
        List<CheckResult> toReport = results.stream().filter(r -> r.error() != null || !r.rows().isEmpty()).toList();
        if (toReport.isEmpty())
            return sendWhenNoIssues ? HtmlStringBuilder.unsafe("<html><h4>").append(NO_ISSUES_MESSAGE).unsafeAppend("</h4></html>").getHtmlString() : null;

        HtmlStringBuilder html = HtmlStringBuilder.unsafe("<html>");
        toReport.forEach(result -> renderSection(result, participantUrl, formatter, html));
        html.unsafeAppend("</html>");
        return html.getHtmlString();
    }

    private static void renderSection(CheckResult result, Function<String, String> participantUrl, Function<Object, String> formatter, HtmlStringBuilder html)
    {
        DataValidationCheck check = result.check();
        html.unsafeAppend("<h4>").append(check.title()).unsafeAppend("</h4>");
        if (check.description() != null)
            html.unsafeAppend("<p>").append(check.description()).unsafeAppend("</p>");

        if (result.error() != null)
        {
            html.unsafeAppend("<p style=\"").append(FLAGGED_STYLE).unsafeAppend("\">").append(CHECK_FAILED_MESSAGE)
                    .append(result.error()).unsafeAppend("</p>");
            return;
        }

        html.unsafeAppend("<table style=\"border-collapse: collapse;\"><tr>");
        for (DataValidationColumn column : check.columns())
            html.unsafeAppend("<th style=\"").append(CELL_STYLE).unsafeAppend("\">").append(column.label()).unsafeAppend("</th>");
        html.unsafeAppend("</tr>");

        for (int i = 0; i < result.rows().size(); i++)
        {
            Map<FieldKey, Object> row = result.rows().get(i);
            html.unsafeAppend("<tr style=\"background-color:").append(i % 2 == 0 ? "#f2f2f2" : "#fff").unsafeAppend("\">");
            for (DataValidationColumn column : check.columns())
                renderCell(column, row, participantUrl, formatter, html);
            html.unsafeAppend("</tr>");
        }
        html.unsafeAppend("</table>");

        if (result.total() > result.rows().size())
            html.unsafeAppend("<p>Showing the first ").append(result.rows().size()).append(" of ").append(result.total()).unsafeAppend(".</p>");
        html.unsafeAppend("<p><a href=\"").append(result.viewAllUrl()).unsafeAppend("\">").append(VIEW_ALL_LINK_TEXT).unsafeAppend("</a></p>");
    }

    private static void renderCell(DataValidationColumn column, Map<FieldKey, Object> row, Function<String, String> participantUrl, Function<Object, String> formatter, HtmlStringBuilder html)
    {
        Object value = row.get(column.fieldKey());
        String text = value == null ? column.emptyText() : formatter.apply(value);
        boolean flagged = column.flaggedBy() != null && Boolean.TRUE.equals(row.get(column.flaggedBy()));

        html.unsafeAppend("<td style=\"").append(CELL_STYLE).append(flagged ? FLAGGED_STYLE : "").unsafeAppend("\">");
        if (column.isSubjectId() && value != null)
            html.unsafeAppend("<a href=\"").append(participantUrl.apply(text)).unsafeAppend("\">").append(text).unsafeAppend("</a>");
        else
            html.append(text);
        html.unsafeAppend("</td>");
    }

    public static class TestCase extends Assert
    {
        private static final FieldKey ID = FieldKey.fromString("Id");
        private static final FieldKey PROTOCOLS = FieldKey.fromString("protocols");
        private static final FieldKey PROTOCOLS_FLAGGED = FieldKey.fromString("protocolsFlagged");
        private static final FieldKey LOCATION = FieldKey.fromString("location");
        private static final Function<String, String> PARTICIPANT_URL = id -> "http://test/participant?id=" + id;

        private static DataValidationCheck check(String title)
        {
            return DataValidationCheck.builder(title, "study", "someQuery")
                    .description("Description of " + title)
                    .columns(DataValidationColumn.id(ID.toString()),
                            DataValidationColumn.text(PROTOCOLS.toString(), "Active Protocols").flaggedBy(PROTOCOLS_FLAGGED.toString()).emptyText("None"),
                            DataValidationColumn.text(LOCATION.toString(), "Location"))
                    .build();
        }

        private static CheckResult result(String title, long total, List<Map<FieldKey, Object>> rows)
        {
            return new CheckResult(check(title), rows, total, "http://test/viewAll/" + title);
        }

        private static Map<FieldKey, Object> row(String id, @Nullable String protocols, boolean flagged, String location)
        {
            Map<FieldKey, Object> row = new HashMap<>();
            row.put(ID, id);
            row.put(PROTOCOLS, protocols);
            row.put(PROTOCOLS_FLAGGED, flagged);
            row.put(LOCATION, location);
            return row;
        }

        private static @Nullable String render(boolean sendWhenNoIssues, List<CheckResult> results)
        {
            HtmlString body = renderBody(results, sendWhenNoIssues, PARTICIPANT_URL, Object::toString);
            return body == null ? null : body.toString();
        }

        private static @Nullable String render(CheckResult... results)
        {
            return render(false, List.of(results));
        }

        @Test
        public void testNothingToReport()
        {
            record Case(String name, boolean sendWhenNoIssues, List<CheckResult> results, boolean expectSent) {}
            for (Case c : List.of(
                    new Case("no checks, send", true, List.of(), true),
                    new Case("no checks, skip", false, List.of(), false),
                    new Case("empty checks, send", true, List.of(result("A", 0, List.of()), result("B", 0, List.of())), true),
                    new Case("empty checks, skip", false, List.of(result("A", 0, List.of()), result("B", 0, List.of())), false)))
            {
                String body = render(c.sendWhenNoIssues(), c.results());
                if (c.expectSent())
                    assertTrue(c.name() + ": " + body, body != null && body.contains(NO_ISSUES_MESSAGE));
                else
                    assertNull(c.name(), body);
            }
        }

        @Test
        public void testSections()
        {
            String body = render(
                    result("Empty Check", 0, List.of()),
                    result("Assignments", 3, List.of(row("A1", null, true, "<b>R1</b>"), row("A2", "P1", false, "R2"))));
            assertNotNull(body);

            assertFalse("Empty check should be left out: " + body, body.contains("Empty Check"));
            assertFalse("No-issues message shown alongside issues: " + body, body.contains(NO_ISSUES_MESSAGE));
            assertTrue("Missing heading: " + body, body.contains("<h4>Assignments</h4>"));
            assertTrue("Missing description: " + body, body.contains("<p>Description of Assignments</p>"));
            assertTrue("Missing column header: " + body, body.contains(">Active Protocols</th>"));
            assertTrue("Id should link to the animal: " + body, body.contains("<a href=\"http://test/participant?id=A1\">A1</a>"));
            assertTrue("Flagged null cell should be highlighted and show its empty text: " + body,
                    body.contains(FLAGGED_STYLE + "\">None</td>"));
            assertTrue("Unflagged cell should not be highlighted: " + body, body.contains("vertical-align: top; border: 1px solid #000000;\">P1</td>"));
            assertTrue("Values should be HTML-encoded: " + body, body.contains("&lt;b&gt;R1&lt;/b&gt;"));
            assertTrue("Truncated section should say so: " + body, body.contains("Showing the first 2 of 3."));
            assertTrue("Missing view-all link: " + body, body.contains("<a href=\"http://test/viewAll/Assignments\">" + VIEW_ALL_LINK_TEXT + "</a>"));
        }

        @Test
        public void testFailedCheck()
        {
            String body = render(
                    result("Empty Check", 0, List.of()),
                    CheckResult.failed(check("Broken"), "http://test/viewAll/Broken", "Missing column: <x>"));
            assertNotNull("A failed check must be sent even when sendWhenNoIssues is false", body);

            assertFalse("No-issues message shown alongside a failure: " + body, body.contains(NO_ISSUES_MESSAGE));
            assertTrue("Missing heading: " + body, body.contains("<h4>Broken</h4>"));
            assertTrue("Error should be reported and HTML-encoded: " + body, body.contains(CHECK_FAILED_MESSAGE + "Missing column: &lt;x&gt;"));
            assertFalse("A failed check should not render a grid: " + body, body.contains("<table"));
        }

        @Test
        public void testUntruncatedSection()
        {
            String body = render(result("Assignments", 1, List.of(row("A1", "P1", false, "R1"))));
            assertNotNull(body);
            assertFalse("Untruncated section should not report a cap: " + body, body.contains("Showing the first"));
        }
    }
}
