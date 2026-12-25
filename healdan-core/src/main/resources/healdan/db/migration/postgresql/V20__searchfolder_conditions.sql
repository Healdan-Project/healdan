-- A search folder's rule may have no window
alter table hd_searchfolder alter column hd_days drop not null;

-- The conditions of a search folder's rule, each on one custom property
create table hd_searchfolder_property (
  hd_folderid bigint not null,
  hd_property varchar(255) not null,      -- the property's internal name (ld_template_ext.ld_name)
  hd_position int not null,
  hd_none     int not null,
  hd_values   text,                       -- a JSON array of the chosen values, or null for none
  hd_text     varchar(200),
  hd_min      numeric,
  hd_max      numeric,
  hd_from     date,
  hd_to       date,
  primary key (hd_folderid, hd_property)
);
