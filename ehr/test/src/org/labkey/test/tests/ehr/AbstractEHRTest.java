/*
 * Copyright (c) 2013-2026 LabKey Corporation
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
package org.labkey.test.tests.ehr;

import org.apache.commons.lang3.StringUtils;
import org.json.JSONObject;
import org.junit.Assert;
import org.labkey.api.util.FileUtil;
import org.labkey.api.util.Path;
import org.labkey.remoteapi.CommandException;
import org.labkey.remoteapi.Connection;
import org.labkey.remoteapi.SimplePostCommand;
import org.labkey.remoteapi.query.DeleteRowsCommand;
import org.labkey.remoteapi.query.Filter;
import org.labkey.remoteapi.query.InsertRowsCommand;
import org.labkey.remoteapi.query.SelectRowsCommand;
import org.labkey.remoteapi.query.SelectRowsResponse;
import org.labkey.test.BaseWebDriverTest;
import org.labkey.test.Locator;
import org.labkey.test.ModulePropertyValue;
import org.labkey.test.TestFileUtils;
import org.labkey.test.TestProperties;
import org.labkey.test.TestTimeoutException;
import org.labkey.test.WebTestHelper;
import org.labkey.test.components.ext4.Window;
import org.labkey.test.pages.ehr.AnimalHistoryPage;
import org.labkey.test.pages.ehr.EnterDataPage;
import org.labkey.test.util.AdvancedSqlTest;
import org.labkey.test.util.ApiPermissionsHelper;
import org.labkey.test.util.DataRegionTable;
import org.labkey.test.util.Ext4Helper;
import org.labkey.test.util.LogMethod;
import org.labkey.test.util.LoggedParam;
import org.labkey.test.util.PasswordUtil;
import org.labkey.test.util.PermissionsHelper;
import org.labkey.test.util.ehr.EHRClientAPIHelper;
import org.labkey.test.util.ehr.EHRTestHelper;
import org.labkey.test.util.ext4cmp.Ext4CmpRef;
import org.labkey.test.util.ext4cmp.Ext4FieldRef;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;

import java.io.File;
import java.io.IOException;
import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;
import static org.labkey.test.WebTestHelper.buildURL;
import static org.labkey.test.util.PermissionsHelper.READER_ROLE;

@BaseWebDriverTest.ClassTimeout(minutes = 60)
abstract public class AbstractEHRTest extends BaseWebDriverTest implements AdvancedSqlTest
{
    protected static String FOLDER_NAME = "EHR";

    protected static final int POPULATE_TIMEOUT_MS = 300000;

    // Longest buffer DataEntryErrorPanel puts between a validation event and repainting the error summary. It does
    // not cover a repaint held off by an open grid editor, which isFormValidationQuiet() reports separately.
    private static final int ERROR_PANEL_REPAINT_BUFFER = 1500;

    // DataEntryErrorPanel's heading, on screen whenever the form is reporting anything at all
    private static final String FORM_ERROR_SUMMARY = "The form has the following errors and warnings:";

    // A submit waits longer than a field edit: the whole form has to go quiet, not one message
    private static final int FORM_ERROR_SUMMARY_TIMEOUT = 30000;

    // DataBind buffers field changes for 100 ms before copying them into the record
    private static final int DATA_BIND_BUFFER = 200;

    // A window not open by then means the click was dropped
    private static final int WINDOW_AFTER_CLICK_TIMEOUT = 5000;

    // A form field's value as held by its bound record; dates in the Ext format passed as arguments[0]
    private static final String BOUND_VALUE_SCRIPT = "var form = this.up('form'); var rec = form && form.getBoundRecord ? form.getBoundRecord() : null;" +
            "var v = rec ? rec.get(this.name) : null; return Ext4.isDate(v) ? Ext4.Date.format(v, arguments[0]) : (v == null ? null : String(v));";

    public static final String PROJECT_ID = "640991"; // project with one participant
    public static final String PROJECT_ID_2 = "123456";
    public static final String DUMMY_PROTOCOL = "dummyprotocol"; // need a protocol to create table entry
    public static final String ACCOUNT_ID_1 = "acct100";
    public static final String ACCOUNT_ID_2 = "acct101";
    public static final String ACCOUNT_ID_3 = "Acct102";
    public static final String PROTOCOL_PROJECT_ID = "795644"; // Project with exactly 3 members
    public static final String PROTOCOL_ID = "protocol101";

    protected static final String DUMMY_INVES = "dummyinvestigator";
    protected static final String ROOM_ID = "6824778"; // room of PROJECT_MEMBER_ID
    protected static final String CAGE_ID = "4434662"; // cage of PROJECT_MEMBER_ID
    protected static final String ROOM_ID2 = "2043365";
    protected static final String AREA_ID = "A1/AB190"; // arbitrary area
    protected static final String INVES_ID = "investigator101";
    protected final String[] PROTOCOL_MEMBER_IDS = { // Protocol members, sorted ASC alphabetically
            getExpectedAnimalIDCasing("TEST3997535"),
            getExpectedAnimalIDCasing("TEST4551032"),
            getExpectedAnimalIDCasing("TEST5904521")};
    protected final String[] MORE_ANIMAL_IDS = { // Some more, distinct, Ids
            getExpectedAnimalIDCasing("TEST1020148"),
            getExpectedAnimalIDCasing("TEST1099252"),
            getExpectedAnimalIDCasing("TEST1112911"),
            getExpectedAnimalIDCasing("TEST727088"),
            getExpectedAnimalIDCasing("TEST4564246")};
    protected final String DEAD_ANIMAL_ID = getExpectedAnimalIDCasing("TEST9118022");
    protected static final String TASK_TITLE = "Test weight task";
    protected static final String TASK_TITLE_BRD_REG = "Test breeding registration task";
    protected static final String TASK_TITLE_BRD_OBS = "Test breeding observation task";
    protected static final String TASK_TITLE_PRG_DET = "Test Pregnancy Determinations task";
    protected static final String TASK_TITLE_NEW_BRD_REQ = "Test new breeding request task";
    protected static final String MPR_TASK_TITLE = "Test MPR task";
    protected static final String VIEW_TEXT = "Browse All";

    protected static EHRUser DATA_ADMIN = new EHRUser("admin@ehrstudy.test", "EHR Administrators", EHRRole.DATA_ADMIN);
    protected static EHRUser REQUESTER = new EHRUser("requester@ehrstudy.test", "EHR Requestors", EHRRole.REQUESTER);
    protected static EHRUser BASIC_SUBMITTER = new EHRUser("basicsubmitter@ehrstudy.test", "EHR Basic Submitters", EHRRole.BASIC_SUBMITTER);
    protected static EHRUser FULL_SUBMITTER = new EHRUser("fullsubmitter@ehrstudy.test", "EHR Full Submitters", EHRRole.FULL_SUBMITTER);
    protected static EHRUser REQUEST_ADMIN = new EHRUser("request_admin@ehrstudy.test", "EHR Request Admins", EHRRole.REQUEST_ADMIN);
    protected static EHRUser FULL_UPDATER = new EHRUser("full_updater@ehrstudy.test", "EHR Full Updaters", EHRRole.FULL_UPDATER);
    protected static EHRUser PATHOLOGY_REPORT = new EHRUser("pathology_report_user@ehrstudy.test", "EHR Pathology", EHRRole.FULL_UPDATER);
    protected static EHRUser NON_PATHOLOGY_REPORT = new EHRUser("non_pathology_report_user@ehrstudy.test","EHR Non Pathology", EHRRole.FULL_UPDATER);
    protected static EHRUser INVESTIGATOR = new EHRUser("investigator@ehrstudy.test", "EHR Lab", EHRRole.REQUESTER);
    protected static EHRUser INVESTIGATOR_PRINCIPAL = new EHRUser("investigator_principal@ehrstudy.test", "EHR Lab", EHRRole.DATA_ADMIN);
    protected static EHRUser VET = new EHRUser("vet@ehrstudy.test", "EHR Vet", EHRRole.VETERINARIAN);

    protected static String REQUESTER_USER = "requester@ehrstudy.test";
    protected static String REQUEST_ADMIN_USER ="request_admin@ehrstudy.test";
    protected static String  DATA_ADMIN_USER ="admin@ehrstudy.test";
    protected static String PATHOLOGY_REPORT_USER="pathology_report_user@ehrstudy.test";
    protected static String NON_PATHOLOGY_REPORT_USER="non_pathology_report_user@ehrstudy.test";
    protected static String[] SUBJECTS = {"12345", "23456", "34567", "45678", "56789"};
    protected static String[] CAGES = {"A1", "B2", "A3"};
    protected static Integer[] PROJECTS = {12345, 123456, 1234567};

    protected static final String DATE_FORMAT_STRING = "yyyy-MM-dd";
    protected static final String TIME_FORMAT_STRING = "HH:mm";
    protected static final String DATE_TIME_FORMAT_STRING = DATE_FORMAT_STRING + " " + TIME_FORMAT_STRING;
    protected static final SimpleDateFormat TIME_FORMAT = new SimpleDateFormat(DATE_TIME_FORMAT_STRING);
    protected static final DateFormat DATE_FORMAT = new SimpleDateFormat(DATE_FORMAT_STRING);

    protected static String FIELD_QCSTATELABEL = "QCStateLabel";
    protected static String FIELD_OBJECTID = "objectid";
    protected static String FIELD_LSID = "lsid";
    protected static final String BILLING_FOLDER = "Finance";

    protected String[] weightFields = {"Id", "date", "enddate", "project", "weight", FIELD_QCSTATELABEL, FIELD_OBJECTID, FIELD_LSID, "_recordid"};
    protected Object[] weightData1 = {getExpectedAnimalIDCasing("TESTSUBJECT1"), EHRClientAPIHelper.DATE_SUBSTITUTION, null, null, "12", EHRQCState.IN_PROGRESS.label, null, null, "_recordID"};
    protected List<Long> _saveRowsTimes;

    protected abstract String getModuleDirectory();
    protected EHRBillingHelper _billingHelper = new EHRBillingHelper(this, getProjectName(), BILLING_FOLDER);

    //xpath fragment
    public static final String VISIBLE = "not(ancestor-or-self::*[contains(@style,'visibility: hidden') or contains(@class, 'x-hide-display')])";

    protected EHRTestHelper _helper = new EHRTestHelper(this);
    protected PermissionsHelper _permissionsHelper = new ApiPermissionsHelper(this);

    @Override
    public BrowserType bestBrowser()
    {
        return BrowserType.CHROME;
    }

    @Override
    public List<String> getAssociatedModules()
    {
        return Arrays.asList("ehr");
    }

    public String getContainerPath()
    {
        return getProjectName() + "/" + FOLDER_NAME;
    }

    public String getModulePath()
    {
        return null;
    }

    public String getFolderName() { return FOLDER_NAME; }

    @Override
    public void checkLinks()
    {
        if ( TestProperties.isLinkCheckEnabled() )
            log("EHR test has too many hard coded links and special actions to crawl effectively. Skipping crawl.");
    }

    protected boolean shouldValidateQueries()
    {
        return false;
    }

    @Override
    public void validateQueries(boolean validateSubfolders)
    {
        if (shouldValidateQueries())
        {
            validateQueries(true, 300000);
        }
        else
        {
            //NOTE: the queries are also validated as part of study import
            //also, validation takes place on the project root, while the EHR and required datasets are loaded into a subfolder
            log("Skipping query validation.");
        }
    }

    protected String getMale() {
        return "m";
    }

    protected String getFemale() {
        return "f";
    }

    protected String[] getRooms()
    {
        return new String[]{"Room1", "Room2", "Room3"};
    }

    protected String getExpectedAnimalIDCasing(String id)
    {
        return id.toLowerCase();
    }

    protected String[] getWeightFields()
    {
        return weightFields;
    }

    protected Object[] getWeightData1()
    {
        return weightData1;
    }

    @LogMethod
    protected void createTestSubjects() throws Exception
    {
        String[] fields;
        Object[][] data;
        SimplePostCommand insertCommand;

        //insert into demographics
        log("Creating test subjects");
        fields = new String[]{"Id", "Species", "Birth", "Gender", "date", "calculated_status", "objectid"};
        data = new Object[][]{
                {SUBJECTS[0], "Rhesus", (new Date()).toString(), getMale(), new Date(), "Alive", UUID.randomUUID().toString()},
                {SUBJECTS[1], "Cynomolgus", (new Date()).toString(), getMale(), new Date(), "Alive", UUID.randomUUID().toString()},
                {SUBJECTS[2], "Marmoset", (new Date()).toString(), getFemale(), new Date(), "Alive", UUID.randomUUID().toString()},
                {SUBJECTS[3], "Cynomolgus", (new Date()).toString(), getMale(), new Date(), "Alive", UUID.randomUUID().toString()},
                {SUBJECTS[4], "Cynomolgus", (new Date()).toString(), getMale(), new Date(), "Alive", UUID.randomUUID().toString()}
        };
        insertCommand = getApiHelper().prepareInsertCommand("study", "demographics", "lsid", fields, data);
        getApiHelper().deleteAllRecords("study", "demographics", new Filter("Id", StringUtils.join(SUBJECTS, ";"), Filter.Operator.IN));
        getApiHelper().doSaveRows(DATA_ADMIN.getEmail(), insertCommand, getExtraContext());

        //for simplicity, also create the animals from MORE_ANIMAL_IDS right now
        data = new Object[][]{
                {MORE_ANIMAL_IDS[0], "Rhesus", (new Date()).toString(), getMale(), new Date(), "Alive", UUID.randomUUID().toString()},
                {MORE_ANIMAL_IDS[1], "Cynomolgus", (new Date()).toString(), getMale(), new Date(), "Alive", UUID.randomUUID().toString()},
                {MORE_ANIMAL_IDS[2], "Marmoset", (new Date()).toString(), getFemale(), new Date(), "Alive", UUID.randomUUID().toString()},
                {MORE_ANIMAL_IDS[3], "Cynomolgus", (new Date()).toString(), getMale(), new Date(), "Alive", UUID.randomUUID().toString()},
                {MORE_ANIMAL_IDS[4], "Cynomolgus", (new Date()).toString(), getMale(), new Date(), "Alive", UUID.randomUUID().toString()}
        };
        insertCommand = getApiHelper().prepareInsertCommand("study", "demographics", "lsid", fields, data);
        getApiHelper().deleteAllRecords("study", "demographics", new Filter("Id", StringUtils.join(MORE_ANIMAL_IDS, ";"), Filter.Operator.IN));
        getApiHelper().doSaveRows(DATA_ADMIN.getEmail(), insertCommand, getExtraContext());

        //used as initial dates
        Date pastDate1 = TIME_FORMAT.parse("2012-01-03 09:30");
        Date pastDate2 = TIME_FORMAT.parse("2012-05-03 19:20");

        //set housing
        log("Creating initial housing records");
        fields = new String[]{"Id", "date", "enddate", "room", "cage"};
        data = new Object[][]{
                {SUBJECTS[0], pastDate1, pastDate2, getRooms()[0], CAGES[0]},
                {SUBJECTS[0], pastDate2, null, getRooms()[0], CAGES[0]},
                {SUBJECTS[1], pastDate1, pastDate2, getRooms()[0], CAGES[0]},
                {SUBJECTS[1], pastDate2, null, getRooms()[2], CAGES[2]}
        };
        insertCommand = getApiHelper().prepareInsertCommand("study", "Housing", "lsid", fields, data);
        getApiHelper().deleteAllRecords("study", "Housing", new Filter("Id", StringUtils.join(SUBJECTS, ";"), Filter.Operator.IN));
        getApiHelper().doSaveRows(DATA_ADMIN.getEmail(), insertCommand, getExtraContext());

        //set a base weight
        log("Setting initial weights");
        fields = new String[]{"Id", "date", "weight", "QCStateLabel"};
        data = new Object[][]{
                {SUBJECTS[0], pastDate2, 10.5, EHRQCState.COMPLETED.label},
                {SUBJECTS[0], new Date(), 12, EHRQCState.COMPLETED.label},
                {SUBJECTS[1], new Date(), 12, EHRQCState.COMPLETED.label},
                {SUBJECTS[2], new Date(), 12, EHRQCState.COMPLETED.label}
        };
        insertCommand = getApiHelper().prepareInsertCommand("study", "Weight", "lsid", fields, data);
        getApiHelper().deleteAllRecords("study", "Weight", new Filter("Id", StringUtils.join(SUBJECTS, ";"), Filter.Operator.IN));
        getApiHelper().doSaveRows(DATA_ADMIN.getEmail(), insertCommand, getExtraContext());

        //set assignment
        log("Setting initial assignments");
        fields = new String[]{"Id", "date", "enddate", "project"};
        data = new Object[][]{
                {SUBJECTS[0], pastDate1, pastDate2, PROJECTS[0]},
                {SUBJECTS[1], pastDate1, pastDate2, PROJECTS[0]},
                {SUBJECTS[1], pastDate2, null, PROJECTS[2]}
        };
        insertCommand = getApiHelper().prepareInsertCommand("study", "Assignment", "lsid", fields, data);
        getApiHelper().deleteAllRecords("study", "Assignment", new Filter("Id", StringUtils.join(SUBJECTS, ";"), Filter.Operator.IN));
        getApiHelper().doSaveRows(DATA_ADMIN.getEmail(), insertCommand, getExtraContext());

        primeCaches();
    }

    @Override
    public void doCleanup(boolean afterTest) throws TestTimeoutException
    {
        _userHelper.deleteUsers(false,
                DATA_ADMIN.getEmail(),
                REQUESTER.getEmail(),
                BASIC_SUBMITTER.getEmail(),
                FULL_SUBMITTER.getEmail(),
                FULL_UPDATER.getEmail(),
                REQUEST_ADMIN.getEmail(),
                PATHOLOGY_REPORT.getEmail(),
                NON_PATHOLOGY_REPORT.getEmail(),
                INVESTIGATOR.getEmail(),
                INVESTIGATOR_PRINCIPAL.getEmail()
        );

        try
        {
            deleteHardTableRecords();
        }
        catch (CommandException | IOException e)
        {
            log("there was an error deleting records from EHR hard tables");
            log(e.getMessage());
        }

        long startTime = System.currentTimeMillis();
        _containerHelper.deleteProject(getProjectName(), afterTest);
        if(isTextPresent(getProjectName()))
        {
            log("Wait extra long for folder to finish deleting.");
            while (isElementPresent(Locator.linkWithText(getProjectName())) && System.currentTimeMillis() - startTime < 300000) // 5 minutes max.
            {
                sleep(5000);
                refresh();
            }
            if (!isElementPresent(Locator.linkWithText(getProjectName())))
                log("Test Project deleted in " + (System.currentTimeMillis() - startTime) + "ms");
            else
                fail("Test Project not finished deleting after 5 minutes");
        }
    }

    @LogMethod
    protected abstract void importStudy();

    protected void importFolderFromPath(int jobCount)
    {
        File path = FileUtil.appendPath(TestFileUtils.getLabKeyRoot(), Path.parse(getModulePath() + "/resources/referenceStudy"));
        setPipelineRoot(path.getPath(), false);

        beginAt(WebTestHelper.getBaseURL() + "/" + getContainerPath() + "/pipeline-status-begin.view");
        clickButton("Process and Import Data", defaultWaitForPage);

        _fileBrowserHelper.expandFileBrowserRootNode();
        _fileBrowserHelper.checkFileBrowserFileCheckbox("folder.xml");
        _fileBrowserHelper.selectImportDataAction("Import Folder");

        if (skipStudyImportQueryValidation())
        {
            Locator cb = Locator.checkboxByName("validateQueries");
            waitForElement(cb);
            uncheckCheckbox(cb);
        }

        clickButton("Start Import"); // Validate queries page
        waitForPipelineJobsToComplete(jobCount, "Folder import", false, MAX_WAIT_SECONDS * 2500);
    }

    protected boolean skipStudyImportQueryValidation()
    {
        return false;
    }

    protected void createProjectAndFolders(String type)
    {
        _containerHelper.createProject(getProjectName(), type);
        _containerHelper.createSubfolder(getProjectName(), getProjectName(), FOLDER_NAME, type, null);
    }

    /** Hook for center-specific setup that needs to happen after the containers are created but before the study is imported */
    protected void doExtraPreStudyImportSetup() throws IOException, CommandException
    {

    }

    @LogMethod
    protected void initProject() throws Exception
    {
        initProject("EHR");
    }

    protected void initCreatedProject() throws Exception
    {
        setFormatStrings();
        setEHRModuleProperties();
        createUsersandPermissions();//note: we create the users prior to study import, b/c that user is used by TableCustomizers

        doExtraPreStudyImportSetup();

        // QC States added before populating data where they may be needed
        defineQCStates();
        populateInitialData();

        // Do this first to establish the QC states before importing
        importStudy();
        //note: these expect the study to exist
        // Do this a second time to set the default QC states on the study
        defineQCStates();
        setupStudyPermissions();
        populateHardTableRecords();
        primeCaches();
    }

    protected void initProject(String type) throws Exception
    {
        createProjectAndFolders(type);
        initCreatedProject();
    }


    @LogMethod(quiet = true)
    protected void populate(@LoggedParam String tableLabel)
    {
        pauseJsErrorChecker();
        Locator completeDiv = Locator.tagContainingText("div", "Populate Complete");
        List<WebElement> completeEl = completeDiv.findElements(getDriver());
        clickButton("Populate " + tableLabel, 0);
        if (!completeEl.isEmpty())
            longWait().until(ExpectedConditions.stalenessOf(completeEl.getFirst()));
        waitForElement(completeDiv, POPULATE_TIMEOUT_MS);
        Assert.assertFalse("Error populating " + tableLabel, elementContains(Locator.id("msgbox"), "ERROR"));
        resumeJsErrorChecker();
    }

    @LogMethod(quiet = true)
    protected void deleteDataFrom(@LoggedParam String tableLabel)
    {
        pauseJsErrorChecker();
        Locator completeDiv = Locator.tagContainingText("div", "Delete Complete");
        List<WebElement> completeEl = completeDiv.findElements(getDriver());
        clickButton(("All".equals(tableLabel) ? "Delete " : "Delete Data From ") + tableLabel, 0);
        if (!completeEl.isEmpty())
            longWait().until(ExpectedConditions.stalenessOf(completeEl.getFirst()));
        waitForElement(completeDiv, POPULATE_TIMEOUT_MS);
        Assert.assertFalse("Error deleting " + tableLabel, elementContains(Locator.id("msgbox"), "ERROR"));
        resumeJsErrorChecker();
    }

    @LogMethod(quiet = true)
    public void repopulate(@LoggedParam String tableLabel)
    {
        deleteDataFrom(tableLabel);
        populate(tableLabel);
    }

    @LogMethod
    protected void populateInitialData() throws Exception
    {
        beginAt(WebTestHelper.buildURL("ehr", getContainerPath(), "populateInitialData"));

        repopulate("Lookup Sets");
        repopulate("Labwork Types");
        repopulate("All");
    }

    protected void setFormatStrings()
    {
        navigateToFolder(getProjectName(), getFolderName());
        goToProjectSettings();
        uncheckCheckbox(Locator.name("defaultDateFormatInherited"));
        setFormElement(Locator.name("defaultDateFormat"), DATE_FORMAT_STRING);
        uncheckCheckbox(Locator.name("defaultDateTimeFormatInherited"));
        setFormElement(Locator.name("dateSelect"), DATE_FORMAT_STRING);
        setFormElement(Locator.name("timeSelect"), TIME_FORMAT_STRING);
        clickButton("Save");
    }

    @LogMethod
    protected void primeCaches()
    {
        beginAt(WebTestHelper.buildURL("ehr", getContainerPath(), "primeDataEntryCache"));
        waitAndClickAndWait(Locator.lkButton("OK"));

        beginAt(WebTestHelper.buildURL("ehr", getContainerPath(), "cacheLivingAnimals"));
        waitAndClick(WAIT_FOR_JAVASCRIPT, Locator.lkButton("OK"), WAIT_FOR_PAGE * 4);
    }

    @LogMethod
    protected void setEHRModuleProperties(ModulePropertyValue... extraProps)
    {
        //set dummy values first, to test the admin UI
        ModulePropertyValue dummyValue = new ModulePropertyValue("EHR", "/" +  getProjectName(), "EHRStudyContainer", "/fakeContainer");
        setModuleProperties(Arrays.asList(dummyValue));

        List<ModulePropertyValue> props = new ArrayList<>();
        props.add(new ModulePropertyValue("EHR", "/" + getProjectName(), "EHRStudyContainer", "/" + getContainerPath()));
        props.add(new ModulePropertyValue("EHR", "/" + getProjectName(), "EHRAdminUser", DATA_ADMIN._email));
        props.add(new ModulePropertyValue("EHR", "/" + getProjectName(), "DefaultAnimalHistoryReport", "snapshot"));
        props.add(new ModulePropertyValue("EHR", "/" + getProjectName(), "EHRShowDataEntryTooltips", "false"));

        if (extraProps != null)
            props.addAll(Arrays.asList(extraProps));

        goToProjectHome();
        setModuleProperties(props);
    }

    @LogMethod
    protected void populateHardTableRecords() throws Exception
    {
        log("Inserting initial records into EHR hard tables");

        //verify delete first
        deleteHardTableRecords();

        //then do the inserts
        populateProtocolRecords();
        populateProjectRecords();
        populateRoomRecords();
    }

    @LogMethod
    protected void populateProtocolRecords() throws Exception
    {
        InsertRowsCommand insertCmd = new InsertRowsCommand("ehr", "protocol");

        Map<String,Object> rowMap = new HashMap<>();
        rowMap.put("protocol", PROTOCOL_ID);
        rowMap.put("inves", INVES_ID);
        insertCmd.addRow(rowMap);
        rowMap = new HashMap<>();
        rowMap.put("protocol", DUMMY_PROTOCOL);
        rowMap.put("inves", DUMMY_INVES);
        insertCmd.addRow(rowMap);

        insertCmd.execute(createDefaultConnection(), getContainerPath());
    }

    @LogMethod
    protected void populateProjectRecords() throws Exception
    {
        InsertRowsCommand insertCmd = new InsertRowsCommand("ehr", "project");

        Map<String,Object> rowMap = new HashMap<>();
        rowMap.put("project", PROTOCOL_PROJECT_ID);
        rowMap.put("name", PROTOCOL_PROJECT_ID);
        rowMap.put("protocol", PROTOCOL_ID);
        rowMap.put("account", ACCOUNT_ID_1);
        insertCmd.addRow(rowMap);

        rowMap = new HashMap<>();
        rowMap.put("project", PROJECT_ID);
        rowMap.put("name", PROJECT_ID);
        rowMap.put("protocol", DUMMY_PROTOCOL);
        rowMap.put("account", ACCOUNT_ID_2);
        rowMap.put("research", true);
        insertCmd.addRow(rowMap);

        insertCmd.execute(createDefaultConnection(), getContainerPath());
    }

    @LogMethod
    protected void populateRoomRecords() throws Exception
    {
        InsertRowsCommand insertCmd = new InsertRowsCommand("ehr_lookups", "rooms");
        Map<String,Object> rowMap = new HashMap<>();
        rowMap.put("room", ROOM_ID);
        rowMap.put("housingType", 1);
        rowMap.put("housingCondition", 1);
        insertCmd.addRow(rowMap);

        rowMap = new HashMap<>();
        rowMap.put("room", ROOM_ID2);
        rowMap.put("housingType", 1);
        rowMap.put("housingCondition", 1);
        insertCmd.addRow(rowMap);

        insertCmd.execute(createDefaultConnection(), getContainerPath());
    }

    protected void deleteIfNeeded(String schemaName, String queryName, Map<String, Object> map, String pkName) throws IOException, CommandException
    {
        Connection cn = createDefaultConnection();

        SelectRowsCommand selectCmd = new SelectRowsCommand(schemaName, queryName);
        selectCmd.addFilter(new Filter(pkName, map.get(pkName)));
        SelectRowsResponse srr = selectCmd.execute(cn, getContainerPath());

        if (srr.getRowCount().intValue() > 0)
        {
            DeleteRowsCommand deleteCmd = new DeleteRowsCommand(schemaName, queryName);
            deleteCmd.addRow(map);
            deleteCmd.execute(cn, getContainerPath());
        }
    }

    @LogMethod
    protected void deleteHardTableRecords() throws CommandException, IOException
    {
        log("Deleting initial records from EHR hard tables");
        deleteRoomRecords();
    }

    @LogMethod
    protected  void deleteRoomRecords() throws CommandException, IOException
    {
    }

    protected void assertNoErrorText()
    {
        String[] texts = new String[]{" error", "Error", "ERROR", "failed", "Failed", "Invalid", "invalid"};
        String visibleText = findVisibleText(texts);
        assertNull("Error text found: " + visibleText, visibleText);
    }

    /**
     * Checks if any text is visible on the page
     * @param texts Exact, case-sensitive strings to check for
     * @return The first string among texts if any are found; null if none are found
     */
    public String findVisibleText(String... texts)
    {
        if(texts==null || texts.length == 0)
            return null;

        String source = getBodyText();

        for (String text : texts)
        {
            text = text.replace("&", "&amp;");
            text = text.replace("<", "&lt;");
            text = text.replace(">", "&gt;");
            if (source.contains(text))
                return text;
        }
        return null;
    }

    @LogMethod
    protected void defineQCStates()
    {
        log("Define QC states for EHR study");

        beginAt(getContainerPath() + "/ehr-ensureQCStates.view");
        clickButton("OK");
    }

    @LogMethod
    protected void createUsersandPermissions()
    {
        enableEmailRecorder();

        _userHelper.createUser(DATA_ADMIN.getEmail(), false);
        _userHelper.createUser(REQUESTER.getEmail(), true, true);
        _userHelper.createUser(BASIC_SUBMITTER.getEmail(), true, true);
        _userHelper.createUser(FULL_SUBMITTER.getEmail(), true, true);
        _userHelper.createUser(FULL_UPDATER.getEmail(), true, true);
        _userHelper.createUser(REQUEST_ADMIN.getEmail(), true, true);
        _userHelper.createUser(PATHOLOGY_REPORT.getEmail(), true, true);
        _userHelper.createUser(NON_PATHOLOGY_REPORT.getEmail(), true, true);
        _userHelper.createUser(INVESTIGATOR.getEmail(), true, true);
        _userHelper.createUser(INVESTIGATOR_PRINCIPAL.getEmail(), true, true);
        _userHelper.createUser(VET.getEmail(), true, true);
        goToEHRFolder();

        _permissionsHelper.createPermissionsGroup(DATA_ADMIN.getGroup(), DATA_ADMIN.getEmail());
        _permissionsHelper.createPermissionsGroup(REQUESTER.getGroup(), REQUESTER.getEmail());
        _permissionsHelper.createPermissionsGroup(BASIC_SUBMITTER.getGroup(), BASIC_SUBMITTER.getEmail());
        _permissionsHelper.createPermissionsGroup(FULL_SUBMITTER.getGroup(), FULL_SUBMITTER.getEmail());
        _permissionsHelper.createPermissionsGroup(FULL_UPDATER.getGroup(), FULL_UPDATER.getEmail());
        _permissionsHelper.createPermissionsGroup(REQUEST_ADMIN.getGroup(), REQUEST_ADMIN.getEmail());
        _permissionsHelper.createPermissionsGroup(PATHOLOGY_REPORT.getGroup(), PATHOLOGY_REPORT.getEmail());
        _permissionsHelper.createPermissionsGroup(NON_PATHOLOGY_REPORT.getGroup(), NON_PATHOLOGY_REPORT.getEmail());
        _permissionsHelper.createPermissionsGroup(INVESTIGATOR.getGroup(), INVESTIGATOR.getEmail());
        _permissionsHelper.createPermissionsGroup(INVESTIGATOR_PRINCIPAL.getGroup(), INVESTIGATOR_PRINCIPAL.getEmail());
        _permissionsHelper.createPermissionsGroup(VET.getGroup(), VET.getEmail());

        if (!getContainerPath().equals(getProjectName()))
            _permissionsHelper.uncheckInheritedPermissions();

        _permissionsHelper.setPermissions(DATA_ADMIN.getGroup(), "EHR Data Entry");
        _permissionsHelper.setPermissions(DATA_ADMIN.getGroup(),PermissionsHelper.FOLDER_ADMIN_ROLE);
        _permissionsHelper.setPermissions(REQUESTER.getGroup(), "EHR Data Entry");
        _permissionsHelper.setPermissions(BASIC_SUBMITTER.getGroup(), "EHR Data Entry");
        _permissionsHelper.setPermissions(FULL_SUBMITTER.getGroup(), "EHR Data Entry");
        _permissionsHelper.setPermissions(FULL_UPDATER.getGroup(), "EHR Data Entry");
        _permissionsHelper.setPermissions(REQUEST_ADMIN.getGroup(), "EHR Data Entry");
        _permissionsHelper.setPermissions(VET.getGroup(), "EHR Veterinarian");

        _permissionsHelper.setPermissions(REQUESTER.getGroup(), "EHR Requestor");
        _permissionsHelper.setPermissions(REQUEST_ADMIN.getGroup(), "EHR Request Admin");
        _permissionsHelper.setPermissions(PATHOLOGY_REPORT.getGroup(), READER_ROLE);
        _permissionsHelper.setPermissions(NON_PATHOLOGY_REPORT.getGroup(), READER_ROLE);
        _permissionsHelper.setPermissions(INVESTIGATOR.getGroup(), "EHR Requestor");
        _permissionsHelper.setPermissions(INVESTIGATOR_PRINCIPAL.getGroup(), READER_ROLE);

        //this is slow, so dont set passwords unless subclasses need it
        if (doSetUserPasswords())
        {
            setEhrUserPasswords();
        }
    }

    protected boolean doSetUserPasswords()
    {
        return false;
    }

    protected final void goToEHRFolder()
    {
        beginAt(buildURL("project", getContainerPath(), "begin"));
    }

    protected void setupStudyPermissions()
    {
        goToEHRFolder();
        goToManageStudy();
        clickAndWait(Locator.linkWithText("Manage Security"));

        setFormElement(Locator.name("fileUpload"), getStudyPolicyXML());
        clickButton("Import");
    }
    protected void setSeeUserAndGroupDetailsPermission(String userName)
    {
        goToSitePermissions();
        _permissionsHelper.setUserPermissions(userName,"See User and Group Details");
    }

    protected File getStudyPolicyXML()
    {
        return TestFileUtils.getSampleData("ehrTestStudyPolicy.xml");
    }

    protected EHRClientAPIHelper getApiHelper()
    {
        if (Thread.interrupted())
            throw new RuntimeException("Test thread has been terminated");
        return new EHRClientAPIHelper(this, getContainerPath());
    }

    protected JSONObject getExtraContext()
    {
        JSONObject extraContext = getApiHelper().getExtraContext();
        extraContext.remove("targetQC");
        extraContext.remove("isLegacyFormat");

        return extraContext;
    }

    @LogMethod
    private void setEhrUserPasswords()
    {
        setInitialPassword(DATA_ADMIN.getEmail());
        setInitialPassword(REQUESTER.getEmail());
        setInitialPassword(BASIC_SUBMITTER.getEmail());
        setInitialPassword(FULL_SUBMITTER.getEmail());
        setInitialPassword(FULL_UPDATER.getEmail());
        setInitialPassword(REQUEST_ADMIN.getEmail());
    }

    protected void validateDemographicsCache()
    {
        beginAt(WebTestHelper.buildURL("ehr", getContainerPath(), "cacheLivingAnimals", Map.of("validateOnly", "true")));
        waitAndClick(WAIT_FOR_JAVASCRIPT, Locator.lkButton("OK"), WAIT_FOR_PAGE * 4);
    }

    protected static final ArrayList<Permission> allowedActions = new ArrayList<>()
    {
        {
            // Data Admin - Users with this role are permitted to make any edits to datasets
            add(new Permission(EHRRole.DATA_ADMIN, EHRQCState.ABNORMAL, "insert"));
            add(new Permission(EHRRole.DATA_ADMIN, EHRQCState.COMPLETED, "insert"));
            add(new Permission(EHRRole.DATA_ADMIN, EHRQCState.DELETE_REQUESTED, "insert"));
            add(new Permission(EHRRole.DATA_ADMIN, EHRQCState.IN_PROGRESS, "insert"));
            add(new Permission(EHRRole.DATA_ADMIN, EHRQCState.REQUEST_APPROVED, "insert"));
            add(new Permission(EHRRole.DATA_ADMIN, EHRQCState.REQUEST_DENIED, "insert"));
            add(new Permission(EHRRole.DATA_ADMIN, EHRQCState.REQUEST_CANCELLED, "insert"));
            add(new Permission(EHRRole.DATA_ADMIN, EHRQCState.REQUEST_PENDING, "insert"));
            add(new Permission(EHRRole.DATA_ADMIN, EHRQCState.REQUEST_SAMPLE_DELIVERED, "insert"));
            add(new Permission(EHRRole.DATA_ADMIN, EHRQCState.REVIEW_REQUIRED, "insert"));
            add(new Permission(EHRRole.DATA_ADMIN, EHRQCState.SCHEDULED, "insert"));

            add(new Permission(EHRRole.DATA_ADMIN, EHRQCState.ABNORMAL, "update"));
            add(new Permission(EHRRole.DATA_ADMIN, EHRQCState.COMPLETED, "update"));
            add(new Permission(EHRRole.DATA_ADMIN, EHRQCState.DELETE_REQUESTED, "update"));
            add(new Permission(EHRRole.DATA_ADMIN, EHRQCState.IN_PROGRESS, "update"));
            add(new Permission(EHRRole.DATA_ADMIN, EHRQCState.REQUEST_APPROVED, "update"));
            add(new Permission(EHRRole.DATA_ADMIN, EHRQCState.REQUEST_DENIED, "update"));
            add(new Permission(EHRRole.DATA_ADMIN, EHRQCState.REQUEST_CANCELLED, "update"));
            add(new Permission(EHRRole.DATA_ADMIN, EHRQCState.REQUEST_PENDING, "update"));
            add(new Permission(EHRRole.DATA_ADMIN, EHRQCState.REQUEST_SAMPLE_DELIVERED, "update"));
            add(new Permission(EHRRole.DATA_ADMIN, EHRQCState.REVIEW_REQUIRED, "update"));
            add(new Permission(EHRRole.DATA_ADMIN, EHRQCState.SCHEDULED, "update"));

            add(new Permission(EHRRole.DATA_ADMIN, EHRQCState.ABNORMAL, "delete"));
            add(new Permission(EHRRole.DATA_ADMIN, EHRQCState.COMPLETED, "delete"));
            add(new Permission(EHRRole.DATA_ADMIN, EHRQCState.DELETE_REQUESTED, "delete"));
            add(new Permission(EHRRole.DATA_ADMIN, EHRQCState.IN_PROGRESS, "delete"));
            add(new Permission(EHRRole.DATA_ADMIN, EHRQCState.REQUEST_APPROVED, "delete"));
            add(new Permission(EHRRole.DATA_ADMIN, EHRQCState.REQUEST_DENIED, "delete"));
            add(new Permission(EHRRole.DATA_ADMIN, EHRQCState.REQUEST_CANCELLED, "delete"));
            add(new Permission(EHRRole.DATA_ADMIN, EHRQCState.REQUEST_PENDING, "delete"));
            add(new Permission(EHRRole.DATA_ADMIN, EHRQCState.REQUEST_SAMPLE_DELIVERED, "delete"));
            add(new Permission(EHRRole.DATA_ADMIN, EHRQCState.REVIEW_REQUIRED, "delete"));
            add(new Permission(EHRRole.DATA_ADMIN, EHRQCState.SCHEDULED, "delete"));

            //for the purpose of tests, full updater is essentially the save as data admin.  they just lack admin privs, which we dont really test
            add(new Permission(EHRRole.FULL_UPDATER, EHRQCState.ABNORMAL, "insert"));
            add(new Permission(EHRRole.FULL_UPDATER, EHRQCState.COMPLETED, "insert"));
            add(new Permission(EHRRole.FULL_UPDATER, EHRQCState.DELETE_REQUESTED, "insert"));
            add(new Permission(EHRRole.FULL_UPDATER, EHRQCState.IN_PROGRESS, "insert"));
            add(new Permission(EHRRole.FULL_UPDATER, EHRQCState.REQUEST_APPROVED, "insert"));
            add(new Permission(EHRRole.FULL_UPDATER, EHRQCState.REQUEST_DENIED, "insert"));
            add(new Permission(EHRRole.FULL_UPDATER, EHRQCState.REQUEST_CANCELLED, "insert"));
            add(new Permission(EHRRole.FULL_UPDATER, EHRQCState.REQUEST_PENDING, "insert"));
            add(new Permission(EHRRole.FULL_UPDATER, EHRQCState.REQUEST_SAMPLE_DELIVERED, "insert"));
            add(new Permission(EHRRole.FULL_UPDATER, EHRQCState.REVIEW_REQUIRED, "insert"));
            add(new Permission(EHRRole.FULL_UPDATER, EHRQCState.SCHEDULED, "insert"));

            add(new Permission(EHRRole.FULL_UPDATER, EHRQCState.ABNORMAL, "update"));
            add(new Permission(EHRRole.FULL_UPDATER, EHRQCState.COMPLETED, "update"));
            add(new Permission(EHRRole.FULL_UPDATER, EHRQCState.DELETE_REQUESTED, "update"));
            add(new Permission(EHRRole.FULL_UPDATER, EHRQCState.IN_PROGRESS, "update"));
            add(new Permission(EHRRole.FULL_UPDATER, EHRQCState.REQUEST_APPROVED, "update"));
            add(new Permission(EHRRole.FULL_UPDATER, EHRQCState.REQUEST_DENIED, "update"));
            add(new Permission(EHRRole.FULL_UPDATER, EHRQCState.REQUEST_CANCELLED, "update"));
            add(new Permission(EHRRole.FULL_UPDATER, EHRQCState.REQUEST_PENDING, "update"));
            add(new Permission(EHRRole.FULL_UPDATER, EHRQCState.REQUEST_SAMPLE_DELIVERED, "update"));
            add(new Permission(EHRRole.FULL_UPDATER, EHRQCState.REVIEW_REQUIRED, "update"));
            add(new Permission(EHRRole.FULL_UPDATER, EHRQCState.SCHEDULED, "update"));

            add(new Permission(EHRRole.FULL_UPDATER, EHRQCState.ABNORMAL, "delete"));
            add(new Permission(EHRRole.FULL_UPDATER, EHRQCState.COMPLETED, "delete"));
            add(new Permission(EHRRole.FULL_UPDATER, EHRQCState.DELETE_REQUESTED, "delete"));
            add(new Permission(EHRRole.FULL_UPDATER, EHRQCState.IN_PROGRESS, "delete"));
            add(new Permission(EHRRole.FULL_UPDATER, EHRQCState.REQUEST_APPROVED, "delete"));
            add(new Permission(EHRRole.FULL_UPDATER, EHRQCState.REQUEST_DENIED, "delete"));
            add(new Permission(EHRRole.FULL_UPDATER, EHRQCState.REQUEST_CANCELLED, "delete"));
            add(new Permission(EHRRole.FULL_UPDATER, EHRQCState.REQUEST_PENDING, "delete"));
            add(new Permission(EHRRole.FULL_UPDATER, EHRQCState.REQUEST_SAMPLE_DELIVERED, "delete"));
            add(new Permission(EHRRole.FULL_UPDATER, EHRQCState.REVIEW_REQUIRED, "delete"));
            add(new Permission(EHRRole.FULL_UPDATER, EHRQCState.SCHEDULED, "delete"));

            // Requester - Users with this role are permitted to submit requests, but not approve them
            add(new Permission(EHRRole.REQUESTER, EHRQCState.REQUEST_PENDING, "insert"));
            add(new Permission(EHRRole.REQUESTER, EHRQCState.REQUEST_SAMPLE_DELIVERED, "insert"));
            add(new Permission(EHRRole.REQUESTER, EHRQCState.REQUEST_PENDING, "update"));
            add(new Permission(EHRRole.REQUESTER, EHRQCState.REQUEST_SAMPLE_DELIVERED, "update"));
            add(new Permission(EHRRole.REQUESTER, EHRQCState.REQUEST_DENIED, "insert"));
            add(new Permission(EHRRole.REQUESTER, EHRQCState.REQUEST_DENIED, "update"));
            add(new Permission(EHRRole.REQUESTER, EHRQCState.REQUEST_CANCELLED, "insert"));
            add(new Permission(EHRRole.REQUESTER, EHRQCState.REQUEST_CANCELLED, "update"));

            // Full Submitter - Users with this role are permitted to submit and approve records.  They cannot modify public data.
            add(new Permission(EHRRole.FULL_SUBMITTER, EHRQCState.ABNORMAL, "insert"));
            add(new Permission(EHRRole.FULL_SUBMITTER, EHRQCState.COMPLETED, "insert"));
            add(new Permission(EHRRole.FULL_SUBMITTER, EHRQCState.DELETE_REQUESTED, "insert"));
            add(new Permission(EHRRole.FULL_SUBMITTER, EHRQCState.IN_PROGRESS, "insert"));
            add(new Permission(EHRRole.FULL_SUBMITTER, EHRQCState.REQUEST_APPROVED, "insert"));
            add(new Permission(EHRRole.FULL_SUBMITTER, EHRQCState.REQUEST_DENIED, "insert"));
            add(new Permission(EHRRole.FULL_SUBMITTER, EHRQCState.REQUEST_CANCELLED, "insert"));
            add(new Permission(EHRRole.FULL_SUBMITTER, EHRQCState.REQUEST_PENDING, "insert"));
            add(new Permission(EHRRole.FULL_SUBMITTER, EHRQCState.REQUEST_SAMPLE_DELIVERED, "insert"));
            add(new Permission(EHRRole.FULL_SUBMITTER, EHRQCState.REVIEW_REQUIRED, "insert"));
            add(new Permission(EHRRole.FULL_SUBMITTER, EHRQCState.SCHEDULED, "insert"));

            add(new Permission(EHRRole.FULL_SUBMITTER, EHRQCState.ABNORMAL, "update"));
            add(new Permission(EHRRole.FULL_SUBMITTER, EHRQCState.DELETE_REQUESTED, "update"));
            add(new Permission(EHRRole.FULL_SUBMITTER, EHRQCState.IN_PROGRESS, "update"));
            add(new Permission(EHRRole.FULL_SUBMITTER, EHRQCState.REQUEST_APPROVED, "update"));
            add(new Permission(EHRRole.FULL_SUBMITTER, EHRQCState.REQUEST_DENIED, "update"));
            add(new Permission(EHRRole.FULL_SUBMITTER, EHRQCState.REQUEST_CANCELLED, "update"));
            add(new Permission(EHRRole.FULL_SUBMITTER, EHRQCState.REQUEST_PENDING, "update"));
            add(new Permission(EHRRole.FULL_SUBMITTER, EHRQCState.REQUEST_SAMPLE_DELIVERED, "update"));
            add(new Permission(EHRRole.FULL_SUBMITTER, EHRQCState.REVIEW_REQUIRED, "update"));
            add(new Permission(EHRRole.FULL_SUBMITTER, EHRQCState.SCHEDULED, "update"));

            add(new Permission(EHRRole.FULL_SUBMITTER, EHRQCState.IN_PROGRESS, "delete"));
            add(new Permission(EHRRole.FULL_SUBMITTER, EHRQCState.REQUEST_APPROVED, "delete"));
            add(new Permission(EHRRole.FULL_SUBMITTER, EHRQCState.REQUEST_DENIED, "delete"));
            add(new Permission(EHRRole.FULL_SUBMITTER, EHRQCState.REQUEST_CANCELLED, "delete"));
            add(new Permission(EHRRole.FULL_SUBMITTER, EHRQCState.REQUEST_PENDING, "delete"));
            add(new Permission(EHRRole.FULL_SUBMITTER, EHRQCState.REQUEST_SAMPLE_DELIVERED, "delete"));
            add(new Permission(EHRRole.FULL_SUBMITTER, EHRQCState.SCHEDULED, "delete"));

            // Basic Submitter - Users with this role are permitted to submit and edit non-public records, but cannot alter public ones
            add(new Permission(EHRRole.BASIC_SUBMITTER, EHRQCState.IN_PROGRESS, "insert"));
            add(new Permission(EHRRole.BASIC_SUBMITTER, EHRQCState.REVIEW_REQUIRED, "insert"));
            add(new Permission(EHRRole.BASIC_SUBMITTER, EHRQCState.REQUEST_PENDING, "insert"));
            add(new Permission(EHRRole.BASIC_SUBMITTER, EHRQCState.REQUEST_SAMPLE_DELIVERED, "insert"));
            add(new Permission(EHRRole.BASIC_SUBMITTER, EHRQCState.DELETE_REQUESTED, "insert"));
            //request approved: none
            add(new Permission(EHRRole.BASIC_SUBMITTER, EHRQCState.REQUEST_DENIED, "insert"));
            add(new Permission(EHRRole.BASIC_SUBMITTER, EHRQCState.REQUEST_CANCELLED, "insert"));
            add(new Permission(EHRRole.BASIC_SUBMITTER, EHRQCState.SCHEDULED, "insert"));

            add(new Permission(EHRRole.BASIC_SUBMITTER, EHRQCState.IN_PROGRESS, "update"));
            add(new Permission(EHRRole.BASIC_SUBMITTER, EHRQCState.REVIEW_REQUIRED, "update"));
            add(new Permission(EHRRole.BASIC_SUBMITTER, EHRQCState.REQUEST_PENDING, "update"));
            add(new Permission(EHRRole.BASIC_SUBMITTER, EHRQCState.REQUEST_SAMPLE_DELIVERED, "update"));
            add(new Permission(EHRRole.BASIC_SUBMITTER, EHRQCState.DELETE_REQUESTED, "update"));
            //request approved: none
            add(new Permission(EHRRole.BASIC_SUBMITTER, EHRQCState.REQUEST_DENIED, "update"));
            add(new Permission(EHRRole.BASIC_SUBMITTER, EHRQCState.REQUEST_CANCELLED, "update"));
            add(new Permission(EHRRole.BASIC_SUBMITTER, EHRQCState.SCHEDULED, "update"));

            add(new Permission(EHRRole.BASIC_SUBMITTER, EHRQCState.IN_PROGRESS, "delete"));

            // Request Admin is basically the same as Full Submitter, except they also have RequestAdmin Permission, which is not currently tested.  It is primarily used in UI
            add(new Permission(EHRRole.REQUEST_ADMIN, EHRQCState.ABNORMAL, "insert"));
            add(new Permission(EHRRole.REQUEST_ADMIN, EHRQCState.COMPLETED, "insert"));
            add(new Permission(EHRRole.REQUEST_ADMIN, EHRQCState.DELETE_REQUESTED, "insert"));
            add(new Permission(EHRRole.REQUEST_ADMIN, EHRQCState.IN_PROGRESS, "insert"));
            add(new Permission(EHRRole.REQUEST_ADMIN, EHRQCState.REQUEST_APPROVED, "insert"));
            add(new Permission(EHRRole.REQUEST_ADMIN, EHRQCState.REQUEST_DENIED, "insert"));
            add(new Permission(EHRRole.REQUEST_ADMIN, EHRQCState.REQUEST_CANCELLED, "insert"));
            add(new Permission(EHRRole.REQUEST_ADMIN, EHRQCState.REQUEST_PENDING, "insert"));
            add(new Permission(EHRRole.REQUEST_ADMIN, EHRQCState.REQUEST_SAMPLE_DELIVERED, "insert"));
            add(new Permission(EHRRole.REQUEST_ADMIN, EHRQCState.REVIEW_REQUIRED, "insert"));
            add(new Permission(EHRRole.REQUEST_ADMIN, EHRQCState.SCHEDULED, "insert"));

            add(new Permission(EHRRole.REQUEST_ADMIN, EHRQCState.ABNORMAL, "update"));
            add(new Permission(EHRRole.REQUEST_ADMIN, EHRQCState.DELETE_REQUESTED, "update"));
            add(new Permission(EHRRole.REQUEST_ADMIN, EHRQCState.IN_PROGRESS, "update"));
            add(new Permission(EHRRole.REQUEST_ADMIN, EHRQCState.REQUEST_APPROVED, "update"));
            add(new Permission(EHRRole.REQUEST_ADMIN, EHRQCState.REQUEST_DENIED, "update"));
            add(new Permission(EHRRole.REQUEST_ADMIN, EHRQCState.REQUEST_CANCELLED, "update"));
            add(new Permission(EHRRole.REQUEST_ADMIN, EHRQCState.REQUEST_PENDING, "update"));
            add(new Permission(EHRRole.REQUEST_ADMIN, EHRQCState.REQUEST_SAMPLE_DELIVERED, "update"));
            add(new Permission(EHRRole.REQUEST_ADMIN, EHRQCState.REVIEW_REQUIRED, "update"));
            add(new Permission(EHRRole.REQUEST_ADMIN, EHRQCState.SCHEDULED, "update"));

            add(new Permission(EHRRole.REQUEST_ADMIN, EHRQCState.IN_PROGRESS, "delete"));
            add(new Permission(EHRRole.REQUEST_ADMIN, EHRQCState.REQUEST_APPROVED, "delete"));
            add(new Permission(EHRRole.REQUEST_ADMIN, EHRQCState.REQUEST_DENIED, "delete"));
            add(new Permission(EHRRole.REQUEST_ADMIN, EHRQCState.REQUEST_CANCELLED, "delete"));
            add(new Permission(EHRRole.REQUEST_ADMIN, EHRQCState.REQUEST_PENDING, "delete"));
            add(new Permission(EHRRole.REQUEST_ADMIN, EHRQCState.REQUEST_SAMPLE_DELIVERED, "delete"));
            add(new Permission(EHRRole.REQUEST_ADMIN, EHRQCState.SCHEDULED, "delete"));
        }
    };

    public static class EHRUser
    {
        private final String _email;
        private final String _groupName;
        private final EHRRole _role;
        private Integer _userId = null;


        public EHRUser(String email, String groupName, EHRRole role)
        {
            _email = email;
            _groupName = groupName;
            _role = role;
        }

        public String getEmail()
        {
            return _email;
        }

        public Integer getUserId()
        {
            return _userId;
        }

        public void setUserId(Integer userId)
        {
            _userId = userId;
        }

        public String getGroup()
        {
            return _groupName;
        }

        public EHRRole getRole()
        {
            return _role;
        }

    }

    public static class Permission
    {
        EHRRole role;
        EHRQCState qcState;
        String action;
        public Permission(EHRRole role, EHRQCState qcState, String action)
        {
            this.role = role;
            this.qcState = qcState;
            this.action = action;
        }

        @Override
        public boolean equals(Object other)
        {
            return other.getClass().equals(Permission.class) &&
                    this.role == ((Permission)other).role &&
                    this.qcState == ((Permission)other).qcState &&
                    this.action.equals(((Permission)other).action);
        }
    }

    public enum EHRRole
    {
        DATA_ADMIN ("EHR Data Admin"),
        REQUESTER ("EHR Requestor"),
        BASIC_SUBMITTER ("EHR Basic Submitter"),
        FULL_SUBMITTER ("EHR Full Submitter"),
        FULL_UPDATER ("EHR Full Updater"),
        REQUEST_ADMIN ("EHR Request Admin"),
        VETERINARIAN("EHR Veterinarian");

        private final String name;

        EHRRole (String name)
        {this.name = name;}
        public String toString()
        {return name;}
    }

    public enum EHRQCState
    {
        ABNORMAL("Abnormal", "Value is abnormal", true),
        COMPLETED("Completed", "Data has been approved for public release", true),
        DELETE_REQUESTED("Delete Requested", "Records are requested to be deleted", true),
        IN_PROGRESS("In Progress", "Draft Record, not public", false),
        REQUEST_APPROVED("Request: Approved", "Request has been approved", true),
        REQUEST_DENIED("Request: Denied", "Request has been denied", true),
        REQUEST_CANCELLED("Request: Cancelled", "Request has been cancelled", true),
        REQUEST_PENDING("Request: Pending", "Part of a request that has not been approved", false),
        REQUEST_SAMPLE_DELIVERED("Request: Sample Delivered", "Request where the sample is delivered", false),
        REVIEW_REQUIRED("Review Required", "Review is required prior to public release", false),
        SCHEDULED("Scheduled", "Record is scheduled, but not performed", true);

        public final String label;
        public final String description;
        public final boolean publicData;

        EHRQCState(String label, String description, boolean publicData)
        {
            this.label = label;
            this.description = description;
            this.publicData = publicData;
        }
    }

    /** Waits for the form to stop reporting anything, so a submit does not race a stale error summary. */
    protected void waitForFormValidationToClear()
    {
        // The summary heading is a container of its own, so a locator finds it without reading the whole page's text
        Locator summary = Locator.tagContainingText("div", FORM_ERROR_SUMMARY);
        waitForValidationToClear(FORM_ERROR_SUMMARY, () -> summary.existsIn(getDriver()), FORM_ERROR_SUMMARY_TIMEOUT);
    }

    /** Waits out any server validation already in flight, so a later edit's result cannot be undone by an earlier response landing after it. */
    protected void waitForFormValidationToSettle()
    {
        waitFor(this::isFormValidationQuiet, "Form validation did not settle", WAIT_FOR_JAVASCRIPT);
    }

    /** Sets a field by label; dates as yyyy-MM-dd. */
    protected void setBoundFieldValue(String section, String fieldLabel, String value)
    {
        Ext4FieldRef field = _helper.getExt4FieldForFormSection(section, fieldLabel);
        Assert.assertNotNull("No '" + fieldLabel + "' field in section '" + section + "'", field);
        setBoundFieldValue(field, value, "Y-m-d");
    }

    /**
     * DataBind copies a field into its record 100 ms after a change, and a validation response landing in between writes the record's old value back, so set it until the record keeps it.
     * @param extDateFormat Ext format that a date field's value is given in
     */
    protected void setBoundFieldValue(Ext4FieldRef field, String value, String extDateFormat)
    {
        AtomicBoolean retry = new AtomicBoolean();
        waitFor(() -> {
            waitForFormValidationToSettle();
            if (value.equals(field.getFnEval(BOUND_VALUE_SCRIPT, extDateFormat)))
                return true;
            // A focused field isn't reverted with its record, and setValue to the value it shows fires no change, so clear it first
            field.getFnEval((retry.get() ? "this.setValue(null);" : "") + "this.setValue(arguments[0]);", value);
            retry.set(true);
            // Re-setting before DataBind's buffered change lands would restart its buffer
            sleep(DATA_BIND_BUFFER);
            return false;
        }, "'" + field.getEval("fieldLabel") + "' did not keep its value: " + value, WAIT_FOR_JAVASCRIPT);
    }

    /** A click on a button disabled by in-flight validation is dropped, and an edit's validation starts only after DataBind's buffer, so click until the window opens. */
    protected Window<?> clickDataEntryButtonForWindow(String buttonText, String windowTitle)
    {
        Locator enabledButton = _helper.getDataEntryButton(buttonText).withoutClass("x4-item-disabled");
        Window.WindowFinder windowFinder = new Window.WindowFinder(getDriver()).withTitle(windowTitle);
        waitFor(() -> {
            waitForFormValidationToSettle();
            WebElement button = enabledButton.findElementOrNull(getDriver());
            if (button != null)
                button.click();
            return waitFor(() -> windowFinder.findOrNull() != null, WINDOW_AFTER_CLICK_TIMEOUT);
        }, "'" + buttonText + "' did not open '" + windowTitle + "'", WAIT_FOR_PAGE);
        return windowFinder.find();
    }

    protected void openDataEntryForm(String formLink)
    {
        EnterDataPage.beginAt(this, getContainerPath());
        waitAndClickAndWait(Locator.linkWithText(formLink));
    }

    protected void submitForm(String buttonText, String windowTitle)
    {
        submitForm(buttonText, windowTitle, true);
    }

    protected void submitForm(String buttonText, String windowTitle, boolean expectNavigation)
    {
        waitForFormValidationToClear();
        _helper.submitForm(buttonText, windowTitle, expectNavigation);
    }

    protected void verifyRowCreated(String schema, String query, String animalId, int rowCount)
    {
        goToSchemaBrowser();
        DataRegionTable table = viewQueryData(schema, query);
        table.setFilter("Id", "Equals", animalId);
        Assert.assertEquals("Record not created in " + schema + "." + query, rowCount, table.getDataRowCount());
    }

    /**
     * Waits for the form to report a validation message, re-running server-side validation once if it does not. A
     * validation response clears the records' server errors before checking whether it is stale, so a message a newer
     * response raised can show and then vanish when an older one lands after it.
     */
    protected void waitForValidationToReport(String message)
    {
        BooleanSupplier reported = () -> isTextPresent(message);
        if (waitForValidationToSettleWith(reported, WAIT_FOR_JAVASCRIPT))
            return;

        log("Form did not settle reporting '" + message + "', re-validating");
        if (!revalidateForm())
            Assert.fail("Form did not report, and offers no Re-Validate to raise it: " + message);

        if (!waitForValidationToSettleWith(reported, WAIT_FOR_JAVASCRIPT))
            Assert.fail("Form did not report after re-validating: " + message);
    }

    /**
     * Waits for a validation message to clear, re-running server-side validation once if it does not. A value can be
     * accepted at the field while the form's error summary still lists it, which the form itself handles by pointing
     * the user at More Actions -> Re-Validate.
     */
    protected void waitForValidationToClear(String message)
    {
        waitForValidationToClear(message, WAIT_FOR_JAVASCRIPT);
    }

    /** @see #waitForValidationToClear(String) */
    protected void waitForValidationToClear(String message, int timeout)
    {
        // A message spans the error summary's label and text containers, so only the page's own text holds all of it
        waitForValidationToClear(message, () -> isTextPresent(message), timeout);
    }

    private void waitForValidationToClear(String message, BooleanSupplier reported, int timeout)
    {
        if (waitForValidationToSettleWithout(reported, timeout))
            return;

        log("Form kept reporting '" + message + "', re-validating");
        if (!revalidateForm())
            Assert.fail("Form kept reporting, and offers no Re-Validate to clear it: " + message);

        if (!waitForValidationToSettleWithout(reported, timeout))
            Assert.fail("Form kept reporting after re-validating: " + message);
    }

    private boolean waitForValidationToSettleWithout(BooleanSupplier reported, int timeout)
    {
        return waitForValidationToSettleWith(() -> !reported.getAsBoolean(), timeout);
    }

    /**
     * Waits for the form to go quiet with the summary in the given state. DataEntryErrorPanel repaints on a buffered
     * event rather than when the validation response lands, so the summary trails the form's actual state by up to a
     * second: a message can read as absent before validation has reported it, and read as present after the value
     * that raised it was accepted. Neither is worth acting on, so require the form quiet and the state reached, then
     * re-check after the repaint window to confirm it survives.
     */
    private boolean waitForValidationToSettleWith(BooleanSupplier settled, int timeout)
    {
        return waitFor(() -> {
            if (!isFormValidationQuiet() || !settled.getAsBoolean())
                return false;

            sleep(ERROR_PANEL_REPAINT_BUFFER);
            return isFormValidationQuiet() && settled.getAsBoolean();
        }, timeout);
    }

    /**
     * Whether the form has finished reporting: no server validation outstanding (StoreCollection's own request count)
     * and no open grid editor. An open editor counts because DataEntryErrorPanel skips the repaint entirely while one
     * is up, leaving the summary at its pre-edit contents.
     *
     * <p>Not quiet when the form's scripting is not on the page. Callers reach this mid-navigation, and a wait that
     * cannot yet tell has to keep polling rather than read the silence as a form that is done.
     */
    private boolean isFormValidationQuiet()
    {
        Object quiet = executeScript("if (typeof Ext4 === 'undefined') return null;" +
                "var panel = Ext4.ComponentQuery.query('ehr-dataentrypanel')[0];" +
                "if (!panel || !panel.storeCollection) return null;" +
                "return panel.storeCollection.validationRequestsInFlight === 0 && !panel.isEditing();");

        return Boolean.TRUE.equals(quiet);
    }

    /**
     * More Actions -> Re-Validate: re-runs server-side validation on every record in the form. Not every form offers
     * it, so report that rather than failing on the missing menu item and burying the message that would not clear.
     *
     * @return whether validation was re-run
     */
    private boolean revalidateForm()
    {
        // Only a form that has been churning for a full timeout gets here, so wait the toolbar out: a button that has
        // simply not rendered yet must not read as a form without the feature
        WebElement moreActions = _helper.getDataEntryButton("More Actions").waitForElement(getDriver(), WAIT_FOR_JAVASCRIPT);
        scrollIntoView(moreActions);
        _ext4Helper.openMenu(moreActions);

        WebElement revalidate = Ext4Helper.Locators.menuItem("Re-Validate").notHidden().findElementOrNull(getDriver());
        if (revalidate == null)
        {
            log("Form offers no Re-Validate");
            return false;
        }

        revalidate.click();
        return true;
    }

    protected void setupNotificationService()
    {
        //set general settings
        beginAt(WebTestHelper.buildURL("ldk", getContainerPath(),"notificationAdmin"));
        _helper.waitForCmp("field[fieldLabel='Notification User']");
        Ext4FieldRef.getForLabel(this, "Notification User").setValue(PasswordUtil.getUsername());
        Ext4FieldRef.getForLabel(this, "Reply Email").setValue("fakeEmail@fakeDomain.test");
        Ext4CmpRef btn = _ext4Helper.queryOne("button[text='Save']", Ext4CmpRef.class);
        btn.waitForEnabled();
        waitAndClick(Ext4Helper.Locators.ext4Button("Save"));
        waitForElement(Ext4Helper.Locators.window("Success"));
        waitAndClickAndWait(Ext4Helper.Locators.ext4Button("OK"));
    }

    /**
     * @deprecated Use {@link AnimalHistoryPage#searchSingleAnimal(String)} or {@link AnimalHistoryPage#selectMultiAnimalSearch()} (String)}
     * or a PRC specific subclass
     */
    @Deprecated
    protected Ext4FieldRef getAnimalHistorySubjField()
    {
        Ext4CmpRef.waitForComponent(this, "#subjArea");
        return _ext4Helper.queryOne("#subjArea", Ext4FieldRef.class);
    }
}
