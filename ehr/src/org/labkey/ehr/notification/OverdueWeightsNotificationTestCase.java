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
import org.labkey.api.data.Container;
import org.labkey.api.data.SimpleFilter;
import org.labkey.api.data.Table;
import org.labkey.api.data.TableInfo;
import org.labkey.api.exp.PropertyType;
import org.labkey.api.exp.property.Domain;
import org.labkey.api.exp.property.DomainProperty;
import org.labkey.api.module.Module;
import org.labkey.api.module.ModuleLoader;
import org.labkey.api.qc.DataState;
import org.labkey.api.qc.DataStateManager;
import org.labkey.api.query.CustomView;
import org.labkey.api.query.FieldKey;
import org.labkey.api.query.QueryDefinition;
import org.labkey.api.query.QueryService;
import org.labkey.api.query.QueryUpdateServiceTestUtil;
import org.labkey.api.query.SchemaKey;
import org.labkey.api.query.UserSchema;
import org.labkey.api.settings.AppProps;
import org.labkey.api.study.Dataset;
import org.labkey.api.study.StudyService;
import org.labkey.api.test.TestTimeout;
import org.labkey.api.util.HtmlString;
import org.labkey.api.util.PageFlowUtil;
import org.labkey.ehr.EHRManager;
import org.labkey.ehr.EHRModule;
import org.labkey.ehr.EHRSchema;
import org.labkey.ehr.table.DefaultEHRCustomizer;

import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

@TestTimeout(300)
public class OverdueWeightsNotificationTestCase extends AbstractEHRStudyTestCase
{
    private static final SchemaKey STUDY = SchemaKey.fromParts("study");

    private static final String NO_WEIGHT_ID = "<i>N1</i> & co";
    private static final String OVERDUE_ID = "<i>W1</i> & co";
    private static final String NO_AREA_ID = "W2";
    private static final String AREA = "<i>Area</i> & 1";
    private static final String ROOM = "<i>Room</i> & 1";
    private static final String CAGE = "<i>Cage</i> & 1";

    private Container _container;
    private long _qcState;

    private static TableInfo getRoomsTable()
    {
        return EHRSchema.getInstance().getEHRLookupsSchema().getTable("rooms");
    }

    private UserSchema getStudySchema()
    {
        UserSchema schema = QueryService.get().getUserSchema(getAdmin(), _container, STUDY);
        assertNotNull(schema);
        return schema;
    }

    private void createDataset(String name, boolean demographic, Map<String, PropertyType> fields) throws Exception
    {
        int id = StudyService.get().createDataset(_container, getAdmin(), name, null, demographic).getDatasetId();
        Dataset dataset = StudyService.get().getDataset(_container, id);
        Domain domain = dataset.getDomain(true);
        assertNotNull(domain);
        fields.forEach((field, type) -> {
            DomainProperty property = domain.addProperty();
            property.setName(field);
            property.setPropertyURI(domain.getTypeURI() + "#" + field);
            property.setRangeURI(type.getTypeUri());
        });
        domain.save(getAdmin());
    }

    private void insertRow(String dataset, String id, Date date, Map<String, Object> values) throws Exception
    {
        Map<String, Object> row = new HashMap<>(values);
        row.put("Id", id);
        row.put("date", date);
        row.put("QCState", _qcState);
        TableInfo table = QueryUpdateServiceTestUtil.getTable(getAdmin(), _container, STUDY, dataset);
        QueryUpdateServiceTestUtil.insert(table, getAdmin(), _container, List.of(row));
    }

    /** EHR studies apply this customizer to every dataset. It adds the lookups and sort columns that EHR's queries use. */
    private void applyEHRCustomizer(String dataset)
    {
        QueryDefinition def = QueryService.get().createQueryDefForTable(getStudySchema(), dataset);
        def.setMetadataXml("<tables xmlns=\"http://labkey.org/data/xml\"><table tableName=\"" + dataset + "\" tableDbType=\"TABLE\">" +
            "<javaCustomizer class=\"" + DefaultEHRCustomizer.class.getName() + "\"/></table></tables>");
        def.save(getAdmin(), _container);
    }

