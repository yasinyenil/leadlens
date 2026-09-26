-- S3-03: the list stores only a hash (docs/12). A masked hint ("in…@rheinlager.de") lets the operator recognise an
-- entry without the table holding the value itself.
alter table suppression_entry add column hint text not null default '';
alter table suppression_entry add column created_by text;
