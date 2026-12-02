-- The length the owner asked for: the floor the outline may lengthen from (target_seconds holds the chosen runtime).
alter table run add column requested_seconds integer;
