create table hd_unreadable_text (
	hd_docid bigint not null,
	hd_tenantid bigint not null,
	hd_fileversion varchar(10) not null,
	hd_reason varchar(1000) not null,
	hd_seen timestamp(3) not null,
	primary key (hd_docid)
);

create index hd_unreadable_text_seen on hd_unreadable_text (hd_seen);
