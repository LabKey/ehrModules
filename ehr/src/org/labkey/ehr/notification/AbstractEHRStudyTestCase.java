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
import org.labkey.api.study.Study;
import org.labkey.api.study.StudyService;
import org.labkey.api.study.StudyUrls;
import org.labkey.api.study.TimepointType;
import org.labkey.api.util.PageFlowUtil;

abstract class AbstractEHRStudyTestCase extends AbstractContainerScopingTest
{
    /** StudyService.createStudy() can't set the subject column, and EHR's queries and table customizer need it to be "Id" */
    protected void createEHRStudy(Container c, String label) throws Exception
    {
        assertStatus(302, post(PageFlowUtil.urlProvider(StudyUrls.class).getCreateStudyURL(c)
            .addParameter("label", label)
            .addParameter("timepointType", TimepointType.CONTINUOUS.name())
            .addParameter("startDate", "2020-01-01")
            .addParameter("securityString", "BASIC_WRITE")
            .addParameter("subjectNounSingular", "Animal")
            .addParameter("subjectNounPlural", "Animals")
            .addParameter("subjectColumnName", "Id"), getAdmin()));
        Study study = StudyService.get().getStudy(c);
        assertNotNull(study);
        assertEquals("Id", study.getSubjectColumnName());
    }
}
