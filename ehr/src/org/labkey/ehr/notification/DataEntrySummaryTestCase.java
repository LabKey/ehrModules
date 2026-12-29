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
package org.labkey.ehr.notification;

import org.apache.commons.lang3.time.DateUtils;
import org.junit.After;
import org.junit.Test;
import org.labkey.api.collections.CaseInsensitiveHashMap;
import org.labkey.api.data.Container;
import org.labkey.api.data.SQLFragment;
import org.labkey.api.data.SimpleFilter;
import org.labkey.api.data.SqlExecutor;
import org.labkey.api.data.Table;
import org.labkey.api.data.TableInfo;
import org.labkey.api.ehr.EHRService;
import org.labkey.api.ehr.dataentry.AbstractDataEntryForm;
import org.labkey.api.exp.api.StorageProvisioner;
import org.labkey.api.module.Module;
import org.labkey.api.module.ModuleLoader;
import org.labkey.api.query.QueryUpdateServiceTestUtil;
import org.labkey.api.query.SchemaKey;
import org.labkey.api.study.Dataset;
import org.labkey.api.study.StudyService;
import org.labkey.api.test.TestTimeout;
import org.labkey.api.util.GUID;
import org.labkey.api.util.HtmlString;
import org.labkey.api.util.PageFlowUtil;
import org.labkey.ehr.EHRManager;
import org.labkey.ehr.EHRModule;
import org.labkey.ehr.EHRSchema;

import java.util.Date;
import java.util.List;
import java.util.Map;

// The summary covers every EHR study on the server
@TestTimeout(300)
public class DataEntrySummaryTestCase extends AbstractEHRStudyTestCase
{
    private static final String FORM_NAME = "DataEntrySummaryTestCase";
    private static final String FORM_LABEL = "<i>Registered</i> & Form";
    private static final String UNREGISTERED_FORM = "<i>Unregistered</i> & Form";

    // Forms can't be unregistered, so this one is available only in the test's own folder
    private static volatile Container _formContainer;

    static
    {
        EHRService.get().registerFormType(ctx -> new AbstractDataEntryForm(ctx, getEHRModule(), FORM_NAME, FORM_LABEL, "Test", List.of())
        {
            @Override
            public boolean isAvailable()
            {
                return ctx.getContainer().equals(_formContainer);
            }
        });
    }

    private static Module getEHRModule()
    {
        return ModuleLoader.getInstance().getModule(EHRModule.class);
    }

    private static TableInfo getTable(String name)
    {
        return EHRSchema.getInstance().getSchema().getTable(name);
    }

    private void insertRow(String table, String pk, String formType, Date created)
    {
        Map<String, Object> row = new CaseInsensitiveHashMap<>();
        row.put(pk, GUID.makeGUID());
        row.put("title", formType);
        row.put("formType", formType);
        row.put("created", created);
        row.put("container", _formContainer.getId());
        if (EHRSchema.TABLE_TASKS.equals(table))
            row.put("category", "task");
        Table.insert(getAdmin(), getTable(table), row);
    }

    @After
    public void deleteRows()
    {
        if (_formContainer == null)
            return;

        try
        {
            // EHR has no container listener to delete these
            SimpleFilter filter = SimpleFilter.createContainerFilter(_formContainer);
            Table.delete(getTable(EHRSchema.TABLE_TASKS), filter);
            Table.delete(getTable(EHRSchema.TABLE_REQUESTS), filter);
        }
        finally
        {
            _formContainer = null;
        }
    }

    @Test
    public void testSummary() throws Exception
    {
        Container parent = createContainer("Data Entry");
        Container child = createChildContainer(parent, "Cats & Dogs", ModuleLoader.getInstance().getModule(StudyService.get().getStudyModuleClass()));
        _formContainer = child;
        String encodedPath = parent.getPath() + "/Cats &amp; Dogs";
        Date yesterday = DateUtils.addDays(new Date(), -1);

        createEHRStudy(child, EHRManager.EHRStudyLabel);
        Dataset dataset = StudyService.get().createDataset(child, getAdmin(), "Obs & Exams", null, false);
        TableInfo datasetTable = QueryUpdateServiceTestUtil.getTable(getAdmin(), child, SchemaKey.fromParts("study"), dataset.getName());
        QueryUpdateServiceTestUtil.insert(datasetTable, getAdmin(), child, List.of(Map.of("Id", "A1", "date", yesterday)));
        TableInfo storage = StorageProvisioner.createTableInfo(dataset.getDomain());
        assertEquals(1, new SqlExecutor(storage.getSchema()).execute(SQLFragment.unsafe("UPDATE ").append(storage).unsafeAppend(" SET created = ?", yesterday)));

        // Last, so EHR's triggers don't run on the dataset insert
        activateModules(child, getEHRModule());

        for (String formType : List.of(UNREGISTERED_FORM, UNREGISTERED_FORM, FORM_NAME))
        {
            insertRow(EHRSchema.TABLE_TASKS, "taskid", formType, yesterday);
            insertRow(EHRSchema.TABLE_REQUESTS, "requestid", formType, yesterday);
        }

        HtmlString html = new DataEntrySummary().getHtmlBody(parent, getAdmin());
        assertNotNull(html);
        String body = html.toString();

        String unregistered = PageFlowUtil.filter(UNREGISTERED_FORM) + "*";
        String registered = PageFlowUtil.filter(FORM_LABEL);
        for (String expected : List.of(
            "<b>EHR Data Entry Summary:</b><p>",
            "Tasks created yesterday:<br>",
            "<td>Folder</td><td>Form Type</td><td>Total</td></tr>",
            "<tr><td>" + encodedPath + "</td><td>" + unregistered + "</td><td>2</td></tr>",
            "<tr><td>" + encodedPath + "</td><td>" + registered + "</td><td>1</td></tr>",
            "Requests created yesterday:<br>",
            "<tr><td>" + unregistered + "</td><td>2</td></tr>",
            "<tr><td>" + registered + "</td><td>1</td></tr>",
            "Records created yesterday:<br>",
            "<tr><td>" + encodedPath + "</td><td>Obs &amp; Exams</td><td><a "))
        {
            assertTrue("Expected " + expected + " in " + body, body.contains(expected));
        }

        // Other studies' values are out of the test's control, so check only its own
        for (String value : List.of(UNREGISTERED_FORM, FORM_LABEL, child.getPath(), dataset.getLabel()))
        {
            assertFalse(value + " is not encoded in " + body, body.contains(value));
            assertFalse(value + " is encoded twice in " + body, body.contains(PageFlowUtil.filter(PageFlowUtil.filter(value))));
        }
        for (String tag : List.of("b", "p", "br", "tr", "td", "/td", "/tr", "/table"))
            assertFalse("Encoded <" + tag + "> in " + body, body.contains("&lt;" + tag + "&gt;"));
    }
}
