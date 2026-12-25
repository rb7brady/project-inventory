-- The account the app signs in with. It works with the discs' data and nothing else: it cannot
-- change tables, make accounts or see Flyway's history. It has no password; on Aurora it signs in
-- through AWS.
create role inventory_app login;

grant usage on schema public to inventory_app;

grant select, insert, update, delete
    on manufacturer, mold, disc, throw, disc_image
    to inventory_app;

grant usage, select
    on sequence manufacturer_id_seq, mold_id_seq, disc_id_seq, throw_id_seq, disc_image_id_seq
    to inventory_app;

-- The same for tables that later migrations make, so they need no grants of their own.
alter default privileges in schema public
    grant select, insert, update, delete on tables to inventory_app;

alter default privileges in schema public
    grant usage, select on sequences to inventory_app;

-- Only Aurora has rds_iam. A throwaway test database does not.
do
$$
    begin
        if exists (select from pg_roles where rolname = 'rds_iam') then
            grant rds_iam to inventory_app;
        end if;
    end
$$;
