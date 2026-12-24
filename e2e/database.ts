import { Client } from 'pg';

/** Changes the throwaway database that scripts/e2e.sh started. Its address comes from there. */
async function run(database: string, statements: string[]): Promise<void> {
  const client = new Client({
    host: process.env['DATABASE_HOST'],
    user: process.env['DATABASE_USER'],
    password: process.env['DATABASE_PASSWORD'],
    database,
  });
  await client.connect();
  try {
    for (const statement of statements) {
      await client.query(statement);
    }
  } finally {
    await client.end();
  }
}

export async function removeAllDiscs(): Promise<void> {
  await run('inventory', ['delete from disc', 'delete from mold', 'delete from manufacturer']);
}

/** Four different discs: complete, long, partly empty and completely empty. */
export async function addSampleDiscs(): Promise<void> {
  await run('inventory', [
    `insert into manufacturer (id, name) values (1, 'Beta Example Discs'), (2, 'alpha Example Discs')`,
    `insert into mold (id, name, manufacturer_id) values
       (1, 'Trail', 1), (2, 'Crave', 2),
       (3, 'A mold with quite a long name that has to wrap on a phone', 1), (4, 'Envy', null)`,
    `insert into disc (mold_id, plastic, weight, disc_key) values
       (null, null, null, null),
       (4, ' ', 172, null),
       (1, 'Fission', 175, 'F-175-Bu'),
       (3, 'Averyveryverylongplasticnamewithoutanyspacesinitatall', 170, 'Z-170-Xx'),
       (2, 'Neutron', 148, 'N-148-WGn')`,
  ]);
}

/** Discs with the keys K-001, K-002 and so on. */
export async function addManyDiscs(count: number): Promise<void> {
  await run('inventory', [
    `insert into mold (id, name) values (1, 'Trail')`,
    `insert into disc (mold_id, plastic, weight, disc_key)
       select 1, 'Fission', 175, 'K-' || lpad(n::text, 3, '0')
       from generate_series(1, ${count}) n`,
  ]);
}

/** Makes the database refuse everyone, as if it were gone, or welcome them again. */
export async function setDatabaseReachable(reachable: boolean): Promise<void> {
  await run('postgres', [`alter database inventory with allow_connections ${reachable}`]);
}
