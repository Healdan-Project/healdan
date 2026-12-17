// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.core.communication;

import com.logicaldoc.i18n.I18N;
import com.logicaldoc.util.LocaleUtil;

/**
 * The code a message template's row is kept by, for a language as a sender names it. A person's language and a
 * template's row hold LogicalDOC's own code ({@code iw} for Hebrew), but most senders ask by the locale's text, and
 * since Java 17 that is the language's new code ({@code he}), which no row has.
 */
final class HealdanTemplateLanguages {

    private HealdanTemplateLanguages() {
    }

    /**
     * @param language a language as a sender names it
     * @return LogicalDOC's code for it; the language as given when LogicalDOC has none other for it
     */
    static String stored(String language) {
        return I18N.getLocales().stream().filter(code -> LocaleUtil.toLocale(code).toString().equals(language))
                .findFirst().orElse(language);
    }
}
