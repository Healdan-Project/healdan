// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.seed;

import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.logicaldoc.core.document.FolderAccessControlEntry;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.folder.FolderEvent;
import com.logicaldoc.core.folder.FolderHistory;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.healdan.admin.access.AccessLevel;
import com.logicaldoc.healdan.matter.Client;
import com.logicaldoc.healdan.matter.ClientDAO;
import com.logicaldoc.healdan.matter.Matter;
import com.logicaldoc.healdan.matter.MatterDAO;
import com.logicaldoc.util.spring.Context;

/**
 * For the smoke test only: when {@code HEALDAN_SMOKE_FIXTURE} is {@code true},
 * gives {@code webuser}'s own group Full Access (all 25 permissions, Security
 * among them) on the own folder of matter 1.4, the {@code smoke-second-matter}
 * step's {@code Second Matter}, so the User app's browser tests can change who
 * can use a folder or a document there as a person who isn't an administrator
 * (User app gaps spec, section 9). Everything inside the matter's folder that
 * follows it gets the same. It is a step of its own, as a shipped step never
 * changes, and it runs after {@code smoke-second-matter} and
 * {@code smoke-web-user}.
 * <p>
 * The row is stored through CE's DAO, so Healdan's listeners check it: P2 lets
 * it through, as {@code webuser} reads the Store {@code Smoke} through the
 * Everyone group, which every person is in. A row that already grants Full
 * Access is left as it is. Without matter 1.4 or {@code webuser}, as on a
 * stack whose earlier smoke steps made nothing, it does nothing and counts as
 * done. Without the variable the step does nothing and writes no marker, so it
 * can run on a later start.
 */
@Component
public class SmokeMatterOwnerSeed implements SeedStep {

	private static final Logger log = LoggerFactory.getLogger(SmokeMatterOwnerSeed.class);

	private final Supplier<String> flag;

	@Autowired
	public SmokeMatterOwnerSeed() {
		this(() -> System.getenv(SmokeFixtureSeed.ENV));
	}

	SmokeMatterOwnerSeed(Supplier<String> flag) {
		this.flag = flag;
	}

	@Override
	public String name() {
		return "smoke-matter-owner";
	}

	@Override
	public boolean enabled() {
		return "true".equals(flag.get());
	}

	/** In one transaction, so a failure leaves the permissions as they were for the next start to try again */
	@Override
	public void run() throws Exception {
		new TransactionTemplate(Context.get(PlatformTransactionManager.class)).execute(status -> {
			try {
				grant();
			} catch (RuntimeException e) {
				throw e;
			} catch (Exception e) {
				throw new IllegalStateException(e.getMessage(), e);
			}
			return null;
		});
	}

	private void grant() throws Exception {
		Client client = ClientDAO.get().findByNumber(SmokeSecondMatterSeed.CLIENT);
		Matter matter = client != null
				? MatterDAO.get().findByClientAndNumber(client.getId(), SmokeSecondMatterSeed.NUMBER)
				: null;
		Folder folder = matter != null ? FolderDAO.get().findById(matter.getFolderId(), true) : null;
		if (folder == null) {
			log.warn("No matter {}.{} to give {} Full Access on: the smoke-second-matter step hasn't made it",
					SmokeSecondMatterSeed.CLIENT, SmokeSecondMatterSeed.NUMBER, SmokeWebUserSeed.USERNAME);
			return;
		}
		// With its groups, so its own group is there
		User user = UserDAO.get().findByUsername(SmokeWebUserSeed.USERNAME, true);
		if (user == null || user.getUserGroup() == null) {
			log.warn("No user {} to give Full Access on matter {}.{}: the smoke-web-user step hasn't made it",
					SmokeWebUserSeed.USERNAME, SmokeSecondMatterSeed.CLIENT, SmokeSecondMatterSeed.NUMBER);
			return;
		}

		long group = user.getUserGroup().getId();
		FolderAccessControlEntry current = folder.getAccessControlEntry(group);
		if (current != null && AccessLevel.FULL_ACCESS.permissions().equals(current.grantedPermissions()))
			return;
		FolderAccessControlEntry ace = new FolderAccessControlEntry(group);
		ace.grantPermissions(AccessLevel.FULL_ACCESS.permissions());
		folder.addAccessControlEntry(ace);
		FolderDAO.get().store(folder, history());
	}

	/* As the smoke-fixture step's: the system user labels the history, with id 0 */
	private FolderHistory history() {
		FolderHistory history = new FolderHistory();
		history.setUserId(0L);
		history.setUserLogin("_system");
		history.setUsername("System");
		history.setTenantId(Tenant.DEFAULT_ID);
		history.setEvent(FolderEvent.PERMISSION);
		history.setComment("Healdan smoke fixture (user id %d)".formatted(User.USERID_SYSTEM));
		return history;
	}
}
