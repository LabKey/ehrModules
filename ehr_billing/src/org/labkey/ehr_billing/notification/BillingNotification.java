/*
 * Copyright (c) 2019-2026 LabKey Corporation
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
package org.labkey.ehr_billing.notification;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.time.DateUtils;
import org.jetbrains.annotations.Nullable;
import org.labkey.api.data.Aggregate;
import org.labkey.api.data.ColumnInfo;
import org.labkey.api.data.CompareType;
import org.labkey.api.data.Container;
import org.labkey.api.data.Results;
import org.labkey.api.data.ResultsImpl;
import org.labkey.api.data.SQLFragment;
import org.labkey.api.data.Selector;
import org.labkey.api.data.SimpleFilter;
import org.labkey.api.data.SqlSelector;
import org.labkey.api.data.TableInfo;
import org.labkey.api.data.TableSelector;
import org.labkey.api.ehr.EHRService;
import org.labkey.api.ehr_billing.notification.BillingNotificationProvider;
import org.labkey.api.ehr_billing.notification.ChargeCategoryInfo;
import org.labkey.api.ehr_billing.notification.FieldDescriptor;
import org.labkey.api.ldk.notification.AbstractNotification;
import org.labkey.api.ldk.notification.EmailLinks;
import org.labkey.api.ldk.notification.EmailTables;
import org.labkey.api.module.Module;
import org.labkey.api.query.FieldKey;
import org.labkey.api.query.QueryDefinition;
import org.labkey.api.query.QueryException;
import org.labkey.api.query.QueryService;
import org.labkey.api.query.UserSchema;
import org.labkey.api.security.User;
import org.labkey.api.settings.AppProps;
import org.labkey.api.util.Formats.SafeDecimalFormat;
import org.labkey.api.util.HtmlString;
import org.labkey.api.util.HtmlStringBuilder;
import org.labkey.api.util.LinkBuilder;
import org.labkey.api.util.PageFlowUtil;
import org.labkey.api.view.ActionURL;
import org.labkey.ehr_billing.EHR_BillingManager;
import org.labkey.ehr_billing.EHR_BillingSchema;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * This class creates a set of billing/finance notifications that uses queries created against ehr_billing tables.
 * Any EHR billing module to utilize this notification should implement BillingNotificationService. And Center specific notifications
 * can be added esp. by implementing BillingNotificationService.getAdditionalNotifications().
 *  Below queries against ehr_billing tables are expected:
 * - duplicateAliases.sql
 * - invalidChargeRateEntries.sql
 * - duplicateChargeableItems.sql
 * - chargesMissingRate.sql
 */
public class BillingNotification extends AbstractNotification
{
    private final BillingNotificationProvider _notificationProvider;
    protected static final SafeDecimalFormat _dollarFormat = new SafeDecimalFormat("$###,##0.00");
    protected static final SafeDecimalFormat _numItemsFormat = new SafeDecimalFormat("###,##0.00");
    private static final String _ehrBillingSchemaName = EHR_BillingSchema.NAME;

    public BillingNotification(Module module, BillingNotificationProvider provider)
    {
        super(module);
        _notificationProvider = provider;
    }

    @Override
    public String getName()
    {
        return _notificationProvider.getName();
    }

    @Override
    public String getCategory()
    {
        return "Billing";
    }

    @Override
    public String getEmailSubject(Container c)
    {
        return "Finance/Billing Alerts: " + getDateTimeFormat(c).format(new Date());
    }

    @Override
    public String getCronString()
    {
        return _notificationProvider.getCronString();
    }

    @Override
    public String getScheduleDescription()
    {
        return _notificationProvider.getScheduleDescription();
    }

    @Override
    public String getDescription()
    {
        return _notificationProvider.getDescription();
    }


    public String getCenterName()
    {
        return _notificationProvider.getCenterName();
    }

