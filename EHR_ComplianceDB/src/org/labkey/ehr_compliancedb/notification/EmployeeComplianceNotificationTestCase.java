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
package org.labkey.ehr_compliancedb.notification;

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
import org.labkey.api.module.Module;
import org.labkey.api.module.ModuleLoader;
import org.labkey.api.query.QueryService;
import org.labkey.api.security.permissions.AbstractContainerScopingTest;
import org.labkey.api.util.GUID;
import org.labkey.api.util.HtmlString;
import org.labkey.api.util.PageFlowUtil;
import org.labkey.ehr_compliancedb.EHR_ComplianceDBModule;

import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Map;

public class EmployeeComplianceNotificationTestCase extends AbstractContainerScopingTest
{
    private static final List<String> COLUMNS = List.of("employeeid", "firstName", "lastName", "category", "unit", "supervisor", "location");

    private Container _container;

    private static Module getModule()
    {
        return ModuleLoader.getInstance().getModule(EHR_ComplianceDBModule.NAME);
    }

    private static TableInfo getEmployeesTable()
    {
        return DbSchema.get(EHR_ComplianceDBModule.SCHEMA_NAME, DbSchemaType.Module).getTable("employees");
    }

    private String getBody(Container c)
    {
        HtmlString body = new EmployeeComplianceNotification(getModule()).getHtmlBody(c, getAdmin());
        assertNotNull(body);
        return body.toString();
    }

    private void insertEmployee(Map<String, Object> values)
    {
        Map<String, Object> row = new CaseInsensitiveHashMap<>(values);
        row.put("container", _container.getId());
        // The report covers today up to the moment it runs, which can fall before a row inserted just ahead of it
        row.put("created", DateUtils.truncate(new Date(), Calendar.DATE));
        Table.insert(getAdmin(), getEmployeesTable(), row);
    }

    @After
    public void deleteEmployees()
    {
        // The module has no container listener to delete these
        if (_container != null)
            Table.delete(getEmployeesTable(), SimpleFilter.createContainerFilter(_container));
    }

    @Test
    public void testEmployeeRows()
    {
        _container = createContainer("Employees", getModule());
        String body = getBody(_container);
        assertTrue(body, body.contains("There are no individuals added into  PRIMe Training database for today."));

        // employeeid is unique across the server
        String id = GUID.makeGUID();
        Map<String, Object> markup = new CaseInsensitiveHashMap<>();
        StringBuilder expectedRow = new StringBuilder("<tr>");
        for (String column : COLUMNS)
        {
            String value = "<i>" + column + "</i> & \"" + ("employeeid".equals(column) ? id : "x") + "\"";
            markup.put(column, value);
            expectedRow.append("<td>").append(PageFlowUtil.filter(value)).append("</td>");
        }
        insertEmployee(markup);
        insertEmployee(Map.of("employeeid", id, "lastName", "Zed"));

        body = getBody(_container);
        for (String column : COLUMNS)
        {
            assertFalse(column + " is not encoded in " + body, body.contains("<i>" + column + "</i>"));
            assertTrue(column + " is missing from " + body, body.contains("<td>" + PageFlowUtil.filter(markup.get(column)) + "</td>"));
        }
        assertTrue(body, body.contains(expectedRow + "</tr>"));
        assertTrue("Null values should be blank cells in " + body, body.contains("<tr><td>" + id + "</td><td></td><td>Zed</td><td></td><td></td><td></td><td></td></tr>"));

        assertTrue(body, body.contains("The following individuals have been added to the PRIMe Training database.<p>"));
        assertTrue(body, body.contains("<td>Employee ID</td><td>First Name</td><td>Last Name</td><td>Category</td><td>Unit</td><td>Supervisor</td><td>Location</td></tr>"));
        assertFalse(body, body.contains("&amp;amp;") || body.contains("&amp;lt;"));
        for (String tag : List.of("p", "tr", "td", "/td", "/tr", "/table"))
            assertFalse("Encoded <" + tag + "> in " + body, body.contains("&lt;" + tag + "&gt;"));
    }

    @Test
    public void testSchemaNotEnabled()
    {
        Container parent = createContainer("Disabled");
        Container child = createChildContainer(parent, "Cats & Dogs");
        assertNull(QueryService.get().getUserSchema(getAdmin(), child, EHR_ComplianceDBModule.SCHEMA_NAME));

        String body = getBody(child);
        String expected = " schema in folder " + parent.getPath() + "/Cats &amp; Dogs - is the module enabled?";
        assertTrue("Expected " + expected + " in " + body, body.contains(expected));
    }
}
