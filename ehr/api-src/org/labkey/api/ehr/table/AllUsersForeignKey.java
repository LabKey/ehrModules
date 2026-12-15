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
package org.labkey.api.ehr.table;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.labkey.api.data.ContainerFilter;
import org.labkey.api.data.TableInfo;
import org.labkey.api.query.FieldKey;
import org.labkey.api.query.FilteredTable;
import org.labkey.api.query.QueryForeignKey;
import org.labkey.api.query.UserSchema;
import org.labkey.api.security.permissions.ReadPermission;

/**
 * Lookup to core.Users that resolves every user, including inactive ones, so historical records keep their names.
 * Not {@link org.labkey.api.query.UserIdQueryForeignKey} with includeAllUsers: it points the lookup at core.SiteUsers,
 * so client-side stores built from the column's lookup show non-admins only their own row.
 */
public class AllUsersForeignKey extends QueryForeignKey
{
    public AllUsersForeignKey(@NotNull UserSchema coreSchema, @Nullable ContainerFilter cf, @NotNull String lookupKey)
    {
        super(QueryForeignKey.from(coreSchema, cf)
            .table("Users")
            .key(lookupKey)
            .display("DisplayName"));
    }

    @Override
    public TableInfo getLookupTableInfo()
    {
        if (_table == null && getLookupSchema() instanceof UserSchema us)
            _table = us.getCachedLookupTableInfo(getClass().getName(), () -> createLookupTableInfo(us));

        return _table;
    }

    private TableInfo createLookupTableInfo(UserSchema us)
    {
        TableInfo ret = us.getTable(_tableName, getLookupContainerFilter(), true, true);
        if (ret == null || !ret.hasPermission(us.getUser(), ReadPermission.class))
            return null;

        // core.Users keeps only users with read permission, which inactive users never have; its guest filter is also keyed on UserId
        if (!us.getUser().isGuest() && ret instanceof FilteredTable<?> users)
            users.clearConditions(FieldKey.fromParts("UserId"));
        ret.setLocked(true);
        return ret;
    }
}
