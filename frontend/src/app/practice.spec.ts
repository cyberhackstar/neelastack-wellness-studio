import { describe, expect, it } from 'vitest';
import { dashboard, reserve, withdraw } from './practice';

describe('demo student space', () => {
  it('keeps the original when the replacement is full, moves and cancels', async () => {
    const before = await dashboard('demo');
    const first = before.bookings[0].id;
    const full = before.dates.find(s=>s.available===0)!.id;
    await expect(reserve('demo',full,first)).rejects.toMatchObject({status:409});
    expect((await dashboard('demo')).bookings[0].id).toBe(first);
    const next = before.dates[1].id;
    await reserve('demo',next,first);
    await expect(reserve('demo',next)).rejects.toMatchObject({status:409});
    await withdraw('demo',next);
    expect((await dashboard('demo')).bookings).toHaveLength(0);
    expect((await reserve('demo',full)).state).toBe('waiting');
  });
});
