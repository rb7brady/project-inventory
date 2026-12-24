create table mold
(
    id              serial  not null
        constraint mold_pk
            primary key,
    name            varchar not null,
    manufacturer_id integer
        constraint mold_manufacturer_id_fk
            references manufacturer
);
