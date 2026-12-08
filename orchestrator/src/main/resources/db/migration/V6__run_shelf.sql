-- Where the owner keeps a video: null in the studio, TO_PUBLISH or PUBLISHED when it is put away.
alter table run add column shelf varchar(20);
