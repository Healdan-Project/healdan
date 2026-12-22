create table hd_property_classes (
  hd_property varchar(255) primary key,   -- the property's internal name (ld_template_ext.ld_name)
  hd_classes  text not null               -- a JSON array of Class words, possibly empty
);
