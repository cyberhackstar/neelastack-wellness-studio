import { ClassSlot, Seats, SignUp, api, csvCell } from './api';

describe('demo api', () => {
  it('adds, changes and removes a class', async () => {
    const list = () => api<ClassSlot[]>('GET', '/api/classes');
    const before = (await list()).length;
    const slot = { day: 1, time: '09:15', name: 'New', min: 30, level: 'All levels' };
    await api('POST', '/api/admin/classes', slot);
    const added = (await list()).find((c) => c.name === 'New')!;
    await api('PUT', `/api/admin/classes/${added.id}`, { ...slot, name: 'Renamed' });
    expect((await list()).length).toBe(before + 1);
    await api('DELETE', `/api/admin/classes/${added.id}`);
    expect((await list()).length).toBe(before);
  });
  it('frees a seat when a sign-up is deleted', async () => {
    const am = async () => (await api<Seats[]>('GET', '/api/admin/batches')).find((b) => b.id === 'am')!;
    const taken = (await am()).taken;
    const all = await api<SignUp[]>('GET', '/api/admin/registrations');
    await api('DELETE', `/api/admin/registrations/${all.find((s) => s.batch === 'am')!.id}`);
    expect((await am()).taken).toBe(taken - 1);
  });
});

describe('csvCell', () => {
  it('neutralises formulas and escapes quotes', () => {
    expect(csvCell('=1+1')).toBe(`"'=1+1"`);
    expect(csvCell('a"b')).toBe('"a""b"');
  });
});
