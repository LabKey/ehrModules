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
package org.labkey.test.util.ehr;

import org.apache.commons.lang3.tuple.Pair;
import org.jetbrains.annotations.NotNull;
import org.labkey.test.BaseWebDriverTest;
import org.labkey.test.Locator;
import org.labkey.test.Locators;
import org.labkey.test.components.ext4.Window;
import org.labkey.test.pages.ehr.ParticipantViewPage;
import org.labkey.test.tests.ehr.AbstractEHRTest;
import org.labkey.test.util.Ext4Helper;
import org.labkey.test.util.TestLogger;
import org.labkey.test.util.ext4cmp.Ext4CmpRef;
import org.labkey.test.util.ext4cmp.Ext4FieldRef;
import org.labkey.test.util.ext4cmp.Ext4GridRef;
import org.openqa.selenium.NoSuchElementException;
import org.openqa.selenium.TimeoutException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebDriverException;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedCondition;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

import java.text.SimpleDateFormat;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.labkey.test.BaseWebDriverTest.WAIT_FOR_JAVASCRIPT;
import static org.labkey.test.BaseWebDriverTest.WAIT_FOR_PAGE;
import static org.labkey.test.util.TestLogger.increaseIndent;
import static org.labkey.test.util.TestLogger.log;

public class EHRTestHelper
{
    private final BaseWebDriverTest _test;

    public EHRTestHelper(BaseWebDriverTest test)
    {
        _test = test;
    }

    public void selectDataEntryRecord(String query, String Id, boolean keepExisting)
    {
        _test._extHelper.selectExtGridItem("Id", Id, -1, "ehr-" + query + "-records-grid", keepExisting);
        if(!keepExisting)
            _test.waitForElement(Locator.xpath("//div[@id='Id']/a[text()='"+Id+"']"), BaseWebDriverTest.WAIT_FOR_JAVASCRIPT);
    }

    public void clickVisibleButton(String text)
    {
        _test.click(Locator.xpath("//button[text()='" + text + "' and " + AbstractEHRTest.VISIBLE + " and not(contains(@class, 'x-hide-display'))]"));
    }

    public void setDataEntryFieldInTab(String tabName, String fieldName, String value)
    {
        value += "\t"; //force blur event
        _test.log("setting data entry field: " + fieldName);
        _test.setFormElement(Locator.xpath("//div[./div/span[text()='" + tabName + "']]//*[(self::input or self::textarea) and @name='" + fieldName + "']"), value);
        _test.log("finished setting data entry field: " + fieldName);
        _test.sleep(100);
    }

    public void setDataEntryField(String fieldName, String value)
    {
        value += "\t"; //force blur event
        _test.setFormElement(Locator.name(fieldName), value);
        _test.sleep(100);
    }

    public void waitForCmp(final String query)
    {
        _test.waitFor(() -> null != _test._ext4Helper.queryOne(query, Ext4CmpRef.class),
                "Component did not appear for query: " + query, WAIT_FOR_JAVASCRIPT);
    }

    public Boolean waitForElementWithValue(final BaseWebDriverTest test, final String name, final String value, final int msTimeout)
    {
        final Locator l = Locator.name(name);
        long secTimeout = msTimeout / 1000;
        secTimeout = secTimeout > 0 ? secTimeout : 1;
        WebDriverWait wait = new WebDriverWait(test.getDriver(), Duration.ofSeconds(secTimeout));
        try
        {
            return wait.until(new ExpectedCondition<>()
            {
                @Override
                public Boolean apply(WebDriver d)
                {
                    return value.equals(test.getFormElement(l));
                }
            });
        }
        catch (TimeoutException ex)
        {
            throw new NoSuchElementException("Timeout waiting for element [" + secTimeout + "sec]: " + l.getLoggableDescription());
        }
    }

    //helpers for Ext4 data entry
    public void goToTaskForm(String name)
    {
        goToTaskForm(name, true);
    }

    public void goToTaskForm(String name, boolean waitForSaveBtnEnabled)
    {
        goToTaskForm(name, "Save Draft", waitForSaveBtnEnabled);
    }

    public void goToTaskForm(String name, String waitButtonName, boolean waitForSaveBtnEnabled)
    {
        _test.goToProjectHome();
        _test.waitAndClickAndWait(Locator.tagContainingText("a", "Enter Data"));
        _test.waitAndClick(Locator.tagContainingText("a", "Enter New Data"));  //click tab
        _test.waitForElement(Locator.tagContainingText("span", "Colony Management:"));  //proxy for list loading
        _test.waitAndClick(WAIT_FOR_PAGE, Locator.tagContainingText("a", name).withClass("labkey-text-link"), WAIT_FOR_PAGE);

        _test.waitForElement(Ext4Helper.Locators.ext4Button(waitButtonName), WAIT_FOR_PAGE * 2);
        Ext4CmpRef saveBtn = _test._ext4Helper.queryOne("button[text='" + waitButtonName + "']", Ext4CmpRef.class);

        if (waitForSaveBtnEnabled)
            saveBtn.waitForEnabled();
    }

