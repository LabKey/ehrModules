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
import org.labkey.api.query.FieldKey;

/**
 * One column in a {@link DataValidationCheck}'s grid.
 *
 * @param flaggedBy boolean column from the check's query; when true, this cell is highlighted
 * @param emptyText shown in place of a null value, e.g. "None"
 */
public record DataValidationColumn(@NotNull FieldKey fieldKey, @NotNull String label, boolean isSubjectId,
                                   @Nullable FieldKey flaggedBy, @Nullable String emptyText)
{
    /** The animal Id, rendered as a link to the animal's page. */
    public static DataValidationColumn id(@NotNull String fieldKey)
    {
        return new DataValidationColumn(FieldKey.fromString(fieldKey), "Id", true, null, null);
    }

    public static DataValidationColumn text(@NotNull String fieldKey, @NotNull String label)
    {
        return new DataValidationColumn(FieldKey.fromString(fieldKey), label, false, null, null);
    }

    public DataValidationColumn flaggedBy(@NotNull String booleanFieldKey)
    {
        return new DataValidationColumn(fieldKey, label, isSubjectId, FieldKey.fromString(booleanFieldKey), emptyText);
    }

    public DataValidationColumn emptyText(@NotNull String text)
    {
        return new DataValidationColumn(fieldKey, label, isSubjectId, flaggedBy, text);
    }
}
