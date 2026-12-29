/*
 * Copyright (c) 2012-2026 LabKey Corporation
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
package org.labkey.ehr.notification;

import org.labkey.api.data.ColumnInfo;
import org.labkey.api.data.CompareType;
import org.labkey.api.data.Container;
import org.labkey.api.data.Results;
import org.labkey.api.data.ResultsImpl;
import org.labkey.api.data.RuntimeSQLException;
import org.labkey.api.data.SimpleFilter;
import org.labkey.api.data.Sort;
import org.labkey.api.data.TableInfo;
import org.labkey.api.data.TableSelector;
import org.labkey.api.ehr.notification.AbstractEHRNotification;
import org.labkey.api.ldk.notification.EmailLinks;
import org.labkey.api.query.FieldKey;
import org.labkey.api.query.QueryHelper;
import org.labkey.api.query.QueryService;
import org.labkey.api.security.User;
import org.labkey.api.util.HtmlString;
import org.labkey.api.util.HtmlStringBuilder;
import org.labkey.api.view.ActionURL;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.labkey.api.util.DOM.TD;
import static org.labkey.api.util.DOM.TR;

/**
 * User: bbimber
 * Date: 8/4/12
 * Time: 8:28 PM
 */
public class OverdueWeightsNotification extends AbstractEHRNotification
{
    @Override
    public String getName()
    {
        return "Overdue Weight Alerts";
    }

    @Override
    public String getEmailSubject(Container c)
    {
        return "Overdue Weight Alerts: " + getDateTimeFormat(c).format(new Date());
    }

    @Override
    public String getCronString()
    {
        return "0 10 10 * * ?";
    }

    @Override
    public String getScheduleDescription()
    {
        return "every day at 10:10AM";
    }

    @Override
    public String getDescription()
    {
        return "The report sends alerts for any animal in caged locations without a weight or not weighted within the past 60 days.";
    }

    @Override
    public HtmlString getHtmlBody(Container c, User u)
    {
        final HtmlStringBuilder msg = HtmlStringBuilder.of("This email contains alerts of animals in cage locations not weighed in the past 60 days.  It was run on: " + getDateTimeFormat(c).format(new Date()) + ".")
            .unsafeAppend("<p>");

        getLivingWithoutWeight(c, u, msg);
        animalsNotWeightedInPast60Days(c, u, msg);

        return msg.getHtmlString();
    }

    /**
     * find animals not weighed in the past 60 days
     */
    private void animalsNotWeightedInPast60Days(Container c, User u, HtmlStringBuilder msg)
    {
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("calculated_status"), "Alive");
        filter.addCondition(FieldKey.fromString("Id/MostRecentWeight/DaysSinceWeight"), 60, CompareType.GT);
        filter.addCondition(FieldKey.fromString("Id/curLocation/Cage"), null, CompareType.NONBLANK);

        QueryHelper qh = new QueryHelper(c, u, "study", "Demographics", "Weight Detail");

