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
package org.labkey.ehr_billing.notification;

import org.apache.commons.lang3.time.DateUtils;
import org.junit.After;
import org.junit.Test;
import org.labkey.api.collections.CaseInsensitiveHashMap;
import org.labkey.api.data.Container;
import org.labkey.api.data.DbSchema;
import org.labkey.api.data.DbSchemaType;
import org.labkey.api.data.SimpleFilter;
import org.labkey.api.data.Table;
import org.labkey.api.data.TableInfo;
import org.labkey.api.ehr_billing.notification.BillingNotificationProvider;
import org.labkey.api.ehr_billing.notification.ChargeCategoryInfo;
import org.labkey.api.ehr_billing.notification.FieldDescriptor;
import org.labkey.api.module.Module;
import org.labkey.api.module.ModuleLoader;
import org.labkey.api.query.QueryDefinition;
import org.labkey.api.query.QueryService;
import org.labkey.api.query.QueryUrls;
import org.labkey.api.query.SchemaKey;
import org.labkey.api.query.UserSchema;
import org.labkey.api.security.User;
import org.labkey.api.security.permissions.AbstractContainerScopingTest;
import org.labkey.api.settings.AppProps;
import org.labkey.api.util.GUID;
import org.labkey.api.util.HtmlString;
import org.labkey.api.util.HtmlStringBuilder;
import org.labkey.api.util.PageFlowUtil;
import org.labkey.ehr_billing.EHR_BillingManager;
import org.labkey.ehr_billing.EHR_BillingModule;
import org.labkey.ehr_billing.EHR_BillingSchema;

import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

public class BillingNotificationTestCase extends AbstractContainerScopingTest
{
    private static final String DESCRIPTION = "<i>Description</i> & more.";
    private static final String CENTER = "<i>Center</i> & co";
    private static final String CATEGORY = "<i>Category</i> & 1";
    private static final String FLAGGED_LABEL = "<i>Flagged</i> & 1";
    private static final String BLANK_LABEL = "<i>Blank</i> & 1";
    private static final String INVESTIGATOR = "<i>Investigator</i> & 1";
    private static final String PROJECT = "<i>Project</i> & 1";
    private static final String ACCOUNT = "<i>Account</i> & 1";
    private static final String PROJECT_NUMBER = "<i>Number</i> & 1";
    private static final String ADDITIONAL = "<u>Additional &amp; trusted</u>";
    private static final String CATEGORY_QUERY = "billingNotificationTestCharges";
    private static final String EXTERNAL_URL = "https://www.example.com/charges?a=1&b=2";

    private static final Pattern HREF = Pattern.compile("href=(['\"])(.*?)\\1");

    private Container _container;

    private static Module getBillingModule()
    {
        return ModuleLoader.getInstance().getModule(EHR_BillingModule.NAME);
    }

    private static TableInfo getProjectTable()
    {
        return DbSchema.get("ehr", DbSchemaType.Module).getTable("project");
    }

    private String getRelativeURL()
    {
        return PageFlowUtil.urlProvider(QueryUrls.class).urlExecuteQuery(_container, EHR_BillingSchema.NAME, EHR_BillingSchema.TABLE_MISC_CHARGES)
            .addParameter("a", "1").getLocalURIString();
    }

    private class TestProvider implements BillingNotificationProvider
    {
        @Override
        public Module getModule()
        {
            return getBillingModule();
        }

        @Override
        public String getName()
        {
            return "Billing Notification Test";
        }

        @Override
        public String getCronString()
        {
            return "0 0 8 * * ?";
        }

        @Override
        public String getScheduleDescription()
        {
            return "every day at 8:00AM";
        }

        @Override
        public String getDescription()
        {
            return DESCRIPTION;
        }

        @Override
        public Map<String, String> getCategoriesToQuery()
        {
            return Map.of(CATEGORY, CATEGORY_QUERY);
        }

        @Override
        public Map<String, Container> getQueryCategoryContainerMapping(Container c)
        {
            return Map.of(CATEGORY, c);
        }

        @Override
        public List<FieldDescriptor> getFieldDescriptor()
        {
            return List.of(new FieldDescriptor("flagged", true, FLAGGED_LABEL, true), new FieldDescriptor("blank", false, BLANK_LABEL, false));
        }

        @Override
        public List<HtmlString> getAdditionalNotifications(User user)
        {
            return List.of(HtmlString.unsafe(ADDITIONAL));
        }

        @Override
        public String getCenterName()
        {
            return CENTER;
        }

