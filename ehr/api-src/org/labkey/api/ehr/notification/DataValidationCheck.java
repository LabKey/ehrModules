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

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.labkey.api.data.Sort;

import java.util.List;

/**
 * One validation, rendered as its own section of an {@link AbstractDataValidationNotification}.
 * The query returns only the rows that fail the check.
 */
public record DataValidationCheck(@NotNull String title, @Nullable String description, @NotNull String schemaName,
                                  @NotNull String queryName, @NotNull List<DataValidationColumn> columns, @Nullable Sort sort)
{
    public DataValidationCheck
    {
        if (columns.isEmpty())
            throw new IllegalArgumentException("Data validation check '" + title + "' has no columns");
        columns = List.copyOf(columns);
    }

    public static Builder builder(@NotNull String title, @NotNull String schemaName, @NotNull String queryName)
    {
        return new Builder(title, schemaName, queryName);
    }

    public static class Builder
    {
        private final String _title;
        private final String _schemaName;
        private final String _queryName;
        private String _description;
        private List<DataValidationColumn> _columns = List.of();
        private Sort _sort;

        private Builder(String title, String schemaName, String queryName)
        {
            _title = title;
            _schemaName = schemaName;
            _queryName = queryName;
        }

        public Builder description(@Nullable String description)
        {
            _description = description;
            return this;
        }

        public Builder columns(DataValidationColumn... columns)
        {
            _columns = List.of(columns);
            return this;
        }

        public Builder sort(@Nullable Sort sort)
        {
            _sort = sort;
            return this;
        }

        public DataValidationCheck build()
        {
            return new DataValidationCheck(_title, _description, _schemaName, _queryName, _columns, _sort);
        }
    }
}