        try (Results results = qh.select(filter))
        {

            if (results.next())
            {
                msg.unsafeAppend("<b>WARNING: The following animals are in cage locations and have not been weighed in the past 60 days:</b><br>");
                ActionURL url = getExecuteQueryUrl(c, "study", "Demographics", "By Location")
                        .addParameter("query.Id/MostRecentWeight/DaysSinceWeight~gt", 60)
                        .addParameter("query.calculated_status~eq", "Alive")
                        .addParameter("query.Id/curLocation/Cage~isnonblank", "");
                msg.unsafeAppend("<p>").append(EmailLinks.link("Click here to view them", url)).unsafeAppend("<p>\n");

                Map<String, Map<String, Map<String, Object>>> summary = new HashMap<>();
                do
                {
                    String area = results.getString(FieldKey.fromString("Id/curLocation/Area"));
                    if (area == null)
                        area = "No Area";

                    String room = results.getString(FieldKey.fromString("Id/curLocation/Room"));
                    if (room == null)
                        room = "No Room";

                    Map<String, Map<String, Object>> areaNode = summary.get(area);
                    if (areaNode == null)
                        areaNode = new HashMap<>();

                    Map<String, Object> roomNode = areaNode.get(room);
                    if (roomNode == null)
                    {
                        roomNode = new HashMap<>();
                        roomNode.put("incomplete", 0);
                        roomNode.put("complete", 0);
                        roomNode.put("html", HtmlStringBuilder.of());
                    }

                    roomNode.put("incomplete", (((Integer) roomNode.get("incomplete")) + 1));
                    HtmlStringBuilder html = (HtmlStringBuilder) roomNode.get("html");
                    html.append(TR(
                        TD(appendField("Id/curLocation/cage", results)),
                        TD(appendField("Id", results)),
                        TD(appendField("Id/MostRecentWeight/DaysSinceWeight", results))));

                    areaNode.put(room, roomNode);
                    summary.put(area, areaNode);
                }
                while (results.next());

                for (String area : summary.keySet())
                {
                    msg.unsafeAppend("<b>Area: ").append(area).unsafeAppend("</b><br><br>\n");
                    Map<String, Map<String, Object>> areaNode = summary.get(area);
                    for (String room : areaNode.keySet())
                    {
                        Map<String, Object> roomNode = areaNode.get(room);
                        msg.append("Room: " + room).unsafeAppend("<br>\n")
                            .unsafeAppend("<table border=1><tr><td>Cage</td><td>Id</td><td>Days Since Weight</td></tr>")
                            .append((HtmlStringBuilder) roomNode.get("html"))
                            .unsafeAppend("</table><p>\n");
                    }
                    msg.unsafeAppend("<p>");
                }
                msg.unsafeAppend("<hr>\n");
            }
        }
        catch (SQLException e)
        {
            throw new RuntimeSQLException(e);
        }
    }

    protected String appendField(String name, Results rs) throws SQLException
    {
        FieldKey key = FieldKey.fromString(name);
        return rs.getString(key) == null ? "" : rs.getString(key);
    }

    private void getLivingWithoutWeight(final Container c, User u, final HtmlStringBuilder msg)
    {
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("calculated_status"), "Alive");
        filter.addCondition(FieldKey.fromString("Id/MostRecentWeight/MostRecentWeightDate"), null, CompareType.ISBLANK);
        Sort sort = new Sort(getStudy(c).getSubjectColumnName());

        TableInfo ti = getStudySchema(c, u).getTable("Demographics");
        List<FieldKey> colKeys = new ArrayList<>();
        colKeys.add(FieldKey.fromString(getStudy(c).getSubjectColumnName()));
        colKeys.add(FieldKey.fromString("Id/age/AgeFriendly"));
        final Map<FieldKey, ColumnInfo> columns = QueryService.get().getColumns(ti, colKeys);

        TableSelector ts = new TableSelector(ti, columns.values(), filter, sort);
        if (ts.getRowCount() > 0)
        {
            msg.unsafeAppend("<b>WARNING: The following animals do not have a weight:</b><br>\n");
            ts.forEach(new TableSelector.ForEachBlock<>()
            {
                @Override
                public void exec(ResultSet rs) throws SQLException
                {
                    Results results = new ResultsImpl(rs, columns);
                    msg.append(rs.getString(getStudy(c).getSubjectColumnName()));
                    String age = results.getString(FieldKey.fromString("Id/age/AgeFriendly"));
                    if (age != null)
                        msg.append(" (Age: " + age + ")");

                    msg.unsafeAppend("<br>\n");
                }
            });

            ActionURL url = getExecuteQueryUrl(c, "study", "Demographics", null)
                    .addParameter("query.calculated_status~eq", "Alive")
                    .addParameter("query.Id/MostRecentWeight/MostRecentWeightDate~isblank", "");
            msg.unsafeAppend("<p>").append(EmailLinks.link("Click here to view these animals", url)).unsafeAppend("</p>\n")
                .unsafeAppend("<hr>\n");
        }
    }
}
