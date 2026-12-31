/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */
IF NOT EXISTS (SELECT 1 FROM information_schema.columns
               WHERE table_schema = 'ehr' AND table_name = 'cage_observations' AND column_name = 'Lsid')
    BEGIN
        ALTER TABLE ehr.cage_observations ADD Lsid LsidType NULL;
    END