    public Ext4FieldRef getExt4FieldForFormSection(String sectionTitle, String fieldLabel)
    {
        return _test._ext4Helper.queryOne("panel[title='" + sectionTitle + "'] [fieldLabel='" + fieldLabel + "']", Ext4FieldRef.class);
    }

    public Ext4GridRef getExt4GridForFormSection(String sectionTitle)
    {
        String query = "panel[title='" + sectionTitle + "']";
        Ext4CmpRef.waitForComponent(_test, query);
        Ext4GridRef grid = _test._ext4Helper.queryOne(query, Ext4GridRef.class);
        if (grid != null)
        {
            grid.expand();
            grid.setClicksToEdit(1);
        }

        return grid;
    }

    public Locator.XPathLocator getDataEntryButton(String text)
    {
        return Ext4Helper.Locators.ext4Button(text).withClass("ehr-dataentrybtn");
    }

    public void addRecordToGrid(Ext4GridRef grid)
    {
        addRecordToGrid(grid, "Add");
    }

    public void addBatchToGrid(Ext4GridRef grid)
    {
        grid.clickTbarButton("Add Batch");
    }

    public void deleteSelectedFromGrid(Ext4GridRef grid)
    {
        grid.clickTbarButton("Delete Selected");
    }

    public void addRecordToGrid(Ext4GridRef grid, String btnLabel)
    {
        int count = grid.getRowCount();
        grid.clickTbarButton(btnLabel);
        grid.waitForRowCount(count + 1);
        grid.cancelEdit();
        _test.sleep(200);
    }

    public void clickExt4WindowBtn(String title, String label)
    {
        _test.waitForElement(Ext4Helper.Locators.window(title));
        _test.waitAndClick(Locator.tag("div").withClass("x4-window").notHidden().append(Ext4Helper.Locators.ext4Button(label)));
    }

    public void applyTemplate(Ext4GridRef grid, String templateName, boolean bulkEdit, Date date)
    {
        _test.sleep(2000);
        grid.clickTbarButton("Templates");

        _test.waitAndClick(Ext4Helper.Locators.menuItem("Templates").notHidden());
        _test.click(Ext4Helper.Locators.menuItem("Apply Template").notHidden());

        _test.waitForElement(Ext4Helper.Locators.window("Apply Template"));
        _test._ext4Helper.selectComboBoxItem("Template Name:",templateName);

        if (date != null)
        {
            SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd");
            SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm");
            _test._ext4Helper.queryOne("window datefield", Ext4FieldRef.class).setValue(dateFormat.format(date));
            _test._ext4Helper.queryOne("window timefield", Ext4FieldRef.class).setValue(timeFormat.format(date));
        }

        if (bulkEdit)
        {
            Ext4FieldRef.getForLabel(_test, "Bulk Edit Before Applying").setChecked(true);
            _test.waitAndClick(Ext4Helper.Locators.ext4Button("Submit"));
            _test.waitForElement(Ext4Helper.Locators.window("Bulk Edit"));
        }
        else
        {
            _test.waitAndClick(Ext4Helper.Locators.ext4Button("Submit"));
        }
    }

    public Locator.XPathLocator openBulkEdit(Ext4GridRef grid)
    {
        grid.clickTbarButton("More Actions");
        _test.waitAndClick(Locator.tag("span").withText("Bulk Edit"));
        Locator.XPathLocator bulkEditWindow = Ext4Helper.Locators.window("Bulk Edit");
        _test.waitForElement(bulkEditWindow);
        return bulkEditWindow;
    }

    // This method toggles the bulk edit field that CONTAINS the label parameter in the label
    public void toggleBulkEditField(String label)
    {
        Locator.XPathLocator l = Ext4Helper.Locators.window("Bulk Edit").append(Locator.tagContainingText("label", label + ":").withClass("x4-form-item-label"));
        _test.shortWait().until(ExpectedConditions.numberOfElementsToBe(l, 1)).getFirst().click();
        _test.waitForElement(l.enabled());
    }

    // This method toggles the bulk edit field that has the exact label
    public void toggleBulkEditExactField(String label)
    {
        Locator.XPathLocator l = Ext4Helper.Locators.window("Bulk Edit").append(Locator.tagWithText("label", label + ":").withClass("x4-form-item-label"));
        _test.shortWait().until(ExpectedConditions.numberOfElementsToBe(l, 1)).getFirst().click();
        _test.waitForElement(l.enabled());
    }

    public void discardForm()
    {
        WebElement dataEntryButton = getDataEntryButton("More Actions").findElement(_test.getDriver());
        _test.scrollIntoView(dataEntryButton);
        _test._ext4Helper.clickExt4MenuButton(false, dataEntryButton, false, "Discard");
        _test.waitAndClickAndWait(Ext4Helper.Locators.windowButton("Discard Form", "Yes"));

        _test.waitForElement(Locator.tagWithText("a", "Enter New Data"));
    }

