-- One row of flight ratings per mold.
create table flight_numbers
(
    mold_id integer not null
        constraint flight_numbers_pk
            primary key
        constraint flight_numbers_mold_id_fk
            references mold,
    speed   numeric,
    glide   numeric,
    turn    numeric,
    fade    numeric
);
