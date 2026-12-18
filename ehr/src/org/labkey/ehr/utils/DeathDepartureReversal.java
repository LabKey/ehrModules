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
package org.labkey.ehr.utils;

import org.apache.logging.log4j.Logger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.labkey.api.data.ColumnInfo;
import org.labkey.api.data.CompareType;
import org.labkey.api.data.Container;
import org.labkey.api.data.DbScope;
import org.labkey.api.data.SQLFragment;
import org.labkey.api.data.SimpleFilter;
import org.labkey.api.data.Sort;
import org.labkey.api.data.SqlExecutor;
import org.labkey.api.data.SqlSelector;
import org.labkey.api.data.TableInfo;
import org.labkey.api.data.TableSelector;
import org.labkey.api.exp.api.StorageProvisioner;
import org.labkey.api.exp.property.Domain;
import org.labkey.api.query.BatchValidationException;
import org.labkey.api.query.FieldKey;
import org.labkey.api.query.InvalidKeyException;
import org.labkey.api.query.QueryService;
import org.labkey.api.query.QueryUpdateServiceException;
import org.labkey.api.query.UserSchema;
import org.labkey.api.security.User;
import org.labkey.api.study.Dataset;
import org.labkey.api.study.Study;
import org.labkey.api.study.StudyService;
import org.labkey.api.util.Pair;
import org.labkey.api.util.logging.LogHelper;
import org.labkey.ehr.demographics.EHRDemographicsServiceImpl;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

/**
 * Undoes an animal's most recent death or departure: reopens the records that event closed, then deletes the event.
 */
public class DeathDepartureReversal
{
    private static final Logger LOG = LogHelper.getLogger(DeathDepartureReversal.class, "Reversal of animal deaths and departures");
    private static final List<String> EVENT_DATASETS = List.of("deaths", "departure");
    private static final String ARRIVAL_DATASET = "arrival";

    public record Event(String datasetName, String datasetLabel, String lsid, Date date) {}

    public record ClosedRecords(String datasetName, String datasetLabel, long count) {}

    private final Container _container;
    private final User _user;
    private final Study _study;
    private final UserSchema _studySchema;
    private final String _id;

    public DeathDepartureReversal(Container container, User user, String id)
    {
        _container = container;
        _user = user;
        _id = id;
        _study = StudyService.get().getStudy(container);
        _studySchema = QueryService.get().getUserSchema(user, container, "study");
        if (_study == null || _studySchema == null)
            throw new IllegalArgumentException("There is no study in " + container.getPath());
    }

    /** The latest public death or departure for the animal, or null if it has neither. */
    public @Nullable Event getEvent()
    {
        Event latest = null;
        for (String name : EVENT_DATASETS)
        {
            Dataset dataset = getDataset(name);
            if (dataset == null)
                continue;

            Map<String, Object> row = getLatestPublicRow(dataset);
            if (row != null && (latest == null || ((Date) row.get("date")).after(latest.date())))
                latest = new Event(dataset.getName(), dataset.getLabel(), (String) row.get("lsid"), (Date) row.get("date"));
        }

        return latest;
    }

