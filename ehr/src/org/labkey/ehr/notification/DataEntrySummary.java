/*
 * Copyright (c) 2013-2026 LabKey Corporation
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

import org.labkey.api.data.CompareType;
import org.labkey.api.data.Container;
import org.labkey.api.data.Selector;
import org.labkey.api.data.SimpleFilter;
import org.labkey.api.data.Sort;
import org.labkey.api.data.TableInfo;
import org.labkey.api.data.TableSelector;
import org.labkey.api.ehr.EHRService;
import org.labkey.api.ehr.dataentry.DataEntryForm;
import org.labkey.api.exp.api.StorageProvisioner;
import org.labkey.api.ldk.notification.EmailLinks;
import org.labkey.api.ldk.notification.EmailTables;
import org.labkey.api.ldk.notification.NotificationSection;
import org.labkey.api.query.FieldKey;
import org.labkey.api.query.QueryService;
import org.labkey.api.query.QueryUrls;
import org.labkey.api.query.UserSchema;
import org.labkey.api.security.User;
import org.labkey.api.study.Dataset;
import org.labkey.api.study.Study;
import org.labkey.api.study.StudyEntity;
import org.labkey.api.util.HtmlString;
import org.labkey.api.util.HtmlStringBuilder;
import org.labkey.api.util.PageFlowUtil;
import org.labkey.api.view.ActionURL;
import org.labkey.ehr.EHRManager;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Set;

/**
 * User: bimber
 * Date: 9/23/13
 * Time: 9:11 PM
 */
public class DataEntrySummary implements NotificationSection
{
    public DataEntrySummary()
    {
    }

    @Override
    public HtmlString getHtmlBody(Container c, User u)
    {
        final HtmlStringBuilder msg = HtmlStringBuilder.of();

        Set<Study> studies = EHRManager.get().getEhrStudies(u);
        if (studies == null || studies.isEmpty())
            return null;

        msg.unsafeAppend("<b>EHR Data Entry Summary:</b><p>");

        getTaskSummary(c, u, msg, studies);
        getRequestSummary(c, u, msg, studies);
        getDatasetRowsSummary(c, u, msg, studies);

        msg.unsafeAppend("<hr>");

        return msg.getHtmlString();
    }

    protected Date getYesterday()
    {
        Calendar yesterday = Calendar.getInstance();
        yesterday.setTime(new Date());
        yesterday.add(Calendar.DATE, -1);
        return yesterday.getTime();
    }

    protected void getRequestSummary(Container c, final User u, HtmlStringBuilder msg, Set<Study> studies)
    {
        final HtmlStringBuilder requestTable = HtmlStringBuilder.of();

        requestTable.unsafeAppend("Requests created yesterday:<br>");
        requestTable.unsafeAppend("<table border=1 style='border-collapse: collapse;'><tr style='font-weight: bold;'><td>Form Type</td><td>Total</td></tr>");
        boolean hasRequests = false;

        for (final Study s : studies)
        {
            UserSchema us = QueryService.get().getUserSchema(u, s.getContainer(), "ehr");
            if (us == null)
                continue;

            TableInfo requestSummary = us.getTable("requestSummary");
            if (requestSummary == null)
                continue;

            TableSelector tsRequest = new TableSelector(requestSummary, new SimpleFilter(FieldKey.fromString("created"), getYesterday(), CompareType.DATE_EQUAL), new Sort("-total"));
            if (tsRequest.exists())
            {
                hasRequests = true;
                tsRequest.forEach(new Selector.ForEachBlock<>()
                {
                    @Override
                    public void exec(ResultSet rs) throws SQLException
                    {
                        DataEntryForm form = EHRService.get().getDataEntryForm(rs.getString("formType"), s.getContainer(), u);
                        String label = form == null ? rs.getString("formType") + "*" : form.getLabel();

                        requestTable.unsafeAppend("<tr>");
                        EmailTables.appendCells(requestTable, label, String.valueOf(rs.getInt("total"))).unsafeAppend("</tr>");
                    }
                });
            }
        }

        requestTable.unsafeAppend("</table><p>");

        if (hasRequests)
        {
            msg.append(requestTable);
        }
        else
        {
            msg.unsafeAppend("No requests were created yesterday<p>");
        }
    }

