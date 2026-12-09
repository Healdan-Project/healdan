// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.properties;

import static org.junit.Assert.assertEquals;
import static org.junit.Assume.assumeTrue;

import org.junit.Test;

import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentManager;
import com.logicaldoc.core.document.IndexingStatus;
import com.logicaldoc.core.metadata.AttributeOption;
import com.logicaldoc.core.metadata.AttributeOptionDAO;
import com.logicaldoc.core.metadata.AttributeSetDAO;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.rules.AbstractRulesTestCase;
import com.logicaldoc.util.spring.Context;

/**
 * How long a Class's rename holds the lists' lock with many holders, which is how long filings wait behind it. Run by
 * hand, as its time depends on the machine: {@code -Dhealdan.timing=true -Dtest=ClassRenameTimingTest}; it prints the
 * times, and asserts only that every holder was renamed.
 */
public class ClassRenameTimingTest extends AbstractRulesTestCase {

	private static final int HOLDERS = Integer.getInteger("healdan.timing.holders", 50_000);

	@Test
	public void testARenameOfAClassManyDocumentsHold() throws Exception {
		assumeTrue("Run by hand with -Dhealdan.timing=true", Boolean.getBoolean("healdan.timing"));
		long setId = AttributeSetDAO.get().findByName(HealdanConstants.PROFILE_TEMPLATE, Tenant.DEFAULT_ID, true)
				.getId();
		AttributeOptionDAO.get().store(new AttributeOption(setId, HealdanConstants.ATTR_DOCCLASS, "Letters"));
		Document vo = documentVO(correspondence, "base.txt");
		vo.setValue(HealdanConstants.ATTR_DOCCLASS, "Letters");
		Document base = DocumentManager.get().create(content(), vo, documentHistory(admin)).getDocument();
		awaitAsyncWork();

		long started = System.nanoTime();
		// Copies of the document's rows, each with its own id and doc #, holding Letters; plain tables, as each
		// statement may take another pooled connection, and the test's database goes with them
		jdbc.execute("create table timing_gen as select d.*, g as n from ld_document d cross join generate_series(1, "
				+ HOLDERS + ") g where d.ld_id = " + base.getId());
		jdbc.execute("update timing_gen set ld_id = 50000000 + n, ld_customid = cast(50000000 + n as text), "
				+ "ld_filename = 'gen' || n || '.txt', ld_indexed = " + IndexingStatus.INDEXED.ordinal());
		jdbc.execute("alter table timing_gen drop column n");
		jdbc.execute("insert into ld_document select * from timing_gen");
		jdbc.execute("create table timing_genext as select e.*, g.ld_id as newid from ld_document_ext e"
				+ " cross join timing_gen g where e.ld_docid = " + base.getId());
		jdbc.execute("update timing_genext set ld_docid = newid");
		jdbc.execute("alter table timing_genext drop column newid");
		jdbc.execute("insert into ld_document_ext select * from timing_genext");
		jdbc.execute("analyze ld_document");
		jdbc.execute("analyze ld_document_ext");
		System.out.printf("Generated %d holders in %d ms%n", HOLDERS, (System.nanoTime() - started) / 1_000_000);

		ClassOptions options = Context.get(ClassOptions.class);
		started = System.nanoTime();
		options.classes();
		System.out.printf("Listed the Classes with their counts in %d ms%n", (System.nanoTime() - started) / 1_000_000);

		started = System.nanoTime();
		options.renameClass("Letters", "Mail", admin);
		long renameMs = (System.nanoTime() - started) / 1_000_000;
		System.out.printf("Renamed a Class %d documents hold in %d ms%n", HOLDERS + 1, renameMs);

		assertEquals(Long.valueOf(HOLDERS + 1L), jdbc.queryForObject(
				"select count(*) from ld_document_ext where ld_name = 'docclass' and ld_stringvalue = 'Mail'",
				Long.class));
		assertEquals(Long.valueOf(0), jdbc.queryForObject(
				"select count(*) from ld_document_ext where ld_name = 'docclass' and ld_stringvalue = 'Letters'",
				Long.class));
	}
}
