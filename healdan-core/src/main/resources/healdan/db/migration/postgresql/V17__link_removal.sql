-- The history entries that record a removed link (LinkRemovals): LogicalDOC's event.changed rows in ld_history whose
-- comment names the other document. A comment can be typed by a person on LogicalDOC's routes, so this table, which
-- only Healdan writes, is what marks an entry as a removed link.
create table hd_link_removal (
	hd_historyid bigint primary key
);