        @Override
        public boolean isBillingSchemaEnabled(User u, Container c, String alertType, HtmlStringBuilder msg)
        {
            return true;
        }

        @Override
        public String getCenterSpecificBillingSchema()
        {
            return EHR_BillingSchema.NAME;
        }

        @Override
        public List<ChargeCategoryInfo> getAdditionalChargeCategoryInfo(User u, Container c, Date startDate, Date endDate)
        {
            return List.of(
                new ChargeCategoryInfo("<i>Relative</i> & 1", getRelativeURL(), 1, 1),
                new ChargeCategoryInfo("External", EXTERNAL_URL, 1, 1),
                new ChargeCategoryInfo("No Link", null, 1, 1));
        }
    }

    private Map<String, Object> insert(TableInfo table, Map<String, Object> values)
    {
        Map<String, Object> row = new CaseInsensitiveHashMap<>(values);
        row.put("container", _container.getId());
        return Table.insert(getAdmin(), table, row);
    }

    private void insertAlias(String alias, Map<String, Object> values)
    {
        Map<String, Object> row = new CaseInsensitiveHashMap<>(values);
        row.put("alias", alias);
        insert(EHR_BillingSchema.getInstance().getAliasesTable(), row);
    }

    private void insertProject(int project, String account)
    {
        Map<String, Object> row = new CaseInsensitiveHashMap<>();
        row.put("project", project);
        row.put("account", account);
        row.put("objectid", GUID.makeGUID());
        insert(getProjectTable(), row);
    }

    private void createData()
    {
        Module ehr = ModuleLoader.getInstance().getModule("EHR");
        _container = createContainer("Billing", ehr, getBillingModule());
        getBillingModule().getModuleProperties().get(EHR_BillingManager.EHR_BillingContainerPropName).saveValue(getAdmin(), _container, _container.getPath());
        ehr.getModuleProperties().get("EHRStudyContainer").saveValue(getAdmin(), _container, _container.getPath());

        EHR_BillingSchema billing = EHR_BillingSchema.getInstance();
        Date now = new Date();

        // Center modules supply this lookup
        UserSchema ehrSchema = QueryService.get().getUserSchema(getAdmin(), _container, "ehr");
        assertNotNull(ehrSchema);
        QueryDefinition project = QueryService.get().createQueryDefForTable(ehrSchema, "project");
        project.setMetadataXml("""
            <tables xmlns="http://labkey.org/data/xml"><table tableName="project" tableDbType="TABLE"><columns><column columnName="account">
            <fk><fkDbSchema>ehr_billing</fkDbSchema><fkTable>aliases</fkTable><fkColumnName>alias</fkColumnName></fk>
            </column></columns></table></tables>""");
        project.save(getAdmin(), _container);

        // One project per alert
        insertAlias("expired", Map.of("budgetEndDate", DateUtils.addDays(now, -10)));
        insertAlias("disabled", Map.of("isAcceptingCharges", false));
        insertAlias("expiring", Map.of("budgetEndDate", DateUtils.addDays(now, 10)));
        // Without a matching alias, this account would count as not accepting charges
        insertAlias("one,two", Map.of("isAcceptingCharges", true));
        insertProject(1, null);
        insertProject(2, "one,two");
        insertProject(3, "expired");
        insertProject(4, "disabled");
        insertProject(5, "expiring");

        // The unique constraint allows only null duplicates within a folder
        insertAlias(null, Map.of());
        insertAlias(null, Map.of());

        // Two active items with the same name; one has overlapping rates and the other has none
        Object category = insert(billing.getChargeableItemCategories(), Map.of("name", "Test")).get("rowid");
        Map<String, Object> item = Map.of("name", "Item", "active", true, "allowsCustomUnitCost", false, "chargeCategoryId", category);
        Object chargeId = insert(billing.getChargeableItems(), item).get("rowid");
        insert(billing.getChargeableItems(), item);
        for (int i = 0; i < 2; i++)
            insert(billing.getChargeRatesTable(), Map.of("chargeId", chargeId, "unitCost", 1, "startDate", DateUtils.addDays(now, -5), "endDate", DateUtils.addDays(now, 5)));

        insert(billing.getMiscCharges(), Map.of("objectid", GUID.makeGUID(), "date", now, "item", PROJECT, "investigator", INVESTIGATOR,
            "debitedAccount", ACCOUNT, "chargeType", PROJECT_NUMBER, "category", "flag", "quantity", 2, "unitCost", 3.5));

        QueryDefinition charges = QueryService.get().createQueryDef(getAdmin(), _container, SchemaKey.fromParts(EHR_BillingSchema.NAME), CATEGORY_QUERY);
        charges.setSql("""
            PARAMETERS (StartDate TIMESTAMP, EndDate TIMESTAMP, NumDays INTEGER)
            SELECT mc.item AS project, mc.investigator, mc.debitedAccount, mc.chargeType AS projectNumber, mc.quantity, mc.unitCost, mc.category AS flagged, mc.chargeGroup AS blank
            FROM ehr_billing.miscCharges mc
            WHERE mc.date >= StartDate AND mc.date <= EndDate AND NumDays > 0""");
        charges.save(getAdmin(), _container);
    }

