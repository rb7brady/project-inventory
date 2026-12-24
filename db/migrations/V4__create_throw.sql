create table throw
(
    id                serial    not null
        constraint throw_pk
            primary key,
    recorded_name     varchar   not null,
    recorded_datetime timestamp not null,
    hand              varchar   not null,
    feet              numeric   not null,
    mold_id           integer
        constraint throw_mold_id_fk
            references mold
);
