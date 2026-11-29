/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */

// Delegated from body, like core.js's data-tt tooltips, so grids re-rendered after paging or sorting are covered.
// Bootstrap ignores a repeat call once body holds a popover instance.
jQuery(function($) {
    var selector = '[data-pp="popover"]';
    $(document.body).popover({
        selector: selector,
        trigger: 'hover',
        placement: 'top',
        container: 'body',
        delay: { show: 500, hide: 0 }
    });

    // The top-placed arrow overlaps the cell's top pixel, so a cursor entering from above lands on it, leaves the cell, and hides the popover
    $(document.body).on('inserted.bs.popover', selector, function() {
        $(this).data('bs.popover').tip().css('pointer-events', 'none');
    });
});

// Symbols match LabResultsPivotCustomizer.Flag
jQuery(function($) {
    var flagSelector = '.ehr-ref-flag';
    var legendPart = 'ehrrefrange';
    var legend = '<span>&uarr; High &middot; &darr; Low &middot; * No reference range</span>';

    var findRegion = function(form) {
        var match;
        $.each(LABKEY.DataRegions, function(name, region) {
            if (region.domId && form.id === region.domId + '-form') {
                match = region;
                return false;
            }
        });
        return match;
    };

    var addLegends = function(root) {
        $(root).find(flagSelector).closest('form').each(function() {
            var region = findRegion(this);
            if (region && region.msgbox && !region.hasMessage(legendPart))
                region.addMessage(legend, legendPart);
        });
    };

    addLegends(document.body);

    // Grids loaded or re-rendered after page load (paging, sorting, report tabs) reset the region's messages
    new MutationObserver(function(mutations) {
        mutations.forEach(function(mutation) {
            mutation.addedNodes.forEach(function(node) {
                if (node.nodeType === Node.ELEMENT_NODE && (node.matches(flagSelector) || node.querySelector(flagSelector)))
                    addLegends(node.matches(flagSelector) ? node.parentNode : node);
            });
        });
    }).observe(document.body, { childList: true, subtree: true });
});