    private void createStudy() throws Exception
    {
        _container = createContainer("Weights", ModuleLoader.getInstance().getModule(StudyService.get().getStudyModuleClass()));

        createEHRStudy(_container, "Overdue Weights");

        // EHR's queries see only public data
        DataState state = new DataState();
        state.setLabel("Completed");
        state.setPublicData(true);
        state.setContainer(_container);
        _qcState = DataStateManager.getInstance().insertState(getAdmin(), state).getRowId();

        createDataset("Demographics", true, Map.of("calculated_status", PropertyType.STRING, "species", PropertyType.STRING, "birth", PropertyType.DATE_TIME, "death", PropertyType.DATE_TIME));
        createDataset("weight", false, Map.of("weight", PropertyType.DOUBLE));
        createDataset("housing", false, Map.of("room", PropertyType.STRING, "cage", PropertyType.STRING, "reason", PropertyType.STRING, "remark", PropertyType.STRING, "enddate", PropertyType.DATE_TIME));
        createDataset("Departure", false, Map.of("destination", PropertyType.STRING));

        Date now = new Date();
        Date birth = DateUtils.addDays(DateUtils.addYears(now, -5), -5);
        // The extra hours keep the count at 100 days across a clock change
        Date weighed = DateUtils.addHours(DateUtils.addDays(now, -100), -2);
        for (String id : List.of(NO_WEIGHT_ID, OVERDUE_ID, NO_AREA_ID))
            insertRow("Demographics", id, birth, Map.of("calculated_status", "Alive", "species", "Rhesus", "birth", birth));
        for (String id : List.of(OVERDUE_ID, NO_AREA_ID))
            insertRow("weight", id, weighed, Map.of("weight", 5.5));
        insertRow("housing", OVERDUE_ID, birth, Map.of("room", ROOM, "cage", CAGE));
        insertRow("housing", NO_AREA_ID, birth, Map.of("room", "Unlisted", "cage", "2"));

        // Last, so EHR's triggers don't run on the inserts above
        Module ehr = ModuleLoader.getInstance().getModule(EHRModule.class);
        activateModules(_container, ehr);
        ehr.getModuleProperties().get(EHRManager.EHRStudyContainerPropName).saveValue(getAdmin(), _container, _container.getPath());
        Table.insert(getAdmin(), getRoomsTable(), new HashMap<>(Map.of("room", ROOM, "area", AREA, "container", _container.getId())));
        applyEHRCustomizer("Demographics");
        applyEHRCustomizer("housing");

        // Center modules supply this view
        CustomView view = getStudySchema().getQueryDefForTable("Demographics").createSharedCustomView("Weight Detail");
        view.setColumns(Stream.of("Id", "Id/curLocation/Area", "Id/curLocation/Room", "Id/curLocation/Cage", "Id/MostRecentWeight/DaysSinceWeight").map(FieldKey::fromString).toList());
        view.save(getAdmin(), null);
    }

    @After
    public void deleteRooms()
    {
        // EHR has no container listener to delete these
        if (_container != null)
            Table.delete(getRoomsTable(), SimpleFilter.createContainerFilter(_container));
    }

    @Test
    public void testBody() throws Exception
    {
        createStudy();
        HtmlString html = new OverdueWeightsNotification().getHtmlBody(_container, getAdmin());
        assertNotNull(html);
        String body = html.toString();

        // The age and day count are computed by EHR's queries, so they can't contain markup
        for (String expected : List.of(
            "This email contains alerts of animals in cage locations not weighed in the past 60 days.  It was run on: ",
            "<b>WARNING: The following animals do not have a weight:</b><br>",
            PageFlowUtil.filter(NO_WEIGHT_ID) + " (Age: 5.0 years)<br>",
            ">Click here to view these animals</a>",
            "<b>WARNING: The following animals are in cage locations and have not been weighed in the past 60 days:</b><br>",
            ">Click here to view them</a>",
            "<b>Area: " + PageFlowUtil.filter(AREA) + "</b><br><br>",
            "Room: " + PageFlowUtil.filter(ROOM) + "<br>",
            "<table border=1><tr><td>Cage</td><td>Id</td><td>Days Since Weight</td></tr>",
            "<tr><td>" + PageFlowUtil.filter(CAGE) + "</td><td>" + PageFlowUtil.filter(OVERDUE_ID) + "</td><td>100</td></tr>",
            "<b>Area: No Area</b><br><br>",
            "Room: Unlisted<br>",
            "<tr><td>2</td><td>" + NO_AREA_ID + "</td><td>100</td></tr>",
            "href=\"" + PageFlowUtil.filter(AppProps.getInstance().getBaseServerUrl()) + "/"))
        {
            assertTrue("Expected " + expected + " in " + body, body.contains(expected));
        }

        assertFalse("Unencoded data in " + body, body.contains("<i>"));
        assertFalse(body, body.contains("&amp;amp;") || body.contains("&amp;lt;"));
        for (String tag : List.of("b", "br", "p", "hr", "tr", "td", "/td", "/tr", "/table"))
            assertFalse("Encoded <" + tag + "> in " + body, body.contains("&lt;" + tag + "&gt;"));
    }
}