    @Override
    public HtmlString getHtmlBody(Container c, User u)
    {
        String centerName = getCenterName();
        Container billingContainer = EHR_BillingManager.get().getBillingContainer(c);
        Container ehrContainer = EHRService.get().getEHRStudyContainer(c);
        List<FieldDescriptor> fields = _notificationProvider.getFieldDescriptor();

        if (billingContainer == null)
        {
            log.error("Finance/Billing container is not defined, so the BillingNotification cannot run");
            return null;
        }

        HtmlStringBuilder msg = HtmlStringBuilder.of();

        Date now = new Date();
        msg.append(getDescription()).append("  Notification was run on: " + getDateFormat(c).format(now) + " at " + _timeFormat.format(now) + ".").unsafeAppend("<p>");

        Date lastInvoiceDate = getLastInvoiceDate(c, u);
        Map<String, String> categoryToQuery = _notificationProvider.getCategoriesToQuery();
        Map<String, Container> containerMap = _notificationProvider.getQueryCategoryContainerMapping(c);

        //if we have no previous value, set to an arbitrary value
        if (lastInvoiceDate == null)
            lastInvoiceDate = DateUtils.truncate(new Date(0), Calendar.DATE);

        Map<String, Map<String, Map<String, Map<String, Integer>>>> dataMap = new TreeMap<>();
        Map<String, ChargeCategoryInfo> categoryInfoMap = new TreeMap<>();

        Calendar startDate = Calendar.getInstance();
        startDate.setTime(lastInvoiceDate);
        startDate.add(Calendar.DATE, 1);

        Calendar endDate = Calendar.getInstance();
        endDate.setTime(new Date());
        endDate.add(Calendar.DATE, 1);

        getProjectSummaryPerCategory(u, startDate, endDate, categoryToQuery, containerMap, dataMap, categoryInfoMap, fields);
        List<ChargeCategoryInfo> additionalCategoryInfo = _notificationProvider.getAdditionalChargeCategoryInfo(u, billingContainer, startDate.getTime(), endDate.getTime());

        for (ChargeCategoryInfo category : additionalCategoryInfo)
        {
            categoryInfoMap.put(category.getCategoryLabel(), category);
        }

        simpleAlert(billingContainer, u , msg, _ehrBillingSchemaName, "duplicateAliases",
                " duplicate account(s) found.  This is a potentially serious problem that could result in improper" +
                        " or duplicate charge(s) and should be corrected ASAP.");

        //based on data gathered on Project Summary Per Category above, create charge summary report
        createChargeSummaryReport(msg, lastInvoiceDate, startDate, endDate, dataMap, categoryInfoMap, categoryToQuery, containerMap, c, fields);

        simpleAlert(billingContainer, u , msg,_ehrBillingSchemaName, "invalidChargeRateEntries",
                " charge rate record(s) with invalid or overlapping intervals.  This indicates a problem with how the records " +
                        "are setup in the system and may cause problems with the billing calculation.");

        getInvalidProjectAliases(ehrContainer, u, msg, centerName);
        getExpiredAliases(ehrContainer, u, msg, centerName);
        getAliasesDisabled(ehrContainer, u, msg, centerName);
        getProjectsWithoutAliases(ehrContainer, u, msg, centerName);
        projectAliasesExpiringSoon(ehrContainer, u, msg, centerName);

        simpleAlert(billingContainer, u , msg, _ehrBillingSchemaName, "duplicateChargeableItems",
                " active chargeable item record(s) with duplicate name(s) or item code(s).  This indicates a problem with " +
                        "how the records are setup in the system and may cause problems with the billing calculation.");

        chargesMissingRates(billingContainer, u, msg);
        addCenterSpecificNotifications(_notificationProvider.getAdditionalNotifications(u), msg);

        return msg.getHtmlString();
    }

    private void addCenterSpecificNotifications(List<HtmlString> additionalMessages, HtmlStringBuilder msg)
    {
        if (null != additionalMessages)
        {
            for (HtmlString notification : additionalMessages)
            {
                msg.append(notification);
            }
        }
    }

