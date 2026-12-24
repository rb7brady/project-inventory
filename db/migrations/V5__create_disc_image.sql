-- Photos of a disc. The files live in S3; s3_key is the object key, not a URL.
create table disc_image
(
    id           serial      not null
        constraint disc_image_pk
            primary key,
    disc_id      integer     not null
        constraint disc_image_disc_id_fk
            references disc on delete cascade,
    s3_key       varchar     not null
        constraint disc_image_s3_key_uk
            unique,
    content_type varchar     not null,
    sort_order   integer     not null default 0,
    created_at   timestamptz not null default now()
);

create index disc_image_disc_id_ix on disc_image (disc_id);