    public void lockForm()
    {
        Locator.XPathLocator lockBtn = Ext4Helper.Locators.ext4Button("Lock Entry");
        Locator.XPathLocator unlockBtn = Ext4Helper.Locators.ext4Button("Unlock Entry");
        try
        {
            log("Locking the entry");
            _test.waitForElement(lockBtn);
            lockBtn.findElement(_test.getDriver()).click();
            _test.waitForElementToDisappear(lockBtn);
            assertTrue("Entry did not lock", _test.isElementPresent(unlockBtn));
        }
        catch (NoSuchElementException e)
        {
            log("Form is already unlocked");
        }
    }

    public void submitFinalTaskForm()
    {
        submitForm("Submit Final", "Finalize", true);
    }

    public void submitForm(String buttonText, String windowTitle, boolean expectNavigation)
    {
        Locator submitBtn = Locator.linkWithText(buttonText);
        _test.shortWait().until(ExpectedConditions.elementToBeClickable(submitBtn));
        Window<?> msgWindow;
        try
        {
            submitBtn.findElement(_test.getDriver()).click();
            msgWindow = new Window.WindowFinder(_test.getDriver()).withTitleContaining(windowTitle).waitFor();
        }
        catch (NoSuchElementException e)
        {
            //retry
            BaseWebDriverTest.sleep(500);
            submitBtn.findElement(_test.getDriver()).click();
            msgWindow = new Window.WindowFinder(_test.getDriver()).withTitleContaining(windowTitle).waitFor();
        }
        // a successful save navigates to the form's success URL, but a refused one leaves the browser on the form,
        // so only the former can wait for a page load
        if (expectNavigation)
            msgWindow.clickButton("Yes");
        else
            msgWindow.clickButton("Yes", 0);
    }

    public void verifyAllReportTabs(ParticipantViewPage participantView)
    {
        verifyReportTabs(participantView, Collections.emptyMap());
    }

    public WebElement fillAnInputByName(String name, String value)
    {
        WebElement el = Locator.name(name).findElement(_test.getDriver());
        el.click();
        el.sendKeys(value);
        return el;
    }

    /**
     * Verify that the specified reports have no errors
     * @param participantView Should be on a participant view or animal history page with some animals selected
     * @param reportsByCategory Reports that should be verified, sorted by category. An empty Map means to verify all
     *                          reports in all categories. A category without any reports specified means to verify all
     *                          reports in that category.
     */
    public void verifyReportTabs(ParticipantViewPage participantView, @NotNull Map<String, Collection<String>> reportsByCategory)
    {
        List<String> errors = new ArrayList<>();
        Set<String> categoryLabels = reportsByCategory.keySet();
        Collection<ParticipantViewPage.CategoryTab> categoryTabs = new ArrayList<>();
        for (String categoryLabel : categoryLabels)
        {
            categoryTabs.add(participantView.findCategoryTab(categoryLabel));
        }
        if (categoryTabs.isEmpty())
            categoryTabs = participantView.findCategoryTabs().values();
        List<Pair<ParticipantViewPage.CategoryTab, ParticipantViewPage.ReportTab>> badReports = new ArrayList<>();
        for (ParticipantViewPage.CategoryTab categoryTab : categoryTabs)
        {
            log("Category: " + categoryTab.getLabel());
            increaseIndent();
            categoryTab.select();

            Collection<String> reportLabels = reportsByCategory.getOrDefault(categoryTab.getLabel(), Collections.emptyList());
            Collection<ParticipantViewPage.ReportTab> reportTabs = new ArrayList<>();
            for (String reportLabel : reportLabels)
            {
                reportTabs.add(participantView.findReportTab(reportLabel));
            }
            if (reportTabs.isEmpty())
                reportTabs = participantView.getReportTabsForSelectedCategory().values();

            for (ParticipantViewPage.ReportTab reportTab : reportTabs)
            {
                log("Report: " + reportTab);
                try
                {
                    reportTab.select();
                }
                catch(WebDriverException fail)
                {
                    throw new AssertionError("There appears to be an error in the report: " + reportTab.getLabel(), fail);
                }

                List<WebElement> errorEls = Locator.findElements(_test.getDriver(), Locators.labkeyError, Locator.css(".error"));
                if (!errorEls.isEmpty())
                {
                    List<String> errorTexts = _test.getTexts(errorEls);
                    if (!String.join("", errorTexts).trim().isEmpty())
                    {
                        errors.add("Error in: " + categoryTab + " - " + reportTab);
                        for (String errorText : errorTexts)
                        {
                            if (!errorText.trim().isEmpty())
                                errors.add("\t" + errorText.trim());
                        }

                        badReports.add(Pair.of(categoryTab, reportTab));
                    }
                }
            }

            TestLogger.decreaseIndent();
        }
        if (!errors.isEmpty())
        {
            try
            {
                badReports.getFirst().getLeft().select(); // select category tab
                badReports.getFirst().getRight().select(); // select report tab
            }
            finally
            {
                errors.addFirst("Error(s) in animal history report(s)");
                fail(String.join("\n", errors).replaceAll("\n+", "\n"));
            }
        }
    }
}