    private void getProjectSummaryPerCategory(User u, Calendar startDate, Calendar endDate, Map<String, String> categoryToQuery,
                                              Map<String, Container> containerMap, Map<String, Map<String, Map<String, Map<String, Integer>>>> dataMap,
                                              Map<String, ChargeCategoryInfo> categoryInfoMap, List<FieldDescriptor> fields)
    {
        if (null != categoryToQuery && null != containerMap)
        {
            for (String categoryName : categoryToQuery.keySet())
            {
                getProjectSummary(containerMap.get(categoryName), u, startDate, endDate, categoryName, categoryToQuery.get(categoryName), dataMap, categoryInfoMap, fields);
            }
        }
    }

    protected Date getLastInvoiceDate(Container c, User u)
    {
        Container billingContainer = EHR_BillingManager.get().getBillingContainer(c);
        if (billingContainer == null)
        {
            return null;
        }

        TableInfo ti = QueryService.get().getUserSchema(u, billingContainer, _ehrBillingSchemaName).getTable(EHR_BillingSchema.TABLE_INVOICE_RUNS);
        TableSelector ts = new TableSelector(ti);
        Map<String, List<Aggregate.Result>> aggs = ts.getAggregates(Collections.singletonList(new Aggregate(FieldKey.fromString("billingPeriodEnd"), Aggregate.BaseType.MAX)));
        for (List<Aggregate.Result> ag : aggs.values())
        {
            for (Aggregate.Result r : ag)
            {
                if (r.getValue() instanceof Date)
                {
                    return r.getValue() == null ? null : DateUtils.truncate((Date)r.getValue(), Calendar.DATE);
                }
            }
        }

        return null;
    }

    private String getSingularOrPluralBasedOnCount(long count)
    {
        if (count == 1)
            return "is";
        else
            return "are";
    }

    private void simpleAlert(Container c, User u, HtmlStringBuilder msg, String schemaName, String queryName, String message)
    {
        TableInfo ti = QueryService.get().getUserSchema(u, c, schemaName).getTable(queryName);
        TableSelector ts = new TableSelector(ti);
        long count = ts.getRowCount();
        if (count > 0)
        {
            msg.unsafeAppend("<b>").append("Warning: There " + getSingularOrPluralBasedOnCount(count) + " " + count + " " + message).unsafeAppend("</b><p>");
            appendViewLink(msg, getExecuteQueryUrl(c, schemaName, queryName, null));
        }
    }

    private void appendViewLink(HtmlStringBuilder msg, ActionURL url)
    {
        msg.append(EmailLinks.link("Click here to view them", url)).unsafeAppend("<hr>");
    }

