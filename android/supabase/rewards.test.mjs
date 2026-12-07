import { createRequire } from 'node:module'
const { PGlite } = createRequire(new URL('../app/build/reward-sql-check/package.json', import.meta.url))('@electric-sql/pglite')
import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'

const db = new PGlite()
await db.exec(`
  create role anon;
  create role authenticated;
  create role service_role;
  create schema auth;
  create table auth.users (id uuid primary key);
  create function auth.uid() returns uuid language sql stable as $$
    select nullif(current_setting('request.jwt.claim.sub', true), '')::uuid
  $$;
  grant usage on schema auth to anon, authenticated;
  create table public.study_area (id text primary key);
  insert into public.study_area values ('a'), ('b'), ('c'), ('d'), ('e'), ('f');
  grant select on public.study_area to authenticated;
`)
await db.exec(await readFile('android/supabase/reports.sql', 'utf8'))
await db.exec(await readFile('android/supabase/rewards.sql', 'utf8'))
const value = async (sql, params=[]) => Object.values((await db.query(sql, params)).rows[0])[0]
const role = async (name, user='') => {
    await db.exec('reset role')
    await db.query("select set_config('request.jwt.claim.sub', $1, false)", [user])
    await db.exec('set role ' + name)
}
const ids = ['1', '2', '3', '4', '5', '6'].map(x => '1f000000-0000-4000-8000-00000000000' + x)
for (const id of ids) await db.query('insert into auth.users values ($1)', [id])
const round = await value(`insert into reward_rounds (prize_label, starts_at, ends_at)
    values ('Test prize', now() - interval '1 day', now() + interval '1 day') returning id`)
await role('anon')
assert.equal((await value('select reward_status()')).round_label, 'Test prize')
await assert.rejects(db.query('select reward_draw($1)', [round]), /permission denied/)
await assert.rejects(db.query('select reward_claim($1)', [round]), /permission denied/)
await role('authenticated', ids[0])
await assert.rejects(db.exec('select * from reward_rounds'), /permission denied/)
await assert.rejects(db.query('select reward_draw($1)', [round]), /permission denied/)
const report = (id, area) => db.query(`insert into reports (user_id,area_id,seats,atmosphere)
    values ($1, $2, 'FEW', 'QUIET')
    on conflict (user_id, area_id) do update set seats = 'FULL'`, [id, area])
await assert.rejects(report(ids[1], 'a'), /row-level security/)
for (let index=0;index<ids.length;index++) {
    await role('authenticated', ids[index])
    for (const room of ['a', 'b', 'c', 'd', 'e', 'f'].slice(0, 6-index)) await report(ids[index], room)
    await report(ids[index], 'a')
}
await role('authenticated', ids[0])
const open = await value('select reward_status()')
assert.deepEqual(open.leaders.map(x => x.updates), [6, 5, 4, 3, 2])
assert.equal(open.own_count, 6)
assert.equal(open.leaders[0].contributor, open.contributor)
assert.equal(open.winner, null)
assert.equal((await value('select reward_claim($1)', [round])).code, null)
await role('service_role')
await assert.rejects(db.query('select reward_draw($1)', [round]), /still open/)
await db.exec('reset role')
await db.query('update reward_rounds set ends_at=clock_timestamp() where id=$1', [round])
await role('service_role')
const winner = await value('select reward_draw($1)', [round])
assert.equal(await value('select reward_draw($1)', [round]), winner)
assert(open.leaders.some(row => row.contributor === winner))
await db.exec('reset role')
const winnerId = await value('select winner_id from reward_rounds where id=$1', [round])
await db.query("update reward_rounds set gift_card_code='TEST-CARD-ONLY' where id=$1", [round])
const short = await value(`insert into reward_rounds (prize_label, starts_at, ends_at)
    values ('Short test', now() - interval '3 days', now() - interval '2 days') returning id`)
await assert.rejects(db.query('select reward_draw($1)', [short]), /five contributors/)
await role('authenticated', winnerId)
assert.deepEqual((await value('select reward_status()')).prizes, [{id:round,label:'Test prize',ready:true}])
assert.equal((await value('select reward_claim($1)', [round])).code, 'TEST-CARD-ONLY')
await role('authenticated', ids.find(id => id !== winnerId))
const losing = await value('select reward_status()')
assert.deepEqual(losing.prizes, [])
assert.deepEqual(losing.leaders, open.leaders)
assert.equal(losing.winner, winner)
assert.equal((await value('select reward_claim($1)', [round])).code, null)
await role('anon')
assert.equal(JSON.stringify(await value('select reward_status()')).includes('TEST-CARD-ONLY'), false)
console.log('Verified report RLS, repeat-credit prevention, top-five order, early/undersized draw rejection, single recorded winner, and winner-only gift-card access.')
await db.close()
