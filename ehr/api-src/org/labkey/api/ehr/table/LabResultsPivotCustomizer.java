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

import org.apache.commons.collections4.MultiValuedMap;
import org.apache.commons.collections4.multimap.ArrayListValuedHashMap;
import org.apache.commons.lang3.StringUtils;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.Assert;
import org.junit.Test;
import org.labkey.api.data.AbstractTableInfo;
import org.labkey.api.data.ColumnInfo;
import org.labkey.api.data.DataColumn;
import org.labkey.api.data.RenderContext;
import org.labkey.api.data.TableCustomizer;
import org.labkey.api.data.TableInfo;
import org.labkey.api.query.FieldKey;
import org.labkey.api.util.DOM;
import org.labkey.api.view.template.ClientDependency;
import org.labkey.api.writer.HtmlWriter;

import java.util.Collection;
import java.util.Objects;
import java.util.Set;

import static org.labkey.api.util.DOM.Attribute.aria_hidden;
import static org.labkey.api.util.DOM.Attribute.title;
import static org.labkey.api.util.DOM.DIV;
import static org.labkey.api.util.DOM.SPAN;
import static org.labkey.api.util.DOM.at;
import static org.labkey.api.util.DOM.cl;

/**
 * Highlights and flags each pivoted lab result cell, and gives it a reference range popover, using the status and range
 * pivoted alongside it ({@code <testId>::status} and {@code <testId>::range}). Status values are expected to be "High" or "Low".
 * <p>
 * Properties: {@code highColor}, {@code lowColor}, {@code noRangeColor} (hex without '#'; an empty value turns off that
 * highlight and its marker) and {@code noRangeText} (popover text for a result with no reference range).
 */
public class LabResultsPivotCustomizer implements TableCustomizer
{
    public static final String DEFAULT_HIGH_COLOR = "FF7377";
    public static final String DEFAULT_LOW_COLOR = "ADD8E6";
    public static final String DEFAULT_NO_RANGE_COLOR = "FFFFC0";

    private static final String DEFAULT_NO_RANGE_TEXT = "None defined";
    private static final String RESULTS_SUFFIX = "::results";
    private static final String STATUS_SUFFIX = "::status";
    private static final String RANGE_SUFFIX = "::range";
    private static final String CLIENT_SCRIPT = "ehr/labResultsPivot.js";

    // labResultsPivot.js keys its legend off FLAG_CLASS and repeats these symbols
    private static final String FLAG_CLASS = "ehr-ref-flag";

    enum Flag
    {
        HIGH("↑", "high"),
        LOW("↓", "low"),
        NO_RANGE("*", "no reference range");

        private final String _symbol;
        private final String _srText;

        Flag(String symbol, String srText)
        {
            _symbol = symbol;
            _srText = srText;
        }
    }

    private final @Nullable String _highColor;
    private final @Nullable String _lowColor;
    private final @Nullable String _noRangeColor;
    private final @NotNull String _noRangeText;

    public LabResultsPivotCustomizer(MultiValuedMap<String, String> props)
    {
        _highColor = getProp(props, "highColor", DEFAULT_HIGH_COLOR);
        _lowColor = getProp(props, "lowColor", DEFAULT_LOW_COLOR);
        _noRangeColor = getProp(props, "noRangeColor", DEFAULT_NO_RANGE_COLOR);
        _noRangeText = Objects.requireNonNullElse(getProp(props, "noRangeText", DEFAULT_NO_RANGE_TEXT), DEFAULT_NO_RANGE_TEXT);
    }

    private static @Nullable String getProp(MultiValuedMap<String, String> props, String name, String defaultValue)
    {
        Collection<String> values = props.get(name);
        return values.isEmpty() ? defaultValue : StringUtils.trimToNull(values.iterator().next());
    }

    /** @param status comma-separated, since a cell can hold several results for one test; null for a qualitative result */
    @Nullable Flag getFlag(@Nullable String status, @Nullable String range, boolean hasResult)
    {
        Flag flag;
        if (!hasResult)
            flag = null;
        else if (range == null)
            flag = Flag.NO_RANGE;
        else if (status == null)
            flag = null;
        else
            flag = status.contains("High") ? Flag.HIGH : status.contains("Low") ? Flag.LOW : null;
        return getColor(flag) == null ? null : flag;
    }

    private @Nullable String getColor(@Nullable Flag flag)
    {
        return flag == null ? null : switch (flag)
        {
            case HIGH -> _highColor;
            case LOW -> _lowColor;
            case NO_RANGE -> _noRangeColor;
        };
    }

