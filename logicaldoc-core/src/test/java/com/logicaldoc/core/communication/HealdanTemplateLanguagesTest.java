// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.core.communication;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import com.logicaldoc.i18n.I18N;
import com.logicaldoc.util.LocaleUtil;

public class HealdanTemplateLanguagesTest {

    @Test
    public void testEveryLanguageIsFoundByItsLocale() {
        for (String code : I18N.getLocales())
            assertEquals(code, HealdanTemplateLanguages.stored(LocaleUtil.toLocale(code).toString()));
        assertEquals("iw", HealdanTemplateLanguages.stored("he"));
        assertEquals("xx", HealdanTemplateLanguages.stored("xx"));
    }
}