    private void getInvalidProjectAliases(Container c, User u, HtmlStringBuilder msg, String centerName)
    {
        TableInfo ti = QueryService.get().getUserSchema(u, c, "ehr").getTable("project");
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("account"), ",", CompareType.CONTAINS);
        TableSelector ts = new TableSelector(ti, filter, null);
        long count = ts.getRowCount();
        if (count > 0)
        {
            msg.unsafeAppend("<b>").append("Warning: There " + getSingularOrPluralBasedOnCount(count) + " " + count + " ").append(centerName).unsafeAppend(" project(s) with duplicate active accounts.</b><p>");
            appendViewLink(msg, getAliasInfoUrl(c, filter));
        }
    }

    private void getProjectSummary(Container c, User u, final Calendar start, Calendar endDate, final String categoryName,
                                   String queryName, final Map<String, Map<String, Map<String, Map<String, Integer>>>> dataMap,
                                   final Map<String, ChargeCategoryInfo> categoryInfoMap, List<FieldDescriptor> fields)
    {
        UserSchema us = QueryService.get().getUserSchema(u, c, _notificationProvider.getCenterSpecificBillingSchema());
        QueryDefinition qd = us.getQueryDefForTable(queryName);
        List<QueryException> errors = new ArrayList<>();
        TableInfo ti = qd.getTable(us, errors, true);

        Map<String, Object> params = new HashMap<>();
        long numDays = ((DateUtils.truncate(new Date(), Calendar.DATE).getTime() - start.getTimeInMillis()) / DateUtils.MILLIS_PER_DAY) + 1;
        params.put("StartDate", start.getTime());
        params.put("EndDate", endDate.getTime());
        params.put("NumDays", (int) numDays);

        Set<FieldKey> fieldKeys = new HashSet<>();
        for (ColumnInfo col : ti.getColumns())
        {
            fieldKeys.add(col.getFieldKey());
        }

        for (FieldDescriptor fd : fields)
        {
            fieldKeys.add(fd.getFieldKey());
        }

        final Map<FieldKey, ColumnInfo> cols = QueryService.get().getColumns(ti, fieldKeys);
        TableSelector ts = new TableSelector(ti, cols.values(), null, null);
        ts.setNamedParameters(params);
        ChargeCategoryInfo categoryInfo = new ChargeCategoryInfo();
        categoryInfo.setCategoryLabel(categoryName);
        final double[] totalQuantity = {0.0}; // 1 element final array since 'final' is required in the below exec method
        final double[] totalCost = {0.0};// 1 element final array since 'final' is required in the below exec method

        ts.forEach(new Selector.ForEachBlock<>()
        {
            @Override
            public void exec(ResultSet object) throws SQLException
            {
                Results rs = new ResultsImpl(object, cols);

                Double unitCost = rs.getDouble(FieldKey.fromString("unitCost"));
                double quantity = rs.getDouble(FieldKey.fromString("quantity"));
                totalQuantity[0] += quantity;
                totalCost[0] += (unitCost * quantity);

                String projectDisplay = rs.getString(FieldKey.fromString("project"));
                if (projectDisplay == null)
                {
                    projectDisplay = "None";
                }

                String financialAnalyst = rs.getString(FieldKey.fromString("investigator"));
                if (financialAnalyst == null)
                {
                    financialAnalyst = "Not Assigned";
                }

                String account = rs.getString(FieldKey.fromString("debitedAccount"));
                account = StringUtils.trimToNull(account);
                if (account == null)
                {
                    account = "Unknown";
                }

                String projectNumber = rs.getString(FieldKey.fromString("projectNumber"));//Institution generated/given "project" number associated with ehr_billing.alias, and is not necessarily same as ehr.project.project.
                if (projectNumber == null)
                {
                    projectNumber = "None";
                }

                String key = StringUtils.join(new String[]{financialAnalyst, projectDisplay, account, projectNumber}, "<>");

                for (FieldDescriptor fd : fields)
                {
                    if (!rs.hasColumn(fd.getFieldKey()))
                    {
                        continue;
                    }

                    if (fd.shouldFlag(rs))
                    {
                        Map<String, Map<String, Map<String, Integer>>> valuesForFA = dataMap.get(financialAnalyst);
                        if (valuesForFA == null)
                            valuesForFA = new TreeMap<>();

                        Map<String, Map<String, Integer>> valuesForKey = valuesForFA.get(key);
                        if (valuesForKey == null)
                            valuesForKey = new TreeMap<>();

                        Map<String, Integer> values = valuesForKey.get(categoryName);
                        if (values == null)
                            values = new HashMap<>();


                        Integer count = values.getOrDefault(fd.getFieldName(), 0);
                        count++;
                        values.put(fd.getFieldName(), count);

                        valuesForKey.put(categoryName, values);
                        valuesForFA.put(key, valuesForKey);
                        dataMap.put(financialAnalyst, valuesForFA);
                    }
                }
            }
        });
        categoryInfo.setTotalQuantity(totalQuantity[0]);
        categoryInfo.setTotalCost(totalCost[0]);
        categoryInfoMap.put(categoryName, categoryInfo);
    }

    protected void createChargeSummaryReport(final HtmlStringBuilder msg, Date lastInvoiceEnd, Calendar start, Calendar endDate,
                                             final Map<String, Map<String, Map<String, Map<String, Integer>>>> dataMap,
                                             final Map<String, ChargeCategoryInfo> categoryInfoMap, Map<String, String> categoryToQuery,
                                             Map<String, Container> containerMap, Container c, List<FieldDescriptor> fields)
    {

        msg.unsafeAppend("<b>Charge Summary:</b><p>");
        msg.append("The table below summarizes projected charges since the last invoice date of " + getDateFormat(c).format(lastInvoiceEnd));

        msg.unsafeAppend("<table border=1 style='border-collapse: collapse;'><tr style='font-weight: bold;'><td align='center'>Category</td><td align='center'># Items</td><td align='center'>Amount</td>");
        for (String category : categoryInfoMap.keySet())
        {
            ChargeCategoryInfo categoryInfo = categoryInfoMap.get(category);
            Container container = containerMap.get(category);
            String url;
            if (categoryToQuery.containsKey(category))
                url = EmailLinks.absolute(getChargesUrl(container, categoryToQuery.get(category), c, start, endDate));
            else
                url = getAbsoluteUrl(categoryInfo.getCategoryURL());

            if (null != url)
            {
                msg.unsafeAppend("<tr><td>").append(LinkBuilder.simpleLink(category, url))
                    .unsafeAppend("</td><td align='right'>").append(_numItemsFormat.format(categoryInfo.getTotalQuantity()))
                    .unsafeAppend("</td><td align='right'>").append(_dollarFormat.format(categoryInfo.getTotalCost()))
                    .unsafeAppend("</td></tr>");
            }
        }
        msg.unsafeAppend("</table><br><br>");

        msg.unsafeAppend("The tables below highlight any suspicious or abnormal items, grouped by project.  These will not necessarily be problems, but may warrant investigation.<br><br>");

        for (String financialAnalyst : dataMap.keySet())
        {
            //first build header row.  we want to keep fields in the same order as _fields for consistency between tables
            Set<FieldDescriptor> foundCols = new LinkedHashSet<>();
            outerloop:
            for (FieldDescriptor fd : fields)
            {
                for (String key : dataMap.get(financialAnalyst).keySet())
                {
                    Map<String, Map<String, Integer>> projectDataByCategory = dataMap.get(financialAnalyst).get(key);
                    for (String category : projectDataByCategory.keySet())
                    {
                        if (projectDataByCategory.get(category).containsKey(fd.getFieldName()))
                        {
                            foundCols.add(fd);
                            continue outerloop;
                        }
                    }
                }
            }

            msg.unsafeAppend("<table border=1 style='border-collapse: collapse;'><tr style='font-weight: bold;'><td>Financial Analyst</td><td>Project</td><td>Account</td><td>Institution Project Number</td><td>Category</td>");
            for (FieldDescriptor fd : foundCols)
            {
                EmailTables.appendCells(msg, fd.getLabel());
            }
            msg.unsafeAppend("</tr>");

            //then append the rows
            for (String key : dataMap.get(financialAnalyst).keySet())
            {
                String[] tokens = key.split("<>");
                Map<String, Map<String, Integer>> dataByCategory = dataMap.get(financialAnalyst).get(key);
                for (String category : dataByCategory.keySet())
                {
                    Map<String, Integer> totals = dataByCategory.get(category);

                    ActionURL projUrl = getChargesUrl(containerMap.get(category), categoryToQuery.get(category), c, start, endDate);
                    if ("None".equals(tokens[1]))
                        projUrl.addParameter("query.project~isblank", "");
                    else
                        projUrl.addParameter("query.project~eq", tokens[1]);
                    msg.unsafeAppend("<tr>");
                    EmailTables.appendCells(msg, financialAnalyst);    //the FA
                    msg.unsafeAppend("<td>").append(EmailLinks.link(tokens[1], projUrl)).unsafeAppend("</td>");

                    ActionURL accountUrl = null;
                    Container financeContainer = EHR_BillingManager.get().getBillingContainer(containerMap.get(category));
                    if (financeContainer != null && !"Unknown".equals((tokens[2])))
                    {
                        accountUrl = getExecuteQueryUrl(financeContainer, _ehrBillingSchemaName, "aliases", null).addParameter("query.alias~eq", tokens[2]);
                    }

                    if (accountUrl != null)
                    {
                        msg.unsafeAppend("<td>").append(EmailLinks.link(tokens[2], accountUrl)).unsafeAppend("</td>");
                    }
                    else
                    {
                        EmailTables.appendCells(msg, tokens[2]);
                    }

                    EmailTables.appendCells(msg, tokens[3], category);

                    for (FieldDescriptor fd : foundCols)
                    {
                        if (totals.containsKey(fd.getFieldName()))
                        {
                            // getFilter() returns a query string fragment
                            ActionURL url = projUrl.clone().addParameters(PageFlowUtil.fromQueryString(fd.getFilter()));
                            if (fd.isShouldHighlight())
                                msg.unsafeAppend("<td style='background-color: yellow;'>");
                            else
                                msg.unsafeAppend("<td>");
                            msg.append(EmailLinks.link(String.valueOf(totals.get(fd.getFieldName())), url)).unsafeAppend("</td>");
                        }
                        else
                        {
                            msg.unsafeAppend("<td></td>");
                        }
                    }

                    msg.unsafeAppend("</tr>");
                }
            }

            msg.unsafeAppend("</table><br><br>");
        }

        msg.unsafeAppend("<hr><p>");
    }

    private void chargesMissingRates(Container c, User u, HtmlStringBuilder msg)
    {
        Map<String, Object> params = Collections.singletonMap("date", new Date());
        TableInfo ti = QueryService.get().getUserSchema(u, c, _ehrBillingSchemaName).getTable("chargesMissingRate");
        if (params != null)
        {
            SQLFragment sql = ti.getFromSQL("t");
            QueryService.get().bindNamedParameters(sql, params);
            sql = new SQLFragment("SELECT * FROM ").append(sql);
            QueryService.get().bindNamedParameters(sql, params);

            SqlSelector ss = new SqlSelector(ti.getSchema(), sql);
            long count = ss.getRowCount();

            if (count > 0)
            {
                msg.unsafeAppend("<b>").append("Warning: There " + getSingularOrPluralBasedOnCount(count) + " " + count + " active charge item(s) " +
                        "missing either a default rate or a default credit alias.  This may cause problems with the billing calculation.").unsafeAppend("</b><p>");
                appendViewLink(msg, getExecuteQueryUrl(c, _ehrBillingSchemaName, "chargesMissingRate", null)
                    .addParameter("query.param.Date", getDateFormat(c).format(new Date())));
            }
        }
    }

    private void projectAliasesExpiringSoon(Container ehrContainer, User u, HtmlStringBuilder msg, String centerName)
    {
        TableInfo ti = QueryService.get().getUserSchema(u, ehrContainer, "ehr").getTable("project");
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("enddateCoalesced"), "-0d", CompareType.DATE_GTE);
        filter.addCondition(FieldKey.fromString("account/budgetEndDate"), null, CompareType.NONBLANK);
        filter.addCondition(FieldKey.fromString("account/budgetEndDate"), "-0d", CompareType.DATE_GTE);
        filter.addCondition(FieldKey.fromString("account/budgetEndDate"), "+30d", CompareType.DATE_LTE);

        TableSelector ts = new TableSelector(ti, filter, null);
        long count = ts.getRowCount();
        if (count > 0)
        {
            msg.append("Note: There " + getSingularOrPluralBasedOnCount(count) + " " + count + " active ").append(centerName)
                .unsafeAppend(" project(s) with account(s) where the budget period will expire in the next 30 days.<p>");
            appendViewLink(msg, getAliasInfoUrl(ehrContainer, filter));
        }
    }

    private void getAliasesDisabled(Container c, User u, HtmlStringBuilder msg, String centerName)
    {
        TableInfo ti = QueryService.get().getUserSchema(u, c, "ehr").getTable("project");
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("enddateCoalesced"), "-0d", CompareType.DATE_GTE);
        filter.addCondition(FieldKey.fromString("account/isAcceptingCharges"), true, CompareType.NEQ_OR_NULL);
        filter.addCondition(FieldKey.fromString("account"), null, CompareType.NONBLANK);
        TableSelector ts = new TableSelector(ti, filter, null);
        long count = ts.getRowCount();
        if (count > 0)
        {
            msg.unsafeAppend("<b>").append("Warning: There " + getSingularOrPluralBasedOnCount(count) + " " + count + " active ").append(centerName)
                .unsafeAppend(" project(s) with account(s) that are not accepting charges.</b><p>");
            appendViewLink(msg, getAliasInfoUrl(c, filter));
        }
    }

    private void getExpiredAliases(Container c, User u, HtmlStringBuilder msg, String centerName)
    {
        TableInfo ti = QueryService.get().getUserSchema(u, c, "ehr").getTable("project");
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("enddateCoalesced"), "-0d", CompareType.DATE_GTE);
        filter.addCondition(FieldKey.fromString("account/budgetEndDate"), null, CompareType.NONBLANK);
        filter.addCondition(FieldKey.fromString("account/budgetEndDate"), "-0d", CompareType.DATE_LT);
        filter.addCondition(FieldKey.fromString("account"), null, CompareType.NONBLANK);
        TableSelector ts = new TableSelector(ti, filter, null);
        long count = ts.getRowCount();
        if (count > 0)
        {
            msg.unsafeAppend("<b>").append("Warning: There " + getSingularOrPluralBasedOnCount(count) + " " + count + " active ").append(centerName)
                .unsafeAppend(" project(s) with account(s) that have an expired budget period.</b><p>");
            appendViewLink(msg, getAliasInfoUrl(c, filter));
        }
    }

    private void getProjectsWithoutAliases(Container c, User u, HtmlStringBuilder msg, String centerName)
    {
        TableInfo ti = QueryService.get().getUserSchema(u, c, "ehr").getTable("project");
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("enddateCoalesced"), "-0d", CompareType.DATE_GTE);
        filter.addCondition(FieldKey.fromString("account"), null, CompareType.ISBLANK);
        TableSelector ts = new TableSelector(ti, filter, null);
        long count = ts.getRowCount();
        if (count > 0)
        {
            msg.unsafeAppend("<b>").append("Warning: There " + getSingularOrPluralBasedOnCount(count) + " " + count + " active ").append(centerName)
                .unsafeAppend(" project(s) without an account.</b><p>");
            appendViewLink(msg, getAliasInfoUrl(c, filter));
        }
    }

    private ActionURL getAliasInfoUrl(Container c, SimpleFilter filter)
    {
        return getExecuteQueryUrl(c, "ehr", "project", null, filter).addParameter("viewName", "Alias Info");
    }

    /** @param c Container whose date format is used for the query's parameters */
    private ActionURL getChargesUrl(Container queryContainer, String queryName, Container c, Calendar start, Calendar end)
    {
        return getExecuteQueryUrl(queryContainer, _notificationProvider.getCenterSpecificBillingSchema(), queryName, null)
            .addParameter("query.param.StartDate", getDateFormat(c).format(start.getTime()))
            .addParameter("query.param.EndDate", getDateFormat(c).format(end.getTime()));
    }

    private static @Nullable String getAbsoluteUrl(@Nullable String url)
    {
        return url != null && url.startsWith("/") && !url.startsWith("//") ? AppProps.getInstance().getBaseServerUrl() + url : url;
    }
}
