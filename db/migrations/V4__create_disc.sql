create table disc
(
    id          serial not null
        constraint disc_pk
            primary key,
    disc_key    varchar,
    plastic     varchar,
    mold_id     integer
        constraint disc_mold_id_fk
            references mold,
    weight      integer,
    plate_color varchar,
    rim_color   varchar
);
