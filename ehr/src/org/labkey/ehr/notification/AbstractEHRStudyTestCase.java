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

import org.labkey.api.data.Container;
import org.labkey.api.security.permissions.AbstractContainerScopingTest;
import org.labkey.api.study.StudyService;
import org.labkey.api.study.TimepointType;

abstract class AbstractEHRStudyTestCase extends AbstractContainerScopingTest
{
    /** EHR's queries and table customizer need the subject column to be "Id" */
    protected void createEHRStudy(Container c, String label)
    {
        StudyService.get().createStudy(c, getAdmin(), label, TimepointType.CONTINUOUS, true, "Animal", "Animals", "Id");
    }
}