    protected void getTaskSummary(Container c, final User u, HtmlStringBuilder msg, Set<Study> studies)
    {
        boolean hasTasks = false;
        final HtmlStringBuilder taskTable = HtmlStringBuilder.of();

        taskTable.unsafeAppend("Tasks created yesterday:<br>");
        taskTable.unsafeAppend("<table border=1 style='border-collapse: collapse;'><tr style='font-weight: bold;'><td>Folder</td><td>Form Type</td><td>Total</td></tr>");

        for (final Study s : studies)
        {
            UserSchema us = QueryService.get().getUserSchema(u, s.getContainer(), "ehr");
            if (us == null)
                continue;

            TableInfo taskSummary = us.getTable("taskSummary");
            if (taskSummary == null)
                continue;

            TableSelector tsTasks = new TableSelector(taskSummary, new SimpleFilter(FieldKey.fromString("created"), getYesterday(), CompareType.DATE_EQUAL), new Sort("-total"));
            if (tsTasks.exists())
            {
                hasTasks = true;
                tsTasks.forEach(new Selector.ForEachBlock<>()
                {
                    @Override
                    public void exec(ResultSet rs) throws SQLException
                    {
                        DataEntryForm form = EHRService.get().getDataEntryForm(rs.getString("formType"), s.getContainer(), u);
                        String label = form == null ? rs.getString("formType") + "*" : form.getLabel();

                        taskTable.unsafeAppend("<tr>");
                        EmailTables.appendCells(taskTable, s.getContainer().getPath(), label, String.valueOf(rs.getInt("total"))).unsafeAppend("</tr>");
                    }
                });
            }
        }

        taskTable.unsafeAppend("</table><p>");

        if (hasTasks)
        {
            msg.append(taskTable);
        }
        else
        {
            msg.unsafeAppend("No tasks were created yesterday<p>");
        }
    }

    @Override
    public boolean isAvailable(Container c, User u)
    {
        return true;
    }

    protected void getDatasetRowsSummary(Container c, User u, HtmlStringBuilder msg, Set<Study> studies)
    {
        HtmlStringBuilder results = HtmlStringBuilder.of();
        boolean hasResults = false;
        results.unsafeAppend("Records created yesterday:<br>");
        results.unsafeAppend("<table border=1 style='border-collapse: collapse;'><tr style='font-weight: bold;'><td>Folder</td><td>Dataset Name</td><td>Rows Not Created By Admin</td><td>Public Records Modified</td></tr>");

        for (final Study s : studies)
        {
            List<Dataset> datasets = new ArrayList<>();
            datasets.addAll(s.getDatasets());
            datasets.sort(Comparator.comparing(StudyEntity::getLabel, String.CASE_INSENSITIVE_ORDER));

            for (Dataset ds : datasets)
            {
                TableInfo ti = StorageProvisioner.createTableInfo(ds.getDomain());

                long rowCount = 0;
                SimpleFilter filter = new SimpleFilter(FieldKey.fromString("created"), getYesterday(), CompareType.DATE_EQUAL);
                if (ti.getColumn("createdby") != null)
                {
                    TableSelector ts2 = new TableSelector(ti, Collections.singleton("lsid"), filter, null);
                    rowCount = ts2.getRowCount();
                }

                //public records, modified yesterday, but not created yesterday
                SimpleFilter filter3 = new SimpleFilter(FieldKey.fromString("created"), getYesterday(), CompareType.DATE_NOT_EQUAL);
                filter3.addCondition(FieldKey.fromString("modified"), getYesterday(), CompareType.DATE_EQUAL);
                filter3.addCondition(FieldKey.fromString("qcstate/publicdata"), true, CompareType.EQUAL);
                TableSelector ts3 = new TableSelector(ds.getTableInfo(u), Collections.singleton("lsid"), filter3, null);
                long publicModified = ts3.getRowCount();

                if (rowCount > 0 || publicModified > 0)
                {
                    results.unsafeAppend("<tr>");
                    EmailTables.appendCells(results, s.getContainer().getPath(), ds.getLabel())
                        .unsafeAppend("<td>").append(EmailLinks.link(String.valueOf(rowCount), generateUrl(ds, filter)))
                        .unsafeAppend("</td><td>").append(EmailLinks.link(String.valueOf(publicModified), generateUrl(ds, filter3)))
                        .unsafeAppend("</td></tr>");
                    hasResults = true;
                }
            }
        }

        results.unsafeAppend("</table>");

        if (hasResults)
        {
            msg.append(results);
        }
        else
        {
            msg.unsafeAppend("No records were created yesterday<br>");
        }

        msg.unsafeAppend("<hr>");
    }

    private ActionURL generateUrl(Dataset ds, SimpleFilter filter)
    {
        ActionURL url = PageFlowUtil.urlProvider(QueryUrls.class).urlExecuteQuery(ds.getContainer(), "study", ds.getName());
        filter.applyToURL(url, "query");
        return url;
    }
}