    /** An arrival after a departure means the animal is back and the departure should no longer be reversed. */
    public boolean hasArrivedSince(@NotNull Event event)
    {
        Dataset arrival = getDataset(ARRIVAL_DATASET);
        if (arrival == null)
            return false;

        TableInfo table = _studySchema.getTable(arrival.getName());
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("Id"), _id);
        filter.addCondition(FieldKey.fromString("date"), event.date(), CompareType.GT);
        return new TableSelector(table, List.of(table.getColumn("lsid")), filter, null).exists();
    }

    /** Every dataset holding the animal's records whose end date is the event date, which is how a death or departure closes them. */
    public List<ClosedRecords> getClosedRecords(@NotNull Event event)
    {
        List<ClosedRecords> closed = new ArrayList<>();
        for (Dataset dataset : _study.getDatasets())
        {
            TableInfo storage = getStorageWithEndDate(dataset);
            if (storage == null)
                continue;

            SQLFragment sql = new SQLFragment("SELECT COUNT(*) FROM ").append(storage.getSelectName())
                    .append(" WHERE participantid = ? AND enddate = ?").add(_id).add(event.date());
            long count = new SqlSelector(storage.getSchema(), sql).getObject(Long.class);
            if (count > 0)
                closed.add(new ClosedRecords(dataset.getName(), dataset.getLabel(), count));
        }

        return closed;
    }

    /** Reopens the closed records and deletes the event in one transaction, returning what was reopened. */
    public List<ClosedRecords> reverse(@NotNull Event event)
    {
        List<ClosedRecords> reopened = getClosedRecords(event);
        DbScope scope = StudyService.get().getDatasetSchema().getScope();
        try (DbScope.Transaction tx = scope.ensureTransaction())
        {
            for (ClosedRecords records : reopened)
            {
                // direct to storage to mirror TriggerScriptHelper.closeActiveDatasetRecords, which also skips the dataset triggers
                TableInfo storage = StorageProvisioner.createTableInfo(_study.getDatasetByName(records.datasetName()).getDomain());
                SQLFragment sql = new SQLFragment("UPDATE ").append(storage.getSelectName())
                        .append(" SET enddate = NULL WHERE participantid = ? AND enddate = ?").add(_id).add(event.date());
                new SqlExecutor(storage.getSchema()).execute(sql);
            }

            // no generatedByServer context: ScriptHelper.doUpdateStatusField skips recalculating calculated_status for server-generated changes
            TableInfo eventTable = _studySchema.getTable(event.datasetName());
            eventTable.getUpdateService().deleteRows(_user, _container, List.of(Map.of("lsid", event.lsid())), null, null);

            tx.commit();
        }
        catch (InvalidKeyException | BatchValidationException | QueryUpdateServiceException | SQLException e)
        {
            throw new RuntimeException(e);
        }

        LOG.info("{} reversed the {} of {} on {}, reopening {}", _user.getEmail(), event.datasetLabel(), _id, event.date(), reopened);
        if (!reopened.isEmpty())
        {
            List<Pair<String, String>> changed = reopened.stream().map(records -> Pair.of("study", records.datasetName())).toList();
            EHRDemographicsServiceImpl.get().reportDataChange(_container, changed, List.of(_id), false);
        }

        return reopened;
    }

    private @Nullable Dataset getDataset(String name)
    {
        return _study.getDatasets().stream().filter(dataset -> name.equalsIgnoreCase(dataset.getName())).findFirst().orElse(null);
    }

    private @Nullable Map<String, Object> getLatestPublicRow(Dataset dataset)
    {
        TableInfo table = _studySchema.getTable(dataset.getName());
        if (table == null)
            return null;

        FieldKey publicData = FieldKey.fromString("qcstate/publicdata");
        Map<FieldKey, ColumnInfo> columns = QueryService.get().getColumns(table, List.of(FieldKey.fromString("lsid"), FieldKey.fromString("date"), publicData));
        SimpleFilter filter = new SimpleFilter(FieldKey.fromString("Id"), _id);
        if (columns.containsKey(publicData))
            filter.addCondition(publicData, true);

        TableSelector selector = new TableSelector(table, columns.values(), filter, new Sort("-date"));
        selector.setMaxRows(1);
        return selector.getMap();
    }

    private @Nullable TableInfo getStorageWithEndDate(Dataset dataset)
    {
        if (EVENT_DATASETS.stream().anyMatch(name -> name.equalsIgnoreCase(dataset.getName())))
            return null;

        Domain domain = dataset.getDomain();
        if (domain == null || domain.getPropertyByName("enddate") == null)
            return null;

        return StorageProvisioner.createTableInfo(domain);
    }
}