    @After
    public void deleteProjects()
    {
        // EHR has no container listener to delete these
        if (_container != null)
            Table.delete(getProjectTable(), SimpleFilter.createContainerFilter(_container));
    }

    @Test
    public void testBody()
    {
        createData();
        HtmlString html = new BillingNotification(getBillingModule(), new TestProvider()).getHtmlBody(_container, getAdmin());
        assertNotNull(html);
        String body = html.toString();

        String center = PageFlowUtil.filter(CENTER);
        for (String expected : List.of(
            PageFlowUtil.filter(DESCRIPTION) + "  Notification was run on: ",
            "<b>Warning: There is 1 " + center + " project(s) with duplicate active accounts.</b><p>",
            "<b>Warning: There is 1 active " + center + " project(s) with account(s) that have an expired budget period.</b><p>",
            "<b>Warning: There is 1 active " + center + " project(s) with account(s) that are not accepting charges.</b><p>",
            "<b>Warning: There is 1 active " + center + " project(s) without an account.</b><p>",
            "Note: There is 1 active " + center + " project(s) with account(s) where the budget period will expire in the next 30 days.<p>",
            "<td>" + PageFlowUtil.filter(FLAGGED_LABEL) + "</td>",
            "<td>" + PageFlowUtil.filter(BLANK_LABEL) + "</td>",
            " duplicate account(s) found.",
            " charge rate record(s) with invalid or overlapping intervals.",
            " active chargeable item record(s) with duplicate name(s) or item code(s).",
            " active charge item(s) missing either a default rate or a default credit alias.",
            "<b>Charge Summary:</b><p>",
            ">" + PageFlowUtil.filter(CATEGORY) + "</a></td><td align='right'>2.00</td><td align='right'>$7.00</td></tr>",
            ">" + PageFlowUtil.filter("<i>Relative</i> & 1") + "</a></td>",
            "<td>" + PageFlowUtil.filter(INVESTIGATOR) + "</td>",
            ">" + PageFlowUtil.filter(PROJECT) + "</a></td>",
            ">" + PageFlowUtil.filter(ACCOUNT) + "</a></td>",
            "<td>" + PageFlowUtil.filter(PROJECT_NUMBER) + "</td>",
            "<td>" + PageFlowUtil.filter(CATEGORY) + "</td>",
            "<td style='background-color: yellow;'><a ",
            ADDITIONAL))
        {
            assertTrue("Expected " + expected + " in " + body, body.contains(expected));
        }

        assertFalse("Unencoded data in " + body, body.contains("<i>"));
        assertFalse("A category without a URL is not listed: " + body, body.contains("No Link"));
        assertFalse(body, body.contains("&amp;amp;") || body.contains("&amp;lt;"));
        for (String tag : List.of("b", "p", "hr", "u", "tr", "td", "/td", "/tr", "/table"))
            assertFalse("Encoded <" + tag + "> in " + body, body.contains("&lt;" + tag + "&gt;"));

        assertLinks(body);
    }

    private void assertLinks(String body)
    {
        String base = PageFlowUtil.filter(AppProps.getInstance().getBaseServerUrl());
        String external = PageFlowUtil.filter(EXTERNAL_URL);
        List<String> hrefs = HREF.matcher(body).results().map(m -> m.group(2)).toList();
        for (String href : hrefs)
            assertTrue("Relative link in an email: " + href, href.equals(external) || href.startsWith(base + "/"));

        assertTrue(hrefs.toString(), hrefs.contains(external));
        assertTrue(hrefs.toString(), hrefs.contains(base + PageFlowUtil.filter(getRelativeURL())));
        // Nine alerts, three listed categories, and the project, account, and two field links in the highlight table
        assertEquals(hrefs.toString(), 16, hrefs.size());
    }
}