    @Override
    public void customize(TableInfo tableInfo)
    {
        if (!(tableInfo instanceof AbstractTableInfo ti))
            return;

        for (var col : ti.getMutableColumns())
        {
            String name = col.getName();
            if (name.endsWith(STATUS_SUFFIX) || name.endsWith(RANGE_SUFFIX))
            {
                col.setHidden(true);
            }
            else if (name.endsWith(RESULTS_SUFFIX))
            {
                String testId = name.substring(0, name.length() - RESULTS_SUFFIX.length());
                // QueryPivot appends the aggregate label ("WBC Results") when pivoting more than one aggregate
                col.setLabel(testId);
                FieldKey statusKey = FieldKey.fromParts(testId + STATUS_SUFFIX);
                FieldKey rangeKey = FieldKey.fromParts(testId + RANGE_SUFFIX);
                if (ti.getColumn(statusKey) != null && ti.getColumn(rangeKey) != null)
                    col.setDisplayColumnFactory(colInfo -> new RefRangeStatusColumn(colInfo, testId, statusKey, rangeKey));
            }
        }
    }

    private class RefRangeStatusColumn extends DataColumn
    {
        private final String _testId;
        private final FieldKey _statusKey;
        private final FieldKey _rangeKey;

        RefRangeStatusColumn(ColumnInfo col, String testId, FieldKey statusKey, FieldKey rangeKey)
        {
            super(col);
            _testId = testId;
            _statusKey = statusKey;
            _rangeKey = rangeKey;
        }

        @Override
        public void addQueryFieldKeys(Set<FieldKey> keys)
        {
            super.addQueryFieldKeys(keys);
            keys.add(_statusKey);
            keys.add(_rangeKey);
        }

        private boolean hasResult(RenderContext ctx)
        {
            return !StringUtils.isBlank(Objects.toString(getValue(ctx), null));
        }

        // group_concat yields an empty value, not null, when every input is null
        private @Nullable String getString(RenderContext ctx, FieldKey key)
        {
            return StringUtils.trimToNull(ctx.get(key, String.class));
        }

        private @Nullable Flag getFlag(RenderContext ctx)
        {
            return LabResultsPivotCustomizer.this.getFlag(getString(ctx, _statusKey), getString(ctx, _rangeKey), hasResult(ctx));
        }

        @Override
        public @NotNull String getCssStyle(RenderContext ctx)
        {
            String style = super.getCssStyle(ctx);
            String color = getColor(getFlag(ctx));
            return color == null ? style : style + ";background-color:#" + color;
        }

        @Override
        public @NotNull Set<ClientDependency> getClientDependencies()
        {
            Set<ClientDependency> dependencies = super.getClientDependencies();
            dependencies.add(ClientDependency.fromPath(CLIENT_SCRIPT));
            return dependencies;
        }

        // A block element widens the popover's hover target to the cell
        @Override
        public void renderGridCellContents(RenderContext ctx, HtmlWriter out)
        {
            if (!hasResult(ctx))
            {
                super.renderGridCellContents(ctx, out);
                return;
            }

            String range = getString(ctx, _rangeKey);
            String status = getString(ctx, _statusKey);
            String heading = range == null ? "No reference range" : status == null ? null : status.replace(",", ", ");
            String body = range == null ? _noRangeText : "Range: " + range;
            Flag flag = getFlag(ctx);

            DIV(at(title, _testId + (heading == null ? "" : ": " + heading)).data("pp", "popover").data("content", body),
                (DOM.Renderable) ret -> {
                    super.renderGridCellContents(ctx, out);
                    return ret;
                },
                flag == null ? null : SPAN(cl(FLAG_CLASS).at(aria_hidden, "true"), " " + flag._symbol),
                flag == null ? null : SPAN(cl("sr-only"), " " + flag._srText)
            ).appendTo(out);
        }
    }

    public static class TestCase extends Assert
    {
        private static LabResultsPivotCustomizer create(String... keyValues)
        {
            MultiValuedMap<String, String> props = new ArrayListValuedHashMap<>();
            for (int i = 0; i < keyValues.length; i += 2)
                props.put(keyValues[i], keyValues[i + 1]);
            return new LabResultsPivotCustomizer(props);
        }

        @Test
        public void testFlags()
        {
            LabResultsPivotCustomizer customizer = create();
            assertEquals(Flag.HIGH, customizer.getFlag("High", "1-5", true));
            assertEquals(Flag.LOW, customizer.getFlag("Low", "1-5", true));
            assertEquals(Flag.HIGH, customizer.getFlag("Low,High", "1-5", true));
            assertNull(customizer.getFlag("Normal", "1-5", true));
            assertNull(customizer.getFlag(null, "1-5", true));
            assertEquals(Flag.NO_RANGE, customizer.getFlag(null, null, true));
            assertEquals(Flag.NO_RANGE, customizer.getFlag("High", null, true));
            assertNull(customizer.getFlag(null, null, false));
        }

        @Test
        public void testEmptyColorTurnsOffFlag()
        {
            LabResultsPivotCustomizer customizer = create("noRangeColor", "", "lowColor", "FBEC5D");
            assertNull(customizer.getFlag(null, null, true));
            assertEquals(Flag.LOW, customizer.getFlag("Low", "1-5", true));
            assertEquals("FBEC5D", customizer.getColor(Flag.LOW));
            assertEquals(DEFAULT_HIGH_COLOR, customizer.getColor(Flag.HIGH));
        }
    }
}
