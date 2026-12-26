import { NEEDS } from './brand';
import { challengeIcs, nextClass, recommend } from './logic';

describe('recommend', () => {
  it('returns a programme carrying the chosen tag', () => {
    for (const n of NEEDS) expect(recommend(n.id).tags).toContain(n.id);
  });
});

describe('nextClass', () => {
  it('picks the next class in IST', () => {
    // Sat 26 Dec 2026, 09:00 IST -> next is Sunday 08:00
    const c = nextClass(new Date('2026-12-26T09:00:00+05:30'));
    expect(c?.name).toBe('Slow Sunday');
    expect(c?.when).toBe('Tomorrow');
  });
  it('picks a later class the same day', () => {
    expect(nextClass(new Date('2026-12-28T08:00:00+05:30'))?.time).toBe('18:30');
  });
});

describe('challengeIcs', () => {
  it('converts IST to UTC and repeats for 14 days', () => {
    const ics = challengeIcs('2027-01-11', 7, 0, 30, 'Challenge');
    expect(ics).toContain('DTSTART:20270111T013000Z');
    expect(ics).toContain('COUNT=14');
  });
});
