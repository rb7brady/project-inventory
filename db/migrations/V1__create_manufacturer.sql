create table manufacturer
(
    id       serial  not null
        constraint manufacturer_pk
            primary key,
    name     varchar not null
        constraint manufacturer_name_uk
            unique,
    mnemonic varchar
);
